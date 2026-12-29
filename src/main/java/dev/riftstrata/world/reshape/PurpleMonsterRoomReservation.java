package dev.riftstrata.world.reshape;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;

/** Native monster-room candidate only; pre-write and exact fresh selected Purple
 * or Crimson complex typed source overlap. Ordinary/no-proof cases retain native behaviour.
 * Existing callback identity is preserved for the native verified coremod. */
public final class PurpleMonsterRoomReservation {
    private static final org.slf4j.Logger LOG=com.mojang.logging.LogUtils.getLogger();
    private PurpleMonsterRoomReservation(){}
    private static boolean fresh(ChunkAccess c){
        return c!=null&&c.getClass()==ProtoChunk.class&&!c.isUpgrading()&&!c.isOldNoiseGeneration()&&!c.getStatus().isOrAfter(ChunkStatus.FULL);
    }
    public static boolean deny(WorldGenLevel level,BlockPos origin,int radiusX,int radiusZ){
        if(!(level instanceof WorldGenRegion region)||!Level.OVERWORLD.equals(region.getLevel().dimension())||
            (radiusX!=2&&radiusX!=3)||(radiusZ!=2&&radiusZ!=3))return false;
        var room=new BoundingBox(origin.getX()-radiusX-1,origin.getY()-1,origin.getZ()-radiusZ-1,origin.getX()+radiusX+1,origin.getY()+3,origin.getZ()+radiusZ+1);
        if(room.minY()<region.getMinBuildHeight()||room.maxY()>=region.getMaxBuildHeight())return false;
        try{
            var registry=region.registryAccess().registryOrThrow(Registries.STRUCTURE);
            var purple=registry.get(new ResourceLocation("riftstrata:corruption_rift"));
            var crimson=registry.get(new ResourceLocation("riftstrata:crimson_nest"));if(purple==null&&crimson==null)return false;
            var tiles=new ArrayList<ProtoChunk>(4);ChunkPos root=null;Structure selected=null;
            for(int x=room.minX()>>4;x<=room.maxX()>>4;x++)for(int z=room.minZ()>>4;z<=room.maxZ()>>4;z++){
                if(!region.hasChunk(x,z))return false;
                var supplied=region.getChunk(x,z,ChunkStatus.CARVERS,false);if(!fresh(supplied))return false;
                var c=(ProtoChunk)supplied;tiles.add(c);
                // Only these two exact registered families may own the room.
                // Two different owners, even at the same root, are ambiguous.
                for(var entry:c.getAllReferences().entrySet()){
                    var type=entry.getKey();var refs=entry.getValue();
                    if((type!=purple&&type!=crimson)||refs.isEmpty())continue;
                    if(refs.size()!=1)return false;
                    var actual=new ChunkPos(refs.iterator().nextLong());
                    if(root!=null&&(!root.equals(actual)||selected!=type))return false;
                    root=actual;selected=type;
                }
            }
            if(root==null||selected==null||tiles.size()>4||!region.hasChunk(root.x,root.z))return false;
            var owner=region.getChunk(root.x,root.z,ChunkStatus.STRUCTURE_STARTS,false);
            if(!fresh(owner))return false;
            var start=owner.getStartForStructure(selected);
            if(start==null||!start.isValid()||start.getStructure()!=selected||!start.getChunkPos().equals(root)||start.getPieces().size()!=1||!(start.getPieces().get(0) instanceof AdaptiveSurfacePiece piece)||!piece.validSurface()||!piece.rootChunk().equals(root))return false;
            boolean isPurple=selected==purple;
            if(isPurple?!(piece.nativeFamily().equals("purple_complex_w")||piece.nativeFamily().equals("purple_complex_e"))
                    :!(piece.nativeFamily().equals("crimson_complex_w")||piece.nativeFamily().equals("crimson_complex_e")))return false;
            if(!piece.structureId().equals(isPurple?"riftstrata:corruption_rift":"riftstrata:crimson_nest"))return false;
            int count=0;BlockPos first=null;
            for(var c:tiles){
                var tile=c.getPos();
                // Fail open for *any* other nonempty native reference, even
                // if its bounds may not intersect. No foreign root acquisition.
                for(var entry:c.getAllReferences().entrySet()){
                    if(entry.getValue().isEmpty())continue;
                    if(entry.getKey()==selected&&entry.getValue().size()==1&&entry.getValue().contains(root.toLong()))continue;
                    return false;
                }
                // An already existing BE anywhere in the native write room
                // must retain normal native behaviour and later source HOLD.
                for(int x=Math.max(tile.getMinBlockX(),room.minX());x<=Math.min(tile.getMaxBlockX(),room.maxX());x++)
                    for(int z=Math.max(tile.getMinBlockZ(),room.minZ());z<=Math.min(tile.getMaxBlockZ(),room.maxZ());z++)
                        for(int y=room.minY();y<=room.maxY();y++){
                            var p=new BlockPos(x,y,z);
                            if(c.getBlockEntities().containsKey(p)||c.getBlockEntityNbt(p)!=null)return false;
                        }
                if(!c.getReferencesForStructure(selected).contains(root.toLong()))continue;
                if(Math.max(Math.abs(root.x-tile.x),Math.abs(root.z-tile.z))>8)return false;
                var overlap=piece.roomOverlap(region,c,room);if(overlap==null)return false;
                if(overlap.count()>0){
                    if(!region.ensureCanWrite(overlap.first()))return false;
                    if(first==null)first=overlap.first();count+=overlap.count();
                }
            }
            if(count<=0||count>405||first==null)return false;
            if(isPurple)LOG.info("RIFTSTRATA_PURPLE_ROOM_VETO root={} center={} origin={} rx={} rz={} firstSource={} overlapRows={}",root,region.getCenter(),origin,radiusX,radiusZ,first,count);
            else LOG.info("RIFTSTRATA_CRIMSON_ROOM_VETO root={} center={} origin={} rx={} rz={} firstSource={} overlapRows={}",root,region.getCenter(),origin,radiusX,radiusZ,first,count);
            return true;
        }catch(RuntimeException unavailable){return false;}
    }
}
