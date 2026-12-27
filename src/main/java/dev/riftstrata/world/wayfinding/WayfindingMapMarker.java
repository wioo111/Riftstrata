package dev.riftstrata.world.wayfinding;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

/** Keep the native TARGET_X at its actual coordinates, including the rim of a vanilla map tile. */
public final class WayfindingMapMarker {
    private WayfindingMapMarker() {}

    // In 1.20.1 addDecoration drops non-player icons outside [-63,63] *before* rounding.
    private static boolean visible(int coordinate, int center, int units) {
        return Math.abs((long) coordinate - center) <= 63L * units;
    }

    /** Only freshly created blank canvases. Leave already surveyed pixels, copies and frames alone. */
    private static MapItemSavedData fit(MapItemSavedData fresh, BlockPos at) {
        int units = 1 << fresh.scale;
        boolean x = visible(at.getX(), fresh.centerX, units);
        boolean z = visible(at.getZ(), fresh.centerZ, units);
        if (x && z) return fresh;
        var saved = fresh.save(new CompoundTag());
        if (!x) saved.putInt("xCenter", Math.floorDiv(at.getX(), units) * units);
        if (!z) saved.putInt("zCenter", Math.floorDiv(at.getZ(), units) * units);
        return MapItemSavedData.load(saved);
    }

    static void place(ServerLevel level, ItemStack map, BlockPos at) {
        var fresh = MapItem.getSavedData(map, level);
        var fitted = fit(fresh, at);
        if (fitted != fresh) level.setMapData(MapItem.makeKey(MapItem.getMapId(map)), fitted);
        MapItemSavedData.addTargetDecoration(map, at, "+", MapDecoration.Type.TARGET_X);
    }

    private static boolean marked(ItemStack map, BlockPos at) {
        var tag = map.getTag();
        if (tag == null || !tag.contains("map", Tag.TAG_INT) || tag.getInt("map") < 0) return false;
        var icons = tag.getList("Decorations", Tag.TAG_COMPOUND);
        // A Riftstrata merchant produces one native X. Ambiguous lists are not a saleable result.
        if (icons.size() != 1) return false;
        var icon = icons.getCompound(0);
        return "+".equals(icon.getString("id")) && icon.contains("type", Tag.TAG_BYTE)
                && icon.getByte("type") == MapDecoration.Type.TARGET_X.getIcon()
                && icon.contains("x", Tag.TAG_DOUBLE) && icon.getDouble("x") == at.getX()
                && icon.contains("z", Tag.TAG_DOUBLE) && icon.getDouble("z") == at.getZ();
    }

    /** Checked before both pickup paths. This never writes or re-centers an old chart. */
    static boolean saleable(ServerLevel level, ItemStack map, BlockPos at) {
        if (!marked(map, at)) return false;
        var state = MapItem.getSavedData(map, level);
        if (state == null || !level.dimension().equals(state.dimension) || state.scale < 0 || state.scale > 4)
            return false;
        int units = 1 << state.scale;
        return visible(at.getX(), state.centerX, units) && visible(at.getZ(), state.centerZ, units);
    }

    /** Only the freshly scaled blank returned to MapItem.scaleMap. Vanilla still owns the ID,
     * tags, payment and transfer. Ordinary maps, previews, copies, locks and recharts bypass this. */
    public static MapItemSavedData fitScaled(MapItemSavedData fresh, ItemStack map, int amount) {
        var proof = map.getTagElement(VillageWayfinding.MAP_TAG);
        if (proof == null || amount != 1 || fresh.locked || fresh.scale < 1 || fresh.scale > 4
                || !proof.contains("anchor", Tag.TAG_LONG)
                || !fresh.dimension.location().toString().equals(proof.getString("dimension"))
                || VillageWayfinding.routeFor(VillageWayfinding.mapTarget(map)) == null) return fresh;
        var at = BlockPos.of(proof.getLong("anchor"));
        return marked(map, at) ? fit(fresh, at) : fresh;
    }
}
