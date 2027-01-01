#!/usr/bin/env python3
"""Canonical, source-only proof for reserved outer scenery columns. Never reads a world, Java or seeds."""
from __future__ import annotations
import argparse, hashlib, gzip, io, json, struct, zipfile
from array import array
from pathlib import Path
from sys import byteorder
SIZE=224; H=112; PAD=4; PREFIX='data/riftstrata/badlands_production/'
TERRAIN=frozenset({'air','stone','red_sandstone','brown_terracotta','red_terracotta','terracotta','orange_terracotta','white_terracotta','light_gray_terracotta','smooth_red_sandstone','yellow_terracotta','red_sand','dead_bush','cactus','tuff','gravel','andesite'})
SOURCE_MANIFEST='34c85c3dee52e5173aaf7b80191e7ef343042330e95e1c90834b6956e1d46fae'
SOURCE_GRID='c1bee2d5db13065260b0b0f6a6f3aacf21b3e90dd290c179b7c83e7c5d7b607f'
SOURCE_PALETTE='97015f11fdde405afea1f0669d7d68035173f70a0a617b25e45302c77946b665'
SOURCE_INTEGRATION='2159a78cb244ff6f635ff3f674738d9d2d2846f7c0c6eb2c40b6248307de257d'
SOURCE_PARTS='1de0cc67503e3142e8026e900e0c56dd68502e0331e40199b8344ccd7b44a0a0'
SOURCE_WORLD='721f4998395661276f7c7cde515d5957405e2e2600499439dc27ce342a5fe19b'
OFFICIAL='5b7637d7b98cf427639feb0f9b7782231d1ecbe8308970c8f540c0493b11a2eb'
# These five original authored road calls are additionally protected even where the
# source road uses a palette member indistinguishable from native/scenic terrain.
ROADS=(
 (((79,222),(91,199),(89,188),(102,170),(103,151),(109,137),(114,121),(113,103),(110,88),(110,79)),5),
 (((52,163),(70,147),(94,141),(119,142),(153,152)),4),
 (((46,98),(77,104),(104,103),(120,111),(153,115)),3),
 (((79,143),(76,123),(76,105),(79,99)),2),
 (((113,83),(148,83),(170,99),(168,124)),4),
)

def sha(b):return hashlib.sha256(b).hexdigest()
def to_u16(b):
 a=array('H');a.frombytes(b)
 if byteorder!='little':a.byteswap()
 return a
def as_le(a):
 if byteorder=='little':return a.tobytes()
 a=array('H',a);a.byteswap();return a.tobytes()
def rect(m,x0,x1,z0,z1,pad=PAD):
 for x in range(max(0,x0-pad),min(SIZE-1,x1+pad)+1):
  lo=max(0,z0-pad);hi=min(SIZE-1,z1+pad)
  if lo<=hi:m[x*SIZE+lo:x*SIZE+hi+1]=b'\x01'*(hi-lo+1)
