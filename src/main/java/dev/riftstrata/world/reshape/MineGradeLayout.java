package dev.riftstrata.world.reshape;

import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;

/** V3 authored Mine topology. Separate from the immutable V1/V2 descriptor.
 * This contract derives all actual wing aliases, dimensions and port normals
 * from typed group poses, never from a stored arbitrary asset list. */
final class MineGradeLayout {
    static final int VERSION=3;
    static final String PREFIX="riftstrata:reshape/mine/", GRADE=PREFIX+"grade/";
    enum Group { ROOT,EAST,SORTING,SHAFT,RAIL_GALLERY,WEST,ORE,DEEP,GRADE_UP,GRADE_DOWN }
    record Pose(Point delta,Rotation turn){Pose{Objects.requireNonNull(delta);Objects.requireNonNull(turn);}}
    record Part(String role,String asset,Group group,Point canonical,Point origin,Point size,Rotation turn) {
        Point actual(Point source){return add(origin,rotate(sub(source,canonical),turn));}
        Box box(){var p=actual(canonical);var q=actual(add(canonical,new Point(size.x()-1,size.y()-1,size.z()-1)));return bounds(p,q);}
    }
    record Port(Group group,Point feet,int normal){}
    record Edge(String id,Port from,Port to){}
    record Link(String id,List<Point> feet){Link{feet=List.copyOf(feet);}}
    record Mouth(Point floor,int normal){}
    private final int arm,seam,upperHeight,lowerHeight,sortingMouth;private final boolean upperEast,lowerEast;
    private final ChunkPos root;private final BlockPos origin;private final Rotation turn;
    private final Map<Group,Pose> poses;private final List<Part> parts;private final List<Link> links;
    private final List<MineConnectorPlanner.Cell> cells;private final MineConnectorPlanner.RailSeal wetRailSeal;private final int railPort,upperPort;private final MineRaftPlan raft;private final MineRailBypass.Proof railBypass;private final MineShaftConservation.Proof shaftConservation;private final Set<Point> raisedDeparture;private final String digest;
    private MineGradeLayout(int arm,int seam,int upperHeight,int lowerHeight,int sortingMouth,boolean upperEast,boolean lowerEast,ChunkPos root,BlockPos origin,Rotation turn, Map<Group,Pose> poses,List<Part> parts,List<Link> links,List<MineConnectorPlanner.Cell> cells,MineConnectorPlanner.RailSeal wetRailSeal,int railPort,MineRailBypass.Proof railBypass,boolean conserveShafts,int upperPort,Set<Point> raisedDeparture,MineRaftPlan raft){
        this.arm=arm;this.seam=seam;this.upperHeight=upperHeight;this.lowerHeight=lowerHeight;this.sortingMouth=sortingMouth;this.upperEast=upperEast;this.lowerEast=lowerEast;this.root=root;this.origin=origin.immutable();this.turn=turn;this.poses=Map.copyOf(poses);this.parts=List.copyOf(parts);this.links=List.copyOf(links);this.cells=List.copyOf(cells);this.wetRailSeal=wetRailSeal;this.railPort=railPort;this.upperPort=upperPort;this.raft=raft;this.raisedDeparture=Set.copyOf(raisedDeparture);this.railBypass=railBypass;this.shaftConservation=conserveShafts?MineShaftConservation.proof(parts):null;this.digest=hash();
    }
    private static Point p(int x,int y,int z){return new Point(x,y,z);}
    private static final Point ZERO=p(0,0,0);
    static Point add(Point a,Point b){return p(Math.addExact(a.x(),b.x()),Math.addExact(a.y(),b.y()),Math.addExact(a.z(),b.z()));}
    static Point sub(Point a,Point b){return p(Math.subtractExact(a.x(),b.x()),Math.subtractExact(a.y(),b.y()),Math.subtractExact(a.z(),b.z()));}
    static Point rotate(Point a,Rotation r){return switch(r){case NONE->a;case CLOCKWISE_90->p(Math.negateExact(a.z()),a.y(),a.x());case CLOCKWISE_180->p(Math.negateExact(a.x()),a.y(),Math.negateExact(a.z()));case COUNTERCLOCKWISE_90->p(a.z(),a.y(),Math.negateExact(a.x()));};}
    private static final Point[] DIR={p(1,0,0),p(-1,0,0),p(0,0,1),p(0,0,-1)};
    static int normal(int n,Rotation r){var a=rotate(DIR[n],r);for(int k=0;k<4;k++)if(a.equals(DIR[k]))return k;throw new IllegalArgumentException("normal");}
    private static Box bounds(Point a,Point b){return new Box(Math.min(a.x(),b.x()),Math.min(a.y(),b.y()),Math.min(a.z(),b.z()),Math.max(a.x(),b.x()),Math.max(a.y(),b.y()),Math.max(a.z(),b.z()));}
    private static boolean inside(Box a,Box b){return a.contains(p(b.x0(),b.y0(),b.z0()))&&a.contains(p(b.x1(),b.y1(),b.z1()));}
    private static Group group(String id){return switch(id){
        case "front_0","front_1","north_lift_head","northeast_rail_platform","lift_rail","rail_gallery"->Group.ROOT;
        case "old_side"->Group.EAST;
        case "western_sorting_hall","lift_sorting","sorting_crosscut"->Group.SORTING;
        case "south_deep_shaft","shaft_ore","shaft_deep","old_rear"->Group.SHAFT;
        case "eastern_switchback_gallery","gallery_deep"->Group.RAIL_GALLERY;
        case "west_crosscut","crosscut_ore"->Group.WEST;
        case "southwest_ore_galleries"->Group.ORE;
        case "southeast_deep_chamber"->Group.DEEP;default->throw new IllegalArgumentException("role");};}
    private static Point point(Vec3i v){return p(v.getX(),v.getY(),v.getZ());}
    private static Point transform(Port port,Map<Group,Pose> poses){var pose=poses.get(port.group());return add(rotate(port.feet(),pose.turn()),pose.delta());}
    private static int transformNormal(Port port,Map<Group,Pose> poses){return normal(port.normal(),poses.get(port.group()).turn());}
    private static Part part(String role,String asset,Group group,Point canonical,Point size,Map<Group,Pose> poses){
        var pose=Objects.requireNonNull(poses.get(group));return new Part(role,asset,group,canonical,add(rotate(canonical,pose.turn()),pose.delta()),size,pose.turn());
    }
    static List<Part> roster(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,Map<Group,Pose> poses){return roster(arm,seam,uh,lh,sortingMouth,ue,le,poses,0);}
    static List<Part> roster(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,Map<Group,Pose> poses,int railPort){return roster(arm,seam,uh,lh,sortingMouth,ue,le,poses,railPort,false);}
    static List<Part> roster(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,Map<Group,Pose> poses,int railPort,boolean conserveShafts){return roster(arm,seam,uh,lh,sortingMouth,ue,le,poses,railPort,conserveShafts,0);}
    static boolean validUpperPort(int port){return port==0||port==2||port==6||port==12||port==13||port==24||highPorchPort(port);}
    static int upperCenter(int port){if(!validUpperPort(port))throw new IllegalArgumentException("upper port");return port==0||raisedUpperPort(port)?3:port;}
    static boolean raisedUpperPort(int port){return port==12||port==13||port==24||highPorchPort(port);}
    // Port 27 is the serialized footing family. Internal values encode
    // canonical anchor index (stable ordered old 26 roster) and depth.
    // Never serialize the internal value in the old signed-byte field.
    static final int FOOTING_PORT_FIRST=27, FOOTING_DEPTH_MAX=7;
    private static final List<BlockPos> FOOTING_ANCHORS=List.of(
        new BlockPos(1,0,20),new BlockPos(1,0,21),
        new BlockPos(2,0,19),new BlockPos(2,0,20),new BlockPos(2,0,21),new BlockPos(2,0,22),
        new BlockPos(3,0,19),new BlockPos(3,0,20),new BlockPos(3,0,21),new BlockPos(3,0,22),
        new BlockPos(4,0,19),new BlockPos(4,0,20),new BlockPos(4,0,21),new BlockPos(4,0,22),
        new BlockPos(5,0,16),new BlockPos(5,0,17),new BlockPos(5,0,18),new BlockPos(5,0,19),new BlockPos(5,0,20),new BlockPos(5,0,21),
        new BlockPos(6,0,16),new BlockPos(6,0,17),new BlockPos(6,0,18),new BlockPos(6,0,19),new BlockPos(6,0,20),new BlockPos(6,0,21),
        new BlockPos(7,0,20),new BlockPos(7,0,21));
    private static boolean footingAnchorIndex(int index){
        // Six old polished-deepslate anchors must remain dry and are never
        // repurposed; both arms have the same canonical source roster.
        return index>=0&&index<FOOTING_ANCHORS.size()&&!(index>=20&&index<=24)&&index!=26;
    }
    static boolean footingPort(int port){
        return port>=FOOTING_PORT_FIRST&&port<FOOTING_PORT_FIRST+FOOTING_ANCHORS.size()*FOOTING_DEPTH_MAX
            &&footingAnchorIndex((port-FOOTING_PORT_FIRST)/FOOTING_DEPTH_MAX);
    }
    static int makeFootingPort(BlockPos anchor,int depth){
        return makeFootingPort(FOOTING_ANCHORS.indexOf(anchor),depth);
    }
    private static int makeFootingPort(int index,int depth){
        if(!footingAnchorIndex(index)||depth<1||depth>FOOTING_DEPTH_MAX)throw new IllegalArgumentException("footing profile");
        return FOOTING_PORT_FIRST+index*FOOTING_DEPTH_MAX+(depth-1);
    }
    private static int footingIndex(int port){if(!footingPort(port))throw new IllegalArgumentException("footing port");return (port-FOOTING_PORT_FIRST)/FOOTING_DEPTH_MAX;}
    static BlockPos footingAnchor(int port){return FOOTING_ANCHORS.get(footingIndex(port));}
    static int footingDepth(int port){footingIndex(port);return (port-FOOTING_PORT_FIRST)%FOOTING_DEPTH_MAX+1;}
    static String footingAsset(int port){return "riftstrata:ancient/expansion_mine_grade_west_footing_v5_depth_"+footingDepth(port);}
    // 223 is a distinct internal profile, never a single-footing code.
    // The serialized discriminator 28 belongs only to this family.
    private static final int RAFT_APERTURE=28;
    static boolean splitRootPort(int port){return port==26||footingPort(port)||port==MineRaftPlan.PORT;}
    static Box raftReserve(){return new Box(1,-8,16,7,-1,22);}
    static boolean highPorchPort(int port){return port==25||splitRootPort(port);}
    static int upperFloor(int port){if(!validUpperPort(port))throw new IllegalArgumentException("upper port floor");return highPorchPort(port)?5:port==24?4:raisedUpperPort(port)?port-10:1;}
    /** Exact raised two-wide landing source roles: 1 solid support, 2 stair, 3 clear AIR. */
    static int raisedUpperRole(int port,BlockPos p){
        if(highPorchPort(port)||!raisedUpperPort(port)||p.getX()<2||p.getX()>7||p.getZ()<20||p.getZ()>21)return 0;
        int height=upperFloor(port),feet=Math.min(height,9-p.getX()),y=p.getY();
        if(y>=1&&y<feet)return y==feet-1&&p.getX()>=9-height?2:1;
        return y>=feet&&y<=feet+(port==24?2:1)?3:0;
    }
    static String upperRootAsset(int arm,int port){if(arm<0||arm>1||!validUpperPort(port))throw new IllegalArgumentException("upper port asset");if(splitRootPort(port))port=26;return "riftstrata:ancient/expansion_mine_grade_west_"+arm+(port==0?"":"_upper_port_"+port+(port==26?"_v4_front":port==25?"_v3":port==24?"_v2":"_v1"));}
    static String upperReturnAsset(int arm){if(arm<0||arm>1)throw new IllegalArgumentException("upper return asset");return "riftstrata:ancient/expansion_mine_grade_west_"+arm+"_upper_port_26_v4_return";}
    static Vec3i rootSize(int port){if(!validUpperPort(port))throw new IllegalArgumentException("upper port size");return new Vec3i(10,11,splitRootPort(port)?15:23);}
    Vec3i rootSize(){return rootSize(upperPort);}
    static List<Part> roster(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,Map<Group,Pose> poses,int railPort,boolean conserveShafts,int upperPort){
        if(arm<0||arm>1||!validUpperPort(upperPort)||upperPort!=0&&!conserveShafts||!(seam>=6&&seam<=16||seam==20)||!height(uh)||!height(lh)||sortingMouth!=13&&sortingMouth!=17&&sortingMouth!=26||!poses.keySet().equals(EnumSet.allOf(Group.class))||!poses.get(Group.ROOT).equals(new Pose(ZERO,Rotation.NONE))||poses.get(Group.EAST).turn()!=Rotation.NONE)throw new IllegalArgumentException("profile");
        var out=new ArrayList<Part>();
        out.add(part("core_west",upperRootAsset(arm,upperPort),Group.ROOT,ZERO,point(rootSize(upperPort)),poses));
        if(splitRootPort(upperPort))out.add(part("core_west_return",upperReturnAsset(arm),Group.ROOT,p(1,0,15),p(9,11,8),poses));
        if(footingPort(upperPort)){
            var anchor=footingAnchor(upperPort);int depth=footingDepth(upperPort);
            out.add(part("core_west_footing",footingAsset(upperPort),Group.ROOT,p(anchor.getX(),-depth,anchor.getZ()),p(1,depth,1),poses));
        }
        out.add(part("west_skin",GRADE+"west_skin_"+String.format(Locale.ROOT,"%02d",seam),Group.ROOT,p(10,0,0),p(1,11,23),poses));
        out.add(part("core_east",GRADE+"core_east_"+arm,Group.EAST,p(10,0,0),p(9,11,23),poses));
        out.add(part("east_skin",GRADE+"east_skin_"+String.format(Locale.ROOT,"%02d",seam),Group.EAST,p(9,0,0),p(1,11,23),poses));
        for(var wing:MineNetworkWing.canonical(arm)){
            String id=wing.asset().substring(PREFIX.length());String asset=wing.asset();Point pos=point(wing.offset());
            if(id.startsWith("front_")){asset=GRADE+id;pos=p(6,-1,-12);}
            if(id.equals("north_lift_head")||id.equals("western_sorting_hall"))asset=GRADE+id;
            if(id.equals("western_sorting_hall")&&sortingMouth!=13)asset=GRADE+id+"_mouth_"+sortingMouth;
            if(id.equals("old_rear"))pos=p(6,-1,23);
            asset=MineRailBypass.variantAsset(id,asset,railPort);out.add(part(id,asset,group(id),pos,point(wing.size()),poses));
        }
        out.add(part("grade_upper",conserveShafts?MineShaftConservation.asset(uh,ue,true):GRADE+"shaft_"+uh+"_"+(ue?"east":"south"),Group.GRADE_UP,ZERO,p(7,uh,7),poses));
        out.add(part("grade_lower",conserveShafts?MineShaftConservation.asset(lh,le,true):GRADE+"shaft_"+lh+"_"+(le?"east":"south"),Group.GRADE_DOWN,ZERO,p(7,lh,7),poses));
        return List.copyOf(out);
    }
    private static boolean height(int h){return h==18||h==28;}
    private static Port port(Group g,int x,int y,int z,int n){return new Port(g,p(x,y,z),n);}
    private static Port endShaft(Group g,boolean east){return east?port(g,6,1,3,0):port(g,3,1,6,2);}
    static List<Edge> edges(int seam,int uh,int lh,boolean ue,boolean le){return edges(seam,uh,lh,ue,le,0);}
    static Port upperRootPort(int port){return port(Group.ROOT,upperCenter(port),upperFloor(port),22,2);}
    static Port upperShaftPort(int uh){return port(Group.GRADE_UP,3,uh-4,0,2);}
    static List<Edge> edges(int seam,int uh,int lh,boolean ue,boolean le,int railPort){return edges(seam,uh,lh,ue,le,railPort,0);}
    static List<Edge> edges(int seam,int uh,int lh,boolean ue,boolean le,int railPort,int upperPort){return List.of(
        new Edge("core_skin_crossing",port(Group.ROOT,10,1,seam,0),port(Group.EAST,9,1,seam,0)),
        new Edge("upper_shaft_approach",upperRootPort(upperPort),upperShaftPort(uh)),
        new Edge("lower_shaft_sorting",endShaft(Group.GRADE_UP,ue),port(Group.SORTING,-35,9,-56,2)),
        new Edge("rail_gallery",railPort==0?port(Group.ROOT,50,17,-9,2):MineRailBypass.rootPort(railPort),port(Group.RAIL_GALLERY,50,17,-8,2)),
        new Edge("sorting_crosscut",port(Group.SORTING,-35,1,-9,2),port(Group.WEST,-35,1,-8,2)),
        new Edge("old_rear",port(Group.SORTING,-1,9,-26,0),port(Group.SHAFT,8,1,23,2)),
        new Edge("crosscut_ore",port(Group.WEST,-35,-11,34,2),port(Group.ORE,-35,-11,35,2)),
        new Edge("shaft_ore",port(Group.SHAFT,-9,-11,44,1),port(Group.ORE,-10,-11,44,1)),
        new Edge("shaft_deep",port(Group.SHAFT,29,-23,44,0),port(Group.DEEP,30,-23,44,0)),
        new Edge("gallery_deep_upper",port(Group.RAIL_GALLERY,50,-7,41,2),port(Group.GRADE_DOWN,3,lh-4,0,2)),
        new Edge("gallery_deep_lower",endShaft(Group.GRADE_DOWN,le),port(Group.DEEP,50,-7,42,2)));
    }
    List<Mouth> mouths(){var a=port(Group.SORTING,sortingMouth-56,8,-19,2);var b=port(Group.ROOT,50,16,-57,3);return List.of(new Mouth(transform(a,poses),transformNormal(a,poses)),new Mouth(transform(b,poses),transformNormal(b,poses)));}
    static Optional<MineGradeLayout> make(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,ChunkPos root,BlockPos origin,Rotation turn,Map<Group,Pose> poses,List<Link> links){
        return make(arm,seam,uh,lh,sortingMouth,ue,le,root,origin,turn,poses,links,false);
    }
    static Optional<MineGradeLayout> make(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,ChunkPos root,BlockPos origin,Rotation turn,Map<Group,Pose> poses,List<Link> links,boolean wetRail){
        return make(arm,seam,uh,lh,sortingMouth,ue,le,root,origin,turn,poses,links,wetRail,0);
    }
    static Optional<MineGradeLayout> make(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,ChunkPos root,BlockPos origin,Rotation turn,Map<Group,Pose> poses,List<Link> links,boolean wetRail,int wetRailVestibule){return make(arm,seam,uh,lh,sortingMouth,ue,le,root,origin,turn,poses,links,wetRail,wetRailVestibule,0);}
    static Optional<MineGradeLayout> make(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,ChunkPos root,BlockPos origin,Rotation turn,Map<Group,Pose> poses,List<Link> links,boolean wetRail,int wetRailVestibule,int railPort){return make(arm,seam,uh,lh,sortingMouth,ue,le,root,origin,turn,poses,links,wetRail,wetRailVestibule,railPort,false);}
    static Optional<MineGradeLayout> make(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,ChunkPos root,BlockPos origin,Rotation turn,Map<Group,Pose> poses,List<Link> links,boolean wetRail,int wetRailVestibule,int railPort,boolean conserveShafts){return make(arm,seam,uh,lh,sortingMouth,ue,le,root,origin,turn,poses,links,wetRail,wetRailVestibule,railPort,conserveShafts,0);}
    static Optional<MineGradeLayout> make(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,ChunkPos root,BlockPos origin,Rotation turn,Map<Group,Pose> poses,List<Link> links,boolean wetRail,int wetRailVestibule,int railPort,boolean conserveShafts,int upperPort){
        return make(arm,seam,uh,lh,sortingMouth,ue,le,root,origin,turn,poses,links,wetRail,wetRailVestibule,railPort,conserveShafts,upperPort,null);
    }
    static Optional<MineGradeLayout> make(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,ChunkPos root,BlockPos origin,Rotation turn,Map<Group,Pose> poses,List<Link> links,boolean wetRail,int wetRailVestibule,int railPort,boolean conserveShafts,int upperPort,MineRaftPlan raft){
        try{return makeProspective(arm,seam,uh,lh,sortingMouth,ue,le,root,origin,turn,poses,links,wetRail,wetRailVestibule,railPort,conserveShafts,upperPort,new ContinuationBudget(),raft);}catch(RuntimeException malformed){return Optional.empty();}
    }
    static Optional<MineGradeLayout> makeProspective(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,ChunkPos root,BlockPos origin,Rotation turn,Map<Group,Pose> poses,List<Link> links,boolean wetRail,int wetRailVestibule,int railPort,boolean conserveShafts,int upperPort,ContinuationBudget budget){
        return makeProspective(arm,seam,uh,lh,sortingMouth,ue,le,root,origin,turn,poses,links,wetRail,wetRailVestibule,railPort,conserveShafts,upperPort,budget,null);
    }
    static Optional<MineGradeLayout> makeProspective(int arm,int seam,int uh,int lh,int sortingMouth,boolean ue,boolean le,ChunkPos root,BlockPos origin,Rotation turn,Map<Group,Pose> poses,List<Link> links,boolean wetRail,int wetRailVestibule,int railPort,boolean conserveShafts,int upperPort,ContinuationBudget budget,MineRaftPlan raft){
            if((upperPort==MineRaftPlan.PORT)!=(raft!=null))return Optional.empty();
            if(raft!=null){
                // Reconstruct the exact bounded plan even on the prospective
                // path. No invalid/aliased bytes acquire a persisted profile.
                var depths=raft.depths();boolean negative=false;
                for(byte depth:depths){budget.op();if(depth<0)negative=true;}
                // decode's sole negative bridge tests up to four linear
                // canonical-neighbour lookups; precharge that bounded work.
                if(negative)for(int i=0;i<4*MineRaftPlan.anchors().size();i++)budget.op();
                var decoded=MineRaftPlan.decode(depths);
                if(decoded.isEmpty()||!decoded.get().equals(raft))return Optional.empty();
            }
            if(railPort<0||railPort>MineRailBypass.MAX_PORT||railPort!=0&&wetRail||!validUpperPort(upperPort)||upperPort!=0&&!conserveShafts)return Optional.empty();
            if(wetRailVestibule!=0&&(!wetRail||wetRailVestibule<3||wetRailVestibule>MineConnectorPlanner.MAX_ROOT_VESTIBULE_PLANES))return Optional.empty();
            if(!MineModularLayout.mainHost(root,origin,turn,1,11))return Optional.empty();
            var parts=roster(arm,seam,uh,lh,sortingMouth,ue,le,poses,railPort,conserveShafts,upperPort);var limit=MineModularLayout.localLimit(root,origin,turn);var bodies=new ArrayList<Box>();
            // Keep the natural bearing below the exact authored footing
            // read-only in both prospective and persisted reconstruction.
            // It is deliberately not a Part or a generated route cell.
            Point bearing=null;
            if(footingPort(upperPort)){
                var a=footingAnchor(upperPort);
                bearing=p(a.getX(),-footingDepth(upperPort)-1,a.getZ());
                budget.op();if(!limit.contains(bearing))return Optional.empty();
            }
            final Point readOnlyBearing=bearing;
            // Exclusion only: the conservative box is never a Part, route,
            // or write permission. Actual raft writes are individually proved
            // by MineRaftPlan and placement, with natural bearings read-only.
            final Box raftExclusion=raft==null?null:raftReserve();
            if(raftExclusion!=null){budget.op();if(!inside(limit,raftExclusion))return Optional.empty();}
            for(var part:parts){var bb=part.box();
                if(raftExclusion!=null){budget.op();if(intersect(raftExclusion,bb).isPresent())return Optional.empty();}
                if(readOnlyBearing!=null){budget.op();if(bb.contains(readOnlyBearing))return Optional.empty();}
                // Old authored per-body upper-grade rule remains. The new
                // vertical shafts are underground and cannot rise above core roof.
                int ceiling=part.group()==Group.GRADE_UP||part.group()==Group.GRADE_DOWN?Math.addExact(origin.getY(),10):Math.addExact(-13,Math.addExact(part.canonical().y(),part.size().y()-1));
                if(!inside(limit,bb)||MineModularLayout.worldBox(bb,origin,turn).y1()>ceiling||bodies.stream().anyMatch(old->intersect(old,bb).isPresent()))return Optional.empty();bodies.add(bb);}
            var specs=edges(seam,uh,lh,ue,le,railPort,upperPort);if(links.size()!=specs.size())return Optional.empty();
            var rows=new LinkedHashMap<Point,MineConnectorPlanner.Cell>();MineConnectorPlanner.RailSeal seal=null;MineRailBypass.Proof bypass=null;Set<Point> raisedDeparture=Set.of();
            // Exact signed X/Z tile index; all intersecting boxes registered.
            var tiles=new HashMap<Long,List<Box>>();
            for(var body:bodies)for(int x=body.x0()>>4;x<=body.x1()>>4;x++)for(int z=body.z0()>>4;z<=body.z1()>>4;z++){budget.op();tiles.computeIfAbsent(ChunkPos.asLong(x,z),k->new ArrayList<>()).add(body);}
            for(int i=0;i<links.size();i++){
                var link=links.get(i);var edge=specs.get(i);var feet=link.feet();if(!link.id().equals(edge.id())||feet.size()<2||!feet.get(0).equals(transform(edge.from(),poses))||!feet.get(feet.size()-1).equals(transform(edge.to(),poses)))return Optional.empty();
                var route=MineConnectorPlanner.cells(feet,transformNormal(edge.from(),poses),transformNormal(edge.to(),poses),limit,p->{budget.op();if(readOnlyBearing!=null){budget.op();if(readOnlyBearing.equals(p))return true;}if(raftExclusion!=null){budget.op();if(raftExclusion.contains(p))return true;}if(rows.containsKey(p))return true;var tile=tiles.get(ChunkPos.asLong(p.x()>>4,p.z()>>4));if(tile!=null)for(var body:tile){budget.op();if(body.contains(p))return true;}return false;},budget);
                if(route.isEmpty())return Optional.empty();
                boolean raised=raisedUpperPort(upperPort)&&link.id().equals("upper_shaft_approach");
                if(raised){var exact=new LinkedHashSet<Point>();MineConnectorPlanner.anyDepartureSection(feet.get(0),feet.get(feet.size()-1),transformNormal(edge.from(),poses),budget,p->{exact.add(p);return false;});
                    if(exact.size()!=0&&exact.size()!=21)return Optional.empty();
                    if(upperPort==24||highPorchPort(upperPort)){
                        // Only the new high variant requires two real flat typed
                        // planes. Neither a direct seam nor a target endpoint is
                        // a generated collar. Old persisted variants unchanged.
                        var start=upperRootPort(upperPort).feet();
                        if(feet.size()<4||!feet.get(0).equals(start)||!feet.get(1).equals(p(start.x(),start.y(),start.z()+1))||!feet.get(2).equals(p(start.x(),start.y(),start.z()+2))||exact.size()!=21)return Optional.empty();
                        var second=feet.get(2);
                        for(int side=-1;side<=1;side++)for(int y=-1;y<=3;y++){budget.op();exact.add(MineConnectorPlanner.lane(second,2,side,y));}
                        for(int side:new int[]{-2,2})for(int y=0;y<=2;y++){budget.op();exact.add(MineConnectorPlanner.lane(second,2,side,y));}
                        if(exact.size()!=42)return Optional.empty();
                    }
                    for(var p:exact){budget.op();if(rows.containsKey(p))return Optional.empty();}raisedDeparture=Set.copyOf(exact);}
                for(var row:route.get().cells()){
                    if(raftExclusion!=null){budget.op();if(raftExclusion.contains(row.pos()))return Optional.empty();}
                    if(rows.putIfAbsent(row.pos(),row)!=null)return Optional.empty();
                }
                if(raised)for(var p:raisedDeparture){budget.op();var row=rows.get(p);if(row==null)return Optional.empty();
                    if(upperPort==24||highPorchPort(upperPort)){int h=upperFloor(upperPort);var kind=p.y()==h-1?MineConnectorPlanner.Kind.FLOOR:p.y()==h+3?MineConnectorPlanner.Kind.ROOF:Math.abs(p.x()-upperCenter(upperPort))==2?MineConnectorPlanner.Kind.WALL:MineConnectorPlanner.Kind.AIR;
                        if(row.kind()!=kind||row.foundation()!=(kind==MineConnectorPlanner.Kind.FLOOR))return Optional.empty();}
                }
                if(railPort!=0&&link.id().equals("rail_gallery")){bypass=MineRailBypass.proof(railPort,feet.get(0),transformNormal(edge.from(),poses),feet.get(feet.size()-1),transformNormal(edge.to(),poses),route.get()).orElse(null);if(bypass==null)return Optional.empty();}
                if(wetRail&&link.id().equals("rail_gallery")){var flat=MineConnectorPlanner.flatRailSeal(route.get(),budget);if(flat.isEmpty())return Optional.empty();seal=MineConnectorPlanner.rootVestibuleSeal(flat.get(),route.get(),wetRailVestibule,budget).orElse(null);if(seal==null)return Optional.empty();}
            }
            if(readOnlyBearing!=null){budget.op();if(rows.containsKey(readOnlyBearing))return Optional.empty();}
            if(wetRail!=(seal!=null)||(railPort!=0)!=(bypass!=null))return Optional.empty();
            return Optional.of(new MineGradeLayout(arm,seam,uh,lh,sortingMouth,ue,le,root,origin,turn,poses,parts,links,new ArrayList<>(rows.values()),seal,railPort,bypass,conserveShafts,upperPort,raisedDeparture,raft));
    }
    private String hash(){
        try{var md=MessageDigest.getInstance("SHA-256");StringBuilder s=new StringBuilder("3|").append(arm).append('|').append(seam).append('|').append(upperHeight).append('|').append(lowerHeight).append('|').append(sortingMouth).append('|').append(upperEast).append('|').append(lowerEast).append('|').append(root.x).append('|').append(root.z).append('|').append(origin.getX()).append('|').append(origin.getY()).append('|').append(origin.getZ()).append('|').append(turn);
            for(var g:Group.values())s.append('|').append(g).append(':').append(poses.get(g));
            for(var part:parts)s.append('|').append(part);for(var link:links)s.append('|').append(link);for(var cell:cells)s.append('|').append(cell);if(wetRailSeal!=null){s.append("|wet-rail");if(wetRailSeal.vestibulePlanes()!=0)s.append("|vestibule:").append(wetRailSeal.vestibulePlanes());}
            if(railPort!=0)s.append("|rail-port:").append(railPort);if(shaftConservation!=null)s.append("|shaft-conservation:1");if(upperPort!=0)s.append("|upper-aperture:").append(raft!=null?RAFT_APERTURE:footingPort(upperPort)?FOOTING_PORT_FIRST:upperPort);if(footingPort(upperPort))s.append("|footing:").append(footingIndex(upperPort)).append(':').append(footingDepth(upperPort));if(raft!=null)s.append("|raft-depths:").append(HexFormat.of().formatHex(raft.depths()));return HexFormat.of().formatHex(md.digest(s.toString().getBytes(StandardCharsets.UTF_8)));
        }catch(java.security.NoSuchAlgorithmException x){throw new IllegalStateException(x);}
    }
    int railPort(){return railPort;}int upperPort(){return upperPort;}MineRaftPlan raft(){return raft;}String rootAsset(){return upperRootAsset(arm,upperPort);}boolean upperDrySource(BlockPos p){return upperDrySource(upperPort,p);}static boolean upperDrySource(int upperPort,BlockPos p){if(highPorchPort(upperPort))return MineHighPorch.role(upperPort,p);if(upperPort==0)return false;int x=upperCenter(upperPort),y=upperFloor(upperPort);return p.getX()>=x-1&&p.getX()<=x+1&&p.getY()>=y&&p.getY()<=y+2&&p.getZ()>=20&&p.getZ()<=22||raisedUpperRole(upperPort,p)!=0||raisedUpperPort(upperPort)&&p.getZ()==22&&p.getX()>=2&&p.getX()<=4&&p.getY()>=1&&p.getY()<y;}MineRailBypass.Proof railBypass(){return railBypass;}MineShaftConservation.Proof shaftConservation(){return shaftConservation;}
    boolean wetRail(){return wetRailSeal!=null;}MineConnectorPlanner.RailSeal wetRailSeal(){return wetRailSeal;}
    String digest(){return digest;}List<Part> parts(){return parts;}List<Link> links(){return links;}List<MineConnectorPlanner.Cell> cells(){return cells;}Set<Point> raisedDeparture(){return raisedDeparture;}
    int arm(){return arm;}int sortingMouth(){return sortingMouth;}ChunkPos root(){return root;}BlockPos origin(){return origin;}Rotation turn(){return turn;}
    boolean matches(int arm,ChunkPos root,BlockPos origin,Rotation turn){return this.arm==arm&&this.root.equals(root)&&this.origin.equals(origin)&&this.turn==turn;}
    List<Part> wings(){return parts.stream().filter(x->!x.role().equals("core_west")).toList();}
    Point selectedCore(Point p){var role=p.x()<10?(splitRootPort(upperPort)&&p.z()>=15?"core_west_return":"core_west"):"core_east";return selected(role,p);}
    Point selected(String role,Point source){
        var part=parts.stream().filter(x->x.role().equals(role)).findFirst().orElseThrow();
        if(role.equals("front_1"))source=new Point(Math.subtractExact(20,source.x()),source.y(),source.z());
        var q=sub(source,part.canonical());if(q.x()<0||q.y()<0||q.z()<0||q.x()>=part.size().x()||q.y()>=part.size().y()||q.z()>=part.size().z())throw new IllegalArgumentException("source anchor");
        return part.actual(source);
    }
    Set<BlockPos> aperture(boolean floor){
        var out=new HashSet<BlockPos>();for(var edge:edges(seam,upperHeight,lowerHeight,upperEast,lowerEast,railPort,upperPort))for(var port:List.of(edge.from(),edge.to())){
            var at=transform(port,poses);var d=DIR[transformNormal(port,poses)];
            for(int side=-1;side<=1;side++)for(int y=floor?-1:0;y<=(floor?-1:2);y++)out.add(new BlockPos(Math.subtractExact(at.x(),d.z()*side),Math.addExact(at.y(),y),Math.addExact(at.z(),d.x()*side)));
        }return Set.copyOf(out);
    }
    static Point at(Port port,Map<Group,Pose> poses){return transform(port,poses);}
    static int facing(Port port,Map<Group,Pose> poses){return transformNormal(port,poses);}

