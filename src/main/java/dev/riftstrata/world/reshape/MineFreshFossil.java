package dev.riftstrata.world.reshape;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FossilFeatureConfiguration;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

/** Rare fresh-source conflict only. A bounded, unique native fossil shape
 * authorizes exact observed bone positions in the already-supplied ProtoChunk.
 * No chunk acquisition, global cache, existing-world repair or bone whitelist. */
final class MineFreshFossil {
    private MineFreshFossil(){}
    private record Spec(String name,int x,int y,int z,int count,String sha){}
    private record Row(BlockPos pos,Direction.Axis axis){}
    private static final List<Spec> SPECS=List.of(
        new Spec("spine_1",3,3,13,37,"9a73773f5483a929d2bab14f0d6a55308fcfefaea7445011249f075059250517"),
        new Spec("spine_2",5,4,13,61,"d49f88a6eeec5017bbac0346afe53d0347f05b6c59af0becd90b8be2a62bf13d"),
        new Spec("spine_3",7,4,13,97,"3ef7af56fd1ac2a42126cd6718160fdfe176233c3eb7915a71c09cd9072bb911"),
        new Spec("spine_4",9,5,13,121,"5201781dc6080657944995ea4a04e48f0e83dad199f395795e9e8517bed79783"),
        new Spec("skull_1",6,5,7,86,"ed46acc992d651bc1d9cb65c3a2791b73f1d83654dbbab362310d04ec2ee0aa5"),
        new Spec("skull_2",7,5,5,75,"e091fe9b09d26e295074c4172a02768734a2652648427612cd9b5856a98a5c38"),
        new Spec("skull_3",5,4,5,58,"b4d3e8fceae8ced9faf382b41e3022fb1c9329e3f17fd95a80a6b04132ea9ca1"),
        new Spec("skull_4",4,4,4,32,"8df744bd9e1cdf96a1d35c5a85cb92cf9c0a7e7c1ef7917fe1b504b9d8caf777"));
    private static ResourceLocation id(String path){return new ResourceLocation("minecraft",path);}
    private static final List<ResourceLocation> TEMPLATES=SPECS.stream().map(s->id("fossil/"+s.name())).toList();
    private static final List<ResourceLocation> OVERLAYS=SPECS.stream().map(s->id("fossil/"+s.name()+"_coal")).toList();
    record Proof(String template,int rotation,BlockPos translation,int projected,Map<BlockPos,BlockState> observed,Map<BlockPos,Direction.Axis> fullShape){
        Proof{observed=Map.copyOf(observed);fullShape=Map.copyOf(fullShape);}
        boolean contains(BlockPos pos,BlockState current){return current.equals(observed.get(pos));}
    }
    private static boolean fresh(WorldGenRegion region,ChunkAccess supplied){
        return supplied.getClass()==ProtoChunk.class&&!supplied.isUpgrading()&&!supplied.isOldNoiseGeneration()
                &&!supplied.getStatus().isOrAfter(ChunkStatus.FEATURES)&&region.getCenter().equals(supplied.getPos());
    }
    private static boolean nativeFossilContext(WorldGenRegion region,ChunkAccess supplied,BlockPos first){
        var biome=supplied.getNoiseBiome(first.getX()>>2,first.getY()>>2,first.getZ()>>2);
        if(!biome.is(ResourceKey.create(Registries.BIOME,id("desert")))
                &&!biome.is(ResourceKey.create(Registries.BIOME,id("swamp")))
                &&!biome.is(ResourceKey.create(Registries.BIOME,id("mangrove_swamp"))))return false;
        var steps=biome.value().getGenerationSettings().features();
        if(steps.size()<=3)return false;
        var registries=region.getLevel().registryAccess();
        var placed=registries.registryOrThrow(Registries.PLACED_FEATURE);
        var configured=registries.registryOrThrow(Registries.CONFIGURED_FEATURE);
        // Frozen native underground-structures decoration slot; require the
        // actual biome holder's feature and canonical configured feature object.
        for(String[] pair:new String[][]{{"fossil_upper","fossil_coal"},{"fossil_lower","fossil_diamonds"}}){
            var p=placed.get(id(pair[0]));var c=configured.get(id(pair[1]));
            if(p==null||c==null||p.feature().value()!=c||c.feature()!=Feature.FOSSIL
                    ||!(c.config() instanceof FossilFeatureConfiguration f))continue;
            if(!f.fossilStructures.equals(TEMPLATES)||!f.overlayStructures.equals(OVERLAYS)||f.maxEmptyCornersAllowed!=4
                    ||!f.fossilProcessors.is(ResourceKey.create(Registries.PROCESSOR_LIST,id("fossil_rot")))
                    ||!f.overlayProcessors.is(ResourceKey.create(Registries.PROCESSOR_LIST,id(pair[1]))))continue;
            if(steps.get(3).stream().anyMatch(h->h.value()==p))return true;
        }
        return false;
    }
    private static boolean bone(BlockState s,BlockPos p){
        return s.is(Blocks.BONE_BLOCK)&&s.hasProperty(BlockStateProperties.AXIS)
                &&s.getFluidState().isEmpty()&&!s.hasBlockEntity()
                &&s.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,p);
    }
    private static List<Row> template(WorldGenRegion region,Spec spec)throws Exception{
        var t=region.getLevel().getStructureManager().get(id("fossil/"+spec.name())).orElse(null);
        if(t==null||t.getSize().getX()!=spec.x()||t.getSize().getY()!=spec.y()||t.getSize().getZ()!=spec.z())return List.of();
        var rows=new ArrayList<Row>(spec.count());
        var dup=new HashSet<BlockPos>();
        for(var row:t.filterBlocks(BlockPos.ZERO,new StructurePlaceSettings(),Blocks.BONE_BLOCK)){
            var p=row.pos();var s=row.state();
            if(row.nbt()!=null||!bone(s,p)||!dup.add(p)||p.getX()<0||p.getX()>=spec.x()
                    ||p.getY()<0||p.getY()>=spec.y()||p.getZ()<0||p.getZ()>=spec.z())return List.of();
            rows.add(new Row(p.immutable(),s.getValue(BlockStateProperties.AXIS)));
        }
        if(rows.size()!=spec.count())return List.of();
        rows.sort(Comparator.comparingInt((Row r)->r.pos().getX()).thenComparingInt(r->r.pos().getY()).thenComparingInt(r->r.pos().getZ()));
        var join=new StringJoiner("\n");
        for(var r:rows)join.add(r.pos().getX()+","+r.pos().getY()+","+r.pos().getZ()+","+r.axis().name().toLowerCase(Locale.ROOT));
        var hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(join.toString().getBytes(StandardCharsets.UTF_8)));
        return hash.equals(spec.sha())?rows:List.of();
    }
    private static Row rotate(Row row,int turn){
        var p=row.pos();int x=p.getX(),y=p.getY(),z=p.getZ();
        var q=switch(turn){case 0->new BlockPos(x,y,z);case 1->new BlockPos(-z,y,x);case 2->new BlockPos(-x,y,-z);case 3->new BlockPos(z,y,-x);default->throw new IllegalArgumentException();};
        var axis=row.axis();if((turn&1)!=0){if(axis==Direction.Axis.X)axis=Direction.Axis.Z;else if(axis==Direction.Axis.Z)axis=Direction.Axis.X;}
        return new Row(q,axis);
    }
    static Optional<Proof> certify(WorldGenRegion region,ChunkAccess supplied,BlockPos first){
        try{
            if(!fresh(region,supplied)||!supplied.getPos().equals(new ChunkPos(first))
                    ||!bone(supplied.getBlockState(first),first)||!nativeFossilContext(region,supplied,first))return Optional.empty();
            // All frozen fossil templates are at most five blocks tall.
            // The first bone anchors a +/-4 Y window and only this native
            // supplied chunk's 16x16 actual columns, never a neighbor access.
            var actual=new HashMap<BlockPos,BlockState>();var axes=EnumSet.noneOf(Direction.Axis.class);
            var chunk=supplied.getPos();var p=new BlockPos.MutableBlockPos();
            int lo=Math.max(region.getMinBuildHeight(),first.getY()-4),hi=Math.min(region.getMaxBuildHeight()-1,first.getY()+4);
            for(int x=chunk.getMinBlockX();x<=chunk.getMaxBlockX();x++)for(int z=chunk.getMinBlockZ();z<=chunk.getMaxBlockZ();z++)for(int y=lo;y<=hi;y++){
                p.set(x,y,z);var s=supplied.getBlockState(p);if(!s.is(Blocks.BONE_BLOCK))continue;
                if(!bone(s,p)||supplied.getBlockEntityNbt(p)!=null||supplied.getBlockEntity(p)!=null)return Optional.empty();
                actual.put(p.immutable(),s);axes.add(s.getValue(BlockStateProperties.AXIS));
            }
            if(actual.size()<16||actual.size()>121||axes.size()<2||!actual.containsKey(first))return Optional.empty();
            Proof unique=null;
            for(var spec:SPECS){
                var base=template(region,spec);if(base.isEmpty())return Optional.empty();
                for(int turn=0;turn<4;turn++){
                    var rotated=new HashMap<BlockPos,Direction.Axis>();
                    for(var row:base){var r=rotate(row,turn);rotated.put(r.pos(),r.axis());}
                    for(var anchor:rotated.entrySet()){
                        if(anchor.getValue()!=actual.get(first).getValue(BlockStateProperties.AXIS))continue;
                        var tr=first.subtract(anchor.getKey());
                        boolean matches=true;
                        for(var e:actual.entrySet())if(rotated.get(e.getKey().subtract(tr))!=e.getValue().getValue(BlockStateProperties.AXIS)){matches=false;break;}
                        if(!matches)continue;
                        int projected=0;
                        for(var q:rotated.keySet()){
                            var w=q.offset(tr);if(!chunk.equals(new ChunkPos(w)))continue;
                            if(w.getY()<lo||w.getY()>hi){matches=false;break;}
                            projected++;
                        }
                        // Native template rot and ore overlay may omit cells;
                        // require substantial exact local geometry, not a lone
                        // bone or an equally plausible alternative placement.
                        if(!matches||projected<actual.size()||3*actual.size()<2*projected)continue;
                        var fullShape=new HashMap<BlockPos,Direction.Axis>();
                        for(var e:rotated.entrySet())fullShape.put(e.getKey().offset(tr),e.getValue());
                        // Native symmetric rotations are one certificate only
                        // when the entire projected typed world geometry is
                        // identical. Any distinct full shape remains UNKNOWN.
                        if(unique!=null){if(!unique.fullShape().equals(fullShape))return Optional.empty();continue;}
                        unique=new Proof(spec.name(),turn,tr,projected,actual,fullShape);
                    }
                }
            }
            return Optional.ofNullable(unique);
        }catch(Exception|LinkageError unknown){return Optional.empty();}
    }
    /** One bounded certification per fresh writer chunk, never a bone
     * replaceability rule. Source/foreign/BE guards precede every contact. */
    static final class Contacts {
        private boolean attempted;
        private Proof proof;
        private final Map<BlockPos,BlockState> retained=new HashMap<>();
        boolean accept(WorldGenRegion region,ChunkAccess supplied,BlockPos p,BlockState current){
            if(!bone(current,p))return false;
            if(!attempted){attempted=true;proof=certify(region,supplied,p).orElse(null);}
            if(proof==null||!proof.contains(p,current))return false;
            retained.put(p.immutable(),current);return true;
        }
        boolean retains(BlockPos p,BlockState current){return current.equals(retained.get(p));}
    }
}
