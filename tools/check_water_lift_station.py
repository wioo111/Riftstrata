"""Exact attached module host, both vanilla travel options and dry terrain predicates."""
from collections import deque
from pathlib import Path
from tempfile import TemporaryDirectory
import os
import re
import subprocess
import sys
import json

import generate_ancient as n
from generate_shallow_prison import matches

if not __debug__:raise SystemExit("Lift verification requires assertions")
from generate_facility_water_lift import lift, raw_nbt, verify
from generate_water_lift_station import station, write, SHIFT

root=n.ROOT
raw=lift()
assert verify(raw)==37
raw_module=root/"structures/ancient/facility_water_lift.nbt"
assert matches(raw_module,raw_module.read_bytes(),raw_nbt(raw))
host=station()
for p,state in lift(live_signs=True).blocks.items():
    assert host.blocks[tuple(a+b for a,b in zip(p,SHIFT))]==state
b={p:state[0] for p,state in host.blocks.items()}
dry={"air","ladder","spruce_sign","warped_wall_sign"}
wet=dry|{"water"}
assert {p for p,s in b.items() if s=="water"}=={(8,y,15) for y in range(2,10)}

# Test the exact authored collision proxy / foot transitions. No native climbing/bubbles claimed.
def traverse(start, allow_water):
    chosen=wet if allow_water else dry
    def here(p):
        x,y,z=p
        if not all(b.get((x,y+dy,z)) in chosen for dy in (0,1)): return False
        return (b.get((x,y,z)) in {"ladder","water"} or
                b.get((x,y-1,z)) not in {None,"air","warped_wall_sign","spruce_sign","water"}
                or (allow_water and b.get((x,y-1,z))=="water"))
    q=deque([start]);seen=set(q)
    assert here(start)
    while q:
        x,y,z=q.popleft()
        for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
            for dh in (-1,0,1):
                p=(x+dx,y+dh,z+dz)
                if not here(p) or p in seen: continue
                if dh>0 and b.get((x,y+2,z)) not in chosen or dh<0 and b.get((p[0],y+1,p[2])) not in chosen:
                    continue
                q.append(p);seen.add(p)
        for dh in (-1,1):
            p=(x,y+dh,z)
            if p in seen or not here(p):continue
            medium={"ladder","water"} if allow_water else {"ladder"}
            if b.get((x,y,z)) in medium or b.get(p) in medium:
                q.append(p);seen.add(p)
    return seen
lower=(8,9,0); upper=(19,9,13)
assert upper in traverse(lower,False)
assert lower in traverse(upper,False)
assert (8,2,15) in traverse(lower,True) and (8,9,15) in traverse(upper,True)
assert (8,2,15) not in traverse(lower,False)
for x in (7,8,9):
    for i in range(8):
        p=(x,1+i,9-i)
        assert host.blocks[p][0]=="deepslate_tile_stairs" and dict(host.blocks[p][1])["facing"]=="north"
for r in range(4):
    def rot(x,z):return ((x,z),(-z,x),(-x,-z),(z,-x))[r]
    a=rot(8,14); c=rot(7,14)
    assert abs(a[0]-c[0])+abs(a[1]-c[1])==1
    assert ((a[0]-c[0],a[1]-c[1])==((1,0),(0,1),(-1,0),(0,-1))[r])
with TemporaryDirectory() as t:
    n.ROOT=Path(t);write()
    for p in n.ROOT.rglob("*"):
        if p.is_file():assert matches(p,(root/p.relative_to(n.ROOT)).read_bytes(),p.read_bytes()),p
    pool=json.loads((n.ROOT/"worldgen/template_pool/facility/water_lift_station.json").read_text())
    loc=pool["elements"][0]["element"]["location"].split(":",1)[1]
    assert (n.ROOT/"structures"/(loc+".nbt")).is_file()
    n.ROOT=root
