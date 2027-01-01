#!/usr/bin/env python3
"""Independent static station geometry and original circuit preservation.
Native button reach, redstone and brake motion must be separately exercised.
"""
import json,gzip
from pathlib import Path
from check_badlands_mine_rail_join import cell,route
from badlands_mine_station_overlay import station_geometry,STATION_CHANGES,STATION_PALETTE_APPEND,BRAKE,BUMPER,STATIONS
from badlands_mine_traction_overlay import POINTS,TRACTION,TORCHES,under,POWERED
P=Path(__file__).resolve().parents[1]/'src/main/resources/data/riftstrata/badlands_production'
meta=json.loads((P/'integration.json').read_text());manifest=json.loads((P/'source-manifest.json').read_text())
expected={
 (109,15,49):('rail:shape=north_south','powered_rail:shape=north_south,powered=false'),
 (109,15,48):('air','stripped_spruce_log:axis=x'),
 (109,16,48):('air','stone_button:face=floor,facing=south,powered=false'),
 (98,25,105):('rail:shape=north_south','powered_rail:shape=north_south,powered=false'),
 (98,25,106):('air','stripped_spruce_log:axis=x'),
 (98,26,106):('air','stone_button:face=floor,facing=north,powered=false'),
}
assert expected==STATION_CHANGES
assert manifest['mineStationOverlay']==[dict(position=list(q),before=b,after=a) for q,(b,a) in expected.items()]
protected={tuple(q) for v in meta['route_support_blocks'].values() for q in v}
protected|={tuple(e['block']) for v in meta['areas'].values() for e in v['edits']+v['spawn_feet']+v['cues']}
protected|={tuple(e['block']) for e in meta['containers']}
assert not protected&set(expected)
assert not set(expected)&set(TRACTION)
def prior(x,y,z):return expected.get((x,y,z),(cell(x,y,z),))[0]
def valid(get):
 if not all(get(*q)==after for q,(_,after) in expected.items()):return False
 if not route(get,stations=True):return False
 return station_geometry(lambda x,y,z:expected[(x,y,z)][0] if (x,y,z) in expected else get(x,y,z))
assert station_geometry(prior) and valid(cell)
mask=gzip.decompress((P/'column-mask.bin.gz').read_bytes())
assert mask[(109*224+48)*2:(109*224+48)*2+2]==bytes((11,16))
assert mask[(98*224+106)*2:(98*224+106)*2+2]==bytes((21,49))
assert cell(98,27,106)=='lantern:hanging=true' and cell(98,28,106)=='chain' and cell(98,29,106)=='dark_oak_log:axis=z'
rots=(lambda x,z:(x,z),lambda x,z:(223-z,x),lambda x,z:(223-x,223-z),lambda x,z:(z,223-x))
for i,out,inside in STATIONS:
 x,y,z=POINTS[i]
 for k,r in enumerate(rots):
  a,b=r(x,z);c,d=r(x,z+out);e,f=r(x,z-out)
  assert (a//16,b//16)==(c//16,d//16)==(e//16,f//16)
  assert (a-c,b-d)==(e-a,f-b)
  # timber axis perpendicular to travel; floor button remains above bumper.
  assert (a==c)==(k%2==0)
  assert abs(a-c)+abs(b-d)==1
bad=[((109,15,49),'powered_rail:shape=north_south,powered=true'),((109,15,48),'air'),((109,16,48),'stone_button:face=wall,facing=south,powered=false'),((98,26,106),'stone_button:face=floor,facing=south,powered=false'),((98,25,104),BRAKE),((109,15,50),BRAKE),((110,15,49),'stone'),((97,25,105),'stone'),((98,27,106),'air'),((109,14,48),'air'),((108,15,48),'redstone_block')]
for q,state in bad:assert not valid(lambda x,y,z:state if (x,y,z)==q else cell(x,y,z)),q
print(json.dumps(dict(actualSource=True,sourceOnly=True,changedCells=6,stations=2,rotations=4,negativeControls=len(bad),sameHorizontalChunk=True,originalR130GuardRetained=True,actualNative=False)))
