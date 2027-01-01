#!/usr/bin/env python3
"""Independent compressed-source reconstruction, visible-side/route invariants and native reference geometry.
Source-only; no claim of native collision, placement, survival or cold persistence."""
from pathlib import Path
import array,gzip,hashlib,json,struct,sys
from badlands_dead_tree_overlay import TREE_BRIDGES,FENCE_RAILS
from badlands_telegraph_overlay import TELEGRAPH_BEAM
from badlands_saloon_anchor_overlay import SALOON_ANCHOR
from badlands_rear_kitchen_art_overlay import REAR_KITCHEN
from badlands_saloon_guest_access_overlay import GUEST_ACCESS
from badlands_mine_rail_join_overlay import MINE_RAIL_JOIN
from badlands_mine_traction_overlay import TRACTION,PALETTE_APPEND,GROUPS
from badlands_mine_station_overlay import STATION_CHANGES,STATION_PALETTE_APPEND
R=Path(__file__).resolve().parents[1]
A=R/'art/world/badlands'; O=R/'src/main/resources/data/riftstrata/badlands_production'
source=(A/'grid.bin').read_bytes(); original=json.loads((A/'integration.json').read_text())
manifest=json.loads((O/'source-manifest.json').read_text())
sha=lambda b:hashlib.sha256(b).hexdigest()
assert manifest['artGridSHA']==sha(source)=='18bae6361712ba973602e7cc36f1fea9be4f630f14c2be110b0f4ac3f37b65b6'
assert manifest['artPaletteSHA']==sha((A/'palette.txt').read_bytes())=='4555d97c5ed7580638ae7a2b3a5e5d925f0a1a6d7dc8a752e4631b58d5135b84'
# Independent exact single-slot derivation; the historical art index stays immutable.
art_integration=(A/'integration.json').read_bytes()
assert sha(art_integration)==manifest['artIntegrationSHA']=='2a64944d938effa58fcb71ddb104d1e38ab4624a6b10fc1260dad9716e06a17e'
slot=original['areas']['mine']['spawn_feet'][1]
assert slot==dict(entity='riftstrata:acid_beetle',block=[109,15,59])
assert manifest['guardSlotOverlay']==dict(area='mine',site=1,entity=slot['entity'],before=[109,15,59],after=[104,15,64])
slot['block']=[104,15,64]
expected=(json.dumps(original,ensure_ascii=False,indent=2)+'\n').encode()
assert manifest['integrationSHA']==sha(expected) and (O/'integration.json').read_bytes()==expected
doors={(78,y,z):f'spruce_door:facing=west,half={half},hinge={hinge},open=true,powered=false'
       for z,hinge in ((102,'right'),(103,'left')) for y,half in ((35,'lower'),(36,'upper'))}
