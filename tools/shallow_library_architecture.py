"""#331/#332 narrow archive interior overlay, no world access or registry change.

Owns exactly library_courtyard_{0,1}.nbt after existing #68 room/loot/resident
generation. Keeps the complete outer size and solid roof/stair opening
contract, exact stairs, technical mechanisms, entities, block entities and
existing shelves. Inert original vanilla architectural blocks only. Native
visual/physical verification remains required.
"""
from argparse import ArgumentParser
from collections import Counter,deque
from pathlib import Path
import gzip,hashlib,json,struct
from crafts_stonework_veins import read_nbt,write_nbt,int_value
BASE=(
 'c97e76444529e84060ca7bdd18ba3bf1e3bc86126be19cec81921fa6a337121f',
 '8edb6d642d7e2751c4823d456a7cef566de1ed8a96bcd3cd8a6dd74e0d4bde4f')
PRIOR=('cbdd83f73bcf0819226adf3326003c9ad0a667ab2647203fe7920895b6d130cb','d758146d5b992d454c1c3e3ff6c8dc58882aaceb8b72c867c7b8be376e2ff830')
FINAL=('0f1b39f1ca278facca6dc97a1d28234f49130260b6f71053e8c80402d0eada86', 'afd844f2bb7c93f2f29d9bb6d4fde3c0a250d67eec4a857c149c91f2655f27a4')
AIR='air';BRICK='deepslate_bricks';TILE='deepslate_tiles'
FREES={AIR,'cave_air','ladder','wall_torch','torch','stone_button','stone_pressure_plate','lever'}
FULL={BRICK,TILE,'polished_andesite','polished_deepslate','cracked_deepslate_bricks','tuff','stone_bricks','cracked_stone_bricks','chiseled_stone_bricks','calcite','spruce_planks','dark_oak_log','dark_oak_planks','yellow_terracotta','packed_ice','bookshelf','note_block','redstone_lamp'}
def h(b):return hashlib.sha256(b).hexdigest()
def state(n,**props):return n,tuple(sorted(props.items()))
def decode(blob):
 raw=gzip.decompress(blob);name,doc=read_nbt(raw);assert write_nbt(name,doc)==raw
 pal=doc[b'palette'][1][1];rows=doc[b'blocks'][1][1]
 def value(x):
  n=x[b'Name'][1].decode();assert ':' in n
  n=n.split(':',1)[1];props=tuple(sorted((k.decode(),v[1].decode())for k,v in x.get(b'Properties',(10,{}))[1].items()))
  return n,props
 by={tuple(map(int_value,r[b'pos'][1][1])):r for r in rows}
 assert len(by)==3496 and tuple(map(int_value,doc[b'size'][1][1]))==(19,8,23)
 return name,doc,pal,by,{p:value(pal[int_value(r[b'state'][1])]) for p,r in by.items()}

def threshold(arm,c):
 """Dressed stair rim and contiguous load-bearing masonry on the existing
 three-block cleared mouth. This is a buried roof, not a fake surface tower.
 No added volume, air cuts, partial roof blocks, new props or terrain writes."""
 front=9 if arm==0 else 14;change={};why={}
 def put(p,n,reason):
  assert p not in change and c[p]==state(BRICK),(arm,p,c[p],reason)
  change[p]=state(n);why[p]=reason
 # Continuous stone piers rise on the actual solid front retaining wall
 # and join the top sill; the original dark plinth remains at y0..1.
 for side in (-1,1):
  for y in range(2,7):
   put((front+side,y,0),'stone_bricks'if y<6 else 'chiseled_stone_bricks','structural stair-mouth pier')
  # The only guaranteed exposed strip: existing route head-clearance
  # reserves x=front+-1 and z=0..4. Full-width sill leads into the old stair.
  for z in range(5):
   put((front+side,7,z),'polished_andesite','worn dressed approach rim')
  put((front+side,7,5),'chiseled_stone_bricks','protected rear corner of actual stair opening')
 # A continuous rear return closes the visible U-shaped masonry trim. The
 # original centre z0 support, seven stairs, and three opening cells are unchanged.
 put((front,7,5),'stone_bricks','rear stair-mouth cap')
 return change,why

