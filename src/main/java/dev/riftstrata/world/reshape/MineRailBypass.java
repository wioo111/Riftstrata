package dev.riftstrata.world.reshape;

import java.util.*;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;
import static dev.riftstrata.world.reshape.MineGradeLayout.*;

/** Optional alternative rail link from an already accessible authored room.
 * Scope is exact source cells only: closed old tube and real open endpoints.
 * No arbitrary excavation, no new room, no dynamic source mask. */
final class MineRailBypass {
    static final int MAX_PORT=3, MAX_SOURCE=291;
    private static final int[][] DIR={{1,0},{-1,0},{0,1},{0,-1}};
    private static Point p(int x,int y,int z){return new Point(x,y,z);}
    private static Point shift(Point a,int d){return p(a.x()+DIR[d][0],a.y(),a.z()+DIR[d][1]);}
    private static Point lane(Point a,int d,int s,int y){return p(a.x()-DIR[d][1]*s,a.y()+y,a.z()+DIR[d][0]*s);}
    private static Set<Point> plane(Point a,int d){var out=new LinkedHashSet<Point>();for(int s=-1;s<=1;s++)for(int y=0;y<=2;y++)out.add(lane(a,d,s,y));return out;}
    private static Set<Point> ring(Point a,int d){var out=new LinkedHashSet<Point>();for(int s=-1;s<=1;s++)for(int y:new int[]{-1,3})out.add(lane(a,d,s,y));for(int s:new int[]{-2,2})for(int y=0;y<=2;y++)out.add(lane(a,d,s,y));return out;}
    static Port rootPort(int variant){return switch(variant){
        case 1->new Port(Group.ROOT,p(20,1,-25),0); // lower accessible lift hall
        case 2->new Port(Group.ROOT,p(40,17,-20),2); // west rail platform lane
        case 3->new Port(Group.ROOT,p(60,17,-20),2); // east rail platform lane
        default->throw new IllegalArgumentException("rail bypass port");};}
    static String variantAsset(String id,String asset,int variant){
        if(variant==0)return asset;if(variant<1||variant>MAX_PORT)throw new IllegalArgumentException("rail bypass port");
        if(id.equals("rail_gallery"))return "riftstrata:reshape/mine/grade/rail_gallery_sealed";
        if(variant==1&&id.equals("north_lift_head"))return "riftstrata:reshape/mine/grade/north_lift_head_rail_bypass";
        if(variant>=2&&id.equals("northeast_rail_platform"))return "riftstrata:reshape/mine/grade/northeast_rail_platform_rail_bypass_"+(variant==2?40:60);
        return asset;
    }
    record Tube(Set<Point> air,Set<Point> full,Set<Point> fixtures){
        Tube{air=Collections.unmodifiableSet(new LinkedHashSet<>(air));full=Collections.unmodifiableSet(new LinkedHashSet<>(full));fixtures=Collections.unmodifiableSet(new LinkedHashSet<>(fixtures));}
    }
    private static Tube tube(){var air=new LinkedHashSet<Point>();var full=new LinkedHashSet<Point>();var fixture=new LinkedHashSet<Point>();
        var light=p(49,19,-15);for(int i=0;i<11;i++){var at=p(50,17,-9-i);for(var cell:plane(at,2)){if(i==0||i==10)full.add(cell);else if(cell.equals(light))fixture.add(cell);else air.add(cell);}full.addAll(ring(at,2));}
        if(air.size()!=80||full.size()!=150||fixture.size()!=1)throw new IllegalStateException("rail tube roster");return new Tube(air,full,fixture);}
    private static final Tube CLOSED=tube();
    static Tube closedTube(){return CLOSED;}
    // Exact bottom backing under the 3-wide authored floor, plus the two
    // wall columns whose lowest authored cell is the original ring.
    static boolean closedTubeFoot(Point p){return p.z()>=-19&&p.z()<=-9&&((p.x()>=49&&p.x()<=51&&p.y()==15)||((p.x()==48||p.x()==52)&&p.y()==16));}
    static List<Point> closedTubeBacking(){var out=new ArrayList<Point>(33);for(int z=-19;z<=-9;z++)for(int x=49;x<=51;x++)out.add(p(x,15,z));return List.copyOf(out);}
    static Set<Point> endpointRing(Point feet,int normal){return Collections.unmodifiableSet(ring(feet,normal));}
    static List<Point> endpointAir(Point feet,int normal,boolean root){var out=new ArrayList<Point>(18);out.addAll(plane(feet,normal));out.addAll(plane(shift(feet,root?normal^1:normal),normal));return List.copyOf(out);}
    record Proof(Set<Point> air,Set<Point> full,Set<Point> fixtures,Set<Point> dryAir,Map<Point,MineConnectorPlanner.Kind> route){
        Proof{air=Collections.unmodifiableSet(new LinkedHashSet<>(air));full=Collections.unmodifiableSet(new LinkedHashSet<>(full));fixtures=Collections.unmodifiableSet(new LinkedHashSet<>(fixtures));dryAir=Collections.unmodifiableSet(new LinkedHashSet<>(dryAir));route=Collections.unmodifiableMap(new LinkedHashMap<>(route));}
    }
    static Optional<Proof> proof(int variant,Point from,int sn,Point to,int en,MineConnectorPlanner.Route selected){
        var port=rootPort(variant);if(!port.feet().equals(from)||port.normal()!=sn)return Optional.empty();
        var air=new LinkedHashSet<>(CLOSED.air());var full=new LinkedHashSet<>(CLOSED.full());var dry=new LinkedHashSet<Point>();
        for(var at:endpointAir(from,sn,true))if(!dry.add(at)||!air.add(at))return Optional.empty();
        for(var at:endpointAir(to,en,false))if(!dry.add(at)||!air.add(at))return Optional.empty();
        for(var at:ring(from,sn))if(!full.add(at))return Optional.empty();for(var at:ring(to,en))if(!full.add(at))return Optional.empty();
        if(!Collections.disjoint(air,full)||!Collections.disjoint(air,CLOSED.fixtures())||!Collections.disjoint(full,CLOSED.fixtures())||dry.size()!=36||air.size()+full.size()+CLOSED.fixtures().size()!=MAX_SOURCE)return Optional.empty();
        var route=new LinkedHashMap<Point,MineConnectorPlanner.Kind>();for(var row:selected.cells()){var p=row.pos();if(air.contains(p)||full.contains(p)||CLOSED.fixtures().contains(p)||route.putIfAbsent(p,row.kind())!=null)return Optional.empty();}
        return Optional.of(new Proof(air,full,CLOSED.fixtures(),dry,route));
    }
}
