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
    // The original existing paired-skin catalogue, shared without adding a seam.
    private static ArrayList<Integer> legalSeams(MineGradeCavity.Work work){
        var seams=new ArrayList<Integer>();
        for(int i=6;i<=16;i++){if(work!=null)work.op();seams.add(i);}
        if(work!=null)work.op();seams.add(20);return seams;
    }
    private static List<Profile> profiles(){
        var seams=legalSeams(null);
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
    // Start with the unmodified port 26 shape. Verify its three actual
    // canonical writer boxes before coalescing their exact occupied union.
    // No removed column is represented as AIR, and stock is never trimmed.
    private static List<Box> westReturnRootParts(int arm,Profile profile,MineGradeCavity.Work work){
        return westReturnRootParts(arm,profile,work,26);
    }
    /** Protect both the exact authored column and the natural stone beneath.
     * The bearing remains read-only. It is never an extra writer or an opening. */
    private static List<Box> westReturnRootParts(int arm,Profile profile,MineGradeCavity.Work work,int port){
        boolean raft=port==MineRaftPlan.PORT;
        if(!raft&&port!=26&&!MineGradeLayout.footingPort(port))throw new MineGradeCavity.Limit();
        var all=roster(arm,profile.seam,profile.upper,profile.lower,13,profile.upperEast,profile.lowerEast,poses(Group.ROOT,Rotation.NONE),profile.railPort,true,port);
        Box footing=null;
        if(!raft&&port!=26){
            work.op();
            var at=MineGradeLayout.footingAnchor(port);
            int depth=MineGradeLayout.footingDepth(port);
            if(depth<1||depth>7||at.getY()!=0)throw new MineGradeCavity.Limit();
            footing=new Box(at.getX(),-depth,at.getZ(),at.getX(),-1,at.getZ());
        }
        boolean footSeen=false;
        var exact=Map.of("core_west",new Box(0,0,0,9,10,14),"core_west_return",new Box(1,0,15,9,10,22),"west_skin",new Box(10,0,0,10,10,22));
        var observed=new HashSet<String>();var out=new ArrayList<Box>();
        out.add(new Box(0,0,0,10,10,14));out.add(new Box(1,0,15,10,10,22));
        for(var a:all){
            work.op();if(a.group()!=Group.ROOT)continue;
            work.op();
            if(a.role().equals("core_west_footing")){
                if(footing==null||footSeen||a.turn()!=Rotation.NONE||!footing.equals(a.box()))throw new MineGradeCavity.Limit();
                footSeen=true;
                continue;
            }
            var expect=exact.get(a.role());
            if(expect!=null){if(a.turn()!=Rotation.NONE||!expect.equals(a.box())||!observed.add(a.role()))throw new MineGradeCavity.Limit();}
            else out.add(a.box());
        }
        if(!observed.equals(exact.keySet())||out.size()!=7||footSeen!=(footing!=null))throw new MineGradeCavity.Limit();
        if(raft||footing!=null){
            // One conservative exclusion for the whole foundation. The old
            // split roof, upper mouths and template count are unchanged.
            // It includes both untouched rock rows (or a thin roof + void).
            // This is collision space only; it never licenses a block write.
            var reserve=raft ? new Box(1,-8,16,7,-1,22)
                    : new Box(footing.x0(),Math.subtractExact(footing.y0(),1),footing.z0(),footing.x1(),footing.y1(),footing.z1());
            for(var other:out){
                work.op();
                if(intersect(reserve,other).isPresent())throw new MineGradeCavity.Limit();
            }
            out.add(reserve);
        }
        return List.copyOf(out);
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
    private static boolean necessaryRootDeparture(int arm,Profile profile,Point rootPoint,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dryTerrain){{
        var match=new ArrayList<Edge>();for(var edge:edges(profile)){work.op();if(edge.from().group()==Group.ROOT&&edge.to().group()==Group.EAST)match.add(edge);}
        if(match.size()!=1)return true;
        return necessaryRootEdge(arm,profile,match.get(0),rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain);
    }}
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
        Predicate<Point> blocked=new MineConnectorPlanner.SectionBlocked(){
            @Override public boolean test(Point p){work.op();for(var b:rootParts){work.op();if(b.contains(p))return true;}return stock.blocked(add(p,rootPoint));}
            @Override public Boolean sectionClear(Point p,int d,Box checked,ContinuationBudget charged){
                {
                charged.op();if(checked!=legal||charged!=budget)throw new IllegalStateException("root section authority scope");
                var slabs=MineConnectorPlanner.sectionSlabs(p,d,legal,budget);if(slabs==null)return null; // partially legal: retain exact point/translation exception order
                // Both exact translations must be representable before any
                // batched stock proof. Unsupported arithmetic declines to test.
                var translated=new Box[slabs.length];
                for(int i=0;i<slabs.length;i++){work.op();try{translated[i]=slabs[i].translate(rootPoint);}catch(ArithmeticException unsupported){return null;}}
                for(int i=0;i<slabs.length;i++){
                    work.op();var slab=slabs[i];
                    for(var b:rootParts){work.op();if(intersect(slab,b).isPresent())return false;}
                    if(stock.intersects(translated[i]))return false;
                }
                return true;
                }
            }
        };
        return MineConnectorPlanner.necessaryDeparture(a,sn,legal,blocked,budget,air->edge.id().equals("rail_gallery")&&profile.railPort==0?dryTerrain.legacyRailDeparture(air,origin,global,budget):dryTerrain.mandatoryDry(air,origin,global,budget));
    }
    /** The EAST-only profile memo has an exact historical scope. Other
     * outgoing root edges are evaluated at the concrete root point and are
     * deliberately not recorded in that memo. */
    private static final int OTHER_ROOT_REJECT=0,OTHER_ROOT_CLEAR=1,OTHER_ROOT_CONDITIONAL=-1;
    private static int necessaryOtherRootDepartures(int arm,Profile profile,Point rootPoint,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dryTerrain){
        return necessaryOtherRootDepartures(arm,profile,rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain,false);
    }
    private static boolean necessaryHighDeparture(Point rootPoint,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dryTerrain){
        var port=MineGradeLayout.upperRootPort(26);var start=port.feet();int sn=port.normal();
        Predicate<Point> blocked=p->{work.op();for(var b:rootParts){work.op();if(b.contains(p))return true;}return stock.blocked(add(p,rootPoint));};
        Predicate<List<Point>> dry=air->dryTerrain.mandatoryDry(air,origin,global,budget);
        // Two real flat typed collars are mandatory, even if a shorter
        // read-only seam would satisfy an OLD aperture. Only AIR is screened
        // for fluid here; every exact floor/shell state is checked later.
        return MineConnectorPlanner.necessaryDeparture(start,sn,legal,blocked,budget,dry)&&
            MineConnectorPlanner.necessaryDeparture(gap(start,sn,1),sn,legal,blocked,budget,dry);
    }
    private static int necessaryOtherRootDepartures(int arm,Profile profile,Point rootPoint,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dryTerrain,boolean highOnly){{
        boolean conditional=false;
        for(var edge:edges(profile)){
            work.op();if(edge.from().group()!=Group.ROOT||edge.to().group()==Group.EAST||edge.id().equals("rail_gallery"))continue;
            if(highOnly&&edge.id().equals("upper_shaft_approach")){if(!necessaryHighDeparture(rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain))return OTHER_ROOT_REJECT;continue;}
            if(!necessaryRootEdge(arm,profile,edge,rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain)){
                if(!edge.id().equals("upper_shaft_approach"))return OTHER_ROOT_REJECT;boolean alternate=false;
                for(int port:new int[]{6,2}){work.op();var candidate=new Edge(edge.id(),MineGradeLayout.upperRootPort(port),edge.to());if(necessaryRootEdge(arm,profile,candidate,rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain)){alternate=true;break;}}
                if(!alternate){
                    // The cache may learn a wet low mouth later in this same solve.
                    // Until the raised trigger is decided, no reusable full rejection.
                    if(!allLowerUpperDeparturesWet(origin,global,budget,dryTerrain)){conditional=true;continue;}
                    for(int port:new int[]{12,13,24}){work.op();var candidate=new Edge(edge.id(),MineGradeLayout.upperRootPort(port),edge.to());if(necessaryRootEdge(arm,profile,candidate,rootPoint,origin,global,legal,rootParts,stock,work,budget,dryTerrain)){alternate=true;break;}}
                }
                if(!alternate)return OTHER_ROOT_REJECT;
            }
        }
        return conditional?OTHER_ROOT_CONDITIONAL:OTHER_ROOT_CLEAR;
    }}
    /** Exact static necessary obstruction; no world read, no candidate visit.
     * Null sectionSlabs means at least one exact required row outside legal.
     * Overflow/other exceptions propagate to original UNKNOWN, never false. */
    private static boolean highSectionBlocked(Point at,int direction,Point rootPoint,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget){
        var slabs=MineConnectorPlanner.sectionSlabs(at,direction,legal,budget);
        if(slabs==null)return true;
        for(var slab:slabs){
            work.op();for(var b:rootParts){work.op();if(intersect(slab,b).isPresent())return true;}
            if(stock.intersects(slab.translate(rootPoint)))return true;
        }
        return false;
    }
    /** A finite absence proof for the fixed single EAST source edge:
     * length1/2 targets require flat endpoint and exact certified body placement;
     * every longer route must turn or continue at the first interior cell.
     * A perpendicular turn needs its exact second-axis section there.
     * A forward step has dy=-1/0/+1 and needs its exact east section at the
     * second interior cell; reverse is forbidden by the original connector.
     * All these disjoint cases must be positively impossible. */
    private static boolean highEastDepartureImpossible(int arm,Profile profile,Point rootPoint,BlockPos origin,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget){
        Edge edge=null;
        for(var e:edges(profile)){
            work.op();if(e.from().group()!=Group.ROOT||e.to().group()!=Group.EAST)continue;
            if(edge!=null)return false;edge=e;
        }
        if(edge==null||!edge.id().equals("core_skin_crossing"))return false;
        var certified=turns(Group.EAST);work.op();
        if(certified.length!=1||certified[0]!=Rotation.NONE)return false;
        var a=edge.from().feet();int sn=edge.from().normal();
        if(sn<0||sn>3||sn!=edge.to().normal()||!legal.contains(a))return false;
        var roster=parts(arm,profile,Group.EAST,certified[0]);
        var dom=domain(Group.EAST,roster,legal,origin.getY());
        if(dom==null)return true;
        // At path length 1 or 2 the target is on the same level/axis, because
        // both endpoint steps are flat and same-facing. No connector rows can
        // relax illegal body occupancy, even for read-only direct seams.
        for(int length=1;length<=2;length++){
            work.op();var target=gap(a,sn,length);var delta=sub(target,edge.to().feet());
            if(!legal.contains(target)||!dom.contains(delta))continue;
            boolean clear=true;
            for(var b:roster){
                work.op();var moved=b.translate(delta);
                for(var r:rootParts){work.op();if(intersect(moved,r).isPresent()){clear=false;break;}}
                if(!clear||stock.intersects(moved.translate(rootPoint))){clear=false;break;}
            }
            if(clear)return false;
        }
        var first=gap(a,sn,1);
        for(int d=0;d<4;d++){
            work.op();if(d==sn||d==(sn^1))continue;
            if(!highSectionBlocked(first,d,rootPoint,legal,rootParts,stock,work,budget))return false;
        }
        var second=gap(a,sn,2);
        for(int rise=-1;rise<=1;rise++){
            work.op();
            if(!highSectionBlocked(add(second,p(0,rise,0)),sn,rootPoint,legal,rootParts,stock,work,budget))return false;
        }
        return true;
    }
    /** Only the one already charged high-root representative may substitute
     * an existing paired skin seam, and only after complete old-seam absence.
     * Same actual root origin, root union, profile dimensions and all later
     * native/route/physical guards. No new root, no retry of any subtree. */
    private static Profile highEastProfile(int arm,int highPort,Profile original,Point rootPoint,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget){
        if(!highEastDepartureImpossible(arm,original,rootPoint,origin,legal,rootParts,stock,work,budget))return original;
        var seams=legalSeams(work);
        seams.sort((a,b)->{work.op();int d=Integer.compare(Math.abs(a-original.seam()),Math.abs(b-original.seam()));return d!=0?d:Integer.compare(a,b);});
        for(int seam:seams){
            work.op();if(seam==original.seam())continue;
            var next=new Profile(seam,original.upper(),original.lower(),original.upperEast(),original.lowerEast(),original.railPort());
            // Both paired skin resources are selected together by the existing
            // roster(seam). Require actual complete root part union unchanged.
            if(!westReturnRootParts(arm,next,work,highPort).equals(rootParts))throw new MineGradeCavity.Limit();
            if(!highEastDepartureImpossible(arm,next,rootPoint,origin,legal,rootParts,stock,work,budget))return next;
        }
        return null;
    }
    private static boolean necessaryRailDeparture(int arm,Profile profile,Point point,BlockPos origin,Rotation global,Box legal,List<Box> rootParts,EndpointStock stock,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dry){{
        for(var edge:edges(profile)){work.op();if(edge.id().equals("rail_gallery"))return necessaryRootEdge(arm,profile,edge,point,origin,global,legal,rootParts,stock,work,budget,dry);}
        return false;
    }}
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
    private record RejectedRootPoint(DepartureKey departure,Point point){}
    private record FullDepartureKey(DepartureKey east,List<Edge> otherEdges,List<List<Rotation>> targetTurns,List<List<List<Box>>> targetGeometry){}
    private static FullDepartureKey fullDepartureKey(int arm,Profile profile,DepartureKey east,MineGradeCavity.Work work){
        if(east==null)return null;
        var outgoing=new ArrayList<Edge>();var rotations=new ArrayList<List<Rotation>>();var geometries=new ArrayList<List<List<Box>>>();
        var all=new ArrayList<>(edges(profile));for(var edge:List.copyOf(all)){work.op();if(edge.id().equals("upper_shaft_approach"))for(int port:new int[]{6,2,12,13,24}){work.op();all.add(new Edge(edge.id(),MineGradeLayout.upperRootPort(port),edge.to()));}}for(int port=1;port<=MineRailBypass.MAX_PORT;port++)for(var edge:edges(profile.withRail(port)))if(edge.id().equals("rail_gallery"))all.add(edge);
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
        Occupied(List<Box> stock,Box legal,ContinuationBudget b){budget=b;this.legal=legal;for(var box:stock){b.op();var hit=intersect(box,legal);if(hit.isPresent()){append(List.of(hit.get()));}}}
        private void touch(){budget.op();revision++;}
        List<Long> append(List<Box> boxes){{touch();var touched=new ArrayList<Long>();for(var box:boxes)for(int x=box.x0()>>4;x<=box.x1()>>4;x++)for(int z=box.z0()>>4;z<=box.z1()>>4;z++){budget.op();long k=tile(x,z);tiles.computeIfAbsent(k,v->new ArrayList<>()).add(box);touched.add(k);}return touched;}}
        void pop(List<Long> touched){{touch();for(int i=touched.size()-1;i>=0;i--){budget.op();var rows=tiles.get(touched.get(i));rows.remove(rows.size()-1);}}}
        boolean blocked(Point p){budget.op();if(cells.contains(p))return true;var rows=tiles.get(tile(p.x()>>4,p.z()>>4));if(rows!=null)for(var b:rows){budget.op();if(b.contains(p))return true;}return false;}
        boolean add(MineConnectorPlanner.Route r,String owner){{for(var c:r.cells()){budget.op();if(cells.contains(c.pos()))return false;}touch();for(var c:r.cells()){budget.op();cells.add(c.pos());}return true;}}
        void remove(MineConnectorPlanner.Route r){{touch();for(var c:r.cells()){budget.op();if(!cells.remove(c.pos()))throw new IllegalStateException("rollback");}}}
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
        /** Each slab spans at most two lateral 16-cell tiles. Inspect the
         * original inclusive local known-body/stock boxes once per tile row.
         * Dynamic typed rows are separately exact; no native terrain read. */
        private boolean slabBlocked(Box slab){{
            for(int x=slab.x0()>>4;x<=slab.x1()>>4;x++)for(int z=slab.z0()>>4;z<=slab.z1()>>4;z++){
                budget.op();var rows=tiles.get(tile(x,z));if(rows!=null)for(var b:rows){budget.op();if(intersect(slab,b).isPresent()){return true;}}
            }
            return false;
        }}
        Predicate<Point> memo(){
            budget.op();var map=new HashMap<Point,Boolean>();var columns=new HashMap<Long,BitSet>();long scope=revision,height=(long)legal.y1()-legal.y0()+1;
            return new MineConnectorPlanner.FrozenSectionBlocked(){
                @Override public void checkRevision(){if(revision!=scope)throw new IllegalStateException("occupied memo scope changed");}
                @Override public boolean test(Point p){budget.op();budget.op();checkRevision();Boolean v=map.get(p);if(v!=null)return v;boolean value=memoBlocked(p,height,columns);if(map.size()<MAX_LINK_CELLS)map.put(p,value);return value;}
                @Override public Boolean sectionClear(Point p,int d,Box checked,ContinuationBudget charged){
                    budget.op();checkRevision();if(checked!=legal||charged!=budget)throw new IllegalStateException("occupied section authority scope");
                    var slabs=MineConnectorPlanner.sectionSlabs(p,d,legal,budget);
                    boolean clear=slabs!=null;
                    if(clear)for(var slab:slabs){if(slabBlocked(slab)){clear=false;break;}}
                    if(clear){budget.op();if(!cells.isEmpty())clear=MineConnectorPlanner.sectionCellsClear(p,d,cells::contains,budget);}
                    // No finally charge on an already exhausted budget.
                    budget.op();checkRevision();return clear;
                }
            };
        }
    }
    private static final class HighPreference {
        final int port;
        boolean offered;
        final MineRaftPlan raft;
        HighPreference(int port){this(port,null);}
        HighPreference(int port,MineRaftPlan raft){
            if((port==MineRaftPlan.PORT)!=(raft!=null))throw new MineGradeCavity.Limit();
            this.port=port;
            this.raft=raft;
        }
    }
    private static final class HighReservation {BlockPos armedOrigin;boolean reserved;}
    private static final class HighStop extends RuntimeException {}
    @FunctionalInterface private interface HighProbe {MineGradeLayout tryHigh();}
    private final HighProbe highProbe;
    private final HighPreference highPreference;
    private final int arm;private final ChunkPos root;private final Rotation global;private final BlockPos origin;private final Box legal;private final List<Box> stock;private final Profile profile;private final MineGradeCavity.Work work;private final ContinuationBudget budget;private final Occupied index;private final MineDryTerrainMemo dryTerrain;private final MineGradeAdmission admission;
    private final EnumMap<Group,Pose> placed=new EnumMap<>(Group.class);private final List<Box> bodies=new ArrayList<>();private final Map<String,MineConnectorPlanner.Route> routes=new LinkedHashMap<>();private boolean wetRail;private int wetRailVestibule;private int upperPort;
    // Same solver only: learned after the original FIRST mandatory dry failure and completed rollback.
    private BlockPos upperFirstWetObserved;
    private int completedRaisedRootNegative;
    // R70: ordered body prefix boundaries and a proved backjump destination.
    // -1 means no complete proof; 0 ROOT; 1 the currently placed EAST.
    private final int rootBodyEnd;
    private int eastBodyEnd,upperRejectedPrefix=-1;
    private MineGradeSolver(int arm,ChunkPos root,Rotation global,BlockPos origin,Box legal,List<Box> stock,Profile profile,MineGradeCavity.Work work,ContinuationBudget budget,MineDryTerrainMemo dryTerrain,MineGradeAdmission admission,HighPreference highPreference,HighProbe highProbe){
        this.highProbe=highProbe;this.highPreference=highPreference;this.arm=arm;this.root=root;this.global=global;this.origin=origin;this.legal=legal;this.stock=stock;this.profile=profile;this.work=work;this.budget=budget;this.dryTerrain=Objects.requireNonNull(dryTerrain);this.admission=admission;this.index=new Occupied(stock,legal,budget);this.placed.put(Group.ROOT,new Pose(ZERO,Rotation.NONE));this.bodies.addAll(highPreference==null?parts(arm,profile,Group.ROOT,Rotation.NONE):westReturnRootParts(arm,profile,work,highPreference.port));this.upperPort=highPreference==null?0:highPreference.port;this.rootBodyEnd=bodies.size();index.append(bodies);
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
        if(MineGradeLayout.highPorchPort(port)){var start=at(a,placed);var first=gap(start,facing(a,placed),1);return !first.equals(add(q,rotate(c.feet(),turn)))&&dryTerrain.knownWetSection(first,facing(a,placed),origin,global,budget);}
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
        var rail=envelope(13,true,bodies);if(rail==null){return null;}int mouth=separated(rail,envelope(13,false,bodies))?13:separated(rail,envelope(17,false,bodies))?17:separated(rail,envelope(26,false,bodies))?26:0;if(mouth==0){return null;}
        var links=new ArrayList<Link>();for(var e:activeEdges()){work.op();var r=routes.get(e.id());if(r==null){return null;}links.add(new Link(e.id(),r.feet()));}
        // Independently type each complete proposal under the same attempt-wide
        // canonical quota; admit before freezing the first complete leaf.
        if(admission!=null){
            // Original fixed precharge covers up to 25 source parts; the
            // split adds one actual part to the arm0 roster. Charge only the
            // excess, preserving the old (including arm1) conservative floor.
            long extra=0;
            if(MineGradeLayout.splitRootPort(upperPort)){
                // The bearing is read-only. Only the new column contributes
                // another persisted part to the original source roster.
                long fixed=MineGradeLayout.footingPort(upperPort)?8L:7L;
                extra=Math.max(0L,MineNetworkWing.canonical(arm).size()+fixed-MineGradeAdmission.PARTS);
            }
            admission.role(false,Math.addExact(admission.LAYOUT_ROLE,extra));
        }
        // A plan belongs to one charged representative. Never borrow an
        // admission cached by a different search or manufacture it on load.
        var raft=highPreference==null?null:highPreference.raft;
        if((upperPort==MineRaftPlan.PORT)!=(raft!=null)
                ||raft!=null&&(admission==null||admission.raft()!=raft))throw new MineGradeCavity.Limit();
        var layout=(admission==null?MineGradeLayout.make(arm,profile.seam,profile.upper,profile.lower,mouth,profile.upperEast,profile.lowerEast,root,origin,global,placed,links,wetRail,wetRailVestibule,profile.railPort,true,upperPort):MineGradeLayout.makeProspective(arm,profile.seam,profile.upper,profile.lower,mouth,profile.upperEast,profile.lowerEast,root,origin,global,placed,links,wetRail,wetRailVestibule,profile.railPort,true,upperPort,admission.canonical(),raft)).orElse(null);
        if(layout==null){return null;}if(admission!=null&&!admission.admit(layout)){return null;}return layout;
    }
    private MineGradeLayout tryChoice(Group group,Choice choice,List<Box> roster,int depth,Set<Choice> seen){
        if(group!=Group.GRADE_UP)return tryChoicePlaced(group,choice,roster,depth,seen);
        int previous=upperPort;upperPort=choice.upperPort();try{return tryChoicePlaced(group,choice,roster,depth,seen);}finally{upperPort=previous;}
    }
    private record UpperWetShape(Point start,Point target,int sn,int en){}
    /** A charged proof check, only after an actual completed FIRST failure in
     * this solver. Scope is the sole newly-ready default upper approach.
     * Any unexpected or unrepresentable shape stays on the original path. */
    private UpperWetShape upperWetShape(Group group,Choice choice,int depth){
        work.op();
        if(group!=Group.GRADE_UP||upperPort!=0||depth!=2||profile.railPort()==0||placed.size()!=3||!placed.containsKey(Group.ROOT)||!placed.containsKey(Group.EAST)||!placed.containsKey(Group.RAIL_GALLERY))return null;
        Edge edge=null;
        for(var e:activeEdges()){
            work.op();
            if(e.from().group()==group&&placed.containsKey(e.to().group())||e.to().group()==group&&placed.containsKey(e.from().group())){
                if(edge!=null)return null;edge=e;
            }
        }
        if(edge==null||!edge.id().equals("upper_shaft_approach")||edge.from().group()!=Group.ROOT||edge.to().group()!=group)return null;
        try {
            var a=at(edge.from(),placed);var c=add(choice.delta(),rotate(edge.to().feet(),choice.turn()));int sn=facing(edge.from(),placed),en=normal(edge.to().normal(),choice.turn());
            work.op();
            if(!a.equals(MineGradeLayout.upperRootPort(0).feet())||sn!=MineGradeLayout.upperRootPort(0).normal()||sn<0||sn>3||en<0||en>3||a.equals(c)||!legal.contains(a)||!legal.contains(c))return null;
            long h=Math.abs((long)a.x()-c.x())+Math.abs((long)a.z()-c.z()),v=Math.abs((long)a.y()-c.y());
            if(Math.max(h,v)>MineConnectorPlanner.MAX_PATH)return null;
            var first=new Point(Math.addExact(a.x(),DIR[sn][0]),a.y(),Math.addExact(a.z(),DIR[sn][1]));
            var last=new Point(Math.addExact(c.x(),DIR[en^1][0]),c.y(),Math.addExact(c.z(),DIR[en^1][1]));
            if(first.equals(c)||last.equals(a))return null; // exact direct/reversed seam never waived
            return new UpperWetShape(a,c,sn,en);
        }catch(ArithmeticException unsupported){return null;}
    }
    private void chargeDeferredChoice(Group group,Choice choice,List<Box> roster,int depth){
        work.node();
    }
    /** Charged conservative inclusive envelope of just this immutable moved
     * roster. Only a proved outside point skips old impossible tests; points
     * inside retain exact original ordered box checks and all collision roles.
     * Small/unsupported/near-cap scans take the original loop without extra
     * work charges. No state, occupancy or authority is changed. */
    private Box movedCollisionEnvelope(List<Box> moved,int cellCount){
        int n=moved.size();
        // Even the all-outside case must save more comparisons than the build.
        if(n<2||n>MAX_PARTS||cellCount<0||cellCount>MAX_LINK_CELLS||(long)cellCount*(n-1)<=n)return null;
        // The full worst-case extra envelope/probe and all old comparisons
        // must fit the existing body cap; no extra cap-induced termination.
        if(!work.canAfford(n+(long)cellCount*(n+1)))return null;
        int x0=Integer.MAX_VALUE,y0=Integer.MAX_VALUE,z0=Integer.MAX_VALUE,x1=Integer.MIN_VALUE,y1=Integer.MIN_VALUE,z1=Integer.MIN_VALUE;
        for(var b:moved){work.op();x0=Math.min(x0,b.x0());y0=Math.min(y0,b.y0());z0=Math.min(z0,b.z0());x1=Math.max(x1,b.x1());y1=Math.max(y1,b.y1());z1=Math.max(z1,b.z1());}
        return new Box(x0,y0,z0,x1,y1,z1);
    }
    private MineGradeLayout tryChoicePlaced(Group group,Choice choice,List<Box> roster,int depth,Set<Choice> seen){
        if(!seen.add(choice))return null;
        // Exact previous completed root rejection for this same solver, arm,
        // origin, port and native template. Preserve seen/representative and
        // offer ordering; only an impossible duplicate can avoid a fresh node.
        if(group==Group.GRADE_UP&&admission!=null&&MineGradeLayout.raisedUpperPort(upperPort)
                &&upperPort!=MineRaftPlan.PORT&&!MineGradeLayout.footingPort(upperPort)
                &&(completedRaisedRootNegative&(1<<upperPort))!=0&&work.canAfford(2)
                &&admission.priorityRootNegative(arm,origin,global,upperPort))return null;
        // Only the default upper aperture or lower shaft has no independent
        // root-role gate that could reject first. A cached negative is a hint,
        // not permission: run the original collision and manager-backed role
        // gate in its original order, with all existing per-choice work.
        boolean cachedNegative=admission!=null&&(group==Group.GRADE_DOWN||group==Group.GRADE_UP&&upperPort==0)&&admission.cachedShaftNegative(origin,global,group,group==Group.GRADE_UP?profile.upper:profile.lower,group==Group.GRADE_UP?profile.upperEast:profile.lowerEast,choice.delta(),choice.turn());
        UpperWetShape r60Shape=null;
        boolean r60Attempted=false,r60Skipped=false;
        if(!cachedNegative&&admission!=null&&upperFirstWetObserved!=null&&group==Group.GRADE_UP&&upperPort==0){
            try{r60Shape=upperWetShape(group,choice,depth);}catch(RuntimeException failed){chargeDeferredChoice(group,choice,roster,depth);throw failed;}
        }
        boolean r60Deferred=r60Shape!=null;
        if(!cachedNegative&&!r60Deferred){work.node();}
        try{
        var moved=roster.stream().map(b->b.translate(choice.delta())).toList();
        var collisionEnvelope=movedCollisionEnvelope(moved,index.cells.size());
        for(var cell:index.cells){
            if(collisionEnvelope!=null){work.op();if(!collisionEnvelope.contains(cell))continue;}
            for(var b:moved){work.op();if(b.contains(cell)){if(r60Deferred){r60Attempted=true;chargeDeferredChoice(group,choice,roster,depth);}if(cachedNegative){work.node();}return null;}}
        }
        if(admission!=null){if(group==Group.GRADE_UP&&!admission.rootRoleGate(arm,origin,global,legal,upperPort)){if(MineGradeLayout.raisedUpperPort(upperPort)&&upperPort!=MineRaftPlan.PORT&&!MineGradeLayout.footingPort(upperPort))completedRaisedRootNegative|=1<<upperPort;if(r60Deferred){r60Attempted=true;chargeDeferredChoice(group,choice,roster,depth);}
            // The old root-role rejection is complete and still before every
            // body/index/route mutation for this particular candidate.
            if(highProbe!=null&&(upperPort==12||upperPort==13||upperPort==24)){
                var preferred=highProbe.tryHigh();if(preferred!=null)return preferred;
            }
            return null;}if((group==Group.GRADE_UP||group==Group.GRADE_DOWN)&&!admission.shaftRoleGate(origin,global,legal,group,group==Group.GRADE_UP?profile.upper:profile.lower,group==Group.GRADE_UP?profile.upperEast:profile.lowerEast,choice.delta(),choice.turn())){if(r60Deferred){r60Attempted=true;chargeDeferredChoice(group,choice,roster,depth);}return null;}}
        if(cachedNegative){throw new MineGradeCavity.Limit();} // inconsistent authority cannot expand uncharged
        int n=bodies.size();bodies.addAll(moved);if(group==Group.EAST)eastBodyEnd=bodies.size();var touched=index.append(moved);placed.put(group,new Pose(choice.delta(),choice.turn()));var added=new ArrayList<String>();boolean ok=true;
        // Only newly ready links; old paths remain exact and disjoint.
        // One frozen occupancy authority across this check-only prepass.
        // No route is appended until the following loop.
        Predicate<Point> endpointBlocked=null;BlockPos r60LearnAfterRollback=null;BlockPos r60Wet=null;
        for(var e:activeEdges()){budget.op();if(e.from().group()!=group&&e.to().group()!=group||!placed.containsKey(e.from().group())||!placed.containsKey(e.to().group()))continue;
            var a=at(e.from(),placed);var c=at(e.to(),placed);int sn=facing(e.from(),placed),en=facing(e.to(),placed);
            if(e.id().equals("rail_gallery")&&profile.railPort!=0&&(!dryTerrain.bypassEndpointSafe(a,sn,true,origin,global,budget)||!dryTerrain.bypassEndpointSafe(c,en,false,origin,global,budget))){ok=false;break;}
            if(endpointBlocked==null)endpointBlocked=index.memo();
            var checkedEndpoint=endpointBlocked;
            boolean r60LearnCandidate=group==Group.GRADE_UP&&upperPort==0&&depth==2&&profile.railPort()!=0&&e.id().equals("upper_shaft_approach")&&e.from().group()==Group.ROOT&&e.to().group()==Group.GRADE_UP&&a.equals(MineGradeLayout.upperRootPort(0).feet())&&sn==MineGradeLayout.upperRootPort(0).normal();
            int[] r60DryCalls={0};BlockPos[] r60FirstWet={null};
            boolean endpointOK;
            {
                endpointOK=MineConnectorPlanner.possibleDryEndpoints(a,c,sn,en,legal,checkedEndpoint,budget,air->{

                    boolean learnFirst=r60LearnCandidate&&++r60DryCalls[0]==1;
                    boolean dryOK=e.id().equals("rail_gallery")&&profile.railPort==0?dryTerrain.legacyRailDeparture(air,origin,global,budget):learnFirst?dryTerrain.mandatoryDry(air,origin,global,budget,wet->r60FirstWet[0]=wet):dryTerrain.mandatoryDry(air,origin,global,budget);
                    return dryOK;
                });
            }
            if(!endpointOK){
                if(r60LearnCandidate&&r60FirstWet[0]!=null)r60LearnAfterRollback=r60FirstWet[0];
                if(r60Deferred&&e.id().equals("upper_shaft_approach")&&a.equals(r60Shape.start())&&c.equals(r60Shape.target())&&sn==r60Shape.sn()&&en==r60Shape.en()){
                    var currentWet=dryTerrain.knownWetSectionWitness(gap(a,sn,1),sn,origin,global,budget);
                    // Exact previously completed witness only. A different current
                    // first hit is a charge fallback, never a substituted proof.
                    if(upperFirstWetObserved.equals(currentWet)){r60Wet=currentWet;}
                }
                if(r60Deferred&&r60Wet==null){r60Attempted=true;chargeDeferredChoice(group,choice,roster,depth);}

                ok=false;break;
            }
        }
        if(r60Deferred&&!r60Attempted&&r60Wet==null){r60Attempted=true;chargeDeferredChoice(group,choice,roster,depth);}
        if(ok)for(var e:activeEdges()){budget.op();if(e.from().group()!=group&&e.to().group()!=group||!placed.containsKey(e.from().group())||!placed.containsKey(e.to().group()))continue;
            // Failed positive preferences only reject this bounded branch;
            // they are not proof of no path in the native world.
            var wet=new int[]{-1};var r=MineGradeConnector.positive(at(e.from(),placed),at(e.to(),placed),facing(e.from(),placed),facing(e.to(),placed),legal,index.memo(),budget,route->{
                if(dryTerrain.dry(route,origin,global,budget)){return true;}
                if(!e.id().equals("rail_gallery")||profile.railPort!=0)return false;int planes=dryTerrain.sealedRailWater(route,origin,global,budget);if(planes<0){return false;}
                wet[0]=planes;return true;
            });
            if(r.status()==Status.UNKNOWN){throw new MineGradeCavity.Limit();}if(r.status()!=Status.PROPOSED||!index.add(r.route(),e.id())){ok=false;break;}routes.put(e.id(),r.route());added.add(e.id());if(e.id().equals("rail_gallery")){wetRail=wet[0]>=0;wetRailVestibule=wetRail?wet[0]:0;}
        }
        if(ok){var got=visit(depth+1);if(got!=null){return got;}}
        for(var id:added){index.remove(routes.remove(id));if(id.equals("rail_gallery")){wetRail=false;wetRailVestibule=0;}}index.pop(touched);bodies.subList(n,bodies.size()).clear();placed.remove(group);
        if(upperFirstWetObserved==null&&r60LearnAfterRollback!=null)upperFirstWetObserved=r60LearnAfterRollback;
        if(r60Deferred&&r60Wet!=null){
            r60Skipped=true;
            return null;
        }
        return null;
        }catch(RuntimeException failed){
            // A deferred candidate that did not complete a witnessed rejection keeps
            // an original attempted node; neither partial nor exceptional work is skipped.
            if(r60Deferred&&!r60Attempted&&!r60Skipped)chargeDeferredChoice(group,choice,roster,depth);
            throw failed;
        }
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
    /** A positive-only priority switch; never a negative branch proof.
     * Require the exact completed FIRST wet point and the original manager's
     * cached negative for the only same-normal default direct seam. The
     * current solver binds origin/global/profile and exact port geometry. */
    private boolean preferOtherUpper(int depth,Group group){
        if(group!=Group.GRADE_UP||depth!=2||profile.railPort()==0||upperPort!=0||admission==null||upperFirstWetObserved==null||placed.size()!=3||!placed.containsKey(Group.ROOT)||!placed.containsKey(Group.EAST)||!placed.containsKey(Group.RAIL_GALLERY))return false;
        Edge edge=null;
        for(var e:activeEdges()){
            work.op();
            if(e.from().group()==group&&placed.containsKey(e.to().group())||e.to().group()==group&&placed.containsKey(e.from().group())){
                if(edge!=null)return false;edge=e;
            }
        }
        if(edge==null||!edge.id().equals("upper_shaft_approach")||edge.from().group()!=Group.ROOT||edge.to().group()!=group)return false;
        var start=at(edge.from(),placed);int sn=facing(edge.from(),placed);
        if(!start.equals(MineGradeLayout.upperRootPort(0).feet())||sn!=MineGradeLayout.upperRootPort(0).normal())return false;
        var current=dryTerrain.knownWetSectionWitness(gap(start,sn,1),sn,origin,global,budget);
        if(!upperFirstWetObserved.equals(current))return false;
        int same=0;boolean rejected=false;
        for(var turn:turns(group)){
            work.op();
            if(normal(edge.to().normal(),turn)!=sn)continue;
            same++;var direct=sub(gap(start,sn,1),rotate(edge.to().feet(),turn));
            rejected=admission.priorityShaftNegative(origin,global,group,profile.upper,profile.upperEast,direct,turn);
        }
        return same==1&&rejected;
    }
    /** Try authored alternate apertures using the same cavity and admission
     * path, before the old alignment-dependent alternate trigger. At most
     * two existing preference/representative slots are consumed by callers.
     * A failed preference never rejects a branch or proves absence. */
    private int[] raisedOfferPorts(){
        if(admission==null)return new int[]{12,13};
        boolean low=admission.priorityRootNegative(arm,origin,global,12),high=admission.priorityRootNegative(arm,origin,global,13);
        return low?(high?new int[]{24}:new int[]{13,24}):high?new int[]{12,24}:new int[]{12,13};
    }
    private int[] priorityUpperPorts(){
        var raised=raisedOfferPorts();var result=new int[raised.length+2];result[0]=6;result[1]=2;
        System.arraycopy(raised,0,result,2,raised.length);return result;
    }
    private MineGradeLayout priorityUpper(Group group,Rotation turn,List<Box> roster,int depth,Set<Choice> seen,Box dom,MineGradeCavity cavity,int slots,boolean highOnly){
        int offered=0;var target=MineGradeLayout.upperShaftPort(profile.upper);
        for(int port:highOnly?new int[]{highPreference.port}:priorityUpperPorts()){
            if(offered>=slots||seen.size()>=MAX_REPRESENTATIVES-2)return null;
            work.op();
            if(!highOnly&&MineGradeLayout.raisedUpperPort(port)&&!allLowerUpperDeparturesWet(origin,global,budget,dryTerrain))continue;
            var a=MineGradeLayout.upperRootPort(port);int sn=facing(a,placed),en=normal(target.normal(),turn);
            if(sn!=en)continue; // retain other rotations in the original search
            var desired=sub(at(a,placed),rotate(target.feet(),turn));
            var guide=new Guide("upper_shaft_approach",desired,sn,en,true);
            var candidates=new LinkedHashSet<Point>();
            candidates.add(gap(desired,sn,1));
            for(var q:alignedShaftPreferences(group,turn,dom,List.of(guide))){work.op();candidates.add(q);}
            candidates.add(gap(desired,sn,MineConnectorPlanner.turnGapPreference()));
            for(var q:candidates){
                work.op();var choice=new Choice(q,turn,port);
                if(!dom.contains(q)||seen.contains(choice)||!gradeGuideFeasible(guide,q))continue;
                if(highOnly){var from=at(a,placed);var targetFeet=add(q,rotate(target.feet(),turn));var diff=sub(targetFeet,from);long forward=(long)DIR[sn][0]*diff.x()+(long)DIR[sn][1]*diff.z();if(forward<3)continue;}
                var exact=new Box(q.x(),q.y(),q.z(),q.x(),q.y(),q.z());
                if(cavity.nearestWithin(q,Set.of(),List.of(exact)).isEmpty())continue;
                // A known shaft negative for this exact pose can decline this
                // extra preference only; old ordinary candidates remain.
                if(admission.priorityShaftNegative(origin,global,group,profile.upper,profile.upperEast,q,turn))continue;
                if(MineGradeLayout.raisedUpperPort(port)&&raisedUpperDepartureKnownWet(q,turn,port))continue;
                if(!alternateUpperDepartureDry(q,turn,port))continue;
                // Only a fully proved native shaft rejection may advance this
                // single high offer to another member of the original finite
                // candidate list. Keep every normal body/root/shaft gate.
                if(highOnly&&admission.proveHighShaftNegative(origin,global,legal,group,profile.upper,profile.upperEast,q,turn))continue;
                offered++;if(highOnly){if(highPreference==null||highPreference.offered)throw new MineGradeCavity.Limit();highPreference.offered=true;}var got=tryChoice(group,choice,roster,depth,seen);
                if(got!=null)return got;
                break; // one offered candidate per authored port in this priority
            }
        }
        return null;
    }
    /** Necessary pre-cavity proof only after all existing upper choices have
     * a fixed native obstruction: all low departure AIR is already wet,
     * all raised root templates completed false under the same manager,
     * and all exact direct seams of this rotation are independently impossible.
     * No new terrain read, no cap/representative change, no unknown shortcut.
     * This deliberately does not infer any result from a missing memo. */
    private int upperTurnImpossible(Group group,int depth,Rotation turn,List<Box> roster,Box dom){
        if(highPreference!=null||group!=Group.GRADE_UP||admission==null||depth!=2||profile.railPort()==0||upperPort!=0||placed.size()!=3||
            !placed.containsKey(Group.ROOT)||!placed.containsKey(Group.EAST)||!placed.containsKey(Group.RAIL_GALLERY))return -1;
        if(rootBodyEnd<=0||eastBodyEnd<=rootBodyEnd||eastBodyEnd>=bodies.size())return -1;
        int requiredDepth=0;
        // Decline optional proof work near either original cap.
        if(!work.canAfford(64L+3L*roster.size()*(stock.size()+bodies.size()+1L))||budget.operations()>MAX_LINK_OPERATIONS-27)return -1;
        work.op();if(!allLowerUpperDeparturesWet(origin,global,budget,dryTerrain))return -1;
        for(int port:new int[]{12,13,24})if(!admission.priorityRootNegative(arm,origin,global,port))return -1;
        Edge edge=null;for(var e:activeEdges()){
            work.op();if(e.from().group()==group&&placed.containsKey(e.to().group())||e.to().group()==group&&placed.containsKey(e.from().group())){
                if(edge!=null)return -1;edge=e;
            }
        }
        if(edge==null||!edge.id().equals("upper_shaft_approach")||edge.from().group()!=Group.ROOT||edge.to().group()!=group)return -1;
        try{
            var target=MineGradeLayout.upperShaftPort(profile.upper);
            for(int port:new int[]{0,6,2}){
                work.op();var from=MineGradeLayout.upperRootPort(port);var start=at(from,placed);int sn=facing(from,placed),en=normal(target.normal(),turn);
                if(!start.equals(from.feet())||sn!=from.normal()||sn<0||sn>3||en<0||en>3)return -1;
                if(sn!=en)continue; // original possibleEndpoints forbids this direct seam.
                var first=gap(start,sn,1);if(!legal.contains(start)||!legal.contains(first))continue;
                var delta=sub(first,rotate(target.feet(),turn));if(!dom.contains(delta))continue;
                if(port!=0&&admission.priorityRootNegative(arm,origin,global,port))continue;
                if(admission.exactShaftNegative(origin,global,group,profile.upper,profile.upperEast,delta,turn))continue;
                boolean blocked=false;
                for(var part:roster){work.op();var moved=part.translate(delta);
                    for(var obstacle:stock){work.op();if(intersect(moved,obstacle).isPresent()){blocked=true;break;}}
                    if(blocked)break;
                    // Original ordered check is retained; its first actual blocker
                    // determines how far the proof can safely ascend after rollback.
                    int bodyIndex=0;
                    for(var obstacle:bodies){work.op();if(intersect(moved,obstacle).isPresent()){
                        requiredDepth=Math.max(requiredDepth,bodyIndex<rootBodyEnd?0:bodyIndex<eastBodyEnd?1:2);
                        blocked=true;break;
                    }bodyIndex++;}
                    if(blocked)break;
                }
                if(blocked)continue;
                return -1; // any potentially surviving exact seam keeps full old search.
            }
            return requiredDepth;
        }catch(ArithmeticException unsupported){return -1;}
    }
    /** Called only after the ordinary child returned and its exact rollback
     * completed. A ROOT proof survives EAST rollback; an EAST-only proof is
     * consumed at the parent ROOT and never crosses into a sibling EAST.
     * No additional stock, terrain, memo or node probe. */
    private boolean rejectUpperAncestor(int depth){
        if(upperRejectedPrefix<0)return false;
        if(depth==1)return true;
        if(depth==0){boolean reject=upperRejectedPrefix==0;upperRejectedPrefix=-1;return reject;}
        throw new IllegalStateException("upper ancestor proof outside exact bypass prefix");
    }
    private MineGradeLayout visit(int depth){
        var order=profile.railPort==0?ORDER:BYPASS_ORDER;if(depth==order.size())return finish();var group=order.get(depth);var seen=new LinkedHashSet<Choice>();int alignedOffered=0,alternateOffered=0;boolean priority=preferOtherUpper(depth,group);
        int upperProvedTurns=0,upperRequiredDepth=0;
        for(var turn:visitTurns(group)){

            var roster=parts(arm,profile,group,turn);var dom=domain(group,roster,legal,origin.getY());if(dom==null)continue;var guides=guides(group,turn,activeEdges(),placed,work);if(guides.isEmpty())continue;
            int upperProof=upperTurnImpossible(group,depth,turn,roster,dom);
            if(upperProof>=0){upperProvedTurns++;upperRequiredDepth=Math.max(upperRequiredDepth,upperProof);continue;}
            var occ=new ArrayList<Box>(stock);occ.addAll(bodies);var cavity=new MineGradeCavity(roster,occ,dom,List.of(),work);
            if(group==Group.GRADE_UP&&highPreference!=null&&!highPreference.offered&&alignedOffered<2&&alternateOffered<2){
                int before=seen.size();var got=priorityUpper(group,turn,roster,depth,seen,dom,cavity,1,true);
                if(got!=null)return got;int added=seen.size()-before;alignedOffered+=added;alternateOffered+=added;
                // Only the H5-specific alternate may end this disposable
                // trial. Never propagate a synthetic rejection to the old solver.
                if(highPreference.offered)throw new HighStop();
            }
            // This particular ROOT slot exists solely for one H5 offer.
            // Do not exhaust ordinary upper-port alternatives on its behalf.
            if(group==Group.GRADE_UP&&highPreference!=null)continue;
            if(priority&&alignedOffered<2&&alternateOffered<2){
                int before=seen.size();var got=priorityUpper(group,turn,roster,depth,seen,dom,cavity,Math.min(2-alignedOffered,2-alternateOffered),false);
                if(got!=null)return got;if(rejectUpperAncestor(depth))return null;
                int added=seen.size()-before;alignedOffered+=added;alternateOffered+=added;
            }
            // Exact positive-only preference, bounded to at most eight per
            // single guide. Original ordinary candidates follow unchanged.
            if(alignedOffered<2)for(var candidate:alignedShaftPreferences(group,turn,dom,guides)){
                // Reserve at most two of the original twelve representatives
                // across turns for alignment, not eight extra representatives.
                if(alignedOffered>=2||seen.size()>=MAX_REPRESENTATIVES-2)break;
                work.op();var exact=new Box(candidate.x(),candidate.y(),candidate.z(),candidate.x(),candidate.y(),candidate.z());
                var q=cavity.nearestWithin(candidate,Set.of(),List.of(exact)).orElse(null);if(q==null||seen.contains(new Choice(q,turn)))continue;
                alignedOffered++;var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;if(rejectUpperAncestor(depth))return null;
                // A failed ordinary aligned proposal may already have proved exact wet AIR
                // on the shared original ROOT departure. Retry this same cavity with at most
                // two authored aperture profiles; no new native probe outside the original
                // connector, no reset of the common representative or work budget.
                if(group==Group.GRADE_UP&&upperPort==0&&alignedOffered<2&&alternateOffered<2&&knownUpperDepartureWet(0))for(int port:new int[]{6,2}){
                    work.op();if(alignedOffered>=2||alternateOffered>=2||seen.size()>=MAX_REPRESENTATIVES-2)break;
                    var choice=new Choice(q,turn,port);if(seen.contains(choice)||!alternateUpperDepartureDry(q,turn,port))continue;alternateOffered++;alignedOffered++;
                    got=tryChoice(group,choice,roster,depth,seen);if(got!=null)return got;if(rejectUpperAncestor(depth))return null;
                }
                // Only when every original low mouth is positively wet, test at most
                // two higher authored landings with the same aligned X/Z cavity.
                // Every trial uses the original work/continuation/representative cap.
                if(group==Group.GRADE_UP&&upperPort==0&&alignedOffered<2&&alternateOffered<2&&seen.size()<MAX_REPRESENTATIVES-2&&allLowerUpperDeparturesWet(origin,global,budget,dryTerrain))for(int port:raisedOfferPorts()){
                    work.op();if(alignedOffered>=2||alternateOffered>=2||seen.size()>=MAX_REPRESENTATIVES-2)break;
                    var raised=add(q,p(0,MineGradeLayout.upperFloor(port)-1,0));var choice=new Choice(raised,turn,port);
                    if(!dom.contains(raised)||seen.contains(choice)||raisedUpperDepartureKnownWet(raised,turn,port))continue;
                    var exactRaised=new Box(raised.x(),raised.y(),raised.z(),raised.x(),raised.y(),raised.z());
                    if(cavity.nearestWithin(raised,Set.of(),List.of(exactRaised)).isEmpty()||!alternateUpperDepartureDry(raised,turn,port))continue;
                    alternateOffered++;alignedOffered++;got=tryChoice(group,choice,roster,depth,seen);if(got!=null)return got;if(rejectUpperAncestor(depth))return null;
                }
            }
            boolean sameGrade=guides.stream().map(g->g.desired().y()).distinct().count()==1;
            if(!sameGrade&&group==Group.GRADE_DOWN&&guides.size()==2){
                var got=unequalLowerJoint(group,turn,roster,depth,seen,guides,dom,cavity);if(got!=null)return got;if(rejectUpperAncestor(depth))return null;
                if(seen.size()>=MAX_REPRESENTATIVES)return null;
            }
            if(guides.size()>1&&sameGrade){
                int[] lo={dom.x0(),Math.max(dom.y0(),guides.get(0).desired().y()),dom.z0()},hi={dom.x1(),Math.min(dom.y1(),guides.get(0).desired().y()),dom.z1()};var targets=new ArrayList<Point>();
                for(var g:guides){work.op();int sn=g.sn(),axis=DIR[sn][0]!=0?0:2;var target=gap(g.desired(),sn,MineConnectorPlanner.turnGapPreference());targets.add(target);int sign=DIR[sn][0]!=0?DIR[sn][0]:DIR[sn][1];if(sign>0)lo[axis]=Math.max(lo[axis],target.component(axis));else hi[axis]=Math.min(hi[axis],target.component(axis));}
                if(lo[0]<=hi[0]&&lo[1]<=hi[1]&&lo[2]<=hi[2]){
                    var joint=from(lo,hi);int[][] weights=targets.size()==2?new int[][]{{2,1},{1,1},{1,2}}:new int[][]{new int[targets.size()]};if(targets.size()!=2)Arrays.fill(weights[0],1);
                    for(var ws:weights){long[] sum={0,0,0};int total=0;for(int i=0;i<ws.length;i++){work.op();total+=ws[i];for(int k=0;k<3;k++)sum[k]+=(long)targets.get(i).component(k)*ws[i];}
                        var anchor=p(Math.toIntExact(Math.floorDiv(sum[0],total)),Math.toIntExact(Math.floorDiv(sum[1],total)),Math.toIntExact(Math.floorDiv(sum[2],total)));var q=cavity.nearestWithin(anchor,Set.of(),List.of(joint)).orElse(null);if(q==null)continue;var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;if(rejectUpperAncestor(depth))return null;
                        int sn=guides.get(0).sn(),guard=(MineConnectorPlanner.turnGapPreference()-1)/2;for(int k=1;k<=guard;k++)for(int sign:new int[]{1,-1}){work.op();var desired=add(q,p(-DIR[sn][1]*k*sign,0,DIR[sn][0]*k*sign));var near=cavity.nearestWithin(desired,Set.of(),List.of(joint)).orElse(null);got=offer(group,near,turn,roster,depth,seen);if(got!=null)return got;if(rejectUpperAncestor(depth))return null;if(seen.size()>=MAX_REPRESENTATIVES)return null;}
                    }
                }
            }
            for(var g:guides){if(g.sn()!=g.en()||guides.size()>1&&!sameGrade)continue;int sn=g.sn(),axis=DIR[sn][0]!=0?0:2,lat=2-axis,sign=DIR[sn][0]!=0?DIR[sn][0]:DIR[sn][1];var a=g.desired();int gap=MineConnectorPlanner.turnGapPreference();
                for(int step:group==Group.GRADE_UP?new int[]{gap,2*gap,1}:new int[]{1,gap,2*gap}){work.op();var target=gap(a,sn,step);if(a.y()<dom.y0()||a.y()>dom.y1()||a.component(lat)<dom.lo(lat)||a.component(lat)>dom.hi(lat))continue;int[] lo={dom.x0(),a.y(),dom.z0()},hi={dom.x1(),a.y(),dom.z1()};lo[lat]=hi[lat]=a.component(lat);if(sign>0)lo[axis]=Math.max(lo[axis],target.component(axis));else hi[axis]=Math.min(hi[axis],target.component(axis));if(lo[axis]>hi[axis])continue;
                    var q=cavity.nearestWithin(target,Set.of(),List.of(from(lo,hi))).orElse(null);var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;if(rejectUpperAncestor(depth))return null;if(seen.size()>=MAX_REPRESENTATIVES)return null;}
            }
            for(var anchor:anchors(group,guides,dom,work)){var q=cavity.nearest(anchor,Set.of(),false).orElse(null);var got=offer(group,q,turn,roster,depth,seen);if(got!=null)return got;if(rejectUpperAncestor(depth))return null;if(seen.size()>=MAX_REPRESENTATIVES)return null;}
        }
        // Only every original certified rotation rejected by the necessary
        // proof can cut an ancestor. A missing rotation, ordinary candidate
        // failure, unknown or exception cannot contribute to this witness.
        // A sole RAIL obstruction proves nothing about sibling RAIL poses.
        if(group==Group.GRADE_UP&&depth==2&&profile.railPort()!=0&&
                upperProvedTurns==turns(group).length&&upperRequiredDepth<2){
            upperRejectedPrefix=upperRequiredDepth;
        }
        return null;
    }
    private static boolean wetRootTriple(MineGradeAdmission admission,int arm,BlockPos origin,Rotation turn){
        return admission!=null&&admission.priorityWetRootNegative(arm,origin,turn,12)&&admission.priorityWetRootNegative(arm,origin,turn,13)&&admission.priorityWetRootNegative(arm,origin,turn,24);
    }
    /**
     * One synchronous, positively qualified alternate in the next existing
     * ROOT representative slot. The original solver's current rejection is
     * complete, but its remaining DFS is not complete. Never certify it as such.
     * No second reservation; all work, nodes, native admission and continuation
     * resources remain shared with the suspended original solver.
     */
    private static MineGradeLayout tryHighRoot(int arm,ChunkPos root,BlockPos oldOrigin,Rotation turn,BlockPos rejectedOrigin,
        Profile profile,Box host,Set<Point> used,
        List<Box> eligible,List<Box> initialStock,EndpointStock endpointStock,int writeFloor,MineGradeCavity.Work work,
        ContinuationBudget budget,MineDryTerrainMemo dryTerrain,MineGradeAdmission admission,HighReservation reservation,boolean[] consumed){
        if(reservation.reserved||consumed[0]||!wetRootTriple(admission,arm,rejectedOrigin,turn))return null;
        reservation.reserved=true;work.op();
        var rootParts=westReturnRootParts(arm,profile,work);
        var regions=MineGradeH5Placement.regions(eligible,oldOrigin,turn,work);
        if(regions.isEmpty())return null;
        // A new shape cannot inherit an old rectangular cavity or its negative
        // cache. The original complete stock and eligible host quarts are used
        // under the same Work; the old representative set stays authoritative.
        var rootSearch=new MineGradeCavity(rootParts,initialStock,host,eligible,work);
        var point=rootSearch.nearestWithin(ZERO,used,regions).orElse(null);
        if(point==null||used.contains(point))return null;
        var origin=oldOrigin.offset(pos(rotate(point,turn)));
        if(!MineGradeH5Placement.candidate(root,origin,turn,work))return null;
        var legal=placementLimit(root,origin,turn,writeFloor);
        for(var body:rootParts){work.op();if(!legal.contains(p(body.x0(),body.y0(),body.z0()))||!legal.contains(p(body.x1(),body.y1(),body.z1())))return null;
            if(endpointStock.intersects(body.translate(point)))return null;}
        // The selected root consumes a real original node and representative,
        // whether its subsequent necessary or native proof passes or fails.
        work.node();if(!used.add(point))throw new MineGradeCavity.Limit();consumed[0]=true;
        // New exact union, new full departure proofs. Never read or publish
        // an old rectangular cache entry for this alternative.
        // The fixed high root has already consumed its single representative.
        // Only complete geometric absence permits choosing another existing
        // paired skin seam; unknown is never a reusable negative certificate.
        // Keep the already charged, immovable high root. Only its local
        // foundation can grow, after exact current native support checks.
        int highPort=admission.selectHighFooting(arm,origin,turn,legal);
        var raft=highPort==MineRaftPlan.PORT?admission.raft():null;
        if(highPort==MineRaftPlan.PORT&&raft==null)throw new MineGradeCavity.Limit();
        if(highPort!=26){
            work.op();
            if((highPort!=MineRaftPlan.PORT&&!MineGradeLayout.footingPort(highPort))||
                    !MineGradeLayout.upperRootPort(26).equals(MineGradeLayout.upperRootPort(highPort)))
                throw new MineGradeCavity.Limit();
            var refined=westReturnRootParts(arm,profile,work,highPort);
            if(refined.size()!=rootParts.size()+1)throw new MineGradeCavity.Limit();
            for(int i=0;i<rootParts.size();i++){
                work.op();
                if(!rootParts.get(i).equals(refined.get(i)))throw new MineGradeCavity.Limit();
            }
            var reserve=refined.get(rootParts.size());
            if(!legal.contains(p(reserve.x0(),reserve.y0(),reserve.z0()))||
               !legal.contains(p(reserve.x1(),reserve.y1(),reserve.z1()))||
               endpointStock.intersects(reserve.translate(point)))return null;
            rootParts=refined;
        }
        profile=highEastProfile(arm,highPort,profile,point,origin,turn,legal,rootParts,endpointStock,work,budget);
        if(profile==null)return null;
        if(!necessaryRootDeparture(arm,profile,point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain))return null;
        if(necessaryOtherRootDepartures(arm,profile,point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain,true)!=OTHER_ROOT_CLEAR)return null;
        var high=raft==null?new HighPreference(highPort):new HighPreference(highPort,raft);
        for(int port=0;port<=MineRailBypass.MAX_PORT;port++){
            work.op();var selected=profile.withRail(port);
            // Rail alternatives must not silently change the searched root union.
            if(!westReturnRootParts(arm,selected,work,highPort).equals(rootParts))throw new MineGradeCavity.Limit();
            if(!necessaryRailDeparture(arm,selected,point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain))continue;
            var stock=initialStock.stream().map(b->b.translate(minus(point))).toList();
            var alternative=new MineGradeSolver(arm,root,turn,origin,legal,stock,selected,work,budget,dryTerrain,admission,high,null);
            try{var got=alternative.visit(0);if(got!=null)return got;}catch(HighStop done){return null;}
            if(high.offered)return null;
        }
        return null;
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
            var rejectedPoints=new HashSet<RejectedRootPoint>();var orderedProfiles=profiles();var highReservation=new HighReservation();
            for(int profileIndex=0;profileIndex<orderedProfiles.size();profileIndex++){var profile=orderedProfiles.get(profileIndex);
                work.op();var rootParts=parts(arm,profile,Group.ROOT,Rotation.NONE);var key=departureKey(arm,root,oldOrigin,turn,host,eligible,rootParts,profile,endpointStock,dryTerrain,work);work.op();if(key!=null&&rejectedDepartures.contains(key))continue;
                var fullKey=fullDepartureKey(arm,profile,key,work);work.op();if(fullKey!=null&&rejectedFullDepartures.contains(fullKey))continue;
                var rootSearch=new MineGradeCavity(rootParts,initialStock,host,eligible,work);var used=new HashSet<Point>();boolean allRejected=true,allFullRejected=true;int examined=0;
                var prefer=MineGradeCavity.rootAnchor(host,2);
                for(int i=0;i<MAX_REPRESENTATIVES;i++){
                    work.op();var point=rootSearch.nearest(i==0?prefer:ZERO,used,true).orElse(null);if(point==null)break;
                    // Only an exact completed prior EAST necessity failure can
                    // replace the globally last ordinary representative. The
                    // original nearest selection is performed first; all earlier
                    // profiles/slots and any unknown or possible point remain.
                    RejectedRootPoint proof=key==null?null:new RejectedRootPoint(key,point);
                    boolean knownRejected=false;
                    if(proof!=null&&!rejectedPoints.isEmpty()){work.op();knownRejected=rejectedPoints.contains(proof);}
                    // A prior completed triple can reserve this still-unused
                    // ordinary slot for the exact seven-box alternative.
                    // Failure before a node leaves the original point unchanged.
                    if(highReservation.armedOrigin!=null&&!highReservation.reserved){
                        boolean[] consumedByHigh={false};
                        var alternative=tryHighRoot(arm,root,oldOrigin,turn,highReservation.armedOrigin,profile,host,used,eligible,initialStock,endpointStock,writeFloor,work,budget,dryTerrain,admission,highReservation,consumedByHigh);
                        if(alternative!=null)return new Outcome(Status.PROPOSED,alternative,work.operations(),work.nodes(),work.peak(),budget.operations(),budget.nodes(),budget.cells());
                        if(consumedByHigh[0]){examined++;allRejected=false;allFullRejected=false;continue;}
                    }
                    if(knownRejected&&i==MAX_REPRESENTATIVES-1&&profileIndex==orderedProfiles.size()-1){
                        var original=point;var regions=MineGradeH5Placement.regions(eligible,oldOrigin,turn,work);
                        if(!regions.isEmpty()){
                            var exclude=new HashSet<Point>(used);exclude.add(original);
                            var hint=rootSearch.nearestWithin(ZERO,exclude,regions).orElse(null);
                            if(hint!=null){point=hint;proof=new RejectedRootPoint(key,point);work.op();knownRejected=rejectedPoints.contains(proof);}
                        }
                        // The replacement must never certify the original whole
                        // bounded representative set or skip a future profile.
                        allRejected=false;allFullRejected=false;
                    }
                    if(knownRejected){used.add(point);examined++;continue;}
                    work.node();used.add(point);
                    var origin=oldOrigin.offset(pos(rotate(point,turn)));examined++;if(!MineModularLayout.mainHost(root,origin,turn,1,11)){allRejected=false;allFullRejected=false;continue;}
                    var legal=placementLimit(root,origin,turn,writeFloor);boolean rootClear=true;for(var body:rootParts){work.op();if(body.y0()<legal.y0()){rootClear=false;break;}}
                    if(!rootClear){allRejected=false;allFullRejected=false;continue;}
                    // A non-null DepartureKey already contains the same sole EAST edge
                    // materialized from this exact profile. Reuse it instead of
                    // rescanning all unchanged edges; charge the actual lookup.
                    boolean rootDeparture;
                    if(key==null)rootDeparture=necessaryRootDeparture(arm,profile,point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain);
                    else{work.op();rootDeparture=necessaryRootEdge(arm,profile,key.rootEast().get(0),point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain);}
                    if(!rootDeparture){if(proof!=null&&rejectedPoints.size()<MAX_NODES&&work.canAfford(1)){work.op();rejectedPoints.add(proof);}continue;}allRejected=false;
                    int other=necessaryOtherRootDepartures(arm,profile,point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain,false);if(other!=OTHER_ROOT_CLEAR){if(other==OTHER_ROOT_CONDITIONAL)allFullRejected=false;continue;}
                    // A synchronous early preference may consume only the next unused
                    // original slot. If it fails, this current DFS continues.
                    final boolean roomForHigh=i<MAX_REPRESENTATIVES-1;
                    final boolean[] consumedHere={false};
                    // Legacy exact route stays first. If its necessary gate
                    // proves no direct/dry/sealed passage, use an existing-room
                    // authored bypass, not extra root/depth/seed searching.
                    for(int port=0;port<=MineRailBypass.MAX_PORT;port++){
                        work.op();var selected=profile.withRail(port);
                        if(!necessaryRailDeparture(arm,selected,point,origin,turn,legal,rootParts,endpointStock,work,budget,dryTerrain)){continue;}
                        allFullRejected=false;
                        final var selectedPoint=point;
                        var stock=initialStock.stream().map(b->b.translate(minus(selectedPoint))).toList();
                        HighProbe probe=roomForHigh&&admission!=null&&!highReservation.reserved?
                            ()->tryHighRoot(arm,root,oldOrigin,turn,origin,profile,host,used,eligible,initialStock,endpointStock,writeFloor,work,budget,dryTerrain,admission,highReservation,consumedHere):null;
                        var solver=new MineGradeSolver(arm,root,turn,origin,legal,stock,selected,work,budget,dryTerrain,admission,null,probe);
                        MineGradeLayout layout;
                        layout=solver.visit(0);if(layout!=null)return new Outcome(Status.PROPOSED,layout,work.operations(),work.nodes(),work.peak(),budget.operations(),budget.nodes(),budget.cells());
                        if(highReservation.armedOrigin==null&&!highReservation.reserved&&wetRootTriple(admission,arm,origin,turn))highReservation.armedOrigin=origin.immutable();
                    }
                    if(consumedHere[0]){i++;examined++;allRejected=false;allFullRejected=false;}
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
