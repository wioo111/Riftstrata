package dev.riftstrata.world.wildlife;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import dev.riftstrata.world.badlands.BadlandsProductionTown;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Native existing settlement grave markers, not a global or distant structure search. */
final class SteleGraveGoal extends Goal {
    private static final ResourceLocation SETTLEMENT = new ResourceLocation("riftstrata","wild_badlands_settlement");
    private static final BlockPos[] MARKERS = {
        new BlockPos(15,8,26),new BlockPos(18,8,26),new BlockPos(15,8,29),new BlockPos(18,8,29)
    };
    // Exact modern cemetery marker stacks from the production source. Anchor
    // at upper marker y43: the existing grave-side stands are one block below.
    private record ModernGrave(BlockPos upper,Block base,Block lower,Block upperBlock) {}
    private static final List<ModernGrave> MODERN_MARKERS = List.of(
        new ModernGrave(new BlockPos(52,43,71),Blocks.COARSE_DIRT,Blocks.TUFF,Blocks.TUFF),
        new ModernGrave(new BlockPos(55,43,71),Blocks.COARSE_DIRT,Blocks.MOSSY_COBBLESTONE,Blocks.MOSSY_COBBLESTONE),
        new ModernGrave(new BlockPos(52,43,76),Blocks.MUD_BRICKS,Blocks.COBBLESTONE_WALL,Blocks.MOSSY_COBBLESTONE),
        new ModernGrave(new BlockPos(55,43,76),Blocks.COARSE_DIRT,Blocks.TUFF,Blocks.TUFF),
        new ModernGrave(new BlockPos(52,43,81),Blocks.COARSE_DIRT,Blocks.MOSSY_COBBLESTONE,Blocks.MOSSY_COBBLESTONE),
        new ModernGrave(new BlockPos(56,43,81),Blocks.COARSE_DIRT,Blocks.STONE_BRICKS,Blocks.STONE_BRICKS),
        new ModernGrave(new BlockPos(54,43,86),Blocks.COARSE_DIRT,Blocks.TUFF,Blocks.TUFF),
        new ModernGrave(new BlockPos(58,43,85),Blocks.COARSE_DIRT,Blocks.MOSSY_COBBLESTONE_WALL,Blocks.TUFF));
    private record GraveMarker(BlockPos pos,BadlandsProductionTown.Instance owner,ModernGrave authored) {}
    private final SteleBearer bearer;
    private long nextScan, until, lastProgress;
    private Vec3 progressPosition;
    private int progressNode;
    private Path planned;
    private BlockPos stand;
    private GraveMarker marker;
    private long validateOwnershipAt;
    private LevelChunk markerChunk,standChunk;
    private record GraveStand(GraveMarker marker, BlockPos stand) {}
    SteleGraveGoal(SteleBearer bearer) {
        this.bearer=bearer;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));
    }
    @Override public boolean canUse() {
        if (!(bearer.level() instanceof ServerLevel level) || bearer.getTarget()!=null
                || level.getGameTime()<nextScan || !bearer.onGround()) return false;
        nextScan=level.getGameTime()+100 + Math.floorMod(bearer.getId(),20);
        planned=null;stand=null;marker=null;
        // Only a local witness can supply a modern town. Reuse its bounded
        // per-admission chunk identity queries across all eight marker/stand rows.
        var ownedChunks=new HashMap<ChunkPos,Optional<BadlandsProductionTown.Instance>>();
        var markers=loadedMarkers(level,ownedChunks);
        if(markers.isEmpty())return false; // don't invent a distant grave; let old wandering continue
        // Two seekers can approach the same grave from opposite sides. 14+5+sqrt(5)+5+14 < 41.
        var neighbours=level.getEntitiesOfClass(SteleBearer.class,bearer.getBoundingBox().inflate(41),
                e->e!=bearer && e.isAlive());
        List<GraveStand> options=new ArrayList<>();
        // The original 2-cell centers can be too close to the actual grave wall
        // for the 1.05-wide body. Admit a short fixed set of genuine outer approaches.
        for(GraveMarker grave:markers) for(Direction d:Direction.Plane.HORIZONTAL) {
            BlockPos mark=grave.pos();
            Direction side=d.getClockWise();
            for(BlockPos p:List.of(mark.relative(d,2).below(),mark.relative(d,3).relative(side).below(),
                    mark.relative(d,3).relative(side.getOpposite()).below(),mark.relative(d,5).below())){
                if(grave.owner()!=null&&!ownerAt(level,p,ownedChunks).filter(grave.owner()::equals).isPresent())continue;
                if(!(grave.owner()==null?clearStand(level,p):clearModernStand(level,p)) || options.stream().anyMatch(o->o.stand().equals(p))
                        || neighbours.stream().anyMatch(e->occupiedOrReserved(e,p)))continue;
                options.add(new GraveStand(grave,p));
            }
        }
        options.sort(Comparator.comparingDouble(o->bearer.distanceToSqr(Vec3.atBottomCenterOf(o.stand()))));
        // Real vanilla path attempts: maximum two. A blocked route rests, never teleports.
        for(int i=0;i<Math.min(2,options.size());i++) {
            GraveStand option=options.get(i); BlockPos p=option.stand();
            if(atStand(level,p,1.2)){stand=p;marker=option.marker();return true;}
            Path path=bearer.getNavigation().createPath(p,0);
            if(path!=null && path.canReach()){stand=p;marker=option.marker();planned=path;return true;}
        }
        // Actual site encountered but blocked: reserve a short truly stationary rest.
        stand=bearer.blockPosition();return true;
    }
    @Override public void start() {
        long now=bearer.level().getGameTime();
        until=now+120; // stationary rest, not the travel budget
        if(planned!=null){
            // The 1.05-wide bearer moves slowly around the grave walls. Give
            // an actual native path a bounded node-proportional travel allowance.
            until=now+Mth.clamp(120+40*planned.getNodeCount(),200,600);
            lastProgress=now;
            progressPosition=bearer.position();
            progressNode=planned.getNextNodeIndex();
            if(!bearer.getNavigation().moveTo(planned,.66)){
                marker=null;stand=bearer.blockPosition();planned=null;until=now+120;
            }
        }
        if(planned==null)bearer.getNavigation().stop();
        bearer.graveStand=marker==null?null:stand;
    }
    @Override public boolean canContinueToUse() {
        return stand!=null && bearer.getTarget()==null && bearer.isAlive() && bearer.level().getGameTime()<until
                && bearer.level().hasChunkAt(stand)
                && (marker==null || (bearer.level() instanceof ServerLevel level && activeMarker(level)
                && (marker.owner()==null?clearStand(level,stand):clearModernStand(level,stand)) && (planned!=null || atStand(level,stand,2.25))));
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick() {
        if(stand==null)return;
        // Only actual arrival starts the full 120-tick stationary vigil.
        // If native navigation ends early or neither nodes nor actual position
        // progress for 90 ticks, release rather than hold a blocked grave.
        if(marker!=null && planned!=null){
            long now=bearer.level().getGameTime();
            if((bearer.level() instanceof ServerLevel level && atStand(level,stand,1.2)) || completedNearby()){
                bearer.getNavigation().stop();planned=null;until=now+120;
            }else{
                Path current=bearer.getNavigation().getPath();
                if((current==planned && current.getNextNodeIndex()>progressNode)
                        || bearer.position().distanceToSqr(progressPosition)>=.1225){
                    progressPosition=bearer.position();lastProgress=now;
                    if(current==planned)progressNode=current.getNextNodeIndex();
                }
                if(bearer.getNavigation().isDone() || now-lastProgress>=90){
                    bearer.getNavigation().stop();
                    bearer.graveStand=null;marker=null;planned=null;stand=bearer.blockPosition();
                    until=Math.min(until,now+20);return;
                }
            }
        }
        // Stop rather than contend with another bearer's just-arrived body.
        if(bearer.tickCount%10==0 && bearer.level() instanceof ServerLevel level &&
                !level.getEntitiesOfClass(SteleBearer.class,new net.minecraft.world.phys.AABB(stand).inflate(1.4,1,1.4),
                    e->e!=bearer && e.isAlive()).isEmpty()){
            bearer.getNavigation().stop();bearer.graveStand=null;
            marker=null;planned=null;stand=bearer.blockPosition();until=Math.min(until,level.getGameTime()+20);
        }
        // Do not pre-empt a still-travelling path simply because it passes over
        // a nominal stand at the wrong floor or while airborne.
        if(planned==null)bearer.getNavigation().stop();
    }
    private boolean completedNearby(){
        // Vanilla targets the path node with a width-dependent body offset,
        // not always the nominal block center. Only actual path completion
        // at the exact intended end node may accept that small discrepancy.
        if(!planned.canReach() || !planned.isDone() || planned.getEndNode()==null
                || !planned.getEndNode().asBlockPos().equals(stand)
                || !(bearer.level() instanceof ServerLevel level))return false;
        return atStand(level,stand,2.25);
    }

    private boolean atStand(ServerLevel level,BlockPos at,double maxDistanceSqr){
        // A nearby coordinate is not a stationary vigil if on another floor,
        // in mid-air, outside the border, or intersecting an actual obstacle.
        if(!bearer.onGround() || Math.abs(bearer.getY()-at.getY())>.25
                || bearer.distanceToSqr(Vec3.atBottomCenterOf(at))>maxDistanceSqr)return false;
        var body=bearer.getBoundingBox();
        return level.hasChunksAt(Mth.floor(body.minX),Mth.floor(body.minZ),Mth.floor(body.maxX),Mth.floor(body.maxZ))
                && level.getWorldBorder().isWithinBounds(body) && level.noCollision(bearer,body);
    }
    @Override public void stop(){
        // A completed vigil must release MOVE long enough for the existing native stroll.
        // Combat, invalid footing/marker, and abandoned navigation retain their original retry.
        if(bearer.level() instanceof ServerLevel level && bearer.isAlive() && bearer.getTarget()==null
                && marker!=null && stand!=null && planned==null && level.getGameTime()>=until
                && atStand(level,stand,2.25) && activeMarker(level) && (marker.owner()==null?clearStand(level,stand):clearModernStand(level,stand))){
            long now=level.getGameTime();
            nextScan=Math.max(nextScan,now+160+Math.floorMod(bearer.getId(),20));
        }
        bearer.getNavigation().stop();planned=null;stand=null;marker=null;bearer.graveStand=null;progressPosition=null;
        markerChunk=null;standChunk=null;validateOwnershipAt=0;
    }
    private static Optional<BadlandsProductionTown.Instance> ownerAt(ServerLevel level,BlockPos p,
            Map<ChunkPos,Optional<BadlandsProductionTown.Instance>> cache){
        return cache.computeIfAbsent(new ChunkPos(p),key->{
            var chunk=level.getChunkSource().getChunkNow(key.x,key.z);
            return chunk==null?Optional.empty():BadlandsProductionTown.loadedInstance(level,chunk);
        });
    }
    private List<GraveMarker> loadedMarkers(ServerLevel level,Map<ChunkPos,Optional<BadlandsProductionTown.Instance>> cache){
        var out=new ArrayList<GraveMarker>();var chunks=level.getChunkSource();
        var owner=ownerAt(level,bearer.blockPosition(),cache);
        if(owner.isPresent()){
            var town=owner.get();
            for(var authored:MODERN_MARKERS){
                BlockPos pos=town.world(authored.upper());
                if(bearer.distanceToSqr(Vec3.atCenterOf(pos))>196
                    ||!ownerAt(level,pos,cache).filter(town::equals).isPresent())continue;
                var marker=new GraveMarker(pos,town,authored);
                if(validModernBlocks(level,marker))out.add(marker);
            }
        }
        // Legacy compact jigsaw records retain their original <=8 native
        // root guard, exact old marker signature and local 3x3 reference probe.
        var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(SETTLEMENT);
        if(structure==null)return out;
        var roots=new HashSet<Long>();
        ChunkPos center=bearer.chunkPosition();
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
            var c=chunks.getChunkNow(center.x+dx,center.z+dz);if(c==null)continue;
            if(c.getStartForStructure(structure)!=null)roots.add(c.getPos().toLong());
            var refs=c.getReferencesForStructure(structure);if(refs.size()>8)continue;
            for(var it=refs.iterator();it.hasNext();)roots.add(it.nextLong());
        }
        if(roots.size()>16)return out;
        for(long ref:roots){
            var c=chunks.getChunkNow(ChunkPos.getX(ref),ChunkPos.getZ(ref));if(c==null)continue;
            var start=c.getStartForStructure(structure);
            if(start==null || !start.isValid() || start.getPieces().size()>8)continue;
            for(var raw:start.getPieces()){
                if(!(raw instanceof PoolElementStructurePiece piece))continue;
                for(BlockPos local:MARKERS){
                    BlockPos mark=piece.getPosition().offset(StructureTemplate.transform(local,Mirror.NONE,piece.getRotation(),BlockPos.ZERO));
                    if(!piece.getBoundingBox().isInside(mark) || bearer.distanceToSqr(Vec3.atCenterOf(mark))>196
                            || !level.hasChunkAt(mark))continue;
                    // Exact real current grave material signature from the production settlement template.
                    if(validLegacyMarker(level,mark))out.add(new GraveMarker(mark,null,null));
                }
            }
        }
        return out;
    }
    private static boolean occupiedOrReserved(SteleBearer other,BlockPos p) {
        return other.distanceToSqr(Vec3.atBottomCenterOf(p))<5.0
                || (other.graveStand!=null && other.graveStand.distSqr(p)<5.0);
    }
    private static boolean validLegacyMarker(ServerLevel level,BlockPos mark) {
        return level.hasChunkAt(mark) && level.getBlockState(mark).is(Blocks.ANDESITE_WALL)
                && level.getBlockState(mark.below()).is(Blocks.POLISHED_ANDESITE);
    }
    private static boolean validModernBlocks(ServerLevel level,GraveMarker marker){
        var pos=marker.pos();var m=marker.authored();
        var c=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(c==null)return false;
        var base=c.getBlockState(pos.below(2));var lower=c.getBlockState(pos.below());
        var upper=c.getBlockState(pos);var cap=c.getBlockState(pos.above());
        return base.is(m.base())&&lower.is(m.lower())&&upper.is(m.upperBlock())&&cap.is(Blocks.STONE_BRICK_SLAB)
            &&cap.getValue(SlabBlock.TYPE)==SlabType.BOTTOM&&base.getFluidState().isEmpty()
            &&lower.getFluidState().isEmpty()&&upper.getFluidState().isEmpty()&&cap.getFluidState().isEmpty();
    }
    private boolean activeMarker(ServerLevel level){
        if(marker.owner()==null)return validLegacyMarker(level,marker.pos());
        // Immediate actual cell/loaded checks, even between the bounded
        // ownership rechecks. No permanent cache; release on unload/change.
        if(!validModernBlocks(level,marker))return false;
        var p=marker.pos();
        var m=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
        var s=level.getChunkSource().getChunkNow(stand.getX()>>4,stand.getZ()>>4);
        if(m==null||s==null)return false;
        long now=level.getGameTime();
        if(m==markerChunk&&s==standChunk&&now<validateOwnershipAt)return true;
        var owner=marker.owner();
        if(!BadlandsProductionTown.loadedInstance(level,m).filter(owner::equals).isPresent()
                ||(s!=m&&!BadlandsProductionTown.loadedInstance(level,s).filter(owner::equals).isPresent()))return false;
        markerChunk=m;standChunk=s;validateOwnershipAt=now+10;
        return true;
    }
    private boolean clearModernStand(ServerLevel level,BlockPos p){
        var c=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
        if(c==null)return false;
        var floor=c.getBlockState(p.below());
        return floor.getFluidState().isEmpty()&&!floor.hasBlockEntity()
            &&!floor.is(Blocks.MAGMA_BLOCK)&&!floor.is(Blocks.CAMPFIRE)&&!floor.is(Blocks.SOUL_CAMPFIRE)
            &&!floor.is(Blocks.FIRE)&&!floor.is(Blocks.SOUL_FIRE)&&clearStand(level,p);
    }
    private boolean clearStand(ServerLevel level,BlockPos p){
        if(!level.hasChunkAt(p) || !level.getWorldBorder().isWithinBounds(p))return false;
        for(int y=0;y<3;y++) if(!level.getBlockState(p.above(y)).isAir())return false;
        if(!level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP))return false;
        var body=bearer.getBoundingBox().move(Vec3.atBottomCenterOf(p).subtract(bearer.position()));
        return level.hasChunksAt(Mth.floor(body.minX),Mth.floor(body.minZ),Mth.floor(body.maxX),Mth.floor(body.maxZ))
                && level.getWorldBorder().isWithinBounds(body) && level.noCollision(bearer,body);
    }
}
