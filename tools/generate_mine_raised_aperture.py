"""Four versioned raised upper mine entrance landings from original authored NBT.
No world access; original assets, functional states and other coordinates unchanged.
"""
from pathlib import Path
import argparse,copy,itertools,hashlib,json,struct
from generate_mine_grade_v3 import BASE,rawdoc,put,pos,state
from crafts_stonework_veins import int_value
H=lambda b:hashlib.sha256(b).hexdigest()
A={b'Name':(8,b'minecraft:air')};W={b'Name':(8,b'minecraft:deepslate_bricks')}
STAIR={b'Name':(8,b'minecraft:deepslate_brick_stairs'),b'Properties':(10,{k.encode():(8,v.encode())for k,v in [('facing','west'),('half','bottom'),('shape','straight'),('waterlogged','false')]})}
def generate(read):
 result={};proof={}
 for arm,y in itertools.product((0,1),(2,3)):
  n=f'{BASE}ancient/expansion_mine_grade_west_{arm}.nbt';raw=read(n);name,d=rawdoc(raw);before=copy.deepcopy(d);assert tuple(map(int_value,d[b'size'][1][1]))==(10,11,23)
  rows={pos(r):r for r in d[b'blocks'][1][1]};assert len(rows)==2530
  old={(x,h,22)for x in(2,3,4)for h in(1,2,3)};new={(x,h,22)for x in(2,3,4)for h in range(y,y+3)}
  changes={p:W for p in old-new};changes.update({p:A for p in new});support={};stairs={}
  for z in (20,21):
   for x in range(2,9-y):
    for h in range(1,y):support[x,h,z]=W
   for k in range(y-1):
    x=8-(y-1)+k;h=y-1-k;stairs[x,h,z]=STAIR
    for h0 in range(1,h):support[x,h0,z]=W
  changes.update(support);changes.update(stairs);palette=d[b'palette'][1][1];delta=[]
  for p,wanted in sorted(changes.items()):
   row=rows[p];current=palette[int_value(row[b'state'][1])]
   if current==wanted:continue
   assert b'nbt'not in row and current in (A,W)
   if wanted not in palette:palette.append(wanted)
   row[b'state']=(3,struct.pack('>i',palette.index(wanted)));delta.append((p,current[b'Name'][1].decode(),wanted[b'Name'][1].decode()))
  out=put(name,d,d[b'blocks'][1][1],d[b'entities'][1][1],(10,11,23));_,after=rawdoc(out);orig={pos(r):r for r in before[b'blocks'][1][1]};cur={pos(r):r for r in after[b'blocks'][1][1]};changed={p for p,_,_ in delta}
  assert len(orig)==len(cur)==2530 and set(orig)==set(cur) and all(orig[p]==cur[p]for p in orig if p not in changed)and after[b'entities']==before[b'entities']
  assert len(delta)==(18 if y==2 else 34)and len(support)==(10 if y==2 else 18)and len(stairs)==(2 if y==2 else 4)
  pal=after[b'palette'][1][1];assert all(pal[int_value(cur[p][b'state'][1])]==wanted for p,wanted in changes.items())
  dry={(x,h,z)for x in (2,3,4)for h in range(y,y+3)for z in (20,21,22)};ring={(x,h,22)for x in (1,5)for h in range(y,y+3)}|{(x,h,22)for x in (2,3,4)for h in (y-1,y+3)}
  assert len(dry)==27 and len(ring)==12 and not dry&ring and all(pal[int_value(cur[p][b'state'][1])]==A for p in dry)and all(pal[int_value(cur[p][b'state'][1])]==W for p in ring)
  target=n.removesuffix('.nbt')+f'_upper_port_{10+y}_v1.nbt';result[target]=out
  proof[target]=dict(old=n,oldSHA=H(raw),newSHA=H(out),rows=2530,changedStates=delta,support=len(support),stairs=len(stairs),drySource=len(dry),masonryRing=len(ring),allOtherRowsExact=True,nativeEntitiesExact=True)
 return result,proof
def main():
 p=argparse.ArgumentParser();p.add_argument('--root',type=Path,default=Path('.'));p.add_argument('--write',action='store_true');a=p.parse_args();root=a.root.resolve();result,proof=generate(lambda n:(root/n).read_bytes())
 for n,b in result.items():
  dest=root/n
  if dest.exists():assert dest.is_file()and not dest.is_symlink()and dest.read_bytes()==b,(n,'refuse differing existing asset')
  elif a.write:dest.parent.mkdir(parents=True,exist_ok=True);dest.write_bytes(b)
 print(json.dumps(proof,sort_keys=True,indent=2))
if __name__=='__main__':main()
