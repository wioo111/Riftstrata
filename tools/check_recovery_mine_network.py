#!/usr/bin/env python3
"""Independent serialized-source/Java roster and native coordinate audit; no world or JVM."""
import argparse,gzip,hashlib,json,re,sys
from pathlib import Path
from itertools import product
args=argparse.ArgumentParser(description=__doc__);args.add_argument('--root',type=Path,default=Path(__file__).resolve().parents[1]);R=args.parse_args().root.resolve(); D=R/'src/main/resources/data/riftstrata'
sys.path.insert(0,str(R/'tools/world'))
from check_abyss import nbt_lite
contract=json.loads((R/'docs/world/reshape/mine-network-contract.json').read_text())
java=(R/'src/main/java/dev/riftstrata/world/reshape/MineNetworkWing.java').read_text()
piece=(R/'src/main/java/dev/riftstrata/world/reshape/AdaptiveSurfacePiece.java').read_text()
producer=(R/'src/main/java/dev/riftstrata/world/reshape/AdaptiveBuriedSites.java').read_text()
def xyz(s):return tuple(map(int,s.split(',')))
declared={a:(xyz(b),xyz(c)) for a,b,c in re.findall(r'new MineNetworkWing\("([^"]+)",new BlockPos\(([^)]+)\),new Vec3i\(([^)]+)\)\)',java)}
residents={xyz(a):b for a,b in re.findall(r'Map.entry\(new BlockPos\(([^)]+)\),"([^"]+)"\)',java)}
assert len(declared)==20 and len(residents)==11
assert 'family.expandedMine()' in producer and 'MineNetworkWing.canonical(family.mineArm())' in producer
assert all(t in piece for t in ('SurfaceMineWings','MineNetworkWing.load(tag,f.mineArm())','MineNetworkWing.exact(mineWings,family.mineArm())','mine network source wing refused','for(var wing:mineWings)parts.add'))
# Legacy V1 retains its original canonical raw wing list and arm-zero aperture.
# If V3 is present, the two older families still use the canonical coordinates;
# only a typed selected grade layout can map the same authoring cell elsewhere.
gradeFile=R/'src/main/java/dev/riftstrata/world/reshape/MineGradeLayout.java'
if not gradeFile.is_file():
 assert 'family==Family.MINE_W||family==Family.MINE_COMPLEX_W' in piece
else:
 assert all(t in piece for t in ('this==MINE_W||this==MINE_COMPLEX_W||this==MINE_LOW_W||this==MINE_GRADE_W?0:1','if(family.mine()&&family.mineArm()==0)','var canonical=new BlockPos(18,y,z);','family.gradeMine()?mineCoreAnchor(canonical):Optional.of(canonical)','var q=world(selected.orElseThrow())','original.tag()!=null','original.state().is(Blocks.DEEPSLATE_BRICKS)','for(var q:mineSideOpening)','if(layout!=null)mineWings=layout.wings()','family.gradeMine()?MineNetworkWing.canonical(family.mineArm()):mineWings','portsFor(f,layout)','portsFor(family,mineLayout)'))
 assert 'world(new BlockPos(18,y,z))'not in piece
 assert piece.index('var mineSideOpening=new LinkedHashSet<BlockPos>();')<piece.index('var ordered=new ArrayList<>(terrain.entrySet());')<piece.index('for(var placement:pending)')<piece.index('for(var q:mineSideOpening)if(!region.setBlock')
 assert 'getRotation().getRotated(wing.localTurn())'in piece and 'settings.copy().setRotation(placement.rotation())'in piece
 assert 'MineNetworkWing.canonical(family.mineArm())'in producer and 'if(layout.isGrade())family=family.gradeVariant()'in producer