def geometry(arm,c):
 """Explicit scene-specific arch, gallery load path and reading/record retrieval.
 No common room shell; the two existing arm layouts remain distinct."""
 change={};why={}
 def add(p,new,expect,reason):
  assert p not in change and c[p][0] in expect,(arm,p,c[p],expect,reason)
  assert p[1]<7 and p[0] in range(19) and p[2] in range(23)
  if c[p]==new:return
  change[p]=new;why[p]=reason
 def r(p,n,reason):add(p,state(n),{BRICK,TILE},reason)
 def a(p,n,reason,**props):add(p,state(n,**props),{AIR},reason)
 # Buried masonry should read as a dark retaining envelope with lighter ribs.
 # Low plinth remains dark; pale piers visibly rise at the actual rib alignments.
 for z in (8,13):
  for x in (0,18):
   for y in range(1,7):r((x,y,z),'polished_andesite'if y<4 else 'stone_bricks','load-bearing side pier')
  # Build two stepped corbel arches rooted horizontally in the actual side walls
  # and tied to the complete original roof, not floating ceiling decoration.
  for x in (1,17):
   for y in (4,5,6):a((x,y,z),'chiseled_stone_bricks'if y==4 else 'stone_bricks','corbel springer')
  for x in (2,16):
   for y in (5,6):a((x,y,z),'stone_bricks','arch haunch')
  for x in range(3,16):a((x,6,z),'calcite'if x==9 else 'stone_bricks','continuous transverse cap')
 # The entrance stair has a real support wall, keep entire stair/stair-well.
 front=9 if arm==0 else 14
 # Replace only actual brick on its load-bearing adjacent column, not the
 # stairs, blocks above their walking treads, or top exposed roof.
 for z,y in ((1,6),(2,5),(3,4),(4,3),(5,2),(6,1)):
  p=(front,y,z)
  if c[p][0]==BRICK:r(p,'polished_andesite','stair spine below tread')
 # Floor lane marks the factual walk from stair landing to side passage,
 # not a new quest/lock. Arm1 bends across the hall, arm0 opens centrally.
 lane={(front,8),(front,9),(4,8),(4,9),(4,10),(4,11)}
 lane.update((x,8) for x in range(4,front+1))
 lane.update((4,z) for z in range(11,16))
 for x,z in sorted(lane):
  if c[(x,0,z)][0]==TILE:r((x,0,z),'polished_andesite','worn main approach')
 # The control gate and the always open side passage are framed differently:
 # clear pale arch for the bypass, dark jamb with restrained copper mechanism
 # left intact at the iron gate. Preserve the actual pressure plate/button.
 for x in (3,5):
  for y in (1,2,3,4):r((x,y,10),'polished_andesite','open side-passage jamb')
 for x in (8,10):
  for y in (1,2,3):r((x,y,10),'stone_bricks','controlled gate jamb')
 for x in (3,5):
  r((x,5,10),'chiseled_stone_bricks','bypass arch capital')
 for x in (8,10):
  r((x,5,10),'chiseled_stone_bricks','gate arch capital')
 for x in (4,9):
  a((x,5,10),'stone_bricks','lintel above unchanged passage')
  a((x,6,10),'stone_bricks','lintel tied to roof')
 # Preserve existing raised spruce gallery, two ladders, note blocks, buttons,
 # rails/fences and all usable deck cells. Real load path: posts on solid
 # floor and beams directly beneath deck, including existing wall-side pier.
 for x,z in ((10,16),(16,16),(10,20),(14,20)):
  for y in (1,2):a((x,y,z),'dark_oak_log','gallery post',axis='y')
 for z in (16,20):
  for x in range(10,16 if z==20 else 17):a((x,3,z),'dark_oak_log','gallery load beam',axis='x')
 # Archive stack opening: existing shelves at z16 define the bottleneck.
 # Frame the open single aisle without occupying its first two blocks.
 for x in (4,6):a((x,4,16),'polished_andesite','stack pilaster above shelf')
 a((5,4,16),'stone_bricks','archive aisle lintel')
 for x,z in ((7,17),(7,18),(7,19),(7,20),(7,21)):
  for y in (1,2,3):r((x,y,z),'polished_andesite'if y<3 else 'chiseled_stone_bricks','archive partition')
 # Handwriting/packing bench built against the existing archive wall.
 # It is adjacent to the accessible barrel, but does not block its four
 # neighbors or the shelf entrance. One actual bench rather than duplicate rooms.
 for z in (19,20):a((6,1,z),'spruce_planks','archive packing counter against masonry')
 a((5,1,20),'spruce_stairs','archive work seat',facing='east',half='bottom',shape='straight',waterlogged='false')
 # The west-start arm has an open study bay near the original forward shelf;
 # the east-start arm retains its already existing two-door reading room,
 # and instead has a circulation-side writing bench beyond the gate.
 if arm==0:
  a((5,1,6),'spruce_planks','open study writing desk')
  a((6,1,6),'spruce_stairs','open study seat',facing='west',half='bottom',shape='straight',waterlogged='false')
 else:
  a((12,1,12),'spruce_planks','post-gate reference table')
  a((13,1,12),'spruce_stairs','post-gate reference seat',facing='west',half='bottom',shape='straight',waterlogged='false')
 # Both actual shell faces retain structural backing, but the archive and
 # public hall can be identified by materials even without props.
 for x in (0,18):
  for z in (2,3,4,6,7,9,11,12,14,15,17,18,19,20,21):
   r((x,1,z),'tuff','retaining-wall plinth')
  for z in (6,12,15):
   for y in (4,5):r((x,y,z),'cracked_stone_bricks'if y==4 else 'stone_bricks','weathered inward wall panel')
 # Preserve the previous reviewed interior. The only roof change is the
 # dedicated full-block stair-mouth surround added after that interior.
 assert not any(y==7 for x,y,z in change)
 entry,entryWhy=threshold(arm,c);assert not set(entry)&set(change)
 change.update(entry);why.update(entryWhy)
 return change,why

