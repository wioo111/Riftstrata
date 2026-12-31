package dev.riftstrata.world.badlands;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Local source completion witness persists with the actual native fresh chunk.
 * Section identity spans ProtoChunk -> LevelChunk without a permanent coordinate cache.
 * Edge cues do not acquire the remote root; if it is already resident, exact native identity must agree. */
@Mod.EventBusSubscriber(modid="riftstrata")
public final class BadlandsProductionWitness {
    private static final String KEY="RiftstrataBadlandsProduction";
    private static final String NATIVE_CONTACTS="TownNativeScenicContacts";
    private static final String NATIVE_SCENERY="TownNativeSceneryColumns";
    private static final ResourceLocation STRUCTURE=new ResourceLocation("riftstrata","wild_badlands_settlement");
    record Witness(BadlandsProductionTown.Instance instance,ChunkPos chunk,String dimension,Map<BlockPos,Integer> footings,Map<BlockPos,BlockState> nativeContacts,Map<Long,BadlandsProductionPiece.NativeSceneryColumn> nativeScenery,boolean fresh,boolean lateVerified){
        Witness {footings=Map.copyOf(footings);nativeContacts=Map.copyOf(nativeContacts);nativeScenery=Map.copyOf(nativeScenery);}
    }
    private static final Map<LevelChunkSection,Witness> local=Collections.synchronizedMap(new WeakHashMap<>());
    static LevelChunkSection key(ChunkAccess c){var s=c.getSections();return s.length==0?null:s[0];}
    private static boolean inFootprint(BadlandsProductionTown.Instance i,ChunkPos q){
        return BadlandsProductionPiece.ownsChunk(i,q);
    }
    static void note(ServerLevel level,ChunkAccess supplied,BadlandsProductionTown.Instance i,Map<BlockPos,Integer> footings,Map<BlockPos,BlockState> nativeContacts,Map<Long,BadlandsProductionPiece.NativeSceneryColumn> nativeScenery){
        var key=key(supplied);if(key!=null&&inFootprint(i,supplied.getPos()))
            local.put(key,new Witness(i,supplied.getPos(),level.dimension().location().toString(),footings,nativeContacts,nativeScenery,true,false));
    }
    @SubscribeEvent public static void save(ChunkDataEvent.Save e){
        var c=e.getChunk();var k=key(c);var row=k==null?null:local.get(k);
        if(row==null||!row.chunk().equals(c.getPos())||!inFootprint(row.instance(),row.chunk()))return;
        var tag=row.instance().save();tag.putInt("LocalChunkX",row.chunk().x);tag.putInt("LocalChunkZ",row.chunk().z);
        tag.putString("Dimension",row.dimension());tag.putBoolean("LateVerified",row.lateVerified());
        if(!row.nativeContacts().isEmpty()){
            var list=new ListTag();
            row.nativeContacts().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e0->{
                var entry=new CompoundTag();entry.putLong("Pos",e0.getKey().asLong());
                entry.putByte("State",(byte)(e0.getValue().is(Blocks.SMOOTH_BASALT)?1:2));list.add(entry);
            });
            tag.put(NATIVE_CONTACTS,list);
        }
        if(!row.nativeScenery().isEmpty()){
            var list=new ListTag();
            row.nativeScenery().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e0->{
                var value=e0.getValue();var entry=new CompoundTag();
                entry.putLong("Water",value.water().asLong());entry.putLong("Shell",value.shell().asLong());
                entry.putByte("ShellState",(byte)(value.shellState().is(Blocks.SMOOTH_BASALT)?1:2));list.add(entry);
            });
            tag.put(NATIVE_SCENERY,list);
        }
        e.getData().put(KEY,tag);
    }
    @SubscribeEvent public static void load(ChunkDataEvent.Load e){
        var c=e.getChunk();var k=key(c);if(k==null)return;
        var d=e.getData();if(!d.contains(KEY,Tag.TAG_COMPOUND))return;
        var tag=d.getCompound(KEY);var i=BadlandsProductionTown.Instance.read(tag);
        if(i.isEmpty()||!tag.contains("LocalChunkX",Tag.TAG_INT)||!tag.contains("LocalChunkZ",Tag.TAG_INT)
            ||!tag.contains("Dimension",Tag.TAG_STRING))return;
        ChunkPos q=new ChunkPos(tag.getInt("LocalChunkX"),tag.getInt("LocalChunkZ"));
        if(!q.equals(c.getPos())||!inFootprint(i.get(),q))return;
        BadlandsProductionSource.Tile retainedSourceTile=null;
        var contacts=new HashMap<BlockPos,BlockState>();
        if(tag.contains(NATIVE_CONTACTS)){
            if(i.get().version()!=4||!tag.contains(NATIVE_CONTACTS,Tag.TAG_LIST))return;
            var list=tag.getList(NATIVE_CONTACTS,Tag.TAG_COMPOUND);
            if(list.isEmpty()||list.size()>BadlandsProductionPiece.MAX_SCENIC_NATIVE_CONTACTS)return;
            try{
                var localCenter=i.get().local(new BlockPos(q.getMiddleBlockX(),i.get().origin().getY(),q.getMiddleBlockZ()));
                int lx=localCenter.getX()&~15,lz=localCenter.getZ()&~15;
                if(lx<0||lx>=224||lz<0||lz>=224)return;
                // At most one source tile per saved chunk, not per retained cell.
                retainedSourceTile=BadlandsProductionSource.tile(lx,lz);
                var tile=retainedSourceTile;
                for(int n=0;n<list.size();n++){
                    var entry=list.getCompound(n);if(entry.size()!=2||!entry.contains("Pos",Tag.TAG_LONG)||!entry.contains("State",Tag.TAG_BYTE))return;
                    var p=BlockPos.of(entry.getLong("Pos"));int id=entry.getByte("State");
                    var state=id==1?Blocks.SMOOTH_BASALT.defaultBlockState():id==2?Blocks.CALCITE.defaultBlockState():null;
                    if(state==null||!new ChunkPos(p).equals(q)||!BadlandsProductionPiece.canonicalScenicNativeStone(i.get(),p,state,tile,lx,lz)
                            ||contacts.putIfAbsent(p,state)!=null)return;
                }
            }catch(java.io.IOException invalid){return;}
        }
        var nativeScenery=new HashMap<Long,BadlandsProductionPiece.NativeSceneryColumn>();
        if(tag.contains(NATIVE_SCENERY)){
            if(i.get().version()!=4||!tag.contains(NATIVE_SCENERY,Tag.TAG_LIST)
                    ||!tag.contains("LateVerified",Tag.TAG_BYTE)||tag.getByte("LateVerified")!=1)return;
            var list=tag.getList(NATIVE_SCENERY,Tag.TAG_COMPOUND);
            if(list.isEmpty()||list.size()>BadlandsProductionPiece.MAX_NATIVE_SCENERY_COLUMNS)return;
            try{
                var localCenter=i.get().local(new BlockPos(q.getMiddleBlockX(),i.get().origin().getY(),q.getMiddleBlockZ()));
                int lx=localCenter.getX()&~15,lz=localCenter.getZ()&~15;
                if(lx<0||lx>=224||lz<0||lz>=224)return;
                // Both branches use the exact immutable authored tile of the same saved chunk.
                if(retainedSourceTile==null)retainedSourceTile=BadlandsProductionSource.tile(lx,lz);
                var tile=retainedSourceTile;
                for(int n=0;n<list.size();n++){
                    var entry=list.getCompound(n);
                    if(entry.size()!=3||!entry.contains("Water",Tag.TAG_LONG)||!entry.contains("Shell",Tag.TAG_LONG)||!entry.contains("ShellState",Tag.TAG_BYTE))return;
                    var p=BlockPos.of(entry.getLong("Water"));var shell=BlockPos.of(entry.getLong("Shell"));int id=entry.getByte("ShellState");
                    var state=id==1?Blocks.SMOOTH_BASALT.defaultBlockState():id==2?Blocks.CALCITE.defaultBlockState():null;
                    if(state==null||!new ChunkPos(p).equals(q))return;
                    var row=new BadlandsProductionPiece.NativeSceneryColumn(p,shell,state);
                    if(!BadlandsProductionPiece.canonicalNativeSceneryColumn(i.get(),row,tile,lx,lz)
                            ||nativeScenery.putIfAbsent(BadlandsProductionPiece.nativeSceneryKey(p),row)!=null)return;
                }
                // Same source column cannot be both native no-write and authored contact.
                for(var p:contacts.keySet())if(nativeScenery.containsKey(BadlandsProductionPiece.nativeSceneryKey(p)))return;
            }catch(java.io.IOException invalid){return;}
        }
        local.put(k,new Witness(i.get(),q,tag.getString("Dimension"),Map.of(),contacts,nativeScenery,false,tag.getBoolean("LateVerified")));
    }
    static Optional<Witness> localWitness(ServerLevel level,ChunkAccess chunk){
        var k=key(chunk);var row=k==null?null:local.get(k);
        if(row==null||!row.chunk().equals(chunk.getPos())||!row.dimension().equals(level.dimension().location().toString())
            ||!inFootprint(row.instance(),row.chunk()))return Optional.empty();
        var key=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(STRUCTURE);
        if(key==null)return Optional.empty();
        var refs=chunk.getAllReferences().get(key);return refs!=null&&refs.contains(row.instance().root().toLong())?Optional.of(row):Optional.empty();
    }
    static void noteLate(ChunkAccess chunk,Witness before){
        var k=key(chunk);if(k!=null)local.computeIfPresent(k,(ignored,current)->current.equals(before)?
            new Witness(current.instance(),current.chunk(),current.dimension(),Map.of(),current.nativeContacts(),current.nativeScenery(),current.fresh(),true):current);
    }
    /** Read-only actual retained native scenic state. No generation, acquisition
     * or authority to reconstruct missing state; player changes stay untouched. */
    public static Optional<BlockState> retainedScenicState(ServerLevel level,LevelChunk chunk,BlockPos pos){
        if(!chunk.getPos().equals(new ChunkPos(pos)))return Optional.empty();
        var row=localWitness(level,chunk).filter(Witness::lateVerified).orElse(null);
        if(row==null||loadedInstance(level,chunk).filter(row.instance()::equals).isEmpty())return Optional.empty();
        var state=row.nativeContacts().get(pos);
        return state!=null&&state.equals(chunk.getBlockState(pos))&&chunk.getBlockEntity(pos)==null
            ?Optional.of(state):Optional.empty();
    }
    /** A whole native scenery column has no authored block contract. Verify the
     * persisted pre-write reason and exact actual water and shell using only
     * already resident chunks. A missing neighbour is not evidence. */
    public static boolean retainedNativeSceneryColumn(ServerLevel level,LevelChunk chunk,BlockPos pos){
        if(!chunk.getPos().equals(new ChunkPos(pos)))return false;
        var row=localWitness(level,chunk).filter(Witness::lateVerified).orElse(null);
        if(row==null||loadedInstance(level,chunk).filter(row.instance()::equals).isEmpty())return false;
        var kept=row.nativeScenery().get(BadlandsProductionPiece.nativeSceneryKey(pos));
        if(kept==null)return false;
        var local=row.instance().local(pos);int x=local.getX(),y=local.getY(),z=local.getZ();
        // The public evidence API is restricted to original authored scenic
        // source bounds; it grants no arbitrary functional or AIR witness waiver.
        if(y<BadlandsProductionSource.metadata().lower(x,z)||y>BadlandsProductionSource.metadata().upper(x,z)
                ||chunk.getBlockEntity(pos)!=null)return false;
        if(!chunk.getBlockState(kept.water()).equals(BadlandsProductionPiece.SOURCE_WATER)
                ||chunk.getBlockEntity(kept.water())!=null)return false;
        var shellChunk=new ChunkPos(kept.shell());var resident=chunk;
        if(!chunk.getPos().equals(shellChunk))resident=level.getChunkSource().getChunkNow(shellChunk.x,shellChunk.z);
        return resident!=null&&resident.getPos().equals(shellChunk)&&resident.getBlockState(kept.shell()).equals(kept.shellState())
                &&resident.getBlockEntity(kept.shell())==null;
    }
    public static Optional<BadlandsProductionTown.Instance> loadedInstance(ServerLevel level,LevelChunk chunk){
        var w=localWitness(level,chunk);if(w.isEmpty())return Optional.empty();var row=w.get();
        var key=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(STRUCTURE);
        var root=row.instance().root();var resident=level.getChunkSource().getChunkNow(root.x,root.z);
        if(resident!=null&&!BadlandsProductionTown.fromStart(resident.getStartForStructure(key)).filter(row.instance()::equals).isPresent())return Optional.empty();
        return Optional.of(row.instance());
    }
}
