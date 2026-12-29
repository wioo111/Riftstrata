package dev.riftstrata.world.reshape;

import java.util.*;
import java.lang.ref.WeakReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraftforge.event.level.ChunkEvent;

/** Retain only successful exact complex-purple or Royal Court source cells in the supplied
 * native fresh chunk, throughout decoration. The key is a section strongly
 * held by the actual chunk during generation; no timer/eviction/strong world
 * reference. No gameplay or old chunk writes; public proof only after final
 * exact new-chunk readback. A refusal is not a successful witness. */
final class AdaptiveSurfaceFreshRetention {
    private static final org.slf4j.Logger LOG=com.mojang.logging.LogUtils.getLogger();
    private static final int MAX_LOCAL=24576;
    private static final Map<LevelChunkSection,Receipt> LIVE=Collections.synchronizedMap(new WeakHashMap<>());
    private record Receipt(WeakReference<ServerLevel> level,ChunkPos chunk,ChunkPos root,String structure,String signature,Map<ResourceLocation,Set<Long>> refs,int[] keys,BlockState[] states,Map<Integer,CompoundTag> bes,Set<Integer> caches,Set<Integer> defaultLecterns){}
    private static LevelChunkSection section(ChunkAccess c){var s=c.getSections();return s.length==0?null:s[0];}
    private static boolean fresh(ChunkAccess c){return c!=null&&c.getClass()==ProtoChunk.class&&!c.isUpgrading()&&!c.isOldNoiseGeneration()&&!c.getStatus().isOrAfter(ChunkStatus.FULL);}
    private static int key(BlockPos p){return ((p.getY()+64)<<8)|((p.getZ()&15)<<4)|(p.getX()&15);}
    private static BlockPos pos(ChunkPos c,int k){return new BlockPos(c.getMinBlockX()+(k&15),(k>>8)-64,c.getMinBlockZ()+((k>>4)&15));}
    private static Map<ResourceLocation,Set<Long>> references(ServerLevel l,ChunkAccess c){
        var registry=l.registryAccess().registryOrThrow(Registries.STRUCTURE);var out=new HashMap<ResourceLocation,Set<Long>>();int n=0;
        for(var e:c.getAllReferences().entrySet()){
            if(e.getValue().isEmpty())continue;var id=registry.getKey(e.getKey());if(id==null||out.containsKey(id))return null;
            var refs=new HashSet<Long>();for(long v:e.getValue()){if(++n>33)return null;refs.add(v);}
            out.put(id,Set.copyOf(refs));
        }
        return Map.copyOf(out);
    }
    private static boolean owner(ServerLevel l,ChunkAccess c,Receipt r){
        if(r.level().get()!=l||!Level.OVERWORLD.equals(l.dimension())||!c.getPos().equals(r.chunk()))return false;
        var type=l.registryAccess().registryOrThrow(Registries.STRUCTURE).get(new ResourceLocation(r.structure()));
        if(type==null)return false;var refs=c.getReferencesForStructure(type);
        return refs.size()==1&&refs.contains(r.root().toLong())&&r.refs().equals(references(l,c));
    }
    private static String lane(String structure){return structure.equals("riftstrata:ancient_waystation")?"COURT":structure.equals("riftstrata:corruption_rift")?"PURPLE":structure.equals("riftstrata:expansion_mine")?"MINE_RAIL":"OTHER";}
    private static boolean sameOwner(Receipt r,AdaptiveSurfacePiece p){return r.root().equals(p.rootChunk())&&r.structure().equals(p.structureId())&&r.signature().equals(p.signature());}
    static boolean captured(ServerLevel l,ChunkAccess c,AdaptiveSurfacePiece p){
        var r=LIVE.get(section(c));return r!=null&&sameOwner(r,p)&&owner(l,c,r);
    }
    private static CompoundTag normalized(CompoundTag n){
        if(n==null)return null;var t=n.copy();
        if(t.contains("keepPacked")){
            if(!t.contains("keepPacked",Tag.TAG_BYTE)||(t.getByte("keepPacked")!=0&&t.getByte("keepPacked")!=1))throw new CaptureFailure("invalid_keepPacked");
            t.remove("keepPacked");
        }
        return t;
    }
    private static BlockEntity liveBE(ChunkAccess c,BlockPos p){return c instanceof ProtoChunk a?a.getBlockEntities().get(p):c instanceof LevelChunk b?b.getBlockEntities().get(p):null;}
    private static boolean dummy(CompoundTag t,BlockPos p){
        return t!=null&&t.getAllKeys().equals(Set.of("id","x","y","z"))&&t.contains("id",Tag.TAG_STRING)&&t.getString("id").equals("DUMMY")
            &&t.contains("x",Tag.TAG_INT)&&t.contains("y",Tag.TAG_INT)&&t.contains("z",Tag.TAG_INT)
            &&t.getInt("x")==p.getX()&&t.getInt("y")==p.getY()&&t.getInt("z")==p.getZ();
    }
    private static final class CaptureFailure extends RuntimeException {
        CaptureFailure(String code){super(code);}
    }
    private static boolean cacheMatches(BlockEntity be,BlockState s,CompoundTag live,CompoundTag authored){
        if(authored==null||!authored.contains("id",Tag.TAG_STRING)||!authored.contains("LootTable",Tag.TAG_STRING)||authored.getString("LootTable").isEmpty())return false;
        var id=s.is(Blocks.CHEST)&&be.getType()==BlockEntityType.CHEST?"minecraft:chest":s.is(Blocks.BARREL)&&be.getType()==BlockEntityType.BARREL?"minecraft:barrel":"";
        return !id.isEmpty()&&be.getBlockState().getBlock()==s.getBlock()&&id.equals(authored.getString("id"))&&live.contains("id",Tag.TAG_STRING)&&id.equals(live.getString("id"))
            &&live.contains("LootTable",Tag.TAG_STRING)&&live.getString("LootTable").equals(authored.getString("LootTable"))
            &&(!authored.contains("Items")||authored.contains("Items",Tag.TAG_LIST)&&live.contains("Items",Tag.TAG_LIST)&&authored.getList("Items",Tag.TAG_COMPOUND).equals(live.getList("Items",Tag.TAG_COMPOUND)));
    }
    private static CompoundTag nativeBE(ChunkAccess c,BlockPos p,BlockState state,CompoundTag authoredCache){
        BlockEntity be=liveBE(c,p);var pending=normalized(c.getBlockEntityNbt(p));
        if(be!=null){
            if(be.isRemoved()||!be.getBlockPos().equals(p))throw new CaptureFailure("invalid_live_identity");
            var live=normalized(be.saveWithFullMetadata());
            // WorldGenRegion materializes the DUMMY into the Proto live map;
            // native ProtoChunk.setBlockEntity does not remove that placeholder.
            // Only a same-position exact DUMMY is treated as transport metadata,
            // and only when the authoritative live authored cache matches.
            if(pending!=null&&!pending.equals(live)&&!(dummy(pending,p)&&cacheMatches(be,state,live,authoredCache)))throw new CaptureFailure("pending_live_conflict");
            return live;
        }
        return pending;
    }
    private static CompoundTag emptyLectern(BlockPos p){var t=new CompoundTag();t.putString("id","minecraft:lectern");t.putInt("x",p.getX());t.putInt("y",p.getY());t.putInt("z",p.getZ());return t;}
    /** An authored empty lectern has no template NBT. At the new-chunk
     * boundary vanilla may still have the exact pending DUMMY; its normal save
     * path later promotes it. This proves only exact empty transport, not
     * publication of a physically materialized live BE. No lazy lookup. */
    private static String defaultLecternTransport(ChunkAccess c,BlockPos p,BlockState state){
        if(!state.is(Blocks.LECTERN)||state.getValue(net.minecraft.world.level.block.LecternBlock.HAS_BOOK)||!AdaptiveSurfacePiece.equivalent(c.getBlockState(p),state))throw new CaptureFailure("default_lectern_state");
        var expected=emptyLectern(p);var pending=normalized(c.getBlockEntityNbt(p));var be=liveBE(c,p);
        if(be==null){
            if(dummy(pending,p))return "PENDING_DUMMY";
            throw new CaptureFailure("default_lectern_missing_or_non_dummy");
        }
        if(be.isRemoved()||!be.getBlockPos().equals(p)||be.getType()!=BlockEntityType.LECTERN||!AdaptiveSurfacePiece.equivalent(be.getBlockState(),state)
                ||!expected.equals(normalized(be.saveWithFullMetadata())))throw new CaptureFailure("default_lectern_noncanonical_live");
        if(pending==null)return "LIVE_CANONICAL";
        if(dummy(pending,p))return "LIVE_CANONICAL_WITH_DUMMY";
        if(pending.equals(expected))return "LIVE_CANONICAL_WITH_EQUAL_PENDING";
        throw new CaptureFailure("default_lectern_pending_live_conflict");
    }
    private static void defaultTransport(String phase,ChunkPos root,ChunkAccess c,BlockPos p,String mode){
        LOG.info("RIFTSTRATA_PURPLE_DEFAULT_LECTERN_TRANSPORT phase={} root={} chunk={} cell={} mode={}",phase,root,c.getPos(),p,mode);
    }
    static boolean capture(ServerLevel level,ProtoChunk c,AdaptiveSurfacePiece p,Map<BlockPos,BlockState> cells,Set<BlockPos> defaults,Map<BlockPos,CompoundTag> authoredCaches){
        if(!(p.nativeFamily().equals("waystation_court")&&p.structureId().equals("riftstrata:ancient_waystation")
                ||Set.of("purple_complex_w","purple_complex_e").contains(p.nativeFamily())&&p.structureId().equals("riftstrata:corruption_rift")
                ||Set.of("mine_grade_w","mine_grade_e").contains(p.nativeFamily())&&p.structureId().equals("riftstrata:expansion_mine")&&p.wetRailMine()))return refused(p,c,"family",null);
        if(!fresh(c))return refused(p,c,"not_fresh",null);
        if(section(c)==null)return refused(p,c,"no_section",null);
        if(!Level.OVERWORLD.equals(level.dimension()))return refused(p,c,"dimension",null);
        if(cells.isEmpty()||cells.size()>MAX_LOCAL)return refused(p,c,"cell_bounds",null);
        if(lane(p.structureId()).equals("COURT")&&(!defaults.isEmpty()||!authoredCaches.isEmpty()||cells.values().stream().anyMatch(BlockState::hasBlockEntity)))return refused(p,c,"court_non_be_only",null);
        if(lane(p.structureId()).equals("MINE_RAIL")&&(!defaults.isEmpty()||!authoredCaches.isEmpty()||cells.size()>p.railRetentionLimit()||cells.entrySet().stream().anyMatch(e->!p.wetRailRetainable(e.getKey(),e.getValue()))))return refused(p,c,"wet_rail_exact_non_be_only",null);
        var index=new TreeMap<Integer,BlockState>();var bes=new HashMap<Integer,CompoundTag>();var caches=new HashSet<Integer>();var defaultLecterns=new HashSet<Integer>();BlockPos at=null;
        try{for(var e:cells.entrySet()){
            at=e.getKey();var s=e.getValue();
            if(!new ChunkPos(at).equals(c.getPos())||at.getY()<-64||at.getY()>=320||index.putIfAbsent(key(at),s)!=null)return refused(p,c,"cell_identity",at);
            if(s.hasBlockEntity()){
                var authored=authoredCaches.get(at);CompoundTag actual;
                if(defaults.contains(at)&&s.is(Blocks.LECTERN)&&authored==null){
                    var mode=defaultLecternTransport(c,at,s);actual=emptyLectern(at);defaultLecterns.add(key(at));
                    defaultTransport("CAPTURE",p.rootChunk(),c,at,mode);
                }else actual=nativeBE(c,at,s,authored);
                if(authored!=null){
                    var live=liveBE(c,at);
                    if(live==null||actual==null||!cacheMatches(live,s,actual,authored))return refused(p,c,"authored_cache_identity",at);
                    caches.add(key(at));
                }
                if(actual==null||!actual.contains("id",Tag.TAG_STRING)||actual.getString("id").isEmpty()||actual.getString("id").equals("DUMMY")||!actual.contains("x",Tag.TAG_INT)||!actual.contains("y",Tag.TAG_INT)||!actual.contains("z",Tag.TAG_INT)||actual.getInt("x")!=at.getX()||actual.getInt("y")!=at.getY()||actual.getInt("z")!=at.getZ())return refused(p,c,"invalid_payload_identity",at);
                bes.put(key(at),actual);
            }else if(liveBE(c,at)!=null||c.getBlockEntityNbt(at)!=null)return refused(p,c,"unexpected_block_entity",at);
        }}catch(CaptureFailure known){return refused(p,c,known.getMessage(),at);}
        catch(RuntimeException unknown){return refused(p,c,"native_exception_"+unknown.getClass().getSimpleName(),at);}
        int[] keys=new int[index.size()];BlockState[] states=new BlockState[index.size()];int i=0;
        for(var e:index.entrySet()){keys[i]=e.getKey();states[i++]=e.getValue();}
        var refs=references(level,c);if(refs==null)return refused(p,c,"reference_bounds",null);var r=new Receipt(new WeakReference<>(level),c.getPos(),p.rootChunk(),p.structureId(),p.signature(),refs,keys,states,Map.copyOf(bes),Set.copyOf(caches),Set.copyOf(defaultLecterns));
        if(!owner(level,c,r))return refused(p,c,"owner_reference",null);
        synchronized(LIVE){if(LIVE.containsKey(section(c)))return refused(p,c,"section_receipt_exists",null);LIVE.put(section(c),r);}
        LOG.info("RIFTSTRATA_{}_RETENTION_CAPTURE root={} chunk={} rows={} be={}",lane(r.structure()),r.root(),r.chunk(),keys.length,bes.size());
        return true;
    }
    private static boolean refused(AdaptiveSurfacePiece p,ProtoChunk c,String reason,BlockPos at){
        // Diagnostic only: exact position/state and transport shape, never payload contents.
        Object state=null,type=null;String transport="absent";
        if(at!=null&&new ChunkPos(at).equals(c.getPos())&&at.getY()>=-64&&at.getY()<320){
            state=c.getBlockState(at);
            var be=liveBE(c,at);
            if(be!=null)type=net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType());
            var raw=c.getBlockEntityNbt(at);
            if(raw!=null){
                try{transport=dummy(normalized(raw),at)?"exact_DUMMY":"non_DUMMY";}
                catch(CaptureFailure invalid){transport="invalid_transport";}
            }
        }
        LOG.warn("RIFTSTRATA_{}_CAPTURE_REFUSED root={} chunk={} reason={} cell={} state={} liveType={} pendingSchema={}",lane(p.structureId()),p.rootChunk(),c.getPos(),reason,at,state,type,transport);
        return false;
    }
    static boolean deny(WorldGenRegion region,BlockPos at,BlockState proposed){
        if(LIVE.isEmpty()||at.getY()<-64||at.getY()>=320||!Level.OVERWORLD.equals(region.getLevel().dimension()))return false;
        int x=at.getX()>>4,z=at.getZ()>>4;if(!region.hasChunk(x,z))return false;
        var c=region.getChunk(x,z,ChunkStatus.CARVERS,false);if(!fresh(c))return false;
        var r=LIVE.get(section(c));if(r==null)return false;
        int i=Arrays.binarySearch(r.keys(),key(at));if(i<0||!owner(region.getLevel(),c,r))return false;
        // Native OreFeature invokes this after its original canPlaceOre/RNG.
        // Same-center and neighbour native decoration only; ordinary shape
        // evolution remains equivalent under the existing source predicate.
        return !AdaptiveSurfacePiece.equivalent(proposed,r.states()[i]);
    }
    static void finish(ChunkEvent.Load e){
        if(!(e.getLevel() instanceof ServerLevel l)||!(e.getChunk() instanceof LevelChunk c)||!l.getServer().isSameThread())return;
        var section=section(c);if(section==null)return;var r=LIVE.remove(section);if(r==null)return;
        if(!e.isNewChunk()||!owner(l,c,r)){LOG.warn("RIFTSTRATA_{}_RETENTION_HOLD root={} chunk={} identity",lane(r.structure()),r.root(),r.chunk());return;}
        try{for(int i=0;i<r.keys().length;i++){
            var p=pos(c.getPos(),r.keys()[i]);var expected=r.states()[i];var be=r.bes().get(r.keys()[i]);
            // Supplied chunk only, never Level.getBlockState/Entity/query or
            // a setter while the native FULL future is completing.
            if(r.defaultLecterns().contains(r.keys()[i])){
                try{
                    if(!emptyLectern(p).equals(be))throw new CaptureFailure("default_lectern_receipt");
                    var mode=defaultLecternTransport(c,p,expected);
                    defaultTransport("FINAL",r.root(),c,p,mode);
                }catch(CaptureFailure bad){
                    var live=liveBE(c,p);var pending=c.getBlockEntityNbt(p);
                    String schema=pending==null?"absent":"non_DUMMY";
                    if(pending!=null)try{if(dummy(normalized(pending),p))schema="exact_DUMMY";}catch(CaptureFailure invalid){schema="invalid_transport";}
                    LOG.warn("RIFTSTRATA_PURPLE_RETENTION_HOLD root={} chunk={} cell={} reason={} liveType={} pendingSchema={}",r.root(),r.chunk(),p,bad.getMessage(),live==null?null:net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(live.getType()),schema);return;
                }
            }else if(!AdaptiveSurfacePiece.equivalent(c.getBlockState(p),expected)||be!=null&&!be.equals(nativeBE(c,p,expected,r.caches().contains(r.keys()[i])?be:null))||be==null&&(c.getBlockEntities().containsKey(p)||c.getBlockEntityNbt(p)!=null)){
                LOG.warn("RIFTSTRATA_{}_RETENTION_HOLD root={} chunk={} cell={} expected={} now={}",lane(r.structure()),r.root(),r.chunk(),p,expected,c.getBlockState(p));return;
            }
        }}catch(RuntimeException invalid){LOG.warn("RIFTSTRATA_{}_RETENTION_HOLD root={} chunk={} invalid native payload",lane(r.structure()),r.root(),r.chunk());return;}
        // A wet Mine clip enters retention only after its normal complete local
        // source, terrain, footing and resident readback. Final exact rail
        // readback adds the new wet-specific evidence without terrain repair.
        if(!AdaptiveSurfaceWitness.verifiedFinal(l,c,r.root(),r.structure(),r.signature())){
            LOG.warn("RIFTSTRATA_{}_RETENTION_HOLD root={} chunk={} final witness refused",lane(r.structure()),r.root(),r.chunk());return;
        }
        LOG.info("RIFTSTRATA_{}_RETENTION_FINAL root={} chunk={} rows={}",lane(r.structure()),r.root(),r.chunk(),r.keys().length);
    }
}
