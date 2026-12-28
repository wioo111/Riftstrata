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
    private static final Comparator<Point> POINT_ORDER=Comparator.comparingInt(Point::x).thenComparingInt(Point::y).thenComparingInt(Point::z);
    private static Point move(Point p,int d,int dy){return new Point(Math.addExact(p.x(),DIR[d][0]),Math.addExact(p.y(),dy),Math.addExact(p.z(),DIR[d][1]));}
    private static Point shift(Point p,int dx,int dy,int dz){return new Point(Math.addExact(p.x(),dx),Math.addExact(p.y(),dy),Math.addExact(p.z(),dz));}
    private static int direction(Point a,Point b){for(int d=0;d<4;d++)if(b.x()-a.x()==DIR[d][0]&&b.z()-a.z()==DIR[d][1])return d;return -1;}
    private static int estimate(Point a,Point b){long h=Math.abs((long)a.x()-b.x())+Math.abs((long)a.z()-b.z()),v=Math.abs((long)a.y()-b.y());return Math.toIntExact(Math.max(h,v));}
    private static Kind stair(int d){return switch(d){case 0->Kind.STAIR_EAST;case 1->Kind.STAIR_WEST;case 2->Kind.STAIR_SOUTH;case 3->Kind.STAIR_NORTH;default->throw new IllegalArgumentException("stair");};}
    private static Point lane(Point p,int d,int side,int y){return shift(p,-DIR[d][1]*side,y,DIR[d][0]*side);}
    private static boolean free(Point p,Box legal,Predicate<Point> blocked,ContinuationBudget b){b.op();return legal.contains(p)&&!blocked.test(p);}
    /** Conservative local 3-wide air, floor/roof and side walls envelope. */
    private static boolean section(Point p,int d,Box legal,Predicate<Point> blocked,ContinuationBudget b){
        for(int side=-1;side<=1;side++)for(int y=-1;y<=3;y++)if(!free(lane(p,d,side,y),legal,blocked,b))return false;
        for(int side:new int[]{-2,2})for(int y=0;y<=2;y++)if(!free(lane(p,d,side,y),legal,blocked,b))return false;
        return true;
    }
    private static boolean add(Map<Point,Cell> out,Point p,Kind kind,boolean foundation,Box legal,Predicate<Point> blocked,ContinuationBudget b){
        b.op();if(out.size()>=MAX_ROUTE_CELLS||!legal.contains(p)||blocked.test(p))return false;
        var old=out.get(p);if(old!=null)return old.kind==kind&&old.foundation==foundation;
        b.cell();out.put(p,new Cell(p,kind,foundation));return true;
    }
    /** Rebuild canonical typed geometry from persisted ordered feet. No
     * endpoint writes, on-turn slope, vertical jump, duplicate center, or
     * floor/head/shell contradiction. Native support remains unverified. */
    static Optional<Route> cells(List<Point> feet,int startNormal,int endNormal,Box legal,Predicate<Point> blocked,ContinuationBudget budget){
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
                if(!section(at,d,legal,blocked,budget))return Optional.empty();
                for(int side=-1;side<=1;side++){
                    if(!add(out,lane(at,d,side,-1),floor,true,legal,blocked,budget))return Optional.empty();
                    for(int y=0;y<=2;y++)if(!add(out,lane(at,d,side,y),Kind.AIR,false,legal,blocked,budget))return Optional.empty();
                    if(!add(out,lane(at,d,side,3),Kind.ROOF,false,legal,blocked,budget))return Optional.empty();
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
    /** Deterministic A* over cardinal walking/stair steps. A route not found
     * within the explicit bounded state budget is never clearance. The
     * shared counter is monotonic across all seven links and backtracking. */
    static Result plan(Point start,Point target,int startNormal,int endNormal,Box legal,Predicate<Point> blocked,ContinuationBudget budget){
        try{
            Objects.requireNonNull(blocked);if(startNormal<0||startNormal>3||endNormal<0||endNormal>3||start.equals(target)||!legal.contains(start)||!legal.contains(target)||estimate(start,target)>MAX_PATH)return new Result(Status.NO_CANDIDATE,null);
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
