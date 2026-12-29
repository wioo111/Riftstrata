"""Deterministic authored new shaft conservation assets; never rewrite older shaft IDs."""
from pathlib import Path
import argparse,itertools,json,hashlib
from generate_mine_grade_v3 import BASE,rawdoc,simple,pos,state,ints, AIR,WALL,FLOOR
from crafts_stonework_veins import int_value

def shaft(blob,height,bottom):
    assert height in (18,28) and bottom in ('east','south')
    name,d=rawdoc(blob);assert tuple(map(int_value,d[b'size'][1][1]))==(7,height,7)
    palette=d[b'palette'][1][1];old={}
    for row in d[b'blocks'][1][1]:
        assert b'nbt' not in row
        p=palette[int_value(row[b'state'][1])];old[pos(row)]=(p[b'Name'][1].decode(),{k.decode():v[1].decode()for k,v in p.get(b'Properties',(10,{}))[1].items()})
    assert len(old)==49*height and not d[b'entities'][1][1];cells=dict(old)
    levels=(5,9,13)if height==18 else(6,12,18,23);south=bottom=='south';front=4 if south else 3
    def az(a,b,y):return(b,y,a)if south else(a,y,b)
    piers={az(0,b,y)for b in (0,6)for y in range(5)}
    omitted={az(a,b,y)for a in range(front)for b in range(7)for y in range(4)}-piers
    roof={az(a,b,4)for a in range(front+1)for b in range(7)}
    for p in omitted:del cells[p]
    for p in piers|roof|{az(front,b,y)for b in range(7)for y in range(5)}:cells[p]=(WALL,{})
    for b in (1,3,5):
        cells[az(front,b,2)]=('minecraft:glass',{})
        for y in (1,3):cells[az(front,b,y)]=('minecraft:waxed_exposed_cut_copper',{})
    for p,(n,props)in list(cells.items()):
        if n=='minecraft:ladder':cells[p]=(FLOOR if p[1]in levels else AIR,{})
        if n=='minecraft:spruce_fence':cells[p]=(AIR,{})
    lanes=((1,5),(5,5))if south else((5,1),(5,5));guards=set()
    for x,z in lanes:
        for y in range(1,height-2):cells[x,y,z]=('minecraft:ladder',{'facing':'east'if x==1 else'west','waterlogged':'false'})
        for y in levels:guards.add((x,y+1,z-1 if south or z==5 else z+1))
    for x,y,z in guards:
        assert cells[x,y,z]==(AIR,{})
        cells[x,y,z]=('minecraft:spruce_fence',{'north':'false','east':str(x==5).lower(),'south':'false','west':str(x==1).lower(),'waterlogged':'false'})
    assert len(cells)+len(omitted)==len(old) and len(omitted)==(104 if south else 76) and all(p not in cells for p in omitted)
    spans={az(a,b,4)for a in range(front)for b in range(7)}-piers;assert len(spans)==(26 if south else 19)
    # Actual old lowest-full y0 remains all nine structural/landing bases plus
    # every other non-omitted column. Only the exact roof span columns change.
    for x,z in itertools.product(range(7),repeat=2):
        least=min(p[1]for p in cells if p[::2]==(x,z));assert least==(4 if (x,4,z)in spans else 0)
    top=height-4;lower=[(x,y,6)for x in range(2,5)for y in range(4)]if south else[(6,y,z)for z in range(2,5)for y in range(4)]
    upper=[(x,y,0)for x in range(2,5)for y in range(top-1,top+3)];assert all(cells[p]==old[p]for p in lower+upper)
    out=simple(blob,(7,height,7),cells);_,new=rawdoc(out);assert len(new[b'blocks'][1][1])==len(cells) and not new[b'entities'][1][1]
    return out,dict(size=[7,height,7],oldRows=len(old),sourceRows=len(cells),noWriteCount=len(omitted),spanningRoofCount=len(spans),noWrite=sorted(omitted),spans=sorted(spans),lanes=lanes,oldSHA=hashlib.sha256(blob).hexdigest(),newSHA=hashlib.sha256(out).hexdigest())

def derive(read):
    result={};proof={}
    for h in(18,28):
        for d in('east','south'):
            name=f'{BASE}reshape/mine/grade/shaft_{h}_{d}';b,pr=shaft(read(name+'.nbt'),h,d);path=name+'_conserve_v1.nbt';result[path]=b;proof[path]=pr
    return result,proof

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--write',action='store_true');a=parser.parse_args();root=Path(__file__).resolve().parents[1]
    out,proof=derive(lambda n:(root/n).read_bytes())
    for n,b in out.items():
        p=root/n
        if a.write:
            if p.exists() and p.read_bytes()!=b:raise RuntimeError(f'changed new authored asset {p}; refuse overwrite')
            p.write_bytes(b)
        else:assert p.read_bytes()==b
    print(json.dumps(proof,sort_keys=True,indent=2))
if __name__=='__main__':main()
