package dev.riftstrata.world.wildlife;

import dev.riftstrata.Riftstrata;
import dev.riftstrata.world.stealth.SoundMemory;
import dev.riftstrata.world.relics.WildRelics;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.VanillaGameEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Existing loaded wildlife reacts to the ordinary player's real actions.
 * No births, no forced targets, no block changes, no fake tracks.
 * A low-frequency player-local accepted movement fallback does not emit game events.
 * The native encounter scheduler and natural population cap remain authoritative.
 */
@Mod.EventBusSubscriber(modid=Riftstrata.ID)
public final class EverydayWildContact {
    private enum Action { CHOP, WATER, WALK }
    private static final int INTERVAL=160;
    // Each action can probe once per interval. A miss cannot silence another action.
    // Successful contact replaces the entire gate, invalidating queued siblings.
    private static final class Gate {
        private final long[] next=new long[Action.values().length];
        Gate(long start){ java.util.Arrays.fill(next,start); }
        boolean reserve(Action action,long now){
            int slot=action.ordinal();
            if(now<next[slot])return false;
            next[slot]=now+INTERVAL;
            return true;
        }
    }
    // A four-tick sample uses vanilla's server-accepted ground movement stats.
    // No persistent player data and no extra entity probe lane.
    private static final int WALK_SAMPLE_INTERVAL=4;
    private record WalkSample(ServerPlayer player,ServerLevel level,long tick,Vec3 position,BlockPos floor,int walk,int sprint,int crouch){}
    private static final Map<UUID,WalkSample> WALK_SAMPLES=new HashMap<>();
    private static final Map<UUID,Gate> NEXT = new HashMap<>();
    private static final Map<LongNightBeast,Long> LAST_ACTOR = new WeakHashMap<>();
    private static final int RADIUS=12, MAX_ACTORS=8;
    private EverydayWildContact() {}

