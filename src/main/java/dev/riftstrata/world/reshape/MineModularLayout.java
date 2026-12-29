package dev.riftstrata.world.reshape;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;

/** Typed, versioned immutable Mine module layout. Old asset-only save tags
 * deliberately remain a separate legacy identity. All authored asset IDs,
 * sizes, source unit membership and the nine original connector seams are
 * fixed. New routes add only bounded continuation cells between exact ports. */
final class MineModularLayout {
    static final String TAG="SurfaceMineLayout";static final int VERSION=1;static final int LOW_ROOF_VERSION=2;
    private static final String NORTH="NORTH";
    private static final String PREFIX="riftstrata:reshape/mine/";
    record LinkSpec(String connector,String source,String target,Point exit,Point entry,int normal){}
    record Link(String id,List<Point> feet){Link{feet=List.copyOf(feet);}}
    private static final List<LinkSpec> LINKS=List.of(
        new LinkSpec("rail_gallery",NORTH,"eastern_switchback_gallery",new Point(50,17,-9),new Point(50,17,-8),2),
        new LinkSpec("old_rear",NORTH,"south_deep_shaft",new Point(8,1,34),new Point(8,1,35),2),
        new LinkSpec("shaft_ore","south_deep_shaft","southwest_ore_galleries",new Point(-9,-11,44),new Point(-10,-11,44),1),
        new LinkSpec("shaft_deep","south_deep_shaft","southeast_deep_chamber",new Point(29,-23,44),new Point(30,-23,44),0),
        new LinkSpec("gallery_deep","eastern_switchback_gallery","southeast_deep_chamber",new Point(50,-7,41),new Point(50,-7,42),2),
        new LinkSpec("sorting_crosscut",NORTH,"west_crosscut",new Point(-35,1,-9),new Point(-35,1,-8),2),
        new LinkSpec("crosscut_ore","west_crosscut","southwest_ore_galleries",new Point(-35,-11,34),new Point(-35,-11,35),2));
    private static final Set<String> NORTH_PARTS=Set.of("front_0","front_1","old_side","north_lift_head","western_sorting_hall","northeast_rail_platform","lift_sorting","lift_rail","rail_gallery","old_rear","sorting_crosscut");
    private static final Map<String,String> ROOMS=Map.of("south_deep_shaft","south_deep_shaft","shaft_ore","south_deep_shaft","shaft_deep","south_deep_shaft","eastern_switchback_gallery","eastern_switchback_gallery","gallery_deep","eastern_switchback_gallery","west_crosscut","west_crosscut","crosscut_ore","west_crosscut","southwest_ore_galleries","southwest_ore_galleries","southeast_deep_chamber","southeast_deep_chamber");
    static final List<String> ORDER=List.of(NORTH,"south_deep_shaft","eastern_switchback_gallery","west_crosscut","southwest_ore_galleries","southeast_deep_chamber");
    private static final Point ZERO=new Point(0,0,0);
    private final int arm,coreHeight;private final ChunkPos root;private final BlockPos origin;private final Rotation turn;private final List<MineNetworkWing> wings;private final List<Link> links;
    private final List<MineConnectorPlanner.Cell> cells;private final Map<String,Point> delta;private final Set<Point> continuationAir;private final Set<BlockPos> apertureAir,apertureFloors;private final String digest;private final MineGradeLayout grade;
    private MineModularLayout(int arm,int coreHeight,List<MineNetworkWing> wings,List<Link> links,List<MineConnectorPlanner.Cell> cells,Map<String,Point> delta,ChunkPos root,BlockPos origin,Rotation turn){
        this.grade=null;this.arm=arm;this.coreHeight=coreHeight;this.root=root;this.origin=origin.immutable();this.turn=turn;this.wings=List.copyOf(wings);this.links=List.copyOf(links);this.cells=List.copyOf(cells);this.delta=Map.copyOf(delta);var air=new HashSet<Point>();for(var row:this.cells)if(row.kind()==MineConnectorPlanner.Kind.AIR)air.add(row.pos());continuationAir=Set.copyOf(air);apertureAir=buildApertureAir();apertureFloors=buildApertureFloors();this.digest=hash();
    }
    private MineModularLayout(MineGradeLayout grade){
        this.grade=Objects.requireNonNull(grade);this.arm=grade.arm();this.coreHeight=11;this.root=grade.root();this.origin=grade.origin();this.turn=grade.turn();
        this.wings=grade.wings().stream().map(p->new MineNetworkWing(p.asset(),pos(p.origin()),new Vec3i(p.size().x(),p.size().y(),p.size().z()),p.turn())).toList();
        this.links=grade.links().stream().map(l->new Link(l.id(),l.feet())).toList();this.cells=grade.cells();this.delta=Map.of();
        var air=new HashSet<Point>();for(var row:cells)if(row.kind()==MineConnectorPlanner.Kind.AIR)air.add(row.pos());continuationAir=Set.copyOf(air);
        this.apertureAir=grade.aperture(false);this.apertureFloors=grade.aperture(true);this.digest=grade.digest();
    }
    static MineModularLayout fromGrade(MineGradeLayout grade){return new MineModularLayout(grade);}
    boolean isGrade(){return grade!=null;}
    MineGradeLayout grade(){return grade;}
    static List<LinkSpec> linkSpecs(){return LINKS;}
    List<MineNetworkWing> wings(){return wings;}List<Link> links(){return links;}String digest(){return digest;}
    List<MineConnectorPlanner.Cell> localCells(){return cells;}
    boolean matches(int arm,int coreHeight,ChunkPos root,BlockPos origin,Rotation turn,List<MineNetworkWing> wings){return this.arm==arm&&this.coreHeight==coreHeight&&this.root.equals(root)&&this.origin.equals(origin)&&this.turn==turn&&this.wings.equals(wings);}
    Set<BlockPos> apertureFloors(){return apertureFloors;}
    boolean continuationAir(BlockPos p){return continuationAir.contains(point(p));}
    private Set<BlockPos> buildApertureFloors(){var out=new HashSet<BlockPos>();int[][] dirs={{1,0},{-1,0},{0,1},{0,-1}};for(var spec:LINKS){var a=add(spec.exit(),delta.get(spec.source()));var b=add(spec.entry(),delta.get(spec.target()));var v=dirs[spec.normal()];for(var p:List.of(a,b))for(int side=-1;side<=1;side++)out.add(new BlockPos(p.x()-v[1]*side,p.y()-1,p.z()+v[0]*side));}return Set.copyOf(out);}