    Point sortingDoor(){return selected("western_sorting_hall",new Point(sortingMouth-56,9,-20));}
    Point sortingWork(){return selected("western_sorting_hall",new Point(-38,9,-40));}
    Rotation sortingTurn(){return poses.get(Group.SORTING).turn();}
    private List<Point> linkFeet(String id,boolean reverse){var l=links.stream().filter(v->v.id().equals(id)).findFirst().orElseThrow();var out=new ArrayList<>(l.feet());if(reverse)Collections.reverse(out);return out;}
    private static void appendPath(List<Point> out,List<Point> next){
        if(!out.isEmpty()&&!out.get(out.size()-1).equals(next.get(0)))throw new IllegalArgumentException("grade path seam");
        out.addAll(out.isEmpty()?next:next.subList(1,next.size()));
    }
    List<Point> sortingPath(boolean work){
        var out=new ArrayList<Point>();appendPath(out,MineGradePaths.sorting(sortingMouth,work).stream().map(p->selected("western_sorting_hall",p)).toList());
        if(!work){
            appendPath(out,linkFeet("lower_shaft_sorting",true));
            var shaft=new ArrayList<>((shaftConservation==null?MineGradePaths.shaft(upperHeight,upperEast):MineShaftConservation.path(upperHeight,upperEast)).stream().map(p->selected("grade_upper",p)).toList());Collections.reverse(shaft);appendPath(out,shaft);
            appendPath(out,linkFeet("upper_shaft_approach",true));appendPath(out,MineGradePaths.core(arm,upperPort).stream().map(this::selectedCore).toList());
        }
        if(out.size()>2*MineConnectorPlanner.MAX_PATH+128)throw new IllegalArgumentException("grade wayfinding path");return List.copyOf(out);
    }
    private static int[] arr(Point p){return new int[]{p.x(),p.y(),p.z()};}
    private static Point point(int[] a){if(a.length!=3)throw new IllegalArgumentException("point");return p(a[0],a[1],a[2]);}
    CompoundTag save(){
        var tag=new CompoundTag();tag.putInt("Version",VERSION);tag.putInt("CoreHeight",11);tag.putInt("Seam",seam);tag.putInt("UpperHeight",upperHeight);tag.putInt("LowerHeight",lowerHeight);tag.putInt("SortingMouth",sortingMouth);tag.putBoolean("UpperEast",upperEast);tag.putBoolean("LowerEast",lowerEast);tag.putString("Digest",digest);if(wetRail()){tag.putBoolean("WetRail",true);if(wetRailSeal.vestibulePlanes()!=0)tag.putByte("WetRailVestibule",(byte)wetRailSeal.vestibulePlanes());}
        if(railPort!=0)tag.putByte("RailPort",(byte)railPort);if(shaftConservation!=null)tag.putByte("ShaftConservation",(byte)1);if(upperPort!=0)tag.putByte("UpperAperture",(byte)(raft!=null?RAFT_APERTURE:footingPort(upperPort)?FOOTING_PORT_FIRST:upperPort));if(raft!=null)tag.putByteArray("RaftDepths",raft.depths());if(footingPort(upperPort)){tag.putByte("FootingAnchor",(byte)footingIndex(upperPort));tag.putByte("FootingDepth",(byte)footingDepth(upperPort));}var groups=new ListTag();for(var g:Group.values()){var pose=poses.get(g);var row=new CompoundTag();row.putString("Group",g.name());row.putIntArray("Delta",arr(pose.delta()));row.putString("Turn",pose.turn().name());groups.add(row);}tag.put("Groups",groups);
        var paths=new ListTag();for(var link:links){var row=new CompoundTag();row.putString("Id",link.id());int[] feet=new int[3*link.feet().size()];int i=0;for(var x:link.feet()){for(int a:arr(x))feet[i++]=a;}row.putIntArray("Feet",feet);paths.add(row);}tag.put("Links",paths);return tag;
    }
    static Optional<MineGradeLayout> load(CompoundTag tag,int arm,ChunkPos root,BlockPos origin,Rotation turn){
        try{
            boolean wet=tag.contains("WetRail");var keys=new HashSet<>(Set.of("Version","CoreHeight","Seam","UpperHeight","LowerHeight","SortingMouth","UpperEast","LowerEast","Digest","Groups","Links"));if(wet)keys.add("WetRail");boolean extended=tag.contains("WetRailVestibule");int vestibule=0;if(extended){keys.add("WetRailVestibule");if(!wet||!tag.contains("WetRailVestibule",Tag.TAG_BYTE))return Optional.empty();vestibule=tag.getByte("WetRailVestibule");if(vestibule<3||vestibule>MineConnectorPlanner.MAX_ROOT_VESTIBULE_PLANES)return Optional.empty();}
            int railPort=0;if(tag.contains("RailPort")){keys.add("RailPort");if(wet||!tag.contains("RailPort",Tag.TAG_BYTE))return Optional.empty();railPort=tag.getByte("RailPort");if(railPort<1||railPort>MineRailBypass.MAX_PORT)return Optional.empty();}
            boolean conserveShafts=tag.contains("ShaftConservation");if(conserveShafts){keys.add("ShaftConservation");if(!tag.contains("ShaftConservation",Tag.TAG_BYTE)||tag.getByte("ShaftConservation")!=1)return Optional.empty();}
            MineRaftPlan raft=null;int upperPort=0;if(tag.contains("UpperAperture")){keys.add("UpperAperture");if(!conserveShafts||!tag.contains("UpperAperture",Tag.TAG_BYTE))return Optional.empty();upperPort=tag.getByte("UpperAperture");
                if(upperPort==FOOTING_PORT_FIRST){
                    keys.add("FootingAnchor");keys.add("FootingDepth");
                    if(!tag.contains("FootingAnchor",Tag.TAG_BYTE)||!tag.contains("FootingDepth",Tag.TAG_BYTE))return Optional.empty();
                    upperPort=makeFootingPort(tag.getByte("FootingAnchor"),tag.getByte("FootingDepth"));
                }else if(upperPort==RAFT_APERTURE){
                    keys.add("RaftDepths");if(!tag.contains("RaftDepths",Tag.TAG_BYTE_ARRAY))return Optional.empty();
                    var plan=MineRaftPlan.decode(tag.getByteArray("RaftDepths"));if(plan.isEmpty())return Optional.empty();
                    raft=plan.get();upperPort=MineRaftPlan.PORT;
                }else if(upperPort==0||!validUpperPort(upperPort)||footingPort(upperPort)||upperPort==MineRaftPlan.PORT)return Optional.empty();
            }
            if(wet&&(!tag.contains("WetRail",Tag.TAG_BYTE)||tag.getByte("WetRail")!=1)||!tag.getAllKeys().equals(keys)||!tag.contains("Version",Tag.TAG_INT)||tag.getInt("Version")!=VERSION||!tag.contains("CoreHeight",Tag.TAG_INT)||tag.getInt("CoreHeight")!=11||!tag.contains("Seam",Tag.TAG_INT)||!tag.contains("UpperHeight",Tag.TAG_INT)||!tag.contains("LowerHeight",Tag.TAG_INT)||!tag.contains("SortingMouth",Tag.TAG_INT)||!tag.contains("UpperEast",Tag.TAG_BYTE)||!tag.contains("LowerEast",Tag.TAG_BYTE)||!tag.contains("Digest",Tag.TAG_STRING)||!tag.contains("Groups",Tag.TAG_LIST)||!tag.contains("Links",Tag.TAG_LIST)||tag.getByte("UpperEast")<0||tag.getByte("UpperEast")>1||tag.getByte("LowerEast")<0||tag.getByte("LowerEast")>1)return Optional.empty();
            var groups=tag.getList("Groups",Tag.TAG_COMPOUND);var paths=tag.getList("Links",Tag.TAG_COMPOUND);if(groups.size()!=Group.values().length||paths.size()!=11)return Optional.empty();
            var poses=new EnumMap<Group,Pose>(Group.class);for(int i=0;i<groups.size();i++){var g=Group.values()[i];var row=groups.getCompound(i);if(!row.getAllKeys().equals(Set.of("Group","Delta","Turn"))||!row.contains("Group",Tag.TAG_STRING)||!row.getString("Group").equals(g.name())||!row.contains("Delta",Tag.TAG_INT_ARRAY)||!row.contains("Turn",Tag.TAG_STRING))return Optional.empty();poses.put(g,new Pose(point(row.getIntArray("Delta")),Rotation.valueOf(row.getString("Turn"))));}
            var links=new ArrayList<Link>();for(int i=0;i<paths.size();i++){var row=paths.getCompound(i);if(!row.getAllKeys().equals(Set.of("Id","Feet"))||!row.contains("Id",Tag.TAG_STRING)||!row.contains("Feet",Tag.TAG_INT_ARRAY))return Optional.empty();int[] a=row.getIntArray("Feet");if(a.length<6||a.length%3!=0||a.length>3*(MineConnectorPlanner.MAX_PATH+1))return Optional.empty();var feet=new ArrayList<Point>();for(int j=0;j<a.length;j+=3)feet.add(p(a[j],a[j+1],a[j+2]));links.add(new Link(row.getString("Id"),feet));}
            var l=make(arm,tag.getInt("Seam"),tag.getInt("UpperHeight"),tag.getInt("LowerHeight"),tag.getInt("SortingMouth"),tag.getBoolean("UpperEast"),tag.getBoolean("LowerEast"),root,origin,turn,poses,links,wet,vestibule,railPort,conserveShafts,upperPort,raft);return l.filter(v->v.digest.equals(tag.getString("Digest")));
        }catch(RuntimeException malformed){return Optional.empty();}
    }
}
