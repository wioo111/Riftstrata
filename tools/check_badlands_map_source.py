"""Offline source contract, not a Minecraft launch or a gameplay acceptance."""
from pathlib import Path
import argparse, gzip, json, re, struct
from itertools import product
root=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser()
parser.add_argument('--source-root',type=Path,default=root)
prod=parser.parse_args().source_root
f=prod/'src/main/resources/data/riftstrata/badlands_production'
p=prod/'src/main/java/dev/riftstrata/world/badlands'
way=root/'src/main/java/dev/riftstrata/world/wayfinding'
code=(way/'BadlandsMapRoute.java').read_text()
assert 'getChunkNow(' in code and 'getChunk(' not in code
assert 'loadedInstance(level,c).filter(town::equals)' in code
assert 'mode!=BadlandsAdaptiveApproach.DRY&&mode!=BadlandsAdaptiveApproach.WATER' in code
assert 'is(FluidTags.WATER)&&water.getFluidState().isSource()' in code
assert 'rung(s,facing)||!rung(head,facing)||!full(level,p.relative(facing.getOpposite()))' in code
assert 'new BlockPos(91,35,198)' in (p/'BadlandsProductionTown.java').read_text()
assert 'new BlockPos(78,35,z)' in (p/'BadlandsAdaptiveApproach.java').read_text()
definition=json.loads((f/'integration.json').read_text())
assert definition['approach_feet']==[91.5,35,198.5]
assert definition['size']==[224,112,224] and len(definition['parts'])==127
assert definition['route_support_blocks']['approach'][0]==[91,34,198]
palette=(f/'palette.txt').read_text().splitlines()
parts={}
for n,x,y,z,dx,dy,dz in (map(int,l.split()) for l in (f/'parts.tsv').read_text().splitlines() if l and not l.startswith('#')):
    if x<=91 and x+dx>77 and z<=223 and z+dz>197 and y<=36 and y+dy>33:
        raw=gzip.decompress((f/'parts'/f'{n:03}.bin.gz').read_bytes())
        assert len(raw)==dx*dy*dz*2
        parts[x,y,z]=dy,dz,raw
def block(x,y,z):
    ox,oy,oz=key=x//32*32,y//32*32,z//32*32
    dy,dz,raw=parts[key]
    return palette[struct.unpack_from('<H',raw,2*(((x-ox)*dz+z-oz)*dy+y-oy))[0]]
road=re.search(r'String ROAD="([SW]+)";',code).group(1)
a,b=91,198
path=[(a,b)]
for k in road:
    a-=k=='W';b+=k=='S';path.append((a,b))
assert len(set(path))==39 and path[-1]==(78,223)
floors={'packed_mud','coarse_dirt','red_sandstone','smooth_red_sandstone','dirt','mud_bricks','red_sand','orange_terracotta'}
for x,z in path:
    assert block(x,34,z) in floors and block(x,35,z)==block(x,36,z)=='air',(x,z)
def rotate(p,r):
    x,z=p
    return ((x,z),(223-z,x),(223-x,223-z),(z,223-x))[r]
for turn in range(4):
    positions=[rotate(pt,turn) for pt in [*path,(78,224)]]
    assert all(abs(x-u)+abs(z-v)==1 for (x,z),(u,v) in zip(positions,positions[1:]))
    assert all(rotate(rotate(pt,turn),(-turn)%4)==pt for pt in path)
# These 64 cases concern only a direct DRY/WATER node. A generated gate alone is never a bank.
direct=0
for mode,exact,whole_road,whole_apron,real_exit in product([1,2,3,4],*[range(2)]*4):
    direct_exit=mode in (1,2) and all((exact,whole_road,whole_apron,real_exit))
    assert not direct_exit or mode<3
    direct+=1