    private static boolean allowed(ServerPlayer p) {
        var l=p.serverLevel();
        return l.dimension().equals(Level.OVERWORLD)&&p.isAlive()&&!p.isRemoved()
            &&!p.isCreative()&&!p.isSpectator()&&!(p instanceof FakePlayer)
            &&p.connection!=null&&p.connection.isAcceptingMessages()
            &&l.getDifficulty()!=Difficulty.PEACEFUL&&l.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
            &&l.getServer().isSameThread()&&l.getServer().getPlayerList().getPlayer(p.getUUID())==p;
    }
    private static Gate reserve(ServerPlayer p,Action action) {
        long now=p.serverLevel().getGameTime();
        Gate gate=NEXT.computeIfAbsent(p.getUUID(),id->new Gate(now));
        return gate.reserve(action,now)?gate:null;
    }
    private static void cooldown(ServerPlayer p) {
        NEXT.put(p.getUUID(),new Gate(p.serverLevel().getGameTime()+INTERVAL));
        WALK_SAMPLES.remove(p.getUUID());
    }
    private static boolean current(ServerPlayer p,ServerLevel l,Gate g) {
        return allowed(p)&&p.level()==l&&NEXT.get(p.getUUID())==g;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void chopped(BlockEvent.BreakEvent e) {
        // Like FirstTrail, verify actual log removal and the player's mined stat,
        // including the first log obtained by hand before crafting a tool.
        if(!(e.getPlayer() instanceof ServerPlayer p)||!allowed(p)||e.getLevel()!=p.level()
            ||!e.getState().is(BlockTags.LOGS))return;
        var l=p.serverLevel();var at=e.getPos().immutable();var original=e.getState().getBlock();
        var stat=Stats.BLOCK_MINED.get(original);int before=p.getStats().getValue(stat);
        Gate g=reserve(p,Action.CHOP);if(g==null)return;
        var server=l.getServer();long now=l.getGameTime();UUID who=p.getUUID();
        server.tell(new TickTask(server.getTickCount(),()-> {
            var actual=server.getPlayerList().getPlayer(who);
            if(actual==null||!current(actual,l,g)||e.isCanceled()||l.getGameTime()>now+10
                ||actual.distanceToSqr(Vec3.atCenterOf(at))>36||actual.getStats().getValue(stat)<=before)return;
            var c=l.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
            if(c!=null&& !c.getBlockState(at).is(original)) respond(l,actual,Vec3.atCenterOf(at),Action.CHOP);
        }));
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void filled(FillBucketEvent e) {
        if(!(e.getEntity() instanceof ServerPlayer p)||!allowed(p)||e.getLevel()!=p.level()
            ||!e.getEmptyBucket().is(Items.BUCKET)||!(e.getTarget() instanceof BlockHitResult hit))return;
        var l=p.serverLevel();var at=hit.getBlockPos().immutable();
        var c=l.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        if(c==null||!c.getFluidState(at).is(FluidTags.WATER)||!c.getFluidState(at).isSource())return;
        // Source water is established before vanilla removes it. The real bucket-use
        // statistic establishes successful fill, including a normal full-inventory drop.
        var stat=Stats.ITEM_USED.get(Items.BUCKET);int before=p.getStats().getValue(stat);
        Gate g=reserve(p,Action.WATER);if(g==null)return;
        var server=l.getServer();long now=l.getGameTime();UUID who=p.getUUID();
        server.tell(new TickTask(server.getTickCount(),()->{
            var actual=server.getPlayerList().getPlayer(who);
            if(actual==null||!current(actual,l,g)||e.isCanceled()||l.getGameTime()>now+10
                ||actual.distanceToSqr(Vec3.atCenterOf(at))>36||actual.getStats().getValue(stat)<=before)return;
            respond(l,actual,Vec3.atCenterOf(at),Action.WATER);
        }));
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void walked(VanillaGameEvent e) {
        // Native footstep emission, not arbitrary 16-block section boundaries.
        // Reject ordinary event traffic before reserving a player-local probe.
        if(e.getVanillaEvent()!=GameEvent.STEP||!(e.getLevel() instanceof ServerLevel l)
            ||!(e.getCause() instanceof ServerPlayer p)||p.level()!=l||!l.isNight()||!allowed(p)
            ||!ordinaryStep(p))return;
        var affected=e.getContext().affectedState();
        // Native emission supplies the actual support BlockState and the
        // player's current position. A null-state Context.of(player), stale
        // or mismatched support, or wool can never grant this contact.
        var support=loadedStepSupport(p);
        if(affected==null||support==null||!affected.equals(support))return;
        double dx=p.getX()-p.xo,dz=p.getZ()-p.zo,motion=dx*dx+dz*dz;
        if(motion<.0025||motion>2.25||Math.abs(p.getY()-p.yo)>1.25)return;
        Vec3 pos=e.getEventPosition();
        if(!p.position().equals(pos))return;
        Gate g=reserve(p,Action.WALK);if(g==null)return;
        var server=l.getServer();long now=l.getGameTime();UUID who=p.getUUID();
        server.tell(new TickTask(server.getTickCount(),()->{
            var actual=server.getPlayerList().getPlayer(who);
            if(actual==null||!current(actual,l,g)||e.isCanceled()||l.getGameTime()>now+10||!l.isNight()
                ||!ordinaryStep(actual)||actual.position().distanceToSqr(pos)>9||loadedStepSupport(actual)==null)return;
            respond(l,actual,pos,Action.WALK);
        }));
    }
    private static BlockState loadedStepSupport(ServerPlayer p) {
        // Entity.getOnPos() is the vanilla vibration support, including
        // slabs, stairs and other non-full solid footholds. No implicit chunk request.
        var l=p.serverLevel();var at=p.getOnPos();
        if(l.isOutsideBuildHeight(at))return null;
        var c=l.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        if(c==null)return null;
        var state=c.getBlockState(at);
        return state.isAir()||state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)?null:state;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void acceptedWalk(TickEvent.PlayerTickEvent e) {
        if(e.phase!=TickEvent.Phase.END||!(e.player instanceof ServerPlayer p))return;
        var l=p.serverLevel();var id=p.getUUID();long now=l.getGameTime();
        // Stagger across online players; only an existing short sample needs
        // cheap intermediate eligibility checks. No stats or world reads then.
        boolean due=Math.floorMod(now+id.hashCode(),WALK_SAMPLE_INTERVAL)==0;
        var before=WALK_SAMPLES.get(id);
        if(!due&&before==null)return;
        var gate=NEXT.get(id);
        if(!allowed(p)||!l.isNight()||!ordinaryStep(p)||p.hurtTime>0
                ||gate!=null&&now<gate.next[Action.WALK.ordinal()]){
            WALK_SAMPLES.remove(id);return;
        }
        if(!due)return;
        var floor=p.getOnPos().immutable();
        var here=p.position();
        if(!ordinaryFloor(l,floor)){WALK_SAMPLES.remove(id);return;}
        var stats=p.getStats();
        var after=new WalkSample(p,l,now,here,floor,stats.getValue(Stats.CUSTOM.get(Stats.WALK_ONE_CM)),
            stats.getValue(Stats.CUSTOM.get(Stats.SPRINT_ONE_CM)),stats.getValue(Stats.CUSTOM.get(Stats.CROUCH_ONE_CM)));
        // Always consume the baseline even for a miss, a reset or a rejected cue.
        WALK_SAMPLES.put(id,after);
        if(before==null||before.player()!=p||before.level()!=l||now-before.tick()!=WALK_SAMPLE_INTERVAL)return;
        long walk=(long)after.walk()-before.walk(),sprint=(long)after.sprint()-before.sprint();
        long distance=walk+sprint;
        double dx=here.x-before.position().x,dz=here.z-before.position().z,motion=dx*dx+dz*dz;
        // This fallback covers short ordinary near-horizontal travel only;
        // native STEP still handles its original admitted action.
        if(walk<0||sprint<0||after.crouch()!=before.crouch()||distance<5||distance>150
                ||!(motion>=.0025&&motion<=2.25)||Math.abs(here.y-before.position().y)>.125
                ||Math.sqrt(motion)*100>distance+4||floor.getY()!=before.floor().getY()
                ||Math.abs(floor.getX()-before.floor().getX())>2||Math.abs(floor.getZ()-before.floor().getZ())>2)return;
        // At most 3x3 support cells in the actual short movement envelope.
        // Refuse unloaded, non-full, wet or wool/occluding support. No chunk load.
        for(int x=Math.min(floor.getX(),before.floor().getX());x<=Math.max(floor.getX(),before.floor().getX());x++)
            for(int z=Math.min(floor.getZ(),before.floor().getZ());z<=Math.max(floor.getZ(),before.floor().getZ());z++)
                if(!ordinaryFloor(l,new BlockPos(x,floor.getY(),z)))return;
        // Native STEP and accepted movement share exactly the same WALK lane.
        // Respond immediately on this verified server tick; no fabricated STEP.
        if(reserve(p,Action.WALK)==null)return;
        respond(l,p,here,Action.WALK);
    }
    private static boolean ordinaryFloor(ServerLevel l,BlockPos floor) {
        if(l.isOutsideBuildHeight(floor))return false;
        var c=l.getChunkSource().getChunkNow(floor.getX()>>4,floor.getZ()>>4);
        if(c==null)return false;
        var state=c.getBlockState(floor);
        return !state.isAir()&&state.getFluidState().isEmpty()&&!state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)
            &&state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,floor);
    }
    private static boolean ordinaryStep(ServerPlayer p) {
        // Keep the same physical and ordinary-survival gates at emission AND
        // response. The existing quiet copper bell also suppresses this cue.
        return !p.isCrouching()&&!p.isSleeping()&&!p.isPassenger()&&!p.isFallFlying()
            &&!p.getAbilities().flying&&!p.isInWater()&&p.onGround()
            &&WildRelics.movementNoiseMultiplier(p)>=1;
    }
    // A moving threat can warn a stationary listener too. Reuse only the
    // ordinary survival/quiet rules; this neither emits nor claims a STEP.
    static boolean ordinaryNightListener(ServerPlayer p) {
        return allowed(p)&&p.gameMode.getGameModeForPlayer()==net.minecraft.world.level.GameType.SURVIVAL
            &&ordinaryStep(p)&&p.hurtTime==0&&!p.isInvisible()&&loadedStepSupport(p)!=null;
    }
    @SubscribeEvent public static void teleport(EntityTeleportEvent e) {
        if(e.getEntity() instanceof ServerPlayer p&&allowed(p))
            cooldown(p);
    }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        if(e.getEntity() instanceof ServerPlayer p&&!(p instanceof FakePlayer))
            cooldown(p);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){NEXT.remove(e.getEntity().getUUID());WALK_SAMPLES.remove(e.getEntity().getUUID());}
    @SubscribeEvent public static void clone(PlayerEvent.Clone e){
        if(e.getEntity() instanceof ServerPlayer p&&!(p instanceof FakePlayer))
            cooldown(p);
    }
    @SubscribeEvent public static void stop(net.minecraftforge.event.server.ServerStoppedEvent e){NEXT.clear();LAST_ACTOR.clear();WALK_SAMPLES.clear();}