def rot(x,z,t):return [(x,z),(-z,x),(-x,-z),(z,-x)][t]
def read(a):return nbt_lite(gzip.decompress((D/'structures'/f'{a}.nbt').read_bytes()))
count=0;report={}
for arm in (0,1):
 old=read(f'ancient/expansion_mine_{arm}'); assert old['size']==[19,12,23] and len(old['entities'])==1
 rows={tuple(b['pos']):old['palette'][b['state']]['Name']for b in old['blocks']}
 seen_actors={};seen_caches=0;mods=contract['variants'][str(arm)]['modules']
 for m in mods:
  a=m['asset'];o=tuple(m['offset']);s=tuple(m['size'])
  assert declared[a]==(o,s)
  path=D/'structures'/f'{a.split(":",1)[1]}.nbt';raw=path.read_bytes();assert hashlib.sha256(raw).hexdigest()==m['sha256']
  n=nbt_lite(gzip.decompress(raw));assert tuple(n['size'])==s and len(n['blocks'])==m['rows']
  found={}
  for b in n['blocks']:
   p=tuple(x+y for x,y in zip(b['pos'],o));assert p not in rows
   rows[p]=n['palette'][b['state']]['Name']
   if 'LootTable' in b.get('nbt',{}):
    assert b['nbt']['LootTable'].startswith('riftstrata:chests/wilderness/reshape_mine_')
    found[p]=b['nbt']['LootTable']
  assert set(found)=={tuple(p)for p in m['caches'].values()};seen_caches+=len(found)
  for e in n['entities']:
   p=tuple(x+y for x,y in zip(e['blockPos'],o));pos=tuple(x+y for x,y in zip(e['pos'],o))
   assert pos==(p[0]+.5,p[1],p[2]+.5) and e['nbt']['PersistenceRequired']==1
   assert p not in seen_actors;seen_actors[p]=e['nbt']['id']
 assert seen_actors==residents and seen_caches==13
 assert len(rows)==contract['variants'][str(arm)]['stats']['rows']
 # All three lanes of both outer mouths are genuinely authored and open.
 for x,y,z in contract['outerPorts']:
  for dx in (-1,0,1):
   for dz in (1,2):
    assert rows[x+dx,y,z+dz] in ('minecraft:deepslate_tiles','minecraft:deepslate_bricks')
    assert all(rows[x+dx,y+h,z+dz]=='minecraft:air'for h in (1,2,3))
 # Farther than source's native 25-block route endpoint is reserved as maximum
 # 26-block approach, plus 6 lateral blocks. Verify every transformed XZ root
 # reference remains within native eight-chunk persistence radius.
 extreme={(x,z)for x,y,z in rows}
 for x,y,z in contract['outerPorts']:
  extreme.update((x+dx,z-dz)for dx,dz in product(range(-7,8),range(27)))
 for root in ((-177,-469),(0,0),(17,-81)):
  for turn in range(4):
   transformed={(rot(x,z,turn)[0]+root[0]*16,rot(x,z,turn)[1]+root[1]*16)for x,z in extreme}
   assert max(max(abs(x//16-root[0]),abs(z//16-root[1]))for x,z in transformed)<=8;count+=1
 assert min(y for x,y,z in rows)-29>=-64 and max(y for x,y,z in rows)-12<=319
 report[str(arm)]={'modules':len(mods),'rows':len(rows),'newNativeResidents':len(seen_actors),'newCaches':seen_caches}
result={'scope':'static serialized source and signed root rotations','variants':report,'rotatedRootCases':count}

if gradeFile.is_file():
 # Verify all authored low/grade assets from pure generators without writing.
 # The independent role checks below compare actual decoded NBT and positions,
 # so generator success does not replace source actor or loot validation.
 sys.path.insert(0,str(R/'tools'))
 import generate_mine_low_roof as lowGenerator
 import generate_mine_grade_v3 as gradeGenerator
 from collections import Counter
 from functools import lru_cache
 G='reshape/mine/grade/';base='src/main/resources/data/riftstrata/structures/'
 @lru_cache(None)
 def asset(a):
  raw=read(a);size=tuple(raw['size']);cells={tuple(b['pos']):(raw['palette'][b['state']],b.get('nbt'))for b in raw['blocks']}
  assert len(cells)==len(raw['blocks']) and all(all(0<=x<s for x,s in zip(p,size))for p in cells)
  actors={}
  for e in raw['entities']:
   p=tuple(e['blockPos']);assert p not in actors and tuple(e['pos'])==(p[0]+.5,p[1],p[2]+.5) and e['nbt']['PersistenceRequired']==1
   actors[p]=e['nbt']
  return size,cells,actors
 plain={'minecraft:air','minecraft:deepslate_bricks','minecraft:cobbled_deepslate','minecraft:cracked_deepslate_bricks','minecraft:polished_deepslate','minecraft:deepslate_tiles'}
 def important(cells):return {p:v for p,v in cells.items()if v[1] is not None or v[0]['Name']not in plain}
 def loot(cells):return {p:v[1]['LootTable'] for p,v in cells.items()if v[1] and 'LootTable'in v[1]}
 def add(a,b):return tuple(x+y for x,y in zip(a,b))
 def rot3(p,t):x,y,z=p;a,b=rot(x,z,t);return a,y,b
 def shift(values,d):return {add(p,d):v for p,v in values.items()}
 grade=gradeFile.read_text();layout=(R/'src/main/java/dev/riftstrata/world/reshape/MineModularLayout.java').read_text()
 assert 'static final int VERSION=3' in grade and 'static final int VERSION=1;static final int LOW_ROOF_VERSION=2' in layout
 assert all(t in grade for t in ('Point actual(Point source){return add(origin,rotate(sub(source,canonical),turn));}','Point selectedCore(Point p){var role=p.x()<10?"core_west":"core_east";return selected(role,p);}','poses.get(Group.EAST).turn()!=Rotation.NONE','part("core_west","riftstrata:ancient/expansion_mine_grade_west_"+arm,Group.ROOT,ZERO,p(10,11,23),poses)','part("core_east",GRADE+"core_east_"+arm,Group.EAST,p(10,0,0),p(9,11,23),poses)','port(Group.SORTING,sortingMouth-56,8,-19,2)','port(Group.ROOT,50,16,-57,3)'))
 gen,proof=gradeGenerator.derive(lambda n:(R/n).read_bytes())
 # Exact original 38 grade assets plus only four R34 cumulative rail variants.
 legacy={f'ancient/expansion_mine_grade_west_{arm}' for arm in (0,1)}
 legacy|={G+f'{role}_{arm}' for role,arm in product(('core_east','front'),(0,1))}
 legacy|={G+f'{side}_skin_{z:02d}' for side,z in product(('west','east'),(*range(6,17),20))}
 legacy|={G+n for n in ('western_sorting_hall','western_sorting_hall_mouth_17','western_sorting_hall_mouth_26','north_lift_head')}
 legacy|={G+f'shaft_{h}_{bottom}' for h,bottom in product((18,28),('east','south'))}
 bypass={
  G+'rail_gallery_sealed':('reshape/mine/rail_gallery',{(x,y,z) for x,y,z in product((1,2,3),(2,3,4),(0,10))},'minecraft:air','minecraft:deepslate_bricks'),
  G+'north_lift_head_rail_bypass':(G+'north_lift_head',{(20,y,z) for y,z in product((1,2,3),(12,13,14))},'minecraft:deepslate_bricks','minecraft:air'),
 }
 for x in (40,60):
  bypass[G+f'northeast_rail_platform_rail_bypass_{x}']=('reshape/mine/northeast_rail_platform',{(q,y,36)for q,y in product((x-31,x-30,x-29),(3,4,5))},'minecraft:deepslate_bricks','minecraft:air')
 assert len(legacy)==38 and len(bypass)==4 and not legacy&bypass.keys()
 assert set(gen)=={base+n+'.nbt' for n in legacy|bypass.keys()} and all((R/n).read_bytes()==b for n,b in gen.items())
 # New variant geometry only: exact named plane cells, preserve all other
 # typed states, actors, loot and functional positions. No old gate removed.
 bypassProof={}
 for name,(original,expected,before,after) in bypass.items():
  bs,bc,ba=asset(original);ns,nc,na=asset(name)
  assert bs==ns and bc.keys()==nc.keys() and ba==na and loot(bc)==loot(nc) and important(bc)==important(nc)
  changed={k for k in bc if bc[k]!=nc[k]}
  polished={(9,3,36)} if name.endswith('_40') else {(x,y,36) for x,y in product((29,30,31),(4,5))} if name.endswith('_60') else set()
  assert polished<=expected
  assert changed==expected and all(bc[k]==({'Name':'minecraft:polished_deepslate' if k in polished else before},None)and nc[k]==({'Name':after},None)for k in changed)
  bypassProof[name]={'changedPlainWallCells':len(changed),'actors':len(na),'lootCaches':len(loot(nc)),'exactOtherStates':True}
 lowAssets={};gradeVariants={};cases=0;shifted=0;clipCases=0;functionalPositionCases=0;sortingPortCases=0
 for arm in (0,1):
  orig=f'ancient/expansion_mine_{arm}';low=f'ancient/expansion_mine_low_{arm}';west=f'ancient/expansion_mine_grade_west_{arm}';east=G+f'core_east_{arm}'
  oldSize,oldCells,oldActors=asset(orig);lowSize,lowCells,lowActors=asset(low);wSize,w,wActor=asset(west);eSize,e,eActor=asset(east)
  lowBytes=(D/'structures'/f'{low}.nbt').read_bytes();assert lowBytes==lowGenerator.transform((D/'structures'/f'{orig}.nbt').read_bytes());lowAssets[low]=hashlib.sha256(lowBytes).hexdigest()
  assert oldSize==(19,12,23) and lowSize==(19,11,23) and wSize==(10,11,23) and eSize==(9,11,23) and len(lowCells)==4807
  assert important(lowCells)==important(oldCells) and lowActors==oldActors
  e=shift(e,(10,0,0));eActor=shift(eActor,(10,0,0));assert not w.keys()&e.keys() and not wActor.keys()&eActor.keys();cells={**w,**e};actors={**wActor,**eActor}
  assert cells.keys()==lowCells.keys() and important(cells)==important(lowCells) and actors==lowActors and loot(cells)==loot(oldCells)
  assert len(actors)==1 and next(iter(actors.values()))['id']==('riftstrata:silent_miner' if arm==0 else 'riftstrata:acid_beetle')
  # The two original root variants remain exact, and each V3 can independently
  # transform source-owned actor and cache positions through the selected body.
  gradeVariants[str(arm)]={'coreRows':len(cells),'functionalRows':len(important(cells)),'coreActors':len(actors),'coreLoot':len(loot(cells))}
  # Verify actual actor/cache anchors follow their own source half through
  # distinct selected EAST translations and outer rotations, not root labels.
  sourceAnchors={**{p:('actor',v['id'])for p,v in actors.items()},**{p:('loot',v)for p,v in loot(cells).items()}}
  assert len(sourceAnchors)==len(actors)+len(loot(cells))
  for d,t in product(((0,0,0),(5,-4,3),(-7,6,11),(16,0,-16)),range(4)):
   o=(-7216,-25,6720)
   for p,v in sourceAnchors.items():
    selected=add(p,d)if p[0]>=10 else p;world=add(o,rot3(selected,t));back=rot3(tuple(x-y for x,y in zip(world,o)),(-t)%4)
    assert back==selected and (world==add(o,rot3(p,t)))==(p[0]<10 or d==(0,0,0));functionalPositionCases+=1
  if arm==0:
   aperture={(18,y,z)for y,z in product((1,2),(14,15))};assert all(cells[p]==({'Name':'minecraft:deepslate_bricks'},None)for p in aperture)
   assert all(oldCells[p]==cells[p] and lowCells[p]==cells[p]for p in aperture)
   # Selected east-body movement is local, followed by whole-root rotation.
   # Every owner clip receives only the four actual transformed authored cells.
   for d,t,ox,oz in product(((0,0,0),(1,0,0),(-7,6,11),(16,0,-16),(-29,-10,-17)),range(4),range(16),range(16)):
    origin=(-7216+ox,-25,6720+oz);new={add(origin,rot3(add(p,d),t))for p in aperture};old={add(origin,rot3(p,t))for p in aperture};assert len(new)==4
    assert (new==old)==(d==(0,0,0));shifted+=new!=old;cases+=1;clips={(p[0]//16,p[2]//16)for p in new};clipCases+=len(clips)>1
    assert len([p for c in clips for p in new if (p[0]//16,p[2]//16)==c])==4
  # Compare every authored modified functional module with its original NBT,
  # not only count totals. New fronts are plain and never carry actors/caches.
  for label in ('north_lift_head','western_sorting_hall','western_sorting_hall_mouth_17','western_sorting_hall_mouth_26'):
   oldModule='north_lift_head' if label=='north_lift_head' else 'western_sorting_hall';bs,b0,ba=asset('reshape/mine/'+oldModule);ns,n0,na=asset(G+label)
   assert ns==bs and important(n0)==important(b0) and loot(n0)==loot(b0) and na==ba
  fs,fc,fa=asset(G+f'front_{arm}');oldfs,ofc,ofa=asset(f'reshape/mine/front_{arm}');assert fs==oldfs==(7,6,12) and not fa and not ofa and not important(fc) and not important(ofc)
  assert fc==({(6-x,y,z):v for (x,y,z),v in ofc.items()}if arm==1 else ofc)
  # The two stored family rosters keep all legacy actors/caches; replacing
  # only geometry variants cannot change their authored identities.
  mods=contract['variants'][str(arm)]['modules'];gradeLootCounter=Counter(loot(cells).values());legacyActorCounter=Counter(a['id']for a in oldActors.values());legacyLootCounter=Counter(loot(oldCells).values())
  gradeActorCounter=Counter(a['id']for a in actors.values())
  for m in mods:
   name=m['asset'].split(':',1)[1];label=name.rsplit('/',1)[-1];gname=G+label if label in ('north_lift_head','western_sorting_hall','front_0','front_1')else name
   _,oldc,olda=asset(name);_,gc,ga=asset(gname)
   legacyActorCounter.update(a['id']for a in olda.values());legacyLootCounter.update(loot(oldc).values());gradeActorCounter.update(a['id']for a in ga.values());gradeLootCounter.update(loot(gc).values())
  assert gradeActorCounter==legacyActorCounter and sum(gradeActorCounter.values())==12 and gradeLootCounter==legacyLootCounter
  gradeVariants[str(arm)].update(residents=sum(gradeActorCounter.values()),lootCaches=sum(gradeLootCounter.values()),residentIDs=dict(gradeActorCounter),lootTables=dict(gradeLootCounter))
 seams=(*range(6,17),20)
 # The two core skin catalogues, all four shafts, and all three sorting
 # exits have exact open authoring planes and no new loot/actors.
 for z,side in product(seams,('west','east')):
  size,c,a=asset(G+f'{side}_skin_{z:02d}');assert size==(1,11,23)and len(c)==253 and not a and not loot(c)
  assert all(c[0,y,k][0]['Name']==('minecraft:air' if 1<=y<=3 and abs(k-z)<=1 else 'minecraft:deepslate_bricks')for y,k in product(range(11),range(23)))
 for h,bottom in product((18,28),('east','south')):
  size,c,a=asset(G+f'shaft_{h}_{bottom}');assert size==(7,h,7)and len(c)==49*h and not a and not loot(c)
  assert all(c[x,y,0][0]['Name']=='minecraft:air'for x,y in product((2,3,4),range(h-4,h-1)))
  assert all(c[(6,y,k)if bottom=='east'else(k,y,6)][0]['Name']=='minecraft:air'for k,y in product((2,3,4),(1,2,3)))
 for mouth in (13,17,26):
  _,c,a=asset(G+'western_sorting_hall'+(''if mouth==13 else f'_mouth_{mouth}'))
  assert all(c[x,y,36][0]['Name']=='minecraft:air'for x,y in product(range(mouth-1,mouth+2),(3,4,5)))
  # Actual exterior sorting floor is at local y2,z36, one block beyond
  # authored interior floor. Bind the selected port floor and normal through
  # both local group rotation and outer root rotation to the decoded opening.
  canonical=(-56,6,-56);floor=(mouth-56,8,-19);boundary=(mouth-56,9,-20)
  assert floor==add(canonical,(mouth,2,37)) and boundary==add(canonical,(mouth,3,36))
  assert c[mouth,3,36][0]['Name']=='minecraft:air'
  for d,t,u in product(((0,0,0),(5,-4,3),(-7,6,11)),range(4),range(4)):
   o=(-7216,-25,6720);wf=add(o,rot3(add(rot3(floor,t),d),u));wb=add(o,rot3(add(rot3(boundary,t),d),u));forward=rot3(rot3((0,0,1),t),u)
   assert wb==add(wf,(-forward[0],1,-forward[2]));sortingPortCases+=1
 # Each authored resource profile is valid at its local port; actual selected
 # world geometry and stock collisions require the native integration test.
 profiles=0
 for arm,seam,uh,lh,mouth,ue,le in product((0,1),seams,(18,28),(18,28),(13,17,26),(False,True),(False,True)):
  assert all((D/'structures'/f'{name}.nbt').is_file()for name in (f'ancient/expansion_mine_grade_west_{arm}',G+f'core_east_{arm}',G+f'west_skin_{seam:02d}',G+f'east_skin_{seam:02d}',G+f'shaft_{uh}_{"east" if ue else "south"}',G+f'shaft_{lh}_{"east" if le else "south"}',G+'western_sorting_hall'+(''if mouth==13 else f'_mouth_{mouth}')))
  profiles+=1
 result['grade']={'scope':'static V3 authored resource and selected-local-coordinate additions; no native generation claim','gradeVariants':gradeVariants,'gradeAssets':len(gen),'legacyGradeAssets':len(legacy),'railBypassVariants':bypassProof,'lowAssets':lowAssets,'authorProfileCases':profiles,'selectedApertureRotationClipCases':cases,'translatedOldPositionMismatchCases':shifted,'crossChunkClipCases':clipCases,'functionalPositionCases':functionalPositionCases,'sortingPortCases':sortingPortCases,'allLegacyAssetChecksRetained':True}
print(json.dumps(result,indent=2))
