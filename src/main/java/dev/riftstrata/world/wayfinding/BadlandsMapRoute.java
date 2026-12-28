package dev.riftstrata.world.wayfinding;

import dev.riftstrata.world.badlands.BadlandsAdaptiveApproach;
import dev.riftstrata.world.badlands.BadlandsProductionTown;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.StairsShape;

/** Positive observations only: the exact authored road, adaptive apron, then actual
 * outside terrain. Missing witnesses, blocked paths and a gate alone prove no OPEN. */
final class BadlandsMapRoute {
    private BadlandsMapRoute(){}
    // Cardinal route traced through the clear, original southern road tiles (ground y34);
    // the source verifier checks every step through the actual 127-part palette/grid.
    static final String ROAD="WWSSSSWWSSWSWSSWSSWSSWSSWSSWWSSSWSSSSS";
    private static BlockState state(ServerLevel level,BlockPos p){
        if(level.isOutsideBuildHeight(p)||!level.getWorldBorder().isWithinBounds(p))return null;
        var c=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
        return c==null?null:c.getBlockState(p);
    }
    private static boolean clear(ServerLevel level,BlockPos p){
        var s=state(level,p);
        return s!=null&&s.getFluidState().isEmpty()&&s.getCollisionShape(EmptyBlockGetter.INSTANCE,p).isEmpty()
                &&!s.is(Blocks.FIRE)&&!s.is(Blocks.SOUL_FIRE)&&!s.is(Blocks.POWDER_SNOW)
                &&!s.is(Blocks.WITHER_ROSE)&&!s.is(Blocks.SWEET_BERRY_BUSH);
    }
    private static boolean walk(ServerLevel level,BlockPos feet){
        var p=feet.below();var s=state(level,p);
        return s!=null&&s.getFluidState().isEmpty()&&!s.is(Blocks.MAGMA_BLOCK)&&!s.is(Blocks.CACTUS)
                &&s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,p)&&clear(level,feet)&&clear(level,feet.above());
    }
    private static boolean witnessed(ServerLevel level,BadlandsProductionTown.Instance town,BlockPos p,Set<Long> checked){
        if(!town.outsideReserve(p))return false;
        var q=new ChunkPos(p);
        if(!checked.add(q.toLong()))return true;
        var c=level.getChunkSource().getChunkNow(q.x,q.z);
        return c!=null&&BadlandsProductionTown.loadedInstance(level,c).filter(town::equals).isPresent();
    }
    static boolean open(ServerLevel level,BadlandsProductionTown.Instance town){
        int mode=town.adaptiveApproachMode();
        boolean engineered=mode==BadlandsAdaptiveApproach.ENGINEERED_EXTENDED||mode==BadlandsAdaptiveApproach.ENGINEERED_SHORT;
        if(mode!=BadlandsAdaptiveApproach.DRY&&mode!=BadlandsAdaptiveApproach.WATER&&!engineered)return false;
        var chunks=new HashSet<Long>();
        BlockPos local=new BlockPos(91,35,198);
        for(int step=0;step<=ROAD.length();step++){
            BlockPos p=town.world(local);
            if(!witnessed(level,town,p,chunks)||!walk(level,p))return false;
            if(step<ROAD.length())local=ROAD.charAt(step)=='S'?local.south():local.west();
        }
        var plan=BadlandsAdaptiveApproach.plan(town);
        if(engineered){
            // Modes 3/4 stop at a real gate. The generation height was sampled INSIDE the deck.
            // Only resident exterior terrain can complete a return path. No new structure witness outside.
            var end=engineeredGate(town);
            if(!town.valid()||!plan.outside().isEmpty()||plan.lastZ()!=end.getZ()||plan.nodes().isEmpty()
                    ||!plan.nodes().get(plan.nodes().size()-1).feet().equals(end))return false;
            return centerline(level,plan,local,town::world,town::world,p->witnessed(level,town,p,chunks),
                    Blocks.RED_SANDSTONE,Blocks.RED_SANDSTONE_STAIRS,end)
                    &&dryExit(level,town.world(end),town.world(Direction.SOUTH));
        }
        return apron(level,plan,mode,local,town::world,town::world,
                p->witnessed(level,town,p,chunks),Blocks.RED_SANDSTONE,Blocks.RED_SANDSTONE_STAIRS);
    }
    /** Extra precision for a deliberate reading of an existing survey only.
     * OPEN retains the exact old native predicate. A negative is BLOCKED only
     * after all of the existing predicate's resident inputs are known.
     * This never requests a chunk, primes a heightmap, or changes a map. */
    enum Readiness { OPEN, INCOMPLETE, BLOCKED }
    static @javax.annotation.Nullable Readiness heldReadiness(ServerLevel level,BlockPos entry,long expectedRoot,BlockPos actor){
        if(!level.getServer().isSameThread()||!level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)
                ||level.isOutsideBuildHeight(entry)||!level.getWorldBorder().isWithinBounds(entry)
                ||Wayfinding.horizontalDistance(actor,entry)>80L*80L)return null;
        var c=level.getChunkSource().getChunkNow(entry.getX()>>4,entry.getZ()>>4);
        if(c==null)return Readiness.INCOMPLETE;
        var town=BadlandsProductionTown.loadedInstance(level,c)
                .filter(i->i.root().toLong()==expectedRoot&&i.entryFeet().equals(entry)&&i.valid()).orElse(null);
        return town==null?Readiness.INCOMPLETE:readiness(level,town);
    }
    private static Readiness readiness(ServerLevel level,BadlandsProductionTown.Instance town){
        if(open(level,town))return Readiness.OPEN;
        // The exact authored ownership checks remain local; an absent root
        // does not prevent loadedInstance from proving a valid saved witness.
        var owned=new HashSet<ChunkPos>();
        var other=new HashSet<ChunkPos>();
        var height=new HashSet<ChunkPos>();
        BlockPos local=new BlockPos(91,35,198);
        for(int i=0;i<=ROAD.length();i++){
            var p=town.world(local);
            if(!town.outsideReserve(p))return Readiness.INCOMPLETE;
            owned.add(new ChunkPos(p));
            if(i<ROAD.length())local=ROAD.charAt(i)=='S'?local.south():local.west();
        }
        var plan=BadlandsAdaptiveApproach.plan(town);
        for(var node:plan.nodes()){
            var p=town.world(node.feet());
            if(!town.outsideReserve(p))return Readiness.INCOMPLETE;
            owned.add(new ChunkPos(p));
            // The original ladder backing is a separate collision read and
            // can cross the neighboring chunk boundary.
            if(node.kind()==BadlandsAdaptiveApproach.Kind.LADDER)
                other.add(new ChunkPos(p.relative(town.world(Direction.WEST).getOpposite())));
        }
        int mode=town.adaptiveApproachMode();
        if(mode==BadlandsAdaptiveApproach.DRY||mode==BadlandsAdaptiveApproach.WATER){
            if(plan.outside().isEmpty())return Readiness.INCOMPLETE;
            other.add(new ChunkPos(town.world(plan.outside().get().feet())));
        }else if(mode==BadlandsAdaptiveApproach.ENGINEERED_EXTENDED||mode==BadlandsAdaptiveApproach.ENGINEERED_SHORT){
            if(plan.nodes().isEmpty()||!plan.outside().isEmpty())return Readiness.INCOMPLETE;
            var gate=engineeredGate(town);
            if(!plan.nodes().get(plan.nodes().size()-1).feet().equals(gate))return Readiness.INCOMPLETE;
            var start=town.world(gate);var direction=town.world(Direction.SOUTH);
            // dryExit reads seven consecutive columns and four landing side
            // columns. Only their XZ determines the required native heightmaps.
            for(int i=1;i<=7;i++){
                var p=start.relative(direction,i);height.add(new ChunkPos(p));
                if(i>=6){
                    height.add(new ChunkPos(p.relative(direction.getCounterClockWise())));
                    height.add(new ChunkPos(p.relative(direction.getClockWise())));
                }
            }
        }else return Readiness.INCOMPLETE;
        for(var q:owned){
            var c=level.getChunkSource().getChunkNow(q.x,q.z);
            if(c==null||BadlandsProductionTown.loadedInstance(level,c).filter(town::equals).isEmpty())
                return Readiness.INCOMPLETE;
        }
        for(var q:other)if(level.getChunkSource().getChunkNow(q.x,q.z)==null)return Readiness.INCOMPLETE;
        for(var q:height){
            var c=level.getChunkSource().getChunkNow(q.x,q.z);
            if(c==null||!c.hasPrimedHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES))return Readiness.INCOMPLETE;
        }
        return Readiness.BLOCKED;
    }

    /** Only after a verified threshold. Point at the foot of the cart, never through the side rails.
     * The seven diagonal steps need both corners clear on the outbound and return walk. */
    static @javax.annotation.Nullable BlockPos cartApproach(ServerLevel level,BlockPos gate){
        var local=level.getChunkSource().getChunkNow(gate.getX()>>4,gate.getZ()>>4);
        if(local==null)return null;
        var town=BadlandsProductionTown.loadedInstance(level,local).filter(i->i.entryFeet().equals(gate)).orElse(null);
        if(town==null)return null;
        var chunks=new HashSet<Long>();
        java.util.function.Predicate<BlockPos> flat=p->witnessed(level,town,p,chunks)&&walk(level,p);
        for(int i=0;i<7;i++){
            var p=new BlockPos(91-i,35,198-i);
            if(!flat.test(town.world(p.west()))||!flat.test(town.world(p.north()))
                    ||!flat.test(town.world(p.west().north())))return null;
        }
        var base=town.world(new BlockPos(84,35,190));
        if(!flat.test(base)||!clear(level,base.above(2)))return null;
        for(int i=0;i<2;i++){
            var step=town.world(new BlockPos(84,35+i,189-i));
            if(!witnessed(level,town,step,chunks))return null;
            var s=state(level,step);
            if(s==null||!s.is(Blocks.SPRUCE_STAIRS)||!s.getFluidState().isEmpty()
                    ||s.getValue(StairBlock.FACING)!=town.world(Direction.NORTH)
                    ||s.getValue(StairBlock.HALF)!=Half.BOTTOM||s.getValue(StairBlock.SHAPE)!=StairsShape.STRAIGHT
                    ||!full(level,step.below())||!clear(level,step.above())||!clear(level,step.above(2)))return null;
        }
        var deck=town.world(new BlockPos(84,37,187));
        var chest=town.world(new BlockPos(84,37,186));
        if(!flat.test(deck)||!witnessed(level,town,chest,chunks))return null;
        var s=state(level,chest);
        if(s==null||!s.is(Blocks.CHEST)||s.getValue(ChestBlock.TYPE)!=ChestType.SINGLE
                ||s.getValue(ChestBlock.FACING)!=town.world(Direction.SOUTH)||!s.getFluidState().isEmpty()
                ||!full(level,chest.below())||!clear(level,chest.above())||ChestBlock.isChestBlockedAt(level,chest))return null;
        var c=level.getChunkSource().getChunkNow(chest.getX()>>4,chest.getZ()>>4);
        if(c==null||!(c.getBlockEntity(chest,LevelChunk.EntityCreationType.CHECK) instanceof ChestBlockEntity box))return null;
        var saved=box.saveWithoutMetadata();
        if(saved.contains("LootTable")){
            if(!"riftstrata:chests/production/badlands/cache_0".equals(saved.getString("LootTable")))return null;
        }else if(box.isEmpty())return null; // never unpack a sealed chest for a hint
        return town.world(new BlockPos(84,35,191));
    }

    /** Only a local observation for reading a held chart. No authorization to sell or follow on its own. */
    record Crossing(BlockPos gate,long root,boolean standing,boolean open){}
    static @javax.annotation.Nullable Crossing nearbyCrossing(ServerLevel level,BlockPos entry,
            @javax.annotation.Nullable Long expected,BlockPos actor){
        if(Wayfinding.horizontalDistance(entry,actor)>80L*80||level.isOutsideBuildHeight(entry)
                ||!level.getWorldBorder().isWithinBounds(entry))return null;
        var c=level.getChunkSource().getChunkNow(entry.getX()>>4,entry.getZ()>>4);
        if(c==null)return null;
        var town=BadlandsProductionTown.loadedInstance(level,c)
                .filter(i->i.entryFeet().equals(entry)&&WayfindingTargets.rootMatches(expected,i.root())).orElse(null);
        if(town==null||town.adaptiveApproachMode()!=BadlandsAdaptiveApproach.ENGINEERED_EXTENDED
                &&town.adaptiveApproachMode()!=BadlandsAdaptiveApproach.ENGINEERED_SHORT)return null;
        var end=engineeredGate(town);
        var here=town.local(actor);
        int distance=here.getZ()-end.getZ();
        if(distance<1||distance>7||Math.abs(here.getX()-end.getX())>(distance>=6?1:0)
                ||Math.abs(here.getY()-end.getY())>7)return null;
        var gate=town.world(end);
        var s=state(level,gate);
        return new Crossing(gate,town.root().toLong(),actor.equals(dryStep(level,actor)),
                s!=null&&s.is(Blocks.SPRUCE_FENCE_GATE)&&s.getValue(BlockStateProperties.OPEN));
    }

    private static BlockPos engineeredGate(BadlandsProductionTown.Instance town){
        int z=town.adaptiveApproachMode()==BadlandsAdaptiveApproach.ENGINEERED_EXTENDED?255:239;
        return new BlockPos(town.adaptiveApproachEndX(),town.adaptiveApproachEnd()+1,z);
    }

    /** The spruce gate can be opened by hand from either adjacent tread. A previous use can flip
     * its facing, but the passage axis must still match. Never change the gate or operate redstone. */
    private static boolean usableGate(ServerLevel level,BlockPos at,Direction outward){
        var s=state(level,at);
        return s!=null&&s.is(Blocks.SPRUCE_FENCE_GATE)&&s.getFluidState().isEmpty()
                &&!s.getValue(BlockStateProperties.POWERED)
                &&s.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis()==outward.getAxis()
                &&(!s.getValue(BlockStateProperties.OPEN)||clear(level,at))
                &&clear(level,at.above())&&clear(level,at.above(2));
    }

    /** A real, dry standing cell on the current surface. Reject unsupported caps, drops and
     * overhead obstructions. The extra clear block permits the reverse one-block jump. */
    private static @javax.annotation.Nullable BlockPos dryStep(ServerLevel level,BlockPos next){
        if(!level.getWorldBorder().isWithinBounds(next))return null;
        var chunk=level.getChunkSource().getChunkNow(next.getX()>>4,next.getZ()>>4);
        // ChunkAccess.getHeight can prime an entire missing heightmap. A chart only reads existing data.
        if(chunk==null||!chunk.hasPrimedHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES))return null;
        int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,next.getX()&15,next.getZ()&15)+1;
        if(Math.abs((long)y-next.getY())>1)return null;
        var feet=next.atY(y);
        return walk(level,feet)&&clear(level,feet.above(2))&&full(level,feet.below(2))?feet:null;
    }

    /** Seven outward columns and a level 3x2 landing. At most eleven resident columns,
     * including the previously unowned edge. A single shelf across a chasm is insufficient. */
    private static boolean dryExit(ServerLevel level,BlockPos gate,Direction outward){
        var previous=gate;
        for(int i=1;i<=7;i++){
            var next=dryStep(level,previous.relative(outward));
            if(next==null)return false;
            if(i>=6){
                if(i==7&&next.getY()!=previous.getY())return false;
                var left=next.relative(outward.getCounterClockWise());
                var right=next.relative(outward.getClockWise());
                if(!left.equals(dryStep(level,left))||!right.equals(dryStep(level,right)))return false;
            }
            previous=next;
        }
        return true;
    }

    /** Both authored towns use this exact native stair/ladder route profile with different masonry. */
    static boolean apron(ServerLevel level,BadlandsAdaptiveApproach.Plan plan,int mode,BlockPos local,
                         java.util.function.UnaryOperator<BlockPos> world,java.util.function.UnaryOperator<Direction> facingWorld,
                         java.util.function.Predicate<BlockPos> witnesses,Block road,Block stairs){
        if(plan.outside().isEmpty()||plan.nodes().isEmpty()
                ||!centerline(level,plan,local,world,facingWorld,witnesses,road,stairs,null))return false;
        var previous=plan.nodes().get(plan.nodes().size()-1).feet();
        var out=plan.outside().get();var outside=world.apply(out.feet());
        if(out.feet().getX()!=previous.getX()||out.feet().getZ()!=previous.getZ()+1)return false;
        if(mode==BadlandsAdaptiveApproach.DRY)
            return out.kind()==BadlandsAdaptiveApproach.Kind.WALK&&out.feet().getY()==previous.getY()&&walk(level,outside);
        var water=state(level,outside);var head=outside.above();
        return out.kind()==BadlandsAdaptiveApproach.Kind.SWIM&&out.feet().getY()==previous.getY()-1
                &&water!=null&&water.getFluidState().is(FluidTags.WATER)&&water.getFluidState().isSource()
                &&water.getCollisionShape(EmptyBlockGetter.INSTANCE,outside).isEmpty()&&clear(level,head)&&clear(level,head.above());
    }
    private static boolean centerline(ServerLevel level,BadlandsAdaptiveApproach.Plan plan,BlockPos local,
                         java.util.function.UnaryOperator<BlockPos> world,java.util.function.UnaryOperator<Direction> facingWorld,
                         java.util.function.Predicate<BlockPos> witnesses,Block road,Block stairs,@javax.annotation.Nullable BlockPos gate){
        var previous=local;
        for(var node:plan.nodes()){
            var feet=node.feet();var p=world.apply(feet);var delta=feet.subtract(previous);
            if(Math.abs(delta.getX())+Math.abs(delta.getZ())>1||Math.abs(delta.getY())>1
                    ||!witnesses.test(p))return false;
            if(feet.equals(gate)){
                if(node.kind()!=BadlandsAdaptiveApproach.Kind.WALK||!feet.equals(previous.south()))return false;
                var floor=state(level,p.below());
                if(floor==null||!floor.is(road)||!usableGate(level,p,facingWorld.apply(Direction.SOUTH)))return false;
            }else if(node.kind()==BadlandsAdaptiveApproach.Kind.LADDER){
                var s=state(level,p);var head=state(level,p.above());
                var facing=facingWorld.apply(Direction.WEST);
                if(!rung(s,facing)||!rung(head,facing)||!full(level,p.relative(facing.getOpposite())))return false;
            }else if(node.kind()==BadlandsAdaptiveApproach.Kind.WALK){
                var floor=state(level,p.below());
                if(floor==null||!floor.getFluidState().isEmpty()||!clear(level,p)||!clear(level,p.above()))return false;
                if(gate!=null&&!clear(level,p.above(2)))return false;
                if(delta.getY()!=0){
                    var d=facingWorld.apply(delta.getY()>0?Direction.SOUTH:Direction.NORTH);
                    if(!floor.is(stairs)||floor.getValue(StairBlock.FACING)!=d
                            ||floor.getValue(StairBlock.HALF)!=Half.BOTTOM
                            ||gate!=null&&floor.getValue(StairBlock.SHAPE)!=StairsShape.STRAIGHT)return false;
                }else if(!floor.is(road))return false;
            }else return false;
            previous=feet;
        }
        return true;
    }
    private static boolean rung(BlockState s,Direction facing){
        return s!=null&&s.is(Blocks.LADDER)&&s.getValue(LadderBlock.FACING)==facing&&s.getFluidState().isEmpty();
    }
    private static boolean full(ServerLevel l,BlockPos p){
        var s=state(l,p);return s!=null&&s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,p);
    }
}
