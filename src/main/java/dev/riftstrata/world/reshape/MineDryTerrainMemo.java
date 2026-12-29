package dev.riftstrata.world.reshape;

import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Per modular admission only: the V3 dry-link probe and final native
 * preflight share the original 20,000-column limit and exact NoiseColumns.
 * Every probed typed row consumes the existing connector operation budget.
 * No live chunk, feature query, seed change or permanent memo. */
final class MineDryTerrainMemo implements AutoCloseable {
    static final int MAX_COLUMNS=20_000;
    private final Structure.GenerationContext context;
    private final MineCavityPlanner.Box envelope;
    private final Map<Long,NoiseColumn> columns=new HashMap<>();
    private final Set<BlockPos> wet=new HashSet<>();
    private boolean unavailable;
    MineDryTerrainMemo(Structure.GenerationContext context){
        this.context=context;this.envelope=MineModularLayout.worldLimit(context.chunkPos());
    }
    boolean matches(Structure.GenerationContext other){return context==other&&!unavailable;}
    private IllegalStateException unknown(){unavailable=true;return new IllegalStateException("bounded Mine dry terrain unavailable");}
    NoiseColumn column(int x,int z){
        if(unavailable||x<envelope.x0()||x>envelope.x1()||z<envelope.z0()||z>envelope.z1())throw unknown();
        long key=ChunkPos.asLong(x,z);var hit=columns.get(key);if(hit!=null)return hit;
        if(columns.size()>=MAX_COLUMNS)throw unknown();
        try{
            var value=context.chunkGenerator().getBaseColumn(x,z,context.heightAccessor(),context.randomState());
            if(value==null)throw unknown();
            columns.put(key,value);return value;
        }catch(RuntimeException failed){unavailable=true;throw failed;}
    }
    boolean dry(MineConnectorPlanner.Route route,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        if(unavailable)throw unknown();
        var air=new ArrayList<BlockPos>();
        // Already observed native wet coordinates can reject this exact
        // typed candidate before any further column query. No root-wide or
        // port-wide inference, and an exact direct seam contains no AIR rows.
        for(var cell:route.cells()){
            budget.op();
            if(cell.kind()!=MineConnectorPlanner.Kind.AIR)continue;
            var p=cell.pos();var world=origin.offset(StructureTemplate.transform(new BlockPos(p.x(),p.y(),p.z()),Mirror.NONE,turn,BlockPos.ZERO));
            if(world.getY()<context.heightAccessor().getMinBuildHeight()+1||world.getY()>=context.heightAccessor().getMaxBuildHeight()-1)throw unknown();
            if(wet.contains(world))return false;
            air.add(world);
        }
        for(var world:air){
            budget.op();
            if(!column(world.getX(),world.getZ()).getBlock(world.getY()).getFluidState().isEmpty()){
                if(wet.size()>=MineCavityPlanner.MAX_LINK_CELLS)throw unknown();
                wet.add(world);return false;
            }
        }
        return true;
    }
    /** Probe only proven mandatory AIR cells, using the same transient
     * columns and exact coordinate wet memo as the eventual full route. */
    boolean mandatoryDry(java.util.List<MineCavityPlanner.Point> points,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        if(unavailable)throw unknown();
        var air=new ArrayList<BlockPos>(points.size());
        if(points.size()!=9)throw unknown();
        for(var p:points){
            budget.op();var world=origin.offset(StructureTemplate.transform(new BlockPos(p.x(),p.y(),p.z()),Mirror.NONE,turn,BlockPos.ZERO));
            if(world.getY()<context.heightAccessor().getMinBuildHeight()+1||world.getY()>=context.heightAccessor().getMaxBuildHeight()-1)throw unknown();
            if(wet.contains(world))return false;air.add(world);
        }
        for(var world:air){
            budget.op();
            if(!column(world.getX(),world.getZ()).getBlock(world.getY()).getFluidState().isEmpty()){
                if(wet.size()>=MineCavityPlanner.MAX_LINK_CELLS)throw unknown();
                wet.add(world);return false;
            }
        }
        return true;
    }
    @Override public void close(){unavailable=true;columns.clear();wet.clear();}
}
