package dev.riftstrata.world.reshape;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * A bounded rule for the NEW high-porch footing variant only. Coordinates
 * are world coordinates. The caller supplies current immutable native rows
 * from its already acquired NoiseColumn and proves their original stock,
 * collision/ownership, bounds and budget before calling. No world, template
 * manager, chunk, column, or placement callback is accepted here.
 *
 * A result licenses only the proposed column geometry, never generation.
 * The old port 26, the original root identity, exact new persisted variant,
 * all other authored roles and the normal final admission remain separate
 * mandatory caller checks. In particular, the last dry bearing is read-only.
 */
final class MineFooting {
    private MineFooting() {}

    static final int MAX_DEPTH = 7;
    static final int MAX_ROWS = MAX_DEPTH + 2;
    enum Occupancy { SELF_ANCHOR, CLEAR, CONFLICT, UNKNOWN }

    /**
     * protectedClear means the actual current stock/protection check passed.
     * SELF_ANCHOR is the existing exact non-boundary dry masonry anchor only;
     * CLEAR means no existing or proposed part/route/other-role occupancy.
     * stableBearing must also be positively proved from the actual native
     * state, not inferred from a name or from a missing observation.
     */
    record Row(BlockPos at, BlockState state, boolean protectedClear,
               Occupancy occupancy, boolean stableBearing) {
        Row {
            if (at != null) at = at.immutable();
        }
    }

    private record Bounds(int x0, int y0, int z0, int x1, int y1, int z1) {
        static Bounds of(BoundingBox box) {
            return new Bounds(box.minX(), box.minY(), box.minZ(),
                    box.maxX(), box.maxY(), box.maxZ());
        }
        boolean contains(BlockPos p) {
            return x0 <= p.getX() && p.getX() <= x1
                    && y0 <= p.getY() && p.getY() <= y1
                    && z0 <= p.getZ() && p.getZ() <= z1;
        }
    }

    static final class Proof {
        private final BlockPos anchor;
        private final ChunkPos clip;
        private final Bounds read, write;
        private final int depth;
        private final List<Row> rows;
        private final List<BlockPos> writes;
        private Proof(BlockPos anchor, ChunkPos clip, Bounds read, Bounds write,
                      int depth, List<Row> rows) {
            this.anchor = anchor.immutable();
            this.clip = clip;
            this.read = read;
            this.write = write;
            this.depth = depth;
            this.rows = List.copyOf(rows.subList(0, depth + 2));
            var positions = new ArrayList<BlockPos>(depth + 1);
            for (int i = 0; i <= depth; i++) positions.add(this.rows.get(i).at());
            this.writes = List.copyOf(positions);
        }
        BlockPos anchor() { return anchor; }
        ChunkPos clip() { return clip; }
        /** The first dry authored anchor is at original y-depth. */
        int depth() { return depth; }
        List<Row> rows() { return rows; }
        /** Includes old y0 and new -1..-depth; excludes the lower bearing. */
        List<BlockPos> writes() { return writes; }
        BlockPos bearing() { return rows.get(depth + 1).at(); }
    }

    /** Reuse the original exact source-water rule. */
    static boolean sourceWater(BlockState state) {
        return state != null && MineShaftConservation.pureSourceWater(state)
                && state.getFluidState().getAmount() == 8 && !state.hasBlockEntity();
    }