    private static boolean eligible(LongNightBeast mob,Action action,Vec3 origin,long now){
        if(!mob.isAlive()||mob.isNoAi()||mob.getTarget()!=null||mob.preparing()||mob.recovering()
            ||mob.hurtTime>0||mob.isPassenger()||mob.position().distanceToSqr(origin)>RADIUS*RADIUS
            ||LAST_ACTOR.getOrDefault(mob,Long.MIN_VALUE)>now-240)return false;
        return switch(action){
            case CHOP -> mob instanceof LongNightBeast.Wendigo||mob instanceof LongNightBeast.Werewolf;
            case WATER -> mob instanceof LongNightBeast.Drowner;
            // The existing Mimic already reacts to real STEP GameEvents. Do not
            // manufacture duplicate footsteps or start a parallel pursuit.
            case WALK -> mob instanceof LongNightBeast.Wendigo||mob instanceof LongNightBeast.Werewolf
                    ||mob instanceof LongNightBeast.Hag;
        };
    }
    private static void respond(ServerLevel l,ServerPlayer p,Vec3 origin,Action action){
        long now=l.getGameTime();var candidates=new ArrayList<LongNightBeast>(MAX_ACTORS);
        l.getEntities(EntityTypeTest.forClass(LongNightBeast.class),new AABB(origin,origin).inflate(RADIUS,5,RADIUS),
            m->eligible(m,action,origin,now),candidates,MAX_ACTORS);
        candidates.sort(Comparator.comparingDouble(m->m.position().distanceToSqr(origin)));
        for(var mob:candidates){
            // Inspect only the finite preloaded ray envelope before the existing wool
            // occlusion test; never ask vanilla DDA for an absent chunk.
            if(!loadedRay(l,origin,mob.getEyePosition())||SoundMemory.occludedByWool(l,origin,mob.getEyePosition()))continue;
            // Natural acoustics remain unchanged for chopping/water. The added
            // walking response must not disclose an actor through a solid wall.
            // Guard the whole actual eye ray before native LOS may query it.
            if(action==Action.WALK&&(!loadedRay(l,p.getEyePosition(),mob.getEyePosition())||!mob.hasLineOfSight(p)))continue;
            if(action==Action.WATER&&!actualWaterRipple(l,mob))continue;
            String cue=mob instanceof LongNightBeast.Wendigo?"breath":mob instanceof LongNightBeast.Werewolf?"growl":
                mob instanceof LongNightBeast.Hag?"hum":"reverse";
            cooldown(p);
            mob.getLookControl().setLookAt(origin.x,origin.y,origin.z,25,25);
            mob.cue(cue,.47f);
            LAST_ACTOR.put(mob,now);
            return;
        }
    }
    private static boolean actualWaterRipple(ServerLevel l,LongNightBeast mob){
        // A real Drowner has to be wet or standing by its current shallow-water
        // habitat. The particles originate on actual water, never an arbitrary shore.
        BlockPos at=mob.blockPosition();BlockPos water=mob.isInWater()?at:LongNightHabitat.nearbyShallowWater(l,at);
        if(water==null)return false;
        for(int dy=0;dy<=2;dy++){
            BlockPos cell=water.above(dy);if(l.isOutsideBuildHeight(cell.above()))return false;
            var c=l.getChunkSource().getChunkNow(cell.getX()>>4,cell.getZ()>>4);
            if(c==null)return false;
            var fluid=c.getFluidState(cell);
            if(!fluid.is(FluidTags.WATER))return false;
            if(c.getFluidState(cell.above()).is(FluidTags.WATER))continue;
            double y=cell.getY()+fluid.getHeight(l,cell)+.015;
            var center=Vec3.atCenterOf(cell);
            // Match the actual Drowner's reverse ripple convention. Each
            // count-zero packet has exact velocity, not random spread.
            Vec3 back=mob.position().subtract(new Vec3(mob.xo,mob.yo,mob.zo)).multiply(-1,0,-1);
            double motion=back.horizontalDistanceSqr();
            if(!(motion>=.0001&&motion<=1.0))back=mob.getLookAngle().multiply(-1,0,-1);
            if(!(back.horizontalDistanceSqr()>=.0001))
                back=Vec3.directionFromRotation(0,mob.getYRot()).multiply(-1,0,-1);
            back=back.normalize();
            // All three origins remain inside the already verified water cell.
            for(int i=0;i<3;i++){
                double side=(i-1)*.19;
                l.sendParticles(ParticleTypes.BUBBLE_POP,center.x+side*back.z,y,center.z-side*back.x,
                    0,back.x*.12,.015,back.z*.12,1);
            }
            return true;
        }
        return false;
    }
    private static boolean loadedRay(ServerLevel l,Vec3 a,Vec3 b){
        BlockPos x=BlockPos.containing(a),z=BlockPos.containing(b);
        for(int cx=(Math.min(x.getX(),z.getX())-1)>>4;cx<=((Math.max(x.getX(),z.getX())+1)>>4);cx++)
            for(int cz=(Math.min(x.getZ(),z.getZ())-1)>>4;cz<=((Math.max(x.getZ(),z.getZ())+1)>>4);cz++)
                if(l.getChunkSource().getChunkNow(cx,cz)==null)return false;
        return true;
    }
}
