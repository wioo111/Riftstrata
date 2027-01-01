"""R102 native feature veto geometry and finite predicate controls; no game or JVM."""
import itertools, json, re
from pathlib import Path
import check_marine_shaft_access as g
import check_marine_shaft_mouths as m

WATER=g.state('water')
PLANTS={'kelp','kelp_plant','seagrass','tall_seagrass_lower','tall_seagrass_upper'}

SLAB=g.state('prismarine_brick_slab',type='bottom',waterlogged='true')
def thresholds(body,up,down):
    floors={(x,11,z)for x,y,z in m.gaps(body)if (x,11,z)not in body}
    bonded=set()
    for x,z in g.PORTS:
        table=up if x==5 else down
        for a,y,b in floors:
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                if g.get(table,(a+dx-(x-2),0,b+dz-(z-2)))in ('shroomlight','sea_lantern'):
                    bonded.add((a,y,b))
    assert all(p in bonded or any((p[0]+dx,p[1],p[2]+dz)in bonded for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)))for p in floors)
    return floors,bonded

def source_clear(body,shaft_up,shaft_down):
    gg=m.gaps(body)
    roof={(x,15,z)for x,y,z in gg}
    expected=dict(body);expected.update({p:WATER for p in gg})
    expected.update({p:g.state('prismarine_bricks')for p in roof})
    floor,bonded=thresholds(body,shaft_up,shaft_down);expected.update({p:SLAB for p in floor})
    strict=set()
    for x,z in g.PORTS:
        for j in (-1,0,1):
            for a,b in ((x-3,z+j),(x+3,z+j),(x+j,z-3),(x+j,z+3)):
                for seq in (range(12,16),range(11,-1,-1)):
                    for y in seq:
                        p=(a,y,b)
                        if expected.get(p)!=WATER:break
                        strict.add(p)
        shaft=shaft_up if x==5 else shaft_down
        for (a,y,b),state in shaft.items():
            if y==0 and state==WATER:
                for h in range(10,-1,-1):
                    p=(x-2+a,h,z-2+b)
                    if expected.get(p)!=WATER:break
                    strict.add(p)
    assert all(expected[p]==WATER for p in strict)
    assert m.ring()<=strict
    assert strict.isdisjoint(roof|floor)
    return strict

def deny(proposed,flags,current='water',below='sand',partner=True,partner_state='water',partner_be=False):
    # Fresh supplied exact receipt, same chunk, same owner/refs, exact source;
    # current state must be water. Other states are untouched.
    if proposed not in PLANTS or not all(flags) or current!='water':return False
    if proposed.startswith('tall_'):return partner and partner_state=='water' and not partner_be
    if proposed.startswith('kelp'):return below not in {'kelp','kelp_plant','unknown'}
    return True

