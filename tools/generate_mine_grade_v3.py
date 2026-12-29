"""Separate authored V3 Mine body templates. Existing V1/V2 assets untouched.
All modifications are source design (plain wall apertures/closures), never a
stock-driven mask deletion. Distinct skin templates preserve both old body
halves and every native functional source state. No world access.
"""
from pathlib import Path
import argparse,collections,gzip,hashlib,json,struct,copy,itertools
from crafts_stonework_veins import read_nbt,write_nbt,int_value
H=lambda b:hashlib.sha256(b).hexdigest()
BASE='src/main/resources/data/riftstrata/structures/'
AIR='minecraft:air';WALL='minecraft:deepslate_bricks';FLOOR='minecraft:deepslate_tiles'
PLAIN={AIR,WALL,'minecraft:cobbled_deepslate','minecraft:cracked_deepslate_bricks','minecraft:polished_deepslate','minecraft:deepslate_tiles'}
SEAMS=(*range(6,17),20)
def ints(v):return (9,(3,[struct.pack('>i',x)for x in v]))
def doubles(v):return (9,(6,[struct.pack('>d',x)for x in v]))
def pos(row):return tuple(map(int_value,row[b'pos'][1][1]))
def rawdoc(blob):
 raw=gzip.decompress(blob);name,d=read_nbt(raw);assert write_nbt(name,d)==raw;return name,d
def put(name,d,rows,entities,size):
 out=copy.deepcopy(d);out[b'blocks']=(9,(10,rows));out[b'entities']=(9,(10,entities));out[b'size']=ints(size)
 return gzip.compress(write_nbt(name,out),compresslevel=9,mtime=0)
def state(d,row):return d[b'palette'][1][1][int_value(row[b'state'][1])][b'Name'][1].decode()
def assign(d,row,n):
 assert b'nbt'not in row and state(d,row)in PLAIN
 p=d[b'palette'][1][1];wanted={b'Name':(8,n.encode())}
 if wanted not in p:p.append(wanted)
 row[b'state']=(3,struct.pack('>i',p.index(wanted)))
def source_edit(d,changes):
 rows={pos(b):b for b in d[b'blocks'][1][1]};assert len(rows)==len(d[b'blocks'][1][1])
 out=[]
 for p,n in changes.items():
  row=rows[p];old=state(d,row)
  if old==n:continue
  assign(d,row,n);out.append((p,old,n))
 return out
def entity_x(e):return int_value(e[b'blockPos'][1][1][0])
def shift_row(b,delta):
 b=copy.deepcopy(b);b[b'pos']=ints(tuple(x+y for x,y in zip(pos(b),delta)));return b
def shift_entity(e,delta):
 e=copy.deepcopy(e);q=tuple(map(int_value,e[b'blockPos'][1][1]));p=tuple(struct.unpack('>d',x)[0]for x in e[b'pos'][1][1])
 e[b'blockPos']=ints(tuple(x+y for x,y in zip(q,delta)));e[b'pos']=doubles(tuple(x+y for x,y in zip(p,delta)));return e
def split_core(blob,arm):
 name,d=rawdoc(blob);assert len(d[b'blocks'][1][1])==4807 and tuple(map(int_value,d[b'size'][1][1]))==(19,11,23)
 old=copy.deepcopy(d);ch={}
 for x,y in itertools.product((2,3,4),(1,2,3)):ch[x,y,22]=AIR
 for x,y in itertools.product((7,8,9),(1,2,3)):ch[x,y,22]=WALL
 if arm==1:
  for x,y,z in itertools.product((7,8,9),(1,2,3),(0,1,2)):ch[x,y,z]=AIR
  for x,y in itertools.product((11,12,13),(1,2,3)):ch[x,y,0]=WALL
 changed=source_edit(d,ch);parts=[];rows=d[b'blocks'][1][1];ents=d[b'entities'][1][1]
 for east in (False,True):
  dx=-10 if east else 0;rr=[shift_row(b,(dx,0,0))for b in rows if (pos(b)[0]>=10)==east];ee=[shift_entity(e,(dx,0,0))for e in ents if (entity_x(e)>=10)==east]
  parts.append(put(name,d,rr,ee,(9 if east else 10,11,23)))
 assert sum(len(rawdoc(b)[1][b'blocks'][1][1])for b in parts)==4807
 # The complete old physical source state, BEs and entities remain exact
 # outside the intentional plain masonry route boundary delta.
 now={pos(b):b for b in d[b'blocks'][1][1]};before={pos(b):b for b in old[b'blocks'][1][1]};assert all(now[p]==b for p,b in before.items()if p not in {c[0]for c in changed})
 assert [b for b in now.values()if b'nbt'in b]==[b for b in before.values()if b'nbt'in b] and d[b'entities']==old[b'entities']
 c={p:state(d,b)for p,b in now.items()};orig={p:state(old,b)for p,b in before.items()}
 # Upper service deck, both native ladders, roof lights, rail and switch roles.
 assert all(c[p]==v for p,v in orig.items()if p[1]>=5 or v not in PLAIN)
 assert all(c[x,y,z]==orig[x,y,z]for x in (10,11,12)for y in (5,6,7,8,9,10)for z in range(5,18))
 for z in SEAMS:assert all(c[x,y,k]==AIR for x in(9,10)for y in(1,2,3)for k in(z-1,z,z+1))
 return parts,changed,c,orig