# dc31903ec254f41534e7b494328be4348b2fb746ef7a6f2b4a214650c0ee82c8
# replaced the historical flat-footprint/approachable terrain veto with a
# shared native admission and a bounded owned adaptive approach. Test the
# active path, not the now-inactive historical rectangle predicates.
java_world=root.parents[2]/"java/dev/riftstrata/world"
source_paths={
    "lift":java_world/"facilities/WaterLiftStationStructure.java",
    "admission":java_world/"facilities/FacilityAdaptiveAdmission.java",
    "access":java_world/"abyss/FacilityAccessPlan.java",
    "piece":java_world/"abyss/MarineAdaptivePiece.java",
}
def compact(text):return re.sub(r"\s+","",text)
guards=[
    ("actual generation delegation","lift","var plan=nativePlan(c,null);"),
    ("fail closed generation","lift","if(plan.verdict()!=dev.riftstrata.world.reshape.NativeStructureProtection.Verdict.CLEAR||plan.pieces().isEmpty())return Optional.empty();"),
    ("exact lift role","lift","return FacilityAdaptiveAdmission.plan(c,startPool,dev.riftstrata.world.abyss.MarineAdaptivePiece.Role.LIFT,confined);"),
    ("exact root asset","admission",'case LIFT->"riftstrata:ancient/facility/water_lift_station"'),
    ("exact one pool","admission","pool.value().size()!=1"),
    ("exact stock root","admission","parts.size()!=1||!(parts.get(0) instanceof PoolElementStructurePiece root)||!root.getJunctions().isEmpty()"),
    ("actual biome validity","admission","!c.validBiome().test(c.biomeSource().getNoiseBiome"),
    ("height sample without chunk creation","admission","c.chunkGenerator().getBaseHeight(p.getX(),p.getZ(),Heightmap.Types.WORLD_SURFACE_WG,c.heightAccessor(),c.randomState())"),
    ("two actual exterior surface lanes","admission","for(int lane=0;lane<=1;lane++)grade=Math.max(grade,surface(c,at(actual,turn,port.at(lane,9,0))))"),
    ("grade bounded within build height","admission","grade=clamp(grade,lo,hi-4);"),
    ("grade stored relative to exact root","admission","local[i]=grade-floor;"),
    ("owned adaptive piece constructed","admission","MarineAdaptivePiece.createFacility(c,role,new ResourceLocation(expected(role)),actual,turn,local[0],local[1])"),
    ("stock protected native relation","admission","var verdict=MarineAdaptivePiece.stock(c,survey,pieces);if(verdict!=CLEAR)return MarineAdaptivePiece.Plan.failure(verdict);"),
    ("higher protected native relation","admission","verdict=MarineAdaptivePiece.higher(c,survey,pieces,setId(role));if(verdict!=CLEAR)return MarineAdaptivePiece.Plan.failure(verdict);"),
    ("two exact original exterior ports","access","case LIFT->List.of(new Port(new BlockPos(7,9,0),Direction.NORTH,Direction.EAST),new Port(new BlockPos(19,9,12),Direction.EAST,Direction.SOUTH))"),
    ("one-step grade path","access","if(Math.abs(delta)<=7){for(int d=1;d<=8;d++)dryRow(cells,p,d,start+Integer.signum(delta)*Math.min(Math.abs(delta),d-1));return;}"),
    ("two dry ladders and backed floor","access","set(cells,p,-1,d,y,STONE);set(cells,p,0,d,y,y<=hi+1?ladder:AIR);set(cells,p,1,d,y,AIR);set(cells,p,2,d,y,STONE);"),
    ("four blocks clearance at landings","access","for(int y=foot;y<=foot+3;y++)set(cells,p,lane,d,y,AIR);"),
    ("finite grade domain","access","Math.abs((long)a)>383||Math.abs((long)b)>383"),
    ("both dry approaches","access","else{dry(cells,ports.get(0),a);dry(cells,ports.get(1),b);}"),
    ("owned route precedence over transparent shell","access","route.putIfAbsent(p,Blocks.GLASS.defaultBlockState());"),
    ("actual source template checked","piece","if(t.isEmpty()||e.isEmpty()||!sourceMatches(t.get(),role,id)||rows(t.get())==null)return Optional.empty();"),
    ("bounded actual owned footprint","piece","if(full.minY()<c.heightAccessor().getMinBuildHeight()+1||full.maxY()>=c.heightAccessor().getMaxBuildHeight()||!within(c.chunkPos(),full))return Optional.empty();"),
    ("rotated local actual writes","piece","out.put(local(p.getX(),p.getY(),p.getZ()),e.getValue().rotate(getRotation()));"),
    ("no authored-route overlap","piece",'if(expected.putIfAbsent(e.getKey(),e.getValue())!=null){hold(chunk,"extra overlap",e.getKey());return;}'),
    ("centered valid native worldgen only","piece","if(!valid||!(level instanceof WorldGenRegion region)||!chunk.equals(region.getCenter()))return;"),
    ("old upgrading FULL chunk rejection","piece","if(supplied==null||supplied.getClass()!=ProtoChunk.class||supplied.isUpgrading()||supplied.isOldNoiseGeneration()||supplied.getStatus().isOrAfter(ChunkStatus.FULL))return;"),
    ("native exact root reference","piece","if(own==null)return null;var refs=proto.getReferencesForStructure(own);if(!refs.contains(rootKey)&&local.toLong()!=rootKey)return null;"),
    ("complete native facility root witness","piece","if(role==Role.WRECK?!completeWreck(ownStart):FacilityAccessPlan.facility(role)?!completeFacility(ownStart):role==Role.PALACE||role==Role.RETURN?!completePalace(ownStart):!completeAbyss(ownStart))return null;"),
    ("foreign unresolved reference fail closed","piece",'var protection=foreign(region,proto,chunk);if(protection==null){hold(chunk,"reference",getPosition());return;}'),
    ("no old/player/foreign writes","piece","boolean owned=writable.isInside(p)&&!protectedAt(protection,p)&&!old.hasBlockEntity()&&proto.getBlockEntity(p)==null;"),
]
def require_active(sources):
    for label,kind,token in guards:
        assert compact(token) in sources[kind],label
    assert "getChunk(" not in sources["admission"] and "setBlock(" not in sources["admission"],"admission is a query/plan only"
    assert compact("private static boolean within(ChunkPos root,BoundingBox b)") in sources["piece"],"source footprint bound"
