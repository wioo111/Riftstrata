"""Exact reviewed original mine-core architectural overlay. No runtime code."""
from argparse import ArgumentParser
from collections import Counter,deque
from pathlib import Path
import copy,gzip,hashlib,json,struct
from crafts_stonework_veins import read_nbt,write_nbt,int_value
BASE=('8bc517c6a1e96555d870ded545f36d286ef41e7c410e68100264648d2910b476','6e6171da2629e7b4067cdb3299cbc66218950bf6ecab091478b97af206819fc6')
FINAL=('15991072ebf326a5b468163ca87806c115381cf26519e4705236c8133594e738','98bdec2ce00c899b4204ed6055a0e206f70eb36d4b343bebc5d9f24bd3ac5972')
AIR='air';BRICK='deepslate_bricks';POLISHED='polished_deepslate'
def h(b):return hashlib.sha256(b).hexdigest()
def state(n,**props):return n,tuple(sorted(props.items()))
def decode(blob):
 raw=gzip.decompress(blob);name,doc=read_nbt(raw);assert write_nbt(name,doc)==raw
 pal=doc[b'palette'][1][1];by={tuple(map(int_value,r[b'pos'][1][1])):r for r in doc[b'blocks'][1][1]}
 def val(x):
  n=x[b'Name'][1].decode();assert n.startswith('minecraft:')
  return n.split(':',1)[1],tuple(sorted((k.decode(),v[1].decode())for k,v in x.get(b'Properties',(10,{}))[1].items()))
 assert len(by)==5244 and tuple(map(int_value,doc[b'size'][1][1]))==(19,12,23)
 return name,doc,pal,by,{p:val(pal[int_value(r[b'state'][1])])for p,r in by.items()}

def geometry(arm,c):
 change={};why={}
 def put(p,new,old,reason):
  assert p not in change and c[p][0] in old and c[p]!=new,(arm,p,c[p],old,new)
  assert p[1]<11
  change[p]=new;why[p]=reason
 def add(p,n,reason,**props):put(p,state(n,**props),{AIR},reason)
 def replace(p,n,reason):put(p,state(n),{BRICK,POLISHED},reason)
 # The old inspection deck at y5 has two real timber load bents over the
 # old bearing slab, leaving lower rail x8 and other entire field routes open.
 for z in (4,18):
  for x in (10,13 if arm==1 and z==4 else 12):
   assert c[x,0,z][0] in (BRICK,POLISHED)
   for y in (1,2,3):add((x,y,z),'stripped_spruce_log','grounded deck upright',axis='y')
  for x in range(9,14):
   assert c[x,5,z][0]==POLISHED
   add((x,4,z),'spruce_log','deck transverse bearing',axis='x')
 # Upper and lower share a tall mine shaft. Three real roof ribs tie into
 # the existing wall and roof. The collar is stepped near walls, not another
 # low continuous ceiling. Existing outer top y11 remains wholly exact.
 for z in (5,11,17):
  for x in (0,18):
   assert all(c[x,y,z][0]==BRICK for y in (6,7,8,9,10))
  for x in (1,17):
   for y in (8,9,10):add((x,y,z),'stripped_spruce_log','roof collar springer',axis='y')
  for x in (2,16):
   for y in (9,10):add((x,y,z),'stripped_spruce_log','roof collar haunch',axis='y')
  for x in range(3,16):add((x,10,z),'spruce_log','roof collar cross-tie',axis='x')
 # Restrained actual rock seam / repaired masonry within existing shell.
 # Arm0 reads maintained hauling, arm1 rough old collapse repair.
 for x in (1,17):
  for z in (3,4,6,7,8,9,10,12,13,14,15,16,18,19):
   for y in (4,5):
    if x==17 and z in (8,9,10,11,12,14,15):continue
    assert c[(0 if x==1 else 18),y,z][0]==BRICK
    if c[x,y,z][0]!=AIR:continue
    name=('tuff' if (z+y)%3 else 'andesite') if arm else ('andesite' if (z+y)%3 else 'polished_andesite')
    add((x,y,z),name,'exposed rock ledge against existing wall')
 # Floor wear follows the real lower haul rail without replacing the rail
 # bearing, actor footing, switchback wool, gates or either native lift line.
 for z in (3,4,6,7,8,9,11,12,14,15,16,18,19):
  replace((9,0,z),'cobbled_deepslate' if arm else 'deepslate_tiles','hauling floor strip')
 # The old inspection ledge is a timber rail-side walkway, not a floating
 # unguarded slab. Retain both adjacent walk lanes and both ladder exits.
 for z in range(6,17):
  add((9,6,z),'spruce_fence','inspection fall protection',east='false',north=str(z>6).lower(),south=str(z<16).lower(),west='false',waterlogged='false')
 # Two original upper inspection endpoints are otherwise dark. Supported
 # lanterns hang from actual new roof ties, above three clear player rows.
 for z in (5,17):add((11,9,z),'lantern','upper inspection task light',hanging='true',waterlogged='false')
 return change,why
