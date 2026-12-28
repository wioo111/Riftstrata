package dev.riftstrata.world.badlands;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.*;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/** New native piece format. Old jigsaw children continue their original normal save reader.
 * Each 32x32 source group has exactly one local writer for all its authored vertical sections.
 * All preflight requirements for the supplied fresh chunk are evaluated before the first write. */
public final class BadlandsProductionPiece extends StructurePiece {
    private static final DeferredRegister<StructurePieceType> TYPES=DeferredRegister.create(Registries.STRUCTURE_PIECE,"riftstrata");
    private static final RegistryObject<StructurePieceType> TYPE=TYPES.register("badlands_production_piece",()->BadlandsProductionPiece::new);
    private static final ResourceLocation STRUCTURE=new ResourceLocation("riftstrata","wild_badlands_settlement");
    static final BlockState STRATUM=Blocks.SMOOTH_RED_SANDSTONE.defaultBlockState(),AIR=Blocks.AIR.defaultBlockState();
    private final BadlandsProductionTown.Instance instance;
    private final int order,fragment;
    public record PartRef(int order,int fragment){}
    private record Slice(int x0,int z0,int x1,int z1){}
    public static void register(IEventBus bus){TYPES.register(bus);}
    public BadlandsProductionPiece(BadlandsProductionTown.Instance instance,int order){this(instance,order,0);}
    public BadlandsProductionPiece(BadlandsProductionTown.Instance instance,int order,int fragment){
        super(TYPE.get(),0,bounds(instance,order,fragment));this.instance=instance;this.order=order;this.fragment=fragment;
    }
    private BadlandsProductionPiece(StructurePieceSerializationContext c,CompoundTag t){
        super(TYPE.get(),t);
        instance=BadlandsProductionTown.Instance.read(t).orElse(null);
        order=t.contains("TownPart",Tag.TAG_INT)?t.getInt("TownPart"):-1;
        boolean shiftedMask=instance!=null&&instance.version()==4;
        fragment=shiftedMask?(t.contains("TownFragment",Tag.TAG_INT)?t.getInt("TownFragment"):-1):
            (t.contains("TownFragment")?-1:0);
    }
    public BadlandsProductionTown.Instance instance(){return instance;}
    public int order(){return order;}
    public int fragment(){return fragment;}
    // Canonical disjoint rectangle subtraction. Preserve the complete vertical
    // extent and every unreserved source column, with no native PIECE spawn areas
    // across the protected stock reservation.
    private static void addSlice(List<Slice> out,int x0,int z0,int x1,int z1){
        if(x0<=x1&&z0<=z1)out.add(new Slice(x0,z0,x1,z1));
    }
    private static List<Slice> slices(BadlandsProductionTown.Instance i,int order){
        var p=BadlandsProductionSource.metadata().parts.get(order);
        int x0=p.x(),z0=p.z(),x1=x0+p.dx()-1,z1=z0+p.dz()-1;
        var r=i.reserve();
        if(i.version()!=4||r==null)return List.of(new Slice(x0,z0,x1,z1));
        int a=Math.max(x0,r.x0()),b=Math.max(z0,r.z0()),c=Math.min(x1,r.x1()),d=Math.min(z1,r.z1());
        if(a>c||b>d)return List.of(new Slice(x0,z0,x1,z1));
        var out=new ArrayList<Slice>(4);
        addSlice(out,x0,z0,x1,b-1);addSlice(out,x0,d+1,x1,z1);
        addSlice(out,x0,b,a-1,d);addSlice(out,c+1,b,x1,d);
        return List.copyOf(out);
    }
    static List<PartRef> roster(BadlandsProductionTown.Instance i){
        if(!i.valid())throw new IllegalArgumentException("invalid badlands instance");
        var out=new ArrayList<PartRef>(136);
        for(int n=0;n<127;n++){
            int count=slices(i,n).size();
            for(int f=0;f<count;f++)out.add(new PartRef(n,f));
        }
        out.add(new PartRef(127,0));if(i.adaptiveApproachMode()==3)out.add(new PartRef(128,0));
        return List.copyOf(out);
    }
    static BoundingBox bounds(BadlandsProductionTown.Instance i,int order){return bounds(i,order,0);}
    static BoundingBox bounds(BadlandsProductionTown.Instance i,int order,int fragment){
        if(order>=0&&order<127){
            var p=BadlandsProductionSource.metadata().parts.get(order);
            var s=slices(i,order);
            if(fragment<0||fragment>=s.size())throw new IllegalArgumentException("badlands source fragment "+order+"/"+fragment);
            var q=s.get(fragment);
            return i.worldBox(q.x0(),p.y(),q.z0(),q.x1()-q.x0()+1,p.dy(),q.z1()-q.z0()+1);
        }
        if(fragment==0&&(order==127||order==128&&i.adaptiveApproachMode()==3)){
            int lo=Math.min(34,i.adaptiveApproachEnd()),hi=Math.max(34,i.adaptiveApproachEnd())+3;
            return i.worldBox(64,lo,order==127?224:240,16,hi-lo+1,16);
        }
        throw new IllegalArgumentException("badlands piece order "+order+"/"+fragment);
    }
    static int[] boundsArray(BadlandsProductionTown.Instance i,int order){return boundsArray(i,order,0);}
    static int[] boundsArray(BadlandsProductionTown.Instance i,int order,int fragment){
        var b=bounds(i,order,fragment);return new int[]{b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ()};
    }
    private static boolean intersects(BoundingBox b,ChunkPos c){
        return b.minX()<=c.getMaxBlockX()&&b.maxX()>=c.getMinBlockX()
            &&b.minZ()<=c.getMaxBlockZ()&&b.maxZ()>=c.getMinBlockZ();
    }
    private static Optional<PartRef> sourceWriter(BadlandsProductionTown.Instance i,ChunkPos c){
        var l=i.local(new BlockPos(c.getMiddleBlockX(),i.origin().getY(),c.getMiddleBlockZ()));
        if(l.getX()<0||l.getX()>=224||l.getZ()<0||l.getZ()>=224)return Optional.empty();
        var group=BadlandsProductionSource.metadata().horizontal.get((l.getX()/32)*7+l.getZ()/32);
        if(group==null)return Optional.empty();
        PartRef first=null;
        for(var p:group)for(int f=0;f<slices(i,p.order()).size();f++){
            if(intersects(bounds(i,p.order(),f),c)&&(first==null||p.order()<first.order()||p.order()==first.order()&&f<first.fragment()))
                first=new PartRef(p.order(),f);
        }
        return Optional.ofNullable(first);
    }
    static boolean ownsChunk(BadlandsProductionTown.Instance i,ChunkPos c){
        if(i.version()!=4){
            var p=i.local(new BlockPos(c.getMiddleBlockX(),i.origin().getY(),c.getMiddleBlockZ()));
            if(p.getX()>=0&&p.getX()<224&&p.getZ()>=0&&p.getZ()<224)return true;
            return p.getX()>=64&&p.getX()<80&&p.getZ()>=224&&p.getZ()<(i.adaptiveApproachMode()==3?256:240);
        }
        return sourceWriter(i,c).isPresent()||intersects(bounds(i,127,0),c)
            ||i.adaptiveApproachMode()==3&&intersects(bounds(i,128,0),c);
    }
    public boolean canonicalBounds(){
        if(instance==null||!instance.valid()||order<0||order>128||fragment<0||order==128&&instance.adaptiveApproachMode()!=3)return false;
        try{
            var b=getBoundingBox();return Arrays.equals(boundsArray(instance,order,fragment),new int[]{b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ()});
        }catch(IllegalArgumentException invalid){return false;}
    }
    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext c,CompoundTag t){
        if(instance==null||!canonicalBounds())return;
        t.merge(instance.save());t.putInt("TownPart",order);
        if(instance.version()==4)t.putInt("TownFragment",fragment);
    }
    public static boolean stable(BlockState s,BlockPos pos){
        if(!s.getFluidState().isEmpty()||s.hasBlockEntity()||s.getBlock() instanceof FallingBlock
            ||!s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,pos))return false;
        return s.is(Blocks.BEDROCK)||geological(s);
    }
    static boolean geological(BlockState s){
        return s.is(BlockTags.BASE_STONE_OVERWORLD)||s.is(BlockTags.DIRT)||s.is(BlockTags.TERRACOTTA)
            ||s.is(Blocks.RED_SANDSTONE)||s.is(Blocks.SANDSTONE)||s.is(Blocks.SMOOTH_RED_SANDSTONE)
            ||s.is(Blocks.SMOOTH_SANDSTONE)||s.is(Blocks.TUFF)||s.is(Blocks.CALCITE)||s.is(Blocks.CLAY)
            ||s.is(Blocks.MAGMA_BLOCK)||s.is(Blocks.PACKED_MUD)||s.is(Blocks.COARSE_DIRT)||s.is(Blocks.MUD)||s.is(Blocks.GRAVEL)||s.is(Blocks.SAND)||s.is(Blocks.RED_SAND)
            ||s.is(Blocks.COAL_ORE)||s.is(Blocks.DEEPSLATE_COAL_ORE)||s.is(Blocks.IRON_ORE)||s.is(Blocks.DEEPSLATE_IRON_ORE)
            ||s.is(Blocks.GOLD_ORE)||s.is(Blocks.DEEPSLATE_GOLD_ORE)||s.is(Blocks.COPPER_ORE)||s.is(Blocks.DEEPSLATE_COPPER_ORE)
            ||s.is(Blocks.REDSTONE_ORE)||s.is(Blocks.DEEPSLATE_REDSTONE_ORE)||s.is(Blocks.LAPIS_ORE)||s.is(Blocks.DEEPSLATE_LAPIS_ORE)
            ||s.is(Blocks.DIAMOND_ORE)||s.is(Blocks.DEEPSLATE_DIAMOND_ORE)||s.is(Blocks.EMERALD_ORE)||s.is(Blocks.DEEPSLATE_EMERALD_ORE);
    }
    public static boolean adaptiveReplaceable(BlockState s){
        if(s.hasBlockEntity()||s.is(Blocks.BEDROCK))return false;
        return s.isAir()||geological(s)||s.is(BlockTags.LOGS)||s.is(BlockTags.LEAVES)
            ||s.is(Blocks.WATER)||s.is(Blocks.LAVA)||s.is(Blocks.SEAGRASS)||s.is(Blocks.TALL_SEAGRASS)
            ||s.is(Blocks.KELP)||s.is(Blocks.KELP_PLANT)||s.is(Blocks.GRASS)||s.is(Blocks.TALL_GRASS)
            ||s.is(Blocks.DEAD_BUSH)||s.is(Blocks.CACTUS)||s.is(Blocks.VINE)||s.is(Blocks.GLOW_LICHEN)
            ||s.is(Blocks.SNOW)||s.is(Blocks.SNOW_BLOCK)||s.is(Blocks.ICE)||s.is(Blocks.PACKED_ICE)
            ||s.is(Blocks.POINTED_DRIPSTONE)||s.is(Blocks.DRIPSTONE_BLOCK)||s.is(Blocks.MOSS_BLOCK)||s.is(Blocks.MOSS_CARPET)
            ||s.is(Blocks.HANGING_ROOTS)||s.is(Blocks.ROOTED_DIRT)||s.is(Blocks.AZALEA)||s.is(Blocks.FLOWERING_AZALEA)
            ||s.is(Blocks.BROWN_MUSHROOM)||s.is(Blocks.RED_MUSHROOM)||s.is(Blocks.BROWN_MUSHROOM_BLOCK)
            ||s.is(Blocks.RED_MUSHROOM_BLOCK)||s.is(Blocks.MUSHROOM_STEM)||s.is(Blocks.MANGROVE_ROOTS)||s.is(Blocks.MUDDY_MANGROVE_ROOTS)
            ||s.is(Blocks.SHROOMLIGHT)||s.is(BlockTags.FLOWERS)||s.is(Blocks.FERN)||s.is(Blocks.LARGE_FERN)
            ||s.is(Blocks.SUGAR_CANE)||s.is(Blocks.BAMBOO)||s.is(Blocks.BAMBOO_SAPLING)||s.is(Blocks.LILY_PAD)||s.is(Blocks.SWEET_BERRY_BUSH)
            ||s.is(Blocks.CAVE_VINES)||s.is(Blocks.CAVE_VINES_PLANT)||s.is(Blocks.SPORE_BLOSSOM)||s.is(Blocks.SMALL_DRIPLEAF)
            ||s.is(Blocks.BIG_DRIPLEAF)||s.is(Blocks.BIG_DRIPLEAF_STEM)||s.is(Blocks.POWDER_SNOW)||s.is(Blocks.BLUE_ICE)
            ||s.is(Blocks.INFESTED_STONE)||s.is(Blocks.INFESTED_DEEPSLATE);
    }
    // Local fresh Badlands foundation contact only. Vanilla amethyst_geode
    // outer shell is full dry smooth basalt; keep it as the existing contact.
    // Never grant authority to replace that shell or inner crystal blocks.
    static boolean nativeBearing(BlockState s,BlockPos pos){
        return stable(s,pos)||s.is(Blocks.SMOOTH_BASALT)&&s.getFluidState().isEmpty()
            &&!s.hasBlockEntity()&&!(s.getBlock() instanceof FallingBlock)
            &&s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,pos);
    }
    // Exact vanilla random-patch plants. Caller still requires fresh owned
    // ProtoChunk, exact authored target and prior foreign/BE veto.
    static boolean nativeTerrainReplaceable(BlockState s){
        return adaptiveReplaceable(s)||s.is(Blocks.MELON)||s.is(Blocks.PUMPKIN);
    }
    static final int MAX_SCENIC_NATIVE_CONTACTS=4096;
    // This permission is only for already existing full, dry geode shell
    // material at a canonical authored STONE cell, never for any AIR or
    // route/fixture/loot/encounter column, never for writes or old terrain.
    static boolean scenicNativeStone(BadlandsProductionTown.Instance i,BlockPos local,BlockState actual,BlockState expected){
        int x=local.getX(),y=local.getY(),z=local.getZ();
        return i.version()==4&&x>=0&&x<224&&z>=0&&z<224&&y>=0&&y<112
            &&!i.reserved(x,z)&&BadlandsProductionSource.metadata().sceneryAllowed(x,z)
            &&expected.is(Blocks.STONE)&&y>=BadlandsProductionSource.metadata().lower(x,z)
            &&y<=BadlandsProductionSource.metadata().upper(x,z)
            &&(actual.equals(Blocks.SMOOTH_BASALT.defaultBlockState())||actual.equals(Blocks.CALCITE.defaultBlockState()))
            &&nativeBearing(actual,i.world(local));
    }
    static boolean canonicalScenicNativeStone(BadlandsProductionTown.Instance i,BlockPos world,BlockState actual,
            BadlandsProductionSource.Tile tile,int lx,int lz){
        var local=i.local(world);int x=local.getX(),y=local.getY(),z=local.getZ();
        if(i.version()!=4||x<0||x>=224||z<0||z>=224||y<0||y>=112||(x&~15)!=lx||(z&~15)!=lz
                ||i.reserved(x,z)||!BadlandsProductionSource.metadata().sceneryAllowed(x,z))return false;
        return BadlandsProductionSource.metadata().palette[tile.state(x,y,z)].equals("stone")
            &&scenicNativeStone(i,local,actual,Blocks.STONE.defaultBlockState());
    }
    static final int MAX_NATIVE_SCENERY_COLUMNS=64;
    static final BlockState SOURCE_WATER=Blocks.WATER.defaultBlockState();
    record NativeSceneryColumn(BlockPos water,BlockPos shell,BlockState shellState){}
    static long nativeSceneryKey(BlockPos pos){return BlockPos.asLong(pos.getX(),0,pos.getZ());}
    static boolean geodeShell(BlockState s,BlockPos p){
        return (s.equals(Blocks.SMOOTH_BASALT.defaultBlockState())||s.equals(Blocks.CALCITE.defaultBlockState()))&&nativeBearing(s,p);
    }
    static boolean canonicalNativeSceneryColumn(BadlandsProductionTown.Instance i,NativeSceneryColumn row,
            BadlandsProductionSource.Tile tile,int lx,int lz){
        var p=row.water();var q=row.shell();var local=i.local(p);int x=local.getX(),y=local.getY(),z=local.getZ();
        if(i.version()!=4||x<0||x>=224||z<0||z>=224||y<0||y>=112||(x&~15)!=lx||(z&~15)!=lz
                ||i.reserved(x,z)||!BadlandsProductionSource.metadata().sceneryAllowed(x,z)
                ||y>=BadlandsProductionSource.metadata().lower(x,z)||BadlandsProductionSource.metadata().upper(x,z)==255
                ||p.getY()!=q.getY()||Math.abs((long)p.getX()-q.getX())+Math.abs((long)p.getZ()-q.getZ())!=1
                ||!geodeShell(row.shellState(),q))return false;
        return BadlandsProductionSource.metadata().palette[tile.state(x,y,z)].equals("stone");
    }
    private record SceneryNeighbour(ChunkAccess chunk,List<BoundingBox> foreign){}
    private static Optional<SceneryNeighbour> sceneryNeighbour(WorldGenRegion region,ChunkPos c,
            BadlandsProductionTown.Instance instance,Map<ChunkPos,Optional<SceneryNeighbour>> suppliedNeighbours){
        return suppliedNeighbours.computeIfAbsent(c,key->{
            if(!region.hasChunk(key.x,key.z))return Optional.empty();
            var adjacent=region.getChunk(key.x,key.z,ChunkStatus.CARVERS,false);
            if(adjacent==null||adjacent.getClass()!=ProtoChunk.class||adjacent.isUpgrading()||adjacent.isOldNoiseGeneration()
                    ||adjacent.getStatus().isOrAfter(ChunkStatus.FULL))return Optional.empty();
            var protections=new ArrayList<BoundingBox>();
            if(!clearForeign(region,adjacent,instance,protections))return Optional.empty();
            return Optional.of(new SceneryNeighbour(adjacent,List.copyOf(protections)));
        });
    }
    // Read only the current WorldGenRegion's already supplied CARVERS chunks.
    // A missing horizontal neighbour cannot silently authorize a water fill.
    private NativeSceneryColumn nativeSceneryColumn(WorldGenRegion region,ChunkAccess supplied,BlockPos water,
            List<BoundingBox> foreign,BadlandsProductionSource.Tile tile,int lx,int lz,
            Map<ChunkPos,Optional<SceneryNeighbour>> suppliedNeighbours){
        var local=instance.local(water);int x=local.getX(),y=local.getY(),z=local.getZ();
        if(instance.version()!=4||y<0||y>=BadlandsProductionSource.metadata().lower(x,z)
                ||!BadlandsProductionSource.metadata().sceneryAllowed(x,z)
                ||!supplied.getBlockState(water).equals(SOURCE_WATER)
                ||!BadlandsProductionSource.metadata().palette[tile.state(x,y,z)].equals("stone"))return null;
        boolean unknown=false;
        for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL){
            var q=water.relative(direction);var c=new ChunkPos(q);ChunkAccess adjacent=supplied;var protections=foreign;
            if(!c.equals(supplied.getPos())){
                var neighbour=sceneryNeighbour(region,c,instance,suppliedNeighbours).orElse(null);
                if(neighbour==null){unknown=true;continue;}
                adjacent=neighbour.chunk();protections=neighbour.foreign();
            }
            var state=adjacent.getBlockState(q);
            if(!geodeShell(state,q))continue;
            if(protectedCell(adjacent,q,protections))throw new IllegalStateException("protected scenic geode neighbour "+q);
            var row=new NativeSceneryColumn(water,q,state);
            if(!canonicalNativeSceneryColumn(instance,row,tile,lx,lz))throw new IllegalStateException("noncanonical scenic native column "+water);
            return row;
        }
        if(unknown)throw new IllegalStateException("unavailable supplied scenic water neighbour "+water);
        return null;
    }
    private static boolean unchangedNativeScenery(WorldGenRegion region,ChunkAccess supplied,NativeSceneryColumn row,
            List<BoundingBox> foreign,BadlandsProductionTown.Instance instance,Map<ChunkPos,Optional<SceneryNeighbour>> suppliedNeighbours){
        if(!supplied.getBlockState(row.water()).equals(SOURCE_WATER)||protectedCell(supplied,row.water(),foreign))return false;
        var c=new ChunkPos(row.shell());ChunkAccess adjacent=supplied;var protections=foreign;
        if(!c.equals(supplied.getPos())){
            var neighbour=sceneryNeighbour(region,c,instance,suppliedNeighbours).orElse(null);
            if(neighbour==null)return false;
            adjacent=neighbour.chunk();protections=neighbour.foreign();
            if(adjacent.getClass()!=ProtoChunk.class||adjacent.isUpgrading()||adjacent.isOldNoiseGeneration()
                    ||adjacent.getStatus().isOrAfter(ChunkStatus.FULL))return false;
        }
        return adjacent.getBlockState(row.shell()).equals(row.shellState())&&!protectedCell(adjacent,row.shell(),protections);
    }
    private static void hold(ChunkPos chunk,BadlandsProductionTown.Instance i,String reason){
        com.mojang.logging.LogUtils.getLogger().warn("RIFTSTRATA_BADLANDS_PRODUCTION_HOLD root={} chunk={} reason={}",i.root(),chunk,reason);
    }
    static boolean clearForeign(WorldGenRegion region,ChunkAccess chunk,BadlandsProductionTown.Instance i,List<BoundingBox> foreign){
        var key=region.registryAccess().registryOrThrow(Registries.STRUCTURE).get(STRUCTURE);
        if(key==null)return false;
        var own=chunk.getAllReferences().get(key);
        if(own==null||!own.contains(i.root().toLong())||!region.hasChunk(i.root().x,i.root().z))return false;
        var ownerRoot=region.getChunk(i.root().x,i.root().z,ChunkStatus.STRUCTURE_STARTS,false);
        if(ownerRoot==null||!BadlandsProductionTown.fromStart(ownerRoot.getAllStarts().get(key)).filter(i::equals).isPresent())return false;
        // WorldGenRegion only preprovided STRUCTURE_STARTS metadata, never world blocks in external chunks.
        for(var e:chunk.getAllReferences().entrySet())for(long l:e.getValue()){
            var q=new ChunkPos(l);if(e.getKey()==key&&q.equals(i.root()))continue;
            if(!region.hasChunk(q.x,q.z))return false;
            var owner=region.getChunk(q.x,q.z,ChunkStatus.STRUCTURE_STARTS,false);
            if(owner==null)return false;
            var start=owner.getAllStarts().get(e.getKey());
            if(start==null||!start.isValid())return false;
            for(var p:start.getPieces())foreign.add(p.getBoundingBox());
        }
        for(var e:chunk.getAllStarts().entrySet()){
            if(e.getKey()==key&&chunk.getPos().equals(i.root()))continue;
            if(e.getValue().isValid())for(var p:e.getValue().getPieces())foreign.add(p.getBoundingBox());
        }
        return true;
    }
    static boolean protectedCell(ChunkAccess chunk,BlockPos p,List<BoundingBox> foreign){
        if(chunk.getBlockEntityNbt(p)!=null||chunk.getBlockEntity(p)!=null)return true;
        for(var b:foreign)if(b.isInside(p))return true;
        return false;
    }
    private record Column(int x,int z,int lower,int upper,int foot,boolean nativeScenicContact){}
    private static void write(WorldGenRegion region,ChunkAccess supplied,BlockPos w,BlockState s){
        if(supplied.getBlockState(w).equals(s))return;
        if(!region.setBlock(w,s,2))throw new IllegalStateException("native write failed "+w);
        if(!s.isAir()&&!s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,w))supplied.markPosForPostprocessing(w);
    }
    private static boolean preflight(ChunkAccess supplied,BlockPos w,BlockState target,List<BoundingBox> foreign){
        var old=supplied.getBlockState(w);
        return !protectedCell(supplied,w,foreign)&&(old.equals(target)||nativeTerrainReplaceable(old));
    }
    @Override public void postProcess(WorldGenLevel level,StructureManager structures,ChunkGenerator generator,RandomSource random,BoundingBox writable,ChunkPos chunk,BlockPos start){
        if(!(level instanceof WorldGenRegion region)||!canonicalBounds()||!region.getCenter().equals(chunk))return;
        if(order<127){
            var p=BadlandsProductionSource.metadata().parts.get(order);
            // Exact first source part in the horizontal group is sole local writer.
            var group=BadlandsProductionSource.metadata().horizontal.get((p.x()/32)*7+p.z()/32);
            if(instance.version()==4){
                // A clipped part can have two fragments in one chunk. Exactly
                // one canonical intersecting source fragment performs the
                // full unreserved tile preflight/write, never duplicate writes.
                if(sourceWriter(instance,chunk).filter(r->r.order()==order&&r.fragment()==fragment).isEmpty())return;
            }else if(group.get(0).order()!=order)return;
        }
        var supplied=region.getChunk(chunk.x,chunk.z,ChunkStatus.CARVERS,false);
        if(supplied==null||supplied.getClass()!=ProtoChunk.class||supplied.isUpgrading()||supplied.isOldNoiseGeneration()
            ||supplied.getStatus().isOrAfter(ChunkStatus.FEATURES))return;
        var foreign=new ArrayList<BoundingBox>();
        if(!clearForeign(region,supplied,instance,foreign)){hold(chunk,instance,"missing or ambiguous native structure metadata");return;}
        try{
            var footings=new HashMap<BlockPos,Integer>();
            var nativeContacts=new HashMap<BlockPos,BlockState>();
            var nativeScenery=new HashMap<Long,NativeSceneryColumn>();
            boolean success=order<127?source(region,supplied,writable,foreign,footings,nativeContacts,nativeScenery):approach(region,supplied,writable,foreign,footings);
            if(success){
                BadlandsProductionWitness.note(region.getLevel(),supplied,instance,footings,nativeContacts,nativeScenery);
                if(!nativeScenery.isEmpty())nativeScenery.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e->{var row=e.getValue();
                    com.mojang.logging.LogUtils.getLogger().info("RIFTSTRATA_BADLANDS_NATIVE_SCENERY_COLUMN root={} chunk={} water={} shell={} shellState={} waterState=minecraft:water[level=0]",instance.root(),chunk,row.water(),row.shell(),row.shellState());});
                if(!nativeContacts.isEmpty())nativeContacts.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e->
                    com.mojang.logging.LogUtils.getLogger().info("RIFTSTRATA_BADLANDS_SCENIC_NATIVE_CONTACT root={} chunk={} pos={} state={} expected=minecraft:stone",instance.root(),chunk,e.getKey(),e.getValue()));
                com.mojang.logging.LogUtils.getLogger().info("RIFTSTRATA_BADLANDS_PRODUCTION_WRITE root={} chunk={} order={}",instance.root(),chunk,order);
            }
        }catch(Exception e){hold(chunk,instance,e.toString());}
    }
    // Only the rare certified current fossil contact in the already-owned
    // scenic source column; never an AIR, fixture, protected, or global replacement.
    private static boolean fossilTarget(BlockState target,BlockPos pos){
        return geological(target)&&stable(target,pos)&&!target.is(Blocks.BEDROCK);
    }
    private boolean source(WorldGenRegion region,ChunkAccess supplied,BoundingBox writable,List<BoundingBox> foreign,Map<BlockPos,Integer> footings,Map<BlockPos,BlockState> nativeContacts,Map<Long,NativeSceneryColumn> nativeScenery)throws Exception{
        var c=supplied.getPos();BlockPos a=instance.local(new BlockPos(c.getMinBlockX(),instance.origin().getY(),c.getMinBlockZ()));
        int lx=a.getX()&~15,lz=a.getZ()&~15;
        var tile=BadlandsProductionSource.tile(lx,lz);var states=BadlandsProductionSource.states(instance.rotation());
        var columns=new ArrayList<Column>(256);var nativeSceneryPrewrite=new HashMap<Long,String>();
        var suppliedNeighbours=new HashMap<ChunkPos,Optional<SceneryNeighbour>>();
        Optional<BadlandsFreshFossil.Proof> fossil=null; // lazily attempted once on a bone conflict
        Set<BlockPos> fossilWrites=null;
        int min=region.getMinBuildHeight(),max=region.getMaxBuildHeight();
        for(int x=lx;x<lx+16;x++)for(int z=lz;z<lz+16;z++){
            if(instance.reserved(x,z))continue;
            int high=BadlandsProductionSource.metadata().upper(x,z),lower=BadlandsProductionSource.metadata().lower(x,z);
            if(high==255)continue;
            boolean scenic=instance.version()==4&&BadlandsProductionSource.metadata().sceneryAllowed(x,z);
            // Derived offline from exact grid: hidden basal geology only, at least four retained
            // courses and every source-exposed side/cavity retained. Validate loaded rows.
            if(lower>high||high>=112||tile.state(x,high,z)==0)throw new IllegalStateException("source column mask");
            for(int y=0;y<lower;y++)if(tile.state(x,y,z)==0||!geological(states[tile.state(x,y,z)]))throw new IllegalStateException("non-geological source trim");
            BlockPos bottom=instance.world(new BlockPos(x,lower,z));
            int naturalTop=region.getHeight(Heightmap.Types.WORLD_SURFACE_WG,bottom.getX(),bottom.getZ())-instance.origin().getY();
            int upper=Math.min(max-1-instance.origin().getY(),Math.max(high+3,naturalTop));
            int footing=bottom.getY()-1;
            NativeSceneryColumn preserved=null;
            while(footing>=min){
                var q=bottom.atY(footing);var old=supplied.getBlockState(q);
                if(protectedCell(supplied,q,foreign)){hold(c,instance,"protected footing "+q);return false;}
                if(nativeBearing(old,q))break;
                if(preserved==null&&instance.version()==4&&old.equals(SOURCE_WATER))
                    preserved=nativeSceneryColumn(region,supplied,q,foreign,tile,lx,lz,suppliedNeighbours);
                if(!nativeTerrainReplaceable(old)){
                    if(scenic&&old.is(Blocks.BONE_BLOCK)&&writable.isInside(q)){
                        if(fossil==null)fossil=BadlandsFreshFossil.certify(region,supplied,q);
                        if(fossil.isPresent()&&fossil.get().contains(q,old)){footing--;continue;}
                    }
                    hold(c,instance,"protected natural support "+q+" "+old);return false;
                }
                footing--;
            }
            if(footing<min){hold(c,instance,"no actual rooted contact "+bottom);return false;}
            if(preserved!=null){
                // Relinquish this whole decorative column, never create a floating
                // partial footing above a native water buffer. Keep preflight guards.
                if(nativeScenery.size()>=MAX_NATIVE_SCENERY_COLUMNS){hold(c,instance,"native scenery column capacity");return false;}
                for(int wy=footing+1;wy<=instance.origin().getY()+upper;wy++){
                    var q=bottom.atY(wy);
                    if(!writable.isInside(q)||protectedCell(supplied,q,foreign)){hold(c,instance,"protected native scenery column "+q);return false;}
                }
                long key=nativeSceneryKey(preserved.water());
                if(nativeScenery.putIfAbsent(key,preserved)!=null){hold(c,instance,"duplicate native scenery column");return false;}
                // Bounded exact original source contract rows; no later feature
                // state is silently treated as the pre-write native terrain.
                var before=new StringBuilder();
                for(int y=lower;y<=Math.min(upper,high+3);y++){
                    var p0=instance.world(new BlockPos(x,y,z));
                    if(before.length()>0)before.append('|');
                    before.append(p0.getY()).append(':').append(supplied.getBlockState(p0));
                }
                nativeSceneryPrewrite.put(key,before.toString());
                continue;
            }
            for(int wy=footing+1;wy<bottom.getY();wy++){
                var at=bottom.atY(wy);if(writable.isInside(at)&&preflight(supplied,at,STRATUM,foreign))continue;
                var old=supplied.getBlockState(at);
                if(scenic&&writable.isInside(at)&&!protectedCell(supplied,at,foreign)&&old.is(Blocks.BONE_BLOCK)){
                    if(fossil==null)fossil=BadlandsFreshFossil.certify(region,supplied,at);
                    if(fossil.isPresent()&&fossil.get().contains(at,old)){
                        if(fossilWrites==null)fossilWrites=new HashSet<>();fossilWrites.add(at);continue;
                    }
                }
                hold(c,instance,"foundation conflict "+at);return false;
            }
            boolean keptNative=false;
            for(int y=lower;y<=upper;y++){
                var local=new BlockPos(x,y,z);var q=instance.world(local);var target=y<112?states[tile.state(x,y,z)]:AIR;
                if(scenic&&target.is(Blocks.STONE)){
                    var actual=supplied.getBlockState(q);
                    if(scenicNativeStone(instance,local,actual,target)){
                        if(!writable.isInside(q)||protectedCell(supplied,q,foreign)||nativeContacts.size()>=MAX_SCENIC_NATIVE_CONTACTS){
                            hold(c,instance,"protected or bounded scenic native contact "+q);return false;
                        }
                        nativeContacts.put(q,actual);keptNative=true;continue;
                    }
                }
                if(!writable.isInside(q)||!preflight(supplied,q,target,foreign)){
                    var old=supplied.getBlockState(q);
                    if(scenic&&writable.isInside(q)&&!protectedCell(supplied,q,foreign)&&old.is(Blocks.BONE_BLOCK)&&fossilTarget(target,q)){
                        if(fossil==null)fossil=BadlandsFreshFossil.certify(region,supplied,q);
                        if(fossil.isPresent()&&fossil.get().contains(q,old)){
                            if(fossilWrites==null)fossilWrites=new HashSet<>();fossilWrites.add(q);continue;
                        }
                    }
                    hold(c,instance,"typed conflict "+q+" "+old);return false;
                }
            }
            columns.add(new Column(x,z,lower,upper,footing,keptNative));footings.put(bottom,footing);
        }
        for(var row:nativeScenery.values())if(!unchangedNativeScenery(region,supplied,row,foreign,instance,suppliedNeighbours)){
            hold(c,instance,"changed native scenery water/shell "+row.water());return false;
        }
        for(var e:nativeContacts.entrySet())if(!supplied.getBlockState(e.getKey()).equals(e.getValue())
                ||protectedCell(supplied,e.getKey(),foreign)){hold(c,instance,"changed scenic native contact "+e.getKey());return false;}
        if(fossilWrites!=null){
            var proof=fossil.orElseThrow();
            for(var at:fossilWrites)if(!writable.isInside(at)||protectedCell(supplied,at,foreign)
                    ||!proof.contains(at,supplied.getBlockState(at))){hold(c,instance,"changed certified native fossil "+at);return false;}
            com.mojang.logging.LogUtils.getLogger().info("RIFTSTRATA_BADLANDS_CERTIFIED_FOSSIL_PREWRITE root={} chunk={} template={} rotation={} translation={} observed={} projected={} ownWrites={}",
                    instance.root(),c,proof.template(),proof.rotation(),proof.translation(),proof.observed().size(),proof.projected(),fossilWrites.size());
        }
        if(!nativeScenery.isEmpty())nativeScenery.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e->{var row=e.getValue();
            com.mojang.logging.LogUtils.getLogger().info("RIFTSTRATA_BADLANDS_NATIVE_SCENERY_PREWRITE root={} chunk={} water={} shell={} rows={}",instance.root(),c,row.water(),row.shell(),nativeSceneryPrewrite.get(e.getKey()));});
        // All actual local operations were preflighted before mutation. First foundation/full solid and clear air,
        // then supported attachments, then containers (native postprocess handles neighbor shape connections).
        for(var col:columns){
            var bottom=instance.world(new BlockPos(col.x(),col.lower(),col.z()));
            for(int y=col.foot()+1;y<bottom.getY();y++){
                int localY=y-instance.origin().getY();
                BlockState fill=localY>=0?states[tile.state(col.x(),localY,col.z())]:STRATUM;
                write(region,supplied,bottom.atY(y),stable(fill,bottom.atY(y))?fill:STRATUM);
            }
            for(int y=col.lower();y<=col.upper();y++){
                var q=instance.world(new BlockPos(col.x(),y,col.z()));var s=y<112?states[tile.state(col.x(),y,col.z())]:AIR;
                if(col.nativeScenicContact()&&nativeContacts.containsKey(q))continue;
                if(s.isAir()||s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,q)&&!s.hasBlockEntity())write(region,supplied,q,s);
            }
        }
        for(var col:columns)for(int y=col.lower();y<=Math.min(111,col.upper());y++){
            var local=new BlockPos(col.x(),y,col.z());var q=instance.world(local);var s=states[tile.state(col.x(),y,col.z())];
            if(col.nativeScenicContact()&&nativeContacts.containsKey(q))continue;
            if(!s.isAir()&&(!s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,q)||s.hasBlockEntity()))write(region,supplied,q,s);
            var loot=BadlandsProductionSource.productionLoot(local);
            if(loot.isPresent()){
                if(!(region.getBlockEntity(q) instanceof RandomizableContainerBlockEntity be))throw new IllegalStateException("native container missing "+q);
                be.setLootTable(loot.get(),region.getSeed()^q.asLong());be.setChanged();
                if(be instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest)BadlandsRewardTransfer.mark(chest,instance);
            }
        }
        return true;
    }
    private boolean approach(WorldGenRegion region,ChunkAccess supplied,BoundingBox writable,List<BoundingBox> foreign,Map<BlockPos,Integer> footings){
        var plan=BadlandsAdaptiveApproach.plan(instance);
        var changes=new LinkedHashMap<BlockPos,BlockState>();var lowest=new HashMap<Long,BlockPos>();
        for(var row:plan.cells()){
            var q=instance.world(row.local());if(!new ChunkPos(q).equals(supplied.getPos()))continue;
            changes.put(q,row.state().rotate(instance.rotation()));
            if(row.foundation())lowest.merge(BlockPos.asLong(q.getX(),0,q.getZ()),q,(a,b)->a.getY()<b.getY()?a:b);
        }
        for(var bottom:lowest.values()){
            int y=bottom.getY()-1;
            while(y>=region.getMinBuildHeight()){
                var p=bottom.atY(y);var before=supplied.getBlockState(p);
                if(protectedCell(supplied,p,foreign)){hold(supplied.getPos(),instance,"approach protected bearing "+p);return false;}
                if(nativeBearing(before,p))break;
                if(changes.containsKey(p)||!nativeTerrainReplaceable(before)){hold(supplied.getPos(),instance,"approach unsupported "+p);return false;}
                changes.put(p,STRATUM);y--;
            }
            if(y<region.getMinBuildHeight()){hold(supplied.getPos(),instance,"approach no rooted bearing "+bottom);return false;}
            footings.put(bottom,y);
        }
        for(var e:changes.entrySet())if(!writable.isInside(e.getKey())||!preflight(supplied,e.getKey(),e.getValue(),foreign)){
            hold(supplied.getPos(),instance,"approach protected "+e.getKey());return false;}
        for(var e:changes.entrySet())if(e.getValue().isAir()||e.getValue().isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,e.getKey()))write(region,supplied,e.getKey(),e.getValue());
        for(var e:changes.entrySet())if(!e.getValue().isAir()&&!e.getValue().isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,e.getKey()))write(region,supplied,e.getKey(),e.getValue());
        return true;
    }
}
