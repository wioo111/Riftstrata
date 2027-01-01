#!/usr/bin/env python3
"""Exact compressed native rail power geometry, not a substitute for cart motion."""
import json,sys,gzip,struct,subprocess
from pathlib import Path
from check_badlands_mine_rail_join import cell,route
from badlands_mine_traction_overlay import POINTS,GROUPS,POWERED,TORCHES,TORCH_SUPPORT,TRACTION,under,powered,shape
from badlands_mine_station_overlay import STATION_CHANGES
P=Path(__file__).resolve().parents[1]/'src/main/resources/data/riftstrata/badlands_production'
meta=json.loads((P/'integration.json').read_text())
protected={tuple(q)for v in meta['route_support_blocks'].values()for q in v}|{tuple(c['block'])for v in meta['areas'].values()for c in v['edits']+v['spawn_feet']}|{tuple(c['block'])for c in meta['containers']}
assert len(POWERED)==23 and len(TORCHES)==13 and len(TRACTION)==36
assert not set(TRACTION)&protected
assert {0,1,2,27,38,41,42,43,66,67}.isdisjoint(POWERED)
rots=(lambda x,z:(x,z),lambda x,z:(223-z,x),lambda x,z:(223-x,223-z),lambda x,z:(z,223-x))
def chunk(i,rot):
 x,y,z=POINTS[i];a,b=rot(x,z);return a//16,b//16
def circuit(get):
 if not route(get, stations=True):return False
 for i in TORCHES:
  if get(*under(i,2))!='redstone_torch:lit=true' or get(*under(i,3))!=TORCH_SUPPORT[i] or get(*under(i,1))not in ('andesite','coarse_dirt','tuff','stripped_spruce_log:axis=x'):return False
 for g in GROUPS:
  if any(b!=a+1 for a,b in zip(g,g[1:])):return False
  for i in g:
   if shape(i)in ('north_west','south_east'):return False
   for rot in rots:
    if not any(j in TORCHES and chunk(j,rot)==chunk(i,rot) for j in g):return False
 # no existing sensitive mechanism in the immediate 3-block neighborhood;
 # newly added power sources and rails are the only redstone here.
 sensitive=('redstone','lever','button','piston','door','tripwire','pressure_plate','repeater','comparator','dispenser','dropper','detector','observer','powered_rail','activator')
 for i in TORCHES:
  x,y,z=POINTS[i]
  for a in range(x-3,x+4):
   for b in range(y-5,y+2):
    for c in range(z-3,z+4):
     if (a,b,c) in STATION_CHANGES:
      if get(a,b,c)!=STATION_CHANGES[(a,b,c)][1]:return False
     elif (a,b,c)not in TRACTION and any(k in get(a,b,c).split(':')[0]for k in sensitive):return False
 return True
assert circuit(cell)
for q,b in [(under(3,2),'air'),(under(3,2),'redstone_torch:lit=false'),(under(3,3),'air'),(under(3,1),'glass'),(POINTS[3],'powered_rail:shape=north_south,powered=false'),(POINTS[27],'powered_rail:shape=north_south,powered=true'),((110,13,52),'lever:face=floor,facing=east')]:
 assert not circuit(lambda x,y,z: b if (x,y,z)==q else cell(x,y,z))
assert all(cell(*p)==after for p,(before,after)in TRACTION.items())
mask=gzip.decompress((P/'column-mask.bin.gz').read_bytes())
assert all(mask[(x*224+z)*2]<=y-3 for i in TORCHES for x,y,z in [POINTS[i]])
print(json.dumps(dict(actualSource=True,railCells=68,powered=23,torchSources=13,groups=12,sameChunkRotations=4,negatives=7,scope='solid conductor above physically supported torch, ordinary rails/curves/seam retained, two brakes separately validated; native power signal/neighbor callbacks/cart motion not measured')))