sources={k:compact(v.read_text()) for k,v in source_paths.items()}
require_active(sources)
# Mutation controls show the new guard does not simply approve all source.
negative=0
for label,kind,token in guards:
    fragment=compact(token)
    altered=dict(sources);altered[kind]=altered[kind].replace(fragment,"")
    try:require_active(altered)
    except AssertionError:negative+=1
    else:raise AssertionError("missing active guard accepted: "+label)
assert negative==len(guards)

# Replay the existing independent dry-route model on the ACTUAL two lift
# ports. No real player/world is implied. Existing original authored
# module, both internal egress routes, and source regeneration checks above
# are untouched. Recheck boundary clearances, ladder backing, rotation,
# exact authored non-overlap and shell exposure with the adaptive path.
from world.check_recovery_facilities import PORTS,dry,at,rotate
from world.generate_lift_seal import masks,add,D as SEAL_D,source as seal_source,OUT as SEAL_OUT
from itertools import product
ports=PORTS["LIFT"]
assert ports==(((7,9,0),(0,-1),(1,0)),((19,9,12),(1,0),(0,1)))
original,seals,exposed,components=masks()
assert len(original)==1379 and len(seals)==233 and len(exposed)==130 and SEAL_OUT.read_text()==seal_source(seals)
assert all(original[at(p,l,0,y)]=="air" for p in ports for l in (0,1) for y in (9,10))
grades=(-350,-180,-20,-8,-1,0,1,2,8,9,10,16,40,100,180,350)
profiles=0
for p in ports:
    for end in grades:
        model=dry(p,end)
        assert not set(model)&set(original)
        for r in range(4):
            mapped={(rotate(x,z,r)[0],y,rotate(x,z,r)[1]) for x,y,z in model}
            assert len(mapped)==len(model)
            assert all(-8<=(8+x)//16<=8 and -8<=(8+z)//16<=8 for x,y,z in mapped)
            profiles+=1
assert profiles==128
sealed_profiles=0
for a,b in product((-180,-20,-1,9,12,16,40,180,350),repeat=2):
    world=dict(original)
    for p,y in zip(ports,(a,b)):world.update(dry(p,y))
    for pos in seals:world.setdefault(pos,"glass")
    permitted={at(p,l,9,y) for p,e in zip(ports,(a,b)) for l in (0,1) for y in range(e,e+4)}
    for pos,material in world.items():
        if material not in ("air","ladder"):continue
        for d in (SEAL_D[0],SEAL_D[1],SEAL_D[2],SEAL_D[4],SEAL_D[5]):
            q=add(pos,d);assert q in world or q in permitted,(a,b,pos,q)
    sealed_profiles+=1
assert sealed_profiles==81
src=source_paths["lift"].read_text()
# Retain the optional old Java utility check as a historical helper check,
# distinct from the active adaptive admission. It cannot accept gameplay.
print(f"PASS active lift source contract {len(guards)} guards, {negative} negative mutations, {profiles} rotated dry profiles, {sealed_profiles} paired transparent shell profiles; static only.")
if "--java" in sys.argv:
    method=re.search(r"static boolean dryFit\([^\n]+\{.*?\n    \}",src,re.S).group(0)
    with TemporaryDirectory() as t:
        main=Path(t)/"LiftCheck.java"
        main.write_text("import java.util.function.IntPredicate; class LiftCheck {\n"+method+"""
        public static void main(String[] a) {
            if (!dryFit(40,51,y->true)||dryFit(51,40,y->true)||dryFit(40,51,y->y!=40)
                ||dryFit(40,51,y->y!=45)||dryFit(40,51,y->y!=51)) throw new AssertionError();
            System.out.println("PASS five production Java dry-fit boundary/negative cases.");
        }}
        """)
        subprocess.run([os.environ.get("JAVA","java"),str(main)],check=True)
print("PASS exact raw module, all rotated supports, double dry egresses, connected wet and dry routes and deterministic host links.")
