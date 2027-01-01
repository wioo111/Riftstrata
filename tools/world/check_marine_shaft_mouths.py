"""Actual NBT source collar ownership, rigid layout and negative cases.
No native player/collision, gravity, flora, permission or generation success claimed.
"""
from collections import Counter
from pathlib import Path
import argparse,json,re,hashlib
import check_marine_shaft_access as g
ROOT=Path(__file__).resolve().parents[2]
WATER=g.state('water')

def ring():
    cells=set()
    for x,z in g.PORTS:
        for y in (12,13,14):
            for j in (-1,0,1):
                cells.update(((x-3,y,z+j),(x+3,y,z+j),(x+j,y,z-3),(x+j,y,z+3)))
    assert len(cells)==144
    return cells

def gaps(rows):
    cells=ring()
    assert all(rows[p]==WATER for p in cells&rows.keys())
    missing=cells-rows.keys()
    assert not ({(x,15,z)for x,y,z in missing}&rows.keys())
    return missing

def bounds(spec):
    name,o,q,role=spec
    dims={'root':(31,384,29),'body':(31,27,31),'shaft':(5,27,5),'turn':(7,7,7),'marker':(1,8,1)}
    d=dims.get(role)
    if d is None:d=(7,7,int(name.split('_')[-1]))
    pts=[g.add(o,g.rot((x,y,z),q))for x in(0,d[0]-1)for y in(0,d[1]-1)for z in(0,d[2]-1)]
    return tuple(min(p[i]for p in pts)for i in range(3)),tuple(max(p[i]for p in pts)for i in range(3))

def inside(p,b):return all(b[0][i]<=p[i]<=b[1][i]for i in range(3))
def read(name):return g.read(g.R/(name+'.nbt'))
def snapshot(log,owners):
    data=log.read_bytes();bad=[];seen=set();physical={}
    for ln,line in enumerate(data.decode().splitlines(),1):
        m=re.search(r'MARINE100 CELL site=(\d+) sample=(\d+) local=(-?\d+,-?\d+,-?\d+) world=(-?\d+,-?\d+,-?\d+) code=(\d+) ok=(true|false) state=(.*?) source=(\w+)$',line)
        if not m:continue
        i,s,loc,w,code,ok,state,source=m.groups()
        local=tuple(map(int,loc.split(',')));world=tuple(map(int,w.split(',')))
        assert int(i)<20 and int(s) in (1,2)
        if int(code)==9:
            physical[int(i),int(s),local]=state
        if ok=='true':continue
        if int(code)==9:
            b,off=owners[int(i)];p=g.add(off,local);tab=read('district/body_'+b+'_full')
            assert p in ring()
            actual=g.get(tab,p)
            solid=state in ('Block{minecraft:sand}','Block{minecraft:stone}','Block{minecraft:dirt}','Block{minecraft:gravel}','Block{minecraft:andesite}','Block{minecraft:diorite}','Block{minecraft:granite}')
            bad.append(dict(line=ln,site=int(i),sample=int(s),local=local,world=world,body=b,bodyLocal=p,authored=actual,solid=solid,state=state,source=source))
            if solid:assert p in gaps(tab),(i,p,actual)
        seen.add((i,code))
    assert any(q['world']==(-7305,41,7776)and q['solid'] for q in bad)
    assert len(physical)==1440 and data.count(b'MARINE100 RESULT phase=physical sites=20 rows=8480 defects=62')==1
    faces=[]
    for i in range(20):
        for s in (1,2):
            for label,fn in [('W',lambda j,y:(-1,y,j)),('E',lambda j,y:(5,y,j)),('N',lambda j,y:(j,y,-1)),('S',lambda j,y:(j,y,5))]:
                open_lanes=[]
                straight=[]
                for j in (1,2,3):
                    a=[physical[i,s,fn(j,y)]for y in (1,2)]
                    if all(v.startswith(('Block{minecraft:water}','Block{minecraft:bubble_column}','Block{minecraft:air}'))for v in a):straight.append(j)
                    if all(v.startswith(('Block{minecraft:water}','Block{minecraft:bubble_column}','Block{minecraft:air}','Block{minecraft:kelp','Block{minecraft:seagrass}','Block{minecraft:tall_seagrass}'))for v in a):open_lanes.append(j)
                faces.append(dict(site=i,sample=s,face=label,clearTwoHighLanes=straight,nonSolidTwoHighLanes=open_lanes))
    assert all(f['clearTwoHighLanes'] for f in faces)
    assert len([f for f in faces if f['sample']==1 and 2 not in f['clearTwoHighLanes']])==5
    assert len({tuple(r['world'])for r in bad if r['solid']})==16
    return dict(rawSHA=hashlib.sha256(data).hexdigest(),readOnlySnapshot=True,failures=bad,allDefectKinds=sorted(seen),faces=faces)

