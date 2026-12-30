"""Generate the four versioned upper mine entrance apertures from authored root NBT.
Original root templates, functional data and all non-aperture voxels preserved.
No world access or stock-driven mutation.
"""
from pathlib import Path
import argparse,copy,itertools,hashlib,json
from generate_mine_grade_v3 import BASE,rawdoc,put,source_edit,pos,state,AIR,WALL
from crafts_stonework_veins import int_value
H=lambda b:hashlib.sha256(b).hexdigest()
def generate(read):
 result={};proof={}
 for arm,cx in itertools.product((0,1),(2,6)):
  n=f'{BASE}ancient/expansion_mine_grade_west_{arm}.nbt';raw=read(n);name,d=rawdoc(raw);before=copy.deepcopy(d);assert tuple(map(int_value,d[b'size'][1][1]))==(10,11,23)
  old={(x,y,22)for x in(2,3,4)for y in(1,2,3)};new={(x,y,22)for x in range(cx-1,cx+2)for y in(1,2,3)}
  changes={**{p:WALL for p in sorted(old-new)},**{p:AIR for p in sorted(new-old)}};delta=source_edit(d,changes);assert len(delta)==len(changes)
  rows=d[b'blocks'][1][1];ents=d[b'entities'][1][1];out=put(name,d,rows,ents,(10,11,23));_,a=rawdoc(out);orig={pos(r):r for r in before[b'blocks'][1][1]};cur={pos(r):r for r in a[b'blocks'][1][1]};assert len(orig)==len(cur)==2530 and set(orig)==set(cur);assert all(orig[p]==cur[p]for p in orig if p not in changes);assert all(b'nbt' not in orig[p] for p in changes) and a[b'entities']==before[b'entities']
  assert all(state(a,cur[p])==v for p,v in changes.items()) and all(state(a,cur[p])==AIR for p in new)
  ring={(x,y,22)for x in(cx-2,cx+2)for y in(1,2,3)}|{(x,y,22)for x in range(cx-1,cx+2)for y in(0,4)}
  assert all(state(a,cur[p])==WALL for p in ring)
  assert all(state(a,cur[(x,y,z)])==AIR for x in range(cx-1,cx+2)for y in(1,2,3)for z in (20,21))
  path=[(cx,1,22)]+[(x,1,21)for x in range(cx,9)]
  assert all(state(a,cur[p])==AIR and state(a,cur[(p[0],2,p[2])])==AIR and state(a,cur[(p[0],0,p[2])])==WALL for p in path)
  def rot(p,t):
   x,y,z=p;return ((x,y,z),(-z,y,x),(-x,y,-z),(z,y,-x))[t]
  dry={(x,y,z)for x in range(cx-1,cx+2)for y in range(1,4)for z in range(20,23)}
  assert len(dry)==27 and len(ring)==12 and not dry&ring
  for t in range(4):
   transform=lambda p:rot(p,t)
   assert len({transform(p)for p in cur})==2530
   assert len({transform(p)for p in dry})==27 and len({transform(p)for p in ring})==12
   assert not {transform(p)for p in dry}&{transform(p)for p in ring}
   pathR=[transform(p)for p in path];assert all(sum(abs(a-b)for a,b in zip(p,q))==1 for p,q in zip(pathR,pathR[1:]))
   oldPlane={transform((x,y,23))for x in (2,3,4)for y in(1,2,3)};newPlane={transform((x,y,23))for x in range(cx-1,cx+2)for y in(1,2,3)}
   assert len(newPlane)==9 and transform((4,1,23))not in newPlane
   if cx==6:assert not oldPlane&newPlane
  target=n.removesuffix('.nbt')+f'_upper_port_{cx}_v1.nbt'
  result[target]=out
  proof[target]={'old':n,'oldSHA':H(raw),'newSHA':H(out),'rows':2530,'changed':delta,'allOtherRowsExact':True,'nativeEntitiesExact':True,'drySource':27,'masonryRing':12,'rotations':4,'path':path}
 return result,proof
def main():
 p=argparse.ArgumentParser();p.add_argument('--root',type=Path,default=Path('.'));p.add_argument('--write',action='store_true');a=p.parse_args();root=a.root.resolve()
 result,proof=generate(lambda n:(root/n).read_bytes())
 if a.write:
  for n,b in result.items():
   dest=root/n
   if dest.exists():assert dest.is_file()and not dest.is_symlink()and dest.read_bytes()==b,(n,'refuse differing existing asset')
   else:dest.parent.mkdir(parents=True,exist_ok=True);dest.write_bytes(b)
 else:
  for n,b in result.items():
   dest=root/n
   if dest.exists():assert dest.read_bytes()==b
 print(json.dumps(proof,sort_keys=True,indent=2))
if __name__=='__main__':main()
