package dev.riftstrata.world.reshape;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;

/** One exact authored mouth, with deterministic terrain-adapted stairs,
 * backed climb, or wet landing. Never reject a root for ordinary relief. */
public record SurfaceRoute(BlockPos start,Direction forward,int endGrade,int length,int sea,Mode mode) {
    public enum Mode { DRY, WET, OWNED_LANDING, RETAINED_DRY, RETAINED_DRY_COURT }
    public record Cell(BlockPos pos,BlockState state,boolean foundation,boolean shell){
        public Cell(BlockPos pos,BlockState state,boolean foundation){this(pos,state,foundation,false);}
        public Cell{shell=shell&&!foundation;}
        // The role is transient writer authorization, never persisted route
        // identity or geometry equality. Existing Cell semantics stay exact.
        @Override public boolean equals(Object other){return other instanceof Cell c&&Objects.equals(pos,c.pos)&&Objects.equals(state,c.state)&&foundation==c.foundation;}
        @Override public int hashCode(){return (Objects.hashCode(pos)*31+Objects.hashCode(state))*31+Boolean.hashCode(foundation);}
        @Override public String toString(){return "Cell[pos="+pos+", state="+state+", foundation="+foundation+"]";}
    }
    private static final BlockState STONE=Blocks.COBBLESTONE.defaultBlockState(),AIR=Blocks.AIR.defaultBlockState();
    public SurfaceRoute{
        start=start.immutable();
        if(forward==null||!forward.getAxis().isHorizontal()||(length!=16&&length!=24)||mode==null
                ||start.getY()<-63||start.getY()>315||endGrade<-63||endGrade>315||sea<-63||sea>315
                ||retaining(mode)&&(start.getY()-endGrade<=length-2||endGrade>311))throw new IllegalArgumentException("route bounds");
    }
    public BlockPos at(int along,int across,int y){return start.relative(forward,along).relative(forward.getClockWise(),across).atY(y);}
    public BlockPos outside(){return mode==Mode.WET?at(length+1,0,sea-1):at(length,0,endGrade+1);}
    public boolean external(){return mode!=Mode.OWNED_LANDING;}
    private static boolean retaining(Mode mode){return mode==Mode.RETAINED_DRY||mode==Mode.RETAINED_DRY_COURT;}
    public boolean retainedDry(){return retaining(mode);}
    public static int exposedWaterTop(Structure.GenerationContext c,BlockPos p){
        var g=c.chunkGenerator();int sea=g.getSeaLevel();int top=g.getBaseHeight(p.getX(),p.getZ(),Heightmap.Types.WORLD_SURFACE_WG,c.heightAccessor(),c.randomState())-1;
        if(top<sea)return sea-1;
        int floor=g.getBaseHeight(p.getX(),p.getZ(),Heightmap.Types.OCEAN_FLOOR_WG,c.heightAccessor(),c.randomState())-1;
        if(floor>=top)return sea-1;
        var state=g.getBaseColumn(p.getX(),p.getZ(),c.heightAccessor(),c.randomState()).getBlock(top);
        return state.is(Blocks.WATER)||state.is(Blocks.LAVA)?top:sea-1;
    }
    public static SurfaceRoute adapt(Structure.GenerationContext c,BlockPos start,Direction forward){return adapt(c,start,forward,null);}
    static SurfaceRoute adapt(Structure.GenerationContext c,BlockPos start,Direction forward,MineGradeAdmission admission){
        var g=c.chunkGenerator();int sea=g.getSeaLevel(),min=c.heightAccessor().getMinBuildHeight()+1,max=c.heightAccessor().getMaxBuildHeight()-5;
        for(int length:new int[]{16,24}){
            var q=start.relative(forward,length);int grade=(admission!=null?admission.height(q.getX(),q.getZ(),Heightmap.Types.WORLD_SURFACE_WG):g.getBaseHeight(q.getX(),q.getZ(),Heightmap.Types.WORLD_SURFACE_WG,c.heightAccessor(),c.randomState()))-1;
            var col=(admission!=null?admission.endpointColumn(q.getX(),q.getZ()):g.getBaseColumn(q.getX(),q.getZ(),c.heightAccessor(),c.randomState()));
            // The native fluid level is exclusive: a solid grade at sea is dry when its actual headroom is air.
            if(grade>=Math.max(min,sea)&&grade<=max){
                var floor=col.getBlock(grade);
                if(!floor.hasBlockEntity()&&floor.getFluidState().isEmpty()&&!(floor.getBlock() instanceof FallingBlock)
                    &&floor.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,q.atY(grade))&&col.getBlock(grade+1).isAir()&&col.getBlock(grade+2).isAir())
                    return new SurfaceRoute(start,forward,grade,length,sea,Mode.DRY);
            }
            if(grade<sea&&sea+1<=max){
                var out=q.relative(forward);var next=(admission!=null?admission.endpointColumn(out.getX(),out.getZ()):g.getBaseColumn(out.getX(),out.getZ(),c.heightAccessor(),c.randomState()));
                if(col.getBlock(sea-1).is(Blocks.WATER)&&col.getBlock(sea-1).getFluidState().isSource()
                    &&next.getBlock(sea-1).is(Blocks.WATER)&&next.getBlock(sea-1).getFluidState().isSource())
                    return new SurfaceRoute(start,forward,sea+1,length,sea,Mode.WET);
            }
        }
        var q=start.relative(forward,24);int grade=(admission!=null?admission.height(q.getX(),q.getZ(),Heightmap.Types.WORLD_SURFACE_WG):g.getBaseHeight(q.getX(),q.getZ(),Heightmap.Types.WORLD_SURFACE_WG,c.heightAccessor(),c.randomState()))-1;
        return new SurfaceRoute(start,forward,Math.max(Math.max(min,sea+1),Math.min(max,grade)),24,sea,Mode.OWNED_LANDING);
    }
    /** A steep descending Court approach uses a covered retaining passage
     * instead of carving an open shaft through all adjacent aquifer strata.
     * Existing serialized DRY and RETAINED_DRY routes keep exactly their
     * former states and digest; new Court-only mode selects masonry relief. */
    public static SurfaceRoute adaptCourt(Structure.GenerationContext c,BlockPos start,Direction forward){
        var route=adapt(c,start,forward);
        if(route.mode()==Mode.DRY&&start.getY()-route.endGrade()>route.length()-2&&route.endGrade()<=311)
            return new SurfaceRoute(start,forward,route.endGrade(),route.length(),route.sea(),Mode.RETAINED_DRY_COURT);
        return route;
    }
    /** In the independent floating dimension a true nearby land handoff
     * can be joined; void produces a guarded suspended landing at the
     * authored deck grade, not a pointless ladder to the world floor. */
    public static SurfaceRoute adaptFloating(Structure.GenerationContext c,BlockPos start,Direction forward){
        var plan=adapt(c,start,forward);
        if(plan.mode()==Mode.DRY&&plan.endGrade()>=c.heightAccessor().getMinBuildHeight()+6)return plan;
        return new SurfaceRoute(start,forward,start.getY(),16,c.chunkGenerator().getSeaLevel(),Mode.OWNED_LANDING);
    }
    private static void put(Map<BlockPos,Cell> cells,BlockPos p,BlockState s,boolean foundation){put(cells,p,s,foundation,false);}
    private static void putShell(Map<BlockPos,Cell> cells,BlockPos p,BlockState s){put(cells,p,s,false,true);}
    private static void put(Map<BlockPos,Cell> cells,BlockPos p,BlockState s,boolean foundation,boolean shell){
        var next=new Cell(p,s,foundation,shell);var old=cells.putIfAbsent(p,next);
        if(old!=null&&(!old.state().equals(s)||old.foundation()!=foundation))throw new IllegalArgumentException("route collision");
        // A generic overlapping row is not permission to replace a native
        // growth on the basis of its other role. Never promote false.
        if(old!=null&&old.shell()&&!next.shell())cells.put(p,new Cell(p,s,foundation));
    }
    private void platform(Map<BlockPos,Cell> cells,int row,int y,BlockState floor){
        for(int side=-1;side<=1;side++){
            put(cells,at(row,side,y),floor,true);
            for(int h=1;h<=3;h++)put(cells,at(row,side,y+h),AIR,false);
        }
    }
    /** Court-only masonry on the already-owned full side/cap rows. The
     * original sill, foundation, ladders, floors and all air stay exact.
     * The outer lintel and continuous ribs continue the actual Court palette
     * of pale pillars, carved stone and copper, using no new occupied cell. */
    private boolean courtRib(int row){return row==6||(length-1-row)%4==0;}
    private BlockState retainingWall(int row,int height){
        if(mode!=Mode.RETAINED_DRY_COURT)return STONE;
        if(courtRib(row))return (height==1||height==4?Blocks.CHISELED_STONE_BRICKS:Blocks.CALCITE).defaultBlockState();
        return (height==1?Blocks.POLISHED_DEEPSLATE:Blocks.STONE_BRICKS).defaultBlockState();
    }
    private BlockState retainingCap(int row,int side){
        if(mode!=Mode.RETAINED_DRY_COURT)return STONE;
        // A stable copper mark must not weather into a false typed-route failure.
        if(row==length-1&&side==0)return Blocks.WAXED_CUT_COPPER.defaultBlockState();
        return (courtRib(row)?Blocks.CHISELED_STONE_BRICKS:Blocks.STONE_BRICKS).defaultBlockState();
    }
    public List<Cell> cells(){
        var out=new LinkedHashMap<BlockPos,Cell>();int from=start.getY(),delta=endGrade-from;
        if(Math.abs(delta)<=length-2){
            for(int row=0;row<length;row++){
                int y=from+Integer.signum(delta)*Math.min(Math.abs(delta),row);
                int prior=from+Integer.signum(delta)*Math.min(Math.abs(delta),Math.max(0,row-1));
                int next=from+Integer.signum(delta)*Math.min(Math.abs(delta),row+1);
                var floor=prior>y||next>y?Blocks.COBBLESTONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING,prior>y?forward.getOpposite():forward):STONE;
                platform(out,row,y,floor);
            }
        }else{
            for(int row=0;row<=3;row++)platform(out,row,from,STONE);
            int low=Math.min(from,endGrade),high=Math.max(from,endGrade);
            var climb=Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING,forward.getClockWise());
            for(int row=4;row<=5;row++){
                for(int side=-1;side<=1;side++)put(out,at(row,side,low),STONE,true);
                for(int y=low+1;y<=high+2;y++){
                    putShell(out,at(row,-1,y),STONE);putShell(out,at(row,1,y),STONE);
                    put(out,at(row,0,y),y<=high+1?climb:AIR,false);
                }
            }
            for(int row=6;row<length;row++)platform(out,row,endGrade,STONE);
        }
        if(retainedDry()){
            // Retain the complete three-wide passage. Two grounded side walls
            // and a four-block-high cap close the formerly over-excavated
            // volume. The last row has a one-block dry threshold; the exit
            // remains walkable without a door or a jump from either side.
            for(int row=6;row<length;row++){
                for(int side:new int[]{-2,2}){
                    put(out,at(row,side,endGrade),STONE,true);
                    for(int h=1;h<=4;h++)put(out,at(row,side,endGrade+h),retainingWall(row,h),false);
                }
                for(int side=-1;side<=1;side++){
                    put(out,at(row,side,endGrade+4),retainingCap(row,side),false);
                    if(row==length-1){
                        var sill=at(row,side,endGrade+1);var prior=out.get(sill);
                        if(prior==null||!prior.state().isAir()||prior.foundation())throw new IllegalArgumentException("retained route sill");
                        out.put(sill,new Cell(sill,STONE,false));
                    }
                }
            }
        }
        if(mode==Mode.WET){
            var climb=Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING,forward.getClockWise());
            for(int y=sea-2;y<=endGrade+2;y++){
                if(y==sea-2){put(out,at(length,-1,y),STONE,true);put(out,at(length,1,y),STONE,true);}
                else {putShell(out,at(length,-1,y),STONE);putShell(out,at(length,1,y),STONE);}
                if(y>=sea-1)put(out,at(length,0,y),y<=endGrade+1?climb.setValue(BlockStateProperties.WATERLOGGED,y<sea):AIR,false);
            }
        }else if(mode==Mode.OWNED_LANDING){
            for(int side=-1;side<=1;side++){
                put(out,at(length,side,endGrade),STONE,true);
                put(out,at(length,side,endGrade+1),Blocks.SPRUCE_FENCE.defaultBlockState(),false);
                put(out,at(length,side,endGrade+2),AIR,false);
            }
        }
        return List.copyOf(out.values());
    }
    public CompoundTag save(){var n=new CompoundTag();n.putLong("Start",start.asLong());n.putString("Forward",forward.getName());n.putInt("End",endGrade);n.putInt("Length",length);n.putInt("Sea",sea);n.putString("Mode",mode.name());return n;}
    public static SurfaceRoute load(CompoundTag t){
        if(!t.contains("Start",Tag.TAG_LONG)||!t.contains("Forward",Tag.TAG_STRING)||!t.contains("End",Tag.TAG_INT)||!t.contains("Length",Tag.TAG_INT)||!t.contains("Sea",Tag.TAG_INT)||!t.contains("Mode",Tag.TAG_STRING))throw new IllegalArgumentException("route format");
        return new SurfaceRoute(BlockPos.of(t.getLong("Start")),Direction.byName(t.getString("Forward")),t.getInt("End"),t.getInt("Length"),t.getInt("Sea"),Mode.valueOf(t.getString("Mode")));
    }
}
