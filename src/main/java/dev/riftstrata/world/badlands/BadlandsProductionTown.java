package dev.riftstrata.world.badlands;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.*;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.block.Blocks;
import dev.riftstrata.world.reshape.NativeStructureProtection;
import dev.riftstrata.world.reshape.NativeStructureProtection.Verdict;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/** Authored town owns its topography. Normal native spacing and biome select roots;
 * surrounding height selects datum/approach, never a favorable seed or alternate root. */
public final class BadlandsProductionTown extends Structure {
    public static final int VERSION=2,SIZE=224,GROUND=34;
    private static final int OFFSET_VERSION=3;
    public static final int SCENERY_VERSION=4;
    private record Offset(int x,int z){}
    // Legacy centered geometry first; bounded same-root, chunk-aligned alternatives only after definite conflict.
    private static final List<Offset> ORIGINS=List.of(new Offset(0,0),new Offset(0,-16),new Offset(-16,0),
        new Offset(0,16),new Offset(16,0),new Offset(-16,-16),new Offset(16,-16),new Offset(-16,16),new Offset(16,16));
    private static final Codec<BadlandsProductionTown> CODEC=RecordCodecBuilder.create(i->i.group(
        settingsCodec(i)).apply(i,BadlandsProductionTown::new));
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,"riftstrata");
    private static final RegistryObject<StructureType<BadlandsProductionTown>> TYPE=TYPES.register("badlands_production_town",()->()->CODEC);
    public BadlandsProductionTown(StructureSettings s){super(s);}
    public static void register(IEventBus bus){TYPES.register(bus);}
    @Override public StructureType<?> type(){return TYPE.get();}

    public record Instance(ChunkPos root,BlockPos origin,Rotation rotation,int version,
                           int adaptiveApproachEnd,int adaptiveApproachMode,int adaptiveApproachEndX,SceneryReserve.Rect reserve) {
        public Instance{
            if(version==SCENERY_VERSION?(reserve==null||!reserve.allowed()):reserve!=null)throw new IllegalArgumentException("scenery reservation");
        }
        public Instance(ChunkPos root,BlockPos origin,Rotation rotation,int version,int end,int mode,int endX){this(root,origin,rotation,version,end,mode,endX,null);}
        public boolean reserved(int x,int z){return reserve!=null&&reserve.contains(x,z);}
        public boolean outsideReserve(BlockPos p){if(reserve==null)return true;var q=local(p);return !reserved(q.getX(),q.getZ());}
        public Instance(ChunkPos root,BlockPos origin,Rotation rotation,int version){this(root,origin,rotation,version,GROUND,rotation==Rotation.NONE||rotation==Rotation.COUNTERCLOCKWISE_90?3:4,70);}
        public BlockPos world(BlockPos p){
            int x=p.getX(),z=p.getZ();
            return switch(rotation){
                case NONE -> origin.offset(x,p.getY(),z);
                case CLOCKWISE_90 -> origin.offset(223-z,p.getY(),x);
                case CLOCKWISE_180 -> origin.offset(223-x,p.getY(),223-z);
                case COUNTERCLOCKWISE_90 -> origin.offset(z,p.getY(),223-x);
            };
        }
        public BlockPos local(BlockPos p){
            int x=p.getX()-origin.getX(),y=p.getY()-origin.getY(),z=p.getZ()-origin.getZ();
            return switch(rotation){
                case NONE -> new BlockPos(x,y,z);
                case CLOCKWISE_90 -> new BlockPos(z,y,223-x);
                case CLOCKWISE_180 -> new BlockPos(223-x,y,223-z);
                case COUNTERCLOCKWISE_90 -> new BlockPos(223-z,y,x);
            };
        }
        public Vec3 world(Vec3 p){
            return switch(rotation){
                case NONE -> new Vec3(origin.getX()+p.x,origin.getY()+p.y,origin.getZ()+p.z);
                case CLOCKWISE_90 -> new Vec3(origin.getX()+224-p.z,origin.getY()+p.y,origin.getZ()+p.x);
                case CLOCKWISE_180 -> new Vec3(origin.getX()+224-p.x,origin.getY()+p.y,origin.getZ()+224-p.z);
                case COUNTERCLOCKWISE_90 -> new Vec3(origin.getX()+p.z,origin.getY()+p.y,origin.getZ()+224-p.x);
            };
        }
        public Vec3 local(Vec3 p){
            double x=p.x-origin.getX(),y=p.y-origin.getY(),z=p.z-origin.getZ();
            return switch(rotation){
                case NONE -> new Vec3(x,y,z);
                case CLOCKWISE_90 -> new Vec3(z,y,224-x);
                case CLOCKWISE_180 -> new Vec3(224-x,y,224-z);
                case COUNTERCLOCKWISE_90 -> new Vec3(224-z,y,x);
            };
        }
        public Direction world(Direction d){return rotation.rotate(d);}
        public AABB world(AABB b){
            Vec3 a=world(new Vec3(b.minX,b.minY,b.minZ)),z=world(new Vec3(b.maxX,b.maxY,b.maxZ));
            return new AABB(Math.min(a.x,z.x),Math.min(a.y,z.y),Math.min(a.z,z.z),Math.max(a.x,z.x),Math.max(a.y,z.y),Math.max(a.z,z.z));
        }
        public BoundingBox worldBox(int x,int y,int z,int dx,int dy,int dz){
            BlockPos a=world(new BlockPos(x,y,z)),b=world(new BlockPos(x+dx-1,y+dy-1,z+dz-1));
            return new BoundingBox(Math.min(a.getX(),b.getX()),a.getY(),Math.min(a.getZ(),b.getZ()),
                Math.max(a.getX(),b.getX()),b.getY(),Math.max(a.getZ(),b.getZ()));
        }
        public BlockPos entryFeet(){return world(new BlockPos(91,35,198));}
        public Vec3 entryPoint(){return world(new Vec3(91.5,35,198.5));}
        public Direction entryDirection(){return world(Direction.NORTH);}
        public boolean valid(){
            boolean centered=origin.getX()==root.getMinBlockX()-112&&origin.getZ()==root.getMinBlockZ()-112;
            boolean permittedOrigin=version==VERSION&&centered;
            if((version==OFFSET_VERSION&&!centered)||version==SCENERY_VERSION){
                long dx=origin.getX()-(16L*root.x-112),dz=origin.getZ()-(16L*root.z-112);
                // Exact same native StructureStart root; every whole piece must remain discoverable by vanilla ±8 references.
                permittedOrigin=dx>=-16&&dx<=16&&dz>=-16&&dz<=16
                    &&ORIGINS.contains(new Offset((int)dx,(int)dz))&&ownsCorners(0,223,0,223)
                    &&ownsCorners(64,79,224,adaptiveApproachMode==3?255:239);
            }
            return permittedOrigin&&(version==SCENERY_VERSION)==(reserve!=null)&&adaptiveApproachMode>=1&&adaptiveApproachMode<=4&&adaptiveApproachEndX>=66&&adaptiveApproachEndX<=77
                &&adaptiveApproachEnd>=-384&&adaptiveApproachEnd<=384
                &&(adaptiveApproachMode!=3||rotation==Rotation.NONE||rotation==Rotation.COUNTERCLOCKWISE_90)
                &&(adaptiveApproachMode!=4||rotation==Rotation.CLOCKWISE_90||rotation==Rotation.CLOCKWISE_180);
        }
        private boolean ownsCorners(int x0,int x1,int z0,int z1){
            for(int x:new int[]{x0,x1})for(int z:new int[]{z0,z1}){
                var q=new ChunkPos(world(new BlockPos(x,0,z)));
                if(Math.abs((long)q.x-root.x)>8||Math.abs((long)q.z-root.z)>8)return false;
            }
            return true;
        }
        public CompoundTag save(){
            var t=new CompoundTag();t.putInt("TownVersion",version);t.putInt("TownRootX",root.x);t.putInt("TownRootZ",root.z);
            t.putLong("TownOrigin",origin.asLong());t.putString("TownTurn",rotation.name());
            t.putInt("TownApproachEnd",adaptiveApproachEnd);t.putInt("TownApproachMode",adaptiveApproachMode);t.putInt("TownApproachEndX",adaptiveApproachEndX);
            if(version==SCENERY_VERSION)t.putIntArray("TownReserve",reserve.encode());return t;
        }
        static Optional<Instance> read(CompoundTag t){
            if(!t.contains("TownVersion",Tag.TAG_INT)||!t.contains("TownRootX",Tag.TAG_INT)||!t.contains("TownRootZ",Tag.TAG_INT)
                ||!t.contains("TownOrigin",Tag.TAG_LONG)||!t.contains("TownTurn",Tag.TAG_STRING)
                ||!t.contains("TownApproachEnd",Tag.TAG_INT)||!t.contains("TownApproachMode",Tag.TAG_INT)||!t.contains("TownApproachEndX",Tag.TAG_INT))return Optional.empty();
            try{
                int version=t.getInt("TownVersion");SceneryReserve.Rect reserve=null;
                if(version==SCENERY_VERSION){
                    if(!t.contains("TownReserve",Tag.TAG_INT_ARRAY))return Optional.empty();
                    var a=t.getIntArray("TownReserve");if(a.length!=4)return Optional.empty();reserve=new SceneryReserve.Rect(a[0],a[1],a[2],a[3]);
                }else if(t.contains("TownReserve"))return Optional.empty();
                var v=new Instance(new ChunkPos(t.getInt("TownRootX"),t.getInt("TownRootZ")),BlockPos.of(t.getLong("TownOrigin")),
                    Rotation.valueOf(t.getString("TownTurn")),version,t.getInt("TownApproachEnd"),t.getInt("TownApproachMode"),t.getInt("TownApproachEndX"),reserve);
                return v.valid()?Optional.of(v):Optional.empty();
            }catch(IllegalArgumentException e){return Optional.empty();}
        }
    }
    /** Detached terrain-only design. No mutable level, chunk tickets, or resources outside this source. */
    private record Candidate(Instance instance,long score){}
    public static boolean hostEligible(GenerationContext c){
        int x=c.chunkPos().getMiddleBlockX(),z=c.chunkPos().getMiddleBlockZ();
        int y=c.chunkGenerator().getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,c.heightAccessor(),c.randomState());
        return c.validBiome().test(c.biomeSource().getNoiseBiome(net.minecraft.core.QuartPos.fromBlock(x),
            net.minecraft.core.QuartPos.fromBlock(y),net.minecraft.core.QuartPos.fromBlock(z),c.randomState().sampler()));
    }
    public static Optional<Instance> preview(GenerationContext c){
        if(!hostEligible(c))return Optional.empty();
        var terrain=new TerrainMemo(c);var excluded=EnumSet.noneOf(Rotation.class);var origin=datum(c,terrain,ORIGINS.get(0));
        for(var stage:ApproachStage.values()){
            var options=candidates(c,terrain,stage,excluded,ORIGINS.get(0),origin);
            if(!options.isEmpty())return Optional.of(options.get(0).instance());
        }
        return Optional.empty();
    }
    private static boolean dryBank(NoiseColumn col,int top,BlockPos at,int min){
        for(int y=top;y>=min;y--){
            var state=col.getBlock(y);
            if(BadlandsProductionPiece.stable(state,at.atY(y)))return true;
            if(!state.getFluidState().isEmpty()||!(state.is(Blocks.SAND)||state.is(Blocks.RED_SAND)||state.is(Blocks.GRAVEL)))return false;
        }return false;
    }
    /** Per-admission detached terrain memo. No persistent world reference or
     * raw column retention. Identical candidate geometry can query the same
     * column from many stock pieces and same-root approach alternatives. */
    private static final class TerrainMemo {
        private final GenerationContext c;
        private final Long2IntOpenHashMap heights=new Long2IntOpenHashMap();
        private final Long2IntOpenHashMap lowestBearing=new Long2IntOpenHashMap();
        private final Long2IntOpenHashMap dryExterior=new Long2IntOpenHashMap();
        // A detached negative is cached too. Retain one primitive grade per column, not NoiseColumn.
        TerrainMemo(GenerationContext c){this.c=c;heights.defaultReturnValue(Integer.MIN_VALUE);lowestBearing.defaultReturnValue(Integer.MIN_VALUE);dryExterior.defaultReturnValue(Integer.MIN_VALUE);}
        int height(int x,int z){
            long key=ChunkPos.asLong(x,z);int h=heights.get(key);
            if(h==Integer.MIN_VALUE){h=c.chunkGenerator().getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,c.heightAccessor(),c.randomState());heights.put(key,h);}
            return h;
        }
        int exteriorFloor(BlockPos p){
            long key=ChunkPos.asLong(p.getX(),p.getZ());int cached=dryExterior.get(key);
            if(cached!=Integer.MIN_VALUE)return cached;
            int lo=c.heightAccessor().getMinBuildHeight(),hi=c.heightAccessor().getMaxBuildHeight();
            int top=c.chunkGenerator().getBaseHeight(p.getX(),p.getZ(),Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,c.heightAccessor(),c.randomState())-1;
            int grade=Integer.MAX_VALUE;
            if(top>lo&&top+3<hi){
                var col=c.chunkGenerator().getBaseColumn(p.getX(),p.getZ(),c.heightAccessor(),c.randomState());
                var floor=col.getBlock(top);var backing=col.getBlock(top-1);
                // Native base columns predate surface rules/features. Conservative positive evidence
                // only: final resident terrain must still satisfy the chart's actual dryExit.
                if(BadlandsProductionPiece.stable(floor,p.atY(top))&&!floor.is(Blocks.MAGMA_BLOCK)
                        &&BadlandsProductionPiece.stable(backing,p.atY(top-1))&&!backing.is(Blocks.MAGMA_BLOCK)
                        &&col.getBlock(top+1).isAir()&&col.getBlock(top+2).isAir()&&col.getBlock(top+3).isAir())grade=top;
            }
            dryExterior.put(key,grade);return grade;
        }
        int bearingBottom(BlockPos p,NativeFootingSampler sampler){
            long key=p.asLong();int bottom=lowestBearing.get(key);if(bottom!=Integer.MIN_VALUE)return bottom;
            if(sampler!=null&&sampler.available()){
                try{bottom=sampler.bearingBottom(p);lowestBearing.put(key,bottom);return bottom;}
                catch(RuntimeException unavailable){sampler.disable();/* Exact original native fallback. */}
            }
            var col=c.chunkGenerator().getBaseColumn(p.getX(),p.getZ(),c.heightAccessor(),c.randomState());
            bottom=c.heightAccessor().getMinBuildHeight();
            for(int y=p.getY()-1;y>=bottom;y--)if(BadlandsProductionPiece.stable(col.getBlock(y),p.atY(y))){bottom=y+1;break;}
            lowestBearing.put(key,bottom);return bottom;
        }
    }
    /** Select a gate grade from the adjacent unowned natural bank; never extend owned writes.
     * Seven reversible center steps plus level three-wide, two-row turnaround (11 columns).
     * A detached profile is only a ranking hint, not proof of the final resident crossing. */
    private static int exteriorGrade(TerrainMemo terrain,Instance plain,int x,int gateZ){
        int first=Integer.MAX_VALUE,previous=Integer.MAX_VALUE;
        for(int d=1;d<=7;d++){
            int z=gateZ+d;
            int grade=terrain.exteriorFloor(plain.world(new BlockPos(x,0,z)));
            if(grade==Integer.MAX_VALUE||d>1&&Math.abs((long)grade-previous)>1)return Integer.MAX_VALUE;
            if(d==1)first=grade;
            if(d>=6){
                if(d==7&&grade!=previous)return Integer.MAX_VALUE;
                if(terrain.exteriorFloor(plain.world(new BlockPos(x-1,0,z)))!=grade
                        ||terrain.exteriorFloor(plain.world(new BlockPos(x+1,0,z)))!=grade)return Integer.MAX_VALUE;
            }
            previous=grade;
        }
        return first;
    }
    private enum ApproachStage { DIRECT, EXTERIOR_BANK, UNGUIDED }
    private static BlockPos datum(GenerationContext c,TerrainMemo terrain,Offset offset){
        final int lo=c.heightAccessor().getMinBuildHeight(),hi=c.heightAccessor().getMaxBuildHeight();
        if(hi-lo<120)return null;
        int bx=c.chunkPos().getMinBlockX()-112+offset.x(),bz=c.chunkPos().getMinBlockZ()-112+offset.z();
        int[] h=new int[196];int k=0;
        for(int x=8;x<224;x+=16)for(int z=8;z<224;z+=16)h[k++]=terrain.height(bx+x,bz+z)-1;
        Arrays.sort(h);
        int base=Math.max(lo+4,Math.min(hi-116,h[h.length/2]-GROUND));
        return new BlockPos(bx,base,bz);
    }
    private static List<Candidate> candidates(GenerationContext c,TerrainMemo terrain,ApproachStage stage,Set<Rotation> excluded,Offset offset,BlockPos origin){
        if(origin==null)return List.of();
        final int lo=c.heightAccessor().getMinBuildHeight(),hi=c.heightAccessor().getMaxBuildHeight(),base=origin.getY();
        int version=offset.x()==0&&offset.z()==0?VERSION:OFFSET_VERSION;
        var options=new ArrayList<Candidate>(stage==ApproachStage.UNGUIDED?4:48);
        // Stable seed-dependent rotation ordering, never retry different native roots.
        int first=Math.floorMod(Long.hashCode(c.seed()^c.chunkPos().toLong()),4);
        for(int i=0;i<4;i++){
            Rotation r=Rotation.values()[(first+i)&3];
            if(excluded.contains(r))continue;
            boolean positive=r==Rotation.NONE||r==Rotation.COUNTERCLOCKWISE_90;
            var plain=new Instance(c.chunkPos(),origin,r,version,GROUND,positive?3:4,70);
            // Shifted invalid directions do not issue even a detached approach terrain query.
            // Mode 1/2 share their full piece footprint; 3/4 may extend differently.
            if(version==OFFSET_VERSION&&!(stage==ApproachStage.DIRECT
                    ?new Instance(c.chunkPos(),origin,r,version,GROUND,1,70):plain).valid())continue;
            if(stage==ApproachStage.DIRECT){
                for(int x=66;x<=77;x++){
                    BlockPos q=plain.world(new BlockPos(x,0,240));
                    int top=terrain.height(q.getX(),q.getZ())-1;
                    if(top<lo+1||top+3>=hi)continue;
                    NoiseColumn col=c.chunkGenerator().getBaseColumn(q.getX(),q.getZ(),c.heightAccessor(),c.randomState());
                    var state=col.getBlock(top);int mode,end;
                    if(state.is(Blocks.WATER)&&col.getBlock(top+1).isAir()){
                        mode=2;end=top-base;
                    }else if(dryBank(col,top,q,lo)&&col.getBlock(top+1).isAir()&&col.getBlock(top+2).isAir()){
                        mode=1;end=top-base;
                    }else continue;
                    var proposed=new Instance(c.chunkPos(),origin,r,version,end,mode,x);
                    if(!BadlandsAdaptiveApproach.fits(proposed,lo,hi))continue;
                    long rank=Math.abs((long)end-GROUND)*16+Math.abs(x-70)+(mode==2?128:0);
                    options.add(new Candidate(proposed,rank));
                }
            }else if(stage==ApproachStage.EXTERIOR_BANK){
                int gateZ=positive?255:239;
                for(int x=66;x<=77;x++){
                    int firstFloor=exteriorGrade(terrain,plain,x,gateZ);
                    if(firstFloor==Integer.MAX_VALUE)continue;
                    int end=firstFloor-base;
                    var deck=new Instance(c.chunkPos(),origin,r,version,end,positive?3:4,x);
                    if(!BadlandsAdaptiveApproach.fits(deck,lo,hi))continue;
                    // Direct ranks always precede these proposals; unwitnessed legacy fallback follows.
                    options.add(new Candidate(deck,8_000L+Math.abs((long)end-GROUND)+Math.abs(x-70)));
                }
            }else{
                int exteriorZ=positive?254:238;
                var outside=plain.world(new BlockPos(70,GROUND,exteriorZ));
                int landing=terrain.height(outside.getX(),outside.getZ());
                int fallback=Math.max(lo+4,Math.min(hi-6,landing))-base;
                var deck=new Instance(c.chunkPos(),origin,r,version,fallback,positive?3:4,70);
                if(BadlandsAdaptiveApproach.fits(deck,lo,hi))options.add(new Candidate(deck,10_000L+Math.abs((long)fallback-GROUND)));
            }
        }
        options.sort(Comparator.comparingLong(Candidate::score));return List.copyOf(options);
    }
    /** Protected stock starts are compared to the actual intended local columns and route,
     * not a generous phantom building box. The same confined native state is shared by nested callers. */
    public record NativePlan(Verdict verdict,Optional<Instance> instance,List<BoundingBox> logicalBoxes,
                             java.util.function.Function<BoundingBox,Verdict> relation){}
    public static NativePlan nativePlan(GenerationContext c,ChunkGeneratorStructureState confined){
        if(!hostEligible(c))return new NativePlan(Verdict.CONFLICT,Optional.empty(),List.of(),q->Verdict.CLEAR);
        var terrain=new TerrainMemo(c);
        NativeStructureProtection.Survey survey=null;boolean outpostConflict=false,pyramidConflict=false;
        var datums=new LinkedHashMap<Offset,BlockPos>();
        int min=c.heightAccessor().getMinBuildHeight(),max=c.heightAccessor().getMaxBuildHeight()-1;
        for(var offset:ORIGINS){
            var origin=datum(c,terrain,offset);datums.put(offset,origin);
            var excludedRotations=EnumSet.noneOf(Rotation.class);
            boolean considered=false,hadConflict=false;
            // Do not query exterior columns at all for a successful or unresolved direct admission.
            for(var stage:ApproachStage.values()){
                var alternatives=candidates(c,terrain,stage,excludedRotations,offset,origin);
                if(alternatives.isEmpty())continue;
                considered=true;
                if(survey==null)survey=confined==null?NativeStructureProtection.begin(c):NativeStructureProtection.begin(c,confined);
                for(var option:alternatives){
                    var i=option.instance();if(excludedRotations.contains(i.rotation()))continue;
                    Relation relation;
                    try{relation=new Relation(c,i,terrain);}catch(RuntimeException invalid){return new NativePlan(Verdict.UNKNOWN,Optional.empty(),List.of(),q->Verdict.UNKNOWN);}
                    BoundingBox search=new BoundingBox(i.origin().getX()-32,min,i.origin().getZ()-32,
                        i.origin().getX()+255,max,i.origin().getZ()+255);
                    Verdict result=Verdict.CLEAR;
                    for(String family:List.of("villages","pillager_outposts","ruined_portals","mineshafts","strongholds",
                        "desert_pyramids","jungle_temples","swamp_huts","igloos","trail_ruins","ancient_cities","woodland_mansions",
                        "ocean_monuments","shipwrecks","ocean_ruins","buried_treasures")){
                        result=survey.checkStock("minecraft:"+family,search,8,relation::apply);
                        if(result==Verdict.CONFLICT&&family.equals("pillager_outposts")&&relation.coreConflict)outpostConflict=true;
                        if(result==Verdict.CONFLICT&&family.equals("desert_pyramids")&&relation.coreConflict)pyramidConflict=true;
                        if(result!=Verdict.CLEAR)break;
                    }
                    if(result==Verdict.UNKNOWN)return new NativePlan(result,Optional.empty(),List.of(),q->Verdict.UNKNOWN);
                    if(result==Verdict.CONFLICT){hadConflict=true;if(relation.coreConflict)excludedRotations.add(i.rotation());continue;}
                    var boxes=logicalBoxes(i);
                    result=survey.checkDirected("riftstrata:wild_badlands_settlement","riftstrata:far_rift_gate",
                        search,2,boxes,relation::apply,NativeStructureProtection::knownDirected);
                    // Only a definite actual overlap permits a different geometry at this SAME native root.
                    // Uncertain source/stock metadata never manufactures a successful alternate.
                    if(result==Verdict.UNKNOWN)return new NativePlan(result,Optional.empty(),List.of(),q->Verdict.UNKNOWN);
                    if(result==Verdict.CONFLICT){hadConflict=true;if(relation.coreConflict)excludedRotations.add(i.rotation());continue;}
                    return new NativePlan(Verdict.CLEAR,Optional.of(i),List.copyOf(boxes),relation::apply);
                }
            }
            // A centered unresolved/no-fit plan is not permission to move it. Only witnessed conflict reaches another origin.
            if(offset.equals(ORIGINS.get(0))&&(!considered||!hadConflict))
                return new NativePlan(Verdict.UNKNOWN,Optional.empty(),List.of(),q->Verdict.UNKNOWN);
        }
        // Retain the original outpost path and priority unchanged.
        if(outpostConflict&&survey!=null)return scenicPlan(c,terrain,survey,datums,false);
        if(pyramidConflict&&survey!=null)return scenicPlan(c,terrain,survey,datums,true);
        return new NativePlan(Verdict.CONFLICT,Optional.empty(),List.of(),q->Verdict.CLEAR);
    }
    private static List<BoundingBox> logicalBoxes(Instance i){
        var out=new ArrayList<BoundingBox>();
        for(var ref:BadlandsProductionPiece.roster(i))out.add(BadlandsProductionPiece.bounds(i,ref.order(),ref.fragment()));
        return List.copyOf(out);
    }
    private record ScenicCandidate(Candidate candidate,SceneryReserve.Rect reserve){}
    /** Only after all ordinary same-root geometry had definite conflicts. Full actual stock envelopes are reserved,
     * never selectively ignored. Direct approaches first, then least scenic columns and original route grade. */
    private static NativePlan scenicPlan(GenerationContext c,TerrainMemo terrain,NativeStructureProtection.Survey survey,Map<Offset,BlockPos> datums,boolean desertPyramid){
        int min=c.heightAccessor().getMinBuildHeight(),max=c.heightAccessor().getMaxBuildHeight()-1;
        var envelopes=new HashMap<Offset,List<BoundingBox>>();var allowed=new HashMap<SceneryReserve.Rect,Boolean>();
        for(var stage:ApproachStage.values()){
            var eligible=new ArrayList<ScenicCandidate>();
            for(var offset:ORIGINS){
                var options=candidates(c,terrain,stage,Set.of(),offset,datums.get(offset));if(options.isEmpty())continue;
                var stock=envelopes.get(offset);
                if(stock==null){
                    var o=datums.get(offset);var search=new BoundingBox(o.getX()-32,min,o.getZ()-32,o.getX()+255,max,o.getZ()+255);
                    var result=desertPyramid?survey.desertPyramidColumns(search,8):survey.outpostEnvelopes(search,8);
                    if(result.verdict()!=Verdict.CLEAR)return new NativePlan(Verdict.UNKNOWN,Optional.empty(),List.of(),q->Verdict.UNKNOWN);
                    stock=result.boxes();envelopes.put(offset,stock);
                }
                for(var option:options){
                    var i=option.instance();SceneryReserve.Rect rect=null;boolean safe=true;
                    for(var b:stock){
                        var p=SceneryReserve.project(i,b);
                        if(p.intersectsApproach()||(p.core()!=null&&rect!=null)){safe=false;break;}
                        if(p.core()!=null){rect=p.core();if(!allowed.computeIfAbsent(rect,SceneryReserve.Rect::allowed)){safe=false;break;}}
                    }
                    if(safe&&rect!=null)eligible.add(new ScenicCandidate(option,rect));
                }
            }
            eligible.sort(Comparator.comparingInt((ScenicCandidate x)->x.reserve().area()).thenComparingLong(x->x.candidate().score()));
            for(var choice:eligible){
                var p=choice.candidate().instance();var i=new Instance(p.root(),p.origin(),p.rotation(),SCENERY_VERSION,p.adaptiveApproachEnd(),p.adaptiveApproachMode(),p.adaptiveApproachEndX(),choice.reserve());
                if(!BadlandsAdaptiveApproach.fits(i,min,max+1))continue;
                Relation relation;try{relation=new Relation(c,i,terrain);}catch(RuntimeException invalid){return new NativePlan(Verdict.UNKNOWN,Optional.empty(),List.of(),q->Verdict.UNKNOWN);}
                var o=i.origin();var search=new BoundingBox(o.getX()-32,min,o.getZ()-32,o.getX()+255,max,o.getZ()+255);
                Verdict result=Verdict.CLEAR;
                for(String family:List.of("villages","pillager_outposts","ruined_portals","mineshafts","strongholds",
                    "desert_pyramids","jungle_temples","swamp_huts","igloos","trail_ruins","ancient_cities","woodland_mansions",
                    "ocean_monuments","shipwrecks","ocean_ruins","buried_treasures")){
                    result=desertPyramid&&family.equals("desert_pyramids")
                        ?survey.checkDesertPyramidColumns(search,8,relation::apply)
                        :survey.checkStock("minecraft:"+family,search,8,relation::apply);
                    if(result!=Verdict.CLEAR)break;
                }
                if(result==Verdict.UNKNOWN)return new NativePlan(result,Optional.empty(),List.of(),q->Verdict.UNKNOWN);
                if(result==Verdict.CONFLICT)continue;
                var boxes=logicalBoxes(i);if(boxes.isEmpty())continue;
                result=survey.checkDirected("riftstrata:wild_badlands_settlement","riftstrata:far_rift_gate",search,2,boxes,relation::apply,NativeStructureProtection::knownDirected);
                if(result==Verdict.UNKNOWN)return new NativePlan(result,Optional.empty(),List.of(),q->Verdict.UNKNOWN);
                if(result==Verdict.CLEAR)return new NativePlan(result,Optional.of(i),boxes,relation::apply);
            }
        }
        return new NativePlan(Verdict.CONFLICT,Optional.empty(),List.of(),q->Verdict.CLEAR);
    }
    public static Optional<Instance> nativeAdmission(GenerationContext c){return nativePlan(c,null).instance();}
    public static Optional<Instance> nativeAdmission(GenerationContext c,ChunkGeneratorStructureState confined){return nativePlan(c,confined).instance();}
    private static final class Relation {
        final GenerationContext c;final Instance i;
        final TerrainMemo terrain;
        final List<ApproachWitness> approach;boolean coreConflict;
        private record ApproachWitness(BlockPos world,boolean foundation){}
        Relation(GenerationContext c,Instance i,TerrainMemo terrain){
            this.c=c;this.i=i;this.terrain=terrain;
            approach=BadlandsAdaptiveApproach.plan(i).cells().stream().map(row->new ApproachWitness(i.world(row.local()),row.foundation())).toList();
        }
        Verdict apply(BoundingBox box){
            try(var sampler=NativeFootingSampler.open(c).orElse(null)){
                // Exact approach cell and potential foundation interval after shared noise-column contact.
                for(var row:approach){
                    var p=row.world();
                    if(box.isInside(p))return Verdict.CONFLICT;
                    if(row.foundation()&&p.getX()>=box.minX()&&p.getX()<=box.maxX()&&p.getZ()>=box.minZ()&&p.getZ()<=box.maxZ()
                        &&box.maxY()<p.getY()&&bearingTouches(p,box,sampler))return Verdict.CONFLICT;
                }
                var o=i.origin();int x0=Math.max(o.getX(),box.minX()),x1=Math.min(o.getX()+223,box.maxX());
                int z0=Math.max(o.getZ(),box.minZ()),z1=Math.min(o.getZ()+223,box.maxZ());
                for(int wx=x0;wx<=x1;wx++)for(int wz=z0;wz<=z1;wz++){
                    var l=i.local(new BlockPos(wx,o.getY(),wz));int x=l.getX(),z=l.getZ();
                    if(i.reserved(x,z))continue;
                    int high=BadlandsProductionSource.metadata().upper(x,z),low=BadlandsProductionSource.metadata().lower(x,z);
                    if(high==255)continue;
                    if(low>high||high>=112)return Verdict.UNKNOWN;
                    int lower=o.getY()+low,upper=o.getY()+high+3;
                    if(box.maxY()>=lower){
                        if(box.minY()<=upper){coreConflict=true;return Verdict.CONFLICT;}
                        int natural=terrain.height(wx,wz);
                        if(box.minY()<=natural){coreConflict=true;return Verdict.CONFLICT;}
                    }else if(bearingTouches(new BlockPos(wx,lower,wz),box,sampler)){coreConflict=true;return Verdict.CONFLICT;}
                }
                return Verdict.CLEAR;
            }catch(Exception invalid){return Verdict.UNKNOWN;}
        }
        boolean bearingTouches(BlockPos p,BoundingBox box,NativeFootingSampler sampler){
            // The writer checks protectedCell before testing the first stable contact.
            // Include that exact bearing cell in the protection interval even though
            // it is never written. A missing bearing already spans to the world floor.
            if(p.getX()<box.minX()||p.getX()>box.maxX()||p.getZ()<box.minZ()||p.getZ()>box.maxZ())return false;
            int guardedBottom=Math.max(c.heightAccessor().getMinBuildHeight(),terrain.bearingBottom(p,sampler)-1);
            return Math.max(guardedBottom,box.minY())<=Math.min(p.getY()-1,box.maxY());
        }
    }
    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext c){
        var result=nativeAdmission(c);if(result.isEmpty())return Optional.empty();
        var i=result.get();var builder=new StructurePiecesBuilder();
        for(var p:BadlandsProductionPiece.roster(i))builder.addPiece(new BadlandsProductionPiece(i,p.order(),p.fragment()));
        // Native Structure.generate performs the original biome host test on this actual root datum.
        int x=c.chunkPos().getMiddleBlockX(),z=c.chunkPos().getMiddleBlockZ();
        int y=c.chunkGenerator().getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,c.heightAccessor(),c.randomState());
        return Optional.of(new GenerationStub(new BlockPos(x,y,z),Either.right(builder)));
    }
    public static Optional<Instance> loadedInstance(net.minecraft.server.level.ServerLevel level,net.minecraft.world.level.chunk.LevelChunk chunk){
        return BadlandsProductionWitness.loadedInstance(level,chunk);
    }
    public static Optional<Instance> fromStart(StructureStart start){
        if(start==null||!start.isValid()||!(start.getStructure() instanceof BadlandsProductionTown))return Optional.empty();
        var children=start.getPieces();if(children.isEmpty()||!(children.get(0) instanceof BadlandsProductionPiece first))return Optional.empty();
        var i=first.instance();if(i==null||!i.valid()||!i.root().equals(start.getChunkPos()))return Optional.empty();
        var roster=BadlandsProductionPiece.roster(i);
        if(children.size()!=roster.size())return Optional.empty();
        for(int n=0;n<children.size();n++){
            var ref=roster.get(n);
            if(!(children.get(n) instanceof BadlandsProductionPiece p)||p.order()!=ref.order()||p.fragment()!=ref.fragment()||!i.equals(p.instance())||!p.canonicalBounds())return Optional.empty();
        }
        return Optional.of(i);
    }
    public static Optional<Instance> fromStored(ChunkPos root,CompoundTag tag){
        if(!tag.contains("Children",Tag.TAG_LIST))return Optional.empty();
        var rows=tag.getList("Children",Tag.TAG_COMPOUND);if(rows.isEmpty())return Optional.empty();
        var base=Instance.read(rows.getCompound(0));if(base.isEmpty())return base;var i=base.get();
        var roster=BadlandsProductionPiece.roster(i);
        if(!i.root().equals(root)||rows.size()!=roster.size())return Optional.empty();
        for(int n=0;n<rows.size();n++){
            var row=rows.getCompound(n);var ref=roster.get(n);
            if(!row.getString("id").equals("riftstrata:badlands_production_piece")||!row.contains("TownPart",Tag.TAG_INT)
                ||row.getInt("TownPart")!=ref.order()||!Instance.read(row).filter(i::equals).isPresent()
                ||i.version()==SCENERY_VERSION&&(!row.contains("TownFragment",Tag.TAG_INT)||row.getInt("TownFragment")!=ref.fragment())
                ||i.version()!=SCENERY_VERSION&&row.contains("TownFragment")
                ||!Arrays.equals(row.getIntArray("BB"),BadlandsProductionPiece.boundsArray(i,ref.order(),ref.fragment())))return Optional.empty();
        }
        return base;
    }
}