old_palette=(A/'palette.txt').read_bytes()
assert (O/'palette.txt').read_bytes()==old_palette+('\n'.join(doors.values())+'\nstripped_dark_oak_log:axis=z\n'+'\n'.join(sorted(set(FENCE_RAILS.values())))+'\n').encode()+('\n'.join(PALETTE_APPEND+STATION_PALETTE_APPEND)+'\n').encode()
assert manifest['productionOverlay']==[dict(position=list(q),before='air',after=s)for q,s in doors.items()]
assert manifest['deadTreeOverlay']==[dict(position=list(q),before='air',after=s)for q,s in TREE_BRIDGES.items()]
assert len(TREE_BRIDGES)==116 and not set(doors)&set(TREE_BRIDGES)
assert manifest['deadTreeRailOverlay']==[dict(position=list(q),before='dark_oak_fence',after=s)for q,s in FENCE_RAILS.items()]
assert len(FENCE_RAILS)==35 and not set(FENCE_RAILS)&(set(doors)|set(TREE_BRIDGES))
assert manifest['telegraphBeamOverlay']==[dict(position=list(q),before='chain',after=s)for q,s in TELEGRAPH_BEAM.items()]
assert len(TELEGRAPH_BEAM)==2 and not set(TELEGRAPH_BEAM)&(set(doors)|set(TREE_BRIDGES)|set(FENCE_RAILS))
assert manifest['saloonAnchorOverlay']==[dict(position=list(q),before=b,after=a)for q,(b,a)in SALOON_ANCHOR.items()]
assert len(SALOON_ANCHOR)==5 and not set(SALOON_ANCHOR)&(set(doors)|set(TREE_BRIDGES)|set(FENCE_RAILS)|set(TELEGRAPH_BEAM))
assert manifest['rearKitchenArtOverlay']==[dict(position=list(q),before=b,after=a)for q,(b,a)in REAR_KITCHEN.items()]
assert not set(REAR_KITCHEN)&(set(doors)|set(TREE_BRIDGES)|set(FENCE_RAILS)|set(TELEGRAPH_BEAM)|set(SALOON_ANCHOR))
assert manifest['saloonGuestAccessOverlay']==[dict(position=list(q),before=b,after=a)for q,(b,a)in GUEST_ACCESS.items()]
assert not set(GUEST_ACCESS)&(set(doors)|set(TREE_BRIDGES)|set(FENCE_RAILS)|set(TELEGRAPH_BEAM)|set(SALOON_ANCHOR)|set(REAR_KITCHEN))
assert manifest["mineRailJoinOverlay"]==[dict(position=list(q),before=b,after=a) for q,(b,a) in MINE_RAIL_JOIN.items()]
assert manifest["mineRailJoinBand"]==dict(column=[98,80],before=[11,35],after=[10,35])
assert manifest["mineTractionOverlay"]==[dict(position=list(q),before=b,after=a) for q,(b,a) in TRACTION.items()]
assert manifest["mineTractionGroups"]==[list(g)for g in GROUPS]
assert manifest["mineStationOverlay"]==[dict(position=list(q),before=b,after=a) for q,(b,a) in STATION_CHANGES.items()]
assert not set(STATION_CHANGES)&set(TRACTION)
expected_changes={**{q:a for q,(b,a) in STATION_CHANGES.items()},**{q:a for q,(b,a) in TRACTION.items()},**{q:a for q,(b,a) in MINE_RAIL_JOIN.items()},**{q:a for q,(b,a)in GUEST_ACCESS.items()},**doors,**TREE_BRIDGES,**FENCE_RAILS,**TELEGRAPH_BEAM,**{q:a for q,(b,a)in SALOON_ANCHOR.items()},**{q:a for q,(b,a)in REAR_KITCHEN.items()}}
added=sum(b=='air' for b,a in REAR_KITCHEN.values())
old_names=old_palette.decode().splitlines()
palette=(O/'palette.txt').read_text().splitlines()
restored=bytearray(len(source)); coverage=bytearray(len(source)); exact_solids=0
rows=(O/'parts.tsv').read_text().splitlines()[1:]
assert len(rows)==len(original['parts'])==127
for i,row in enumerate(rows):
    n,x,y,z,dx,dy,dz=map(int,row.split())
    authored=original['parts'][i]
    assert n==authored['order']==i and [x,y,z]==authored['origin'] and [dx,dy,dz]==authored['size']
    path=O/f'parts/{i:03}.bin.gz'; packed=path.read_bytes(); assert sha(packed)==manifest['partsSHA'][f'parts/{i:03}.bin.gz']
    data=gzip.decompress(packed); assert len(data)==dx*dy*dz*2
    exact_solids+=sum(v!=0 for (v,)in struct.iter_unpack('<H',data)); k=0
    for xx in range(x,x+dx):
        for zz in range(z,z+dz):
            a=((xx*224+zz)*112+y)*2;b=a+dy*2
            assert not any(coverage[a:b]);coverage[a:b]=b'\1'*(dy*2)
            restored[a:b]=data[k:k+dy*2];k+=dy*2
