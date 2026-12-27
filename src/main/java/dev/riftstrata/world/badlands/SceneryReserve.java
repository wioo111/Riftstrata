package dev.riftstrata.world.badlands;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Exact only-own scenic columns relinquished to a native stock start. No stock writes are changed. */
final class SceneryReserve {
    private SceneryReserve(){}
    static final int MAX_COLUMNS=4096;
    record Rect(int x0,int z0,int x1,int z1){
        int area(){return (x1-x0+1)*(z1-z0+1);}
        boolean contains(int x,int z){return x>=x0&&x<=x1&&z>=z0&&z<=z1;}
        boolean allowed(){
            if(x0<0||z0<0||x1>=224||z1>=224||x0>x1||z0>z1||area()>MAX_COLUMNS)return false;
            for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++)if(!BadlandsProductionSource.metadata().sceneryAllowed(x,z))return false;
            return true;
        }
        int[] encode(){return new int[]{x0,z0,x1,z1};}
    }
    record Projection(boolean intersectsApproach,Rect core){}
    static Projection project(BadlandsProductionTown.Instance i,BoundingBox b){
        var a=i.local(new BlockPos(b.minX(),i.origin().getY(),b.minZ()));
        var z=i.local(new BlockPos(b.maxX(),i.origin().getY(),b.maxZ()));
        int x0=Math.min(a.getX(),z.getX()),x1=Math.max(a.getX(),z.getX());
        int z0=Math.min(a.getZ(),z.getZ()),z1=Math.max(a.getZ(),z.getZ());
        boolean approach=x0<=79&&x1>=64&&z0<=(i.adaptiveApproachMode()==3?255:239)&&z1>=224;
        int lx=Math.max(0,x0),lz=Math.max(0,z0),hx=Math.min(223,x1),hz=Math.min(223,z1);
        return new Projection(approach,lx<=hx&&lz<=hz?new Rect(lx,lz,hx,hz):null);
    }
}
