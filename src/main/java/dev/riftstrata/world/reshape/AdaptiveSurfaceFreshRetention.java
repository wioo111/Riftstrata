package dev.riftstrata.world.reshape;

import java.util.*;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraftforge.event.level.ChunkEvent;

/** Retain only successful exact complex-purple source cells in the supplied
 * native fresh chunk, throughout decoration. The key is a section strongly
 * held by the actual chunk during generation; no timer/eviction/strong world
 * reference. No gameplay or old chunk writes; public proof only after final
 * exact new-chunk readback. A refusal is not a successful witness. */
final class AdaptiveSurfaceFreshRetention {
    private static final org.slf4j.Logger LOG=com.mojang.logging.LogUtils.getLogger();
    private static final int MAX_LOCAL=24576;
    private static final Map<LevelChunkSection,Receipt> LIVE=Collections.synchronizedMap(new WeakHashMap<>());
    private record Receipt(ChunkPos chunk,ChunkPos root,String structure,String signature,Map<ResourceLocation,Set<Long>> refs,int[] keys,BlockState[] states,Map<Integer,CompoundTag> bes){}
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
        if(!Level.OVERWORLD.equals(l.dimension())||!c.getPos().equals(r.chunk()))return false;
        var type=l.registryAccess().registryOrThrow(Registries.STRUCTURE).get(new ResourceLocation(r.structure()));
        if(type==null)return false;var refs=c.getReferencesForStructure(type);
        return refs.size()==1&&refs.contains(r.root().toLong())&&r.refs().equals(references(l,c));
    }
    private static boolean sameOwner(Receipt r,AdaptiveSurfacePiece p){return r.root().equals(p.rootChunk())&&r.structure().equals(p.structureId())&&r.signature().equals(p.signature());}
    static boolean captured(ServerLevel l,ChunkAccess c,AdaptiveSurfacePiece p){
        var r=LIVE.get(section(c));return r!=null&&sameOwner(r,p)&&owner(l,c,r);
    }
    private static CompoundTag normalized(CompoundTag n){
        if(n==null)return null;var t=n.copy();if(t.contains("keepPacked",Tag.TAG_BYTE))t.remove("keepPacked");return t;
    }
    private static CompoundTag nativeBE(ChunkAccess c,BlockPos p){
        BlockEntity be=c instanceof ProtoChunk a?a.getBlockEntities().get(p):c instanceof LevelChunk b?b.getBlockEntities().get(p):null;
        if(be!=null)return be.isRemoved()?null:normalized(be.saveWithFullMetadata());
        return normalized(c.getBlockEntityNbt(p));
    }
    private static CompoundTag emptyLectern(BlockPos p){var t=new CompoundTag();t.putString("id","minecraft:lectern");t.putInt("x",p.getX());t.putInt("y",p.getY());t.putInt("z",p.getZ());return t;}
    static boolean capture(ServerLevel level,ProtoChunk c,AdaptiveSurfacePiece p,Map<BlockPos,BlockState> cells,Set<BlockPos> defaults){
        if(!fresh(c)||section(c)==null||!Level.OVERWORLD.equals(level.dimension())||cells.isEmpty()||cells.size()>MAX_LOCAL)return false;
        var index=new TreeMap<Integer,BlockState>();var bes=new HashMap<Integer,CompoundTag>();
        for(var e:cells.entrySet()){
            var at=e.getKey();var s=e.getValue();
            if(!new ChunkPos(at).equals(c.getPos())||at.getY()<-64||at.getY()>=320||index.putIfAbsent(key(at),s)!=null)return false;
            if(s.hasBlockEntity()){
                var actual=nativeBE(c,at);
                if((actual==null||actual.getString("id").equals("DUMMY"))&&defaults.contains(at)&&s.is(Blocks.LECTERN))actual=emptyLectern(at);
                if(actual==null||actual.getString("id").isEmpty()||actual.getString("id").equals("DUMMY"))return false;
                bes.put(key(at),actual);
            }
        }
        int[] keys=new int[index.size()];BlockState[] states=new BlockState[index.size()];int i=0;
        for(var e:index.entrySet()){keys[i]=e.getKey();states[i++]=e.getValue();}
        var refs=references(level,c);if(refs==null)return false;var r=new Receipt(c.getPos(),p.rootChunk(),p.structureId(),p.signature(),refs,keys,states,Map.copyOf(bes));
        if(!owner(level,c,r))return false;
        synchronized(LIVE){if(LIVE.containsKey(section(c)))return false;LIVE.put(section(c),r);}
        LOG.info("RIFTSTRATA_PURPLE_RETENTION_CAPTURE root={} chunk={} rows={} be={}",r.root(),r.chunk(),keys.length,bes.size());
        return true;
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
        if(!e.isNewChunk()||!owner(l,c,r)){LOG.warn("RIFTSTRATA_PURPLE_RETENTION_HOLD root={} chunk={} identity",r.root(),r.chunk());return;}
        for(int i=0;i<r.keys().length;i++){
            var p=pos(c.getPos(),r.keys()[i]);var expected=r.states()[i];var be=r.bes().get(r.keys()[i]);
            // Supplied chunk only, never Level.getBlockState/Entity/query or
            // a setter while the native FULL future is completing.
            if(!AdaptiveSurfacePiece.equivalent(c.getBlockState(p),expected)||be!=null&&!be.equals(nativeBE(c,p))||be==null&&(c.getBlockEntities().containsKey(p)||c.getBlockEntityNbt(p)!=null)){
                LOG.warn("RIFTSTRATA_PURPLE_RETENTION_HOLD root={} chunk={} cell={} expected={} now={}",r.root(),r.chunk(),p,expected,c.getBlockState(p));return;
            }
        }
        AdaptiveSurfaceWitness.verifiedFinal(l,c,r.root(),r.structure(),r.signature());
        LOG.info("RIFTSTRATA_PURPLE_RETENTION_FINAL root={} chunk={} rows={}",r.root(),r.chunk(),r.keys().length);
    }
}
