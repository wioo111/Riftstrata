package dev.riftstrata.world.reshape;

import java.util.*;

/** Pure integer cavity planner. No native queries, RNG, chunk access, registry,
 * source-cell writes, or placement verdict. A result only proposes geometry
 * for the later full typed route/support/stock/higher admission. */
final class MineCavityPlanner {
    static final int MAX_UNITS=6, MAX_PARTS=20, MAX_STOCK=4096, MAX_REGIONS=2048, MAX_REPRESENTATIVES=12, MAX_NODES=128;
    static final long MAX_OPERATIONS=1_000_000, MAX_LINK_OPERATIONS=250_000;
    static final int MAX_LINK_NODES=40_000, MAX_LINK_CELLS=32_768;
    enum Status { PROPOSED, NO_CANDIDATE, UNKNOWN }
    record Point(int x,int y,int z) {
        int component(int i){return switch(i){case 0->x;case 1->y;case 2->z;default->throw new IllegalArgumentException("axis");};}
        long distance(Point p){return Math.abs((long)x-p.x)+Math.abs((long)y-p.y)+Math.abs((long)z-p.z);}
    }
    record Box(int x0,int y0,int z0,int x1,int y1,int z1) {
        Box{if(x0>x1||y0>y1||z0>z1)throw new IllegalArgumentException("box");}
        int lo(int i){return switch(i){case 0->x0;case 1->y0;case 2->z0;default->throw new IllegalArgumentException("axis");};}
        int hi(int i){return switch(i){case 0->x1;case 1->y1;case 2->z1;default->throw new IllegalArgumentException("axis");};}
        boolean contains(Point p){return between(p.x,x0,x1)&&between(p.y,y0,y1)&&between(p.z,z0,z1);}
        Point clamp(Point p){return new Point(bound(p.x,x0,x1),bound(p.y,y0,y1),bound(p.z,z0,z1));}
        Box translate(Point p){return new Box(Math.addExact(x0,p.x),Math.addExact(y0,p.y),Math.addExact(z0,p.z),Math.addExact(x1,p.x),Math.addExact(y1,p.y),Math.addExact(z1,p.z));}
    }
    /** Exact immutable authored body/connector envelopes, in canonical world
     * coordinates. Domain must be derived by the caller from actual native
     * root/reference limits, host height, build height and source ceilings. */
    record Unit(String id,List<Box> parts,Box domain,List<String> neighbours){
        Unit{id=Objects.requireNonNull(id);parts=List.copyOf(parts);neighbours=List.copyOf(neighbours);Objects.requireNonNull(domain);if(id.isEmpty()||parts.isEmpty()||parts.size()>MAX_PARTS||neighbours.size()>MAX_UNITS||new HashSet<>(neighbours).size()!=neighbours.size()||neighbours.contains(id))throw new IllegalArgumentException("unit");}
    }
    record Outcome(Status status,Map<String,Point> offsets,long operations,int nodes,int peakRegions,long linkOperations,int linkNodes,int linkCells){
        Outcome{offsets=Collections.unmodifiableMap(new LinkedHashMap<>(offsets));}
    }
    /** Source-only topology/connector check. It must never query/generate
     * native chunks. UNKNOWN immediately ends the search, not a bypass. */
    interface LinkGate { Status check(Map<String,Point> offsets,boolean complete,ContinuationBudget budget); }
    /** One shared monotonic counter for every continuation callback during a full
     * body search, including failed candidate branches. No quota reset by backtracking. */
    static final class ContinuationBudget {
        private long operations;private int nodes,cells;
        void op(){if(++operations>MAX_LINK_OPERATIONS)throw new Exhausted();}
        void node(){if(++nodes>MAX_LINK_NODES)throw new Exhausted();}
        void cell(){if(++cells>MAX_LINK_CELLS)throw new Exhausted();}
        long operations(){return operations;}int nodes(){return nodes;}int cells(){return cells;}
    }
    private static final Point ZERO=new Point(0,0,0);
    private static boolean between(int x,int lo,int hi){return x>=lo&&x<=hi;}
    private static int bound(int x,int lo,int hi){return Math.max(lo,Math.min(hi,x));}
    private static Box from(int[] l,int[] h){return new Box(l[0],l[1],l[2],h[0],h[1],h[2]);}
    static Optional<Box> intersect(Box a,Box b){
        int[] l=new int[3],h=new int[3];for(int i=0;i<3;i++){l[i]=Math.max(a.lo(i),b.lo(i));h[i]=Math.min(a.hi(i),b.hi(i));if(l[i]>h[i])return Optional.empty();}
        return Optional.of(from(l,h));
    }
    /** Disjoint six-slab integer difference. No cell expansion. */
    static List<Box> subtract(Box a,Box b){
        var hit=intersect(a,b);if(hit.isEmpty())return List.of(a);var x=hit.get();var out=new ArrayList<Box>(6);
        int[] l={a.x0,a.y0,a.z0},h={a.x1,a.y1,a.z1};
        for(int i=0;i<3;i++){
            if(l[i]<x.lo(i)){int[] z=h.clone();z[i]=x.lo(i)-1;out.add(from(l,z));l[i]=x.lo(i);}
            if(h[i]>x.hi(i)){int[] z=l.clone();z[i]=x.hi(i)+1;out.add(from(z,h));h[i]=x.hi(i);}
        }
        return List.copyOf(out);
    }
    /** A translated authored envelope hits stock iff its delta is in this
     * forbidden Minkowski box. Conservative envelope rejection retains every
     * authored solid and explicit AIR; it cannot grant a native clearance. */
    static Box forbidden(Box part,Box stock){
        return new Box(Math.subtractExact(stock.x0,part.x1),Math.subtractExact(stock.y0,part.y1),Math.subtractExact(stock.z0,part.z1),Math.subtractExact(stock.x1,part.x0),Math.subtractExact(stock.y1,part.y0),Math.subtractExact(stock.z1,part.z0));
    }
    private static final class Budget {
        long ops;int nodes,peak;
        void op(){if(++ops>MAX_OPERATIONS)throw new Exhausted();}
        void node(){if(++nodes>MAX_NODES)throw new Exhausted();}
        void regions(int count){peak=Math.max(peak,count);if(count>MAX_REGIONS)throw new Exhausted();}
    }
    private static final class Exhausted extends RuntimeException{}
    private static List<Box> cavity(Unit u,List<Box> obstacles,Budget b){
        List<Box> free=List.of(u.domain);b.regions(1);
        for(var part:u.parts)for(var obstacle:obstacles){
            b.op();var cut=forbidden(part,obstacle);var next=new ArrayList<Box>();
            for(var region:free){b.op();next.addAll(subtract(region,cut));b.regions(next.size());}
            free=next;if(free.isEmpty())return List.of();
        }
        return List.copyOf(free);
    }
    /** Deterministic representative points derived from each actual cavity:
     * nearest canonical/connected-neighbour anchors and cavity faces aligned
     * with those anchors. At most MAX_REPRESENTATIVES tested, so exhaustion
     * does not prove the entire native domain impossible. */
    private static List<Point> representatives(Unit u,List<Box> regions,Map<String,Point> placed,Budget b){
        var anchors=new ArrayList<Point>();anchors.add(ZERO);for(String n:u.neighbours){var p=placed.get(n);if(p!=null&&!anchors.contains(p))anchors.add(p);}
        Comparator<Point> order=Comparator.comparingLong((Point p)->p.distance(ZERO)).thenComparingLong(p->{long s=0;for(var a:anchors)s+=p.distance(a);return s;}).thenComparingInt(Point::x).thenComparingInt(Point::y).thenComparingInt(Point::z);
        // Keep only best unique points throughout, never allocate every region's candidates.
        var best=new TreeSet<Point>(order);
        for(var r:regions)for(var a:anchors){
            b.op();var p=r.clamp(a);offer(best,p);
            for(int axis=0;axis<3;axis++)for(int sign=0;sign<2;sign++){
                b.op();int[] v={p.x,p.y,p.z};v[axis]=sign==0?r.lo(axis):r.hi(axis);offer(best,new Point(v[0],v[1],v[2]));
            }
        }
        return List.copyOf(best);
    }
    private static void offer(TreeSet<Point> out,Point p){out.add(p);if(out.size()>MAX_REPRESENTATIVES)out.pollLast();}
    private static Status visit(List<Unit> units,int i,List<Box> occupied,LinkedHashMap<String,Point> placed,LinkGate gate,Budget b,ContinuationBudget link){
        if(i==units.size())return Objects.requireNonNull(gate.check(Collections.unmodifiableMap(new LinkedHashMap<>(placed)),true,link));
        var u=units.get(i);var free=cavity(u,occupied,b);if(free.isEmpty())return Status.NO_CANDIDATE;
        for(var p:representatives(u,free,placed,b)){
            b.node();if(!u.domain.contains(p))throw new IllegalArgumentException("representative outside domain");
            int n=occupied.size();for(var box:u.parts){b.op();occupied.add(box.translate(p));}
            placed.put(u.id,p);var partial=Objects.requireNonNull(gate.check(Collections.unmodifiableMap(new LinkedHashMap<>(placed)),false,link));
            Status status=partial==Status.PROPOSED?visit(units,i+1,occupied,placed,gate,b,link):partial;
            if(status==Status.PROPOSED)return status;
            placed.remove(u.id);occupied.subList(n,occupied.size()).clear();if(status==Status.UNKNOWN)return status;
        }
        return Status.NO_CANDIDATE;
    }
    static Outcome plan(List<Unit> units,List<Box> stock,LinkGate gate){
        var b=new Budget();var link=new ContinuationBudget();var placed=new LinkedHashMap<String,Point>();
        try{
            Objects.requireNonNull(gate);if(units.isEmpty()||units.size()>MAX_UNITS||stock.size()>MAX_STOCK||units.stream().mapToInt(u->u.parts.size()).sum()>MAX_PARTS)return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);
            var ids=new HashMap<String,Unit>();for(var u:units)if(ids.putIfAbsent(u.id,u)!=null)return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);
            for(var u:units)for(String n:u.neighbours)if(!ids.containsKey(n)||!ids.get(n).neighbours.contains(u.id))return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);
            var reached=new HashSet<String>();var todo=new ArrayDeque<String>();todo.add(units.get(0).id);while(!todo.isEmpty()){String n=todo.removeFirst();if(reached.add(n))todo.addAll(ids.get(n).neighbours);}if(reached.size()!=units.size())return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);
            for(var u:units){if(!ids.keySet().containsAll(u.neighbours))return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);for(int i=0;i<u.parts.size();i++)for(int j=i+1;j<u.parts.size();j++){b.op();if(intersect(u.parts.get(i),u.parts.get(j)).isPresent())return new Outcome(Status.UNKNOWN,Map.of(),b.ops,b.nodes,b.peak,link.operations(),link.nodes(),link.cells());}}
            var status=visit(List.copyOf(units),0,new ArrayList<>(stock),placed,gate,b,link);
            return new Outcome(status,status==Status.PROPOSED?placed:Map.of(),b.ops,b.nodes,b.peak,link.operations(),link.nodes(),link.cells());
        }catch(RuntimeException unavailable){return new Outcome(Status.UNKNOWN,Map.of(),b.ops,b.nodes,b.peak,link.operations(),link.nodes(),link.cells());}
    }
}