def main(log=None):
    results={};neg=0
    owners=[(b,(x-2,11,z-2))for b in g.NAMES for x,z in g.PORTS]
    for b in g.NAMES:
        t=read('district/body_'+b+'_full');gg=gaps(t)
        results[b]=dict(gap=len(gg),water=144-len(gg),columns=len({(x,z)for x,y,z in gg}))
        for p in ring():
            for invalid in (g.state('stone'),g.state('water',level='1'),('water',(),{'id':'minecraft:chest'})):
                q=dict(t);q[p]=invalid
                try:gaps(q)
                except AssertionError:neg+=1
                else:raise AssertionError('unsafe authored override')
        # Falling-block vertical counterfactual: untreated gaps allow a falling
        # column to reach its first support below the mouth; a full y15 cap
        # is the first support on every new collar column. No fluid tick claim.
        for x,z in {(x,z)for x,y,z in gg}:
            assert (x,15,z) not in t
            for fill in ('sand','gravel'):
                stack={y:('solid' if y==11 else 'water')for y in range(11,17)}
                def land(capped):
                    a=dict(stack)
                    if capped:a[15]='solid'
                    y=16
                    while a[y-1]!='solid':y-=1
                    return y
                assert land(False)==12 and land(True)==16
            q=dict(t);q[x,15,z]=g.state('glass')
            try:gaps(q)
            except AssertionError:neg+=1
            else:raise AssertionError('overwritten roof')
        for (x,z) in g.PORTS:
            shaft=read('district/shaft_'+('up' if x==5 else 'down')+'_v2')
            for y in (1,2,3):
                for j in (1,2,3):
                    for p in ((0,y,j),(4,y,j),(j,y,0),(j,y,4)):
                        assert shaft[p]==WATER
            for j in (1,2,3):
                for p in ((0,4,j),(4,4,j),(j,4,0),(j,4,4)):
                    assert g.get(shaft,p) in ('glass','prismarine_bricks')
    assert sum(q['gap']for q in results.values())==124
    tested=0;cross=0
    for sign in (-1,1):
        specs=g.roster(sign,'trench_living_route',True)
        for rot in range(4):
            rs=[(n,g.rot(o,rot),(q+rot)%4,r)for n,o,q,r in specs]
            bb=list(map(bounds,rs))
            for idx,(name,o,q,role)in enumerate(rs):
                if role!='body':continue
                missing=gaps(read(name));roof={(x,15,z)for x,y,z in missing}
                for p in missing|roof:
                    w=g.add(o,g.rot(p,q));assert inside(w,bb[idx])
                    assert all(i==idx or not inside(w,b)for i,b in enumerate(bb))
                    # root middle offset 8, native bounds ≤8 chunks, no added chunk
                    assert all(-8<=(w[i]+8)//16<=8 for i in (0,2))
                    tested+=1
                    for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                        if ((w[0]+8)//16,(w[2]+8)//16)!=((w[0]+8+dx)//16,(w[2]+8+dz)//16):cross+=1
    assert tested==1472 and cross>0
    source=(ROOT/'src/main/java/dev/riftstrata/world/abyss/MarineAdaptivePiece.java').read_text()
    layout=(ROOT/'src/main/java/dev/riftstrata/world/abyss/OceanDistrictLayout.java').read_text()
    for x in ('supplied.isUpgrading()','supplied.isOldNoiseGeneration()','!chunk.equals(region.getCenter())','region.ensureCanWrite(p)','protectedAt(protection,p)','!prep.containsKey(p)','proto.getBlockEntityNbt(p)!=null','MarineFreshSettlement.capture','for(var p:extra(r).keySet())','sibling.getBoundingBox().isInside(p)','shaftMouths&&prep.containsKey(p)?old.equals(e.getValue())||mouthTerrain(old)','rows.blockEntities().containsKey(i)','roof.contains(row&0xfffff)','Blocks.PRISMARINE_BRICKS.defaultBlockState()','shaftMouths()==shaftMouths','shaftMouths()!=(version>=3&&s.role()==BODY)'):
        assert x in source or x in layout,x
    assert 'tag.putByte("MarineShaftMouths",(byte)(clearShaftPlants?2:1))' in source and 'tag.getByte("MarineShaftMouths")!=1' in source
    for mask in range(32):
        valid=(mask in (0,31));assert valid==any(all(bool(mask&(1<<i))==(version==3)for i in range(5))for version in (2,3))
    out=dict(body=results,waterAndRoofRotations=tested,chunkEdgeNeighborCases=cross,negativeSourceOverrides=neg,mixedVersionsRejected=30,actualNative=False,actualHuman=False)
    if log:out['snapshot']=snapshot(log,owners)
    print(json.dumps(out,sort_keys=True))
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--historical-log',type=Path);main(p.parse_args().historical_log)