def segment(m,a,b,pad=PAD):rect(m,min(a[0],b[0]),max(a[0],b[0]),min(a[2],b[2]),max(a[2],b[2]),pad)
def point(m,p,pad=PAD):rect(m,p[0],p[0],p[2],p[2],pad)
def bit(mask,x,z):
 return 0<=x<SIZE and 0<=z<SIZE and bool(mask[(x*SIZE+z)//8]&(1<<((x*SIZE+z)%8)))
def all_allowed(mask,r):
 x0,x1,z0,z1=r
 if max(0,x0)>min(SIZE-1,x1) or max(0,z0)>min(SIZE-1,z1):return False
 return all(bit(mask,x,z) for x in range(max(0,x0),min(SIZE-1,x1)+1) for z in range(max(0,z0),min(SIZE-1,z1)+1))
# Preserve original R3 reproduction. A candidate proof is an explicit,
# independently hashed input and cannot replace the original official pair.
def derive(root,jar,*,candidate_sha256=None):
 palette_sha=SOURCE_PALETTE
 guard_profile=False
 station_profile=False
 manifest_sha, grid_sha, integration_sha, areas, jar_sha = SOURCE_MANIFEST,SOURCE_GRID,SOURCE_INTEGRATION,14,OFFICIAL
 if candidate_sha256 is not None:
  assert len(candidate_sha256)==64 and all(c in '0123456789abcdef' for c in candidate_sha256)
  manifest_sha='e34ab1a6f24d78c0a8f6b6d167416f6def0749b4c3abbd076b3904a84233d1e7'
  grid_sha='918dc9a1354cdb5eb10cb0f5e33516f37cef2e2e62995ff5282e31e6906b3943'
  integration_sha='2a64944d938effa58fcb71ddb104d1e38ab4624a6b10fc1260dad9716e06a17e'
  # R91 (unpowered) and R96 (traction) are distinct immutable source
  # profiles. Never accept a new palette under the old grid or vice versa.
  traction_sha='7733a8919bc18df76778ae6f76e3e74a2acce767dcfa0c108f169efd3e8d6fbb'
  if sha((root/'src/main/resources'/PREFIX/'source-manifest.json').read_bytes())==traction_sha:
   manifest_sha=traction_sha
   palette_sha='8b85771d6ad9f93f8071cefac14bf0324944bd08e8783e0a196d25a391e0a5b2'
   grid_sha='49776cb3c5a5b43d738366233ee5af75c29505e8a5adef41b13f86352f86a14c'
  # R130 keeps the exact R96 geometry/palette, but has one explicitly
  # derived guardian source coordinate and distinct sealed manifest.
  guard_sha='fd18dfd3b8a5d8aa1005e278fd1f46ca3018996d55cb97867ba4e21f54b36991'
  if sha((root/'src/main/resources'/PREFIX/'source-manifest.json').read_bytes())==guard_sha:
   guard_profile=True
   manifest_sha=guard_sha
   integration_sha='f50177ae96c797a226785ccf4ccec8c8c6e4c88a518e2676b51a5fe281f706d9'
   palette_sha='8b85771d6ad9f93f8071cefac14bf0324944bd08e8783e0a196d25a391e0a5b2'
   grid_sha='49776cb3c5a5b43d738366233ee5af75c29505e8a5adef41b13f86352f86a14c'
  # R131 adds only the two sealed station profiles; R3/R91/R96/R130 remain exact.
  station_sha='df0900ed279a54c2444889add0763011364899cd5e441d71cb2fe6e2590f522d'
  if sha((root/'src/main/resources'/PREFIX/'source-manifest.json').read_bytes())==station_sha:
   guard_profile=station_profile=True
   manifest_sha=station_sha
   integration_sha='f50177ae96c797a226785ccf4ccec8c8c6e4c88a518e2676b51a5fe281f706d9'
   palette_sha='2a08dc908bc462e7b3712c93c907ec39387c0611a9004c1785865a9d0873edb9'
   grid_sha='33eb53cd7330738b654b19534f5c975b3701502a967d696806d7e7392293ab94'
  areas,jar_sha=15,candidate_sha256
 path=root/'src/main/resources'/PREFIX
 assert sha((root/'art/world/badlands/world.py').read_bytes())==SOURCE_WORLD
 assert sha(jar.read_bytes())==jar_sha
 zf=zipfile.ZipFile(jar)
 def read(n):
  b=(path/n).read_bytes(); assert zf.read(PREFIX+n)==b,(n,'packaged source differs');return b
 ma=read('source-manifest.json');assert sha(ma)==manifest_sha
 man=json.loads(ma)
 pa=read('palette.txt');assert sha(pa)==palette_sha and man['paletteSHA']==palette_sha
 pal=pa.decode().splitlines();assert pal[0]=='air' and TERRAIN.issubset(set(pal))
 i=read('integration.json');assert sha(i)==integration_sha and man['integrationSHA']==integration_sha
 integ=json.loads(i);assert integ['size']==[224,112,224] and len(integ['areas'])==areas and len(integ['containers'])==26 and len(integ['route_support_blocks'])==24
 if guard_profile:
  art=(root/'art/world/badlands/integration.json').read_bytes()
  assert sha(art)==man['artIntegrationSHA']=='2a64944d938effa58fcb71ddb104d1e38ab4624a6b10fc1260dad9716e06a17e'
  original=json.loads(art);slot=original['areas']['mine']['spawn_feet'][1]
  assert slot==dict(entity='riftstrata:acid_beetle',block=[109,15,59])
  assert man['guardSlotOverlay']==dict(area='mine',site=1,entity=slot['entity'],before=[109,15,59],after=[104,15,64])
  slot['block']=[104,15,64];assert original==integ and (json.dumps(original,ensure_ascii=False,indent=2)+'\n').encode()==i

 pts=read('parts.tsv');assert sha(pts)==SOURCE_PARTS
 v=array('H',[0])*(SIZE*SIZE*H)
 seen=set();positions=set()
 for row in pts.decode().splitlines():
  if not row.strip() or row.startswith('#'):continue
  n,x,y,z,dx,dy,dz=map(int,row.split());assert n==len(seen) and n not in seen and (x,y,z) not in positions
  assert x%32==y%32==z%32==0 and dx==dz==32 and dy==min(32,H-y) and 0<=x<=SIZE-dx and 0<=z<=SIZE-dz and 0<=y<H
  seen.add(n);positions.add((x,y,z));nfile='parts/%03d.bin.gz'%n
  comp=read(nfile)
  raw=gzip.decompress(comp);a=to_u16(raw)
  # Source manifest stores hashes of exact compressed payloads.
  mk=next(k for k in man['partsSHA'] if k.endswith('/%03d.bin.gz'%n) or k=='%03d.bin.gz'%n or k=='parts/%03d.bin.gz'%n)
  assert man['partsSHA'][mk]==sha(comp)
  assert len(a)==dx*dz*dy and max(a)<len(pal)
  for xx in range(dx):
   for zz in range(dz):
    dst=((x+xx)*SIZE+z+zz)*H+y; src=(xx*dz+zz)*dy
    v[dst:dst+dy]=a[src:src+dy]
 assert len(seen)==127 and sha(as_le(v))==grid_sha==man['gridSHA']
 if station_profile:
  from badlands_mine_station_overlay import STATION_CHANGES
  assert man["mineStationOverlay"]==[dict(position=list(q),before=b,after=a)for q,(b,a)in STATION_CHANGES.items()]
  assert all(pal[v[(x*SIZE+z)*H+y]]==after for (x,y,z),(before,after) in STATION_CHANGES.items())
 if candidate_sha256 is not None:
  assert len(zf.namelist())==len(set(zf.namelist()))
  bundled_mask=zf.read('data/riftstrata/badlands_scenery/scenery-mask.bin')
 zf.close()
 ids={i for i,s in enumerate(pal) if s in TERRAIN};excluded=bytearray(SIZE*SIZE);terrain_only=bytearray(SIZE*SIZE)
 for x in range(SIZE):
  for z in range(SIZE):
   base=(x*SIZE+z)*H; ok=all(i in ids for i in v[base:base+H])
   if ok:terrain_only[x*SIZE+z]=1
   else:rect(excluded,x,x,z,z)
 nonterrain_exclusion_count=sum(excluded)
 for pts in integ['route_support_blocks'].values():
  assert pts
  for p0 in pts:point(excluded,p0)
  for a,b in zip(pts,pts[1:]):segment(excluded,a,b)
 for area in integ['areas'].values():
  a,b=area['bounds_inclusive'];rect(excluded,a[0],b[0],a[2],b[2])
  for e in area['spawn_feet']+area['edits']+area['cues']:point(excluded,e['block'])
 for e in integ['containers']:point(excluded,e['block'])
 for points,w in ROADS:
  for a,b in zip(points,points[1:]):
   rect(excluded,min(a[0],b[0]),max(a[0],b[0]),min(a[1],b[1]),max(a[1],b[1]),PAD+w+1)
 # Protect source-facing landing/path, and require entire transformed native approach
 # separately (outside the core); this mask cannot authorize any outside-core cell.
 rect(excluded,64,79,216,223)
 point(excluded,tuple(int(x) for x in integ['approach_feet']))
 mask=bytearray(SIZE*SIZE//8)
 for x in range(SIZE):
  for z in range(SIZE):
   k=x*SIZE+z
   outer=(x<64 or x>=160) and (z<64 or z>=160)
   if outer and terrain_only[k] and not excluded[k]:mask[k//8]|=1<<(k%8)
 mask=bytes(mask);count=sum(x.bit_count() for x in mask)
 assert count==sum(bit(mask,x,z) for x in range(SIZE) for z in range(SIZE))
 assert not all_allowed(mask,(224,300,0,10)) and not all_allowed(mask,(0,10,224,300))
 # Actual R3 all-box full adjusted local footprint controls. No native rerun.
 controls={
  'center_cw90_halo12':(181,252,-12,59),'center_none_halo12':(164,235,181,252),
  'center_ccw90_halo12':(-29,42,164,235),'nw_ccw90_halo12':(-45,26,180,251),
  'nw_none_halo12':(180,251,197,268),'center_cw180_halo12':(-12,59,-29,42),
  'positive_xz_cw180_halo12':(4,75,-13,58),
 }
 ctrl={k:{'rect':list(r),'ownedColumns':sum(1 for x in range(max(0,r[0]),min(SIZE-1,r[1])+1) for z in range(max(0,r[2]),min(SIZE-1,r[3])+1)), 'allowed':all_allowed(mask,r)} for k,r in controls.items()}
 assert all(ctrl[k]['allowed'] for k in ('center_cw90_halo12','center_none_halo12','center_ccw90_halo12','nw_ccw90_halo12','nw_none_halo12'))
 assert not ctrl['center_cw180_halo12']['allowed'] and not ctrl['positive_xz_cw180_halo12']['allowed']
 for a in integ['areas'].values():
  lo,hi=a['bounds_inclusive'];assert not any(bit(mask,x,z) for x in range(lo[0],hi[0]+1) for z in range(lo[2],hi[2]+1))
 for p in integ['containers']:assert not bit(mask,p['block'][0],p['block'][2])
 for pts in integ['route_support_blocks'].values():
  for p in pts:assert not bit(mask,p[0],p[2])
 for x,z in [(91,198),(110,8),(164,80),(50,166),(112,112),(-1,0),(0,224)]:assert not bit(mask,x,z)
 for x,z in [(0,0),(223,223)]:assert bit(mask,x,z)
 result={'schema':1,'coordinateOrder':'x*224+z, LSB first within byte; bits only in 224x224 core','size':SIZE,'bytes':len(mask),'allowedColumns':count,'totalColumns':SIZE*SIZE,'allYPureTerrainColumns':sum(terrain_only),'nonterrainWith4BlockChebyshevHaloExcludedColumns':nonterrain_exclusion_count,'functionalAndRoadExclusionUnionColumns':sum(excluded),'cornerOnly':True,'pad':PAD,'terrainPaletteExact':sorted(TERRAIN),'sourceManifestSHA':manifest_sha,'gridSHA':grid_sha,'paletteSHA':palette_sha,'integrationSHA':integration_sha,'partsIndexSHA':SOURCE_PARTS,'originalRoadSourceSHA':SOURCE_WORLD,'actualPackageSHA':jar_sha,'maskSHA':sha(mask),'controls':ctrl,'limits':'Source classification only. Native stock reservation and exact live support/terrain/persistence remain independently required.'}
 if candidate_sha256 is not None:
  assert bundled_mask==mask and sha(mask)=='b9eeeee1e336603f4b6d482a1eb01421bbd17eee54238c1e21df2b9ec053a702'
  result['candidateOnly']=True
 return mask,result

def main():
 ap=argparse.ArgumentParser();ap.add_argument('root',type=Path);ap.add_argument('jar',type=Path);ap.add_argument('mask',type=Path);ap.add_argument('receipt',type=Path);ap.add_argument('--check',action='store_true')
 ap.add_argument('--candidate-sha256',help='Verify the current rail-source profile against this exact candidate ZIP/JAR; never implies release.')
 o=ap.parse_args(); mask,result=derive(o.root,o.jar,candidate_sha256=o.candidate_sha256);receipt=(json.dumps(result,sort_keys=True,indent=2)+'\n').encode()
 if o.check:assert o.mask.read_bytes()==mask and o.receipt.read_bytes()==receipt
 else:
  with o.mask.open('xb') as f:f.write(mask)
  with o.receipt.open('xb') as f:f.write(receipt)
 print(json.dumps(result,sort_keys=True))
if __name__=='__main__':main()
