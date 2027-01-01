"""New-town only: native powered rail and physically supported buried torch pairs."""
from hashlib import sha256
from struct import unpack_from,pack_into
BASE_GRID="918dc9a1354cdb5eb10cb0f5e33516f37cef2e2e62995ff5282e31e6906b3943"
POINTS=[(109,15,z)for z in range(49,77)]+[(x,15,76)for x in range(108,97,-1)]+[(98,15+min(10,max(0,(z-83)//2)),z)for z in range(77,106)]
GROUPS=((3,4),(11,12),(17,18),(24,25),(34,35),(39,40),(45,46),(49,50),(53,54),(57,58),(61,62),(65,))
POWERED=frozenset(i for g in GROUPS for i in g)
def shape(i):
 x,y,z=POINTS[i]
 if i==27:return 'north_west'
 if i==38:return 'south_east'
 if 28<=i<=37:return 'east_west'
 if x==98 and z%2==0 and 84<=z<=102:return 'ascending_south'
 return 'north_south'
def powered(i):return 'powered_rail:shape='+shape(i)+',powered=true'
# Each pair has a physical source in its own chunk. 57 and 58 cross z95/96
# and each therefore receives its own source, including every rotation.
TORCHES={3:'stone',11:'stone',17:'stone',24:'stone',34:'stone',39:'stone',45:'stone',49:'stone',53:'brown_terracotta',57:'red_terracotta',58:'red_terracotta',61:'orange_terracotta',65:'light_gray_terracotta'}
TORCH_SUPPORT={3:'stone',11:'stone',17:'stone',24:'stone',34:'stone',39:'stone',45:'stone',49:'stone',53:'red_sandstone',57:'red_terracotta',58:'red_terracotta',61:'terracotta',65:'white_terracotta'}
def under(i,d):
 x,y,z=POINTS[i];return x,y-d,z
TRACTION={**{POINTS[i]:('rail:shape='+shape(i),powered(i))for i in sorted(POWERED)},**{under(i,2):(old,'redstone_torch:lit=true')for i,old in TORCHES.items()}}
PALETTE_APPEND=('powered_rail:shape=north_south,powered=true','powered_rail:shape=ascending_south,powered=true','redstone_torch:lit=true')
SENSITIVE=('redstone','lever','button','piston','door','tripwire','pressure_plate','repeater','comparator','dispenser','dropper','detector','observer','powered_rail','activator')
def apply_mine_traction(raw,palette,meta):
 assert sha256(raw).hexdigest()==BASE_GRID
 names=palette.decode().splitlines()
 assert all(n not in names for n in PALETTE_APPEND)
 names+=list(PALETTE_APPEND);result=bytearray(raw)
 def off(x,y,z):return ((x*224+z)*112+y)*2
 def at(x,y,z):return names[unpack_from('<H',raw,off(x,y,z))[0]]
 for i in TORCHES:
  x,y,z=POINTS[i]
  assert at(*under(i,3))==TORCH_SUPPORT[i]
  assert at(*under(i,1)) in ('andesite','coarse_dirt','tuff','stripped_spruce_log:axis=x')
  assert all(not any(k in at(a,b,c).split(':')[0]for k in SENSITIVE)
             for a in range(x-3,x+4) for b in range(y-5,y+2) for c in range(z-3,z+4))
 for i,q in enumerate(POINTS):
  assert at(*q)=='rail:shape='+shape(i) and all(at(q[0],q[1]+d,q[2])=='air' for d in (1,2))
 for q,(before,after) in TRACTION.items():
  assert at(*q)==before and after in names
  pack_into('<H',result,off(*q),names.index(after))
 return bytes(result),palette+('\n'.join(PALETTE_APPEND)+'\n').encode(),{**meta,'mineTractionOverlay':[dict(position=list(q),before=b,after=a)for q,(b,a)in TRACTION.items()],'mineTractionGroups':[list(g)for g in GROUPS]}
