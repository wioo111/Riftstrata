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
    private static final Map<String,Integer> MINE_STOCK_REACH=Map.of("minecraft:mineshafts",8,"minecraft:strongholds",8,"minecraft:ancient_cities",8,"minecraft:villages",9,"minecraft:pillager_outposts",8,"minecraft:woodland_mansions",8,"minecraft:trail_ruins",6,"minecraft:ruined_portals",5,"minecraft:ocean_monuments",8);
    private static final Set<String> MINE_VERTICAL_STOCK=MINE_STOCK_REACH.keySet();
    private static final int MINE_GEOMETRY_ALTERNATIVES=2;
    private record MineTransform(int dx,int y,int dz,int index){}
    private static int mineIndex(int dx,int y,int dz,int lo,int hi){
        int d=AdaptiveSurfacePiece.MINE_LOCAL_SHIFT,w=2*d+1;return ((dx+d)*w+dz+d)*(hi-lo+1)+y-lo;
    }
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
            // Record exact stationary memo geometry monotonically for a later
            // modular fallback. No native query or change to legacy rigid
            // success/admission, even if the modular-only proof is unavailable.
            var modularKnown=new MineModularAdmission.Known();boolean modularAvailable=modularKnown.collect(survey,MINE_VERTICAL_STOCK,c.chunkPos()).isPresent();
            // Geometry-directed translation only within the same native root.
            // Keep the original exact attempt first. Native host height, arm,
            // rotation, routes, supports and all stock/higher guards remain.
            int originalY=source.getPosition().getY(),hostDelta=host.getY()-originalY;
            int lowOrigin=-29-hostDelta,highOrigin=-12-hostDelta;
            if(originalY<lowOrigin||originalY>highOrigin)return AdaptiveStockSurfaceStructure.Plan.unknown();
            // Native stub must really be the main template center before XZ repair.
            // Legacy vertical-only remains possible if this exact check is unavailable.
            int cx=box.minX()+(box.maxX()-box.minX())/2,cz=box.minZ()+(box.maxZ()-box.minZ())/2;
            boolean horizontal=host.getX()==cx&&host.getZ()==cz&&hostDelta==1&&source.getGroundLevelDelta()==1;
            int d=AdaptiveSurfacePiece.MINE_LOCAL_SHIFT;
            var search=original.protection().searchBounds();
            var cachedSearch=new BoundingBox(search.minX()-d,search.minY(),search.minZ()-d,search.maxX()+d,search.maxY(),search.maxZ()+d);
            var candidates=new ArrayList<MineTransform>();var enabledOffsets=new BitSet((2*d+1)*(2*d+1));
            for(int dx=-d;dx<=d;dx++)for(int dz=-d;dz<=d;dz++){
                if((dx!=0||dz!=0)&&(!horizontal||((host.getX()+dx)>>4)!=c.chunkPos().x||((host.getZ()+dz)>>4)!=c.chunkPos().z))continue;
                enabledOffsets.set((dx+d)*(2*d+1)+dz+d);
                for(int y=lowOrigin;y<=highOrigin;y++)candidates.add(new MineTransform(dx,y,dz,mineIndex(dx,y,dz,lowOrigin,highOrigin)));
            }
            candidates.sort(Comparator.comparingInt((MineTransform t)->Math.abs(t.dx())+Math.abs(t.dz())+Math.abs(t.y()-originalY))
                .thenComparingInt(t->Math.abs(t.dx())+Math.abs(t.dz())).thenComparingInt(MineTransform::dx).thenComparingInt(MineTransform::dz).thenComparingInt(MineTransform::y));
            var biomeByQuart=new HashMap<BlockPos,Boolean>();
            biomeByQuart.put(new BlockPos(QuartPos.fromBlock(host.getX()),QuartPos.fromBlock(host.getY()),QuartPos.fromBlock(host.getZ())),true);
            BitSet previousForbidden=null;int previousIndex=mineIndex(0,originalY,0,lowOrigin,highOrigin);long[] remaining={1000000};
            for(int attempt=0;attempt<MINE_GEOMETRY_ALTERNATIVES;attempt++){
                if(modularAvailable)modularAvailable=modularKnown.collect(survey,MINE_VERTICAL_STOCK,c.chunkPos()).isPresent();
                var stock=survey.cachedMineStockBoxes(MINE_VERTICAL_STOCK,cachedSearch);
                if(stock.isEmpty())return AdaptiveStockSurfaceStructure.Plan.unknown();
                var forbiddenOpt=original.protection().mineRigidForbiddenTransforms(stock.get(),lowOrigin,highOrigin,enabledOffsets,remaining);
                if(forbiddenOpt.isEmpty())return AdaptiveStockSurfaceStructure.Plan.unknown();
                var forbidden=forbiddenOpt.get();
                // Only new exact rigid evidence about the actual last attempt
                // may permit another; preserve prior evidence despite LRU eviction.
                if(!forbidden.get(previousIndex))return AdaptiveStockSurfaceStructure.Plan.absent();
                if(previousForbidden!=null){
                    var added=(BitSet)forbidden.clone();added.andNot(previousForbidden);
                    if(!added.get(previousIndex))return AdaptiveStockSurfaceStructure.Plan.absent();
                    forbidden.or(previousForbidden);
                }
                MineTransform selected=null;
                for(var t:candidates){
                    if(forbidden.get(t.index()))continue;
                    var q=new BlockPos(QuartPos.fromBlock(host.getX()+t.dx()),QuartPos.fromBlock(t.y()+hostDelta),QuartPos.fromBlock(host.getZ()+t.dz()));
                    var eligible=biomeByQuart.get(q);
                    if(eligible==null){
                        eligible=c.validBiome().test(c.biomeSource().getNoiseBiome(q.getX(),q.getY(),q.getZ(),c.randomState().sampler()));
                        biomeByQuart.put(q,eligible);
                    }
                    if(eligible){selected=t;break;}
                }
                if(selected==null){if(!modularAvailable)return AdaptiveStockSurfaceStructure.Plan.unknown();return modularMine(c,source,host,family,mineWings,survey,modularKnown,biomeByQuart,MINE_GEOMETRY_ALTERNATIVES-attempt);}
                int dx=selected.dx(),dy=selected.y()-originalY,dz=selected.dz();
                var movedHost=host.offset(dx,dy,dz);var origin=source.getPosition().offset(dx,dy,dz);
                var element=source.getElement();var turn=source.getRotation();
                var movedBox=element.getBoundingBox(c.structureTemplateManager(),origin,turn);
                if(!Arrays.equals(AdaptiveSurfacePiece.array(movedBox),new int[]{box.minX()+dx,box.minY()+dy,box.minZ()+dz,box.maxX()+dx,box.maxY()+dy,box.maxZ()+dz}))return AdaptiveStockSurfaceStructure.Plan.unknown();
                var moved=new PoolElementStructurePiece(c.structureTemplateManager(),element,origin,source.getGroundLevelDelta(),turn,movedBox);
                var alternative=minePlan(c,moved,movedHost,family,mineWings);
                if(!alternative.piece().validSurface())return AdaptiveStockSurfaceStructure.Plan.unknown();
                var full=alternative.piece().getBoundingBox();
                if(full.minY()<c.heightAccessor().getMinBuildHeight()+1||full.maxY()>c.heightAccessor().getMaxBuildHeight()-2)return AdaptiveStockSurfaceStructure.Plan.absent();
                result=reserveWithSurvey(alternative,family,survey);
                if(result.status()!=AdaptiveStockSurfaceStructure.Status.ABSENT)return result;
                previousForbidden=forbidden;previousIndex=selected.index();
            }
            return AdaptiveStockSurfaceStructure.Plan.absent();
        }catch(RuntimeException unavailable){return AdaptiveStockSurfaceStructure.Plan.unknown();}
    }
    /** Only reached after an actual rigid conflict and its deterministic
     * finite domain yielded no eligible transform. At most the unspent
     * original strict alternatives, same memo, fixed root/arm/turn. */
    private static AdaptiveStockSurfaceStructure.Plan modularMine(Structure.GenerationContext c,PoolElementStructurePiece source,BlockPos host,
            AdaptiveSurfacePiece.Family family,List<MineNetworkWing> canonical,NativeStructureProtection.Survey survey,MineModularAdmission.Known known,Map<BlockPos,Boolean> biomeByQuart,int remaining){
        if(remaining<1||remaining>MINE_GEOMETRY_ALTERNATIVES)return AdaptiveStockSurfaceStructure.Plan.unknown();
        var w=MineModularLayout.worldLimit(c.chunkPos());var envelope=new BoundingBox(w.x0(),w.y0(),w.z0(),w.x1(),w.y1(),w.z1());
        var exactStock=new HashMap<NativeStructureProtection.Survey.EvidenceKey,NativeStructureProtection.Survey.StockAuthority>();var resolved=survey.completeMineStockBoxes(MINE_STOCK_REACH,envelope,exactStock);if(resolved.isEmpty()||known.include(resolved.get()).isEmpty())return AdaptiveStockSurfaceStructure.Plan.unknown();
        var frozenStock=Map.copyOf(exactStock);var initialStock=known.all().stream().map(b->new BoundingBox(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ())).toList();
        try(var dryTerrain=new MineDryTerrainMemo(c)){
        for(int attempt=0;attempt<remaining;attempt++){
            var selected=MineModularAdmission.propose(c,source,host,family,canonical,known,biomeByQuart,!family.lowRoofMine(),dryTerrain,survey,initialStock,frozenStock);
            if(selected.status()==MineCavityPlanner.Status.NO_CANDIDATE&&!family.lowRoofMine()&&attempt+1<remaining){
                // A second, separately authored complete room profile is only
                // eligible after the original modular profile exhausted its
                // same-root candidates. This consumes the next existing
                // bounded attempt, and reuses exactly the sampled host memo.
                var reduced=lowRoofSource(c,source,family);
                if(reduced.isEmpty())return AdaptiveStockSurfaceStructure.Plan.unknown();
                source=reduced.get();family=family.lowRoofVariant();continue;
            }
            if(selected.status()!=MineCavityPlanner.Status.PROPOSED)return selected.status()==MineCavityPlanner.Status.UNKNOWN?AdaptiveStockSurfaceStructure.Plan.unknown():AdaptiveStockSurfaceStructure.Plan.absent();
            if(selected.layout().isGrade()){var ready=selected.prepared();return ready!=null&&ready.status()==AdaptiveStockSurfaceStructure.Status.COMPLETE&&ready.anchor().equals(selected.host())?ready:AdaptiveStockSurfaceStructure.Plan.unknown();}
            if(selected.prepared()!=null)return AdaptiveStockSurfaceStructure.Plan.unknown();
            var moved=selected.source();var layout=selected.layout();var routes=new ArrayList<SurfaceRoute>();
            for(var port:AdaptiveSurfacePiece.portsFor(family,layout)){var p=moved.getPosition().offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(port.local(),Mirror.NONE,moved.getRotation(),BlockPos.ZERO));routes.add(SurfaceRoute.adapt(c,p,moved.getRotation().rotate(port.direction())));}
            var piece=new AdaptiveSurfacePiece(c.structureTemplateManager(),moved,c.chunkPos(),family,routes,List.of(),List.of(),layout.wings(),List.of(),layout);
            if(!piece.validSurface())return AdaptiveStockSurfaceStructure.Plan.unknown();
            var plan=AdaptiveStockSurfaceStructure.Plan.complete(c,selected.host(),piece);var bounds=plan.protection().searchBounds();
            if(bounds.minX()<envelope.minX()||bounds.maxX()>envelope.maxX()||bounds.minZ()<envelope.minZ()||bounds.maxZ()>envelope.maxZ())return AdaptiveStockSurfaceStructure.Plan.unknown();
            var proof=plan.protection().modularPreflight(null);
            if(proof!=NativeStructureProtection.Verdict.CLEAR)return proof==NativeStructureProtection.Verdict.UNKNOWN?AdaptiveStockSurfaceStructure.Plan.unknown():AdaptiveStockSurfaceStructure.Plan.absent();
            var result=reserveWithSurvey(plan,family,survey);if(result.status()!=AdaptiveStockSurfaceStructure.Status.ABSENT)return result;
            if(attempt+1>=remaining)return AdaptiveStockSurfaceStructure.Plan.absent();
            var added=known.collect(survey,MINE_VERTICAL_STOCK,c.chunkPos());if(added.isEmpty())return AdaptiveStockSurfaceStructure.Plan.unknown();
            var hit=plan.protection().modularRigidHit(added.get());if(hit.isEmpty())return AdaptiveStockSurfaceStructure.Plan.unknown();if(!hit.get())return AdaptiveStockSurfaceStructure.Plan.absent();
        }
        return AdaptiveStockSurfaceStructure.Plan.absent();
        }
    }
    /** Certify the exact complete detached grade candidate before the search
     * freezes it. A known conflict may backtrack; uncertainty stops the attempt. */
    static MineGradeAdmission.Evaluation gradeCandidate(Structure.GenerationContext c,PoolElementStructurePiece source,BlockPos host,AdaptiveSurfacePiece.Family family,MineGradeLayout chosen,List<BoundingBox> frozen,MineModularAdmission.Known known,NativeStructureProtection.Survey survey,Map<BlockPos,Boolean> biomeByQuart,MineDryTerrainMemo dryTerrain,MineGradeAdmission admission){
        var unknown=MineGradeAdmission.Evaluation.rejected(AdaptiveStockSurfaceStructure.Plan.unknown());var absent=MineGradeAdmission.Evaluation.rejected(AdaptiveStockSurfaceStructure.Plan.absent());
        try{
            if(!family.lowRoofMine()||!dryTerrain.matches(c)||chosen==null)return unknown;
            var origin=source.getPosition();var turn=source.getRotation();var movedOrigin=chosen.origin();var movedHost=host.offset(movedOrigin.subtract(origin));var quart=new BlockPos(QuartPos.fromBlock(movedHost.getX()),QuartPos.fromBlock(movedHost.getY()),QuartPos.fromBlock(movedHost.getZ()));
            if(!Boolean.TRUE.equals(biomeByQuart.get(quart))||!MineModularLayout.mainHost(c.chunkPos(),movedOrigin,turn,1,11))return unknown;
            var moved=gradeSource(c,source,family,movedOrigin).orElse(null);if(moved==null)return unknown;var layout=MineModularLayout.fromGrade(chosen);var gradeFamily=family.gradeVariant();
            var w=MineModularLayout.worldLimit(c.chunkPos());var envelope=new BoundingBox(w.x0(),w.y0(),w.z0(),w.x1(),w.y1(),w.z1());
            var frozenKeys=new HashSet<String>();for(var b:frozen){admission.work().op();frozenKeys.add(Arrays.toString(AdaptiveSurfacePiece.array(b)));}var currentKeys=new HashSet<String>();for(var b:known.all()){admission.work().op();currentKeys.add(Arrays.toString(AdaptiveSurfacePiece.array(b)));}if(!frozenKeys.equals(currentKeys)||!admission.stockStable(survey.mineStockSnapshot(MINE_VERTICAL_STOCK).orElseThrow(),envelope))return unknown;
            var routes=new ArrayList<SurfaceRoute>();for(var port:AdaptiveSurfacePiece.portsFor(gradeFamily,layout)){admission.work().op();var p=moved.getPosition().offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(port.local(),Mirror.NONE,moved.getRotation(),BlockPos.ZERO));routes.add(SurfaceRoute.adapt(c,p,moved.getRotation().rotate(port.direction()),admission));}if(routes.stream().anyMatch(r->!r.external()))return absent;
            var piece=new AdaptiveSurfacePiece(c.structureTemplateManager(),moved,c.chunkPos(),gradeFamily,routes,List.of(),List.of(),layout.wings(),List.of(),layout,List.of(),admission,false);if(!piece.validSurface())return unknown;if(piece.getBoundingBox().minY()<dryTerrain.gradeWriteFloor().orElseThrow())return absent;
            var plan=new AdaptiveStockSurfaceStructure.Plan(AdaptiveStockSurfaceStructure.Status.COMPLETE,movedHost,piece,piece.protection(c,admission,false));var bounds=plan.protection().searchBounds();if(bounds.minX()<envelope.minX()||bounds.maxX()>envelope.maxX()||bounds.minZ()<envelope.minZ()||bounds.maxZ()>envelope.maxZ())return unknown;
            if(!plan.protection().captureMineSupportStock(frozen))return unknown;var proof=plan.protection().modularPreflight(dryTerrain);if(proof!=NativeStructureProtection.Verdict.CLEAR)return proof==NativeStructureProtection.Verdict.UNKNOWN?unknown:absent;
            var transfers=plan.protection().mineSupportTransfers(dryTerrain);if(transfers.isEmpty())return unknown;
            if(!transfers.get().isEmpty()){admission.transferPhase();piece=new AdaptiveSurfacePiece(c.structureTemplateManager(),moved,c.chunkPos(),gradeFamily,routes,List.of(),List.of(),layout.wings(),List.of(),layout,transfers.get(),admission,true);if(!piece.validSurface())return unknown;plan=new AdaptiveStockSurfaceStructure.Plan(AdaptiveStockSurfaceStructure.Status.COMPLETE,movedHost,piece,piece.protection(c,admission,true));proof=plan.protection().modularPreflight(dryTerrain);if(proof!=NativeStructureProtection.Verdict.CLEAR)return proof==NativeStructureProtection.Verdict.UNKNOWN?unknown:absent;}
            var protection=plan.protection();for(var e:new TreeMap<>(MINE_STOCK_REACH).entrySet()){var verdict=survey.checkMineStock(e.getKey(),protection.searchBounds(),e.getValue(),box->{admission.work().op();if(box.intersects(envelope)&&!frozenKeys.contains(Arrays.toString(AdaptiveSurfacePiece.array(box))))return NativeStructureProtection.Verdict.UNKNOWN;return protection.relation(box);},admission::observeStock);if(verdict!=NativeStructureProtection.Verdict.CLEAR)return verdict==NativeStructureProtection.Verdict.UNKNOWN?unknown:absent;}
            int higherBefore=admission.higherCount();var higher=survey.checkHigher("riftstrata:"+gradeFamily.id,protection.searchBounds(),plan.logicalBoxes(),box->{admission.work().op();return protection.relation(box);},admission::observeHigher);
            var cached=survey.cachedMineStockBoxes(MINE_VERTICAL_STOCK,envelope);if(cached.isEmpty()||!admission.stockStable(survey.mineStockSnapshot(MINE_VERTICAL_STOCK).orElseThrow(),envelope))return unknown;for(var b:cached.get()){admission.work().op();if(!frozenKeys.contains(Arrays.toString(AdaptiveSurfacePiece.array(b))))return unknown;}
            if(higher!=NativeStructureProtection.Verdict.CLEAR)return higher==NativeStructureProtection.Verdict.UNKNOWN||admission.higherCount()!=higherBefore?unknown:absent;
            return new MineGradeAdmission.Evaluation(plan,moved,layout);
        }catch(RuntimeException failure){return unknown;}
    }
    private static Optional<PoolElementStructurePiece> lowRoofSource(Structure.GenerationContext c,PoolElementStructurePiece source,AdaptiveSurfacePiece.Family family){
        try{
            if(!(source.getElement() instanceof SinglePoolElement single)||family.lowRoofMine()||!family.mineComplex()||source.getGroundLevelDelta()!=1
                    ||single.getProjection()!=StructureTemplatePool.Projection.RIGID)return Optional.empty();
            var ops=RegistryOps.create(JsonOps.INSTANCE,c.registryAccess());
            var raw=SinglePoolElement.CODEC.encodeStart(ops,single).result();
            if(raw.isEmpty()||!raw.get().isJsonObject())return Optional.empty();var data=raw.get().getAsJsonObject();
            if(!data.get("location").getAsString().equals(family.templateId())||!data.get("processors").getAsString().equals(family.processor())||!data.get("projection").getAsString().equals("rigid"))return Optional.empty();
            var low=family.lowRoofVariant();var copy=data.deepCopy();copy.addProperty("location",low.templateId());
            var replacement=SinglePoolElement.CODEC.parse(ops,copy).result().orElse(null);
            if(replacement==null||replacement.getProjection()!=StructureTemplatePool.Projection.RIGID||replacement.getGroundLevelDelta()!=1)return Optional.empty();
            var pos=source.getPosition();var turn=source.getRotation();var old=source.getBoundingBox();var box=replacement.getBoundingBox(c.structureTemplateManager(),pos,turn);
            if(old.getYSpan()!=12||!Arrays.equals(AdaptiveSurfacePiece.array(box),new int[]{old.minX(),old.minY(),old.minZ(),old.maxX(),old.maxY()-1,old.maxZ()}))return Optional.empty();
            return Optional.of(new PoolElementStructurePiece(c.structureTemplateManager(),replacement,pos,1,turn,box));
        }catch(RuntimeException unavailable){return Optional.empty();}
    }
    /** Exact new fixed profile alias. The original 19-wide native anchor
     * remains the selected host identity, while the actual authored root
     * template is its independently authored 10-wide west body. */
    static Optional<PoolElementStructurePiece> gradeSource(Structure.GenerationContext c,PoolElementStructurePiece source,AdaptiveSurfacePiece.Family family,BlockPos position){
        try{
            if(!(source.getElement() instanceof SinglePoolElement single)||!family.lowRoofMine()||source.getGroundLevelDelta()!=1||single.getProjection()!=StructureTemplatePool.Projection.RIGID)return Optional.empty();
            var ops=RegistryOps.create(JsonOps.INSTANCE,c.registryAccess());var raw=SinglePoolElement.CODEC.encodeStart(ops,single).result();
            if(raw.isEmpty()||!raw.get().isJsonObject())return Optional.empty();var data=raw.get().getAsJsonObject();
            if(!data.get("location").getAsString().equals(family.templateId())||!data.get("processors").getAsString().equals(family.processor())||!data.get("projection").getAsString().equals("rigid"))return Optional.empty();
            var grade=family.gradeVariant();var copy=data.deepCopy();copy.addProperty("location",grade.templateId());var replacement=SinglePoolElement.CODEC.parse(ops,copy).result().orElse(null);
            if(replacement==null||replacement.getProjection()!=StructureTemplatePool.Projection.RIGID||replacement.getGroundLevelDelta()!=1)return Optional.empty();
            var turn=source.getRotation();var box=replacement.getBoundingBox(c.structureTemplateManager(),position,turn);
            var far=position.offset(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(new BlockPos(9,10,22),net.minecraft.world.level.block.Mirror.NONE,turn,BlockPos.ZERO));
            if(!Arrays.equals(AdaptiveSurfacePiece.array(box),AdaptiveSurfacePiece.array(BoundingBox.fromCorners(position,far))))return Optional.empty();
            return Optional.of(new PoolElementStructurePiece(c.structureTemplateManager(),replacement,position,1,turn,box));
        }catch(RuntimeException unavailable){return Optional.empty();}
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
                routes.add(SurfaceRoute.adaptCourt(c,p,source.getRotation().rotate(port.direction())));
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
            for(var e:new TreeMap<>(MINE_STOCK_REACH).entrySet()){
                var result=family.mineComplex()?survey.checkMineStock(e.getKey(),protection.searchBounds(),e.getValue(),protection::relation)
                        :survey.checkStock(e.getKey(),protection.searchBounds(),e.getValue(),protection::relation);
                if(result!=NativeStructureProtection.Verdict.CLEAR)return result==NativeStructureProtection.Verdict.CONFLICT?AdaptiveStockSurfaceStructure.Plan.absent():AdaptiveStockSurfaceStructure.Plan.unknown();
            }
            String own=family.waystation()?"riftstrata:ancient_waystations":family.ice()?"riftstrata:full_ice_temple":"riftstrata:"+family.id;
            var result=survey.checkHigher(own,protection.searchBounds(),plan.logicalBoxes(),protection::relation);
            if(result!=NativeStructureProtection.Verdict.CLEAR)return result==NativeStructureProtection.Verdict.CONFLICT?AdaptiveStockSurfaceStructure.Plan.absent():AdaptiveStockSurfaceStructure.Plan.unknown();
            return plan;
        }catch(RuntimeException unavailable){return AdaptiveStockSurfaceStructure.Plan.unknown();}
    }
}