    /** Same conservative actual-state shape predicate as the original full
     * masonry checks, with an additional sturdy UP face and non-falling guard.
     * An unknown/dynamic bearing must still be rejected by the caller.
     */
    static boolean nativeBearing(BlockState state, BlockPos at) {
        return state != null && at != null && !state.isAir()
                && (AdaptiveSurfacePiece.nativeTerrain(state) || state.is(Blocks.RAW_IRON_BLOCK)
                    || state.is(Blocks.RAW_COPPER_BLOCK) || state.is(Blocks.BEDROCK))
                && !state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES)
                && !state.is(Blocks.SNOW_BLOCK) && !state.is(Blocks.ICE) && !state.is(Blocks.CACTUS)
                && !state.is(Blocks.MUSHROOM_STEM) && !state.is(Blocks.BROWN_MUSHROOM_BLOCK)
                && !state.is(Blocks.RED_MUSHROOM_BLOCK)
                && !state.hasBlockEntity()
                && !state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getFluidState().isEmpty()
                && !(state.getBlock() instanceof FallingBlock)
                && !state.getBlock().hasDynamicShape()
                && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, at)
                && state.isFaceSturdy(EmptyBlockGetter.INSTANCE, at, Direction.UP);
    }

    private static boolean sameClip(BlockPos at, ChunkPos clip) {
        return (at.getX() >> 4) == clip.x && (at.getZ() >> 4) == clip.z;
    }

    private static boolean authorized(Row row, int depth, ChunkPos clip,
                                      Bounds read, Bounds write, boolean writable) {
        return row.protectedClear() && row.occupancy() ==
                (depth == 0 ? Occupancy.SELF_ANCHOR : Occupancy.CLEAR)
                && sameClip(row.at(), clip) && read.contains(row.at())
                && (!writable || write.contains(row.at()));
    }

    /**
     * Rejection (including any missing proof) is Optional.empty().
     * Accept only a contiguous source-water prefix followed immediately by
     * two demonstrably dry, full, stable native bearing cells. Never pass
     * over a nearer bad dry cell, flowing water, waterlogged block or hole.
     * Row zero must be the original wet exact anchor; there is no dry bypass.
     */
    static Optional<Proof> inspect(BlockPos anchor, ChunkPos clip,
                                   BoundingBox legalRead, BoundingBox legalWrite,
                                   List<Row> rows) {
        if (anchor == null || clip == null || legalRead == null || legalWrite == null
                || rows == null || rows.size() < 3 || rows.size() > MAX_ROWS
                || !sameClip(anchor, clip)) return Optional.empty();
        var read = Bounds.of(legalRead);
        var write = Bounds.of(legalWrite);
        // Validate the supplied sequence, even any unconsumed tail. Use long
        // subtraction so an out-of-range y cannot wrap into another cell.
        for (int d = 0; d < rows.size(); d++) {
            Row row = rows.get(d);
            if (row == null || row.at() == null || row.state() == null
                    || row.at().getX() != anchor.getX() || row.at().getZ() != anchor.getZ()
                    || row.at().getY() != (long) anchor.getY() - d) return Optional.empty();
        }
        for (int d = 0; d < rows.size(); d++) {
            Row row = rows.get(d);
            if (!authorized(row, d, clip, read, write, true)) return Optional.empty();
            if (sourceWater(row.state())) continue;
            if (d < 1 || d > MAX_DEPTH || d + 1 >= rows.size()
                    || row.state().is(Blocks.BEDROCK)
                    || !row.stableBearing() || !nativeBearing(row.state(), row.at())) {
                return Optional.empty();
            }
            Row lower = rows.get(d + 1);
            if (!authorized(lower, d + 1, clip, read, write, false)
                    || !lower.stableBearing() || !nativeBearing(lower.state(), lower.at())) {
                return Optional.empty();
            }
            return Optional.of(new Proof(anchor, clip, read, write, d, rows));
        }
        return Optional.empty();
    }

    /**
     * The caller selects the distinct new authored high-porch variant and
     * projects ONLY its exact footing column into world coordinates from its
     * actual verified template rows. This rejects spare rows, tags, wrong
     * masonry and every attempt to write the lower bearing. All other
     * source/route/role/manager proofs stay in the existing admission path.
     */
    static boolean verifyAuthored(Proof proof, Map<BlockPos, BlockState> column,
                                  Set<BlockPos> tagged) {
        if (proof == null || column == null || tagged == null || !tagged.isEmpty()
                || column.size() != proof.writes().size()) return false;
        BlockState expected = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        for (BlockPos at : proof.writes()) {
            if (!expected.equals(column.get(at))) return false;
        }
        return true;
    }

    /**
     * Same actual authority/manager/variant must be established by caller;
     * compare a fresh, equally complete native column and exact current
     * bounds to the earlier candidate. Never replay old observations as fresh.
     */
    static boolean prewriteSame(Proof prior, ChunkPos clip,
                                BoundingBox legalRead, BoundingBox legalWrite,
                                List<Row> current) {
        if (prior == null) return false;
        var next = inspect(prior.anchor(), clip, legalRead, legalWrite, current);
        if (next.isEmpty()) return false;
        Proof now = next.get();
        return prior.depth() == now.depth() && prior.clip().equals(now.clip())
                && prior.read.equals(now.read) && prior.write.equals(now.write)
                && prior.rows().equals(now.rows());
    }
}
