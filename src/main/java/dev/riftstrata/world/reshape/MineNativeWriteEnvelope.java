package dev.riftstrata.world.reshape;

import java.util.*;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftStructure;

/** Extra possible stock mineshaft writes, not a new structure or world query.
 * Native corridor/crossing planks descend one block, the exact corridor support
 * anchors may extend bounded pillars/chains, room entrances may extend above
 * the child's nominal room box. Preserve the native AABBs separately. */
final class MineNativeWriteEnvelope {
    private MineNativeWriteEnvelope(){}
    private static final String PREFIX="net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces$";
    static boolean isMineshaft(String id){return id.equals("minecraft:mineshaft")||id.equals("minecraft:mineshaft_mesa");}
    private static String kind(StructurePiece p){String n=p.getClass().getName();return n.startsWith(PREFIX)?n.substring(PREFIX.length()):"";}
    private static boolean add(Map<List<Integer>,BoundingBox> out,int x0,int y0,int z0,int x1,int y1,int z1,int min,int max){
        y0=Math.max(y0,min);y1=Math.min(y1,max);if(y0>y1)return true;
        if(x0>x1||z0>z1)return false;
        var key=List.of(x0,y0,z0,x1,y1,z1);
        if(!out.containsKey(key)){if(out.size()>=4096)return false;out.put(key,new BoundingBox(x0,y0,z0,x1,y1,z1));}
        return true;
    }
    static Optional<List<BoundingBox>> extra(StructureStart start,int min,int max){
        try{
            if(start.getStructure().getClass()!=MineshaftStructure.class||min>=max||start.getPieces().isEmpty()||start.getPieces().size()>512)return Optional.empty();
            var out=new LinkedHashMap<List<Integer>,BoundingBox>();var rooms=new ArrayList<StructurePiece>();
            for(var p:start.getPieces()){
                var b=p.getBoundingBox();String k=kind(p);int floor=Math.subtractExact(b.minY(),1);
                if(k.equals("MineShaftStairs"))continue;
                if(k.equals("MineShaftRoom")){if(p.getOrientation()!=null)return Optional.empty();rooms.add(p);continue;}
                if(!k.equals("MineShaftCorridor")&&!k.equals("MineShaftCrossing"))return Optional.empty();
                if(!add(out,b.minX(),floor,b.minZ(),b.maxX(),floor,b.maxZ(),min,max))return Optional.empty();
                if(k.equals("MineShaftCrossing")){if(p.getOrientation()!=null)return Optional.empty();continue;}
                Direction d=p.getOrientation();if(d==null||!d.getAxis().isHorizontal()||b.getYSpan()!=3)return Optional.empty();
                int length=d.getAxis()==Direction.Axis.Z?b.getZSpan():b.getXSpan();
                if((d.getAxis()==Direction.Axis.Z?b.getXSpan():b.getZSpan())!=3||length%5!=0||length<5||length>20)return Optional.empty();
                int[] zs=length==5?new int[]{2}:new int[]{2,length-3};
                for(int x:new int[]{0,2})for(int z:zs){
                    int wx,wz;
                    switch(d){
                        case SOUTH->{wx=b.minX()+x;wz=b.minZ()+z;}
                        case WEST->{wx=b.maxX()-z;wz=b.minZ()+x;}
                        case NORTH->{wx=b.minX()+x;wz=b.maxZ()-z;}
                        case EAST->{wx=b.minX()+z;wz=b.minZ()+x;}
                        default->{return Optional.empty();}
                    }
                    if(wx<b.minX()||wx>b.maxX()||wz<b.minZ()||wz>b.maxZ()||
                        !add(out,wx,Math.subtractExact(floor,21),wz,wx,Math.addExact(floor,51),wz,min,max))return Optional.empty();
                }
            }
            // Native room addChildren stores the immediate depth+1 child box's
            // lateral/Y span and a two-cell wall band. PostProcess uses only
            // maxY-2..maxY. Include every such actual adjacent child, a superset
            // even if a custom surrounding topology has coincident siblings.
            if(rooms.size()!=1)return Optional.empty();
            for(var room:rooms){var a=room.getBoundingBox();int depth=Math.addExact(room.getGenDepth(),1);
                for(var p:start.getPieces()){
                    if(p==room||p.getGenDepth()!=depth)continue;
                    var b=p.getBoundingBox();int y=Math.subtractExact(b.maxY(),2),Y=b.maxY();boolean ok=true;
                    if(b.maxZ()==a.minZ()-1)ok&=add(out,b.minX(),y,a.minZ(),b.maxX(),Y,a.minZ()+1,min,max);
                    if(b.minZ()==a.maxZ()+1)ok&=add(out,b.minX(),y,a.maxZ()-1,b.maxX(),Y,a.maxZ(),min,max);
                    if(b.maxX()==a.minX()-1)ok&=add(out,a.minX(),y,b.minZ(),a.minX()+1,Y,b.maxZ(),min,max);
                    if(b.minX()==a.maxX()+1)ok&=add(out,a.maxX()-1,y,b.minZ(),a.maxX(),Y,b.maxZ(),min,max);
                    if(!ok)return Optional.empty();
                }
            }
            return Optional.of(List.copyOf(out.values()));
        }catch(RuntimeException|LinkageError unavailable){return Optional.empty();}
    }
}
