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
    record PortGuide(String neighbour,Point axialGap){
        PortGuide{Objects.requireNonNull(neighbour);Objects.requireNonNull(axialGap);if(neighbour.isEmpty()||axialGap.y!=0||
                (Math.abs((long)axialGap.x)+Math.abs((long)axialGap.z)!=MineConnectorPlanner.turnGapPreference())||axialGap.x!=0&&axialGap.z!=0)throw new IllegalArgumentException("guide");}
    }
    record Unit(String id,List<Box> parts,Box domain,List<String> neighbours,List<Box> eligibleHostQuarts,List<PortGuide> guides){
        Unit(String id,List<Box> parts,Box domain,List<String> neighbours){this(id,parts,domain,neighbours,List.of(),List.of());}
        Unit(String id,List<Box> parts,Box domain,List<String> neighbours,List<Box> eligibleHostQuarts){this(id,parts,domain,neighbours,eligibleHostQuarts,List.of());}
        Unit{id=Objects.requireNonNull(id);parts=List.copyOf(parts);neighbours=List.copyOf(neighbours);eligibleHostQuarts=List.copyOf(eligibleHostQuarts);guides=List.copyOf(guides);Objects.requireNonNull(domain);if(id.isEmpty()||parts.isEmpty()||parts.size()>MAX_PARTS||neighbours.size()>MAX_UNITS||new HashSet<>(neighbours).size()!=neighbours.size()||neighbours.contains(id)||eligibleHostQuarts.size()>96)throw new IllegalArgumentException("unit");
            if(guides.size()>MAX_UNITS||new HashSet<>(guides).size()!=guides.size())throw new IllegalArgumentException("guide graph");for(var g:guides)if(!neighbours.contains(g.neighbour))throw new IllegalArgumentException("guide neighbour");
            for(int i=0;i<eligibleHostQuarts.size();i++){var b=eligibleHostQuarts.get(i);if(!domain.contains(new Point(b.x0,b.y0,b.z0))||!domain.contains(new Point(b.x1,b.y1,b.z1)))throw new IllegalArgumentException("host quart outside domain");
                for(int j=0;j<i;j++)if(intersect(b,eligibleHostQuarts.get(j)).isPresent())throw new IllegalArgumentException("overlapping host quart");}
        }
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
        var neighbours=new ArrayList<Point>();for(String n:u.neighbours){var p=placed.get(n);if(p!=null&&!neighbours.contains(p))neighbours.add(p);}
        var anchors=new ArrayList<Point>(neighbours);if(!anchors.contains(ZERO))anchors.add(ZERO);
        // Equal translations retain the exact original connector seam to a
        // placed neighbour. Prefer the minimax/sum displacement from all
        // connected parents before distance to the canonical origin.
        Comparator<Point> order=Comparator.comparingLong((Point p)->{long max=0;for(var a:neighbours)max=Math.max(max,p.distance(a));return max;})
            .thenComparingLong(p->{long sum=0;for(var a:neighbours)sum+=p.distance(a);return sum;}).thenComparingLong(p->p.distance(ZERO))
            .thenComparingInt(Point::x).thenComparingInt(Point::y).thenComparingInt(Point::z);
        var best=new TreeSet<Point>(order);var bucket=new TreeMap<Integer,Point>();var parentBest=new ArrayList<Point>();for(var ignored:neighbours)parentBest.add(null);
        for(var r:regions){
            if(u.eligibleHostQuarts.isEmpty())offerRegion(r,anchors,neighbours,order,best,parentBest,b);
            else for(int i=0;i<u.eligibleHostQuarts.size();i++){
                b.op();var hit=intersect(r,u.eligibleHostQuarts.get(i));if(hit.isEmpty())continue;var part=hit.get();
                // North has no placed neighbour: one nearest point per real,
                // distinct eligible quart before any repeat fills the quota.
                var p=part.clamp(ZERO);var prev=bucket.get(i);if(prev==null||order.compare(p,prev)<0)bucket.put(i,p);
                offerRegion(part,anchors,neighbours,order,best,parentBest,b);
            }
        }
        var distinct=new TreeSet<Point>(order);distinct.addAll(bucket.values());for(var p:parentBest)if(p!=null)distinct.add(p);
        var out=new LinkedHashSet<Point>();for(var p:distinct){if(out.size()>=MAX_REPRESENTATIVES)break;out.add(p);}
        for(var p:best){if(out.size()>=MAX_REPRESENTATIVES)break;out.add(p);}
        return List.copyOf(out);
    }
    private static void offerRegion(Box r,List<Point> anchors,List<Point> neighbours,Comparator<Point> order,TreeSet<Point> best,List<Point> parentBest,Budget b){
        for(int i=0;i<neighbours.size();i++){b.op();var anchor=neighbours.get(i);var p=r.clamp(anchor);var prior=parentBest.get(i);if(prior==null||p.distance(anchor)<prior.distance(anchor)||p.distance(anchor)==prior.distance(anchor)&&order.compare(p,prior)<0)parentBest.set(i,p);}
        for(var a:anchors){
            b.op();var p=r.clamp(a);offer(best,p);
            for(int axis=0;axis<3;axis++)for(int sign=0;sign<2;sign++){
                b.op();int[] v={p.x,p.y,p.z};v[axis]=sign==0?r.lo(axis):r.hi(axis);offer(best,new Point(v[0],v[1],v[2]));
            }
        }
    }
    private static void offer(TreeSet<Point> out,Point p){out.add(p);if(out.size()>MAX_REPRESENTATIVES)out.pollLast();}
    /** Only relevant forbidden translation boxes are indexed, by signed
     * X tiles. A popped frontier box is split only by a cut proven to contain
     * its chosen integer point. No global materialization of empty 3D slabs.
     * Every surviving frontier box is disjoint from its siblings. A point
     * is offered only after all indexed cuts that could contain it reject
     * containment. Exhaustion of the existing shared budget is UNKNOWN. */
    private static final class ForbiddenIndex {
        private final Map<Integer,List<Box>> byX=new HashMap<>();
        ForbiddenIndex(Unit u,List<Box> obstacles,Budget b){
            var unique=new LinkedHashSet<Box>();
            for(var part:u.parts)for(var obstacle:obstacles){
                b.op();var hit=intersect(u.domain,forbidden(part,obstacle));
                if(hit.isEmpty()||!unique.add(hit.get()))continue;var f=hit.get();
                for(int tile=Math.floorDiv(f.x0,16);tile<=Math.floorDiv(f.x1,16);tile++){
                    b.op();byX.computeIfAbsent(tile,k->new ArrayList<>()).add(f);
                }
            }
        }
        Box containing(Point p,Budget b){
            b.op();var list=byX.get(Math.floorDiv(p.x,16));if(list==null)return null;
            for(var cut:list){b.op();if(cut.contains(p))return cut;}
            return null;
        }
    }
    private record RankedBox(Box box,long max,long sum,long zero){}
    private static final Comparator<RankedBox> FRONTIER_ORDER=Comparator.comparingLong(RankedBox::max)
        .thenComparingLong(RankedBox::sum).thenComparingLong(RankedBox::zero)
        .thenComparingInt(v->v.box.x0).thenComparingInt(v->v.box.y0).thenComparingInt(v->v.box.z0)
        .thenComparingInt(v->v.box.x1).thenComparingInt(v->v.box.y1).thenComparingInt(v->v.box.z1);
    private static RankedBox rank(Box r,List<Point> parents,Budget b){
        long max=0,sum=0;for(var a:parents){b.op();long d=r.clamp(a).distance(a);max=Math.max(max,d);sum+=d;}
        b.op();return new RankedBox(r,max,sum,r.clamp(ZERO).distance(ZERO));
    }
    private static Comparator<Point> nearOrder(List<Point> parents){
        return Comparator.comparingLong((Point p)->{long max=0;for(var a:parents)max=Math.max(max,p.distance(a));return max;})
            .thenComparingLong(p->{long sum=0;for(var a:parents)sum+=p.distance(a);return sum;})
            .thenComparingLong(p->p.distance(ZERO)).thenComparingInt(Point::x).thenComparingInt(Point::y).thenComparingInt(Point::z);
    }
    private static List<Point> lazyRepresentatives(Unit u,ForbiddenIndex index,Map<String,Point> placed,Budget b){
        if(!u.eligibleHostQuarts.isEmpty())throw new IllegalArgumentException("host intersection must use exact quart path");
        var parents=new ArrayList<Point>();for(String n:u.neighbours){var p=placed.get(n);if(p!=null&&!parents.contains(p))parents.add(p);}
        var anchors=new ArrayList<Point>(parents);if(!anchors.contains(ZERO))anchors.add(ZERO);
        var order=nearOrder(parents);
        var pending=new PriorityQueue<RankedBox>(FRONTIER_ORDER);pending.add(rank(u.domain,parents,b));b.regions(1);
        var accepted=new ArrayList<Point>();
        while(!pending.isEmpty()&&accepted.size()<MAX_REPRESENTATIVES){
            b.op();var region=pending.remove().box;Point p=null;
            for(var a:anchors){b.op();var q=region.clamp(a);if(p==null||order.compare(q,p)<0)p=q;}
            if(p==null||!region.contains(p)||!u.domain.contains(p))throw new IllegalStateException("frontier point");
            var cut=index.containing(p,b);
            if(cut==null){
                accepted.add(p);
                if(accepted.size()>=MAX_REPRESENTATIVES)break;
                cut=new Box(p.x,p.y,p.z,p.x,p.y,p.z);
            }
            // subtract() is exact inclusive integer difference. A blocked
            // point removes only its real forbidden cut; an offered point
            // removes only itself. No false-negative carving to save work.
            b.op();for(var next:subtract(region,cut)){
                b.op();pending.add(rank(next,parents,b));b.regions(pending.size());
            }
        }
        accepted.sort(order);return List.copyOf(accepted);
    }
    private record AnchorBox(Box box,long distance){}
    private static final Comparator<AnchorBox> ANCHOR_ORDER=Comparator.comparingLong(AnchorBox::distance)
        .thenComparingInt(v->v.box.x0).thenComparingInt(v->v.box.y0).thenComparingInt(v->v.box.z0)
        .thenComparingInt(v->v.box.x1).thenComparingInt(v->v.box.y1).thenComparingInt(v->v.box.z1);
    private static AnchorBox anchorRank(Box r,Point a,Budget b){b.op();return new AnchorBox(r,r.clamp(a).distance(a));}
    /** Exact nearest feasible point to one preference anchor. Uses the same
     * signed forbidden index and shared operation/frontier limits, returning
     * null only if the queue was actually exhausted. */
    private static Point nearest(Box domain,ForbiddenIndex index,Point anchor,Budget b){
        var pending=new PriorityQueue<AnchorBox>(ANCHOR_ORDER);pending.add(anchorRank(domain,anchor,b));b.regions(1);
        while(!pending.isEmpty()){
            b.op();var region=pending.remove().box;b.op();var p=region.clamp(anchor);
            var cut=index.containing(p,b);if(cut==null)return p;
            b.op();for(var next:subtract(region,cut)){b.op();pending.add(anchorRank(next,anchor,b));b.regions(pending.size());}
        }
        return null;
    }
    /** Positive placement preference only. For unequal placed parents at
     * the same Y, first try the exact joint intersection of their signed
     * forward-gap preferences. The original cavity domain and stock index
     * remain authoritative, and empty preference never rejects a unit. */
    private static Point jointPreference(Unit u,ForbiddenIndex index,Map<String,Point> placed,List<PortGuide> live,Set<Point> direct,Budget b){
        if(live.size()<2||direct.size()<2)return null;
        int[] lo={u.domain.x0,u.domain.y0,u.domain.z0},hi={u.domain.x1,u.domain.y1,u.domain.z1};
        Integer y=null;long x=0,z=0;
        for(var guide:live){
            b.op();var parent=placed.get(guide.neighbour);var gap=guide.axialGap;
            if(y==null)y=parent.y;else if(y!=parent.y)return null;
            var target=new Point(Math.addExact(parent.x,gap.x),parent.y,Math.addExact(parent.z,gap.z));
            x+=target.x;z+=target.z;
            int axis=gap.x!=0?0:2,delta=gap.component(axis),at=target.component(axis);
            if(delta>0)lo[axis]=Math.max(lo[axis],at);else hi[axis]=Math.min(hi[axis],at);
        }
        lo[1]=Math.max(lo[1],y);hi[1]=Math.min(hi[1],y);
        for(int axis=0;axis<3;axis++){b.op();if(lo[axis]>hi[axis])return null;}
        var joint=from(lo,hi);
        var anchor=joint.clamp(new Point(Math.toIntExact(Math.floorDiv(x,live.size())),y,Math.toIntExact(Math.floorDiv(z,live.size()))));
        return nearest(joint,index,anchor,b);
    }
    /** Keep true seam-equal placements preferred. If a known obstacle forces
     * lateral separation, also offer nearest feasible points around the
     * directed source port turn envelope. This is a deterministic heuristic
     * within the original 12 proposals, not a clearance or rejection rule.
     * The same forbidden index is shared with ordinary near-parent proposals. */
    private static List<Point> guidedRepresentatives(Unit u,List<Box> obstacles,Map<String,Point> placed,Budget b){
        var index=new ForbiddenIndex(u,obstacles,b);var direct=new LinkedHashSet<Point>();var gaps=new LinkedHashSet<Point>();var live=new ArrayList<PortGuide>();
        for(var guide:u.guides){b.op();var parent=placed.get(guide.neighbour);if(parent==null)continue;
            live.add(guide);direct.add(parent);var g=guide.axialGap;gaps.add(new Point(Math.addExact(parent.x,g.x),parent.y,Math.addExact(parent.z,g.z)));}
        var anchors=new ArrayList<Point>(direct);
        if(gaps.size()>1){long x=0,y=0,z=0;for(var g:gaps){b.op();x+=g.x;y+=g.y;z+=g.z;}
            anchors.add(new Point(Math.toIntExact(Math.floorDiv(x,gaps.size())),Math.toIntExact(Math.floorDiv(y,gaps.size())),Math.toIntExact(Math.floorDiv(z,gaps.size()))));}
        anchors.addAll(gaps);var out=new LinkedHashSet<Point>();var joint=jointPreference(u,index,placed,live,direct,b);if(joint!=null)out.add(joint);
        for(var a:anchors){b.op();var p=nearest(u.domain,index,a,b);if(p!=null)out.add(p);if(out.size()>=MAX_REPRESENTATIVES)return List.copyOf(out);}
        for(var p:lazyRepresentatives(u,index,placed,b)){b.op();out.add(p);if(out.size()>=MAX_REPRESENTATIVES)break;}
        return List.copyOf(out);
    }
    private static Status visit(List<Unit> units,int i,List<Box> occupied,LinkedHashMap<String,Point> placed,LinkGate gate,Budget b,ContinuationBudget link){
        if(i==units.size())return Objects.requireNonNull(gate.check(Collections.unmodifiableMap(new LinkedHashMap<>(placed)),true,link));
        var u=units.get(i);List<Point> candidates;
        if(u.eligibleHostQuarts.isEmpty())candidates=guidedRepresentatives(u,occupied,placed,b);
        else{var free=cavity(u,occupied,b);if(free.isEmpty())return Status.NO_CANDIDATE;candidates=representatives(u,free,placed,b);}
        for(var p:candidates){
            b.node();if(!u.domain.contains(p))throw new IllegalArgumentException("representative outside domain");
            int n=occupied.size();for(var box:u.parts){b.op();occupied.add(box.translate(p));}
            placed.put(u.id,p);var partial=Objects.requireNonNull(gate.check(Collections.unmodifiableMap(new LinkedHashMap<>(placed)),false,link));
            Status status=partial==Status.PROPOSED?visit(units,i+1,occupied,placed,gate,b,link):partial;
            if(status==Status.PROPOSED)return status;
            placed.remove(u.id);occupied.subList(n,occupied.size()).clear();if(status==Status.UNKNOWN)return status;
        }
        return Status.NO_CANDIDATE;
    }
    static Outcome plan(List<Unit> units,List<Box> stock,LinkGate gate){return plan(units,stock,gate,0,0);}
    /** Only an exact prior source cavity precheck may seed the same body
     * budget; old callers retain zero initial work and the exact old path. */
    static Outcome plan(List<Unit> units,List<Box> stock,LinkGate gate,long initialOps,int initialPeak){
        var b=new Budget();var link=new ContinuationBudget();var placed=new LinkedHashMap<String,Point>();
        try{
            if(initialOps<0||initialOps>MAX_OPERATIONS||initialPeak<0||initialPeak>MAX_REGIONS)return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);b.ops=initialOps;b.peak=initialPeak;Objects.requireNonNull(gate);if(units.isEmpty()||units.size()>MAX_UNITS||stock.size()>MAX_STOCK||units.stream().mapToInt(u->u.parts.size()).sum()>MAX_PARTS)return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);
            var ids=new HashMap<String,Unit>();for(var u:units)if(ids.putIfAbsent(u.id,u)!=null)return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);
            for(var u:units)for(String n:u.neighbours)if(!ids.containsKey(n)||!ids.get(n).neighbours.contains(u.id))return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);
            var reached=new HashSet<String>();var todo=new ArrayDeque<String>();todo.add(units.get(0).id);while(!todo.isEmpty()){String n=todo.removeFirst();if(reached.add(n))todo.addAll(ids.get(n).neighbours);}if(reached.size()!=units.size())return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);
            for(var u:units){if(!ids.keySet().containsAll(u.neighbours))return new Outcome(Status.UNKNOWN,Map.of(),0,0,0,0,0,0);for(int i=0;i<u.parts.size();i++)for(int j=i+1;j<u.parts.size();j++){b.op();if(intersect(u.parts.get(i),u.parts.get(j)).isPresent())return new Outcome(Status.UNKNOWN,Map.of(),b.ops,b.nodes,b.peak,link.operations(),link.nodes(),link.cells());}}
            var status=visit(List.copyOf(units),0,new ArrayList<>(stock),placed,gate,b,link);
            return new Outcome(status,status==Status.PROPOSED?placed:Map.of(),b.ops,b.nodes,b.peak,link.operations(),link.nodes(),link.cells());
        }catch(RuntimeException unavailable){return new Outcome(Status.UNKNOWN,Map.of(),b.ops,b.nodes,b.peak,link.operations(),link.nodes(),link.cells());}
    }
}
