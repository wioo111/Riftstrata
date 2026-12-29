package dev.riftstrata.world.reshape;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;

/** New grade-only authored alternate. A native natural pocket is deliberately
 * absent from the template; both fixed dry routes and the independent roof
 * load path are mandatory source geometry. No native reads or per-clip choice. */
final class MineShaftConservation {
    static final String SUFFIX="_conserve_v1";
    private MineShaftConservation(){}
    private static final BlockState AIR=Blocks.AIR.defaultBlockState(),BRICK=Blocks.DEEPSLATE_BRICKS.defaultBlockState(),FLOOR=Blocks.DEEPSLATE_TILES.defaultBlockState();
    record Profile(Map<BlockPos,BlockState> rows,Set<BlockPos> omitted,Set<BlockPos> spans,Set<BlockPos> footings,Set<BlockPos> anchors,List<List<Point>> paths){
        Profile{rows=Map.copyOf(rows);omitted=Set.copyOf(omitted);spans=Set.copyOf(spans);footings=Set.copyOf(footings);anchors=Set.copyOf(anchors);paths=paths.stream().map(List::copyOf).toList();}
    }
    record Selected(MineGradeLayout.Part part,Profile profile,Box box){
        Selected(MineGradeLayout.Part part,Profile profile){this(part,profile,part.box());}
        BlockPos at(BlockPos local){var q=part.actual(new Point(local.getX(),local.getY(),local.getZ()));return new BlockPos(q.x(),q.y(),q.z());}
        BlockPos local(BlockPos p){var q=MineGradeLayout.rotate(MineGradeLayout.sub(new Point(p.getX(),p.getY(),p.getZ()),part.origin()),MineModularLayout.inverse(part.turn()));return new BlockPos(q.x(),q.y(),q.z());}
        boolean authored(BlockPos p){return p.getX()>=box.x0()&&p.getX()<=box.x1()&&p.getY()>=box.y0()&&p.getY()<=box.y1()&&p.getZ()>=box.z0()&&p.getZ()<=box.z1()&&profile.rows().containsKey(local(p));}
        /** Only the immutable exterior side/roof masonry skin. Interior decks,
         * open doors, structural mask roofs, lower pier/header band y0..4
         * and all native base feet stay dry. */
        boolean outerBrick(BlockPos p,BlockState expected){
            if(!BRICK.equals(expected)||p.getX()<box.x0()||p.getX()>box.x1()||p.getY()<box.y0()||p.getY()>box.y1()||p.getZ()<box.z0()||p.getZ()>box.z1())return false;
            var q=local(p);int x=q.getX(),y=q.getY(),z=q.getZ(),h=part.size().y();
            if(y<=4||x!=0&&x!=6&&z!=0&&z!=6&&y!=h-1||!BRICK.equals(profile.rows().get(q)))return false;
            if(profile.omitted().contains(q)||profile.spans().contains(q)||profile.footings().contains(q)||profile.anchors().contains(q))return false;
            boolean east=part.asset().equals(asset(h,true,true)),lower=east?x==6&&z>=2&&z<=4:z==6&&x>=2&&x<=4;
            return !(lower&&y<=3||z==0&&x>=2&&x<=4&&y>=h-5&&y<=h-2);
        }
    }
    record Proof(List<Selected> shafts,Set<BlockPos> omitted,Set<BlockPos> spans,Set<BlockPos> footings,Set<BlockPos> anchors){
        Proof{shafts=List.copyOf(shafts);omitted=Set.copyOf(omitted);spans=Set.copyOf(spans);footings=Set.copyOf(footings);anchors=Set.copyOf(anchors);}
        boolean authored(BlockPos at){for(var shaft:shafts)if(shaft.authored(at))return true;return false;}
        /** Exact pure native source water may yield to this one dry full shell
         * role. No other block or fluid, no omitted pocket or support, and no
         * path cell gets this permission. Caller must still own the fresh row. */
        boolean sourceWaterOuterBrick(BlockPos at,BlockState expected,BlockState observed){
            if(!observed.equals(Blocks.WATER.defaultBlockState())||!observed.getFluidState().is(net.minecraft.world.level.material.Fluids.WATER)||!observed.getFluidState().isSource()
                ||!BRICK.equals(expected)||expected.hasBlockEntity()||expected.hasProperty(BlockStateProperties.WATERLOGGED)||!expected.getFluidState().isEmpty()
                ||!expected.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,at))return false;
            for(var shaft:shafts)if(shaft.outerBrick(at,expected))return true;return false;
        }
    }
    private static BlockPos az(boolean south,int a,int b,int y){return south?new BlockPos(b,y,a):new BlockPos(a,y,b);}
    static String asset(int height,boolean east,boolean conserve){return MineGradeLayout.GRADE+"shaft_"+height+"_"+(east?"east":"south")+(conserve?SUFFIX:"");}
    private static BlockState ladder(int x){return Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING,x==1?Direction.EAST:Direction.WEST).setValue(BlockStateProperties.WATERLOGGED,false);}
    private static BlockState fence(int x){return Blocks.SPRUCE_FENCE.defaultBlockState().setValue(BlockStateProperties.NORTH,false).setValue(BlockStateProperties.EAST,x==5).setValue(BlockStateProperties.SOUTH,false).setValue(BlockStateProperties.WEST,x==1).setValue(BlockStateProperties.WATERLOGGED,false);}
    private static Point p(int x,int y,int z){return new Point(x,y,z);}
    private static List<Point> route(int h,boolean east,int lane){
        int top=h-4;var out=new ArrayList<Point>();
        // Two fixed source paths; no native probing or obstacle search.
        if(!east){int x=lane==0?1:5,m=lane==0?2:4;out.add(p(3,1,6));out.add(p(m,1,6));out.add(p(m,1,5));for(int y=1;y<=top;y++)out.add(p(x,y,5));out.add(p(m,top,5));out.add(p(3,top,5));for(int z=4;z>=0;z--)out.add(p(3,top,z));}
        else{int z=lane==0?1:5,step=lane==0?-1:1;out.add(p(6,1,3));out.add(p(5,1,3));out.add(p(5,1,3+step));for(int y=1;y<=top;y++)out.add(p(5,y,z));out.add(p(4,top,z));out.add(p(3,top,z));for(int k=z-1;k>=0;k--)out.add(p(3,top,k));}
        return List.copyOf(out);
    }
    /** Exact canonical source identity; old templates are not generated here.
     * Four finite profiles share immutable block-state rows across layouts. */
    private static Profile build(int height,boolean east){
        if(height!=18&&height!=28)throw new IllegalArgumentException("shaft height");boolean south=!east;int front=south?4:3,top=height-4;
        var levels=height==18?Set.of(5,9,13):Set.of(6,12,18,23);var rows=new HashMap<BlockPos,BlockState>();var omitted=new HashSet<BlockPos>();var spans=new HashSet<BlockPos>();var footing=new HashSet<BlockPos>();var anchors=new HashSet<BlockPos>();
        for(int x=0;x<7;x++)for(int y=0;y<height;y++)for(int z=0;z<7;z++){
            var q=new BlockPos(x,y,z);var s=x==0||x==6||z==0||z==6||y==height-1?BRICK:y==0||levels.contains(y)?FLOOR:AIR;
            boolean low=east?x==6&&z>=2&&z<=4:z==6&&x>=2&&x<=4;
            if(z==0&&x>=2&&x<=4&&y>=top&&y<=top+2||low&&y>=1&&y<=3)s=AIR;
            if(z==0&&x>=2&&x<=4&&y==top-1||low&&y==0)s=FLOOR;
            rows.put(q,s);
        }
        for(int a=0;a<front;a++)for(int b=0;b<7;b++)for(int y=0;y<4;y++)if(a!=0||b!=0&&b!=6){var q=az(south,a,b,y);omitted.add(q);rows.remove(q);}
        for(int b:new int[]{0,6}){anchors.add(az(south,0,b,0));for(int y=0;y<=4;y++)rows.put(az(south,0,b,y),BRICK);}
        for(int a=0;a<=front;a++)for(int b=0;b<7;b++)rows.put(az(south,a,b,4),BRICK);
        for(int b=0;b<7;b++)for(int y=0;y<=4;y++)rows.put(az(south,front,b,y),BRICK);
        for(int b:new int[]{1,3,5}){rows.put(az(south,front,b,2),Blocks.GLASS.defaultBlockState());for(int y:new int[]{1,3})rows.put(az(south,front,b,y),Blocks.WAXED_EXPOSED_CUT_COPPER.defaultBlockState());}
        for(int b:new int[]{0,2,4,6})anchors.add(az(south,front,b,0));
        for(int a=0;a<front;a++)for(int b=0;b<7;b++)if(a!=0||b!=0&&b!=6)spans.add(az(south,a,b,4));
        for(int[] lane:south?new int[][]{{1,5},{5,5}}:new int[][]{{5,1},{5,5}}){int x=lane[0],z=lane[1];for(int y=1;y<height-2;y++)rows.put(new BlockPos(x,y,z),ladder(x));for(int y:levels)rows.put(new BlockPos(x,y+1,z==5?z-1:z+1),fence(x));}
        for(int x=0;x<7;x++)for(int z=0;z<7;z++){var f=new BlockPos(x,0,z);if(!omitted.contains(f))footing.add(f);}
        if(omitted.size()!=(south?104:76)||spans.size()!=(south?26:19)||rows.size()+omitted.size()!=49*height||anchors.size()!=6||!footing.containsAll(anchors)||!Collections.disjoint(rows.keySet(),omitted))throw new IllegalStateException("shaft source proof");
        // Every omitted column's actual lowest full source row is a bounded
        // beam. All others retain original per-column native footing.
        for(int x=0;x<7;x++)for(int z=0;z<7;z++){int low=spans.contains(new BlockPos(x,4,z))?4:0;for(int y=0;y<low;y++)if(!omitted.contains(new BlockPos(x,y,z)))throw new IllegalStateException("shaft mask");var base=rows.get(new BlockPos(x,low,z));if(low==4?!BRICK.equals(base):!BRICK.equals(base)&&!FLOOR.equals(base))throw new IllegalStateException("shaft base");}
        // Both full paths to two separate native pier roots. The expected
        // masonry rows are all exact typed source; no skipped unsupported roof.
        for(int a=0;a<front;a++)for(int b=0;b<7;b++){int rear=b<=3?0:6,near=0;for(int k:new int[]{0,2,4,6})if(Math.abs(k-b)<Math.abs(near-b))near=k;
            for(int k=0;k<=front;k++)if(!BRICK.equals(rows.get(az(south,k,b,4))))throw new IllegalStateException("shaft beam");
            for(int k=Math.min(b,rear);k<=Math.max(b,rear);k++)if(!BRICK.equals(rows.get(az(south,0,k,4))))throw new IllegalStateException("shaft rear header");
            for(int k=Math.min(b,near);k<=Math.max(b,near);k++)if(!BRICK.equals(rows.get(az(south,front,k,4))))throw new IllegalStateException("shaft front header");
            for(int y=0;y<=4;y++)if(!BRICK.equals(rows.get(az(south,0,rear,y)))||!BRICK.equals(rows.get(az(south,front,near,y))))throw new IllegalStateException("shaft rooted columns");}
        for(var q:omitted)for(var side:Direction.values()){var next=rows.get(q.relative(side));if(next!=null&&(next.isAir()||next.is(Blocks.LADDER)))throw new IllegalStateException("unsealed conservation");}
        var paths=List.of(route(height,east,0),route(height,east,1));
        for(var path:paths)for(var v:path){var q=new BlockPos(v.x(),v.y(),v.z());var foot=rows.get(q);var head=rows.get(q.above());if(foot==null||head==null||!(foot.isAir()||foot.is(Blocks.LADDER))||!(head.isAir()||head.is(Blocks.LADDER)))throw new IllegalStateException("shaft path");if(foot.is(Blocks.LADDER)){var back=rows.get(q.relative(foot.getValue(LadderBlock.FACING).getOpposite()));if(!BRICK.equals(back))throw new IllegalStateException("shaft ladder support");}else{var below=rows.get(q.below());if(!FLOOR.equals(below)&&!BRICK.equals(below))throw new IllegalStateException("shaft path floor");}}
        return new Profile(rows,omitted,spans,footing,anchors,paths);
    }
    // Exactly four possible keys, immutable values. No world/position cache;
    // construction failure remains an ordinary rejected grade candidate.
    private static final java.util.concurrent.ConcurrentHashMap<Integer,Profile> CATALOG=new java.util.concurrent.ConcurrentHashMap<>(4);
    static Profile profile(int h,boolean east){if(h!=18&&h!=28)throw new IllegalArgumentException("shaft height");return CATALOG.computeIfAbsent(2*h+(east?1:0),ignored->build(h,east));}
    static Proof proof(List<MineGradeLayout.Part> parts){
        var selected=new ArrayList<Selected>(2);var mask=new HashSet<BlockPos>();var beams=new HashSet<BlockPos>();var feet=new HashSet<BlockPos>();var anchors=new HashSet<BlockPos>();
        for(var part:parts)if(part.role().equals("grade_upper")||part.role().equals("grade_lower")){
            int h=part.size().y();boolean east=part.asset().equals(asset(h,true,true));if(!east&&!part.asset().equals(asset(h,false,true))||part.size().x()!=7||part.size().z()!=7||!part.canonical().equals(new Point(0,0,0)))throw new IllegalArgumentException("shaft asset");
            var s=new Selected(part,profile(h,east));selected.add(s);
            for(var p:s.profile().omitted())if(!mask.add(s.at(p)))throw new IllegalArgumentException("shaft mask overlap");
            for(var p:s.profile().spans())if(!beams.add(s.at(p)))throw new IllegalArgumentException("shaft span overlap");
            for(var p:s.profile().footings())if(!feet.add(s.at(p)))throw new IllegalArgumentException("shaft footing overlap");
            for(var p:s.profile().anchors())if(!anchors.add(s.at(p)))throw new IllegalArgumentException("shaft anchor overlap");
        }
        if(selected.size()!=2||anchors.size()!=12||!Collections.disjoint(mask,beams)||!Collections.disjoint(mask,feet)||!Collections.disjoint(beams,feet))throw new IllegalArgumentException("shaft declaration");
        return new Proof(selected,mask,beams,feet,anchors);
    }
    static List<Point> path(int h,boolean east){var out=new ArrayList<>(profile(h,east).paths().get(0));Collections.reverse(out);return List.copyOf(out);}
}
