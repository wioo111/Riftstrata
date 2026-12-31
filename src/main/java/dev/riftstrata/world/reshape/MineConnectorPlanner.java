package dev.riftstrata.world.reshape;

import java.util.*;
import java.util.function.Predicate;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;

/** Pure bounded connector continuation. Existing endpoint feet are real source
 * aperture cells, never generated or overwritten. Only intermediate typed
 * cells may be supplied to the existing native route/support writer. */
final class MineConnectorPlanner {
    static final int MAX_PATH=192, MAX_ROUTE_CELLS=8192;
    enum Kind { AIR, FLOOR, STAIR_EAST, STAIR_WEST, STAIR_SOUTH, STAIR_NORTH, WALL, ROOF }
    record Cell(Point pos,Kind kind,boolean foundation){}
    record Route(List<Point> feet,List<Cell> cells){Route{feet=List.copyOf(feet);cells=List.copyOf(cells);}}
    record Result(Status status,Route route){}
    private record State(Point p,int facing,int slope){}
    private record Open(State state,int distance,int cost,int estimate){}
    private static final int[][] DIR={{1,0},{-1,0},{0,1},{0,-1}};
    private static final int AIR_HALF_WIDTH=1, GUARD_SIDE=AIR_HALF_WIDTH+1;
    /** A five-cell turn envelope is a placement preference only, never
     * a required minimum gap or a claim of a usable connector. */
    static int turnGapPreference(){return 2*GUARD_SIDE+1;}
    private static final Comparator<Point> POINT_ORDER=Comparator.comparingInt(Point::x).thenComparingInt(Point::y).thenComparingInt(Point::z);
    private static Point move(Point p,int d,int dy){return new Point(Math.addExact(p.x(),DIR[d][0]),Math.addExact(p.y(),dy),Math.addExact(p.z(),DIR[d][1]));}
    private static Point shift(Point p,int dx,int dy,int dz){return new Point(Math.addExact(p.x(),dx),Math.addExact(p.y(),dy),Math.addExact(p.z(),dz));}
    private static int direction(Point a,Point b){for(int d=0;d<4;d++)if(b.x()-a.x()==DIR[d][0]&&b.z()-a.z()==DIR[d][1])return d;return -1;}
    private static int estimate(Point a,Point b){long h=Math.abs((long)a.x()-b.x())+Math.abs((long)a.z()-b.z()),v=Math.abs((long)a.y()-b.y());return Math.toIntExact(Math.max(h,v));}
    static Kind stair(int d){return switch(d){case 0->Kind.STAIR_EAST;case 1->Kind.STAIR_WEST;case 2->Kind.STAIR_SOUTH;case 3->Kind.STAIR_NORTH;default->throw new IllegalArgumentException("stair");};}
    static Point lane(Point p,int d,int side,int y){return shift(p,-DIR[d][1]*side,y,DIR[d][0]*side);}
    private static boolean free(Point p,Box legal,Predicate<Point> blocked,ContinuationBudget b){b.op();return legal.contains(p)&&!blocked.test(p);}
    /** Conservative local 3-wide air, floor/roof and side walls envelope. */
    /** An exact geometry-only authority may discharge the same 21 section
     * cells at once. Null declines; the existing ordered point proof remains
     * the only path for arbitrary predicates or unsupported arithmetic. */
    interface SectionBlocked extends Predicate<Point>{Boolean sectionClear(Point p,int d,Box legal,ContinuationBudget b);}
    interface FrozenSectionBlocked extends FrozenBlocked,SectionBlocked{}
    private static boolean section(Point p,int d,Box legal,Predicate<Point> blocked,ContinuationBudget b){
        if(blocked instanceof SectionBlocked fast){
            b.op();
            // A conservative arithmetic admission only, not a geometric
            // rejection. Preserve original first-point fallback at extremes.
            if(d>=0&&d<4&&p.x()>Integer.MIN_VALUE+2&&p.x()<Integer.MAX_VALUE-2&&p.z()>Integer.MIN_VALUE+2&&p.z()<Integer.MAX_VALUE-2&&p.y()>Integer.MIN_VALUE+1&&p.y()<Integer.MAX_VALUE-3){
                Boolean exact=fast.sectionClear(p,d,legal,b);if(exact!=null)return exact;
            }
        }
        for(int side=-AIR_HALF_WIDTH;side<=AIR_HALF_WIDTH;side++)for(int y=-1;y<=3;y++)if(!free(lane(p,d,side,y),legal,blocked,b))return false;
        for(int side:new int[]{-GUARD_SIDE,GUARD_SIDE})for(int y=0;y<=2;y++)if(!free(lane(p,d,side,y),legal,blocked,b))return false;
        return true;
    }
    private static Box sectionBox(Point p,int d,int width,int low,int high,ContinuationBudget b){
        b.op();var a=lane(p,d,-width,low);var z=lane(p,d,width,high);
        return new Box(Math.min(a.x(),z.x()),Math.min(a.y(),z.y()),Math.min(a.z(),z.z()),Math.max(a.x(),z.x()),Math.max(a.y(),z.y()),Math.max(a.z(),z.z()));
    }
    // Core 3 by 5 plus middle 5 by 3 overlap in the exact nine AIR cells:
    // 15+15-9=21. The four outer floor/roof corners remain excluded.
    static Box[] sectionSlabs(Point p,int d,Box legal,ContinuationBudget b){
        var core=sectionBox(p,d,AIR_HALF_WIDTH,-1,3,b);var middle=sectionBox(p,d,GUARD_SIDE,0,2,b);
        for(var slab:new Box[]{core,middle}){b.op();if(!legal.contains(new Point(slab.x0(),slab.y0(),slab.z0()))||!legal.contains(new Point(slab.x1(),slab.y1(),slab.z1())))return null;}
        return new Box[]{core,middle};
    }
    /** Exact original 21 distinct positions, dynamic typed-cell membership
     * only. Static box authority and legal extrema are proven separately. */
    static boolean sectionCellsClear(Point p,int d,Predicate<Point> hit,ContinuationBudget b){
        for(int side=-AIR_HALF_WIDTH;side<=AIR_HALF_WIDTH;side++)for(int y=-1;y<=3;y++){b.op();if(hit.test(lane(p,d,side,y)))return false;}
        for(int side:new int[]{-GUARD_SIDE,GUARD_SIDE})for(int y=0;y<=2;y++){b.op();if(hit.test(lane(p,d,side,y)))return false;}
        return true;
    }
    /** One immutable grade-positive invocation only. Section directions
     * differing only by sign cover the exact same 21 cells. An exception
     * leaves no entry; overflow falls through to the original full proof. */
    interface FrozenBlocked extends Predicate<Point>{void checkRevision();}
    static final class SectionMemo {
        private record Key(Point point,int axis){}
        private final Box legal;
        private final Predicate<Point> blocked;
        private final ContinuationBudget budget;
        private final Map<Key,Boolean> facts=new HashMap<>();
        SectionMemo(Box legal,Predicate<Point> blocked,ContinuationBudget budget){
            this.legal=Objects.requireNonNull(legal);this.blocked=Objects.requireNonNull(blocked);this.budget=Objects.requireNonNull(budget);
        }
        private boolean frozenCore(){
            if(!(blocked instanceof FrozenBlocked frozen))return false;
            budget.op();frozen.checkRevision();return true;
        }
        private boolean clear(Point p,int d){
            budget.op();var key=new Key(p,d>>1);Boolean known=facts.get(key);if(known!=null){
                if(blocked instanceof FrozenSectionBlocked frozen){budget.op();frozen.checkRevision();}
                return known;
            }
            boolean valid=section(p,d,legal,blocked,budget);
            if(facts.size()<MAX_ROUTE_CELLS)facts.put(key,valid);
            return valid;
        }
    }
    private static boolean add(Map<Point,Cell> out,Point p,Kind kind,boolean foundation,Box legal,Predicate<Point> blocked,ContinuationBudget b){
        return add(out,p,kind,foundation,legal,blocked,b,false);
    }
    private static boolean add(Map<Point,Cell> out,Point p,Kind kind,boolean foundation,Box legal,Predicate<Point> blocked,ContinuationBudget b,boolean sectionProved){
        // The current frozen SectionMemo has already checked these exact
        // fifteen lane cells. Keep legal, typed merge and insertion quotas.
        b.op();if(out.size()>=MAX_ROUTE_CELLS||!legal.contains(p)||!sectionProved&&blocked.test(p))return false;
        var old=out.get(p);if(old!=null)return old.kind==kind&&old.foundation==foundation;
        b.cell();out.put(p,new Cell(p,kind,foundation));return true;
    }
    /** Rebuild canonical typed geometry from persisted ordered feet. No
     * endpoint writes, on-turn slope, vertical jump, duplicate center, or
     * floor/head/shell contradiction. Native support remains unverified. */
    static Optional<Route> cells(List<Point> feet,int startNormal,int endNormal,Box legal,Predicate<Point> blocked,ContinuationBudget budget){
        return cells(feet,startNormal,endNormal,legal,blocked,budget,null);
    }
    static Optional<Route> cells(List<Point> feet,int startNormal,int endNormal,Box legal,Predicate<Point> blocked,ContinuationBudget budget,SectionMemo proof){
        if(proof!=null&&(proof.legal!=legal||proof.blocked!=blocked||proof.budget!=budget))throw new IllegalArgumentException("section proof scope");
        if(feet.size()<2||feet.size()>MAX_PATH+1||startNormal<0||startNormal>3||endNormal<0||endNormal>3||new HashSet<>(feet).size()!=feet.size())return Optional.empty();
        for(var p:feet){budget.op();if(!legal.contains(p))return Optional.empty();}
        int n=feet.size();int[] dirs=new int[n-1],slopes=new int[n-1];
        for(int i=0;i<n-1;i++){
            budget.op();dirs[i]=direction(feet.get(i),feet.get(i+1));slopes[i]=feet.get(i+1).y()-feet.get(i).y();
            if(dirs[i]<0||Math.abs(slopes[i])>1||i==0&&(dirs[i]!=startNormal||slopes[i]!=0)||i==n-2&&(dirs[i]!=endNormal||slopes[i]!=0))return Optional.empty();
            if(i>0&&(dirs[i]==(dirs[i-1]^1)||dirs[i]!=dirs[i-1]&&(slopes[i]!=0||slopes[i-1]!=0)||slopes[i]*slopes[i-1]<0))return Optional.empty();
        }
        var out=new TreeMap<Point,Cell>(POINT_ORDER);var sideWalls=new TreeSet<Point>(POINT_ORDER);var apertures=new HashSet<Point>();
        for(int side=-1;side<=1;side++)for(int y=0;y<=2;y++){apertures.add(lane(feet.get(0),startNormal,side,y));apertures.add(lane(feet.get(n-1),endNormal,side,y));}
        for(int i=1;i<n-1;i++){
            var at=feet.get(i);Kind floor=Kind.FLOOR;
            if(slopes[i-1]>0)floor=stair(dirs[i-1]);
            if(slopes[i]<0){Kind next=stair(dirs[i]^1);if(floor!=Kind.FLOOR&&floor!=next)return Optional.empty();floor=next;}
            int[] axes=dirs[i-1]==dirs[i]?new int[]{dirs[i]}:new int[]{dirs[i-1],dirs[i]};
            for(int d:axes){
                if(!(proof==null?section(at,d,legal,blocked,budget):proof.clear(at,d)))return Optional.empty();
                boolean reuse=proof!=null&&proof.frozenCore();
                for(int side=-1;side<=1;side++){
                    if(!add(out,lane(at,d,side,-1),floor,true,legal,blocked,budget,reuse))return Optional.empty();
                    for(int y=0;y<=2;y++)if(!add(out,lane(at,d,side,y),Kind.AIR,false,legal,blocked,budget,reuse))return Optional.empty();
                    if(!add(out,lane(at,d,side,3),Kind.ROOF,false,legal,blocked,budget,reuse))return Optional.empty();
                }
                for(int side:new int[]{-2,2})for(int y=0;y<=2;y++){budget.op();sideWalls.add(lane(at,d,side,y));if(sideWalls.size()>MAX_ROUTE_CELLS)return Optional.empty();}
            }
        }
        // At turns internal air overrides the proposed side-strip only; never
        // override source/stock or a typed floor/roof. Floor/roof conflicts
        // are held by add() above rather than silently clipped.
        for(var p:sideWalls)if(!out.containsKey(p)&&!add(out,p,Kind.WALL,false,legal,blocked,budget))return Optional.empty();
        // Every new air row is sealed on all six sides by another typed row
        // or one of the two exact read-only source apertures. Fill corner and
        // stair-envelope gaps, never treating an arbitrary blocked cell as a
        // suitable wall. The caller separately verifies source aperture AIR.
        int[][] sides={{1,0,0},{-1,0,0},{0,0,1},{0,0,-1},{0,1,0},{0,-1,0}};
        for(var row:List.copyOf(out.values()))if(row.kind()==Kind.AIR)for(var d:sides){
            budget.op();var q=shift(row.pos(),d[0],d[1],d[2]);if(out.containsKey(q)||apertures.contains(q))continue;
            Kind kind=d[1]<0?Kind.FLOOR:d[1]>0?Kind.ROOF:Kind.WALL;
            if(!add(out,q,kind,kind==Kind.FLOOR,legal,blocked,budget))return Optional.empty();
        }
        return Optional.of(new Route(feet,List.copyOf(out.values())));
    }
    /** A water-capable flat rail has an exact full typed shell, excluding
     * only the two authored aperture planes. The one-cell inward buffer and
     * each aperture's lateral/floor/roof ring are read-only source proofs.
     * Never reinterpret a stair or unknown typed row as a waterproof barrier. */
    static final int MAX_ROOT_VESTIBULE_PLANES=6, MAX_RAIL_SOURCE_CELLS=156;
    record RailSeal(Map<Point,Kind> route,Set<Point> sourceAir,Set<Point> sourceShell,Set<Point> dryAir,int vestibulePlanes){
        RailSeal{route=Collections.unmodifiableMap(new LinkedHashMap<>(route));sourceAir=Collections.unmodifiableSet(new LinkedHashSet<>(sourceAir));sourceShell=Collections.unmodifiableSet(new LinkedHashSet<>(sourceShell));dryAir=Collections.unmodifiableSet(new LinkedHashSet<>(dryAir));
            if(!sourceAir.containsAll(dryAir)||sourceAir.size()+sourceShell.size()>MAX_RAIL_SOURCE_CELLS||vestibulePlanes!=0&&(vestibulePlanes<3||vestibulePlanes>MAX_ROOT_VESTIBULE_PLANES))throw new IllegalArgumentException("rail vestibule");}

    }
    static Optional<RailSeal> flatRailSeal(Route route,ContinuationBudget budget){
        var feet=route.feet();if(feet.size()<3||route.cells().isEmpty()||route.cells().size()>MAX_ROUTE_CELLS)return Optional.empty();
        int y=feet.get(0).y();for(var p:feet){budget.op();if(p.y()!=y)return Optional.empty();}
        int sn=direction(feet.get(0),feet.get(1)),en=direction(feet.get(feet.size()-2),feet.get(feet.size()-1));if(sn<0||en<0)return Optional.empty();
        var typed=new LinkedHashMap<Point,Kind>();for(var c:route.cells()){budget.op();if(c.kind()!=Kind.AIR&&c.kind()!=Kind.FLOOR&&c.kind()!=Kind.WALL&&c.kind()!=Kind.ROOF||typed.putIfAbsent(c.pos(),c.kind())!=null)return Optional.empty();}
        var planes=new HashSet<Point>();var sourceAir=new LinkedHashSet<Point>();var sourceShell=new LinkedHashSet<Point>();
        for(int i=0;i<2;i++){
            var mouth=i==0?feet.get(0):feet.get(feet.size()-1);int dir=i==0?sn:en;var inner=move(mouth,i==0?dir^1:dir,0);
            for(int s=-1;s<=1;s++)for(int h=0;h<=2;h++){budget.op();var p=lane(mouth,dir,s,h);var q=lane(inner,dir,s,h);if(!planes.add(p)||!sourceAir.add(p)||!sourceAir.add(q))return Optional.empty();}
            for(int s=-1;s<=1;s++)for(int h:new int[]{-1,3}){budget.op();if(!sourceShell.add(lane(mouth,dir,s,h)))return Optional.empty();}
            for(int s:new int[]{-2,2})for(int h=0;h<=2;h++){budget.op();if(!sourceShell.add(lane(mouth,dir,s,h)))return Optional.empty();}
        }
        for(var p:sourceAir){budget.op();if(typed.containsKey(p)||sourceShell.contains(p))return Optional.empty();}
        for(var p:sourceShell){budget.op();if(typed.containsKey(p))return Optional.empty();}
        int[][] sides={{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
        for(var e:typed.entrySet())if(e.getValue()==Kind.AIR)for(var d:sides){
            budget.op();var p=shift(e.getKey(),d[0],d[1],d[2]);if(!typed.containsKey(p)&&!planes.contains(p))return Optional.empty();
        }
        return Optional.of(new RailSeal(typed,sourceAir,sourceShell,sourceAir,0));
    }

    /** The ROOT rail_gallery authored tunnel is six consecutive 3x3 AIR
     * planes with their original full rings; the next inner plane has a
     * lantern and is never touched by this proof. ROOT pose is immutable.
     * Every extended position is later checked against the actual native
     * source palette/tag and the independently owned fresh writer clip. */
    static List<Point> rootVestibuleAir(int n){
        if(n<0||n>=MAX_ROOT_VESTIBULE_PLANES)throw new IllegalArgumentException("vestibule plane");
        var p=new Point(50,17,-9-n);var out=new ArrayList<Point>(9);
        for(int s=-1;s<=1;s++)for(int h=0;h<=2;h++)out.add(lane(p,2,s,h));return List.copyOf(out);
    }
    private static List<Point> rootVestibuleRing(int n){
        var p=new Point(50,17,-9-n);var out=new ArrayList<Point>(12);
        for(int s=-1;s<=1;s++)for(int h:new int[]{-1,3})out.add(lane(p,2,s,h));
        for(int s:new int[]{-2,2})for(int h=0;h<=2;h++)out.add(lane(p,2,s,h));return List.copyOf(out);
    }
    static Optional<RailSeal> rootVestibuleSeal(RailSeal base,Route route,int planes,ContinuationBudget budget){
        if(planes==0)return Optional.of(base);
        if(planes<3||planes>MAX_ROOT_VESTIBULE_PLANES||base.vestibulePlanes()!=0||!route.feet().get(0).equals(new Point(50,17,-9))||direction(route.feet().get(0),route.feet().get(1))!=2)return Optional.empty();
        var air=new LinkedHashSet<>(base.sourceAir());var shell=new LinkedHashSet<>(base.sourceShell());var dry=new LinkedHashSet<>(base.dryAir());
        for(int n=0;n<2;n++)for(var p:rootVestibuleAir(n)){budget.op();if(!air.remove(p)||!dry.remove(p))return Optional.empty();}
        for(var p:rootVestibuleRing(0)){budget.op();if(!shell.remove(p))return Optional.empty();}
        if(air.size()!=18||dry.size()!=18||shell.size()!=12)return Optional.empty(); // unchanged gallery buffer/ring
        for(int n=0;n<planes;n++){
            for(var p:rootVestibuleAir(n)){budget.op();if(base.route().containsKey(p)||shell.contains(p)||!air.add(p))return Optional.empty();if(n>=planes-2&&!dry.add(p))return Optional.empty();}
            for(var p:rootVestibuleRing(n)){budget.op();if(base.route().containsKey(p)||air.contains(p)||!shell.add(p))return Optional.empty();}
        }
        if(air.size()!=18+9*planes||shell.size()!=12+12*planes||dry.size()!=36)return Optional.empty();
        return Optional.of(new RailSeal(base.route(),air,shell,dry,planes));
    }

    /** A necessary condition for every path accepted by plan(): the
     * first and final steps are flat in their declared directions, and
     * each non-endpoint step must pass exactly section(). It is safe to
     * reject a partial placement only using already placed bodies and
     * known stock, since later bodies can only add obstructions. A direct
     * seam is read-only and needs no intermediate section or writes. */
    static boolean possibleEndpoints(Point start,Point target,int startNormal,int endNormal,Box legal,Predicate<Point> blocked,ContinuationBudget budget){
        budget.op();
        if(startNormal<0||startNormal>3||endNormal<0||endNormal>3||start.equals(target)||!legal.contains(start)||!legal.contains(target)||estimate(start,target)>MAX_PATH)return false;
        var first=move(start,startNormal,0);if(first.equals(target))return startNormal==endNormal;
        var last=move(target,endNormal^1,0);if(last.equals(start))return false;
        return section(first,startNormal,legal,blocked,budget)&&section(last,endNormal,legal,blocked,budget);
    }

    /** The exact nine AIR cells in the existing mandatory flat section.
     * A direct seam has no new cells and must bypass this probe altogether. */
    private static List<Point> sectionAir(Point at,int normal,ContinuationBudget b){
        var air=new ArrayList<Point>(9);for(int side=-AIR_HALF_WIDTH;side<=AIR_HALF_WIDTH;side++)for(int y=0;y<=2;y++){b.op();air.add(lane(at,normal,side,y));}return List.copyOf(air);
    }
    /** Before consuming a full alternate representative, prove only its
     * mandatory non-direct departure AIR. The first and last cells are
     * opposite corners of the original ordered 3x3 axis-aligned section. */
    /** Exact original 21-cell section, cache-only necessary fluid proof;
     * a direct seam has no typed connector rows. No world query here. */
    static boolean anyDepartureSection(Point start,Point target,int normal,ContinuationBudget b,Predicate<Point> hit){
        var first=move(start,normal,0);if(first.equals(target))return false;
        for(int side=-AIR_HALF_WIDTH;side<=AIR_HALF_WIDTH;side++)for(int y=-1;y<=3;y++){b.op();if(hit.test(lane(first,normal,side,y)))return true;}
        for(int side:new int[]{-GUARD_SIDE,GUARD_SIDE})for(int y=0;y<=2;y++){b.op();if(hit.test(lane(first,normal,side,y)))return true;}
        return false;
    }
    static boolean alternateDepartureDry(Point start,Point target,int normal,Box legal,ContinuationBudget b,Predicate<List<Point>> dry){
        var first=move(start,normal,0);if(first.equals(target))return true;
        var air=sectionAir(first,normal,b);b.op();if(!legal.contains(air.get(0)))return false;b.op();if(!legal.contains(air.get(8)))return false;
        return dry.test(air);
    }
    static boolean necessaryDeparture(Point from,int normal,Box legal,Predicate<Point> blocked,ContinuationBudget b,Predicate<List<Point>> dry){
        b.op();if(normal<0||normal>3||!legal.contains(from))return false;
        var first=move(from,normal,0);return section(first,normal,legal,blocked,b)&&dry.test(sectionAir(first,normal,b));
    }
    static boolean possibleDryEndpoints(Point start,Point target,int sn,int en,Box legal,Predicate<Point> blocked,ContinuationBudget b,Predicate<List<Point>> dry){
        if(!possibleEndpoints(start,target,sn,en,legal,blocked,b))return false;
        var first=move(start,sn,0);if(first.equals(target))return true; // exact read-only seam
        var last=move(target,en^1,0);
        return dry.test(sectionAir(first,sn,b))&&dry.test(sectionAir(last,en,b));
    }

    /** Positive-only same-height straight or monotone S-shaped route.
     * Try the central two-turn position, then its nearest legal neighbours.
     * Every step, candidate and typed cell consumes the original shared
     * budget, and only cells() may accept the route. Failure falls back to
     * the unchanged general A*; a non-planar route is never ruled out. */
    private static Optional<Route> planar(Point start,Point target,int sn,int en,Box legal,Predicate<Point> blocked,ContinuationBudget b){
        b.op();if(sn!=en||start.y()!=target.y())return Optional.empty();
        int dx=DIR[sn][0],dz=DIR[sn][1];long vx=(long)target.x()-start.x(),vz=(long)target.z()-start.z();
        long ahead=vx*dx+vz*dz,across=-vx*dz+vz*dx;
        if(ahead<1||ahead+Math.abs(across)>MAX_PATH||across!=0&&ahead<2)return Optional.empty();
        int forward=(int)ahead,side=(int)Math.abs(across);
        int lateral=-1;if(side!=0){int sign=across>0?1:-1;for(int k=0;k<4;k++){b.op();if(DIR[k][0]==-dz*sign&&DIR[k][1]==dx*sign)lateral=k;}if(lateral<0)return Optional.empty();}
        int middle=forward/2;
        int[] turns=side==0?new int[]{0}:new int[]{middle,middle+1,middle-1};
        for(int first:turns){
            b.op();if(side!=0&&(first<1||first>=forward))continue;
            var feet=new ArrayList<Point>();var at=start;b.node();b.op();feet.add(at);
            int[] dirs=side==0?new int[]{sn}:new int[]{sn,lateral,sn};
            int[] lengths=side==0?new int[]{forward}:new int[]{first,side,forward-first};
            for(int j=0;j<dirs.length;j++)for(int k=0;k<lengths[j];k++){b.op();b.node();at=move(at,dirs[j],0);feet.add(at);}
            if(!at.equals(target))throw new IllegalStateException("planar endpoint");
            var route=cells(feet,sn,en,legal,blocked,b);if(route.isPresent())return route;
        }
        return Optional.empty();
    }
    /** Deterministic A* over cardinal walking/stair steps. A route not found
     * within the explicit bounded state budget is never clearance. The
     * shared counter is monotonic across all seven links and backtracking. */
    static Result plan(Point start,Point target,int startNormal,int endNormal,Box legal,Predicate<Point> blocked,ContinuationBudget budget){
        try{
            Objects.requireNonNull(blocked);if(startNormal<0||startNormal>3||endNormal<0||endNormal>3||start.equals(target)||!legal.contains(start)||!legal.contains(target)||estimate(start,target)>MAX_PATH)return new Result(Status.NO_CANDIDATE,null);
            var preferred=planar(start,target,startNormal,endNormal,legal,blocked,budget);if(preferred.isPresent())return new Result(Status.PROPOSED,preferred.get());
            var first=new State(start,startNormal,0);
            Comparator<Open> order=Comparator.comparingInt(Open::estimate).thenComparingInt(Open::cost).thenComparingInt(Open::distance).thenComparing(o->o.state.p,POINT_ORDER).thenComparingInt(o->o.state.facing).thenComparingInt(o->o.state.slope);
            var queue=new PriorityQueue<Open>(order);var best=new HashMap<State,Integer>();var prev=new HashMap<State,State>();budget.node();best.put(first,0);queue.add(new Open(first,0,0,estimate(start,target)));
            while(!queue.isEmpty()){
                budget.op();var o=queue.remove();var s=o.state;if(o.cost!=best.get(s))continue;
                if(s.p.equals(target)){
                    var feet=new ArrayList<Point>();State cur=s;while(cur!=null){budget.op();feet.add(cur.p);cur=prev.get(cur);if(feet.size()>MAX_PATH+1)return new Result(Status.UNKNOWN,null);}Collections.reverse(feet);
                    var route=cells(feet,startNormal,endNormal,legal,blocked,budget);return route.map(r->new Result(Status.PROPOSED,r)).orElseGet(()->new Result(Status.NO_CANDIDATE,null));
                }
                if(o.distance>=MAX_PATH)continue;
                for(int d=0;d<4;d++)for(int dy=-1;dy<=1;dy++){
                    budget.op();if(o.distance==0&&(d!=startNormal||dy!=0)||d==(s.facing^1)||d!=s.facing&&(s.slope!=0||dy!=0)||s.slope*dy<0)continue;
                    var p=move(s.p,d,dy);if(p.equals(start)||!legal.contains(p))continue;
                    boolean end=p.equals(target);if(end){if(d!=endNormal||dy!=0)continue;}
                    else if(!section(p,d,legal,blocked,budget))continue;
                    if(o.distance>0&&d!=s.facing&&!section(s.p,d,legal,blocked,budget))continue;
                    int distance=o.distance+1,cost=o.cost+1+(dy!=0?2:0)+(d!=s.facing?2:0),h=estimate(p,target);if(distance+h>MAX_PATH)continue;var k=new State(p,d,dy);if(best.getOrDefault(k,Integer.MAX_VALUE)<=cost)continue;
                    budget.node();best.put(k,cost);prev.put(k,s);queue.add(new Open(k,distance,cost,cost+h));
                }
            }
            return new Result(Status.NO_CANDIDATE,null);
        }catch(RuntimeException unavailable){return new Result(Status.UNKNOWN,null);}
    }
}