FREES={AIR,'rail','ladder','lever','spruce_sign'}
def graph(c,y,start,opened=False):
 def ok(p):
  x,z=p
  if (x,y,z)not in c or c[x,y-1,z][0] in FREES and c[x,y,z][0]!='ladder':return False
  return all(c.get((x,h,z),('',()))[0] in FREES or opened and c[x,h,z][0]=='iron_door' for h in (y,y+1))
 assert ok(start)
 q=deque([start]);seen={start}
 while q:
  x,z=q.popleft()
  for p in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
   if p not in seen and ok(p):seen.add(p);q.append(p)
 return seen
def checks(arm,old,new,change,why,doc,bef):
 assert set(old)==set(new) and len(old)==5244 and doc[b'entities']==bef[b'entities']
 assert all(old[p]==new[p] for p in old if p not in change or p[1]==11 or old[p][0]not in (AIR,BRICK,POLISHED))
 assert all(old[p]==new[p]for x in range(19)for z in range(23)for y in range(12)if (p:=(x,y,z)) and (x in(0,18) or z in(0,22)))
 # Complete native actor footprint and cache/archaeology/block-entity approach
 # carry original support and all usable head cells, not just actor NBT.
 actor=(7,1,9)if arm==0 else(13,1,10)
 for x,y,z in (actor,(12,1,8),(3,1,17),(17,1,9),(17,1,11)):
  assert all(old[a,h,b]==new[a,h,b]for a in range(x-1,x+2)for b in range(z-1,z+2)if 0<=a<19 and 0<=b<23 for h in range(y-1,y+3))
 for z in (4,18):
  for x in (10,13 if arm==1 and z==4 else 12):assert all(new[x,y,z][0]=='stripped_spruce_log' for y in (1,2,3)) and new[x,0,z][0]in(BRICK,POLISHED)
  for x in range(9,14):assert new[x,4,z][0]=='spruce_log' and new[x,5,z]==old[x,5,z]
 for z in (5,11,17):
  assert all(new[x,10,z][0] in('spruce_log','stripped_spruce_log',BRICK)for x in range(19))
  assert all(new[x,11,z]==old[x,11,z]for x in range(19))
 assert all(new[11,9,z][0]=='lantern' and new[11,10,z][0]=='spruce_log' for z in (5,17))
 for z in (5,17):
  assert all(new[13,h,z]==old[13,h,z]and new[14,h,z]==old[14,h,z]for h in range(1,7))
 assert all(new[x,6,z]==old[x,6,z]and new[x,7,z]==old[x,7,z] for x in (10,11,12)for z in range(5,18))
 low0=graph(old,1,(8 if arm==0 else 12,1));low1=graph(new,1,(8 if arm==0 else 12,1))
 high0=graph(old,6,(10,5));high1=graph(new,6,(10,5))
 assert low0-low1<={(10,4),(13 if arm==1 else 12,4),(10,18),(12,18)} and not low1-low0
 assert high0-high1<={(9,z)for z in range(6,17)} and not high1-high0
 if arm==1:
  assert all(new[12,y,z][0]==AIR for z in (1,2,3,4,5)for y in (1,2,3))
  assert all((12,z) in low1 for z in (1,2,3,4,5))
 assert {(8,21),(13,5),(13,17),(16,8),(16,12),actor[::2],(2,17),(3,16),(4,17),(3,18)} <= low1
 assert {(x,z)for x in (10,11,12)for z in range(5,18)}|{(13,5),(13,17)}<=high1
 return dict(arm=arm,positions=len(old),changed=len(change),reasonCounts=dict(Counter(why.values())),lowerBefore=len(low0),lowerAfter=len(low1),lowerDeliberateLost=sorted(low0-low1),upperBefore=len(high0),upperAfter=len(high1),upperDeliberateLost=sorted(high0-high1),exactNativeMechanisms=True,exactRoofAndOuterPorts=True,exactActorAndLootAndArchaeologyRadius=True,allRemainingOldStandsReachable=True)
