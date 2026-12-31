package dev.riftstrata.world.reshape;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Pure bounded geometry/material rule for the separate multi-anchor high
 * porch family. Existing ports (including 26 and the single footing family)
 * retain their own admission, geometry and serialization.
 *
 * The caller must supply actual current immutable column observations in
 * canonical anchor order, charge all reads under the existing production
 * budget, and independently establish exact authored roles, native stock,
 * occupancy, collision, domain/clip and live prewrite identity. This class
 * reads no world/chunk/column and never generates or places a block.
 */
final class MineRaftPlan {
    static final int PORT = 223;
    private static final int MAX_DEPTH = MineFooting.MAX_DEPTH;
    private static final int MAX_ROWS = MAX_DEPTH + 2;
    // Exact canonical 28 original high-porch anchors, including the six
    // polished masonry cells. These are local template coordinates, never
    // a fixed world position. Keep order stable for persisted RaftDepths.
    private static final List<BlockPos> ANCHORS = List.of(
            new BlockPos(1,0,20),new BlockPos(1,0,21),
            new BlockPos(2,0,19),new BlockPos(2,0,20),new BlockPos(2,0,21),new BlockPos(2,0,22),
            new BlockPos(3,0,19),new BlockPos(3,0,20),new BlockPos(3,0,21),new BlockPos(3,0,22),
            new BlockPos(4,0,19),new BlockPos(4,0,20),new BlockPos(4,0,21),new BlockPos(4,0,22),
            new BlockPos(5,0,16),new BlockPos(5,0,17),new BlockPos(5,0,18),new BlockPos(5,0,19),new BlockPos(5,0,20),new BlockPos(5,0,21),
            new BlockPos(6,0,16),new BlockPos(6,0,17),new BlockPos(6,0,18),new BlockPos(6,0,19),new BlockPos(6,0,20),new BlockPos(6,0,21),
            new BlockPos(7,0,20),new BlockPos(7,0,21));
    private final byte[] depths;

    private MineRaftPlan(byte[] depths) { this.depths = depths.clone(); }
    static List<BlockPos> anchors() { return ANCHORS; }
    byte[] depths() { return depths.clone(); }
    int depth(int index) { return depths[index]; }
    int depth(BlockPos anchor) {
        int i = ANCHORS.indexOf(anchor);
        if (i < 0) throw new IllegalArgumentException("non-anchor raft role");
        return depth(i);
    }

    /**
     * The persisted profile is only an admissible geometry description.
     * 0 = old dry anchor. Positive d = d contiguous source water cells,
     * then two native bearing cells (both remain read-only). Extend the
     * original beam only at -1..-(d-1). Negative -d = the same source-water
     * prefix, one bearing cell followed immediately by exact AIR. Its
     * original beam bridges one cell to two perpendicular direct positive
     * neighbours; no new negative-column write below the original beam.
     */
    static Optional<MineRaftPlan> decode(byte[] encoded) {
        if (encoded == null || encoded.length != ANCHORS.size()) return Optional.empty();
        byte[] copy = encoded.clone();
        int wet = 0, negative = -1;
        for (int i = 0; i < copy.length; i++) {
            int d = copy[i];
            if (d < -MAX_DEPTH || d > MAX_DEPTH) return Optional.empty();
            if (d != 0) wet++;
            if (d < 0) {
                if (negative >= 0) return Optional.empty();
                negative = i;
            }
        }
        if (wet < 2) return Optional.empty();
        if (negative >= 0) {
            BlockPos p = ANCHORS.get(negative);
            boolean xSupport = positive(copy,p.offset(-1,0,0)) || positive(copy,p.offset(1,0,0));
            boolean zSupport = positive(copy,p.offset(0,0,-1)) || positive(copy,p.offset(0,0,1));
            // One adjacent positive column on each horizontal axis.
            // No diagonal, same-axis pair, dry anchor or chained bridge.
            if (!xSupport || !zSupport) return Optional.empty();
        }
        return Optional.of(new MineRaftPlan(copy));
    }

    private static boolean positive(byte[] d, BlockPos p) {
        int i = ANCHORS.indexOf(p);
        return i >= 0 && d[i] > 0;
    }