def simple(template,size,cells):
 name,d=rawdoc(template);palette=[];rows=[]
 for p,(n,props)in sorted(cells.items()):
  state0={b'Name':(8,n.encode())}
  if props:state0[b'Properties']=(10,{k.encode():(8,v.encode())for k,v in sorted(props.items())})
  if state0 not in palette:palette.append(state0)
  rows.append({b'pos':ints(p),b'state':(3,struct.pack('>i',palette.index(state0)))})
 d[b'palette']=(9,(10,palette))
 return put(name,d,rows,[],size)
def skin(template,z):
 assert z in SEAMS
 cells={(0,y,k):(AIR if y in (1,2,3)and abs(k-z)<=1 else WALL,{})for y,k in itertools.product(range(11),range(23))}
 return simple(template,(1,11,23),cells)
def front(blob,arm):
 name,d=rawdoc(blob);assert tuple(map(int_value,d[b'size'][1][1]))==(7,6,12)
 if arm==0:return blob
 rows=[]
 for row in d[b'blocks'][1][1]:
  x,y,z=pos(row);assert state(d,row)in (AIR,WALL,FLOOR)and b'nbt'not in row
  a=copy.deepcopy(row);a[b'pos']=ints((6-x,y,z));rows.append(a)
 # Reflection in canonical x10 maps old x8..14 to x6..12,
 # entry center x10 unchanged and old x12 end to x8.
 assert not d[b'entities'][1][1] and len(rows)==len(d[b'blocks'][1][1])
 return put(name,d,rows,[],(7,6,12))
def replace_boundary(blob,changes):
 name,d=rawdoc(blob);delta=source_edit(d,changes);assert len(delta)==len(changes)
 return gzip.compress(write_nbt(name,d),compresslevel=9,mtime=0),delta
def shaft(template,height,bottom):
 # Fixed authored 7-wide ladder/service profile. Height is a finite
 # source catalogue, not arbitrary runtime walls. Top aperture north;
 # bottom east or south. Intermediate landings every 4..6 blocks.
 assert height in (18,28)and bottom in ('east','south')
 top=height-4;levels=(5,9,13)if height==18 else(6,12,18,23);assert levels[-1]==top-1
 cells={}
 for x,y,z in itertools.product(range(7),range(height),range(7)):
  n=WALL if x in(0,6)or z in(0,6)or y==height-1 else FLOOR if y in(0,*levels)else AIR;prop={}
  if x==1 and z==3 and 1<=y<=top+1:n='minecraft:ladder';prop={'facing':'east','waterlogged':'false'}
  if x==1 and z in(2,4)and y in tuple(k+1 for k in levels):n='minecraft:spruce_fence';prop={'north':'false','east':'false','south':'false','west':'true','waterlogged':'false'}
  if z==0 and x in(2,3,4)and top<=y<=top+2:n=AIR;prop={}
  low=(x==6 and z in(2,3,4))if bottom=='east'else(z==6 and x in(2,3,4))
  if low and 1<=y<=3:n=AIR;prop={}
  if z==0 and x in(2,3,4)and y==top-1 or low and y==0:n=FLOOR;prop={}
  cells[x,y,z]=(n,prop)
 return simple(template,(7,height,7),cells),cells
def core_walk(c,orig,arm,z,opened=False):
 frees={'minecraft:air','minecraft:rail','minecraft:ladder','minecraft:powered_rail'}
 def ok(p,y):
  x,k=p
  if (x,y,k)not in c or c[x,y-1,k]in frees and c[x,y,k]!='minecraft:ladder':return False
  return all(c.get((x,h,k))in frees or opened and c.get((x,h,k))=='minecraft:iron_door'for h in(y,y+1))
 def BFS(start,y,split):
  assert ok(start,y)
  q=collections.deque([start]);seen={start}
  while q:
   x,k=q.popleft()
   for p in ((x-1,k),(x+1,k),(x,k-1),(x,k+1)):
    if p in seen or not ok(p,y):continue
    if split and (x<=9)!=(p[0]<=9)and not(y==1 and abs(k-z)<=1):continue
    seen.add(p);q.append(p)
  return seen
 low=BFS((8,1),1,True);upper=BFS((10,5),6,True)
 required={(8,21),(13,5),(13,17),(16,8),(16,12),(7,9)if arm==0 else(13,10),(2,17),(3,16),(4,17),(3,18),(3,21),(9,z),(10,z)}
 # Old rear outside (8,22) closed; exact adjacent track and work roles remain.
 assert required<=low
 assert all((x,k)in upper for x in(10,11,12)for k in range(5,18)if ok((x,k),6))
 return len(low),len(upper)