def transform(blob,arm):
 name,doc,pal,by,old=decode(blob);assert h(gzip.decompress(blob))==BASE[arm];original=copy.deepcopy(doc);change,why=geometry(arm,old)
 for p,(n,props) in change.items():
  val={b'Name':(8,('minecraft:'+n).encode())}
  if props:val[b'Properties']=(10,{k.encode():(8,v.encode())for k,v in props})
  ix=[i for i,v in enumerate(pal)if v==val];assert len(ix)<=1
  if not ix:ix=[len(pal)];pal.append(val)
  assert b'nbt' not in by[p];by[p][b'state']=(3,struct.pack('>i',ix[0]))
 raw=write_nbt(name,doc);result=gzip.compress(raw,mtime=0,compresslevel=9);_,dn,pn,bn,new=decode(result)
 oldbe={tuple(map(int_value,r[b'pos'][1][1])):r[b'nbt']for r in original[b'blocks'][1][1]if b'nbt'in r};assert oldbe=={p:r[b'nbt']for p,r in bn.items()if b'nbt'in r} and len(oldbe)==4
 stats=checks(arm,old,new,change,why,dn,original);stats.update(oldRawSHA=BASE[arm],newRawSHA=h(raw),newCompressedSHA=h(result),blockEntities=4,entities=1)
 return result,stats
def main():
 p=ArgumentParser();p.add_argument('--directory',type=Path,default=Path(__file__).resolve().parents[1]/'src/main/resources/data/riftstrata/structures/ancient');p.add_argument('--original',type=Path);g=p.add_mutually_exclusive_group(required=True);g.add_argument('--apply',action='store_true');g.add_argument('--check',action='store_true');a=p.parse_args()
 out=[];pending=[]
 for arm in (0,1):
  name=f'expansion_mine_{arm}.nbt';target=a.directory/name;actual=h(gzip.decompress(target.read_bytes()))
  if a.original:result,stats=transform((a.original/name).read_bytes(),arm)
  elif actual in FINAL:out.append(dict(arm=arm,unchanged=True,newRawSHA=actual));continue
  else:result,stats=transform(target.read_bytes(),arm)
  if FINAL:assert stats['newRawSHA']==FINAL[arm]
  if a.apply:
   assert actual in BASE+FINAL
   if actual!=stats['newRawSHA']:pending.append((target,result))
  else:assert gzip.decompress(target.read_bytes())==gzip.decompress(result)
  out.append(stats)
 if a.apply:
  import os,tempfile
  staged=[]
  try:
   for target,result in pending:
    with tempfile.NamedTemporaryFile(dir=target.parent,prefix='mine-core-',suffix='.tmp',delete=False)as f:f.write(result);staged.append((target,Path(f.name)))
   for target,tmp in staged:os.chmod(tmp,target.stat().st_mode&0o777);tmp.replace(target)
  finally:
   for _,tmp in staged:tmp.unlink(missing_ok=True)
 print(json.dumps({'scope':'source architecture only, actual native route/art pending','arms':out},indent=2))
if __name__=='__main__':main()