def main():
    up=g.read(g.BASE/'shaft_up_v2.nbt');down=g.read(g.BASE/'shaft_down_v2.nbt')
    by={b:source_clear(g.read(g.BASE/f'body_{b}_full.nbt'),up,down)for b in g.NAMES}
    floor_by={b:thresholds(g.read(g.BASE/f'body_{b}_full.nbt'),up,down)for b in g.NAMES}
    shaft={d:{p for p,s in table.items()if s==WATER and (p[1]<=4 or p[1]>=24)}for d,table in [('up',up),('down',down)]}
    allcount=0;maxlocal=0;edges=0;rotatedFloor=0
    for sign in (-1,1):
        specs=g.roster(sign,'trench_living_route',True)
        for rot in range(4):
            strict=set();worldfloors=set()
            rs=[(name,g.rot(o,rot),(q+rot)%4,role)for name,o,q,role in specs];boxes=[m.bounds(r)for r in rs]
            for idx,(name,o,q,role)in enumerate(rs):
                if role!='body':continue
                b=name.split('body_')[1].removesuffix('_full')
                for p in floor_by[b][0]:
                    w=g.add(o,g.rot(p,q));assert w not in worldfloors and m.inside(w,boxes[idx])
                    assert all(k==idx or not m.inside(w,box)for k,box in enumerate(boxes))
                    assert all((p[0],p[1]+dy,p[2])in by[b]for dy in (1,2,3))
                    worldfloors.add(w)
            assert len(worldfloors)==32;rotatedFloor+=len(worldfloors)
            for name,o,q,role in specs:
                if role not in ('body','shaft'):continue
                cells=by[name.split('body_')[1].removesuffix('_full')]if role=='body'else shaft['up' if 'shaft_up' in name else 'down']
                for p in cells:
                    w=g.rot(g.add(o,g.rot(p,q)),rot)
                    assert w not in strict;strict.add(w)
            assert strict.isdisjoint(worldfloors);allcount+=len(strict)
            # Always vertical pairs; no horizontal neighbor read/mutation.
            per={}
            for x,y,z in strict:
                tile=((x+8)>>4,(z+8)>>4);per[tile]=per.get(tile,0)+1
                if (x+8)%16 in (0,15)or(z+8)%16 in(0,15):edges+=1
            maxlocal=max(maxlocal,max(per.values()))
    assert maxlocal<24576 and edges>0 and rotatedFloor==256
    flags=[True]*9
    assert all(deny(p,flags)for p in PLANTS)
    n=0
    for proposed in PLANTS|{'water','stone','unknown','coral'}:
        for bits in itertools.product([False,True],repeat=9):
            ans=deny(proposed,bits)
            assert ans==(proposed in PLANTS and all(bits));n+=1
    for p in ('tall_seagrass_lower','tall_seagrass_upper'):
        assert deny(p,flags) and not deny(p,flags,partner=False) and not deny(p,flags,partner_state='kelp')and not deny(p,flags,partner_be=True)
    for p in ('kelp','kelp_plant'):
        for below in ('kelp','kelp_plant','unknown'):assert not deny(p,flags,below=below)
    for now in ('kelp','kelp_plant','seagrass','air','flowing_water','stone','bubble'):assert not deny('kelp',flags,current=now)
    # True complete coherent fresh version; all-old unflagged and R101 byte1
    # preserve their previous behavior, mixed markers may never be admitted.
    versions=0
    for tags in itertools.product(range(3),repeat=5):
        valid=tags in ((0,)*5,(1,)*5,(2,)*5)
        assert valid==any(all(t==v for t in tags)for v in range(3));versions+=not valid
    S=(m.ROOT/'src/main/java/dev/riftstrata/world/abyss/MarineFreshSettlement.java').read_text()
    A=(m.ROOT/'src/main/java/dev/riftstrata/world/abyss/MarineAdaptivePiece.java').read_text()
    L=(m.ROOT/'src/main/java/dev/riftstrata/world/abyss/OceanDistrictLayout.java').read_text()
    G=(m.ROOT/'src/main/java/dev/riftstrata/world/reshape/AuthoredTerrainGuard.java').read_text()
    for line in ('if(!plant(proposed))return false;','!region.hasChunk(x,z)','getChunk(x,z,ChunkStatus.CARVERS,false)','target.getClass()!=ProtoChunk.class','target.isUpgrading()','target.isOldNoiseGeneration()','target.getStatus().isOrAfter(ChunkStatus.FULL)','!p.plantClearance.contains(packed(at))','!exact(p.identity,region.getLevel(),target)','p.owners.size()!=1','water.equals(p.cells.get(packed(at)))','water.equals(target.getBlockState(at))','p.plantClearance.contains(packed(other))','!hasBE(target,other)','kelp(target.getBlockState(below))','PENDING.remove(key(chunk))','clearanceReadback(chunk,p,"new_chunk")','if(event.isNewChunk()&&p.top&&exact(p.identity,level,chunk)&&!near)'):
        assert line in S,line
    guard=S[S.index('public static boolean denyVegetation('):S.index('private static void clearanceReadback(')]
    assert 'setBlock(' not in guard and 'getChunkNow(' not in guard and 'random' not in guard
    assert G.count('MarineFreshSettlement.denyVegetation(region,pos,proposed)')==1
    for z in ('Blocks.PRISMARINE_BRICK_SLAB.defaultBlockState()','SlabType.BOTTOM','BlockStateProperties.WATERLOGGED,true','floors.remove(row&0xfffff)','thresholdSupports(manager,gaps,siblings)','state.isFaceSturdy(EmptyBlockGetter.INSTANCE,q,d.getOpposite())','clearShaftPlants&&e.getValue().equals(thresholdState())','clearShaftPlants?2:1' ,'clearPlants[0]=(role==Role.SHAFT||role==Role.BODY)','shaftClearance(region,expected,chunk)','dy<=12','dy<=10','old.equals(e.getValue())||mouthTerrain(old)'):assert z in A,z
    # Both live and decoded layouts must admit the two plant-safe
    # generations. Only v5 substitutes the capped relay; older saves must
    # still see their original relay and feature-protection flags.
    assert L.count('for(int version:new int[]{5,4,3,2,1,0})')==2
    assert L.count('var expected=version==5?airSpecs(')==2
    assert L.count(':version>=2?freshSpecs(')==2
    assert 's.role()==BODY&&s.asset().getPath().equals("abyss/district/body_relay_full")' in L
    assert L.count('"abyss/district/body_relay_air_full"')==1
    for actual,expected in [('p','s'),('a','b')]:
        for flag,since in [('shaftMouths',3),('clearShaftPlants',4)]:
            rule=f'{actual}.{flag}()!=(version>={since}&&{expected}.role()==BODY)'
            assert L.count(rule)==1,rule
    original=g.read(g.BASE/'body_relay_full.nbt')
    relay=g.read(g.BASE/'body_relay_air_full.nbt')
    assert set(original)==set(relay)
    changes={(9,1,17):g.state('soul_sand')}
    changes.update({(9,y,17):g.state('bubble_column',drag='false') for y in range(2,8)})
    assert {p:v for p,v in relay.items() if v!=original[p]}==changes
    assert source_clear(relay,up,down)==by['relay']
    assert thresholds(relay,up,down)==floor_by['relay']
    # The relay adds a separate, finite set of neutral side water; a
    # rotated vertical stem cannot straddle a horizontal chunk boundary.
    relay_branch=A.split('}else if(role==Role.BODY&&clearShaftPlants){',1)[1].split('for(int x:new int[]{5,19})',1)[0]
    for required in ('if(asset.getPath().equals("abyss/district/body_relay_air_full"))',
                     'for(var side:Direction.Plane.HORIZONTAL)', 'local(9,2,17).relative(side)',
                     'if(!inChunk(chunk,foot))continue;', 'for(int dy=0;dy<6;dy++)',
                     'var p=foot.above(dy);', 'if(water.equals(expected.get(p)))out.add(p);'):
        assert relay_branch.count(required)==1,required
    assert all(op not in relay_branch for op in ('getChunk','getBlockState','setBlock','getLevel('))
    sides={(1,0),(-1,0),(0,1),(0,-1)}
    ring={(9+dx,y,17+dz) for dx,dz in sides for y in range(2,8)}
    assert len(ring)==24 and all(relay[p]==WATER for p in ring)
    assert not ring.intersection(changes)
    for rot in range(4):
        for ox,oz in itertools.product(range(16),repeat=2):
            centre=g.add((ox,0,oz),g.rot((9,2,17),rot))
            world={g.add((ox,0,oz),g.rot(p,rot)) for p in ring}
            assert world=={g.add(centre,(dx,h,dz)) for dx,dz in sides for h in range(6)}
            for x,y,z in world:
                if y<7:assert (x,y+1,z) in world
    # The two real tall seagrass stems at the failed clockwise site.
    actual={g.add((-7246,27,7860),g.rot(p,1)) for p in ring}
    assert {(x,y,7869) for x in (-7264,-7262) for y in (29,30)} <= actual
    # Known historical 4/6 unowned root must stay outside strict; neither
    # invent ownership nor deny natural plant there. 10/15 lower root stems
    # have actual owned continuous source water through BODY y2..10.
    for i,a,b in [(4,-1,2),(6,1,5)]:
        x,z=g.PORTS[i%4];assert (x-2+a,11,z-2+b) in floor_by[g.NAMES[i//4]][0] and (x-2+a,11,z-2+b) not in by[g.NAMES[i//4]]
    for i,a,b in [(10,5,3),(15,3,3)]:
        x,z=g.PORTS[i%4]
        assert all((x-2+a,h,z-2+b)in by[g.NAMES[i//4]]for h in range(2,11))
    print(json.dumps(dict(body={b:len(c)for b,c in by.items()},shafts={b:len(c)for b,c in shaft.items()},thresholds={b:dict(total=len(f),directBonded=len(k))for b,(f,k)in floor_by.items()},rotatedThresholds=rotatedFloor,rotatedRows=allcount,maxLocal=maxlocal,chunkEdgeRows=edges,finitePredicateCases=n,versionsRejected=versions,actualNative=False,actualHuman=False),sort_keys=True))
if __name__=='__main__':main()
