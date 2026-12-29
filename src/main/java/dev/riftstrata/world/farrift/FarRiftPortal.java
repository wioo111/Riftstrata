package dev.riftstrata.world.farrift;

import dev.riftstrata.Riftstrata;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Travel uses the ordinary player view-distance loader. We never request a
 * chunk, add a ticket, construct a destination platform or change inventory.
 * While the player is in the ceiling-free arrival envelope, only naturally
 * loaded candidate columns may be used for a landing.
 */
@Mod.EventBusSubscriber(modid = Riftstrata.ID)
public final class FarRiftPortal {
    public static final ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION,
        new ResourceLocation(Riftstrata.ID, "far_rift"));
    private static final String ROOT = "riftstrata_far_rift";
    private static final BlockPos ISLAND_CENTER = BlockPos.ZERO;
    // Transient, weak-keyed per-player cues only; separate from shard travel cooldown.
    private static final WeakHashMap<ServerPlayer,Long> INSPECTION_CUES = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer,Long> REPAIR_CUES = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer,Long> RELAY_CUES = new WeakHashMap<>();

    // A one-use lease is issued only by this portal's actual envelope teleport.
    // Server-owned, per real actor/session, never persisted or granted by item use alone.
    private record TransitFall(ServerLevel destination, CompoundTag route, int tick, boolean used) {}
    private static final WeakHashMap<ServerPlayer,TransitFall> TRANSIT_FALLS = new WeakHashMap<>();

    private static boolean transitActor(ServerPlayer p) {
        var server = p.serverLevel().getServer();
        return server.isSameThread() && p.isAlive() && !p.isRemoved() && !p.isSpectator()
            && !p.isPassenger() && !p.isSleeping() && !(p instanceof FakePlayer)
            && p.connection != null && p.connection.isAcceptingMessages()
            && server.getPlayerList().getPlayer(p.getUUID()) == p;
    }

    private static boolean savedPoint(ServerLevel level, CompoundTag travel, String key) {
        if (level == null || !travel.contains(key, Tag.TAG_LONG)) return false;
        BlockPos at = BlockPos.of(travel.getLong(key));
        // Historical safe points can outlive a border change; only the actual
        // pending destination must satisfy the current border below.
        return !level.isOutsideBuildHeight(at);
    }

    // Only the four actual portal dispatches qualify. No chunk acquisition or
    // block reads; the original preflight has already proved the safe source.
    private static boolean transitRoute(ServerLevel dest, CompoundTag travel) {
        if (!travel.contains("pending", Tag.TAG_BYTE) || !travel.getBoolean("pending")
                || !travel.contains("phase", Tag.TAG_STRING) || !travel.contains("target", Tag.TAG_LONG)
                || !travel.contains("wait_ticks", Tag.TAG_INT) || travel.getInt("wait_ticks") < 0
                || !travel.contains("source_dimension", Tag.TAG_STRING)) return false;
        var server = dest.getServer();
        var overworld = server.overworld();
        var far = server.getLevel(DIMENSION);
        String phase = travel.getString("phase");
        boolean enter = phase.equals("enter");
        if (enter ? dest != far : dest != overworld) return false;
        ServerLevel source = enter ? overworld : far;
        if (source == null || !travel.getString("source_dimension").equals(source.dimension().location().toString())
                || !savedPoint(source, travel, "source_safe") || !savedPoint(overworld, travel, "safe_overworld")) return false;
        BlockPos target = BlockPos.of(travel.getLong("target"));
        if (!dest.getWorldBorder().isWithinBounds(target)) return false;
        if (enter) return target.equals(ISLAND_CENTER) && travel.contains("pair", Tag.TAG_BYTE)
            && travel.getBoolean("pair") && savedPoint(overworld, travel, "gate")
            && savedPoint(overworld, travel, "stand") && travel.getLong("stand") == travel.getLong("source_safe");
        if (phase.equals("return")) return travel.contains("pair", Tag.TAG_BYTE) && travel.getBoolean("pair")
            && savedPoint(overworld, travel, "gate") && travel.getLong("target") == travel.getLong("gate");
        if (phase.equals("spawn")) return travel.getLong("target") == travel.getLong("safe_overworld");
        return phase.equals(KEYLESS_SPAWN) && travel.getLong("target") == travel.getLong("safe_overworld")
            && travel.contains("pair", Tag.TAG_BYTE) && ReturnRoute.relayPaired(travel)
            && savedPoint(overworld, travel, "gate") && savedPoint(overworld, travel, "stand")
            && savedPoint(far, travel, "rift_departure");
    }

    private static CompoundTag transitIdentity(CompoundTag data) {
        var route = data.copy();
        route.remove("wait_ticks"); // the only field advanced while waiting
        return route;
    }

    private static boolean armTransitFall(ServerPlayer p, ServerLevel dest, CompoundTag data) {
        if (!p.serverLevel().getServer().isSameThread()) return false;
        TRANSIT_FALLS.remove(p);
        if (!transitActor(p) || !transitRoute(dest, data)) return false;
        TRANSIT_FALLS.put(p, new TransitFall(dest, transitIdentity(data), dest.getServer().getTickCount(), false));
        return true;
    }

    /** Movement packets can land the transferred actor between PlayerTick END
     * resets. Silence only the fall caused by this exact one-use envelope lease.
     * The next normal landing/recovery still uses the existing portal proof. */
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void transitFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !transitActor(p)) return;
        var lease = TRANSIT_FALLS.get(p);
        if (lease == null || lease.used() || lease.destination() != p.serverLevel()) return;
        var level = p.serverLevel();
        int elapsed = level.getServer().getTickCount() - lease.tick();
        if (elapsed < 0 || elapsed > FarRiftLandingClock.LANDING_LIMIT) return;
        var data = p.getPersistentData().getCompound(ROOT);
        if (!transitRoute(level, data) || !lease.route().equals(transitIdentity(data))) return;
        BlockPos target = BlockPos.of(data.getLong("target"));
        double x = p.getX(), y = p.getY(), z = p.getZ();
        int envelope = level.getMaxBuildHeight() + 20;
        float distance = event.getDistance();
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || Math.abs(x - (target.getX() + .5)) > 1 || Math.abs(z - (target.getZ() + .5)) > 1
                || y < level.getMinBuildHeight() || y > envelope + 2
                || !Float.isFinite(distance) || distance <= 0 || distance > envelope - level.getMinBuildHeight() + 2) return;
        TRANSIT_FALLS.put(p, new TransitFall(level, lease.route(), lease.tick(), true));
        p.fallDistance = 0;
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void transitLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !transitActor(p)
                || !p.getPersistentData().contains(ROOT, Tag.TAG_COMPOUND)) return;
        var data = p.getPersistentData().getCompound(ROOT);
        if (!data.getBoolean("pending")) return;
        var level = p.serverLevel();
        // Cold/rejoin pending has no live lease. Establish the same verified
        // envelope immediately on the authenticated connection, before END ticks.
        if (!armTransitFall(p, level, data)) return;
        BlockPos target = BlockPos.of(data.getLong("target"));
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0;
        p.connection.teleport(target.getX() + .5, level.getMaxBuildHeight() + 20,
            target.getZ() + .5, p.getYRot(), p.getXRot());
    }

    @SubscribeEvent
    public static void transitLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.serverLevel().getServer().isSameThread())
            TRANSIT_FALLS.remove(p);
    }

    private FarRiftPortal() {}

    @SubscribeEvent
    public static void onUse(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        var level = player.serverLevel();
        if (player.isSpectator() || player.isPassenger() || player.isSleeping() || !player.isAlive()) return;
        if (event.getItemStack().isEmpty()) {
            if (level.dimension().equals(Level.OVERWORLD)
                    && player.getEyePosition().distanceToSqr(Vec3.atCenterOf(event.getPos())) <= 25) {
                // A real ring demonstrates what it needs in world space;
                // a completed ring shows its purple shard at the actual core.
                var center = event.getPos().immutable();
                var axis = frameAxis(level,center);
                if (axis.isPresent()
                        && cueRecipient(player,level,center)
                        && cueAvailable(INSPECTION_CUES,player,level)) {
                    var server = level.getServer();
                    server.tell(new TickTask(server.getTickCount(), () -> {
                        if (!event.isCanceled() && event.getUseBlock()!=Event.Result.DENY) {
                            if (repaired(level,center,axis.get())) readyCue(player,level,center,axis.get());
                            else damagedCue(player,level,center,axis.get());
                        }
                    }));
                }
            } else if (level.dimension().equals(DIMENSION) && !player.isShiftKeyDown()) {
                var center=event.getPos().immutable();
                if (relayCueRecipient(player,level,center)
                        && cueAvailable(RELAY_CUES,player,level) && relayCore(level,center)) {
                    var server=level.getServer();
                    server.tell(new TickTask(server.getTickCount(),()->{
                        if (!event.isCanceled() && event.getUseBlock()!=Event.Result.DENY)
                            inspectRelay(player,level,center);
                    }));
                }
            } else {
                keylessReturn(event, player, level);
            }
            return;
        }
        if (!event.getItemStack().is(Items.AMETHYST_SHARD)) return;
        if (player.getCooldowns().isOnCooldown(Items.AMETHYST_SHARD)
                && !isEmergencyReturn(level.dimension().equals(DIMENSION), player.isShiftKeyDown())) return;
        BlockPos pos = event.getPos();
        var state = existing(level, pos);
        if (state == null) return;
        // An ordinary failed use does not even allocate a persisted marker.
        var travel = player.getPersistentData().getCompound(ROOT).copy();
        if (travel.getBoolean("pending")) {
            acknowledge(event);
            return;
        }
        if (level.dimension().equals(Level.OVERWORLD) && state.is(Blocks.LODESTONE)) {
            var axis = frameAxis(level, pos);
            if (axis.isEmpty()) return; // ordinary lodestones still behave as normal
            boolean inspectAllowed = event.getUseBlock()!=Event.Result.DENY && event.getUseItem()!=Event.Result.DENY;
            acknowledge(event);
            if (!repaired(level, pos, axis.get())) {
                if (inspectAllowed) damagedCue(player,level,pos,axis.get());
                return;
            }
            ServerLevel dest = level.getServer().getLevel(DIMENSION);
            if (dest == null) {
                tell(player, "unavailable");
                return;
            }
            if (!preflight(player, travel)) {
                tell(player, "unavailable");
                return;
            }
            // Persist only an actual right-click on a completed ring.
            travel.putLong("gate", pos.asLong());
            travel.putLong("stand", player.blockPosition().asLong());
            travel.remove("rift_departure"); // the new pairing must earn its own safe arrival
            travel.putBoolean("pair", true);
            begin(player, travel, dest, ISLAND_CENTER, "enter");
        } else if (level.dimension().equals(DIMENSION) && state.is(Blocks.LODESTONE)
                && !player.isShiftKeyDown() && player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= 25
                && FarRiftRelay.isNaturalSocket(level, pos)) {
            boolean inspectAllowed=event.getUseBlock()!=Event.Result.DENY && event.getUseItem()!=Event.Result.DENY;
            acknowledge(event);
            if (!FarRiftRelay.restored(level, pos)) {
                if (inspectAllowed && relayCueRecipient(player,level,pos)) inspectRelay(player,level,pos);
                else tell(player,relayRepairable(level,pos)?"relay_repair":"unavailable");
                return;
            }
            if (!ReturnRoute.relayPaired(travel)) {
                tell(player, "relay_unpaired");
                return;
            }
            if (!preflight(player, travel)) {
                tell(player, "unavailable");
                return;
            }
            beginReturn(player, travel, ReturnRoute.PAIR);
        } else if (level.dimension().equals(DIMENSION)
                && (isRiftGround(state) || isSavedLandingFloor(player, travel, pos))) {
            boolean aperture = travel.contains("rift_departure", 4)
                && BlockPos.of(travel.getLong("rift_departure")).distSqr(pos) <= 16
                && BlockPos.of(travel.getLong("rift_departure")).distSqr(player.blockPosition()) <= 25;
            var route = ReturnRoute.choose(aperture, travel.getBoolean("pair"), player.isShiftKeyDown());
            if (route == ReturnRoute.PASS) return;
            acknowledge(event);
            if (!preflight(player, travel)) {
                tell(player, "unavailable");
                return;
            }
            beginReturn(player, travel, route);
        }
    }

    private static boolean cueRecipient(ServerPlayer player, ServerLevel level, BlockPos center) {
        return level.getServer().isSameThread() && Level.OVERWORLD.equals(level.dimension())
            && player.serverLevel()==level && player.isAlive() && !player.isRemoved()
            && !player.isSpectator() && !(player instanceof FakePlayer)
            && player.connection!=null && player.connection.isAcceptingMessages()
            && level.getServer().getPlayerList().getPlayer(player.getUUID())==player
            && player.getEyePosition().distanceToSqr(Vec3.atCenterOf(center))<=64;
    }

    private static boolean cueAvailable(WeakHashMap<ServerPlayer,Long> times, ServerPlayer player, ServerLevel level) {
        return level.getGameTime()>=times.getOrDefault(player,Long.MIN_VALUE);
    }

    private static void readyCue(ServerPlayer player, ServerLevel level, BlockPos center, Direction.Axis axis) {
        if (!cueRecipient(player,level,center) || !cueAvailable(INSPECTION_CUES,player,level)
                || frameAxis(level,center).filter(a->a==axis).isEmpty() || !repaired(level,center,axis)) return;
        INSPECTION_CUES.put(player,level.getGameTime()+40);
        shardCue(player,level,center);
        player.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME,SoundSource.BLOCKS,.55f,1.15f);
    }

    private static void shardCue(ServerPlayer player, ServerLevel level, BlockPos center) {
        var shard=new ItemParticleOption(ParticleTypes.ITEM,new ItemStack(Items.AMETHYST_SHARD));
        level.sendParticles(player,shard,false,center.getX()+.5,center.getY()+1.15,center.getZ()+.5,
            8,.18,.28,.18,.015);
    }

    private static void damagedCue(ServerPlayer player, ServerLevel level, BlockPos center, Direction.Axis axis) {
        if (!cueRecipient(player,level,center) || !cueAvailable(INSPECTION_CUES,player,level)
                || frameAxis(level,center).filter(a->a==axis).isEmpty()) return;
        BlockPos first=side(center,axis,-2,2), second=side(center,axis,2,2);
        var a=existing(level,first); var b=existing(level,second);
        if (a==null || b==null || a.is(Blocks.CRYING_OBSIDIAN) && b.is(Blocks.CRYING_OBSIDIAN)) return;
        INSPECTION_CUES.put(player,level.getGameTime()+40);
        var material=new BlockParticleOption(ParticleTypes.BLOCK,Blocks.CRYING_OBSIDIAN.defaultBlockState());
        if (!a.is(Blocks.CRYING_OBSIDIAN)) missingSocket(player,level,first,material);
        if (!b.is(Blocks.CRYING_OBSIDIAN)) missingSocket(player,level,second,material);
        player.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME,SoundSource.BLOCKS,.55f,.75f);
    }

    private static void missingSocket(ServerPlayer player, ServerLevel level, BlockPos socket, BlockParticleOption material) {
        level.sendParticles(player,material,false,socket.getX()+.5,socket.getY()+.5,socket.getZ()+.5,
            8,.22,.22,.22,.015);
    }

    private static boolean relayCueRecipient(ServerPlayer player,ServerLevel level,BlockPos center) {
        return level.getServer().isSameThread() && DIMENSION.equals(level.dimension())
            && player.serverLevel()==level && player.isAlive() && !player.isRemoved()
            && !player.isSpectator() && !player.isPassenger() && !player.isSleeping()
            && !(player instanceof FakePlayer) && player.connection!=null && player.connection.isAcceptingMessages()
            && level.getServer().getPlayerList().getPlayer(player.getUUID())==player
            && player.getEyePosition().distanceToSqr(Vec3.atCenterOf(center))<=25;
    }

    private static boolean relayCore(ServerLevel level,BlockPos center) {
        var core=existing(level,center);
        return core!=null && core.is(Blocks.LODESTONE) && FarRiftRelay.isNaturalSocket(level,center);
    }

    // True only for the authored single missing/off switch. Broken foundation,
    // lamp, blocked top or incorrectly mounted lever must never suggest that
    // merely fitting a lever will repair the whole station.
    private static boolean relayRepairable(ServerLevel level,BlockPos center) {
        var foot=existing(level,center.below());var lamp=existing(level,center.above());
        var lever=existing(level,center.above(2));
        return foot!=null && foot.is(Blocks.CHISELED_DEEPSLATE)
            && lamp!=null && lamp.is(Blocks.REDSTONE_LAMP) && lever!=null
            && (lever.isAir() && lever.getFluidState().isEmpty()
                || lever.is(Blocks.LEVER) && lever.getValue(FaceAttachedHorizontalDirectionalBlock.FACE)==AttachFace.FLOOR
                    && !lever.getValue(LeverBlock.POWERED));
    }

    /** One read-only, private cue at the authentic relay's physical switch. */
    private static void inspectRelay(ServerPlayer player,ServerLevel level,BlockPos center) {
        if (!relayCueRecipient(player,level,center) || !cueAvailable(RELAY_CUES,player,level)
                || !relayCore(level,center)) return;
        RELAY_CUES.put(player,level.getGameTime()+40);
        if (FarRiftRelay.restored(level,center)) {
            var travel=player.getPersistentData().getCompound(ROOT);
            if (travel.getBoolean("pending")) {tell(player,"unavailable");return;}
            if (!ReturnRoute.relayPaired(travel)) {tell(player,"relay_unpaired");return;}
            // Lamp is solid above the lodestone: show the key outside its real
            // side face toward the viewer, never buried inside the lamp.
            Vec3 c=Vec3.atCenterOf(center);
            Vec3 delta=player.getEyePosition().subtract(c);
            double max=Math.max(Math.abs(delta.x),Math.abs(delta.z));
            Vec3 at=max<.01 ? c.add(0,3,0) : c.add(delta.x*.7/max,0,delta.z*.7/max);
            var air=existing(level,BlockPos.containing(at));
            if(air==null || !air.isAir() || !air.getFluidState().isEmpty()) {
                at=c.add(0,3,0);air=existing(level,BlockPos.containing(at));
            }
            if(air==null || !air.isAir() || !air.getFluidState().isEmpty())return;
            level.sendParticles(player,new ItemParticleOption(ParticleTypes.ITEM,new ItemStack(Items.AMETHYST_SHARD)),
                false,at.x,at.y,at.z,8,.12,.18,.12,.015);
            relayChime(player,center,1.15f);
            return;
        }
        if(!relayRepairable(level,center)) {
            tell(player,"unavailable"); // truthful fallback for structural damage
            return;
        }
        BlockPos switchPos=center.above(2);
        var lever=existing(level,switchPos);
        if (lever.isAir()) {
            level.sendParticles(player,new ItemParticleOption(ParticleTypes.ITEM,new ItemStack(Items.LEVER)),
                false,switchPos.getX()+.5,switchPos.getY()+.25,switchPos.getZ()+.5,8,.18,.20,.18,.015);
        } else {
            // An installed, unpowered floor lever: direct attention to its actual handle.
            level.sendParticles(player,ParticleTypes.ELECTRIC_SPARK,false,switchPos.getX()+.5,
                switchPos.getY()+.35,switchPos.getZ()+.5,6,.13,.16,.13,.015);
        }
        relayChime(player,switchPos,.8f);
    }

    private static void relayChime(ServerPlayer player,BlockPos at,float pitch) {
        player.connection.send(new ClientboundSoundPacket(Holder.direct(SoundEvents.AMETHYST_BLOCK_CHIME),
            SoundSource.BLOCKS,at.getX()+.5,at.getY()+.5,at.getZ()+.5,.55f,pitch,player.getRandom().nextLong()));
    }

    /** A finite, local four-center check only after ordinary survival placement of the final repair. */
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void repairPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof ServerPlayer player)
                || player.isCreative() || !event.getPlacedBlock().is(Blocks.CRYING_OBSIDIAN)
                || event.getBlockSnapshot().getReplacedBlock().is(Blocks.CRYING_OBSIDIAN)) return;
        BlockPos socket=event.getPos().immutable();
        for (Direction.Axis axis : new Direction.Axis[]{Direction.Axis.X,Direction.Axis.Z})
            for (int sign : new int[]{-2,2}) {
                BlockPos center=side(socket,axis,sign,-2);
                if (!cueRecipient(player,level,center) || !cueAvailable(REPAIR_CUES,player,level)
                        || frameAxis(level,center).filter(a->a==axis).isEmpty()
                        || !repaired(level,center,axis)) continue;
                var server=level.getServer();
                server.tell(new TickTask(server.getTickCount(),()->{
                    // The event can still be vetoed by a later LOWEST listener.
                    // Re-read both actual sockets after the native placement commits.
                    if (event.isCanceled() || !cueRecipient(player,level,center)
                            || !cueAvailable(REPAIR_CUES,player,level)
                            || frameAxis(level,center).filter(a->a==axis).isEmpty()
                            || !repaired(level,center,axis)) return;
                    REPAIR_CUES.put(player,level.getGameTime()+40);
                    shardCue(player,level,center);
                    level.sendParticles(ParticleTypes.REVERSE_PORTAL,center.getX()+.5,center.getY()+1.2,center.getZ()+.5,
                        12,.35,.55,.35,.035);
                    level.playSound(null,center,SoundEvents.AMETHYST_BLOCK_CHIME,SoundSource.BLOCKS,.75f,1.2f);
                }));
                return;
            }
    }

    // A lost key must not force a death, but this fallback belongs to the proven arrival only.
    private static void keylessReturn(PlayerInteractEvent.RightClickBlock event, ServerPlayer player, ServerLevel level) {
        if (!level.dimension().equals(DIMENSION) || !player.isShiftKeyDown()) return;
        BlockPos clicked = event.getPos();
        var travel = player.getPersistentData().getCompound(ROOT).copy();
        if (!ReturnRoute.keylessAtSavedDeparture(travel, clicked, player.blockPosition())) return;
        var ground = existing(level, clicked);
        if (ground == null || (!isRiftGround(ground) && !isSavedLandingFloor(player, travel, clicked)
                && !keylessRescueFloor(player, travel, clicked))) return;
        acknowledge(event);
        if (travel.getBoolean("pending")) return;
        if (!preflight(player, travel)) {
            tell(player, "unavailable");
            return;
        }
        begin(player, travel, level.getServer().overworld(), BlockPos.of(travel.getLong("safe_overworld")), KEYLESS_SPAWN);
    }

    private static final String KEYLESS_SPAWN = "keyless_spawn";

    // Both authentic apertures share #199's border/missing-coordinate fallback.
    private static void beginReturn(ServerPlayer player, CompoundTag travel, ReturnRoute route) {
        ServerLevel dest = player.serverLevel().getServer().overworld();
        BlockPos originalGate = null;
        if (route == ReturnRoute.PAIR) {
            if (travel.contains("gate", 4)) originalGate = BlockPos.of(travel.getLong("gate"));
            route = route.withOriginalGateAvailable(ReturnRoute.availableReturnGate(originalGate, dest, dest.getWorldBorder()));
        }
        boolean paired = route == ReturnRoute.PAIR;
        var target = paired ? originalGate : BlockPos.of(travel.getLong("safe_overworld"));
        begin(player, travel, dest, target, paired ? "return" : "spawn");
    }

    /** Keep the existing explicit crouch-to-spawn escape available during cooldown. */
    static boolean isEmergencyReturn(boolean inFarRift, boolean crouching) {
        return inFarRift && crouching;
    }

    enum ReturnRoute {
        PASS, PAIR, SPAWN;

        /** A moved border or absent legacy coordinate must not block the verified spawn escape. */
        ReturnRoute withOriginalGateAvailable(boolean available) {
            return this == PAIR && !available ? SPAWN : this;
        }

        static boolean availableReturnGate(BlockPos gate, net.minecraft.world.level.LevelHeightAccessor height,
                net.minecraft.world.level.border.WorldBorder border) {
            return gate != null && !height.isOutsideBuildHeight(gate) && border.isWithinBounds(gate);
        }

        static boolean relayPaired(CompoundTag travel) {
            return travel.getBoolean("pair") && travel.contains("gate", 4) && travel.contains("stand", 4)
                && travel.contains("rift_departure", 4);
        }

        static boolean keylessAtSavedDeparture(CompoundTag travel, BlockPos clicked, BlockPos player) {
            if (!relayPaired(travel)) return false;
            BlockPos departure = BlockPos.of(travel.getLong("rift_departure"));
            return departure.distSqr(clicked) <= 16 && departure.distSqr(player) <= 25;
        }

        static boolean keylessRescueAtSavedDeparture(CompoundTag travel, BlockPos clicked, BlockPos player,
                boolean departureKnownDamaged, boolean currentSafe) {
            return !travel.getBoolean("pending") && departureKnownDamaged && currentSafe
                && clicked.equals(player.below()) && keylessAtSavedDeparture(travel, clicked, player);
        }

        static boolean spawnPhase(String phase) {
            return phase.equals("spawn") || phase.equals(KEYLESS_SPAWN);
        }

        static boolean keepsPair(String phase) {
            return phase.equals("enter") || phase.equals(KEYLESS_SPAWN);
        }

        /** Sneak-use explicitly requests the protected spawn route, even at a paired aperture. */
        static ReturnRoute choose(boolean aperture, boolean hasPair, boolean crouching) {
            if (crouching) return SPAWN;
            if (!aperture) return PASS;
            return hasPair ? PAIR : SPAWN;
        }
    }

    private static void acknowledge(PlayerInteractEvent.RightClickBlock event) {
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static CompoundTag state(ServerPlayer player) {
        var data = player.getPersistentData();
        if (!data.contains(ROOT, 10)) data.put(ROOT, new CompoundTag());
        return data.getCompound(ROOT);
    }

    static boolean isRiftGround(BlockState s) {
        return s.is(Blocks.END_STONE) || s.is(Blocks.SMOOTH_BASALT)
            || s.is(Blocks.COBBLED_DEEPSLATE) || s.is(Blocks.MOSS_BLOCK);
    }

    /** The landing search may select safe non-native flooring (e.g. a repaired
     * island platform). It must not strand the player who loses their shard.
     * Only the exact floor below this player's authenticated saved arrival
     * is added; all ordinary ground, distance, and safety checks still apply. */
    private static boolean isSavedLandingFloor(ServerPlayer player, CompoundTag travel, BlockPos clicked) {
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(DIMENSION)
                || !ReturnRoute.keylessAtSavedDeparture(travel, clicked, player.blockPosition())) return false;
        BlockPos departure = BlockPos.of(travel.getLong("rift_departure"));
        return clicked.equals(departure.below()) && isSafe(level, departure);
    }

    /** Only the authenticated local arrival envelope can rescue a lost key.
     * An intact or unloaded arrival does not widen the old floor rule. */
    private static boolean keylessRescueFloor(ServerPlayer player, CompoundTag travel, BlockPos clicked) {
        ServerLevel level = player.serverLevel();
        BlockPos current = player.blockPosition();
        if (!level.dimension().equals(DIMENSION) || travel.getBoolean("pending")
                || !clicked.equals(current.below())
                || !ReturnRoute.keylessAtSavedDeparture(travel, clicked, current)) return false;
        BlockPos departure = BlockPos.of(travel.getLong("rift_departure"));
        if (existing(level, departure) == null || existing(level, departure.above()) == null
                || existing(level, departure.below()) == null) return false;
        return ReturnRoute.keylessRescueAtSavedDeparture(travel, clicked, current,
                !isSafe(level, departure), isSafe(level, current));
    }

    static boolean keylessRescueHere(ServerPlayer player) {
        return keylessRescueFloor(player, player.getPersistentData().getCompound(ROOT),
                player.blockPosition().below());
    }

    static Optional<BlockPos> savedDeparture(ServerPlayer player) {
        var travel = player.getPersistentData().getCompound(ROOT);
        return ReturnRoute.relayPaired(travel) && !travel.getBoolean("pending")
            ? Optional.of(BlockPos.of(travel.getLong("rift_departure"))) : Optional.empty();
    }

    private static void tell(ServerPlayer p, String key) {
        p.displayClientMessage(Component.translatable("riftstrata.far_rift." + key), true);
    }

    private static boolean preflight(ServerPlayer p, CompoundTag data) {
        var source = p.serverLevel();
        var local = p.blockPosition();
        // Never remove a person from an already unsafe position or without a
        // verified normal-world escape. Both are read-only and loaded-only.
        if (!isSafe(source, local)) return false;
        var overworld = source.getServer().overworld();
        var emergency = findLanding(overworld, overworld.getSharedSpawnPos(), 10);
        if (emergency.isEmpty()) return false;
        data.putLong("source_safe", local.asLong());
        data.putString("source_dimension", source.dimension().location().toString());
        data.putLong("safe_overworld", emergency.get().asLong());
        return true;
    }

    private static void begin(ServerPlayer player, CompoundTag data, ServerLevel dest, BlockPos target, String phase) {
        if (!dest.getWorldBorder().isWithinBounds(target)) {
            tell(player, "unavailable");
            return;
        }
        // Out of build height; block geometry cannot intersect the envelope.
        // Ordinary player registration drives local chunk loads, never a forced ticket.
        int high = dest.getMaxBuildHeight() + 20;
        var carrier = player.getPersistentData();
        var previous = carrier.contains(ROOT, 10) ? carrier.getCompound(ROOT).copy() : null;
        data.putBoolean("pending", true);
        data.putString("phase", phase);
        data.putLong("target", target.asLong());
        data.putInt("wait_ticks", 0);
        carrier.put(ROOT, data);
        armTransitFall(player, dest, data);
        player.teleportTo(dest, target.getX() + .5, high, target.getZ() + .5, player.getYRot(), player.getXRot());
        if (!player.serverLevel().dimension().equals(dest.dimension())) {
            TRANSIT_FALLS.remove(player);
            if (previous == null) carrier.remove(ROOT); else carrier.put(ROOT, previous);
            tell(player, "unavailable");
            return;
        }
        tell(player, "crossing");
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) return;
        if (!p.getPersistentData().contains(ROOT, 10) || !state(p).getBoolean("pending")) {
            TRANSIT_FALLS.remove(p);
            updraft(p);
            FarRiftWayfinding.followSavedDeparture(p);
            return;
        }
        var data = state(p);
        var level = p.serverLevel();
        String phase = data.getString("phase");
        if (!p.isAlive() || (!phase.equals("enter") && !level.dimension().equals(Level.OVERWORLD))
                || (phase.equals("enter") && !level.dimension().equals(DIMENSION))) {
            TRANSIT_FALLS.remove(p);
            data.remove("pending"); // e.g. a respawn or teleport from another mod
            return;
        }
        BlockPos target = BlockPos.of(data.getLong("target"));
        p.fallDistance = 0;
        p.setDeltaMovement(Vec3.ZERO);
        int age = FarRiftLandingClock.next(data.getInt("wait_ticks"));
        data.putInt("wait_ticks", age);

        double x = target.getX() + .5, z = target.getZ() + .5;
        int envelope = level.getMaxBuildHeight() + 20;
        boolean recenter = p.getY() < envelope - 3 || p.getY() > envelope + 2
            || Math.abs(p.getX()-x) > 1 || Math.abs(p.getZ()-z) > 1;
        // A saved pending transit has no persisted lease. Re-establish its
        // verified envelope once on the new real connection, not on ordinary ticks.
        if (recenter) {
            armTransitFall(p, level, data);
            p.connection.teleport(x, envelope, z, p.getYRot(), p.getXRot());
        } else if (!TRANSIT_FALLS.containsKey(p) && armTransitFall(p, level, data)) {
            p.connection.teleport(x, envelope, z, p.getYRot(), p.getXRot());
        }

        if (!FarRiftLandingClock.sample(age)) return;
        Optional<BlockPos> landing = Optional.empty();
        if (phase.equals("return")) {
            var axis = frameAxis(level, target);
            if (axis.isPresent() && repaired(level, target, axis.get())) {
                landing = pairedLanding(level, target, axis.get(), data, age);
            }
        } else {
            landing = findLanding(level, target, ReturnRoute.spawnPhase(phase) ? 10 : 5);
        }
        if (landing.isPresent()) {
            var at = landing.get();
            TRANSIT_FALLS.remove(p);
            data.remove("pending");
            if (!ReturnRoute.keepsPair(phase)) data.putBoolean("pair", false);
            if (phase.equals("enter")) data.putLong("rift_departure", at.asLong());
            p.connection.teleport(at.getX()+.5, at.getY(), at.getZ()+.5, p.getYRot(), p.getXRot());
            p.fallDistance = 0;
            p.getCooldowns().addCooldown(Items.AMETHYST_SHARD, 20);
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.getX()+.5, at.getY()+1, at.getZ()+.5,
                14, .33, .48, .33, .07);
            level.playSound(null, at, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, .7f, 1.1f);
            if (phase.equals("enter")) {
                FarRiftWayfinding.arrival(p, at);
                if (data.contains("gate", net.minecraft.nbt.Tag.TAG_LONG))
                    dev.riftstrata.encounter.RiftResonance.opened(level.getServer().overworld(), BlockPos.of(data.getLong("gate")));
            } else {
                // All committed returns end that journey's resonance; spawn/keyless returns
                // still keep their original pairing and do not change the travel destination.
                if (data.contains("gate", net.minecraft.nbt.Tag.TAG_LONG))
                    dev.riftstrata.encounter.RiftResonance.closed(level, BlockPos.of(data.getLong("gate")));
                else if (phase.equals("return")) dev.riftstrata.encounter.RiftResonance.closed(level, target);
                tell(p, "returned");
            }
        } else if (FarRiftLandingClock.recover(age)) {
            recover(p, level, data, age);
            // If both previously safe places were erased, the original recovery
            // keeps the actor in the holding envelope. Re-establish one bounded
            // fall lease only on that existing failed-recovery window and actual
            // teleport, never by extending a timer on ordinary player ticks.
            if (p.serverLevel() == level && data.getBoolean("pending")) {
                var lease = TRANSIT_FALLS.get(p);
                if ((lease == null || lease.used() || lease.tick() != level.getServer().getTickCount())
                        && armTransitFall(p, level, data)) {
                    p.setDeltaMovement(Vec3.ZERO);
                    p.fallDistance = 0;
                    p.connection.teleport(x, envelope, z, p.getYRot(), p.getXRot());
                }
            }
        }
    }

    private static void recover(ServerPlayer p, ServerLevel current, CompoundTag data, int age) {
        var server = current.getServer();
        var overworld = server.overworld();
        var emergency = BlockPos.of(data.getLong("safe_overworld"));
        Optional<BlockPos> home = isSafe(overworld, emergency) ? Optional.of(emergency)
            : findLanding(overworld, overworld.getSharedSpawnPos(), 10);
        ServerLevel target = overworld;
        if (home.isEmpty()) {
            var sourceId = ResourceLocation.tryParse(data.getString("source_dimension"));
            if (sourceId != null) {
                var source = server.getLevel(ResourceKey.create(Registries.DIMENSION, sourceId));
                var before = BlockPos.of(data.getLong("source_safe"));
                if (source != null && isSafe(source, before)) {
                    target = source;
                    home = Optional.of(before);
                }
            }
        }
        if (home.isEmpty()) {
            // Concurrent administrative terrain/border changes erased both
            // previously safe places. Retain the bounded holding envelope; do not
            // repeatedly cross dimensions or write emergency terrain.
            if (age % 60 == 0) tell(p, "waiting");
            return;
        }
        BlockPos at = home.get();
        p.teleportTo(target, at.getX()+.5, at.getY(), at.getZ()+.5, p.getYRot(), p.getXRot());
        if (p.serverLevel().dimension().equals(target.dimension())) {
            TRANSIT_FALLS.remove(p);
            data.remove("pending");
            if (target.dimension().equals(Level.OVERWORLD)) {
                var phase = data.getString("phase");
                if (!phase.equals(KEYLESS_SPAWN)) data.putBoolean("pair", false);
                // A return that safely lands at the emergency destination still ends this journey.
                if (!phase.equals("enter") && data.contains("gate", net.minecraft.nbt.Tag.TAG_LONG))
                    dev.riftstrata.encounter.RiftResonance.closed(target, BlockPos.of(data.getLong("gate")));
            }
            p.fallDistance = 0;
            tell(p, "fallback");
        }
    }

    /** No areas or entities scanned: at most six blocks of the current column, only over a visible airstone. */
    private static void updraft(ServerPlayer p) {
        var level = p.serverLevel();
        if (!level.dimension().equals(DIMENSION) || !FarRiftUpdraft.pulse(p.tickCount) || !p.isAlive()
            || p.isSleeping() || p.onGround() || p.isSpectator()
            || p.isFallFlying() || p.isPassenger() || p.isInWaterOrBubble() || p.isInLava() || p.getAbilities().flying) return;
        BlockPos feet = p.blockPosition();
        for (int depth=1; depth<=FarRiftUpdraft.PROBE_DEPTH; depth++) {
            var below = existing(level, feet.below(depth));
            if (below == null) return;
            if (below.isAir()) continue;
            if (below.is(Blocks.AMETHYST_BLOCK)) {
                var support = existing(level, feet.below(depth+1));
                if (support == null || !(support.is(Blocks.END_STONE) || support.is(Blocks.SMOOTH_BASALT))) return;
                Vec3 prior = p.getDeltaMovement();
                double up = FarRiftUpdraft.raise(prior.y);
                if (up > prior.y) {
                    p.setDeltaMovement(prior.x, up, prior.z);
                    p.hurtMarked = true;
                    p.fallDistance = 0;
                }
                level.sendParticles(ParticleTypes.GLOW, feet.getX()+.5, feet.getY(), feet.getZ()+.5,
                    2, .16, .12, .16, 0);
            }
            return; // first non-air, not a volume scan
        }
    }

    /** Local shard gesture only: inspect a four-block envelope without generating or loading terrain. */
    public static Optional<BlockPos> nearbyFrame(ServerLevel level, BlockPos feet) {
        if (!level.dimension().equals(Level.OVERWORLD)) return Optional.empty();
        BlockPos best = null;
        double nearest = 16.01;
        for (BlockPos probe : BlockPos.betweenClosed(feet.offset(-4, -2, -4), feet.offset(4, 2, 4))) {
            double distance = probe.distSqr(feet);
            if (distance >= nearest || frameAxis(level, probe).isEmpty()) continue;
            best = probe.immutable();
            nearest = distance;
        }
        return Optional.ofNullable(best);
    }

    public enum ResonanceFrame { UNLOADED, DAMAGED, REPAIRED }

    /** Reads only the same finite repaired-ring proof used for actual entry. */
    public static ResonanceFrame resonanceFrame(ServerLevel level, BlockPos center) {
        if (!Level.OVERWORLD.equals(level.dimension()) || level.isOutsideBuildHeight(center)
            || !level.getWorldBorder().isWithinBounds(center)) return ResonanceFrame.DAMAGED;
        for (BlockPos p : new BlockPos[]{center, center.east(2), center.west(2), center.north(2), center.south(2)}) {
            if (level.getChunkSource().getChunkNow(p.getX() >> 4,p.getZ() >> 4) == null)
                return ResonanceFrame.UNLOADED;
        }
        var axis = frameAxis(level,center);
        return axis.isPresent() && repaired(level,center,axis.get()) ? ResonanceFrame.REPAIRED : ResonanceFrame.DAMAGED;
    }

    static Optional<Direction.Axis> frameAxis(ServerLevel level, BlockPos center) {
        return frameAxis(center, pos -> existing(level, pos));
    }

    static Optional<Direction.Axis> frameAxis(BlockPos center, Function<BlockPos, BlockState> read) {
        var lodestone = read.apply(center);
        if (lodestone == null || !lodestone.is(Blocks.LODESTONE)) return Optional.empty();
        var cap = read.apply(center.above(3));
        if (cap == null || !cap.is(Blocks.AMETHYST_BLOCK)) return Optional.empty();
        for (Direction.Axis axis : new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z}) {
            if (cutCopperSupport(read.apply(side(center, axis, -2, 1)))
                && cutCopperSupport(read.apply(side(center, axis, 2, 1)))) return Optional.of(axis);
        }
        return Optional.empty();
    }

    // The naturally placed cut-copper brackets weather unless a player waxes them.
    // Stairs/slabs and other copper shapes still do not match the original frame.
    public static boolean cutCopperSupport(BlockState s) {
        return s != null && (s.is(Blocks.CUT_COPPER) || s.is(Blocks.EXPOSED_CUT_COPPER)
            || s.is(Blocks.WEATHERED_CUT_COPPER) || s.is(Blocks.OXIDIZED_CUT_COPPER)
            || s.is(Blocks.WAXED_CUT_COPPER) || s.is(Blocks.WAXED_EXPOSED_CUT_COPPER)
            || s.is(Blocks.WAXED_WEATHERED_CUT_COPPER) || s.is(Blocks.WAXED_OXIDIZED_CUT_COPPER));
    }

    private static BlockPos side(BlockPos center, Direction.Axis axis, int side, int height) {
        return center.offset(axis == Direction.Axis.X ? side : 0, height, axis == Direction.Axis.Z ? side : 0);
    }

    static boolean repaired(ServerLevel level, BlockPos center, Direction.Axis axis) {
        return matches(level, side(center, axis, -2, 2), Blocks.CRYING_OBSIDIAN)
            && matches(level, side(center, axis, 2, 2), Blocks.CRYING_OBSIDIAN);
    }

    private static boolean matches(ServerLevel level, BlockPos p, net.minecraft.world.level.block.Block block) {
        BlockState s = existing(level, p);
        return s != null && s.is(block);
    }

    /** Never fall through to Level.getBlockState on an unloaded column. */
    static BlockState existing(ServerLevel level, BlockPos p) {
        if (level.isOutsideBuildHeight(p) || !level.getWorldBorder().isWithinBounds(p)) return null;
        var chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(p);
    }

    private static boolean safeFloor(BlockGetter level, BlockPos floorPos, BlockState floor) {
        return floor.getFluidState().isEmpty() && floor.isFaceSturdy(level, floorPos, Direction.UP)
            && !floor.is(Blocks.MAGMA_BLOCK) && !floor.is(Blocks.CACTUS)
            && !floor.is(Blocks.CAMPFIRE) && !floor.is(Blocks.SOUL_CAMPFIRE);
    }

    static boolean isSafe(ServerLevel level, BlockPos at) {
        var feet = existing(level, at);
        var head = existing(level, at.above());
        var floorPos = at.below();
        var floor = existing(level, floorPos);
        return feet != null && feet.isAir() && head != null && head.isAir() && floor != null
            && safeFloor(level, floorPos, floor);
    }

    private enum LandingStatus { SAFE, UNSAFE, UNKNOWN }
    private static final int RETURN_STAND_WAIT = 40;
    private static final int RETURN_APRON_RADIUS = 4;
    private static final int RETURN_APRON_STEPS = 4;
    private static final Direction[] APRON_DIRECTIONS = {Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.NORTH};
    private static final int[] APRON_OFFSETS = {0, -1, 1};
    private static final int[] APRON_SIGNS = {1, -1};

    /** One local sample only; a native support shape must not ask the live
     * level for an unloaded neighbour. Unknown reads are memoized as null,
     * and an unavailable context can never establish a safe support face. */
    private static final class ReturnReadView implements BlockGetter {
        private final ServerLevel level;
        private final BlockPos center;
        private final int radius;
        private final Map<BlockPos,BlockState> blocks;
        private boolean unknown;

        ReturnReadView(ServerLevel level, BlockPos center, int radius, Map<BlockPos,BlockState> blocks) {
            this.level = level; this.center = center; this.radius = radius; this.blocks = blocks;
        }

        BlockState read(BlockPos at) {
            if (Math.max(Math.abs(at.getX()-center.getX()), Math.abs(at.getZ()-center.getZ())) > radius
                    || Math.abs(at.getY()-center.getY()) > 2) return null;
            if (!blocks.containsKey(at)) blocks.put(at.immutable(), existing(level, at));
            return blocks.get(at);
        }
        void beginProbe() { unknown = false; }
        boolean unknown() { return unknown; }
        @Override public BlockState getBlockState(BlockPos at) {
            var state = read(at);
            if (state != null) return state;
            unknown = true;
            return Blocks.AIR.defaultBlockState();
        }
        @Override public FluidState getFluidState(BlockPos at) { return getBlockState(at).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos at) {
            // No support proof can depend on a missing/non-read block entity.
            unknown = true;
            return null;
        }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }

    private static LandingStatus returnStatus(ServerLevel level, ReturnReadView view, BlockPos at) {
        BlockPos headPos = at.above(), floorPos = at.below();
        if (level.isOutsideBuildHeight(at) || level.isOutsideBuildHeight(headPos)
                || level.isOutsideBuildHeight(floorPos) || !level.getWorldBorder().isWithinBounds(at))
            return LandingStatus.UNSAFE;
        var feet = view.read(at); var head = view.read(headPos); var floor = view.read(floorPos);
        if (feet == null || head == null || floor == null) return LandingStatus.UNKNOWN;
        if (!feet.isAir() || !head.isAir() || !floor.getFluidState().isEmpty()
                || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CACTUS)
                || floor.is(Blocks.CAMPFIRE) || floor.is(Blocks.SOUL_CAMPFIRE)) return LandingStatus.UNSAFE;
        view.beginProbe();
        boolean supported = safeFloor(view, floorPos, floor);
        return view.unknown() ? LandingStatus.UNKNOWN : supported ? LandingStatus.SAFE : LandingStatus.UNSAFE;
    }

    /** Only a return authenticated to the original repaired ring uses this
     * path. A neighbouring saved stand can be naturally unloaded on tick 5;
     * do not confuse that with damage and take the ring's roof height instead. */
    private static Optional<BlockPos> pairedLanding(ServerLevel level, BlockPos gate, Direction.Axis axis,
            CompoundTag travel, int age) {
        if (!travel.contains("pair", Tag.TAG_BYTE) || !travel.getBoolean("pair")
                || !travel.contains("gate", Tag.TAG_LONG) || !travel.contains("target", Tag.TAG_LONG)
                || travel.getLong("gate") != gate.asLong() || travel.getLong("target") != gate.asLong())
            return Optional.empty();
        // Shared only for this sample. The two views retain distinct fixed
        // spatial domains (near the saved stand, then the local ring apron).
        Map<BlockPos,BlockState> reads = new HashMap<>();
        if (travel.contains("stand", Tag.TAG_LONG)) {
            BlockPos stand = BlockPos.of(travel.getLong("stand"));
            if (stand.distSqr(gate) <= 100) {
                LandingStatus status = returnStatus(level, new ReturnReadView(level, stand, 1, reads), stand);
                if (status == LandingStatus.SAFE) return Optional.of(stand);
                if (status == LandingStatus.UNKNOWN && age < RETURN_STAND_WAIT) return Optional.empty();
            }
        }
        return findReturnApron(level, gate, axis, reads);
    }

    private record ApronNode(BlockPos feet, BlockPos landing, int steps) {}

    /** Search only the repaired aperture's front/back and a 9x9x3 foot
     * domain. A landing has a non-injurious connected local exit beyond the
     * ring (two to four ordinary steps, turns or one-block rise/descent with
     * clearance). Unknown cells are not walkable. Never use a heightmap roof. */
    private static Optional<BlockPos> findReturnApron(ServerLevel level, BlockPos gate, Direction.Axis axis,
            Map<BlockPos,BlockState> reads) {
        if (axis != Direction.Axis.X && axis != Direction.Axis.Z) return Optional.empty();
        var view = new ReturnReadView(level, gate, RETURN_APRON_RADIUS, reads);
        Map<BlockPos,LandingStatus> status = new HashMap<>();
        var queue = new ArrayDeque<ApronNode>();
        Set<BlockPos> visited = new HashSet<>();
        Function<BlockPos,Boolean> safe = at -> status.computeIfAbsent(at, p -> returnStatus(level, view, p)) == LandingStatus.SAFE;
        for (int dy : APRON_OFFSETS) for (int sign : APRON_SIGNS) for (int side : APRON_OFFSETS) {
            BlockPos at = axis == Direction.Axis.X ? gate.offset(side,dy,sign) : gate.offset(sign,dy,side);
            if (safe.apply(at) && visited.add(at)) queue.addLast(new ApronNode(at,at,0));
        }
        while (!queue.isEmpty()) {
            ApronNode node = queue.removeFirst(); BlockPos at = node.feet();
            if (apronDistance(gate, at) >= 3 && node.steps() >= 2) return Optional.of(node.landing());
            if (node.steps() == RETURN_APRON_STEPS) continue;
            for (Direction direction : APRON_DIRECTIONS) for (int dy : APRON_OFFSETS) {
                BlockPos next = at.relative(direction).offset(0,dy,0);
                if (visited.contains(next) || apronDistance(gate, next) > RETURN_APRON_RADIUS
                        || Math.abs(next.getY()-gate.getY()) > 1 || !safe.apply(next)) continue;
                // Feet/head and support are already safe at both ends. A jump
                // up needs extra clearance at the old column; a descent needs
                // the old-height head clear in the new column. Never drop >1.
                BlockState clearance = dy < 0 ? view.read(next.above(2)) : dy > 0 ? view.read(at.above(2)) : null;
                if (dy != 0 && (clearance == null || !clearance.isAir())) continue;
                visited.add(next);
                queue.addLast(new ApronNode(next,node.landing(),node.steps()+1));
            }
        }
        return Optional.empty();
    }

    private static int apronDistance(BlockPos a, BlockPos b) {
        return Math.max(Math.abs(a.getX()-b.getX()), Math.abs(a.getZ()-b.getZ()));
    }

    static Optional<BlockPos> findLanding(ServerLevel level, BlockPos center, int radius) {
        for (int r = 0; r <= radius; r++) for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (Math.max(Math.abs(dx),Math.abs(dz)) != r) continue;
            int x = center.getX()+dx, z = center.getZ()+dz;
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            var at = new BlockPos(x, y, z);
            if (isSafe(level, at)) return Optional.of(at);
        }
        return Optional.empty();
    }
}