    /** Exact existing source AIR at three-wide three-high aperture planes.
     * No generated continuation may overwrite these typed positions. */
    Set<BlockPos> apertureAir(){return apertureAir;}
    private Set<BlockPos> buildApertureAir(){
        var out=new HashSet<BlockPos>();int[][] dirs={{1,0},{-1,0},{0,1},{0,-1}};
        for(var spec:LINKS){var a=add(spec.exit(),delta.get(spec.source()));var b=add(spec.entry(),delta.get(spec.target()));var v=dirs[spec.normal()];for(var p:List.of(a,b))for(int side=-1;side<=1;side++)for(int y=0;y<=2;y++)out.add(new BlockPos(p.x()-v[1]*side,p.y()+y,p.z()+v[0]*side));}
        return Set.copyOf(out);
    }
    static String group(String asset){if(!asset.startsWith(PREFIX))throw new IllegalArgumentException("asset");String n=asset.substring(PREFIX.length());if(NORTH_PARTS.contains(n))return NORTH;String g=ROOMS.get(n);if(g==null)throw new IllegalArgumentException("mine group");return g;}
    private static Point point(BlockPos p){return new Point(p.getX(),p.getY(),p.getZ());}
    private static BlockPos pos(Point p){return new BlockPos(p.x(),p.y(),p.z());}
    static Point add(Point a,Point b){return new Point(Math.addExact(a.x(),b.x()),Math.addExact(a.y(),b.y()),Math.addExact(a.z(),b.z()));}
    static Point subtract(Point a,Point b){return new Point(Math.subtractExact(a.x(),b.x()),Math.subtractExact(a.y(),b.y()),Math.subtractExact(a.z(),b.z()));}
    static Box box(BlockPos p,Vec3i s){return new Box(p.getX(),p.getY(),p.getZ(),Math.addExact(p.getX(),s.getX()-1),Math.addExact(p.getY(),s.getY()-1),Math.addExact(p.getZ(),s.getZ()-1));}
    static Point vector(BlockPos p,Rotation turn){return point(StructureTemplate.transform(p,Mirror.NONE,turn,BlockPos.ZERO));}
    static Rotation inverse(Rotation turn){return switch(turn){case NONE->Rotation.NONE;case CLOCKWISE_90->Rotation.COUNTERCLOCKWISE_90;case CLOCKWISE_180->Rotation.CLOCKWISE_180;case COUNTERCLOCKWISE_90->Rotation.CLOCKWISE_90;};}
    static Box worldBox(Box b,BlockPos origin,Rotation turn){var a=add(point(origin),vector(new BlockPos(b.x0(),b.y0(),b.z0()),turn));var c=add(point(origin),vector(new BlockPos(b.x1(),b.y1(),b.z1()),turn));return new Box(Math.min(a.x(),c.x()),Math.min(a.y(),c.y()),Math.min(a.z(),c.z()),Math.max(a.x(),c.x()),Math.max(a.y(),c.y()),Math.max(a.z(),c.z()));}
    static Box worldLimit(ChunkPos root){return new Box(Math.multiplyExact(root.x-8,16),-63,Math.multiplyExact(root.z-8,16),Math.addExact(Math.multiplyExact(root.x+8,16),15),318,Math.addExact(Math.multiplyExact(root.z+8,16),15));}
    static Box localLimit(ChunkPos root,BlockPos origin,Rotation turn){var w=worldLimit(root);var inv=inverse(turn);var a=vector(new BlockPos(w.x0()-origin.getX(),w.y0()-origin.getY(),w.z0()-origin.getZ()),inv);var b=vector(new BlockPos(w.x1()-origin.getX(),w.y1()-origin.getY(),w.z1()-origin.getZ()),inv);return new Box(Math.min(a.x(),b.x()),Math.min(a.y(),b.y()),Math.min(a.z(),b.z()),Math.max(a.x(),b.x()),Math.max(a.y(),b.y()),Math.max(a.z(),b.z()));}
    static boolean mainHost(ChunkPos root,BlockPos origin,Rotation turn,int delta,int coreHeight){
        if((coreHeight!=12&&coreHeight!=11)||delta!=1||origin.getY()<-30||origin.getY()>-13)return false;
        var box=worldBox(new Box(0,0,0,18,coreHeight-1,22),origin,turn);int x=box.x0()+(box.x1()-box.x0())/2,z=box.z0()+(box.z1()-box.z0())/2;return (x>>4)==root.x&&(z>>4)==root.z;
    }
    static Optional<MineModularLayout> make(int arm,int coreHeight,List<MineNetworkWing> wings,List<Link> links,ChunkPos root,BlockPos origin,Rotation turn){
        try{
            if((coreHeight!=12&&coreHeight!=11)||!mainHost(root,origin,turn,1,coreHeight)||links.size()!=LINKS.size())return Optional.empty();var canonical=MineNetworkWing.canonical(arm);if(wings.size()!=canonical.size())return Optional.empty();
            var d=new HashMap<String,Point>();var body=new ArrayList<Box>();body.add(new Box(0,0,0,18,coreHeight-1,22));var limit=localLimit(root,origin,turn);
            if(!contains(limit,body.get(0)))return Optional.empty();
            for(int i=0;i<wings.size();i++){
                var a=canonical.get(i);var b=wings.get(i);if(!a.asset().equals(b.asset())||!a.size().equals(b.size()))return Optional.empty();String g=group(a.asset());var shift=subtract(point(b.offset()),point(a.offset()));
                if(g.equals(NORTH)&&!shift.equals(ZERO))return Optional.empty();var prior=d.putIfAbsent(g,shift);if(prior!=null&&!prior.equals(shift))return Optional.empty();
                var bb=box(b.offset(),b.size());if(!contains(limit,bb))return Optional.empty();
                // Original global host Y band fixes the upper authored ceiling;
                // movable bodies may descend within genuine build limits only.
                if(worldBox(bb,origin,turn).y1()>-13+a.offset().getY()+a.size().getY()-1)return Optional.empty();
                for(var old:body)if(intersect(bb,old).isPresent())return Optional.empty();body.add(bb);
            }
            if(!d.keySet().equals(Set.copyOf(ORDER)))return Optional.empty();var budget=new ContinuationBudget();var all=new LinkedHashMap<Point,MineConnectorPlanner.Cell>();
            for(int i=0;i<links.size();i++){
                var link=links.get(i);var spec=LINKS.get(i);if(!link.id().equals(spec.connector())||link.feet().size()<2||link.feet().size()>MineConnectorPlanner.MAX_PATH+1)return Optional.empty();
                if(!link.feet().get(0).equals(add(spec.exit(),d.get(spec.source())))||!link.feet().get(link.feet().size()-1).equals(add(spec.entry(),d.get(spec.target()))))return Optional.empty();
                var cells=MineConnectorPlanner.cells(link.feet(),spec.normal(),spec.normal(),limit,p->{budget.op();if(all.containsKey(p))return true;for(var bb:body){budget.op();if(bb.contains(p))return true;}return false;},budget);
                if(cells.isEmpty())return Optional.empty();for(var c:cells.get().cells())if(all.putIfAbsent(c.pos(),c)!=null)return Optional.empty();
            }
            return Optional.of(new MineModularLayout(arm,coreHeight,wings,links,new ArrayList<>(all.values()),d,root,origin,turn));
        }catch(RuntimeException malformed){return Optional.empty();}
    }
    private static boolean contains(Box outer,Box inner){return outer.contains(new Point(inner.x0(),inner.y0(),inner.z0()))&&outer.contains(new Point(inner.x1(),inner.y1(),inner.z1()));}
    /** Asset-relative canonical source coordinate -> exact selected local
     * coordinate. All north wayfinding anchors have zero relative delta. */
    BlockPos selectedLocal(String asset,BlockPos canonical){
        if(grade!=null){String role=asset.startsWith(PREFIX)?asset.substring(PREFIX.length()):asset;var part=grade.parts().stream().filter(p->p.asset().equals(asset)).findFirst();if(part.isPresent())role=part.get().role();return pos(grade.selected(role,point(canonical)));}
        var wing=MineNetworkWing.canonical(arm).stream().filter(w->w.asset().equals(asset)).findFirst().orElseThrow();if(!box(wing.offset(),wing.size()).contains(point(canonical)))throw new IllegalArgumentException("source anchor outside part");return pos(add(point(canonical),delta.get(group(asset))));
    }
    static BlockPos canonicalOffset(int arm,String asset){return MineNetworkWing.canonical(arm).stream().filter(w->w.asset().equals(asset)).findFirst().orElseThrow().offset();}
    private int version(){return coreHeight==11?LOW_ROOF_VERSION:VERSION;}
    private String hash(){
        var b=new StringBuilder("mine-layout:").append(version()).append('|').append(arm).append('|').append(root.toLong()).append('|').append(origin.asLong()).append('|').append(turn.name());
        if(coreHeight==11)b.append("|core-height:11");
        for(var w:wings)b.append('|').append(w.asset()).append(':').append(w.offset().getX()).append(',').append(w.offset().getY()).append(',').append(w.offset().getZ());
        for(var l:links){b.append("|link:").append(l.id());for(var p:l.feet())b.append(':').append(p.x()).append(',').append(p.y()).append(',').append(p.z());}
        for(var c:cells)b.append("|cell:").append(c.pos().x()).append(',').append(c.pos().y()).append(',').append(c.pos().z()).append(':').append(c.kind().name()).append(':').append(c.foundation());
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b.toString().getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    CompoundTag save(){
        if(grade!=null)return grade.save();
        var t=new CompoundTag();t.putInt("Version",version());if(coreHeight==11)t.putInt("CoreHeight",11);t.putString("Digest",digest);var w=new ListTag();for(var s:wings){var n=new CompoundTag();n.putString("Asset",s.asset());n.putIntArray("Offset",new int[]{s.offset().getX(),s.offset().getY(),s.offset().getZ()});w.add(n);}t.put("Pieces",w);
        var paths=new ListTag();for(var l:links){var n=new CompoundTag();n.putString("Id",l.id());int[] a=new int[l.feet().size()*3];int i=0;for(var p:l.feet()){a[i++]=p.x();a[i++]=p.y();a[i++]=p.z();}n.putIntArray("Feet",a);paths.add(n);}t.put("Links",paths);return t;
    }
    static Optional<MineModularLayout> load(CompoundTag tag,int arm,int coreHeight,ChunkPos root,BlockPos origin,Rotation turn){return load(tag,arm,coreHeight,root,origin,turn,false);}
    static Optional<MineModularLayout> load(CompoundTag tag,int arm,int coreHeight,ChunkPos root,BlockPos origin,Rotation turn,boolean grade){
        if(grade){if(coreHeight!=11||!tag.contains(TAG,Tag.TAG_COMPOUND))return Optional.empty();return MineGradeLayout.load(tag.getCompound(TAG),arm,root,origin,turn).map(MineModularLayout::fromGrade);}
        try{
            if(!tag.contains(TAG,Tag.TAG_COMPOUND))return Optional.empty();var t=tag.getCompound(TAG);
            if(coreHeight!=11&&coreHeight!=12)return Optional.empty();
            var keys=coreHeight==11?Set.of("Version","Digest","Pieces","Links","CoreHeight"):Set.of("Version","Digest","Pieces","Links");
            if(!t.getAllKeys().equals(keys)||!t.contains("Version",Tag.TAG_INT)||t.getInt("Version")!=(coreHeight==11?LOW_ROOF_VERSION:VERSION)||(coreHeight==11&&(!t.contains("CoreHeight",Tag.TAG_INT)||t.getInt("CoreHeight")!=11))||!t.contains("Digest",Tag.TAG_STRING)||!t.contains("Pieces",Tag.TAG_LIST)||!t.contains("Links",Tag.TAG_LIST))return Optional.empty();
            var canonical=MineNetworkWing.canonical(arm);var w=t.getList("Pieces",Tag.TAG_COMPOUND);var l=t.getList("Links",Tag.TAG_COMPOUND);if(w.size()!=canonical.size()||l.size()!=LINKS.size())return Optional.empty();var wings=new ArrayList<MineNetworkWing>();var links=new ArrayList<Link>();
            for(int i=0;i<w.size();i++){var n=w.getCompound(i);if(!n.getAllKeys().equals(Set.of("Asset","Offset"))||!n.contains("Asset",Tag.TAG_STRING)||!n.contains("Offset",Tag.TAG_INT_ARRAY)||!n.getString("Asset").equals(canonical.get(i).asset()))return Optional.empty();int[] a=n.getIntArray("Offset");if(a.length!=3)return Optional.empty();wings.add(new MineNetworkWing(canonical.get(i).asset(),new BlockPos(a[0],a[1],a[2]),canonical.get(i).size()));}
            for(int i=0;i<l.size();i++){var n=l.getCompound(i);if(!n.getAllKeys().equals(Set.of("Id","Feet"))||!n.contains("Id",Tag.TAG_STRING)||!n.contains("Feet",Tag.TAG_INT_ARRAY)||!n.getString("Id").equals(LINKS.get(i).connector()))return Optional.empty();int[] a=n.getIntArray("Feet");if(a.length<6||a.length%3!=0||a.length>3*(MineConnectorPlanner.MAX_PATH+1))return Optional.empty();var path=new ArrayList<Point>();for(int k=0;k<a.length;k+=3)path.add(new Point(a[k],a[k+1],a[k+2]));links.add(new Link(LINKS.get(i).connector(),path));}
            var result=make(arm,coreHeight,wings,links,root,origin,turn);return result.filter(r->r.digest.equals(t.getString("Digest")));
        }catch(RuntimeException malformed){return Optional.empty();}
    }
    List<SurfaceRoute.Cell> worldCells(BlockPos origin,Rotation turn){
        var out=new ArrayList<SurfaceRoute.Cell>();for(var c:cells){BlockState state=switch(c.kind()){
            case AIR->Blocks.AIR.defaultBlockState();case FLOOR->Blocks.DEEPSLATE_TILES.defaultBlockState();case WALL,ROOF->Blocks.DEEPSLATE_BRICKS.defaultBlockState();
            case STAIR_EAST,STAIR_WEST,STAIR_SOUTH,STAIR_NORTH->Blocks.DEEPSLATE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING,switch(c.kind()){case STAIR_EAST->Direction.EAST;case STAIR_WEST->Direction.WEST;case STAIR_SOUTH->Direction.SOUTH;default->Direction.NORTH;});};
            out.add(new SurfaceRoute.Cell(origin.offset(StructureTemplate.transform(pos(c.pos()),Mirror.NONE,turn,BlockPos.ZERO)),state.rotate(turn),c.foundation(),!c.foundation()&&(c.kind()==MineConnectorPlanner.Kind.WALL||c.kind()==MineConnectorPlanner.Kind.ROOF)));}
        return List.copyOf(out);
    }
}
