package dev.riftstrata.world.reshape;

import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.OptionalInt;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.tags.FluidTags;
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
    private record VestibuleKey(BlockPos origin,Rotation turn){}
    private final Map<VestibuleKey,Integer> rootVestibule=new HashMap<>();private final Map<VestibuleKey,Boolean> closedTube=new HashMap<>();
    private boolean unavailable;
    // Once per prospective grade admission, not per candidate, chunk or block.
    // getBaseColumn is noise only: the later stock Overworld bedrock surface
    // rule must reserve its entire possible floor layer before composing rooms.
    private OptionalInt gradeWriteFloor;
    private static final JsonElement STOCK_FLOOR=JsonParser.parseString("""
            {"type":"minecraft:condition","if_true":{"type":"minecraft:vertical_gradient",
             "false_at_and_above":{"above_bottom":5},"random_name":"minecraft:bedrock_floor",
             "true_at_and_below":{"above_bottom":0}},"then_run":{"type":"minecraft:block",
             "result_state":{"Name":"minecraft:bedrock"}}}
            """);
    private static final Set<String> STOCK_SURFACE_TYPES=Set.of("minecraft:above_preliminary_surface","minecraft:bandlands","minecraft:biome","minecraft:block","minecraft:condition","minecraft:hole","minecraft:noise_threshold","minecraft:not","minecraft:sequence","minecraft:steep","minecraft:stone_depth","minecraft:temperature","minecraft:vertical_gradient","minecraft:water","minecraft:y_above");
    private static boolean noOtherBedrock(JsonElement value,int depth,int[] visits){
        if(++visits[0]>4096||depth>64)return false;
        if(value.isJsonObject()){
            var object=value.getAsJsonObject();
            if(object.has("type")&&(!object.get("type").isJsonPrimitive()||!STOCK_SURFACE_TYPES.contains(object.get("type").getAsString())))return false;
            if(object.has("Name")&&object.get("Name").isJsonPrimitive()&&object.get("Name").getAsString().equals("minecraft:bedrock"))return false;
            for(var entry:object.entrySet())if(!noOtherBedrock(entry.getValue(),depth+1,visits))return false;
        }else if(value.isJsonArray())for(var entry:value.getAsJsonArray())if(!noOtherBedrock(entry,depth+1,visits))return false;
        return true;
    }
    OptionalInt gradeWriteFloor(){
        if(gradeWriteFloor!=null)return gradeWriteFloor;
        gradeWriteFloor=OptionalInt.empty();
        try{
            // AboveBottom resolves against WorldGenerationContext, whose
            // minimum is max(height accessor, generator minimum). A stock
            // registry key alone is insufficient with custom noise settings.
            if(context.heightAccessor().getMinBuildHeight()!=-64||context.heightAccessor().getMaxBuildHeight()!=320
                ||context.chunkGenerator().getClass()!=NoiseBasedChunkGenerator.class
                ||context.chunkGenerator().getMinY()!=-64||context.chunkGenerator().getGenDepth()!=384)return gradeWriteFloor;
            var settings=((NoiseBasedChunkGenerator)context.chunkGenerator()).generatorSettings();
            if(!settings.is(NoiseGeneratorSettings.OVERWORLD)||settings.value().defaultBlock().is(Blocks.BEDROCK)||settings.value().defaultFluid().is(Blocks.BEDROCK))return gradeWriteFloor;
            var ops=RegistryOps.create(JsonOps.INSTANCE,context.registryAccess());
            var encoded=SurfaceRules.RuleSource.CODEC.encodeStart(ops,settings.value().surfaceRule()).result().orElse(null);
            if(encoded==null||!encoded.isJsonObject())return gradeWriteFloor;
            var object=encoded.getAsJsonObject();
            if(!object.keySet().equals(Set.of("type","sequence"))||!object.get("type").getAsString().equals("minecraft:sequence")||!object.has("sequence")||!object.get("sequence").isJsonArray())return gradeWriteFloor;
            var sequence=object.getAsJsonArray("sequence");if(sequence.size()<1||!sequence.get(0).equals(STOCK_FLOOR))return gradeWriteFloor;
            int[] visits={0};for(int i=1;i<sequence.size();i++)if(!noOtherBedrock(sequence.get(i),0,visits))return gradeWriteFloor;
            // The false-at-and-above anchor is the first guaranteed non-bedrock
            // write Y. Old serialized bounds and read-only bearing stay unchanged.
            gradeWriteFloor=OptionalInt.of(Math.addExact(context.heightAccessor().getMinBuildHeight(),5));
        }catch(RuntimeException|LinkageError unavailableRule){return gradeWriteFloor;}
        return gradeWriteFloor;
    }
    MineDryTerrainMemo(Structure.GenerationContext context){
        this.context=context;this.envelope=MineModularLayout.worldLimit(context.chunkPos());
    }
    boolean matches(Structure.GenerationContext other){return context==other&&!unavailable;}
    private IllegalStateException unknown(){unavailable=true;return new IllegalStateException("bounded Mine dry terrain unavailable");}
    /** Optional negative evidence only: no native call or cache mutation. */
    NoiseColumn peekExistingColumn(int x,int z){
        if(unavailable||x<envelope.x0()||x>envelope.x1()||z<envelope.z0()||z>envelope.z1())return null;
        return columns.get(ChunkPos.asLong(x,z));
    }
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
        return mandatoryDry(points,origin,turn,budget,null);
    }
    /** Optional exact coordinate capture from the existing completed false return; no extra read. */
    boolean mandatoryDry(java.util.List<MineCavityPlanner.Point> points,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget,java.util.function.Consumer<BlockPos> observedWet){
        if(unavailable)throw unknown();
        var air=new ArrayList<BlockPos>(points.size());
        if(points.size()!=9)throw unknown();
        for(var p:points){
            budget.op();var world=origin.offset(StructureTemplate.transform(new BlockPos(p.x(),p.y(),p.z()),Mirror.NONE,turn,BlockPos.ZERO));
            if(world.getY()<context.heightAccessor().getMinBuildHeight()+1||world.getY()>=context.heightAccessor().getMaxBuildHeight()-1)throw unknown();
            if(wet.contains(world)){if(observedWet!=null)observedWet.accept(world);return false;}air.add(world);
        }
        for(var world:air){
            budget.op();
            if(!column(world.getX(),world.getZ()).getBlock(world.getY()).getFluidState().isEmpty()){
                if(wet.size()>=MineCavityPlanner.MAX_LINK_CELLS)throw unknown();
                wet.add(world);if(observedWet!=null)observedWet.accept(world);return false;
            }
        }
        return true;
    }
    /** Only already observed exact wet AIR coordinates, no new column or terrain read. */
    boolean knownWetSection(MineCavityPlanner.Point center,int normal,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        if(unavailable)throw unknown();for(int side=-1;side<=1;side++)for(int y=0;y<=2;y++){budget.op();if(wet.contains(railWorld(MineConnectorPlanner.lane(center,normal,side,y),origin,turn)))return true;}return false;
    }
    BlockPos knownWetSectionWitness(MineCavityPlanner.Point center,int normal,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        if(unavailable)throw unknown();for(int side=-1;side<=1;side++)for(int y=0;y<=2;y++){budget.op();var world=railWorld(MineConnectorPlanner.lane(center,normal,side,y),origin,turn);if(wet.contains(world))return world;}return null;
    }
    /** Only already sampled nonempty fluid may prune these typed rows.
     * An absent memo entry, including an out-of-domain coordinate, stays unknown. */
    boolean knownWetDeparture(MineCavityPlanner.Point start,MineCavityPlanner.Point target,int normal,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        return MineConnectorPlanner.anyDepartureSection(start,target,normal,budget,p->wet.contains(origin.offset(StructureTemplate.transform(new BlockPos(p.x(),p.y(),p.z()),Mirror.NONE,turn,BlockPos.ZERO))));
    }
    /** Pure native water only; waterlogged blocks and all lava remain
     * refusals. Existing dry calls retain their exact fast path. */
    static boolean dryOrPureWater(BlockState s){return s.getFluidState().isEmpty()||s.is(Blocks.WATER)&&s.getFluidState().is(FluidTags.WATER);}
    private BlockPos railWorld(MineCavityPlanner.Point p,BlockPos origin,Rotation turn){
        var q=origin.offset(StructureTemplate.transform(new BlockPos(p.x(),p.y(),p.z()),Mirror.NONE,turn,BlockPos.ZERO));
        if(q.getY()<context.heightAccessor().getMinBuildHeight()+1||q.getY()>=context.heightAccessor().getMaxBuildHeight()-1)throw unknown();return q;
    }
    private BlockState railTerrain(MineCavityPlanner.Point p,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        budget.op();var q=railWorld(p,origin,turn);return column(q.getX(),q.getZ()).getBlock(q.getY());
    }
    boolean mandatoryRail(List<MineCavityPlanner.Point> points,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        if(mandatoryDry(points,origin,turn,budget))return true;
        // This is only a necessary-condition screen. Full typed shell and
        // dry source aperture proof is required before a wet route is accepted.
        for(var p:points)if(!dryOrPureWater(railTerrain(p,origin,turn,budget)))return false;
        return true;
    }
    /** First two consecutive fully dry authored ROOT tunnel planes. The
     * first two dry preserves the original seal. No waterlogged/lava state,
     * open-room search, or terrain read beyond the six certified planes. */
    int rootVestibulePlanes(BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        var key=new VestibuleKey(origin.immutable(),turn);budget.op();var hit=rootVestibule.get(key);if(hit!=null)return hit;
        int result=-1;boolean previousDry=false;
        for(int n=0;n<MineConnectorPlanner.MAX_ROOT_VESTIBULE_PLANES;n++){
            boolean dry=true,valid=true;
            for(var p:MineConnectorPlanner.rootVestibuleAir(n)){var state=railTerrain(p,origin,turn,budget);if(!dryOrPureWater(state)){valid=false;break;}if(!state.getFluidState().isEmpty())dry=false;}
            if(!valid)break;
            if(previousDry&&dry){result=n==1?0:n+1;break;}previousDry=dry;
        }
        // Only exact native root-local facts within this one generation context.
        // A cap or exception never enters the memo; no process/global cache.
        if(rootVestibule.size()<128)rootVestibule.put(key,result);return result;
    }
    boolean endpointDry(List<MineCavityPlanner.Point> points,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        if(points.size()!=18)throw unknown();return mandatoryDry(points.subList(0,9),origin,turn,budget)&&mandatoryDry(points.subList(9,18),origin,turn,budget);
    }
    boolean bypassEndpointSafe(MineCavityPlanner.Point feet,int normal,boolean root,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        if(!endpointDry(MineRailBypass.endpointAir(feet,normal,root),origin,turn,budget))return false;
        for(var p:MineRailBypass.endpointRing(feet,normal))if(!dryOrPureWater(railTerrain(p,origin,turn,budget)))return false;
        return true;
    }
    boolean rootBypassSafe(BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        var key=new VestibuleKey(origin.immutable(),turn);budget.op();var hit=closedTube.get(key);if(hit!=null)return hit;
        var tube=MineRailBypass.closedTube();boolean valid=true;
        for(var cells:List.of(tube.air(),tube.full(),tube.fixtures(),MineRailBypass.closedTubeBacking())){for(var p:cells)if(!dryOrPureWater(railTerrain(p,origin,turn,budget))){valid=false;break;}if(!valid)break;}
        if(closedTube.size()<128)closedTube.put(key,valid);return valid;
    }
    /** Exact mandatory legacy rail wet AIR can only continue via the prior
     * sealed cert. A proved no-cut root may choose another source port. */
    boolean legacyRailDeparture(List<MineCavityPlanner.Point> points,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        if(mandatoryDry(points,origin,turn,budget))return true;
        for(var p:points)if(!dryOrPureWater(railTerrain(p,origin,turn,budget)))return false;
        return rootVestibulePlanes(origin,turn,budget)>=0;
    }
    /** -1 rejects, 0 is the unchanged R30 wet rail certificate, 3..6 is
     * an extended existing ROOT vestibule with two dry exit planes. */
    int sealedRailWater(MineConnectorPlanner.Route route,BlockPos origin,Rotation turn,MineCavityPlanner.ContinuationBudget budget){
        if(unavailable)throw unknown();var base=MineConnectorPlanner.flatRailSeal(route,budget);if(base.isEmpty())return -1;
        boolean wetAir=false;for(var row:base.get().route().entrySet()){
            var s=railTerrain(row.getKey(),origin,turn,budget);if(!dryOrPureWater(s))return -1;
            if(row.getValue()==MineConnectorPlanner.Kind.AIR&&!s.getFluidState().isEmpty())wetAir=true;
        }
        if(!wetAir)return -1;
        int planes=rootVestibulePlanes(origin,turn,budget);if(planes<0)return -1;
        var seal=MineConnectorPlanner.rootVestibuleSeal(base.get(),route,planes,budget);if(seal.isEmpty())return -1;
        for(var p:seal.get().sourceAir()){var state=railTerrain(p,origin,turn,budget);if(seal.get().dryAir().contains(p)?!state.getFluidState().isEmpty():!dryOrPureWater(state))return -1;}
        for(var p:seal.get().sourceShell())if(!dryOrPureWater(railTerrain(p,origin,turn,budget)))return -1;
        return planes;
    }
    @Override public void close(){unavailable=true;columns.clear();wet.clear();rootVestibule.clear();closedTube.clear();}
}