def derive(read):
 out={};proof={};base=read(BASE+'ancient/expansion_mine_low_0.nbt')
 for arm in (0,1):
  parts,changes,c,orig=split_core(read(BASE+f'ancient/expansion_mine_low_{arm}.nbt'),arm)
  out[BASE+f'ancient/expansion_mine_grade_west_{arm}.nbt']=parts[0];out[BASE+f'reshape/mine/grade/core_east_{arm}.nbt']=parts[1]
  out[BASE+f'reshape/mine/grade/front_{arm}.nbt']=front(read(BASE+f'reshape/mine/front_{arm}.nbt'),arm)
  proof[str(arm)]=dict(changes=changes,portalWalk=[dict(z=z,closed=core_walk(c,orig,arm,z),opened=core_walk(c,orig,arm,z,True))for z in SEAMS])
 for z in SEAMS:
  b=skin(base,z)
  for side in ('west','east'):out[BASE+f'reshape/mine/grade/{side}_skin_{z:02d}.nbt']=b
 # The original sorting north opening now genuinely joins interior shaft.
 # New external south portal x13 is a separate pre-authored plain wall opening.
 b,delta=replace_boundary(read(BASE+'reshape/mine/western_sorting_hall.nbt'),{(x,y,36):AIR for x,y in itertools.product((12,13,14),(3,4,5))})
 out[BASE+'reshape/mine/grade/western_sorting_hall.nbt']=b;proof['sortingChanges']=delta
 b,delta=replace_boundary(read(BASE+'reshape/mine/western_sorting_hall.nbt'),{(x,y,36):AIR for x,y in itertools.product((16,17,18),(3,4,5))})
 out[BASE+'reshape/mine/grade/western_sorting_hall_mouth_17.nbt']=b;proof['sortingMouth17Changes']=delta
 b,delta=replace_boundary(read(BASE+'reshape/mine/western_sorting_hall.nbt'),{(x,y,36):AIR for x,y in itertools.product((25,26,27),(3,4,5))})
 out[BASE+'reshape/mine/grade/western_sorting_hall_mouth_26.nbt']=b;proof['sortingMouth26Changes']=delta
 # Old north lift west exterior portal closed because its original connector
 # is now exact retained bridge adjoining sorting. Its other two lift/rail
 # ports remain, no function or room deleted.
 b,delta=replace_boundary(read(BASE+'reshape/mine/north_lift_head.nbt'),{(0,y,z):WALL for y,z in itertools.product((9,10,11),(11,12,13))})
 out[BASE+'reshape/mine/grade/north_lift_head.nbt']=b;proof['liftChanges']=delta
 # Optional local rail bypass: the old all-water connector is closed at both
 # authored ends (only its original AIR cells). The other route leaves from
 # one of three certified plain wall planes in existing accessible rooms.
 # Original assets, all residents/caches and original external ports remain.
 sealed,delta=replace_boundary(read(BASE+'reshape/mine/rail_gallery.nbt'),{(x,y,z):WALL for x,y,z in itertools.product((1,2,3),(2,3,4),(0,10))})
 out[BASE+'reshape/mine/grade/rail_gallery_sealed.nbt']=sealed;proof['railBypassClosed']=delta
 alternate,delta=replace_boundary(b,{(20,y,z):AIR for y,z in itertools.product((1,2,3),(12,13,14))})
 out[BASE+'reshape/mine/grade/north_lift_head_rail_bypass.nbt']=alternate;proof['railBypassLow']=delta
 for x in (40,60):
  alternate,delta=replace_boundary(read(BASE+'reshape/mine/northeast_rail_platform.nbt'),{(q,y,36):AIR for q,y in itertools.product((x-31,x-30,x-29),(3,4,5))})
  out[BASE+f'reshape/mine/grade/northeast_rail_platform_rail_bypass_{x}.nbt']=alternate;proof[f'railBypass{x}']=delta
 for h in (18,28):
  for bottom in ('east','south'):
   b,c=shaft(base,h,bottom);out[BASE+f'reshape/mine/grade/shaft_{h}_{bottom}.nbt']=b
 proof['assets']={p:H(b)for p,b in out.items()}
 return out,proof
def main():
 p=argparse.ArgumentParser();p.add_argument('--write',action='store_true');a=p.parse_args();root=Path(__file__).resolve().parents[1]
 out,pr=derive(lambda n:(root/n).read_bytes())
 for n,b in out.items():
  dst=root/n
  if a.write:dst.parent.mkdir(parents=True,exist_ok=True);dst.write_bytes(b)
  else:assert dst.read_bytes()==b
 print(json.dumps(pr,sort_keys=True,indent=2))
if __name__=='__main__':main()