def ground(c,start,y):
 def ok(q):
  x,z=q;return all(c.get((x,h,z),state('outside'))[0] in FREES for h in (y,y+1))and c.get((x,y-1,z),state('outside'))[0]in FULL
 assert ok(start),(start,y)
 seen={start};q=deque([start])
 while q:
  x,z=q.popleft()
  for p in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
   if p not in seen and ok(p):seen.add(p);q.append(p)
 return seen
def checks(arm,old,new,change,why,doc,befdoc):
 assert set(old)==set(new) and len(old)==3496 and doc[b'entities']==befdoc[b'entities']
 # Exact geometry row roster, complete roof, entry, doors, old objects, roof stairs
 # and every old state except explicit art edit remain unchanged.
 assert all(old[p]==new[p]for p in old if p not in change)
 assert all(old[p]==new[p]for p in old if old[p][0] not in (AIR,BRICK,TILE))
 roof={p for p in old if p[1]==7};changedRoof={p for p in roof if old[p]!=new[p]}
 assert len(roof)==437 and len(changedRoof)==13
 assert all(old[p]==state(BRICK)and new[p][0] in FULL for p in changedRoof)
 assert all((old[p][0]==AIR)==(new[p][0]==AIR)for p in roof)
 front=9 if arm==0 else 14
 assert old[front,7,0]==new[front,7,0]==state(BRICK)
 assert all(old[p]==new[p]for p in old if old[p][0]=='deepslate_brick_stairs')
 assert all((x-front) in (-1,0,1) and z in range(6) for x,y,z in changedRoof)
 assert all(old[p]==new[p]for p in old if old[p][0] in('ladder','iron_door','deepslate_brick_stairs','barrel','bookshelf','note_block','stone_button','stone_pressure_plate','packed_ice','spruce_fence'))
 # Every new prop/structural cell is a former empty cell with known purpose.
 # Exact load path from arch to old side wall or top and gallery to original floor.
 for z in (8,13):
  for x in (0,18):assert all(new[x,y,z][0] in FULL for y in range(1,7))
  for x in range(19):assert new[x,6,z][0] in FULL
  for x in (1,17):assert all(new[x,y,z][0]in FULL for y in (4,5,6))
 for x,z in ((10,16),(16,16),(10,20),(14,20)):
  assert new[x,0,z][0]in FULL and all(new[x,y,z][0]=='dark_oak_log' for y in (1,2,3)) and old[x,4,z]==new[x,4,z]
 # Main lower-floor accessible nodes: exact 2-high full-block clearance.
 # Conservative treatment of partial new seat as blocking the whole node.
 front=9 if arm==0 else 14;start=(front,8);before=ground(old,start,1);after=ground(new,start,1)
 blocked={(x,z)for x,y,z in change if y in(1,2) and old[x,y,z][0]==AIR and new[x,y,z][0] not in FREES}
 assert before-after<=blocked,(arm,before-after-blocked)
 # Preserve original direct side bypass, target approach, original archive
 # cue and four barrel-neighbor floor cells; both guard positions reachable.
 targets={(4,9),(4,10),(4,11),(9,9),(3,17),(4,18),(10,17),(16,20),(14,6)if arm==0 else(16,8)}
 assert targets<=before&after,(arm,targets-before,targets-after)
 assert {(2,18),(3,17),(4,18),(3,19)}<=after
 # Existing reading room arm1 remains exactly accessible from both doors.
 if arm==1:assert {(x,z)for x in range(6,9)for z in (2,3)}|{(5,2),(9,3)}<=after
 # Verify original climb paths and walkable top gallery with old deck source.
 # y5 graph deliberately excludes partial fence/button surfaces, so compare exact.
 g0=ground(old,(12,18),5);g1=ground(new,(12,18),5);assert g0==g1
 ladders=[p for p,v in old.items()if v[0]=='ladder'];assert all(new[p]==old[p]for p in ladders)
 # Exactly 4 rotations preserve all occupied footprint coordinates and exterior landing.
 def rot(x,z,k):return ((x,z),(-z,x),(-x,-z),(z,-x))[k]
 for k in range(4):
  hull={rot(x,z,k)for x,y,z in old};newhull={rot(x,z,k)for x,y,z in new}
  ext={rot(x,z,k)for x in range(front-1,front+2)for z in range(-25,0)}
  assert hull==newhull and not hull&ext
 a=Counter(n[0]for n in old.values()if n[0]!=AIR);b=Counter(n[0]for n in new.values()if n[0]!=AIR)
 return dict(arm=arm,size=[19,8,23],positions=len(old),changed=len(change),groundBefore=len(before),groundAfter=len(after),blockedDeliberate=sorted(before-after),allOtherOldReachableRetained=True,guardAndBarrelApproachPreserved=True,upperDeckBefore=len(g0),upperDeckAfter=len(g1),roofRoster437AndAirOpeningUnchanged=True,dressedSolidRoofCells=len(changedRoof),unchangedExistingObjects=True,rotations4=True,countsOld=dict(a),countsNew=dict(b),reasonCounts=dict(Counter(why.values())))

