package dev.riftstrata.world.reshape;

import java.util.Set;
import java.util.function.Function;
import java.util.function.LongConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Narrow authored exterior closure only. No terrain access, no write, no
 * new footprint. Existing caller proves exact source identity/owner and
 * observed dry support. No allowance for AIR, stairs or other fluids. */
final class MineRaisedClosure {
    private static final BlockState BRICK=Blocks.DEEPSLATE_BRICKS.defaultBlockState();
    private static boolean exterior(int port,BlockPos p){
        return MineGradeLayout.raisedUpperPort(port)&&p.getZ()==22&&p.getX()>=2&&p.getX()<=4&&p.getY()>=1&&p.getY()<MineGradeLayout.upperFloor(port);
    }
    static boolean cell(int port,BlockPos p){
        return MineGradeLayout.highPorchPort(port)?MineHighPorch.cell(port,p):exterior(port,p)||MineGradeLayout.raisedUpperRole(port,p)==1;
    }
    private static boolean anchor(int port,BlockPos p){
        return MineGradeLayout.highPorchPort(port)?MineHighPorch.anchor(port,p):p.getY()==0&&cell(port,p.above());
    }
    static boolean support(int port,BlockPos p){return cell(port,p)||anchor(port,p);}
    static java.util.List<BlockPos> roster(int port){
        if(MineGradeLayout.highPorchPort(port))return MineHighPorch.roster(port);if(!MineGradeLayout.raisedUpperPort(port))return java.util.List.of();
        var out=new java.util.ArrayList<BlockPos>();
        for(int x=2;x<=7;x++)for(int y=0;y<MineGradeLayout.upperFloor(port);y++)for(int z=20;z<=22;z++){
            var p=new BlockPos(x,y,z);if(support(port,p))out.add(p);
        }
        return java.util.List.copyOf(out);
    }
    static boolean isAnchor(int port,BlockPos p){return anchor(port,p);}
    private static boolean brick(BlockState s,BlockPos p){
        return BRICK.equals(s)&&!s.hasBlockEntity()&&!s.hasProperty(BlockStateProperties.WATERLOGGED)&&s.getFluidState().isEmpty()&&s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,p);
    }
    static boolean supportState(int port,BlockPos p,BlockState s){
        if(MineGradeLayout.highPorchPort(port))return MineHighPorch.supportState(port,p,s);if(!support(port,p))return false;
        if(brick(s,p))return true;
        return anchor(port,p)&&Blocks.POLISHED_DEEPSLATE.defaultBlockState().equals(s)
            &&!s.hasBlockEntity()&&!s.hasProperty(BlockStateProperties.WATERLOGGED)&&s.getFluidState().isEmpty()
            &&s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,p);
    }
    /** Complete finite authored lower-shell proof; no wet AIR/step/collar.
     * Each solid row has a contiguous planned vertical full support chain
     * to its original y0 floor; exterior rows also have full inward backing.
     * Source callback returns null for tagged/missing rows. */
    static boolean authored(int port,Function<BlockPos,BlockState> source,LongConsumer charge){
        if(MineGradeLayout.highPorchPort(port))return MineHighPorch.authored(port,source,charge);if(!MineGradeLayout.raisedUpperPort(port))return true;
        var rows=roster(port);var selected=Set.copyOf(rows);
        for(var p:rows){
            charge.accept(1);if(!supportState(port,p,source.apply(p)))return false;
            if(cell(port,p)){
                for(int y=0;y<p.getY();y++){charge.accept(1);if(!selected.contains(p.atY(y)))return false;}
                if(exterior(port,p)){charge.accept(1);if(!cell(port,p.north())||!selected.contains(p.north()))return false;}
            }
        }
        return true;
    }
    /** Exact adjacent authored AIR boundary, derived from the actual
     * original root template rows, not a location special case. Outside
     * root z23 is only the old exterior face, with unchanged typed-route proof. */
    static java.util.Optional<java.util.List<BlockPos>> boundary(int port,Function<BlockPos,BlockState> source,LongConsumer charge){
        if(MineGradeLayout.highPorchPort(port))return MineHighPorch.authored(port,source,charge)?java.util.Optional.of(MineHighPorch.boundary(port)):java.util.Optional.empty();if(!MineGradeLayout.raisedUpperPort(port))return java.util.Optional.of(java.util.List.of());
        var seen=new java.util.LinkedHashSet<BlockPos>();var air=new java.util.LinkedHashSet<BlockPos>();
        for(var p:roster(port))if(cell(port,p))for(var q:java.util.List.of(p.west(),p.east(),p.below(),p.above(),p.north(),p.south())){
            charge.accept(1);if(support(port,q)||!seen.add(q))continue;
            if(q.getX()<0||q.getX()>=10||q.getY()<0||q.getY()>=11||q.getZ()<0||q.getZ()>=23){
                if(!exterior(port,p)||!q.equals(p.south()))return java.util.Optional.empty();
                continue;
            }
            var s=source.apply(q);
            if(s==null||s.hasBlockEntity()||!s.getFluidState().isEmpty())return java.util.Optional.empty();
            if(Blocks.AIR.defaultBlockState().equals(s))air.add(q);
            else if(!brick(s,q)&&MineGradeLayout.raisedUpperRole(port,q)!=2)return java.util.Optional.empty();
        }
        return java.util.Optional.of(java.util.List.copyOf(air));
    }
    /** A wet shell and all its dry AIR witnesses must fit one owned clip. */
    static boolean sameClip(int port,BlockPos p,java.util.List<BlockPos> boundary,Function<BlockPos,BlockPos> world,LongConsumer charge){
        if(MineGradeLayout.highPorchPort(port))return MineHighPorch.sameClip(port,p,world,charge);var tile=new ChunkPos(world.apply(p));
        for(var q:roster(port)){charge.accept(1);if(!tile.equals(new ChunkPos(world.apply(q))))return false;}
        for(var q:boundary){charge.accept(1);if(!tile.equals(new ChunkPos(world.apply(q))))return false;}
        if(port==24){
            for(var q:highRows(port)){charge.accept(1);if(!tile.equals(new ChunkPos(world.apply(q))))return false;}
            int h=MineGradeLayout.upperFloor(port);
            for(int z=23;z<=24;z++){
                for(int x=2;x<=4;x++)for(int y=h-1;y<=h+3;y++){charge.accept(1);if(!tile.equals(new ChunkPos(world.apply(new BlockPos(x,y,z)))))return false;}
                for(int x:new int[]{1,5})for(int y=h;y<=h+2;y++){charge.accept(1);if(!tile.equals(new ChunkPos(world.apply(new BlockPos(x,y,z)))))return false;}
            }
        }
        return true;
    }
    /** Exact high root source roles. The original source classifier
     * includes lower full bricks, stair rows and all three head AIR rows. */
    private static final java.util.List<BlockPos> HIGH_ROWS=buildHighRows();
    static java.util.List<BlockPos> highRows(int port){return MineGradeLayout.highPorchPort(port)?MineHighPorch.sourceRows(port):HIGH_ROWS;}
    private static java.util.List<BlockPos> buildHighRows(){
        var out=new java.util.ArrayList<BlockPos>();
        for(int x=2;x<=7;x++)for(int y=1;y<=6;y++)for(int z=20;z<=22;z++){
            var p=new BlockPos(x,y,z);if(MineGradeLayout.upperDrySource(24,p))out.add(p);
        }
        return java.util.List.copyOf(out);
    }
    static boolean permits(int port,BlockPos p,BlockState expected,BlockState observed){
        return cell(port,p)&&brick(expected,p)&&MineShaftConservation.pureSourceWater(observed);
    }
    /** Explicit plan-aware permission only for the original y0 anchors.
     * Their exact source materials are conserved; underlying authored wet
     * extension and read-only bearings are independently proven elsewhere. */
    static boolean raftAnchorWet(MineRaftPlan raft,BlockPos p,BlockState expected,BlockState observed){
        return raft!=null&&MineHighPorch.raftAnchorMaterial(p,expected)
            &&MineRaftPlan.anchors().contains(p)&&raft.depth(p)!=0
            &&MineShaftConservation.pureSourceWater(observed);
    }
    static boolean permits(int port,BlockPos p,BlockState expected,BlockState observed,MineRaftPlan raft){
        if((port==MineRaftPlan.PORT)!=(raft!=null))return false;
        return permits(port,p,expected,observed)||port==MineRaftPlan.PORT&&raftAnchorWet(raft,p,expected,observed);
    }
    /** Joint observation proof. All shell rows must be known dry or exact
     * permitted pure water; every original y0 anchor must be dry. */
    static boolean drySupports(int port,Set<BlockPos> wet,Set<BlockPos> dry,java.util.List<BlockPos> boundary,Set<BlockPos> boundaryDry,LongConsumer charge){
        // The old API must never accept a raft without its signed depth plan.
        if(port==MineRaftPlan.PORT)return false;
        if(wet.isEmpty()&&port!=24&&!MineGradeLayout.highPorchPort(port))return true;
        if(!java.util.Collections.disjoint(wet,dry))return false;
        var rows=roster(port);var selected=Set.copyOf(rows);
        if(!selected.containsAll(wet)||!selected.containsAll(dry))return false;
        for(var p:wet){charge.accept(1);if(!cell(port,p))return false;}
        // The persisted depth describes the exact observed water run, not
        // a permission to fill arbitrary shorter or deeper runs. The new
        // authored bottom is dry; natural bearing immediately below is
        // independently proved by MineFooting and never included in writes.
        if(MineGradeLayout.footingPort(port)){
            var a=MineGradeLayout.footingAnchor(port);int depth=MineGradeLayout.footingDepth(port);
            for(int y=0;y>-depth;y--){charge.accept(1);if(!wet.contains(a.atY(y)))return false;}
            charge.accept(1);if(!dry.contains(a.atY(-depth)))return false;
        }
        for(var p:rows){charge.accept(1);if(anchor(port,p)?!dry.contains(p):!dry.contains(p)&&!wet.contains(p))return false;}
        for(var p:boundary){charge.accept(1);if(!boundaryDry.contains(p))return false;}
        return true;
    }
    /** Exact old source roster and 181 dry boundary rows with explicit
     * 28-anchor wet/dry evidence from the persisted raft plan. No synthetic
     * lower writes are smuggled into the original authored shell sets. */
    static boolean drySupports(int port,Set<BlockPos> wet,Set<BlockPos> dry,java.util.List<BlockPos> boundary,Set<BlockPos> boundaryDry,LongConsumer charge,MineRaftPlan raft){
        if(port!=MineRaftPlan.PORT)return raft==null&&drySupports(port,wet,dry,boundary,boundaryDry,charge);
        if(raft==null||!java.util.Collections.disjoint(wet,dry))return false;
        var rows=roster(port);var selected=Set.copyOf(rows);
        if(!selected.containsAll(wet)||!selected.containsAll(dry)||!boundary.equals(MineHighPorch.boundary(port)))return false;
        var anchors=Set.copyOf(MineRaftPlan.anchors());
        if(anchors.size()!=28)return false;
        for(var p:wet){charge.accept(1);if(!cell(port,p)&&(!anchors.contains(p)||raft.depth(p)==0))return false;}
        for(var p:rows){
            charge.accept(1);
            if(anchors.contains(p)){if(raft.depth(p)!=0?!wet.contains(p):!dry.contains(p))return false;}
            else if(anchor(port,p)||!dry.contains(p)&&!wet.contains(p))return false;
        }
        for(var p:boundary){charge.accept(1);if(!boundaryDry.contains(p))return false;}
        return true;
    }
}
