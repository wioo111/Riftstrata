package dev.riftstrata.world.reshape;

import java.util.*;
import java.util.function.Predicate;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;

/** Positive-only grade-aware source connector preferences. The exact existing
 * typed section/cells contract and shared budget remain the authority. */
final class MineGradeConnector {
    private static final int[][] DIR={{1,0},{-1,0},{0,1},{0,-1}};
    private static int dot(int d,int x,int z){return Math.addExact(Math.multiplyExact(DIR[d][0],x),Math.multiplyExact(DIR[d][1],z));}
    private static int lateral(int d,int x,int z){return Math.addExact(Math.multiplyExact(-DIR[d][1],x),Math.multiplyExact(DIR[d][0],z));}
    private static int side(int n,int sign){for(int d=0;d<4;d++)if(DIR[d][0]==-DIR[n][1]*sign&&DIR[d][1]==DIR[n][0]*sign)return d;throw new IllegalArgumentException("side");}
    private record Leg(int dir,int steps){}
    private static Optional<MineConnectorPlanner.Route> tryShape(Point a,Point target,int sn,int en,List<Leg> legs,Box legal,Predicate<Point> blocked,ContinuationBudget b,Predicate<MineConnectorPlanner.Route> dry,MineConnectorPlanner.SectionMemo proof){
        int dy=Math.subtractExact(target.y(),a.y());var directions=new ArrayList<Integer>();
        for(var leg:legs){b.op();if(leg.steps()<1)return Optional.empty();for(int n=0;n<leg.steps();n++){b.op();directions.add(leg.dir());if(directions.size()>MineConnectorPlanner.MAX_PATH)return Optional.empty();}}
        var slopeSlots=new ArrayList<Integer>();
        for(int i=1;i<directions.size()-1;i++){b.op();if(directions.get(i).equals(directions.get(i-1))&&directions.get(i).equals(directions.get(i+1)))slopeSlots.add(i);}
        int rise=Math.abs(dy);if(rise>slopeSlots.size())return Optional.empty();
        int last=slopeSlots.size()-rise;
        // Only three preferred grade placements. End flats and all turning
        // steps remain level. All added work consumes the same shared quota.
        var offsets=new LinkedHashSet<Integer>();offsets.add(sn==en?0:last);if(rise!=0){offsets.add(sn==en?last:0);offsets.add(last/2);}
        for(int off:offsets){
            b.op();var chosen=new HashSet<Integer>();for(int i=off;i<off+rise;i++){b.op();chosen.add(slopeSlots.get(i));}
            var feet=new ArrayList<Point>();var at=a;feet.add(at);b.node();
            for(int i=0;i<directions.size();i++){b.op();b.node();int d=directions.get(i);at=new Point(Math.addExact(at.x(),DIR[d][0]),Math.addExact(at.y(),chosen.contains(i)?Integer.signum(dy):0),Math.addExact(at.z(),DIR[d][1]));feet.add(at);}
            if(!at.equals(target))throw new IllegalStateException("grade endpoint");
            var result=MineConnectorPlanner.cells(feet,sn,en,legal,blocked,b,proof);if(result.isPresent()&&dry.test(result.get()))return result;
        }
        return Optional.empty();
    }
    static MineConnectorPlanner.Result positive(Point a,Point target,int sn,int en,Box legal,Predicate<Point> blocked,ContinuationBudget b){
        return positive(a,target,sn,en,legal,blocked,b,route->true);
    }
    static MineConnectorPlanner.Result positive(Point a,Point target,int sn,int en,Box legal,Predicate<Point> blocked,ContinuationBudget b,Predicate<MineConnectorPlanner.Route> dry){
        try {
            b.op();if(sn<0||sn>3||en<0||en>3||a.equals(target)||!legal.contains(a)||!legal.contains(target))return new MineConnectorPlanner.Result(Status.NO_CANDIDATE,null);
            // The caller supplies one frozen occupancy predicate for this positive
            // attempt. Never retain these proofs past a candidate's route result.
            var proof=new MineConnectorPlanner.SectionMemo(legal,blocked,b);
            int x=Math.subtractExact(target.x(),a.x()),z=Math.subtractExact(target.z(),a.z());
            if(sn==en){
                int f=dot(sn,x,z),s=lateral(sn,x,z);
                if(f>0&&(long)f+Math.abs((long)s)<=MineConnectorPlanner.MAX_PATH){
                    if(s==0){var r=tryShape(a,target,sn,en,List.of(new Leg(sn,f)),legal,blocked,b,dry,proof);if(r.isPresent())return new MineConnectorPlanner.Result(Status.PROPOSED,r.get());}
                    else if(f>=2){
                        var bends=new LinkedHashSet<Integer>();int mid=f/2,gap=MineConnectorPlanner.turnGapPreference();
                        // Derive all preferences from the original turn section;
                        // no case/coordinate-specific offsets.
                        for(int k:new int[]{mid,mid+1,mid-1,gap,f-gap,1,f-1})if(k>0&&k<f)bends.add(k);
                        for(int k:bends){b.op();var r=tryShape(a,target,sn,en,List.of(new Leg(sn,k),new Leg(side(sn,Integer.signum(s)),Math.abs(s)),new Leg(en,f-k)),legal,blocked,b,dry,proof);if(r.isPresent())return new MineConnectorPlanner.Result(Status.PROPOSED,r.get());}
                    }
                }
            }else if(sn!=(en^1)){
                int f=dot(sn,x,z),g=dot(en,x,z);
                if(f>0&&g>0&&(long)f+g<=MineConnectorPlanner.MAX_PATH){
                    // When the first axial leg is shorter than the turn
                    // envelope, try a bounded overshoot/return along it.
                    // The original L is retained as a later alternative.
                    if(f<MineConnectorPlanner.turnGapPreference()&&g>=2){
                        int mid=(g+1)/2,guard=(MineConnectorPlanner.turnGapPreference()-1)/2;
                        for(int over=1;over<=guard;over++)for(int k:new int[]{mid,mid+1,mid-1}){
                            b.op();if(k<1||k>=g)continue;
                            var r=tryShape(a,target,sn,en,List.of(new Leg(sn,f+over),new Leg(en,k),new Leg(sn^1,over),new Leg(en,g-k)),legal,blocked,b,dry,proof);
                            if(r.isPresent())return new MineConnectorPlanner.Result(Status.PROPOSED,r.get());
                        }
                    }
                    var r=tryShape(a,target,sn,en,List.of(new Leg(sn,f),new Leg(en,g)),legal,blocked,b,dry,proof);if(r.isPresent())return new MineConnectorPlanner.Result(Status.PROPOSED,r.get());
                }
            }
            // A bounded positive preference never decides general absence.
            return new MineConnectorPlanner.Result(Status.NO_CANDIDATE,null);
        }catch(RuntimeException exhausted){return new MineConnectorPlanner.Result(Status.UNKNOWN,null);}
    }
    static MineConnectorPlanner.Result plan(Point a,Point target,int sn,int en,Box legal,Predicate<Point> blocked,ContinuationBudget b){
        var preferred=positive(a,target,sn,en,legal,blocked,b);
        return preferred.status()==Status.NO_CANDIDATE?MineConnectorPlanner.plan(a,target,sn,en,legal,blocked,b):preferred;
    }
}