def transform(blob,arm):
 import copy
 name,doc,pal,by,old=decode(blob);baseSHA=h(gzip.decompress(blob));assert baseSHA in (BASE[arm],PRIOR[arm])
 original=copy.deepcopy(doc);change,why=(geometry(arm,old) if baseSHA==BASE[arm] else threshold(arm,old))
 # Append palette entries without changing existing indices or row order.
 for p,(n,props)in change.items():
  val={b'Name':(8,('minecraft:'+n).encode())}
  if props:val[b'Properties']=(10,{k.encode():(8,v.encode())for k,v in props})
  ix=[i for i,v in enumerate(pal)if v==val];assert len(ix)<=1
  if not ix:ix=[len(pal)];pal.append(val)
  assert b'nbt' not in by[p];by[p][b'state']=(3,struct.pack('>i',ix[0]))
 newraw=write_nbt(name,doc);result=gzip.compress(newraw,mtime=0,compresslevel=9)
 _,dn,pn,bn,new=decode(result)
 assert dn[b'entities']==original[b'entities']
 originalbe={tuple(map(int_value,r[b'pos'][1][1])):r[b'nbt']for r in original[b'blocks'][1][1]if b'nbt' in r}
 assert originalbe=={pos:r[b'nbt']for pos,r in bn.items()if b'nbt'in r} and len(originalbe)==1
 stats=checks(arm,old,new,change,why,dn,original);stats.update(oldRawSHA=baseSHA,newRawSHA=h(newraw),newCompressedSHA=h(result),oneExactOriginalBlockEntity=True,oneExactOriginalResident=True)
 return result,stats
