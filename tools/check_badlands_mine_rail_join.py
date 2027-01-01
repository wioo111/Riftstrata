#!/usr/bin/env python3
"""Actual compressed source route continuity, not Minecraft cart motion."""
from pathlib import Path
import gzip,struct,json,functools
from badlands_mine_traction_overlay import POWERED,powered
from badlands_mine_station_overlay import BRAKE
P=Path(__file__).resolve().parents[1]/'src/main/resources/data/riftstrata/badlands_production'
palette=(P/'palette.txt').read_text().splitlines()
parts=[list(map(int,line.split()))for line in (P/'parts.tsv').read_text().splitlines()[1:]]
@functools.lru_cache(None)
def tile(n):return gzip.decompress((P/f'parts/{n:03}.bin.gz').read_bytes())
def cell(x,y,z):
 for n,a,b,c,dx,dy,dz in parts:
  if a<=x<a+dx and b<=y<b+dy and c<=z<c+dz:
   return palette[struct.unpack_from('<H',tile(n),((x-a)*dz*dy+(z-c)*dy+y-b)*2)[0]]
 return 'air'
def route(get, stations=False):
 points=[(109,15,z,'north_south') for z in range(49,76)]
 points+=[(109,15,76,'north_west')]
 points+=[(x,15,76,'east_west')for x in range(108,98,-1)]
 points+=[(98,15,76,'south_east')]
 points += [(98,15+min(10,max(0,(z-83)//2)),z,'ascending_south' if z%2==0 and 84<=z<=102 else 'north_south') for z in range(77,106)]
 for i,(x,y,z,shape) in enumerate(points):
  if get(x,y,z)!=(BRAKE if stations and i in (0,67) else powered(i) if i in POWERED else 'rail:shape='+shape):return False
  if get(x,y-1,z)=='air' or any(get(x,y+d,z)!='air'for d in (1,2)):return False
 return True
assert route(cell, stations=True)
assert cell(98,14,80)=='stripped_spruce_log:axis=x' and cell(98,13,80)=='stone'
def missing(x,y,z):return 'air' if (x,y,z)==(98,15,80) else cell(x,y,z)
assert not route(missing, stations=True)
def wrong_shape(x,y,z):return 'rail:shape=east_west' if (x,y,z)==(98,15,80)else cell(x,y,z)
assert not route(wrong_shape, stations=True)
def covered(x,y,z):return 'stone' if (x,y,z)==(98,16,80)else cell(x,y,z)
assert not route(covered, stations=True)
print(json.dumps({'actual_compressed_source':'PASS','scope':'static rail states and two-block clearance, native propulsion/collision/neighbor updates not run','negative_missing':True,'negative_wrong_shape':True,'negative_obstruction':True,'route_cells':68}))