    /** Ensure the supplied world anchors form the exact ordered rotated
     * and translated canonical roster, all within one actual chunk.
     * The caller still binds them to the actual selected origin and turn.
     */
    private static boolean corresponding(List<BlockPos> at) {
        if (at == null || at.size() != ANCHORS.size() || at.get(0) == null) return false;
        BlockPos first = at.get(0);
        if ((long)first.getY() - (MAX_ROWS - 1) < Integer.MIN_VALUE) return false;
        int cx = first.getX() >> 4, cz = first.getZ() >> 4;
        for (BlockPos p : at) {
            if (p == null || p.getY() != first.getY() || (p.getX() >> 4) != cx
                    || (p.getZ() >> 4) != cz) return false;
        }
        BlockPos localFirst = ANCHORS.get(0);
        for (int rotation = 0; rotation < 4; rotation++) {
            boolean matches = true;
            for (int i = 0; i < ANCHORS.size(); i++) {
                BlockPos p = ANCHORS.get(i), q = at.get(i);
                int x = p.getX() - localFirst.getX(), z = p.getZ() - localFirst.getZ();
                int dx = switch (rotation) { case 0 -> x; case 1 -> -z; case 2 -> -x; default -> z; };
                int dz = switch (rotation) { case 0 -> z; case 1 -> x; case 2 -> -z; default -> -x; };
                if (q.getX() != (long) first.getX() + dx || q.getZ() != (long) first.getZ() + dz) {
                    matches = false;
                    break;
                }
            }
            if (matches) return true;
        }
        return false;
    }

    /** Same finite inspection allowance for the initial material check,
     * the transfer witness and each placement-side role check. Callers
     * charge all native row reads separately before collecting the list. */
    static int inspectionUnits(List<List<BlockState>> columns) {
        if (columns.size() != ANCHORS.size()) throw new MineGradeCavity.Limit();
        int units = 13 * ANCHORS.size();
        for (var column : columns) {
            if (column == null || column.isEmpty() || column.size() > MAX_ROWS) throw new MineGradeCavity.Limit();
            units += 2 * column.size();
        }
        return units;
    }

    /** Derive the unique signed profile from already-observed native rows.
     * A dry old anchor needs only the original no-fluid observation.
     * A wet prefix cannot skip a nearer invalid/dry cell or lack the second
     * observation. Rows may be a complete prefix or the bounded nine-row
     * window; unused deeper material never alters the nearest decision.
     */
    static Optional<MineRaftPlan> inspect(List<List<BlockState>> columns, List<BlockPos> worldAnchors) {
        if (columns == null || columns.size() != ANCHORS.size() || !corresponding(worldAnchors))
            return Optional.empty();
        byte[] encoded = new byte[ANCHORS.size()];
        for (int i = 0; i < encoded.length; i++) {
            List<BlockState> rows = columns.get(i);
            if (rows == null || rows.isEmpty() || rows.size() > MAX_ROWS) return Optional.empty();
            for (BlockState row : rows) if (row == null) return Optional.empty();
            BlockState initial = rows.get(0);
            if (initial.getFluidState().isEmpty()) continue; // old dry role: no additional permission
            int d = 0;
            while (d < rows.size() && d <= MAX_DEPTH && MineFooting.sourceWater(rows.get(d))) d++;
            if (d < 1 || d > MAX_DEPTH || d + 1 >= rows.size()) return Optional.empty();
            BlockPos at = worldAnchors.get(i);
            if (!MineFooting.nativeBearing(rows.get(d), at.below(d))) return Optional.empty();
            BlockState below = rows.get(d + 1);
            if (MineFooting.nativeBearing(below, at.below(d + 1))) {
                encoded[i] = (byte)d;
            } else if (below.equals(Blocks.AIR.defaultBlockState()) && below.getFluidState().isEmpty()
                    && !below.hasBlockEntity()) {
                encoded[i] = (byte)-d;
            } else return Optional.empty();
        }
        return decode(encoded);
    }

    @Override public boolean equals(Object obj) {
        return obj instanceof MineRaftPlan other && Arrays.equals(depths, other.depths);
    }
    @Override public int hashCode() { return Arrays.hashCode(depths); }
}
