package dev.riftstrata.world;

import dev.riftstrata.Eater;
import dev.riftstrata.Riftstrata;
import dev.riftstrata.encounter.EncounterScheduler;
import dev.riftstrata.world.reshape.AdaptiveSurfacePiece;
import dev.riftstrata.world.reshape.NativeCorruptionRifts;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

/** A placeable-by-worldgen only seal; interruption does not consume it. */
@Mod.EventBusSubscriber(modid = Riftstrata.ID)
public final class CorruptionSeal extends Block {
    private static final ResourceLocation RIFT = new ResourceLocation(Riftstrata.ID, "corruption_rift");
    private static final BlockPos TEMPLATE_SEAL = new BlockPos(15, 2, 13);
    // The modern aliases preserve the original typed core translated by (45,8,48).
    private static final BlockPos COMPLEX_SEAL = TEMPLATE_SEAL.offset(45,8,48);
    private static final BlockPos COMPLEX_FAR = new BlockPos(120,44,120);
    private static final BooleanProperty SPENT = BooleanProperty.create("spent");
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, Riftstrata.ID);
    private static final net.minecraftforge.registries.RegistryObject<Block> SEAL =
        BLOCKS.register("corruption_seal", CorruptionSeal::new);
    private static final EncounterScheduler SCHEDULER =
        new EncounterScheduler("riftstrata_corruption_seal", new EncounterRules(), 400);

    // No BlockItem: no new inventory stack, recipe or required equipment.
    public static void register(IEventBus bus) { BLOCKS.register(bus); }

    private CorruptionSeal() {
        super(BlockBehaviour.Properties.of().strength(2.4F).sound(SoundType.AMETHYST)
            .lightLevel(state -> state.getValue(SPENT) ? 2 : 9));
        registerDefaultState(stateDefinition.any().setValue(SPENT, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SPENT);
    }

    @Override public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                           InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator()) return InteractionResult.PASS;
        if (level instanceof ServerLevel server) {
            if (state.getValue(SPENT)) {
                show(player, "corruption.spent");
                return InteractionResult.CONSUME;
            }
            String blocked = blockingReason(server, player, pos);
            if (blocked != null || !SCHEDULER.requestAt(server, player, pos)) {
                show(player, blocked == null ? "corruption.request_wait" : blocked);
                return InteractionResult.CONSUME;
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.level instanceof ServerLevel level
                && level.dimension().equals(Level.OVERWORLD)) SCHEDULER.tick(level);
    }

    @SubscribeEvent public static void onRemoval(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity().getType() == Riftstrata.EATER.get()) {
            Entity.RemovalReason reason = event.getEntity().getRemovalReason();
            if (reason == Entity.RemovalReason.KILLED || reason == Entity.RemovalReason.DISCARDED)
                SCHEDULER.finish(level, event.getEntity().getUUID());
        }
    }

    private static void show(Player player, String key) {
        player.displayClientMessage(Component.translatable("riftstrata." + key), true);
    }

    private static boolean eligible(ServerLevel level, Player player) {
        return level.dimension().equals(Level.OVERWORLD) && level.getDifficulty() != Difficulty.PEACEFUL
            && player.isAlive() && !player.isSpectator();
    }

    private static boolean insideLoadedRift(ServerLevel world, BlockPos site) {
        var structure = world.registryAccess().registryOrThrow(Registries.STRUCTURE).get(RIFT);
        var chunks = world.getChunkSource();
        var at = chunks.getChunkNow(site.getX() >> 4, site.getZ() >> 4);
        if (structure == null || at == null) return false;

        // StructureManager's reference traversal can request a start chunk. Read only cached FULL chunks.
        var references = at.getReferencesForStructure(structure);
        if (references.isEmpty() || references.size() > 4) return false;
        // A modern authored seal under overlapping references cannot be
        // accepted through the legacy branch merely because of iterator order.
        if(references.size()>1)for(var it=references.iterator();it.hasNext();){
            long ref=it.nextLong();var c=chunks.getChunkNow(ChunkPos.getX(ref),ChunkPos.getZ(ref));
            if(c==null)continue;var candidate=c.getStartForStructure(structure);
            if(candidate!=null&&candidate.isValid()&&candidate.getPieces().size()==1
                    &&candidate.getPieces().get(0) instanceof AdaptiveSurfacePiece p
                    &&("purple_complex_w".equals(p.nativeFamily())||"purple_complex_e".equals(p.nativeFamily()))
                    &&p.authoredBox()!=null&&p.authoredBox().isInside(site))return false;
        }
        for (var it = references.iterator(); it.hasNext();) {
            long ref = it.nextLong();
            var startChunk = chunks.getChunkNow(ChunkPos.getX(ref), ChunkPos.getZ(ref));
            if (startChunk == null) continue;
            var start = startChunk.getStartForStructure(structure);
            if (start == null || !start.isValid() || start.getPieces().size() != 1
                    || !(start.getPieces().get(0) instanceof PoolElementStructurePiece piece)) continue;
            if(piece instanceof AdaptiveSurfacePiece adaptive
                    && ("purple_complex_w".equals(adaptive.nativeFamily())||"purple_complex_e".equals(adaptive.nativeFamily()))){
                // A disjoint modern owner cannot suppress a genuine legacy
                // seal merely because its reference is iterated first.
                var authored=adaptive.authoredBox();
                if(authored==null||!authored.isInside(site))continue;
                return references.size()==1&&modernSeal(world,site,structure,start,adaptive,ref);
            }
            var bounds = piece.getBoundingBox();
            if (bounds.getXSpan() > 31 || bounds.getYSpan() > 28 || bounds.getZSpan() > 31
                    || !bounds.isInside(site)) continue;
            BlockPos canonical = StructureTemplate.transform(TEMPLATE_SEAL, Mirror.NONE, piece.getRotation(), BlockPos.ZERO)
                .offset(piece.getPosition());
            if (!canonical.equals(site)) continue;
            for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++)
                for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++)
                    if (chunks.getChunkNow(x, z) == null) return false;
            return true;
        }
        return false;
    }

    /** Exact modern native source, not the expanded logical bounding box. No chunk requests. */
    private static boolean modernSeal(ServerLevel world,BlockPos site,Structure structure,StructureStart start,
                                      AdaptiveSurfacePiece piece,long ref){
        if(!world.dimension().equals(Level.OVERWORLD)||structure.getClass()!=NativeCorruptionRifts.class
                ||start.getStructure()!=structure||!start.getChunkPos().equals(new ChunkPos(ref))
                ||!piece.validSurface()||!piece.rootChunk().equals(start.getChunkPos()))return false;
        String asset=switch(piece.nativeFamily()){
            case "purple_complex_w" -> "riftstrata:world/corruption/rift_complex_0";
            case "purple_complex_e" -> "riftstrata:world/corruption/rift_complex_1";
            default -> "";
        };
        if(asset.isEmpty()||!asset.equals(piece.templateId())
                ||!RIFT.toString().equals(piece.structureId())||!piece.world(COMPLEX_SEAL).equals(site)
                ||!piece.ownsTemplateCell(COMPLEX_SEAL))return false;
        var authored=piece.authoredBox();var near=piece.world(BlockPos.ZERO);var far=piece.world(COMPLEX_FAR);
        if(authored.getXSpan()!=121||authored.getYSpan()!=45||authored.getZSpan()!=121
                ||authored.minX()!=Math.min(near.getX(),far.getX())||authored.maxX()!=Math.max(near.getX(),far.getX())
                ||authored.minY()!=near.getY()||authored.maxY()!=far.getY()
                ||authored.minZ()!=Math.min(near.getZ(),far.getZ())||authored.maxZ()!=Math.max(near.getZ(),far.getZ())
                ||!authored.isInside(site))return false;
        // Only the seal and its existing collision/liquid clearance +/-1 XZ
        // need resident exact writer witnesses. Requiring all 121x121 rooms
        // resident would make a normal small simulation-distance visit fail.
        var chunks=world.getChunkSource();
        for(int x=(site.getX()-1)>>4;x<=(site.getX()+1)>>4;x++)
            for(int z=(site.getZ()-1)>>4;z<=(site.getZ()+1)>>4;z++){
                var local=chunks.getChunkNow(x,z);
                if(local==null||!piece.loadedWitness(world,local)
                        ||!clearSealOwner(world,local,structure,start,site))return false;
            }
        var at=chunks.getChunkNow(site.getX()>>4,site.getZ()>>4);
        return at!=null&&at.getBlockState(site).is(SEAL.get());
    }

    /** Reject unresolved or overlapping foreign native ownership within only
     * the already-resident clearance tiles. Preserve nonoverlapping known
     * starts, do not load their roots or infer absence. */
    private static boolean clearSealOwner(ServerLevel world,LevelChunk chunk,Structure own,StructureStart start,BlockPos site){
        var registry=world.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var refs=chunk.getAllReferences();var starts=chunk.getAllStarts();
        if(refs.size()>16||starts.size()>16)return false;
        int count=0;
        for(var row:refs.entrySet()){
            var type=row.getKey();var ids=row.getValue();
            if(registry.getKey(type)==null||ids.size()>16||(count+=ids.size())>32)return false;
            if(type==own){if(ids.size()!=1||!ids.contains(start.getChunkPos().toLong()))return false;continue;}
            for(var it=ids.iterator();it.hasNext();){
                long ref=it.nextLong();var c=world.getChunkSource().getChunkNow(ChunkPos.getX(ref),ChunkPos.getZ(ref));
                if(c==null)return false;
                var other=c.getStartForStructure(type);
                if(other==null||!other.isValid()||other.getStructure()!=type||!other.getChunkPos().equals(c.getPos())
                        ||sealOverlap(other,site))return false;
            }
        }
        for(var row:starts.entrySet()){
            var type=row.getKey();var other=row.getValue();
            if(other==null||!other.isValid())continue; // native local known absence
            if(registry.getKey(type)==null||other.getStructure()!=type||!other.getChunkPos().equals(chunk.getPos()))return false;
            if(type==own){if(other!=start)return false;continue;}
            if(sealOverlap(other,site))return false;
        }
        return true;
    }
    private static boolean sealOverlap(StructureStart other,BlockPos p){
        var b=other.getBoundingBox();
        return b.minX()<=p.getX()+1&&b.maxX()>=p.getX()-1
                &&b.minZ()<=p.getZ()+1&&b.maxZ()>=p.getZ()-1
                &&b.minY()<=p.getY()+2&&b.maxY()>=p.getY();
    }

    private static boolean valid(ServerLevel world, Player player, BlockPos site) {
        return blockingReason(world, player, site) == null;
    }

    private static String blockingReason(ServerLevel world, Player player, BlockPos site) {
        if (!world.dimension().equals(Level.OVERWORLD)) return "corruption.overworld";
        if (world.getDifficulty() == Difficulty.PEACEFUL) return "corruption.non_peaceful";
        if (!player.isAlive() || player.isSpectator()) return "corruption.request_wait";
        if (!site.closerToCenterThan(player.position(), 34)) return "corruption.approach";
        if (!insideLoadedRift(world, site)) return "corruption.native_seal";
        BlockState seal = world.getBlockState(site);
        AABB clearance = new AABB(site.above()).inflate(.4, 0, .4).expandTowards(0, 1, 0);
        if (!seal.is(SEAL.get())) return "corruption.native_seal";
        if (seal.getValue(SPENT)) return "corruption.spent";
        if (!world.getWorldBorder().isWithinBounds(clearance)) return "corruption.border";
        if (!world.noCollision(clearance) || world.containsAnyLiquid(clearance)) return "corruption.clear";
        if (!world.getEntitiesOfClass(Eater.class, player.getBoundingBox().inflate(72), eater ->
                eater.getType() == Riftstrata.EATER.get() && eater.isAlive()).isEmpty()) return "corruption.eater_near";
        return null;
    }

    private static final class EncounterRules implements EncounterScheduler.Rules {
        @Override public boolean canStart(ServerLevel level, Player player, boolean manual) {
            // This region's warning starts only through interaction with a generated seal.
            return manual && eligible(level, player);
        }
        @Override public BlockPos findSite(ServerLevel level, Player player) { return null; }
        @Override public void warn(ServerLevel level, Player player, BlockPos site) {
            show(player, "corruption.warning");
            level.sendParticles(ParticleTypes.DRAGON_BREATH, site.getX() + .5, site.getY() + 1.1,
                site.getZ() + .5, 26, .9, .2, .9, .015);
            level.playSound(null, site, SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 2, .6F);
        }
        @Override public Eater spawn(ServerLevel level, Player player, BlockPos site) {
            if (site == null || !valid(level, player, site)) return null;
            Eater eater = Riftstrata.EATER.get().create(level);
            if (eater != null) eater.moveTo(site.getX() + .5, site.getY() + 1.03, site.getZ() + .5, 0, 0);
            return eater;
        }
        @Override public void started(ServerLevel level, Player player, BlockPos site) {
            BlockState state = level.getBlockState(site);
            if (state.is(SEAL.get())) level.setBlock(site, state.setValue(SPENT, true), Block.UPDATE_ALL);
            level.playSound(null, site, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 2, .65F);
        }
        @Override public boolean needsOfflineRefund() { return false; }
        @Override public void refund(Player player) { show(player, "corruption.interrupted"); }
    }
}