old_ids=struct.iter_unpack('<H',source);new_ids=struct.iter_unpack('<H',restored)
changes={}
for i,((a,),(b,)) in enumerate(zip(old_ids,new_ids)):
    if a!=b:
        x,r=divmod(i,224*112);z,y=divmod(r,112)
        assert (old_names[a]=='dark_oak_fence' if (x,y,z)in FENCE_RAILS else old_names[a]=='chain' if (x,y,z)in TELEGRAPH_BEAM else old_names[a]==SALOON_ANCHOR[(x,y,z)][0] if (x,y,z)in SALOON_ANCHOR else old_names[a]==REAR_KITCHEN[(x,y,z)][0] if (x,y,z)in REAR_KITCHEN else old_names[a]==GUEST_ACCESS[(x,y,z)][0] if (x,y,z)in GUEST_ACCESS else old_names[a]==MINE_RAIL_JOIN[(x,y,z)][0] if (x,y,z)in MINE_RAIL_JOIN else old_names[a]==TRACTION[(x,y,z)][0] if (x,y,z)in TRACTION else old_names[a]==STATION_CHANGES[(x,y,z)][0] if (x,y,z)in STATION_CHANGES else a==0) and palette[b]==expected_changes[(x,y,z)]
        changes[x,y,z]=palette[b]
assert changes==expected_changes and exact_solids==2361613+added-len(GUEST_ACCESS)+1+4 and manifest['sourceSolids']==2361613+added-len(GUEST_ACCESS)+1+4
assert manifest['gridSHA']==sha(restored) and manifest['paletteSHA']==sha((O/'palette.txt').read_bytes())
source=bytes(restored)
v=array.array('H');v.frombytes(source)
if sys.byteorder!='little':v.byteswap()
mask=gzip.decompress((O/'column-mask.bin.gz').read_bytes());assert len(mask)==224*224*2 and sha(mask)==manifest['columnMaskSHA']
def at(x,y,z):return v[(x*224+z)*112+y]
def band(x,z):return tuple(mask[(x*224+z)*2:(x*224+z)*2+2])
def visible(x,y,z):
    return any(not(0<=a<224 and 0<=b<112 and 0<=c<224) or at(a,b,c)==0
        for a,b,c in ((x-1,y,z),(x+1,y,z),(x,y-1,z),(x,y+1,z),(x,y,z-1),(x,y,z+1)))
# Bottom y=0 points outside the local authored geology volume. Such hidden underground
# faces are not player-visible; every lateral/top exposed face and every cavity is preserved.
trimmed=0
for x in range(224):
 for z in range(224):
    low,high=band(x,z);assert 0<=low<=high<112 and at(x,high,z)
    assert all(at(x,y,z)==0 for y in range(high+1,112))
    for y in range(low):
        assert 0<x<223 and 0<z<223 and at(x,y,z) and at(x,y+1,z)
        assert all(at(nx,y,nz) for nx,nz in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)))
        if y>0:assert at(x,y-1,z)
        trimmed+=1
assert trimmed==manifest['hiddenBasalSolidRows']==2019911 and exact_solids-trimmed==manifest['visibleOrTypedSolids']==341682+added-len(GUEST_ACCESS)+21+4
assert manifest['saloonAnchorBand']==dict(column=[102,124],before=[30,40],after=[30,46],addedAirY=[41,42,43,44,45],addedSolidY=46) and band(102,124)==(30,46)
assert all(palette[at(102,y,124)]=='air' for y in range(41,46))
assert sum(hi-lo+1 for lo,hi in zip(mask[::2],mask[1::2]))==424775
assert band(109,48)==(11,16) and band(98,106)==(21,49)
# The four original AIR cells become open typed door states, not a broader
# obstacle approximation. Same X/Z vertical halves remain adjacent in all turns.
for turn in range(4):
    r=lambda x,z:((x,z),(223-z,x),(223-x,223-z),(z,223-x))[turn]
    a,b=r(78,102),r(78,103)
    assert sum(abs(i-j)for i,j in zip(a,b))==1
    assert all(band(78,z)[0]<=35<36<=band(78,z)[1]for z in(102,103))
