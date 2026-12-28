package dev.riftstrata.world.reshape;

import com.mojang.serialization.JsonOps;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pools.*;

/** Exact original shallow stair-mouth source, existing arm/turn, local
 * grade adjustment only. Explicit authored underground air stays local. */
public final class AdaptiveBuriedSites {
    private AdaptiveBuriedSites(){}
    private static final Set<String> MINE_VERTICAL_STOCK=Set.of("minecraft:mineshafts","minecraft:strongholds","minecraft:ancient_cities","minecraft:villages","minecraft:pillager_outposts","minecraft:woodland_mansions","minecraft:trail_ruins","minecraft:ruined_portals","minecraft:ocean_monuments");
    private static final int MINE_VERTICAL_ALTERNATIVES=2;
    public static AdaptiveStockSurfaceStructure.Plan plan(Structure.GenerationContext c,AdaptiveSurfacePiece.Family family,
            StructurePoolElement element,Rotation turn,int originalGrade,ChunkGeneratorStructureState confined){
        try{
            if(!(element instanceof SinglePoolElement single)||single.getProjection()!=StructureTemplatePool.Projection.RIGID)
                return AdaptiveStockSurfaceStructure.Plan.unknown();
            var raw=SinglePoolElement.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE,c.registryAccess()),single).result();
            if(raw.isEmpty()||!raw.get().isJsonObject())return AdaptiveStockSurfaceStructure.Plan.unknown();
            var data=raw.get().getAsJsonObject();
            if(!data.get("location").getAsString().equals(family.templateId())||!data.get("processors").getAsString().equals(family.processor()))
                return AdaptiveStockSurfaceStructure.Plan.unknown();
            var host=family.micro()?family.rootOrigin(c.chunkPos(),turn).offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(new BlockPos(5,0,2),Mirror.NONE,turn,BlockPos.ZERO)).atY(originalGrade-7):family.ice()?new BlockPos(c.chunkPos().getMinBlockX()+16,originalGrade+1,c.chunkPos().getMinBlockZ()+16):family.library()?family.rootOrigin(c.chunkPos(),turn).offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(new BlockPos(9,0,11),Mirror.NONE,turn,BlockPos.ZERO)).atY(originalGrade-family.deck+1):new BlockPos(c.chunkPos().getMiddleBlockX(),originalGrade+1,c.chunkPos().getMiddleBlockZ());
            if(!c.validBiome().test(c.biomeSource().getNoiseBiome(QuartPos.fromBlock(host.getX()),QuartPos.fromBlock(host.getY()),QuartPos.fromBlock(host.getZ()),c.randomState().sampler())))
                return AdaptiveStockSurfaceStructure.Plan.absent();
            int min=c.heightAccessor().getMinBuildHeight()+family.deck+2,max=Math.min(315,c.heightAccessor().getMaxBuildHeight()-family.size.getY()+family.deck-1);
            if(min>max)return AdaptiveStockSurfaceStructure.Plan.unknown();
            int grade=Math.max(min,Math.min(max,Math.max(originalGrade,c.chunkGenerator().getSeaLevel()+1)));
            var origin=family.rootOrigin(c.chunkPos(),turn).atY(grade-family.deck);
            var box=element.getBoundingBox(c.structureTemplateManager(),origin,turn);
            if(box.getYSpan()!=family.size.getY()||!((box.getXSpan()==family.size.getX()&&box.getZSpan()==family.size.getZ())||(box.getXSpan()==family.size.getZ()&&box.getZSpan()==family.size.getX())))return AdaptiveStockSurfaceStructure.Plan.unknown();
            var source=new PoolElementStructurePiece(c.structureTemplateManager(),element,origin,element.getGroundLevelDelta(),turn,box);
            var routes=new ArrayList<SurfaceRoute>();for(var port:family.ports()){
                var p=origin.offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(port.local(),Mirror.NONE,turn,BlockPos.ZERO));
                routes.add(SurfaceRoute.adapt(c,p,turn.rotate(port.direction())));
            }
            var piece=new AdaptiveSurfacePiece(c.structureTemplateManager(),source,c.chunkPos(),family,routes);
            if(!piece.validSurface())return AdaptiveStockSurfaceStructure.Plan.unknown();
            return reserve(c,AdaptiveStockSurfaceStructure.Plan.complete(c,host,piece),family,confined);
        }catch(RuntimeException unavailable){return AdaptiveStockSurfaceStructure.Plan.unknown();}
    }
    public static AdaptiveStockSurfaceStructure.Plan deepMine(Structure.GenerationContext c,Structure.GenerationStub stub,
            PoolElementStructurePiece source,AdaptiveSurfacePiece.Family family,ChunkGeneratorStructureState confined){
        try{
            var host=stub.position();if(!c.validBiome().test(c.biomeSource().getNoiseBiome(QuartPos.fromBlock(host.getX()),QuartPos.fromBlock(host.getY()),QuartPos.fromBlock(host.getZ()),c.randomState().sampler())))return AdaptiveStockSurfaceStructure.Plan.absent();
            if(!family.mine()||!source.getPosition().atY(0).equals(family.rootOrigin(c.chunkPos(),source.getRotation())))return AdaptiveStockSurfaceStructure.Plan.unknown();
            var box=source.getBoundingBox();
            if(box.getYSpan()!=family.size.getY()||!((box.getXSpan()==family.size.getX()&&box.getZSpan()==family.size.getZ())||(box.getXSpan()==family.size.getZ()&&box.getZSpan()==family.size.getX())))return AdaptiveStockSurfaceStructure.Plan.unknown();
            family=family.expandedMine();var mineWings=MineNetworkWing.canonical(family.mineArm());
            // Original native selected root, arm and rotation first. Only a
            // fully known stock/higher conflict can permit a bounded vertical
            // alternative; an unavailable survey never authorizes another.
            var original=minePlan(c,source,host,family,mineWings);
            var survey=confined==null?NativeStructureProtection.begin(c):NativeStructureProtection.begin(c,confined);
            var result=reserveWithSurvey(original,family,survey);
            if(result.status()!=AdaptiveStockSurfaceStructure.Status.ABSENT)return result;
            // Geometry-directed vertical repair. Preserve the original native
            // height band and biome eligibility. The existing survey has already
            // resolved the actual conflicting stock start; use its immutable
            // cached pieces to exclude rigid authored overlaps, never as a
            // clearance verdict for routes/footings or other native stock.
            int originalY=source.getPosition().getY(),hostDelta=host.getY()-originalY;
            int lowOrigin=-29-hostDelta,highOrigin=-12-hostDelta;
            if(originalY<lowOrigin||originalY>highOrigin)return AdaptiveStockSurfaceStructure.Plan.unknown();
            var biomeByQuart=new HashMap<Integer,Boolean>();
            biomeByQuart.put(QuartPos.fromBlock(host.getY()),true); // existing successful original host query
            BitSet previousForbidden=null;int previousY=originalY;
            for(int attempt=0;attempt<MINE_VERTICAL_ALTERNATIVES;attempt++){
                var stock=survey.cachedMineStockBoxes(MINE_VERTICAL_STOCK,original.protection().searchBounds());
                if(stock.isEmpty())return AdaptiveStockSurfaceStructure.Plan.unknown();
                var forbiddenOpt=original.protection().mineRigidForbiddenOrigins(stock.get(),lowOrigin,highOrigin);
                if(forbiddenOpt.isEmpty())return AdaptiveStockSurfaceStructure.Plan.unknown();
                var forbidden=forbiddenOpt.get();
                // Only known rigid overlap at the previous actual candidate
                // justifies a new geometry-directed attempt. Dynamic/higher
                // conflict without new rigid evidence keeps the original HOLD.
                if(!forbidden.get(previousY-lowOrigin))return AdaptiveStockSurfaceStructure.Plan.absent();
                if(previousForbidden!=null){
                    var added=(BitSet)forbidden.clone();added.andNot(previousForbidden);
                    if(!added.get(previousY-lowOrigin))return AdaptiveStockSurfaceStructure.Plan.absent();
                    // The survey memo is bounded LRU. Previously certified
                    // rigid exclusions remain valid even if an earlier exact
                    // stock start is evicted during a later native check.
                    forbidden.or(previousForbidden);
                }
                int selectedY=Integer.MIN_VALUE;
                for(int y=lowOrigin;y<=highOrigin;y++){
                    if(forbidden.get(y-lowOrigin))continue;
                    int qy=QuartPos.fromBlock(y+hostDelta);
                    var eligible=biomeByQuart.get(qy);
                    if(eligible==null){
                        eligible=c.validBiome().test(c.biomeSource().getNoiseBiome(QuartPos.fromBlock(host.getX()),qy,QuartPos.fromBlock(host.getZ()),c.randomState().sampler()));
                        biomeByQuart.put(qy,eligible);
                    }
                    if(!eligible)continue;
                    if(selectedY==Integer.MIN_VALUE||Math.abs(y-originalY)<Math.abs(selectedY-originalY))selectedY=y;
                }
                // Ascending scan breaks equal distances toward the lower
                // height. One nearest representative of eligible bands;
                // no native piece/route plan is built until selection.
                if(selectedY==Integer.MIN_VALUE)return AdaptiveStockSurfaceStructure.Plan.absent();
                int dy=selectedY-originalY;
                var movedHost=host.offset(0,dy,0);
                var origin=source.getPosition().offset(0,dy,0);
                var element=source.getElement();var turn=source.getRotation();
                var movedBox=element.getBoundingBox(c.structureTemplateManager(),origin,turn);
                if(!Arrays.equals(AdaptiveSurfacePiece.array(movedBox),new int[]{box.minX(),box.minY()+dy,box.minZ(),box.maxX(),box.maxY()+dy,box.maxZ()}))return AdaptiveStockSurfaceStructure.Plan.unknown();
                var moved=new PoolElementStructurePiece(c.structureTemplateManager(),element,origin,source.getGroundLevelDelta(),turn,movedBox);
                var alternative=minePlan(c,moved,movedHost,family,mineWings);
                var full=alternative.piece().getBoundingBox();
                if(full.minY()<c.heightAccessor().getMinBuildHeight()+1||full.maxY()>c.heightAccessor().getMaxBuildHeight()-2)return AdaptiveStockSurfaceStructure.Plan.absent();
                result=reserveWithSurvey(alternative,family,survey);
                if(result.status()!=AdaptiveStockSurfaceStructure.Status.ABSENT)return result;
                previousForbidden=forbidden;previousY=selectedY;
            }
            return AdaptiveStockSurfaceStructure.Plan.absent();
        }catch(RuntimeException unavailable){return AdaptiveStockSurfaceStructure.Plan.unknown();}
    }
    private static AdaptiveStockSurfaceStructure.Plan minePlan(Structure.GenerationContext c,PoolElementStructurePiece source,BlockPos host,
            AdaptiveSurfacePiece.Family family,List<MineNetworkWing> mineWings){
        var routes=new ArrayList<SurfaceRoute>();for(var port:family.ports()){
            var p=source.getPosition().offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(port.local(),Mirror.NONE,source.getRotation(),BlockPos.ZERO));
            routes.add(SurfaceRoute.adapt(c,p,source.getRotation().rotate(port.direction())));
        }
        var piece=new AdaptiveSurfacePiece(c.structureTemplateManager(),source,c.chunkPos(),family,routes,List.of(),List.of(),mineWings);
        return AdaptiveStockSurfaceStructure.Plan.complete(c,host,piece);
    }
    public static AdaptiveStockSurfaceStructure.Plan corruption(Structure.GenerationContext c,Structure.GenerationStub stub,
            PoolElementStructurePiece original,AdaptiveSurfacePiece.Family family,ChunkGeneratorStructureState confined){
        try{
            var host=stub.position();if(!c.validBiome().test(c.biomeSource().getNoiseBiome(QuartPos.fromBlock(host.getX()),QuartPos.fromBlock(host.getY()),QuartPos.fromBlock(host.getZ()),c.randomState().sampler())))return AdaptiveStockSurfaceStructure.Plan.absent();
            if(!family.corruption()||!original.getPosition().atY(0).equals(family.rootOrigin(c.chunkPos(),original.getRotation())))return AdaptiveStockSurfaceStructure.Plan.unknown();
            var box=original.getBoundingBox();if(box.getYSpan()!=family.size.getY()||!((box.getXSpan()==family.size.getX()&&box.getZSpan()==family.size.getZ())||(box.getXSpan()==family.size.getZ()&&box.getZSpan()==family.size.getX())))return AdaptiveStockSurfaceStructure.Plan.unknown();
            int grade=Math.max(c.chunkGenerator().getSeaLevel()+1,original.getPosition().getY()+family.deck);
            for(var port:family.ports()){var p=original.getPosition().offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(port.local(),Mirror.NONE,original.getRotation(),BlockPos.ZERO));grade=Math.max(grade,SurfaceRoute.exposedWaterTop(c,p)+1);}
            int low=c.heightAccessor().getMinBuildHeight()+family.deck+2,high=Math.min(315,c.heightAccessor().getMaxBuildHeight()-family.size.getY()+family.deck-1);
            if(low>high)return AdaptiveStockSurfaceStructure.Plan.unknown();grade=Math.max(low,Math.min(high,grade));
            original.move(0,grade-family.deck-original.getPosition().getY(),0);
            var routes=new ArrayList<SurfaceRoute>();for(var port:family.ports()){
                var p=original.getPosition().offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(port.local(),Mirror.NONE,original.getRotation(),BlockPos.ZERO));
                routes.add(SurfaceRoute.adapt(c,p,original.getRotation().rotate(port.direction())));
            }
            var piece=new AdaptiveSurfacePiece(c.structureTemplateManager(),original,c.chunkPos(),family,routes);
            return reserve(c,AdaptiveStockSurfaceStructure.Plan.complete(c,host,piece),family,confined);
        }catch(RuntimeException unavailable){return AdaptiveStockSurfaceStructure.Plan.unknown();}
    }
    public static AdaptiveStockSurfaceStructure.Plan waystation(Structure.GenerationContext c,BlockPos host,
            PoolElementStructurePiece source,List<WaystationChild> children,ChunkGeneratorStructureState confined){
        try{
            var family=AdaptiveSurfacePiece.Family.WAYSTATION_COURT;var royalWings=RoyalCourtWing.canonical();
            if(!WaystationChild.exact(children)||!source.getPosition().atY(0).equals(family.rootOrigin(c.chunkPos(),source.getRotation())))return AdaptiveStockSurfaceStructure.Plan.unknown();
            int low=c.heightAccessor().getMinBuildHeight()+10,high=Math.min(274,c.heightAccessor().getMaxBuildHeight()-45);
            if(low>high)return AdaptiveStockSurfaceStructure.Plan.unknown();
            int y=Math.max(source.getPosition().getY(),c.chunkGenerator().getSeaLevel()+1-26);
            for(var port:family.ports()){
                var p=source.getPosition().offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(port.local(),Mirror.NONE,source.getRotation(),BlockPos.ZERO));
                y=Math.max(y,SurfaceRoute.exposedWaterTop(c,p)+1-port.local().getY());
            }
            y=Math.max(low,Math.min(high,y));source.move(0,y-source.getPosition().getY(),0);
            var routes=new ArrayList<SurfaceRoute>();for(var port:family.ports()){
                var p=source.getPosition().offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(port.local(),Mirror.NONE,source.getRotation(),BlockPos.ZERO));
                routes.add(SurfaceRoute.adapt(c,p,source.getRotation().rotate(port.direction())));
            }
            var piece=new AdaptiveSurfacePiece(c.structureTemplateManager(),source,c.chunkPos(),family,routes,children,List.of(),List.of(),royalWings);
            return reserve(c,AdaptiveStockSurfaceStructure.Plan.complete(c,host,piece),family,confined);
        }catch(RuntimeException unavailable){return AdaptiveStockSurfaceStructure.Plan.unknown();}
    }
    private static AdaptiveStockSurfaceStructure.Plan reserve(Structure.GenerationContext c,AdaptiveStockSurfaceStructure.Plan plan,
            AdaptiveSurfacePiece.Family family,ChunkGeneratorStructureState confined){
        try{
            var survey=confined==null?NativeStructureProtection.begin(c):NativeStructureProtection.begin(c,confined);
            return reserveWithSurvey(plan,family,survey);
        }catch(RuntimeException unavailable){return AdaptiveStockSurfaceStructure.Plan.unknown();}
    }
    private static AdaptiveStockSurfaceStructure.Plan reserveWithSurvey(AdaptiveStockSurfaceStructure.Plan plan,
            AdaptiveSurfacePiece.Family family,NativeStructureProtection.Survey survey){
        try{
            var protection=plan.protection();
            for(var e:new TreeMap<>(Map.of("minecraft:mineshafts",8,"minecraft:strongholds",8,"minecraft:ancient_cities",8,"minecraft:villages",9,"minecraft:pillager_outposts",8,"minecraft:woodland_mansions",8,"minecraft:trail_ruins",6,"minecraft:ruined_portals",5,"minecraft:ocean_monuments",8)).entrySet()){
                var result=survey.checkStock(e.getKey(),protection.searchBounds(),e.getValue(),protection::relation);
                if(result!=NativeStructureProtection.Verdict.CLEAR)return result==NativeStructureProtection.Verdict.CONFLICT?AdaptiveStockSurfaceStructure.Plan.absent():AdaptiveStockSurfaceStructure.Plan.unknown();
            }
            String own=family.waystation()?"riftstrata:ancient_waystations":family.ice()?"riftstrata:full_ice_temple":"riftstrata:"+family.id;
            var result=survey.checkHigher(own,protection.searchBounds(),plan.logicalBoxes(),protection::relation);
            if(result!=NativeStructureProtection.Verdict.CLEAR)return result==NativeStructureProtection.Verdict.CONFLICT?AdaptiveStockSurfaceStructure.Plan.absent():AdaptiveStockSurfaceStructure.Plan.unknown();
            return plan;
        }catch(RuntimeException unavailable){return AdaptiveStockSurfaceStructure.Plan.unknown();}
    }
}