def main():
 p=ArgumentParser();p.add_argument('--directory',type=Path,default=Path(__file__).resolve().parents[1]/'src/main/resources/data/riftstrata/structures/ancient');p.add_argument('--original',type=Path,help='Optional independently archived immutable canonical old source, for exact comparative validation. Not needed for idempotent regeneration.');g=p.add_mutually_exclusive_group(required=True);g.add_argument('--apply',action='store_true');g.add_argument('--check',action='store_true');v=p.parse_args()
 results=[];pending=[]
 # Validate both input arms completely before touching either output.
 for arm in(0,1):
  n=f'library_courtyard_{arm}.nbt';target=v.directory/n
  if v.original:
   base=(v.original/n).read_bytes();result,stats=transform(base,arm);assert stats['newRawSHA']==FINAL[arm]
  else:
   base=target.read_bytes();actual=h(gzip.decompress(base));assert actual in (BASE[arm],PRIOR[arm],FINAL[arm]),(arm,actual)
   if actual==FINAL[arm]:
    results.append(dict(arm=arm,alreadyExactFinalRawSHA=actual,unchanged=True,scope='Pinned idempotent resource regeneration; comparative geometry report generated with --original'));continue
   result,stats=transform(base,arm);assert stats['newRawSHA']==FINAL[arm]
  if v.apply:
   if target.exists():
    actual=h(gzip.decompress(target.read_bytes()));assert actual in(BASE[arm],PRIOR[arm],FINAL[arm])
    if actual==FINAL[arm]:assert gzip.decompress(target.read_bytes())==gzip.decompress(result);results.append(stats);continue
   pending.append((target,result))
  else:assert gzip.decompress(target.read_bytes())==gzip.decompress(result)
  results.append(stats)
 if v.apply:
  # Full official generator surrounds this with its existing resource transaction.
  # Stage same-directory bytes without touching unrelated resources.
  import os,tempfile
  staged=[]
  try:
   for target,result in pending:
    with tempfile.NamedTemporaryFile(dir=target.parent,prefix='library-architecture-',suffix='.tmp',delete=False)as f:
     f.write(result);staged.append((target,Path(f.name)))
   for target,tmp in staged:
    if target.exists():os.chmod(tmp,target.stat().st_mode&0o777)
    else:os.chmod(tmp,0o644)
    tmp.replace(target)
  finally:
   for _,tmp in staged:tmp.unlink(missing_ok=True)
 print(json.dumps({'scope':'offline exact typed source architecture only; no Java/client/actual survival or independent visual claim','arms':results},indent=2))
if __name__=='__main__':main()