assert all(palette[at(78,37,z)]=='air' for z in(102,103))
for x,z,h in ((102,209,12),(102,195,11),(104,181,8),(115,167,9)):
 for a in range(x-3,x+4):assert palette[at(a,33+h,z)]=='stripped_spruce_log:axis=x'
for x in (102,106):
 assert all(palette[at(x,y,181)]=='chain'for y in (39,40)) and palette[at(x,42,181)]=='cobblestone_wall'
assert palette[at(102,46,124)]=='dark_oak_log:axis=x' and palette[at(103,46,124)]=='dark_oak_log:axis=z'
assert all(palette[at(87,43,z)]=='dark_oak_log:axis=z'for z in (115,116))
assert palette[at(87,42,116)]=='chain'and palette[at(87,43,117)]=='cobweb'
assert all(palette[at(87,y,116)]=='chain'for y in range(38,43))
assert palette[at(87,37,116)]=='iron_bars'
for name,points in original['route_support_blocks'].items():
 for x,y,z in points:
    low,high=band(x,z); assert low<=y<=high, (name,(x,y,z),low,high)
    assert at(x,y,z), (name,(x,y,z))
for c in original['containers']:
    x,y,z=c['block'];low,high=band(x,z);assert low<=y<=high and palette[at(x,y,z)].startswith('chest:')
for area in original['areas'].values():
 for c in area['edits']:
    x,y,z=c['block'];low,high=band(x,z); assert low<=y<=high and palette[at(x,y,z)]==c['expected']
 for c in area['spawn_feet']:
    x,y,z=c['block'];low,high=band(x,z); assert low<=y-1<=high and at(x,y-1,z)
    assert palette[at(x,y,z)].split(':',1)[0] not in {'rail','powered_rail','detector_rail','activator_rail'}
for x in (77,78,79):
    assert at(x,34,223) and at(x,35,223)==at(x,36,223)==at(x,37,223)==0
assert band(98,80)==(10,35) and palette[at(98,14,80)]=="stripped_spruce_log:axis=x"
assert all(palette[at(98,15,z)]=="rail:shape=north_south" and all(at(98,y,z)==0 for y in (16,17)) for z in (79,80,81))
# Exact integer and continuous rotations share source cell center by construction.
def rot(x,z,k,b=223):
    return ((x,z),(b-z,x),(b-x,b-z),(z,b-x))[k]
for k in range(4):
    assert len({rot(x,z,k)for x in range(224)for z in range(224)})==224*224
    for x,z in ((0,0),(223,223),(91,198),(77,223),(110,8)):
        a,b=rot(x,z,k);assert rot(a,b,(-k)%4)==(x,z)
        a,b=rot(x+.5,z+.5,k,224);assert (int(a),int(b))==rot(x,z,k)
    for mode in (1,2,3,4):
        if mode==3 and k not in (0,3)or mode==4 and k not in (1,2):continue
        end=255 if mode==3 else 239
        for x in (64,79):
            for z in (224,end):
                a,b=rot(x,z,k); assert -8<=(a-112)//16<=8 and -8<=(b-112)//16<=8
forbidden=[(k,rot(70,255,k)) for k in (1,2)]
assert all(any((q-112)//16==-9 for q in p)for _,p in forbidden)
print('SOURCE_STATIC exact 127 parts; prior 2361613 production solids plus rear kitchen overlay',len(REAR_KITCHEN),'cells,',added,'additional solids; guest access removed',len(GUEST_ACCESS),'solids; visible/typed',exact_solids-trimmed,'hidden geology',trimmed,
      '; 24 groups/102 route segments, 26 caches, 23 encounter feet, 14 edits; 4 rotations/native +/-8 bounds')
print('Native behavior, original authored routes, actual local support, protected old/stock interaction and cold survival remain to be tested.')
