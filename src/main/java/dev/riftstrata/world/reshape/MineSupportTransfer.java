package dev.riftstrata.world.reshape;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Exact short, same-clip under-slab transfer to an unprotected native bearing.
 * The original authored floor is retained. All beam/pillar cells are derived
 * from its typed endpoints; the live writer never recomputes an alternative. */
record MineSupportTransfer(BlockPos floor, BlockPos anchor, int bearingY, int protectedY) {
    static final String TAG="SurfaceMineSupports";
    static final int MAX_SPAN=4,MAX_TRANSFERS=128;
    static final Comparator<BlockPos> ORDER=Comparator.comparingInt((BlockPos p)->p.getX()).thenComparingInt(p->p.getZ()).thenComparingInt(p->p.getY());
    MineSupportTransfer {
        floor=floor.immutable();anchor=anchor.immutable();
        long dx=(long)anchor.getX()-floor.getX(),dz=(long)anchor.getZ()-floor.getZ();
        if(floor.getY()!=anchor.getY()||dx!=0&&dz!=0||Math.abs(dx)+Math.abs(dz)<1||Math.abs(dx)+Math.abs(dz)>MAX_SPAN
                ||!new ChunkPos(floor).equals(new ChunkPos(anchor))||bearingY>=floor.getY()||bearingY<-63||protectedY>=floor.getY()-1||protectedY<-64||floor.getY()>318)
            throw new IllegalArgumentException("mine support endpoints");
    }
    List<BlockPos> span(){
        int dx=Integer.signum(anchor.getX()-floor.getX()),dz=Integer.signum(anchor.getZ()-floor.getZ());var out=new ArrayList<BlockPos>();
        for(var at=floor;!at.equals(anchor);at=at.offset(dx,0,dz))out.add(at);out.add(anchor);return List.copyOf(out);
    }
    BlockPos bearing(){return anchor.atY(bearingY);}
    static boolean valid(List<MineSupportTransfer> values,BoundingBox bounds){
        if(values.size()>MAX_TRANSFERS)return false;
        var starts=new HashSet<BlockPos>();var beamFloors=new HashSet<BlockPos>();var anchors=new HashMap<BlockPos,Integer>();BlockPos prior=null;
        for(var v:values){if(prior!=null&&ORDER.compare(prior,v.floor())>=0||!starts.add(v.floor()))return false;prior=v.floor();
            for(var p:v.span()){if(!bounds.isInside(p))return false;if(!p.equals(v.anchor()))beamFloors.add(p);}
            var old=anchors.putIfAbsent(v.anchor(),v.bearingY());if(old!=null&&old!=v.bearingY())return false;}
        return starts.equals(beamFloors)&&Collections.disjoint(starts,anchors.keySet());
    }
    static Map<BlockPos,MineSupportTransfer> index(List<MineSupportTransfer> values,boolean anchor){
        if(values.isEmpty())return Map.of();var out=new HashMap<BlockPos,MineSupportTransfer>();
        for(var t:values)out.putIfAbsent(anchor?t.anchor():t.floor(),t);return Map.copyOf(out);
    }
    static void save(CompoundTag tag,List<MineSupportTransfer> values){
        if(values.isEmpty())return;var rows=new ListTag();
        for(var v:values){var row=new CompoundTag();row.putLong("Floor",v.floor().asLong());row.putLong("Anchor",v.anchor().asLong());row.putInt("BearingY",v.bearingY());row.putInt("ProtectedY",v.protectedY());rows.add(row);}tag.put(TAG,rows);
    }
    static Optional<List<MineSupportTransfer>> load(CompoundTag tag, boolean grade, BoundingBox bounds){
        if(!tag.contains(TAG))return Optional.of(List.of());
        try{if(!grade||!tag.contains(TAG,Tag.TAG_LIST))return Optional.empty();var rows=tag.getList(TAG,Tag.TAG_COMPOUND);if(rows.isEmpty()||rows.size()>MAX_TRANSFERS)return Optional.empty();
            var out=new ArrayList<MineSupportTransfer>();for(var el:rows){var row=(CompoundTag)el;if(!row.getAllKeys().equals(Set.of("Floor","Anchor","BearingY","ProtectedY"))||!row.contains("Floor",Tag.TAG_LONG)||!row.contains("Anchor",Tag.TAG_LONG)||!row.contains("BearingY",Tag.TAG_INT)||!row.contains("ProtectedY",Tag.TAG_INT))return Optional.empty();out.add(new MineSupportTransfer(BlockPos.of(row.getLong("Floor")),BlockPos.of(row.getLong("Anchor")),row.getInt("BearingY"),row.getInt("ProtectedY")));}
            return valid(out,bounds)?Optional.of(List.copyOf(out)):Optional.empty();
        }catch(RuntimeException malformed){return Optional.empty();}
    }
}