# Compare the production plan, rotated structure writes and resident route reader.
from check_badlands_adaptive_approach import geometry
producer=(p/'BadlandsProductionTown.java').read_text()
plan=(p/'BadlandsAdaptiveApproach.java').read_text()
assert 'int exteriorZ=positive?254:238' in producer and 'positive?3:4,70' in producer
assert 'ENGINEERED_EXTENDED=3,ENGINEERED_SHORT=4' in plan
assert 'lastZ=mode==3?254:238,exitZ=lastZ+1' in plan
assert 'SPRUCE_FENCE_GATE.defaultBlockState()' in plan and 'Direction.SOUTH):FENCE' in plan
assert 'row.state().rotate(instance.rotation())' in (p/'BadlandsProductionPiece.java').read_text()
opening=code.split('static boolean open(',1)[1].split('static @javax.annotation.Nullable BlockPos cartApproach(',1)[0]
for token in ('!witnessed(level,town,p,chunks)||!walk(level,p)', 'if(engineered){',
              '!town.valid()||!plan.outside().isEmpty()', 'plan.lastZ()!=end.getZ()',
              '!plan.nodes().get(plan.nodes().size()-1).feet().equals(end)',
              'return centerline(', '&&dryExit(level,town.world(end),town.world(Direction.SOUTH))',
              'return apron('):
    assert token in opening,token
for token in ('!witnesses.test(p)','!feet.equals(previous.south())','!usableGate(level,p',
              's.is(Blocks.SPRUCE_FENCE_GATE)&&s.getFluidState().isEmpty()',
              '!s.getValue(BlockStateProperties.POWERED)', 'getAxis()==outward.getAxis()',
              '!s.getValue(BlockStateProperties.OPEN)||clear(level,at)',
              'gate!=null&&!clear(level,p.above(2))','gate!=null&&floor.getValue(StairBlock.SHAPE)!=StairsShape.STRAIGHT',
              'Heightmap.Types.MOTION_BLOCKING_NO_LEAVES','Math.abs((long)y-next.getY())>1',
              'walk(level,feet)&&clear(level,feet.above(2))&&full(level,feet.below(2))',
              'for(int i=1;i<=7;i++)','if(i>=6)', 'i==7&&next.getY()!=previous.getY()',
              '!left.equals(dryStep(level,left))||!right.equals(dryStep(level,right))'):
    assert token in code,token
for token in ('.getChunkAt(','.setBlock(','.setValue(','.addRegionTicket(','.setChunkForced(','.getBaseHeight(','.getBaseColumn('):
    assert token not in code,token
expected={(3,0):((-3,8),(-3,9)),(3,3):((8,2),(9,2)),(4,1):((-8,-3),(-9,-3)),(4,2):((2,-8),(2,-9))}
owned=0
for mode,turn in expected:
    def chunk(x,z):
        return tuple((axis-112)//16 for axis in rotate((x,z),turn))
    for grade in [*range(24,45),8,23,45,80]:
        cells,nodes,end=geometry(grade,mode,70)
        assert end==(255 if mode==3 else 239)
        assert nodes[-2:]==[(70,grade+1,end-1,'walk'),(70,grade+1,end,'walk')]
        assert cells[70,grade+1,end][0]=='gate' and cells[70,grade,end][0]=='floor'
        assert all(cells[70,grade+dy,end][0]=='air' for dy in (2,3))
        inside,outside=expected[mode,turn]
        assert chunk(70,end)==inside
        exterior={(70,end+i) for i in range(1,8)}|{(70+dx,end+i) for i in (6,7) for dx in (-1,1)}
        assert len(exterior)==11 and {chunk(x,z) for x,z in exterior}=={outside}
        assert not any((x,z) in exterior for x,y,z in cells)
        owned+=1

# Exterior checks deliberately do not infer the unowned terrain from grade or assume it was generated.
def reversible(heights):
    if len(heights)!=11 or any(y is None for y in heights):return False
    center=[0,*heights[:7]]
    return len(set(heights[5:]))==1 and all(abs(a-b)<=1 for a,b in zip(center,center[1:]))
accepted=0
for moves in product((-1,0,1),repeat=7):
    heights=[sum(moves[:n]) for n in range(1,8)]
    ready=reversible(heights+[heights[-1]]*4)
    assert ready==(moves[-1]==0)
    if ready:
        back=[*reversed(heights),0]
        assert all(abs(a-b)<=1 for a,b in zip(back,back[1:]))
        accepted+=1
assert accepted==729
for i in range(11):
    for fault in (None,-2,2):
        cells=[0]*11
        cells[i]=fault
        assert not reversible(cells)
    if i>=5:
        cells=[0]*11
        cells[i]=1
        assert not reversible(cells)
print(f'Offline only: 127 parts, {len(path)} road cells × 4 rotations, {direct} direct cases, {owned} engineered plans, {accepted}/2187 exterior profiles. Forge not run.')
