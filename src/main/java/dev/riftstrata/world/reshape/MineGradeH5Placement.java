package dev.riftstrata.world.reshape;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;

/** Pure optional preference regions for the new authored h5 only. The exact
 * role roster extrema come from the immutable port25 and port26 contracts; no native
 * reads, no new root/profile/representative, and no authorization to write.
 * Existing stock, host quart, mainHost, role and physical gates remain required.
 */
final class MineGradeH5Placement {
    private MineGradeH5Placement() {}
    // Exact complete boundary envelope for both original 465-row port25 and
    // new 495-row port26 contracts in both arms; eligibility is identical.
    // Includes root body seal/anchors, required dry boundary, inner/outer collars
    // and original x8 join. Not the smaller 426-row wet-only clip.
    static final Box COMPLETE=new Box(1,0,14,8,9,24);
    static boolean sameClip(BlockPos origin,Rotation turn,MineGradeCavity.Work work){
        work.op();var box=MineModularLayout.worldBox(COMPLETE,origin,turn);
        return (box.x0()>>4)==(box.x1()>>4)&&(box.z0()>>4)==(box.z1()>>4);
    }
    static boolean candidate(ChunkPos root,BlockPos origin,Rotation turn,MineGradeCavity.Work work){
        work.op();return MineModularLayout.mainHost(root,origin,turn,1,11)&&sameClip(origin,turn,work);
    }
    private static Box intersection(Box a,Box b){
        int x0=Math.max(a.x0(),b.x0()),y0=Math.max(a.y0(),b.y0()),z0=Math.max(a.z0(),b.z0());
        int x1=Math.min(a.x1(),b.x1()),y1=Math.min(a.y1(),b.y1()),z1=Math.min(a.z1(),b.z1());
        return x0>x1||y0>y1||z0>z1?null:new Box(x0,y0,z0,x1,y1,z1);
    }
    /** Optional exact regions inside the original already-eligible host quarts.
     * Only use after the previous ordinary candidate has its existing completed
     * negative and in one remaining ORIGINAL representative slot. No region is
     * a claimed feasible point: original rootSearch.nearestWithin and all
     * native/physical predicates still execute; a cap propagates UNKNOWN.
     * The list must not be used to replace prior ordinary unproven options.
     */
    static List<Box> regions(List<Box> eligible,BlockPos base,Rotation turn,MineGradeCavity.Work work){
        if(eligible.size()>96)throw new IllegalArgumentException("original host quart cap");
        var extent=MineModularLayout.worldBox(COMPLETE,BlockPos.ZERO,turn);
        var out=new ArrayList<Box>();var inverse=MineModularLayout.inverse(turn);
        for(var local:eligible){
            work.op();if(local.x1()-local.x0()>3||local.y1()-local.y0()>3||local.z1()-local.z0()>3)throw new IllegalArgumentException("original host quart extent");
            var worldOrigins=MineModularLayout.worldBox(local,base,turn);
            int tx0=Math.addExact(worldOrigins.x0(),extent.x0())>>4,tx1=Math.addExact(worldOrigins.x1(),extent.x0())>>4;
            int tz0=Math.addExact(worldOrigins.z0(),extent.z0())>>4,tz1=Math.addExact(worldOrigins.z1(),extent.z0())>>4;
            for(int cx=tx0;cx<=tx1;cx++)for(int cz=tz0;cz<=tz1;cz++){
                work.op();int wx=Math.multiplyExact(cx,16),wz=Math.multiplyExact(cz,16);
                var allowed=new Box(Math.subtractExact(wx,extent.x0()),worldOrigins.y0(),Math.subtractExact(wz,extent.z0()),Math.subtractExact(Math.addExact(wx,15),extent.x1()),worldOrigins.y1(),Math.subtractExact(Math.addExact(wz,15),extent.z1()));
                var hit=intersection(worldOrigins,allowed);if(hit==null)continue;
                var translated=hit.translate(new Point(Math.negateExact(base.getX()),Math.negateExact(base.getY()),Math.negateExact(base.getZ())));
                var result=MineModularLayout.worldBox(translated,BlockPos.ZERO,inverse);
                work.op();if(intersection(local,result)==null||!intersection(local,result).equals(result))throw new IllegalArgumentException("clip escaped original quart");
                out.add(result);work.frontier(out.size());
            }
        }
        return List.copyOf(out);
    }
}
