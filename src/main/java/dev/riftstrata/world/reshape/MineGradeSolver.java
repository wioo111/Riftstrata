package dev.riftstrata.world.reshape;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;
import static dev.riftstrata.world.reshape.MineGradeLayout.*;

/** Pure bounded V3 body/connector composition. The caller supplies complete
 * stock and actual native host quart evidence. It never reads world state. */
final class MineGradeSolver {
    record Outcome(Status status,MineGradeLayout layout,long bodyOps,int bodyNodes,int frontier,long linkOps,int linkNodes,int linkCells){}
    private record Profile(int seam,int upper,int lower,boolean upperEast,boolean lowerEast,int railPort){Profile withRail(int port){return new Profile(seam,upper,lower,upperEast,lowerEast,port);}}
    private record Guide(String id,Point desired,int sn,int en,boolean incoming){}
    private record Choice(Point delta,Rotation turn,int upperPort){Choice(Point delta,Rotation turn){this(delta,turn,0);}}
    private static final Point ZERO=new Point(0,0,0);
    private static final int[][] DIR={{1,0},{-1,0},{0,1},{0,-1}};
    private static final List<Group> ORDER=List.of(Group.EAST,Group.GRADE_UP,Group.SORTING,Group.RAIL_GALLERY,Group.WEST,Group.SHAFT,Group.ORE,Group.DEEP,Group.GRADE_DOWN);
    private static final List<Group> BYPASS_ORDER=List.of(Group.EAST,Group.RAIL_GALLERY,Group.GRADE_UP,Group.SORTING,Group.WEST,Group.SHAFT,Group.ORE,Group.DEEP,Group.GRADE_DOWN);
    private static Point p(int x,int y,int z){return new Point(x,y,z);}
    private static Point minus(Point x){return p(Math.negateExact(x.x()),Math.negateExact(x.y()),Math.negateExact(x.z()));}
    private static Point point(BlockPos x){return p(x.getX(),x.getY(),x.getZ());}
    private static BlockPos pos(Point x){return new BlockPos(x.x(),x.y(),x.z());}
    private static Box from(int[] lo,int[] hi){return new Box(lo[0],lo[1],lo[2],hi[0],hi[1],hi[2]);}
    private static Box transform(Box a,Rotation turn){var b=rotate(p(a.x0(),a.y0(),a.z0()),turn);var c=rotate(p(a.x1(),a.y1(),a.z1()),turn);return new Box(Math.min(b.x(),c.x()),Math.min(b.y(),c.y()),Math.min(b.z(),c.z()),Math.max(b.x(),c.x()),Math.max(b.y(),c.y()),Math.max(b.z(),c.z()));}
    private static long tile(int x,int z){return ChunkPos.asLong(x,z);}
    private static List<Profile> profiles(){
        var seams=new ArrayList<Integer>();for(int i=6;i<=16;i++)seams.add(i);seams.add(20);
        // Two immutable original task anchors: archaeology z8 and the east
        // switch resident z10. Prefer their central lower work passage.
        seams.sort(Comparator.comparingInt((Integer s)->Math.abs(2*s-(8+10))).thenComparingInt(s->s));
        var out=new ArrayList<Profile>();for(int s:seams)for(int h:new int[]{28,18})for(int l:new int[]{18,28})for(boolean ue:new boolean[]{true,false})for(boolean le:new boolean[]{false,true})out.add(new Profile(s,h,l,ue,le,0));return List.copyOf(out);
    }
    private static EnumMap<Group,Pose> poses(Group g,Rotation t){
        var a=new EnumMap<Group,Pose>(Group.class);for(var n:Group.values())a.put(n,new Pose(ZERO,n==g?t:Rotation.NONE));return a;
    }
    /** Conservative union of adjoining core/skin boxes. They cover exactly
     * the same rectangle as the two independent source templates. */
    private static List<Box> parts(int arm,Profile profile,Group group,Rotation turn){
        var all=roster(arm,profile.seam,profile.upper,profile.lower,13,profile.upperEast,profile.lowerEast,poses(group,turn),profile.railPort);var out=new ArrayList<Box>();
        if(group==Group.ROOT)out.add(new Box(0,0,0,10,10,22));
        if(group==Group.EAST)out.add(transform(new Box(9,0,0,18,10,22),turn));
        for(var a:all)if(a.group()==group&&!Set.of("core_west","core_east","west_skin","east_skin").contains(a.role()))out.add(a.box());return out;
    }
    private static List<Edge> edges(Profile p){return MineGradeLayout.edges(p.seam,p.upper,p.lower,p.upperEast,p.lowerEast,p.railPort);}
    /** Fresh grade bodies and typed routes share a proved stock floor limit.
     * Persisted layout validation continues to use its original world bounds. */
    private static Box placementLimit(ChunkPos root,BlockPos origin,Rotation turn,int writeFloor){
        var old=MineModularLayout.localLimit(root,origin,turn);
        return new Box(old.x0(),Math.max(old.y0(),Math.subtractExact(writeFloor,origin.getY())),old.z0(),old.x1(),old.y1(),old.z1());
    }
    private static Box domain(Group group,List<Box> parts,Box legal,int originY){
        int[] lo={Integer.MIN_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE},hi={Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE};int roof=Integer.MIN_VALUE;
        for(var b:parts){for(int k=0;k<3;k++){lo[k]=Math.max(lo[k],Math.subtractExact(legal.lo(k),b.lo(k)));hi[k]=Math.min(hi[k],Math.subtractExact(legal.hi(k),b.hi(k)));}roof=Math.max(roof,b.y1());}
        hi[1]=Math.min(hi[1],group==Group.GRADE_UP||group==Group.GRADE_DOWN?10-roof:-13-originY);
        for(int k=0;k<3;k++)if(lo[k]>hi[k])return null;return from(lo,hi);
    }
    private static List<Guide> guides(Group group,Rotation turn,List<Edge> edges,Map<Group,Pose> placed,MineGradeCavity.Work work){
        var out=new ArrayList<Guide>();for(var e:edges){work.op();
            if(e.to().group()==group&&placed.containsKey(e.from().group()))out.add(new Guide(e.id(),sub(at(e.from(),placed),rotate(e.to().feet(),turn)),facing(e.from(),placed),normal(e.to().normal(),turn),true));
            else if(e.from().group()==group&&placed.containsKey(e.to().group()))out.add(new Guide(e.id(),sub(at(e.to(),placed),rotate(e.from().feet(),turn)),facing(e.to(),placed)^1,normal(e.from().normal(),turn)^1,false));
        }
        out.sort(Comparator.comparingInt((Guide g)->g.desired().y()).thenComparing(g->!g.incoming()).thenComparing(Guide::id));return out;
    }
    private static Point gap(Point a,int sn,int n){return add(a,p(DIR[sn][0]*n,0,DIR[sn][1]*n));}
    private static List<Point> anchors(Group g,List<Guide> guides,Box domain,MineGradeCavity.Work work){
        var out=new LinkedHashSet<Point>();int gap=MineConnectorPlanner.turnGapPreference();
        for(var x:guides){work.op();var a=x.desired();int sn=x.sn(),en=x.en();
            if(sn==en){for(int k:new int[]{1,gap,2*gap,3*gap,4*gap,5*gap,6*gap}){work.op();out.add(gap(a,sn,k));}}
            else if(sn!=(en^1)){int grade=Math.abs(a.y()-domain.clamp(a).y());int span=Math.max(gap,Math.floorDiv(grade+2*(gap-1)/2+gap-1,gap)*gap);int[][] legs={{gap,span},{span,gap},{gap,gap},{gap,2*gap},{2*gap,gap},{2*gap,2*gap},{gap-2,gap+2},{2*gap,3*gap},{3*gap,2*gap},{3*gap,3*gap}};for(var k:legs){work.op();out.add(gap(gap(a,sn,k[0]),en,k[1]));}}
            else for(int k:new int[]{gap,2*gap,3*gap}){work.op();var b=gap(a,sn,k);out.add(add(b,p(-DIR[sn][1]*k,0,DIR[sn][0]*k)));}
        }
        if(EnumSet.of(Group.SORTING,Group.WEST,Group.SHAFT,Group.ORE,Group.DEEP).contains(g)){var old=List.copyOf(out);for(int i=0;i<Math.min(8,old.size());i++)for(int k=1;k<=4;k++){work.op();out.add(add(old.get(i),p(0,-k*gap,0)));}}
        return List.copyOf(out);
    }
    /** One shared static stock index in the initial local frame. No native
     * read, no extra budget: body operations pay each index/probe operation.
     * Clipping to the same native local envelope preserves every relevant
     * occupied point and intersection. */
    private static final class EndpointStock{
        private final Map<Integer,List<Box>> xs=new HashMap<>();private final MineGradeCavity.Work work;
        EndpointStock(List<Box> stock,Box limit,MineGradeCavity.Work work){
            this.work=work;for(var b:stock){work.op();var hit=intersect(b,limit);if(hit.isEmpty())continue;
                var q=hit.get();for(int x=q.x0()>>4;x<=q.x1()>>4;x++){work.op();xs.computeIfAbsent(x,k->new ArrayList<>()).add(q);}
            }
        }
        boolean blocked(Point p){work.op();var rows=xs.get(p.x()>>4);if(rows!=null)for(var b:rows){work.op();if(b.contains(p))return true;}return false;}
        boolean intersects(Box q){for(int x=q.x0()>>4;x<=q.x1()>>4;x++){work.op();var rows=xs.get(x);if(rows!=null)for(var b:rows){work.op();if(intersect(q,b).isPresent())return true;}}return false;}
    }
    /** Before spending on EAST body candidates, disprove every exact direct
     * seam for this source edge (including every permitted rotation). Only
     * then may a mandatory non-direct departure reject the root/profile.
     * If a direct seam remains possible, keep the original search unchanged. */
    private static boolean necessaryRootDeparture(int arm,Profile profile,Point rootPoint,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dryTerrain){
        var match=new ArrayList<Edge>();for(var edge:edges(profile)){work.op();if(edge.from().group()==Group.ROOT&&edge.to().group()==Group.EAST)match.add(edge);}
        if(match.size()!=1)return true;
        return necessaryRootEdge(arm,profile,match.get(0),rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain);
    }
    /** Every ROOT departure is fixed before any child bodies are selected.
     * For each edge, first disprove a read-only direct seam in every certified
     * target rotation. Only a proved mandatory non-direct section can then
     * reject this root point; later target/child placement cannot remove its
     * known obstruction or native wet AIR. */
    private static boolean necessaryRootEdge(int arm,Profile profile,Edge edge,Point rootPoint,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dryTerrain){
        var target=edge.to().group();var a=edge.from().feet();int sn=edge.from().normal();
        if(edge.from().group()!=Group.ROOT||target==Group.ROOT||!legal.contains(a))return true; // unexpected geometry remains with original strict path
        if(edge.id().equals("rail_gallery")&&profile.railPort!=0&&(!dryTerrain.rootBypassSafe(origin,global,budget)||!dryTerrain.bypassEndpointSafe(a,sn,true,origin,global,budget)))return false;
        for(var t:turns(target)){
            work.op();int en=normal(edge.to().normal(),t);if(sn!=en)continue;
            var to=gap(a,sn,1);if(!legal.contains(to))continue;
            var delta=sub(to,rotate(edge.to().feet(),t));var roster=parts(arm,profile,target,t);var dom=domain(target,roster,legal,origin.getY());
            if(dom==null||!dom.contains(delta))continue;
            boolean clear=true;
            for(var b:roster){
                work.op();var moved=b.translate(delta);
                for(var rb:rootParts){work.op();if(intersect(moved,rb).isPresent()){clear=false;break;}}
                if(!clear||stock.intersects(moved.translate(rootPoint))){clear=false;break;}
            }
            if(clear)return true; // potentially legal read-only seam: never prune on AIR
        }
        Predicate<Point> blocked=p->{work.op();for(var b:rootParts){work.op();if(b.contains(p))return true;}return stock.blocked(add(p,rootPoint));};
        return MineConnectorPlanner.necessaryDeparture(a,sn,legal,blocked,budget,air->edge.id().equals("rail_gallery")&&profile.railPort==0?dryTerrain.legacyRailDeparture(air,origin,global,budget):dryTerrain.mandatoryDry(air,origin,global,budget));
    }
    /** The EAST-only profile memo has an exact historical scope. Other
     * outgoing root edges are evaluated at the concrete root point and are
     * deliberately not recorded in that memo. */
    private static final int OTHER_ROOT_REJECT=0,OTHER_ROOT_CLEAR=1,OTHER_ROOT_CONDITIONAL=-1;
    private static int necessaryOtherRootDepartures(int arm,Profile profile,Point rootPoint,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dryTerrain){
        boolean conditional=false;
        for(var edge:edges(profile)){
            work.op();if(edge.from().group()!=Group.ROOT||edge.to().group()==Group.EAST||edge.id().equals("rail_gallery"))continue;
            if(!necessaryRootEdge(arm,profile,edge,rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain)){
                if(!edge.id().equals("upper_shaft_approach"))return OTHER_ROOT_REJECT;boolean alternate=false;
                for(int port:new int[]{6,2}){work.op();var candidate=new Edge(edge.id(),MineGradeLayout.upperRootPort(port),edge.to());if(necessaryRootEdge(arm,profile,candidate,rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain)){alternate=true;break;}}
                if(!alternate){
                    // The cache may learn a wet low mouth later in this same solve.
                    // Until the raised trigger is decided, no reusable full rejection.
                    if(!allLowerUpperDeparturesWet(origin,global,budget,dryTerrain)){conditional=true;continue;}
                    for(int port:new int[]{12,13}){work.op();var candidate=new Edge(edge.id(),MineGradeLayout.upperRootPort(port),edge.to());if(necessaryRootEdge(arm,profile,candidate,rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain)){alternate=true;break;}}
                }
                if(!alternate)return OTHER_ROOT_REJECT;
            }
        }
        return conditional?OTHER_ROOT_CONDITIONAL:OTHER_ROOT_CLEAR;
    }
    private static boolean necessaryRailDeparture(int arm,Profile profile,Point point,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dry){
        for(var edge:edges(profile)){work.op();if(edge.id().equals("rail_gallery"))return necessaryRootEdge(arm,profile,edge,point,origin,global,legal,rootParts,stock,work,budget,dry);}
        return false;
    }
    private record DepartureKey(int arm,ChunkPos root,BlockPos oldOrigin,Rotation global,Box host,List<Box> eligible,List<Box> rootParts,List<Edge> rootEast,List<Rotation> eastTurns,List<List<Box>> eastGeometry,EndpointStock stockScope,MineDryTerrainMemo nativeScope){}
    private static DepartureKey departureKey(int arm,ChunkPos root,BlockPos oldOrigin,Rotation global,Box host,List<Box> eligible,List<Box> rootParts,Profile profile,EndpointStock stock,MineDryTerrainMemo dry,MineGradeCavity.Work work){
        var edge=new ArrayList<Edge>();for(var e:edges(profile)){work.op();if(e.from().group()==Group.ROOT&&e.to().group()==Group.EAST)edge.add(e);}
        if(edge.size()!=1)return null;
        var ts=List.of(turns(Group.EAST));var geometry=new ArrayList<List<Box>>();
        for(var t:ts){work.op();var part=parts(arm,profile,Group.EAST,t);for(var b:part)work.op();geometry.add(List.copyOf(part));}
        for(var b:eligible)work.op();for(var b:rootParts)work.op();
        return new DepartureKey(arm,root,oldOrigin,global,host,List.copyOf(eligible),List.copyOf(rootParts),List.copyOf(edge),ts,List.copyOf(geometry),stock,dry);
    }
    /** R29's EAST memo remains unchanged. This second proof key binds every
     * other fixed ROOT departure, its exact certified target rotation roster
     * and body geometry, together with the complete EAST search/context key.
     * A profile's unrelated downstream route preferences cannot invalidate an
     * already proved necessary ROOT rejection. */
    private record FullDepartureKey(DepartureKey east,List<Edge> otherEdges,List<List<Rotation>> targetTurns,List<List<List<Box>>> targetGeometry){}
    private static FullDepartureKey fullDepartureKey(int arm,Profile profile,DepartureKey east,MineGradeCavity.Work work){
        if(east==null)return null;
        var outgoing=new ArrayList<Edge>();var rotations=new ArrayList<List<Rotation>>();var geometries=new ArrayList<List<List<Box>>>();
        var all=new ArrayList<>(edges(profile));for(var edge:List.copyOf(all)){work.op();if(edge.id().equals("upper_shaft_approach"))for(int port:new int[]{6,2,12,13}){work.op();all.add(new Edge(edge.id(),MineGradeLayout.upperRootPort(port),edge.to()));}}for(int port=1;port<=MineRailBypass.MAX_PORT;port++)for(var edge:edges(profile.withRail(port)))if(edge.id().equals("rail_gallery"))all.add(edge);
        for(var edge:all){
            work.op();if(edge.from().group()!=Group.ROOT||edge.to().group()==Group.EAST)continue;
            outgoing.add(edge);var ts=List.of(turns(edge.to().group()));rotations.add(ts);
            var geometry=new ArrayList<List<Box>>();
            for(var t:ts){work.op();var rows=parts(arm,profile,edge.to().group(),t);for(var b:rows)work.op();geometry.add(List.copyOf(rows));}
            geometries.add(List.copyOf(geometry));
        }
        return outgoing.isEmpty()?null:new FullDepartureKey(east,List.copyOf(outgoing),List.copyOf(rotations),List.copyOf(geometries));
    }
    private static final class Occupied {
        private static final int MAX_COLUMN_MEMO=1024,MAX_COLUMN_BITS=384,MIN_COLUMN_BOXES=4;
        private final Map<Long,List<Box>> tiles=new HashMap<>();private final Set<Point> cells=new LinkedHashSet<>();private final ContinuationBudget budget;
        private final Box legal;private long revision;
        Occupied(List<Box> stock,Box legal,ContinuationBudget b){budget=b;this.legal=legal;for(var box:stock){b.op();var hit=intersect(box,legal);if(hit.isPresent())append(List.of(hit.get()));}}
        private void touch(){budget.op();revision++;}
        List<Long> append(List<Box> boxes){touch();var touched=new ArrayList<Long>();for(var box:boxes)for(int x=box.x0()>>4;x<=box.x1()>>4;x++)for(int z=box.z0()>>4;z<=box.z1()>>4;z++){budget.op();long k=tile(x,z);tiles.computeIfAbsent(k,v->new ArrayList<>()).add(box);touched.add(k);}return touched;}
        void pop(List<Long> touched){touch();for(int i=touched.size()-1;i>=0;i--){budget.op();var rows=tiles.get(touched.get(i));rows.remove(rows.size()-1);}}
        boolean blocked(Point p){budget.op();if(cells.contains(p))return true;var rows=tiles.get(tile(p.x()>>4,p.z()>>4));if(rows!=null)for(var b:rows){budget.op();if(b.contains(p))return true;}return false;}
        boolean add(MineConnectorPlanner.Route r){for(var c:r.cells()){budget.op();if(cells.contains(c.pos()))return false;}touch();for(var c:r.cells()){budget.op();cells.add(c.pos());}return true;}
        void remove(MineConnectorPlanner.Route r){touch();for(var c:r.cells()){budget.op();if(!cells.remove(c.pos()))throw new IllegalStateException("rollback");}}
        /** Exact vertical union of already known body/stock boxes, never a
         * terrain query. Dynamic typed cells are tested separately. Restrict
         * to one immutable edge scope and at most 1024 384-bit columns
         * (49152 raw bit bytes, plus bounded map/key/BitSet overhead).
         * Any missing eligible cache slot falls back to the original scan. */
        private boolean memoBlocked(Point p,long height,Map<Long,BitSet> columns){
            budget.op();if(cells.contains(p))return true;
            var rows=tiles.get(tile(p.x()>>4,p.z()>>4));budget.op();
            boolean eligible=rows!=null&&rows.size()>=MIN_COLUMN_BOXES&&height>0&&height<=MAX_COLUMN_BITS&&p.y()>=legal.y0()&&p.y()<=legal.y1();
            long key=0;BitSet bits=null;
            if(eligible){budget.op();key=tile(p.x(),p.z());bits=columns.get(key);}
            if(!eligible||bits==null&&columns.size()>=MAX_COLUMN_MEMO){
                if(rows!=null)for(var b:rows){budget.op();if(b.contains(p))return true;}return false;
            }
            if(bits==null){
                bits=new BitSet((int)height);
                for(var b:rows){
                    budget.op();if(p.x()<b.x0()||p.x()>b.x1()||p.z()<b.z0()||p.z()>b.z1())continue;
                    int low=Math.max(b.y0(),legal.y0()),high=Math.min(b.y1(),legal.y1());
                    if(low>high)continue;
                    int from=Math.subtractExact(low,legal.y0()),to=Math.subtractExact(high,legal.y0());
                    // Charge each affected machine word in the bounded range.
                    for(int word=from>>>6;word<=(to>>>6);word++)budget.op();
                    bits.set(from,to+1);
                }
                // No partially evaluated column can enter the cache.
                columns.put(key,bits);
            }
            budget.op();return bits.get(Math.subtractExact(p.y(),legal.y0()));
        }
        Predicate<Point> memo(){
            budget.op();var map=new HashMap<Point,Boolean>();var columns=new HashMap<Long,BitSet>();long scope=revision,height=(long)legal.y1()-legal.y0()+1;
            return p->{budget.op();budget.op();if(revision!=scope)throw new IllegalStateException("occupied memo scope changed");Boolean v=map.get(p);if(v!=null)return v;boolean value=memoBlocked(p,height,columns);if(map.size()<MAX_LINK_CELLS)map.put(p,value);return value;};
        }
    }
    private final int arm;private final ChunkPos root;private final Rotation global;private final BlockPos origin;private final Box legal;private final List<Box> stock;private final Profile profile;private final MineGradeCavity.Work work;private final ContinuationBudget budget;private final Occupied index;private final MineDryTerrainMemo dryTerrain;private final MineGradeAdmission admission;
    private final EnumMap<Group,Pose> placed=new EnumMap<>(Group.class);private final List<Box> bodies=new ArrayList<>();private final Map<String,MineConnectorPlanner.Route> routes=new LinkedHashMap<>();private boolean wetRail;private int wetRailVestibule;private int upperPort;
    private MineGradeSolver(int arm,ChunkPos root,Rotation global,BlockPos origin,Box legal,List<Box> stock,Profile profile,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dryTerrain,MineGradeAdmission admission){
        this.arm=arm;this.root=root;this.global=global;this.origin=origin;this.legal=legal;this.stock=stock;this.profile=profile;this.work=work;this.budget=budget;this.dryTerrain=Objects.requireNonNull(dryTerrain);this.admission=admission;this.index=new Occupied(stock,legal,budget);this.placed.put(Group.ROOT,new Pose(ZERO,Rotation.NONE));this.bodies.addAll(parts(arm,profile,Group.ROOT,Rotation.NONE));index.append(bodies);
    }
    /** Exact conservative positive surface-route envelope. It is only a
     * preference for an authored port profile. Actual SurfaceRoute terrain,
     * supports, stock/higher and protected ownership are still authoritative. */
    private List<Box> envelope(int mouth,boolean rail,List<Box> bodies){
        var pp=rail?new Port(Group.ROOT,p(50,16,-57),3):new Port(Group.SORTING,p(mouth-56,8,-19),2);
        var a=at(pp,placed);int d=facing(pp,placed);int worldY=origin.getY()+a.y();
        if(worldY>=41)return null; // no claim of this conservative underwater reach model at high grade
        var envelope=new ArrayList<Box>();for(int row=0;row<25;row++){
            // Includes all SurfaceRoute.cells and the existing Mine
            // extended vertical retaining shell. Native end grade63..315.
            int low=a.y(),base=origin.getY();
            int[][] ext=row<=2?new int[][]{{2,low,low+4}}:row==3?new int[][]{{2,low,low+4},{1,low,314-base}}:row==4||row==5?new int[][]{{1,low,317-base}}:row==6?new int[][]{{1,low,318-base}}:new int[][]{{1,61-base,318-base}};
            for(var span:ext){work.op();int width=span[0],ly=span[1],hy=span[2];var q=gap(a,d,row);var b=new Box(q.x()-width*Math.abs(DIR[d][1]),ly,q.z()-width*Math.abs(DIR[d][0]),q.x()+width*Math.abs(DIR[d][1]),hy,q.z()+width*Math.abs(DIR[d][0]));
                for(var stockBox:stock){work.op();if(intersect(b,stockBox).isPresent())return null;}for(var body:bodies){work.op();if(intersect(b,body).isPresent())return null;}for(var cell:index.cells){work.op();if(b.contains(cell))return null;}
                envelope.add(b);
            }
        }return List.copyOf(envelope);
    }
    private boolean separated(List<Box> a,List<Box> b){if(a==null||b==null)return false;for(var x:a)for(var y:b){work.op();if(intersect(x,y).isPresent())return false;}return true;}
    private List<Edge> activeEdges(){return MineGradeLayout.edges(profile.seam,profile.upper,profile.lower,profile.upperEast,profile.lowerEast,profile.railPort,upperPort);}
    private static boolean knownUpperDepartureWet(int port,BlockPos origin,Rotation global,ContinuationBudget budget,MineDryTerrainMemo dryTerrain){var p=MineGradeLayout.upperRootPort(port);return dryTerrain.knownWetSection(gap(p.feet(),p.normal(),1),p.normal(),origin,global,budget);}
    private static boolean allLowerUpperDeparturesWet(BlockPos origin,Rotation global,ContinuationBudget budget,MineDryTerrainMemo dryTerrain){return knownUpperDepartureWet(0,origin,global,budget,dryTerrain)&&knownUpperDepartureWet(6,origin,global,budget,dryTerrain)&&knownUpperDepartureWet(2,origin,global,budget,dryTerrain);}
    private boolean knownUpperDepartureWet(int port){return knownUpperDepartureWet(port,origin,global,budget,dryTerrain);}
    private boolean raisedUpperDepartureKnownWet(Point q,Rotation turn,int port){
        var a=MineGradeLayout.upperRootPort(port);var c=MineGradeLayout.upperShaftPort(profile.upper);
        return dryTerrain.knownWetDeparture(at(a,placed),add(q,rotate(c.feet(),turn)),facing(a,placed),origin,global,budget);
    }
    private boolean alternateUpperDepartureDry(Point q,Rotation turn,int port){
        var a=MineGradeLayout.upperRootPort(port);var c=MineGradeLayout.upperShaftPort(profile.upper);
        var start=at(a,placed);var target=add(q,rotate(c.feet(),turn));
        return MineConnectorPlanner.alternateDepartureDry(start,target,facing(a,placed),legal,budget,air->dryTerrain.mandatoryDry(air,origin,global,budget));
    }
    private MineGradeLayout finish(){
        // Both source port profiles are finite and explicit. Keep the
        // original proposed profile if this exact conservative proof passes.
        var rail=envelope(13,true,bodies);if(rail==null)return null;int mouth=separated(rail,envelope(13,false,bodies))?13:separated(rail,envelope(17,false,bodies))?17:separated(rail,envelope(26,false,bodies))?26:0;if(mouth==0)return null;
        var links=new ArrayList<Link>();for(var e:activeEdges()){work.op();var r=routes.get(e.id());if(r==null)return null;links.add(new Link(e.id(),r.feet()));}
        // Independently type each complete proposal under the same attempt-wide
        // canonical quota; admit before freezing the first complete leaf.
        if(admission!=null)admission.role(false,admission.LAYOUT_ROLE);
        var layout=(admission==null?MineGradeLayout.make(arm,profile.seam,profile.upper,profile.lower,mouth,profile.upperEast,profile.lowerEast,root,origin,global,placed,links,wetRail,wetRailVestibule,profile.railPort,true,upperPort):MineGradeLayout.makeProspective(arm,profile.seam,profile.upper,profile.lower,mouth,profile.upperEast,profile.lowerEast,root,origin,global,placed,links,wetRail,wetRailVestibule,profile.railPort,true,upperPort,admission.canonical())).orElse(null);
        return layout==null||admission!=null&&!admission.admit(layout)?null:layout;
    }
    private MineGradeLayout tryChoice(Group group,Choice choice,List<Box> roster,int depth,Set<Choice> seen){
        if(group!=Group.GRADE_UP)return tryChoicePlaced(group,choice,roster,depth,seen);
        int previous=upperPort;upperPort=choice.upperPort();try{return tryChoicePlaced(group,choice,roster,depth,seen);}finally{upperPort=previous;}
    }
    private MineGradeLayout tryChoicePlaced(Group group,Choice choice,List<Box> roster,int depth,Set<Choice> seen){
        if(!seen.add(choice))return null;work.node();var moved=roster.stream().map(b->b.translate(choice.delta())).toList();
        for(var cell:index.cells)for(var b:moved){work.op();if(b.contains(cell))return null;}
        if(admission!=null){if(group==Group.GRADE_UP&&!admission.rootRoleGate(arm,origin,global,legal,upperPort))return null;if((group==Group.GRADE_UP||group==Group.GRADE_DOWN)&&!admission.shaftRoleGate(origin,global,legal,group,group==Group.GRADE_UP?profile.upper:profile.lower,group==Group.GRADE_UP?profile.upperEast:profile.lowerEast,choice.delta(),choice.turn()))return null;}
        int n=bodies.size();bodies.addAll(moved);var touched=index.append(moved);placed.put(group,new Pose(choice.delta(),choice.turn()));var added=new ArrayList<String>();boolean ok=true;
        // Only newly ready links; old paths remain exact and disjoint.
        for(var e:activeEdges()){budget.op();if(e.from().group()!=group&&e.to().group()!=group||!placed.containsKey(e.from().group())||!placed.containsKey(e.to().group()))continue;
            var a=at(e.from(),placed);var c=at(e.to(),placed);int sn=facing(e.from(),placed),en=facing(e.to(),placed);
            if(e.id().equals("rail_gallery")&&profile.railPort!=0&&(!dryTerrain.bypassEndpointSafe(a,sn,true,origin,global,budget)||!dryTerrain.bypassEndpointSafe(c,en,false,origin,global,budget))){ok=false;break;}
            if(!MineConnectorPlanner.possibleDryEndpoints(a,c,sn,en,legal,index::blocked,budget,air->e.id().equals("rail_gallery")&&profile.railPort==0?dryTerrain.legacyRailDeparture(air,origin,global,budget):dryTerrain.mandatoryDry(air,origin,global,budget))){ok=false;break;}
        }
        if(ok)for(var e:activeEdges()){budget.op();if(e.from().group()!=group&&e.to().group()!=group||!placed.containsKey(e.from().group())||!placed.containsKey(e.to().group()))continue;
            // Failed positive preferences only reject this bounded branch;
            // they are not proof of no path in the native world.
            var wet=new int[]{-1};var r=MineGradeConnector.positive(at(e.from(),placed),at(e.to(),placed),facing(e.from(),placed),facing(e.to(),placed),legal,index.memo(),budget,route->{
                if(dryTerrain.dry(route,origin,global,budget))return true;
                if(!e.id().equals("rail_gallery")||profile.railPort!=0)return false;int planes=dryTerrain.sealedRailWater(route,origin,global,budget);if(planes<0)return false;
                wet[0]=planes;return true;
            });
            if(r.status()==Status.UNKNOWN)throw new MineGradeCavity.Limit();if(r.status()!=Status.PROPOSED||!index.add(r.route())){ok=false;break;}routes.put(e.id(),r.route());added.add(e.id());if(e.id().equals("rail_gallery")){wetRail=wet[0]>=0;wetRailVestibule=wetRail?wet[0]:0;}
        }
        if(ok){var got=visit(depth+1);if(got!=null)return got;}
        for(var id:added){index.remove(routes.remove(id));if(id.equals("rail_gallery")){wetRail=false;wetRailVestibule=0;}}index.pop(touched);bodies.subList(n,bodies.size()).clear();placed.remove(group);return null;
    }
    private MineGradeLayout offer(Group group,Point point,Rotation turn,List<Box> roster,int depth,Set<Choice> seen){return point==null||seen.size()>=MAX_REPRESENTATIVES?null:tryChoice(group,new Choice(point,turn),roster,depth,seen);}
    private static Rotation[] turns(Group group){
        // Both EAST cores carry authored brushable and sign tags. Their
        // local rotation is not certified by rotatePart; do not offer it.
        if(group==Group.EAST)return new Rotation[]{Rotation.NONE};
        // The original west crosscut lies on the west side of the main mine;
        // prefer its inlet facing that same signed branch, not a world axis.
        if(group==Group.WEST)return new Rotation[]{Rotation.CLOCKWISE_90,Rotation.NONE,Rotation.COUNTERCLOCKWISE_90,Rotation.CLOCKWISE_180};
        return new Rotation[]{Rotation.NONE,Rotation.CLOCKWISE_90,Rotation.COUNTERCLOCKWISE_90,Rotation.CLOCKWISE_180};
    }
    /** Positive-only dual guide screen; the connector remains the authority.
     * Reversed outgoing guides use the same local facing convention. */
    private static boolean gradeGuideFeasible(Guide g,Point q){
        var v=sub(q,g.desired());int sn=g.sn(),en=g.en();
        long f=(long)DIR[sn][0]*v.x()+(long)DIR[sn][1]*v.z(),e=(long)DIR[en][0]*v.x()+(long)DIR[en][1]*v.z();
        long horizontal=Math.abs((long)v.x())+Math.abs((long)v.z()),rise=Math.abs((long)v.y());
        return sn!=(en^1)&&f>0&&e>0&&horizontal<=MineConnectorPlanner.MAX_PATH
            &&(sn!=en||f==horizontal||f>=2)&&(rise==0||rise<=horizontal-2);
    }
    /** The terminal lower shaft links two already placed groups. Their
     * authored port heights may differ: put its initial few preferences in
     * the intersection of both forward approach cones, rather than pinning
     * the shaft to the first port and spending the common quota on one long
     * sloped return. All checks still use the exact original cavity and
     * typed/dry links; failed preferences remain UNKNOWN, not absence. */
    private MineGradeLayout unequalLowerJoint(Group group,Rotation turn,List<Box> roster,int depth,Set<Choice> seen,List<Guide> guides,Box dom,MineGradeCavity cavity){
        if(group!=Group.GRADE_DOWN||guides.size()!=2||guides.get(0).desired().y()==guides.get(1).desired().y())return null;
        int gap=MineConnectorPlanner.turnGapPreference();
        int[] lo={dom.x0(),dom.y0(),dom.z0()},hi={dom.x1(),dom.y1(),dom.z1()};
        var targets=new ArrayList<Point>(2);
        for(var g:guides){
            work.op();if(g.sn()==(g.en()^1))return null;
            targets.add(gap(g.desired(),g.sn(),gap));
            for(int n:new int[]{g.sn(),g.en()}){
                work.op();int axis=DIR[n][0]!=0?0:2,sign=DIR[n][0]!=0?DIR[n][0]:DIR[n][1];
                int b=Math.addExact(g.desired().component(axis),Math.multiplyExact(sign,gap));
                if(sign>0)lo[axis]=Math.max(lo[axis],b);else hi[axis]=Math.min(hi[axis],b);
            }
        }
        if(lo[0]>hi[0]||lo[1]>hi[1]||lo[2]>hi[2])return null;
        var joint=from(lo,hi);
        var incoming=guides.stream().filter(Guide::incoming).findFirst().orElse(null);
        var outgoing=guides.stream().filter(g->!g.incoming()).findFirst().orElse(null);
        // If entry is parallel, let its long side leg pass the shared
        // obstacle corridor first, leaving a short bent exit from the shaft.
        // All positions derive from the existing signed guides and turn gap.
        if(incoming!=null&&outgoing!=null&&incoming.sn()==incoming.en()&&outgoing.sn()!=outgoing.en()){
            work.op();var mid=p(Math.floorDiv(Math.addExact(targets.get(0).x(),targets.get(1).x()),2),
                Math.floorDiv(Math.addExact(targets.get(0).y(),targets.get(1).y()),2),
                Math.floorDiv(Math.addExact(targets.get(0).z(),targets.get(1).z()),2));
            var near=gap(outgoing.desired(),outgoing.sn(),Math.multiplyExact(3,gap));
            var anchor=DIR[outgoing.sn()][0]!=0?p(near.x(),mid.y(),mid.z()):p(mid.x(),mid.y(),near.z());
            var q=cavity.nearestWithin(anchor,Set.of(),List.of(joint)).orElse(null);
            if(q!=null&&gradeGuideFeasible(incoming,q)&&gradeGuideFeasible(outgoing,q)){
                var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;
                if(seen.size()>=MAX_REPRESENTATIVES)return null;
            }
        }
        for(int[] ws:new int[][]{{1,1},{2,1},{1,2}}){
            work.op();long[] sum={0,0,0};int total=ws[0]+ws[1];
            for(int i=0;i<2;i++)for(int k=0;k<3;k++){work.op();sum[k]+=(long)targets.get(i).component(k)*ws[i];}
            var anchor=p(Math.toIntExact(Math.floorDiv(sum[0],total)),Math.toIntExact(Math.floorDiv(sum[1],total)),Math.toIntExact(Math.floorDiv(sum[2],total)));
            var q=cavity.nearestWithin(anchor,Set.of(),List.of(joint)).orElse(null);if(q==null)continue;
            boolean eligible=true;for(var g:guides){work.op();if(!gradeGuideFeasible(g,q)){eligible=false;break;}}
            if(!eligible)continue;
            var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;
            if(seen.size()>=MAX_REPRESENTATIVES)return null;
        }
        return null;
    }
    private Rotation[] visitTurns(Group group){
        var ordinary=turns(group);if(group!=Group.GRADE_DOWN)return ordinary;
        var preferred=new ArrayList<Rotation>();var later=new ArrayList<Rotation>();
        for(var t:ordinary){
            work.op();var gs=guides(group,t,activeEdges(),placed,work);
            if(gs.size()==2&&gs.get(0).desired().y()!=gs.get(1).desired().y()){
                var in=gs.stream().filter(Guide::incoming).findFirst().orElse(null);
                var out=gs.stream().filter(g->!g.incoming()).findFirst().orElse(null);
                if(in!=null&&out!=null&&in.sn()==in.en()&&out.sn()!=out.en()&&out.sn()!=(out.en()^1)){preferred.add(t);continue;}
            }
            later.add(t);
        }
        if(preferred.isEmpty())return ordinary;
        preferred.addAll(later);return preferred.toArray(Rotation[]::new);
    }
    private record AlignedAxis(int value,long distance){}
    /** Bounded world-axis preference for a complete shaft plus two typed
     * collars. Every extra candidate is charged to the original Work and
     * ordinary tryChoice/ContinuationBudget. Never rejects an old dry choice. */
    private List<AlignedAxis> alignedAxis(int coordinate,int desired,int extentLow,int extentHigh,int domainLow,int domainHigh){
        var out=new ArrayList<AlignedAxis>();long tile=Math.floorDiv((long)coordinate+desired+extentLow,16L);
        for(int i=-1;i<=1;i++){work.op();long k=tile+i;long lo=Math.max((long)domainLow,16*k-coordinate-extentLow),hi=Math.min((long)domainHigh,16*k+15-coordinate-extentHigh);
            if(lo<=hi){long at=Math.max(lo,Math.min(hi,(long)desired));out.add(new AlignedAxis(Math.toIntExact(at),Math.abs(at-desired)));}}
        out.sort(Comparator.comparingLong(AlignedAxis::distance).thenComparingInt(AlignedAxis::value));
        return out.subList(0,Math.min(2,out.size()));
    }
    private List<Point> alignedShaftPreferences(Group group,Rotation turn,Box dom,List<Guide> guides){
        // Only the single, already constrained incoming upper/lower shaft
        // guide receives this preference. The existing two-guide joint
        // terminal shaft ordering, all other groups and fallback stay intact.
        if((group!=Group.GRADE_UP&&group!=Group.GRADE_DOWN)||guides.size()!=1)return List.of();
        var guide=guides.get(0);if(!guide.incoming()||guide.sn()!=guide.en())return List.of();
        int h=group==Group.GRADE_UP?profile.upper:profile.lower;boolean east=group==Group.GRADE_UP?profile.upperEast:profile.lowerEast;
        var expanded=transform(MineShaftConservation.drainEnvelope(h,east),turn.getRotated(global));
        var domain=transform(dom,global);var local=gap(guide.desired(),guide.sn(),MineConnectorPlanner.turnGapPreference());if(local.y()<dom.y0()||local.y()>dom.y1())return List.of();
        var target=rotate(local,global);var dir=rotate(p(DIR[guide.sn()][0],0,DIR[guide.sn()][1]),global);var xs=alignedAxis(origin.getX(),target.x(),expanded.x0(),expanded.x1(),domain.x0(),domain.x1());
        var zs=alignedAxis(origin.getZ(),target.z(),expanded.z0(),expanded.z1(),domain.z0(),domain.z1());var out=new LinkedHashSet<Point>();
        for(var x:xs)for(var z:zs){work.op();var center=p(x.value(),target.y(),z.value());
            for(int step=0;step<=1;step++){work.op();var q=add(center,p(dir.x()*step,0,dir.z()*step));
                if(!domain.contains(q))continue;long loX=(long)origin.getX()+q.x()+expanded.x0(),hiX=(long)origin.getX()+q.x()+expanded.x1(),loZ=(long)origin.getZ()+q.z()+expanded.z0(),hiZ=(long)origin.getZ()+q.z()+expanded.z1();
                if(Math.floorDiv(loX,16L)!=Math.floorDiv(hiX,16L)||Math.floorDiv(loZ,16L)!=Math.floorDiv(hiZ,16L))continue;
                var candidate=rotate(q,MineModularLayout.inverse(global));if(dom.contains(candidate)&&gradeGuideFeasible(guide,candidate))out.add(candidate);
            }}
        var list=new ArrayList<>(out);list.sort(Comparator.comparingLong((Point q)->q.distance(local)).thenComparingInt(Point::x).thenComparingInt(Point::z));return List.copyOf(list);
    }
    private MineGradeLayout visit(int depth){
        var order=profile.railPort==0?ORDER:BYPASS_ORDER;if(depth==order.size())return finish();var group=order.get(depth);var seen=new LinkedHashSet<Choice>();int alignedOffered=0,alternateOffered=0;
        for(var turn:visitTurns(group)){
            
            var roster=parts(arm,profile,group,turn);var dom=domain(group,roster,legal,origin.getY());if(dom==null)continue;var guides=guides(group,turn,activeEdges(),placed,work);if(guides.isEmpty())continue;
            var occ=new ArrayList<Box>(stock);occ.addAll(bodies);var cavity=new MineGradeCavity(roster,occ,dom,List.of(),work);
            // Exact positive-only preference, bounded to at most eight per
            // single guide. Original ordinary candidates follow unchanged.
            if(alignedOffered<2)for(var candidate:alignedShaftPreferences(group,turn,dom,guides)){
                // Reserve at most two of the original twelve representatives
                // across turns for alignment, not eight extra representatives.
                if(alignedOffered>=2||seen.size()>=MAX_REPRESENTATIVES-2)break;
                work.op();var exact=new Box(candidate.x(),candidate.y(),candidate.z(),candidate.x(),candidate.y(),candidate.z());
                var q=cavity.nearestWithin(candidate,Set.of(),List.of(exact)).orElse(null);if(q==null||seen.contains(new Choice(q,turn)))continue;
                alignedOffered++;var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;
                // A failed ordinary aligned proposal may already have proved exact wet AIR
                // on the shared original ROOT departure. Retry this same cavity with at most
                // two authored aperture profiles; no new native probe outside the original
                // connector, no reset of the common representative or work budget.
                if(group==Group.GRADE_UP&&upperPort==0&&alignedOffered<2&&alternateOffered<2&&knownUpperDepartureWet(0))for(int port:new int[]{6,2}){
                    work.op();if(alignedOffered>=2||alternateOffered>=2||seen.size()>=MAX_REPRESENTATIVES-2)break;
                    var choice=new Choice(q,turn,port);if(seen.contains(choice)||!alternateUpperDepartureDry(q,turn,port))continue;alternateOffered++;alignedOffered++;
                    got=tryChoice(group,choice,roster,depth,seen);if(got!=null)return got;
                }
                // Only when every original low mouth is positively wet, test at most
                // two higher authored landings with the same aligned X/Z cavity.
                // Every trial uses the original work/continuation/representative cap.
                if(group==Group.GRADE_UP&&upperPort==0&&alignedOffered<2&&alternateOffered<2&&seen.size()<MAX_REPRESENTATIVES-2&&allLowerUpperDeparturesWet(origin,global,budget,dryTerrain))for(int port:new int[]{12,13}){
                    work.op();if(alignedOffered>=2||alternateOffered>=2||seen.size()>=MAX_REPRESENTATIVES-2)break;
                    var raised=add(q,p(0,MineGradeLayout.upperFloor(port)-1,0));var choice=new Choice(raised,turn,port);
                    if(!dom.contains(raised)||seen.contains(choice)||raisedUpperDepartureKnownWet(raised,turn,port))continue;
                    var exactRaised=new Box(raised.x(),raised.y(),raised.z(),raised.x(),raised.y(),raised.z());
                    if(cavity.nearestWithin(raised,Set.of(),List.of(exactRaised)).isEmpty()||!alternateUpperDepartureDry(raised,turn,port))continue;
                    alternateOffered++;alignedOffered++;got=tryChoice(group,choice,roster,depth,seen);if(got!=null)return got;
                }
            }
            boolean sameGrade=guides.stream().map(g->g.desired().y()).distinct().count()==1;
            if(!sameGrade&&group==Group.GRADE_DOWN&&guides.size()==2){
                var got=unequalLowerJoint(group,turn,roster,depth,seen,guides,dom,cavity);if(got!=null)return got;
                if(seen.size()>=MAX_REPRESENTATIVES)return null;
            }
            if(guides.size()>1&&sameGrade){
                int[] lo={dom.x0(),Math.max(dom.y0(),guides.get(0).desired().y()),dom.z0()},hi={dom.x1(),Math.min(dom.y1(),guides.get(0).desired().y()),dom.z1()};var targets=new ArrayList<Point>();
                for(var g:guides){work.op();int sn=g.sn(),axis=DIR[sn][0]!=0?0:2;var target=gap(g.desired(),sn,MineConnectorPlanner.turnGapPreference());targets.add(target);int sign=DIR[sn][0]!=0?DIR[sn][0]:DIR[sn][1];if(sign>0)lo[axis]=Math.max(lo[axis],target.component(axis));else hi[axis]=Math.min(hi[axis],target.component(axis));}
                if(lo[0]<=hi[0]&&lo[1]<=hi[1]&&lo[2]<=hi[2]){
                    var joint=from(lo,hi);int[][] weights=targets.size()==2?new int[][]{{2,1},{1,1},{1,2}}:new int[][]{new int[targets.size()]};if(targets.size()!=2)Arrays.fill(weights[0],1);
                    for(var ws:weights){long[] sum={0,0,0};int total=0;for(int i=0;i<ws.length;i++){work.op();total+=ws[i];for(int k=0;k<3;k++)sum[k]+=(long)targets.get(i).component(k)*ws[i];}
                        var anchor=p(Math.toIntExact(Math.floorDiv(sum[0],total)),Math.toIntExact(Math.floorDiv(sum[1],total)),Math.toIntExact(Math.floorDiv(sum[2],total)));var q=cavity.nearestWithin(anchor,Set.of(),List.of(joint)).orElse(null);if(q==null)continue;var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;
                        int sn=guides.get(0).sn(),guard=(MineConnectorPlanner.turnGapPreference()-1)/2;for(int k=1;k<=guard;k++)for(int sign:new int[]{1,-1}){work.op();var desired=add(q,p(-DIR[sn][1]*k*sign,0,DIR[sn][0]*k*sign));var near=cavity.nearestWithin(desired,Set.of(),List.of(joint)).orElse(null);got=offer(group,near,turn,roster,depth,seen);if(got!=null)return got;if(seen.size()>=MAX_REPRESENTATIVES)return null;}
                    }
                }
            }
            for(var g:guides){if(g.sn()!=g.en()||guides.size()>1&&!sameGrade)continue;int sn=g.sn(),axis=DIR[sn][0]!=0?0:2,lat=2-axis,sign=DIR[sn][0]!=0?DIR[sn][0]:DIR[sn][1];var a=g.desired();int gap=MineConnectorPlanner.turnGapPreference();
                for(int step:group==Group.GRADE_UP?new int[]{gap,2*gap,1}:new int[]{1,gap,2*gap}){work.op();var target=gap(a,sn,step);if(a.y()<dom.y0()||a.y()>dom.y1()||a.component(lat)<dom.lo(lat)||a.component(lat)>dom.hi(lat))continue;int[] lo={dom.x0(),a.y(),dom.z0()},hi={dom.x1(),a.y(),dom.z1()};lo[lat]=hi[lat]=a.component(lat);if(sign>0)lo[axis]=Math.max(lo[axis],target.component(axis));else hi[axis]=Math.min(hi[axis],target.component(axis));if(lo[axis]>hi[axis])continue;
                    var q=cavity.nearestWithin(target,Set.of(),List.of(from(lo,hi))).orElse(null);var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;if(seen.size()>=MAX_REPRESENTATIVES)return null;}
            }
            for(var anchor:anchors(group,guides,dom,work)){var q=cavity.nearest(anchor,Set.of(),false).orElse(null);var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;if(seen.size()>=MAX_REPRESENTATIVES)return null;}
        }return null;
    }
    /** World stock and world translation domains from actual host memo. */
    static Outcome solve(int arm,ChunkPos root,BlockPos oldOrigin,Rotation turn,List<Box> stockWorld,Box hostDomainWorld,List<Box> eligibleWorld,MineDryTerrainMemo dryTerrain){
        return solve(arm,root,oldOrigin,turn,stockWorld,hostDomainWorld,eligibleWorld,new MineGradeCavity.Work(),dryTerrain);
    }
    static Outcome solve(int arm,ChunkPos root,BlockPos oldOrigin,Rotation turn,List<Box> stockWorld,Box hostDomainWorld,List<Box> eligibleWorld,MineGradeCavity.Work work,MineDryTerrainMemo dryTerrain){return solve(arm,root,oldOrigin,turn,stockWorld,hostDomainWorld,eligibleWorld,work,dryTerrain,null);}
    static Outcome solve(int arm,ChunkPos root,BlockPos oldOrigin,Rotation turn,List<Box> stockWorld,Box hostDomainWorld,List<Box> eligibleWorld,MineGradeCavity.Work work,MineDryTerrainMemo dryTerrain,MineGradeAdmission admission){
        var budget=new ContinuationBudget();
        try{
            if(admission!=null)admission.bind(work);
            if(arm<0||arm>1||stockWorld.isEmpty()||stockWorld.size()>MAX_STOCK||eligibleWorld.isEmpty()||eligibleWorld.size()>96)return new Outcome(Status.UNKNOWN,null,0,0,0,0,0,0);
            var floor=dryTerrain.gradeWriteFloor();if(floor.isEmpty())return new Outcome(Status.UNKNOWN,null,work.operations(),work.nodes(),work.peak(),budget.operations(),budget.nodes(),budget.cells());
            int writeFloor=floor.getAsInt();
            var inv=MineModularLayout.inverse(turn);var base=point(oldOrigin);var initialStock=stockWorld.stream().map(b->transform(b.translate(minus(base)),inv)).toList();
            var host=transform(hostDomainWorld,inv);var eligible=eligibleWorld.stream().map(b->transform(b,inv)).toList();var endpointStock=new EndpointStock(initialStock,MineModularLayout.localLimit(root,oldOrigin,turn),work);var rejectedDepartures=new HashSet<DepartureKey>();var rejectedFullDepartures=new HashSet<FullDepartureKey>();
            for(var profile:profiles()){
                work.op();var rootParts=parts(arm,profile,Group.ROOT,Rotation.NONE);var key=departureKey(arm,root,oldOrigin,turn,host,eligible,rootParts,profile,endpointStock,dryTerrain,work);work.op();if(key!=null&&rejectedDepartures.contains(key))continue;
                var fullKey=fullDepartureKey(arm,profile,key,work);work.op();if(fullKey!=null&&rejectedFullDepartures.contains(fullKey))continue;
                var rootSearch=new MineGradeCavity(rootParts,initialStock,host,eligible,work);var used=new HashSet<Point>();boolean allRejected=true,allFullRejected=true;int examined=0;
                var prefer=MineGradeCavity.rootAnchor(host,2);
                for(int i=0;i<MAX_REPRESENTATIVES;i++){
                    work.op();var point=rootSearch.nearest(i==0?prefer:ZERO,used,true).orElse(null);if(point==null)break;work.node();used.add(point);
                    var origin=oldOrigin.offset(pos(rotate(point,turn)));examined++;if(!MineModularLayout.mainHost(root,origin,turn,1,11)){allRejected=false;allFullRejected=false;continue;}
                    var legal=placementLimit(root,origin,turn,writeFloor);boolean rootClear=true;for(var body:rootParts){work.op();if(body.y0()<legal.y0()){rootClear=false;break;}}
                    if(!rootClear){allRejected=false;allFullRejected=false;continue;}
                    if(!necessaryRootDeparture(arm,profile,point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain))continue;allRejected=false;
                    int other=necessaryOtherRootDepartures(arm,profile,point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain);if(other!=OTHER_ROOT_CLEAR){if(other==OTHER_ROOT_CONDITIONAL)allFullRejected=false;continue;}
                    // Legacy exact route stays first. If its necessary gate
                    // proves no direct/dry/sealed passage, use an existing-room
                    // authored bypass, not extra root/depth/seed searching.
                    for(int port=0;port<=MineRailBypass.MAX_PORT;port++){
                        work.op();var selected=profile.withRail(port);
                        if(!necessaryRailDeparture(arm,selected,point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain))continue;
                        allFullRejected=false;
                        var stock=initialStock.stream().map(b->b.translate(minus(point))).toList();var solver=new MineGradeSolver(arm,root,turn,origin,legal,stock,selected,work,budget,dryTerrain,admission);
                        var layout=solver.visit(0);if(layout!=null)return new Outcome(Status.PROPOSED,layout,work.operations(),work.nodes(),work.peak(),budget.operations(),budget.nodes(),budget.cells());
                    }
                }
                // Natural completion of the exact original representative enumeration only.
                // A surviving root, unknown, cap or exception cannot enter this memo.
                if(key!=null&&examined>0&&allRejected){work.op();rejectedDepartures.add(key);}
                else if(fullKey!=null&&examined>0&&allFullRejected){work.op();rejectedFullDepartures.add(fullKey);}
            }
            // Bounded preferences are not exhaustive native geometry.
            return new Outcome(Status.UNKNOWN,null,work.operations(),work.nodes(),work.peak(),budget.operations(),budget.nodes(),budget.cells());
        }catch(RuntimeException exhausted){return new Outcome(Status.UNKNOWN,null,work.operations(),work.nodes(),work.peak(),budget.operations(),budget.nodes(),budget.cells());}
    }
}
