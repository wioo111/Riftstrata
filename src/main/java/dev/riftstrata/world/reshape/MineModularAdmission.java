package dev.riftstrata.world.reshape;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pools.*;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;

/** Bounded modular candidate construction from the existing native admission
 * memo. This cannot grant native clearance. All existing actual route,
 * support, stock and higher-priority checks are run by the caller. */
final class MineModularAdmission {
    private MineModularAdmission(){}
    /** Monotonic exact stationary geometry from existing native memo only. */
    static final class Known {
        private final TreeMap<String,BoundingBox> boxes=new TreeMap<>();
        Optional<List<BoundingBox>> collect(NativeStructureProtection.Survey survey,Set<String> ids,ChunkPos root){
            var w=MineModularLayout.worldLimit(root);var found=survey.cachedMineStockBoxes(ids,new BoundingBox(w.x0(),w.y0(),w.z0(),w.x1(),w.y1(),w.z1()));if(found.isEmpty())return Optional.empty();
            return include(found.get());
        }
        Optional<List<BoundingBox>> include(List<BoundingBox> found){
            var added=new ArrayList<BoundingBox>();for(var b:found){String k=Arrays.toString(AdaptiveSurfacePiece.array(b));if(!boxes.containsKey(k)){if(boxes.size()>=MAX_STOCK)return Optional.empty();boxes.put(k,b);added.add(b);}}
            return Optional.of(List.copyOf(added));
        }
        List<BoundingBox> all(){return List.copyOf(boxes.values());}
    }
    record Proposal(Status status,PoolElementStructurePiece source,BlockPos host,MineModularLayout layout,AdaptiveStockSurfaceStructure.Plan prepared){Proposal(Status status,PoolElementStructurePiece source,BlockPos host,MineModularLayout layout){this(status,source,host,layout,null);}}
    private record Selection(BlockPos origin,BlockPos host,List<MineNetworkWing> wings,List<MineModularLayout.Link> links){}
    private static Point point(BlockPos p){return new Point(p.getX(),p.getY(),p.getZ());}
    private static BlockPos pos(Point p){return new BlockPos(p.x(),p.y(),p.z());}
    private static Box box(BoundingBox b){return new Box(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ());}
    private static Box local(Box w,BlockPos origin,Rotation turn){
        var inv=MineModularLayout.inverse(turn);var a=MineModularLayout.vector(new BlockPos(w.x0()-origin.getX(),w.y0()-origin.getY(),w.z0()-origin.getZ()),inv);var b=MineModularLayout.vector(new BlockPos(w.x1()-origin.getX(),w.y1()-origin.getY(),w.z1()-origin.getZ()),inv);
        return new Box(Math.min(a.x(),b.x()),Math.min(a.y(),b.y()),Math.min(a.z(),b.z()),Math.max(a.x(),b.x()),Math.max(a.y(),b.y()),Math.max(a.z(),b.z()));
    }
    private static Box domain(List<Box> parts,Box limit,int ceiling){
        int x0=Integer.MAX_VALUE,y0=Integer.MAX_VALUE,z0=Integer.MAX_VALUE,x1=Integer.MIN_VALUE,y1=Integer.MIN_VALUE,z1=Integer.MIN_VALUE;
        for(var b:parts){x0=Math.min(x0,b.x0());y0=Math.min(y0,b.y0());z0=Math.min(z0,b.z0());x1=Math.max(x1,b.x1());y1=Math.max(y1,b.y1());z1=Math.max(z1,b.z1());}
        return new Box(limit.x0()-x0,limit.y0()-y0,limit.z0()-z0,limit.x1()-x1,Math.min(limit.y1()-y1,ceiling),limit.z1()-z1);
    }
    private static BlockPos quart(BlockPos p){return new BlockPos(QuartPos.fromBlock(p.getX()),QuartPos.fromBlock(p.getY()),QuartPos.fromBlock(p.getZ()));}
    /** Exactly bounded static obstacle index: no world query, every insertion
     * and candidate box test charged to the same continuation budget. */
    private static final class Obstacles {
        private final Map<Long,List<Box>> tiles=new HashMap<>();private final Set<Point> linkCells=new HashSet<>();private final ContinuationBudget budget;
        Obstacles(List<Box> boxes,Box limit,ContinuationBudget budget){this.budget=budget;
            for(var b:boxes){budget.op();var x=intersect(b,limit);if(x.isEmpty())continue;var a=x.get();
                for(int cx=a.x0()>>4;cx<=a.x1()>>4;cx++)for(int cz=a.z0()>>4;cz<=a.z1()>>4;cz++){budget.op();tiles.computeIfAbsent(ChunkPos.asLong(cx,cz),k->new ArrayList<>()).add(a);}}
        }
        boolean blocked(Point p){budget.op();if(linkCells.contains(p))return true;var rows=tiles.get(ChunkPos.asLong(p.x()>>4,p.z()>>4));if(rows!=null)for(var b:rows){budget.op();if(b.contains(p))return true;}return false;}
        boolean add(MineConnectorPlanner.Route r){for(var c:r.cells()){budget.op();if(!linkCells.add(c.pos()))return false;}return true;}
    }
    private static int worldNormal(int normal,Rotation turn){
        var direction=turn.rotate(switch(normal){case 0->Direction.EAST;case 1->Direction.WEST;case 2->Direction.SOUTH;case 3->Direction.NORTH;default->throw new IllegalArgumentException("port normal");});
        return switch(direction){case EAST->0;case WEST->1;case SOUTH->2;case NORTH->3;default->throw new IllegalArgumentException("horizontal port");};
    }
    private static Point worldPort(Point local,BlockPos origin,Rotation turn,Point moved){
        return MineModularLayout.add(MineModularLayout.add(point(origin),MineModularLayout.vector(pos(local),turn)),moved);
    }
    /** Pure partial geometry only. Existing actual source aperture identity,
     * full typed connector, support/stock/higher and route checks are still
     * mandatory on the complete candidate. Never query a native world. */
    private static boolean partialEndpoints(List<Unit> units,List<Box> stock,Obstacles[] memo,Box limit,BlockPos origin,Rotation turn,Map<String,Point> placed,ContinuationBudget budget){
        var ready=new ArrayList<MineModularLayout.LinkSpec>();
        if(placed.isEmpty()||placed.size()>units.size())throw new IllegalArgumentException("partial unit count");
        var latest=units.get(placed.size()-1).id();if(!placed.containsKey(latest))throw new IllegalArgumentException("partial unit order");
        for(var spec:MineModularLayout.linkSpecs()){
            budget.op();if((latest.equals(spec.source())||latest.equals(spec.target()))&&placed.containsKey(spec.source())&&placed.containsKey(spec.target()))ready.add(spec);
        }
        if(ready.isEmpty())return true;
        if(memo[0]==null)memo[0]=new Obstacles(stock,limit,budget);
        var bodies=new ArrayList<Box>();for(var u:units){
            budget.op();var moved=placed.get(u.id());if(moved==null)continue;
            for(var body:u.parts()){budget.op();bodies.add(body.translate(moved));}
        }
        java.util.function.Predicate<Point> blocked=p->{
            if(memo[0].blocked(p))return true;
            for(var box:bodies){budget.op();if(box.contains(p))return true;}
            return false;
        };
        for(var spec:ready){
            budget.op();int normal=worldNormal(spec.normal(),turn);
            var exit=worldPort(spec.exit(),origin,turn,placed.get(spec.source()));var entry=worldPort(spec.entry(),origin,turn,placed.get(spec.target()));
            if(!MineConnectorPlanner.possibleEndpoints(exit,entry,normal,normal,limit,blocked,budget))return false;
        }
        return true;
    }
    static Proposal propose(Structure.GenerationContext c,PoolElementStructurePiece source,BlockPos host,AdaptiveSurfacePiece.Family family,List<MineNetworkWing> canonical,Known known,Map<BlockPos,Boolean> biomeByQuart,boolean allowHostQueries,MineDryTerrainMemo dryTerrain,NativeStructureProtection.Survey survey,List<BoundingBox> initialStock,Map<NativeStructureProtection.Survey.EvidenceKey,NativeStructureProtection.Survey.StockAuthority> frozenStock){
        try{
            if(!family.mineComplex()||!MineNetworkWing.exact(canonical,family.mineArm())||c.heightAccessor().getMinBuildHeight()!=-64||c.heightAccessor().getMaxBuildHeight()!=320||known.all().isEmpty())return new Proposal(Status.UNKNOWN,null,null,null);
            var origin=source.getPosition();var turn=source.getRotation();var bb=source.getBoundingBox();
            if(bb.getYSpan()!=family.size.getY()||family.lowRoofMine()==allowHostQueries)return new Proposal(Status.UNKNOWN,null,null,null);
            if(host.getX()!=bb.minX()+(bb.maxX()-bb.minX())/2||host.getZ()!=bb.minZ()+(bb.maxZ()-bb.minZ())/2||host.getY()-origin.getY()!=1||source.getGroundLevelDelta()!=1||host.getY()<-29||host.getY()>-12)return new Proposal(Status.UNKNOWN,null,null,null);
            var root=c.chunkPos();var limit=MineModularLayout.worldLimit(root);var grouped=new LinkedHashMap<String,List<Box>>();for(String n:MineModularLayout.ORDER)grouped.put(n,new ArrayList<>());grouped.get("NORTH").add(box(bb));
            for(var wing:canonical){var g=MineModularLayout.group(wing.asset());grouped.get(g).add(box(wing.bounds(origin,turn)));}
            var near=new HashMap<String,Set<String>>();var guides=new HashMap<String,List<PortGuide>>();
            for(String n:MineModularLayout.ORDER){near.put(n,new TreeSet<>());guides.put(n,new ArrayList<>());}
            for(var link:MineModularLayout.linkSpecs()){
                near.get(link.source()).add(link.target());near.get(link.target()).add(link.source());
                int normal=worldNormal(link.normal(),turn),gap=MineConnectorPlanner.turnGapPreference();
                var delta=switch(normal){case 0->new Point(gap,0,0);case 1->new Point(-gap,0,0);case 2->new Point(0,0,gap);case 3->new Point(0,0,-gap);default->throw new IllegalArgumentException("port normal");};
                guides.get(link.target()).add(new PortGuide(link.source(),delta));
                guides.get(link.source()).add(new PortGuide(link.target(),new Point(-delta.x(),0,-delta.z())));
            }
            var units=new ArrayList<Unit>();var hostDomain=new Box(root.getMinBlockX()-host.getX(),-29-host.getY(),root.getMinBlockZ()-host.getZ(),root.getMaxBlockX()-host.getX(),-12-host.getY(),root.getMaxBlockZ()-host.getZ());
            for(String id:MineModularLayout.ORDER){var parts=grouped.get(id);var d=domain(parts,limit,-13-origin.getY());if(id.equals("NORTH")){var allowed=intersect(d,hostDomain);if(allowed.isEmpty())return new Proposal(Status.NO_CANDIDATE,null,null,null);d=allowed.get();}units.add(new Unit(id,parts,d,List.copyOf(near.get(id)),List.of(),guides.get(id)));}
            // Exact bounded native host quart samples once per distinct quart,
            // outside the pure LinkGate. Reuse prior rigid eligibility memo.
            var anchorDomain=units.get(0).domain();int queries=0;
            for(int qx=QuartPos.fromBlock(host.getX()+anchorDomain.x0());qx<=QuartPos.fromBlock(host.getX()+anchorDomain.x1());qx++)for(int qy=QuartPos.fromBlock(host.getY()+anchorDomain.y0());qy<=QuartPos.fromBlock(host.getY()+anchorDomain.y1());qy++)for(int qz=QuartPos.fromBlock(host.getZ()+anchorDomain.z0());qz<=QuartPos.fromBlock(host.getZ()+anchorDomain.z1());qz++){
                var q=new BlockPos(qx,qy,qz);if(!biomeByQuart.containsKey(q)){if(!allowHostQueries||++queries>96)return new Proposal(Status.UNKNOWN,null,null,null);biomeByQuart.put(q,c.validBiome().test(c.biomeSource().getNoiseBiome(qx,qy,qz,c.randomState().sampler())));}}
            // Use the exact already sampled host memo before any cavity
            // representative quota. A false quart cannot consume a slot,
            // and any absent memo outcome fails closed rather than querying.
            var eligibleHostQuarts=new ArrayList<Box>();
            for(int qx=QuartPos.fromBlock(host.getX()+anchorDomain.x0());qx<=QuartPos.fromBlock(host.getX()+anchorDomain.x1());qx++)for(int qy=QuartPos.fromBlock(host.getY()+anchorDomain.y0());qy<=QuartPos.fromBlock(host.getY()+anchorDomain.y1());qy++)for(int qz=QuartPos.fromBlock(host.getZ()+anchorDomain.z0());qz<=QuartPos.fromBlock(host.getZ()+anchorDomain.z1());qz++){
                var q=new BlockPos(qx,qy,qz);if(!biomeByQuart.containsKey(q))return new Proposal(Status.UNKNOWN,null,null,null);
                if(!Boolean.TRUE.equals(biomeByQuart.get(q)))continue;
                var lower=new BlockPos(QuartPos.toBlock(qx)-host.getX(),QuartPos.toBlock(qy)-host.getY(),QuartPos.toBlock(qz)-host.getZ());
                var box=new Box(lower.getX(),lower.getY(),lower.getZ(),lower.getX()+3,lower.getY()+3,lower.getZ()+3);
                var hit=intersect(anchorDomain,box);if(hit.isPresent())eligibleHostQuarts.add(hit.get());
            }
            if(eligibleHostQuarts.isEmpty())return new Proposal(Status.NO_CANDIDATE,null,null,null);
            var northUnit=units.get(0);units.set(0,new Unit(northUnit.id(),northUnit.parts(),northUnit.domain(),northUnit.neighbours(),eligibleHostQuarts,northUnit.guides()));
            var stock=known.all().stream().map(MineModularAdmission::box).toList();var picked=new Selection[1];var partialStock=new Obstacles[1];
            // Only the existing second low-profile attempt may consider V3.
            // Exhaust exact old rigid NORTH host space before any split-body
            // choice. Unknown/cap never becomes clearance or a third attempt.
            var gradeWork=new MineGradeCavity.Work();
            if(family.lowRoofMine()){
                var oldNorth=new MineGradeCavity(northUnit.parts(),stock,northUnit.domain(),eligibleHostQuarts,gradeWork);
                if(oldNorth.nearest(new Point(0,0,0),Set.of(),true).isEmpty()){
                    if(c.chunkGenerator().getSeaLevel()!=63)return new Proposal(Status.UNKNOWN,null,null,null);
                    if(dryTerrain==null||!dryTerrain.matches(c))return new Proposal(Status.UNKNOWN,null,null,null);
                    var frozen=initialStock;
                    if(!frozen.stream().map(b->Arrays.toString(AdaptiveSurfacePiece.array(b))).toList().equals(known.all().stream().map(b->Arrays.toString(AdaptiveSurfacePiece.array(b))).toList()))return new Proposal(Status.UNKNOWN,null,null,null);
                    var admission=new MineGradeAdmission(c,dryTerrain,(candidate,gate)->AdaptiveBuriedSites.gradeCandidate(c,source,host,family,candidate,frozen,known,survey,biomeByQuart,dryTerrain,gate),frozenStock);
                    var grade=MineGradeSolver.solve(family.mineArm(),root,origin,turn,stock,northUnit.domain(),eligibleHostQuarts,gradeWork,dryTerrain,admission);
                    if(grade.status()!=Status.PROPOSED||grade.layout()==null)return new Proposal(Status.UNKNOWN,null,null,null);
                    var accepted=admission.consume(grade.layout());return new Proposal(Status.PROPOSED,accepted.source(),accepted.plan().anchor(),accepted.layout(),accepted.plan());
                }
            }
            var outcome=plan(units,stock,(placed,complete,budget)->{
                budget.op();var north=placed.get("NORTH");if(north==null)return Status.UNKNOWN;var movedHost=host.offset(pos(north));if(!Boolean.TRUE.equals(biomeByQuart.get(quart(movedHost))))return Status.NO_CANDIDATE;
                if(!complete)return partialEndpoints(units,stock,partialStock,limit,origin,turn,placed,budget)?Status.PROPOSED:Status.NO_CANDIDATE;var movedOrigin=origin.offset(pos(north));if(!MineModularLayout.mainHost(root,movedOrigin,turn,1,family.size.getY()))return Status.NO_CANDIDATE;
                var d=new HashMap<String,Point>();for(String g:MineModularLayout.ORDER){budget.op();d.put(g,MineModularLayout.vector(pos(MineModularLayout.subtract(placed.get(g),north)),MineModularLayout.inverse(turn)));}
                var wings=new ArrayList<MineNetworkWing>();var localBody=new ArrayList<Box>();localBody.add(new Box(0,0,0,18,family.size.getY()-1,22));
                for(var wing:canonical){budget.op();var shift=d.get(MineModularLayout.group(wing.asset()));var at=wing.offset().offset(pos(shift));var moved=new MineNetworkWing(wing.asset(),at,wing.size());wings.add(moved);localBody.add(MineModularLayout.box(at,wing.size()));}
                var localLimit=MineModularLayout.localLimit(root,movedOrigin,turn);var obstacles=new ArrayList<Box>(localBody);for(var b:stock){budget.op();obstacles.add(local(b,movedOrigin,turn));}
                var occupied=new Obstacles(obstacles,localLimit,budget);var links=new ArrayList<MineModularLayout.Link>();
                for(var spec:MineModularLayout.linkSpecs()){
                    budget.op();var exit=MineModularLayout.add(spec.exit(),d.get(spec.source()));var entry=MineModularLayout.add(spec.entry(),d.get(spec.target()));
                    var path=MineConnectorPlanner.plan(exit,entry,spec.normal(),spec.normal(),localLimit,occupied::blocked,budget);if(path.status()!=Status.PROPOSED)return path.status();if(!occupied.add(path.route()))return Status.NO_CANDIDATE;
                    links.add(new MineModularLayout.Link(spec.connector(),path.route().feet()));
                }
                picked[0]=new Selection(movedOrigin,movedHost,List.copyOf(wings),List.copyOf(links));return Status.PROPOSED;
            },gradeWork.operations(),gradeWork.peak());
            if(outcome.status()!=Status.PROPOSED||picked[0]==null)return new Proposal(outcome.status()==Status.PROPOSED?Status.UNKNOWN:outcome.status(),null,null,null);
            var s=picked[0]; // only one final typed validation, no per-branch budget reset
            var layout=MineModularLayout.make(family.mineArm(),family.size.getY(),s.wings(),s.links(),root,s.origin(),turn).orElse(null);if(layout==null)return new Proposal(Status.UNKNOWN,null,null,null);
            var element=source.getElement();var movedBox=element.getBoundingBox(c.structureTemplateManager(),s.origin(),turn);var shift=s.origin().subtract(origin);
            if(!Arrays.equals(AdaptiveSurfacePiece.array(movedBox),new int[]{bb.minX()+shift.getX(),bb.minY()+shift.getY(),bb.minZ()+shift.getZ(),bb.maxX()+shift.getX(),bb.maxY()+shift.getY(),bb.maxZ()+shift.getZ()}))return new Proposal(Status.UNKNOWN,null,null,null);
            var moved=new PoolElementStructurePiece(c.structureTemplateManager(),element,s.origin(),source.getGroundLevelDelta(),turn,movedBox);
            return new Proposal(Status.PROPOSED,moved,s.host(),layout);
        }catch(RuntimeException unavailable){return new Proposal(Status.UNKNOWN,null,null,null);}
    }
}
