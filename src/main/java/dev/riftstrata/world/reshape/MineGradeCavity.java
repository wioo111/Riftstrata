package dev.riftstrata.world.reshape;

import java.util.*;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;

/** Pure exact cavity primitive for the fixed V3 schema. Original effort
 * caps are shared by every orientation, host and body candidate. This does
 * not establish native admission or globally exhaustive body feasibility. */
final class MineGradeCavity {
    static final class Work {
        private long operations;private int nodes,peak;
        void op(){if(++operations>MAX_OPERATIONS)throw new Limit();}
        void node(){if(++nodes>MAX_NODES)throw new Limit();}
        void frontier(int n){peak=Math.max(peak,n);if(n>MAX_REGIONS)throw new Limit();}
        long operations(){return operations;}int nodes(){return nodes;}int peak(){return peak;}
    }
    static final class Limit extends RuntimeException {}
    private final Box domain;private final List<Box> eligible;private final Map<Integer,List<Box>> cuts=new HashMap<>();
    private final Work work;
    private static boolean inside(Box a,Box b){return a.contains(new Point(b.x0(),b.y0(),b.z0()))&&a.contains(new Point(b.x1(),b.y1(),b.z1()));}
    MineGradeCavity(List<Box> parts,List<Box> stock,Box domain,List<Box> eligible,Work work){
        if(parts.isEmpty()||parts.size()>MAX_PARTS||stock.size()>MAX_STOCK+25||eligible.size()>96)throw new IllegalArgumentException("fixed schema");
        this.domain=domain;this.eligible=List.copyOf(eligible);this.work=work;
        for(int i=0;i<eligible.size();i++){
            work.op();if(!inside(domain,eligible.get(i)))throw new IllegalArgumentException("eligible");
            for(int j=0;j<i;j++){work.op();if(intersect(eligible.get(i),eligible.get(j)).isPresent())throw new IllegalArgumentException("overlap");}
        }
        var unique=new LinkedHashSet<Box>();
        for(var part:parts)for(var obstacle:stock){
            work.op();var hit=intersect(domain,forbidden(part,obstacle));if(hit.isEmpty()||!unique.add(hit.get()))continue;
            var box=hit.get();for(int x=Math.floorDiv(box.x0(),16);x<=Math.floorDiv(box.x1(),16);x++){work.op();cuts.computeIfAbsent(x,k->new ArrayList<>()).add(box);}
        }
    }
    private Box containing(Point p){work.op();var list=cuts.get(Math.floorDiv(p.x(),16));if(list!=null)for(var cut:list){work.op();if(cut.contains(p))return cut;}return null;}
    private record Candidate(Box box,long distance){}
    private static final Comparator<Candidate> ORDER=Comparator.comparingLong(Candidate::distance).thenComparingInt(a->a.box().x0()).thenComparingInt(a->a.box().y0()).thenComparingInt(a->a.box().z0()).thenComparingInt(a->a.box().x1()).thenComparingInt(a->a.box().y1()).thenComparingInt(a->a.box().z1());
    private Candidate rank(Box b,Point desired){work.op();return new Candidate(b,b.clamp(desired).distance(desired));}
    /** Exact nearest integer translation, optionally restricted to already
     * confirmed host quarts. An empty result requires actual queue exhaustion;
     * a cap exception must be propagated as UNKNOWN. */
    Optional<Point> nearest(Point desired,Set<Point> excluded,boolean hostRestricted){
        return nearestWithin(desired,excluded,hostRestricted?eligible:List.of(domain));
    }
    Optional<Point> nearestWithin(Point desired,Set<Point> excluded,List<Box> regions){
        var pending=new PriorityQueue<Candidate>(ORDER);
        for(var box:regions){work.op();if(!inside(domain,box))throw new IllegalArgumentException("preference outside domain");pending.add(rank(box,desired));work.frontier(pending.size());}
        while(!pending.isEmpty()){
            work.op();var region=pending.remove().box();var p=region.clamp(desired);var cut=containing(p);
            if(cut==null){work.op();if(!excluded.contains(p))return Optional.of(p);cut=new Box(p.x(),p.y(),p.z(),p.x(),p.y(),p.z());}
            for(var child:subtract(region,cut)){work.op();pending.add(rank(child,desired));work.frontier(pending.size());}
        }
        return Optional.empty();
    }
    /** Root preference leaves room beyond the authored rear departure and
     * keeps the grade low for the fully underground source network. This is
     * only an anchor, and ordinary center/other quarts remain candidates. */
    static Point rootAnchor(Box domain,int rearNormal){
        var z=domain.clamp(new Point(0,domain.y0(),0));
        return switch(rearNormal){case 0->new Point(domain.x0(),z.y(),z.z());case 1->new Point(domain.x1(),z.y(),z.z());case 2->new Point(z.x(),z.y(),domain.z0());case 3->new Point(z.x(),z.y(),domain.z1());default->throw new IllegalArgumentException("normal");};
    }
    /** Generic degree-independent preference points from actual connected
     * parent port alignment. Source section gap, not witness offsets. */
    static List<Point> anchors(List<Point> direct,List<Point> outward,int gradeStep,Work w){
        if(direct.isEmpty()||direct.size()!=outward.size()||direct.size()>4||gradeStep<1||gradeStep>28)throw new IllegalArgumentException("guide");
        var out=new LinkedHashSet<Point>();long x=0,y=0,z=0;
        for(var a:direct){w.op();out.add(a);x+=a.x();y+=a.y();z+=a.z();}
        if(direct.size()>1)out.add(new Point(Math.toIntExact(Math.floorDiv(x,direct.size())),Math.toIntExact(Math.floorDiv(y,direct.size())),Math.toIntExact(Math.floorDiv(z,direct.size()))));
        int gap=MineConnectorPlanner.turnGapPreference();
        for(int k=1;k<=6;k++)for(int i=0;i<direct.size();i++){
            w.op();var a=direct.get(i);var d=outward.get(i);if(d.y()!=0||Math.abs((long)d.x())+Math.abs((long)d.z())!=1)throw new IllegalArgumentException("normal");
            var g=new Point(Math.addExact(a.x(),Math.multiplyExact(d.x(),k*gap)),a.y(),Math.addExact(a.z(),Math.multiplyExact(d.z(),k*gap)));
            out.add(g);if(k<=2){out.add(new Point(g.x(),Math.subtractExact(g.y(),gradeStep),g.z()));out.add(new Point(g.x(),Math.addExact(g.y(),gradeStep),g.z()));}
        }
        return List.copyOf(out);
    }
}
