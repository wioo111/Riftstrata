"""Versioned ocean-city lift improvement. Never rewrites the two stored assets.
Use --write to create the fresh-only assets; default verifies exact reproduction.
"""
from pathlib import Path
import argparse,gzip,hashlib,struct,sys
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'tools'))
from crafts_stonework_veins import read_nbt,write_nbt
BASE=ROOT/'src/main/resources/data/riftstrata/structures/abyss/district'
PIN={'up':'88767bc38f7bbeb7232568e3838c3375ef70f0a720957463db6cde628cab0345','down':'a944f00a6e393b2e57e2d08ef644fe6e7a820977f32e90cb4210780b40268fd2'}
def kind(n):return {b'Name':(8,('minecraft:'+n).encode())}
def digest(b):return hashlib.sha256(b).hexdigest()
def i(v):return struct.unpack('>i',v)[0]
def rows(root):
    pal=root[b'palette'][1][1]; rr=root[b'blocks'][1][1]
    by={tuple(map(i,r[b'pos'][1][1])):r for r in rr}
    assert len(by)==len(rr)
    return pal,by
def new_payload(direction,raw):
    assert digest(raw)==PIN[direction]
    name,t=read_nbt(gzip.decompress(raw))
    assert tuple(map(i,t[b'size'][1][1]))==(5,27,5)
    assert t[b'entities'][1][1]==[]
    pal,by=rows(t);assert len(by)==5*27*5 and all(set(r)=={b'pos',b'state'} for r in by.values())
    assert write_nbt(name,t)==gzip.decompress(raw)
    original={p:pal[i(r[b'state'][1])] for p,r in by.items()}
    changes={}
    def add(q,before,after):
        assert original[q]==kind(before) and q not in changes,(direction,q,original[q],before)
        changes[q]=kind(after)
    # Full glass observation strips with the original structural piers and
    # every periodic blue/warm light band retained. Seeing the actual bubbles
    # from the outer wall distinguishes motion even without colour or a sign.
    for y in range(4,25):
        if y%7==0:continue
        for x,z in ((0,2),(4,2),(2,0),(2,4)):add((x,y,z),'prismarine_bricks','glass')
    # Three-wide, three-high side exits before reaching the magma base.
    # The lower landing is open on four faces; leave all corners and seam
    # cells at y0 alone except the two explicit down-shaft brake terraces.
    for y in (1,2,3):
        for a in (1,2,3):
            for x,z in ((0,a),(4,a),(a,0),(a,4)):
                if original[x,y,z]==kind('water'):continue
                add((x,y,z),'prismarine_bricks','water')
    # A neutral still-water side landing with a solid, non-damaging floor.
    # No block ever replaces the magma, the rising/sinking column, or its
    # continuous native water. Six other original y0 interior swim cells
    # still join the underlying body instead of sealing the lower mouth.
    if direction=='down':
        for x in (1,3):add((x,0,2),'water','dark_prismarine')
    for p,v in changes.items():
        if v not in pal:pal.append(v)
        by[p][b'state']=(3,struct.pack('>i',pal.index(v)))
    result=gzip.compress(write_nbt(name,t),compresslevel=9,mtime=0)
    _,check=read_nbt(gzip.decompress(result));p2,r2=rows(check)
    assert set(r2)==set(by) and all(p2[i(r[b'state'][1])]==changes.get(p,original[p]) for p,r in r2.items())
    return result,changes

def main():
    p=argparse.ArgumentParser();p.add_argument('--write',action='store_true');a=p.parse_args()
    for direction in PIN:
        old=BASE/f'shaft_{direction}.nbt';new=BASE/f'shaft_{direction}_v2.nbt'
        result,changes=new_payload(direction,old.read_bytes())
        if a.write:
            with new.open('xb') as f:f.write(result)
        else:assert new.read_bytes()==result,new
        print(direction,len(changes),digest(result))
if __name__=='__main__':main()
