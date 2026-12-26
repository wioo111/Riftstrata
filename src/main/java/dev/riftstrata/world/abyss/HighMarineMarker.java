package dev.riftstrata.world.abyss;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
/** Side offset is serialized in new ROOTs only. Both pairs are diagonal to
 * every cardinal approach and outside the exact wet x3..5,z7..9 square. */
final class HighMarineMarker {
    private static final int[] SIDES={2,6,1,7};
    static int count(){return SIDES.length;}
    static boolean valid(int side,MarineAdaptivePiece.Role role,boolean vent,int top,int base){return side>=1&&side<=SIDES.length&&role==MarineAdaptivePiece.Role.ROOT&&vent&&(long)top>base+48L&&(long)top<base+383L;}
    static BlockPos position(MarineAdaptivePiece p,int side,boolean down){
        // Cyan short descending cue on the actual z+ axis; warm tall
        // returning cue on the opposite z- axis. No cardinal swim ray.
        return position(p.getPosition(),p.getRotation(),p.upperTop(),side,down);
    }
    private static BlockPos position(BlockPos pos,Rotation rot,int top,int side,boolean down){
        return pos.offset(StructureTemplate.transform(new BlockPos(SIDES[side-1],top-pos.getY(),down?10:7),Mirror.NONE,rot,BlockPos.ZERO));
    }
    static boolean sameChunk(BlockPos pos,Rotation rot,int top,int side){
        return side>=1&&side<=SIDES.length&&new ChunkPos(position(pos,rot,top,side,false)).equals(new ChunkPos(position(pos,rot,top,side,true)));
    }
}
