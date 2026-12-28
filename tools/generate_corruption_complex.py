#!/usr/bin/env python3
"""Organic, four-level purple-rift district around the exact old native core.
New aliases only. Preserve the original core, block entities and assets; the
two previously approved ladder top pads are materialized into the new source.
This is a source-only authored layout, not a natural world/gameplay result.
"""
from collections import deque
from itertools import product
from pathlib import Path
import argparse,gzip,json,math,struct,hashlib,re
from crafts_stonework_veins import read_nbt,write_nbt,int_value
from rework_dungeon_spaces import state,actor,decoded
R=Path(__file__).resolve().parents[1]
D=R/'src/main/resources/data/riftstrata'
BASE=D/'structures/world/corruption'
SIZE=(121,45,121);OFFSET=(45,8,48);DIR=((1,0),(-1,0),(0,1),(0,-1))
LEVELS=(33,25,17,9)
LOOT={'refuge':(56,34,15),'mineshaft':(15,26,64),'archive':(105,26,64),'nursery':(60,18,108),'abandoned_works':(33,26,25),'old_ward':(86,26,19),'root_gallery':(34,18,86),'cistern':(88,18,86)}
BIRTHS=(('crag_burrower',(19,26,57)),('crag_burrower',(23,26,66)),('corrosion_wing',(100,27,53)),('crag_burrower',(56,18,102)),('corrosion_wing',(64,19,99)),('crag_burrower',(37,26,18)),('corrosion_wing',(80,27,28)),('crag_burrower',(33,18,79)),('corrosion_wing',(90,19,80)))
def rawpos(p):return (9,(3,[struct.pack('>i',v) for v in p]))
def kind(row,palette):
    name=palette[int_value(row[b'state'][1])][b'Name'][1].decode()
    if re.fullmatch(r'[a-z0-9_.-]+:[a-z0-9/._-]+',name) is None:raise ValueError(f'invalid native block ResourceLocation: {name!r}')
    return name.split(':',1)[1]
def boxmask(cx,cz,rx,rz,phase):
    # Broad asymmetric organic profile: each contour derives from a coherent
    # lobe radius and directional deformation, not randomized missing blocks.
    out=set()
    for x in range(cx-rx,cx+rx+1):
        for z in range(cz-rz,cz+rz+1):
            dx=x-cx;dz=z-cz
            wobble=((dx//4+dz//5+phase)%5-2)*rx*rz//15
            if dx*dx*rz*rz+dz*dz*rx*rx<=rx*rx*rz*rz+wobble*rx*rz:
                out.add((x,z))
    return out
def template(raw,variant):
    head,doc=read_nbt(gzip.decompress(raw));pal=doc[b'palette'][1][1];rows=doc[b'blocks'][1][1]
    assert tuple(map(int_value,doc[b'size'][1][1]))==(31,28,25)
    assert not doc[b'entities'][1][1]
    old={}
    for row in rows:
        original=tuple(map(int_value,row[b'pos'][1][1]));p=tuple(a+b for a,b in zip(original,OFFSET))
        row[b'pos']=rawpos(p);old[p]=row
    rows.clear()
    new={};replaced=set();walk={}
    def put(p,n,props=None,be=None,pad=False):
        assert all(0<=a<b for a,b in zip(p,SIZE)),p
        if p in old:
            if not pad:return
            before=kind(old[p],pal)
            assert before in ('air','cave_air') or before==n,('pad hits original solid',p,before,n)
            if before==n:return
            assert b'nbt' not in old[p],p
            replaced.add(p)
        new[p]=(state(n,props or {}),be)
    def grade(x,z,y,material='cobbled_deepslate',roof=True,stair=None,pad=False):
        props={'facing':stair,'half':'bottom','shape':'straight','waterlogged':'false'} if stair else {}
        put((x,y,z),material,props,pad=pad)
        if not pad:put((x,y-1,z),'tuff')
        for h in (1,2,3):put((x,y+h,z),'air',pad=pad)
        if roof and not pad:put((x,y+4,z),'deepslate')
        walk[x,z]=y
    # The two originally accepted 3-wide ladder-top extensions, preserving all
    # original non-air and all BlockEntity payloads. The old asset stays byte-identical.
    for hx,hz,dx in ((10,7,1),(20,16,-1)):
        for n in range(1,32):
            x=hx+n*dx
            if not 0<=x<31:break
            for side in (-1,0,1):
                grade(x+OFFSET[0],hz+side+OFFSET[2],33,roof=False,pad=True)
    def cavern(cx,cz,y,rx,rz,phase,maxh,ground,shell):
        pts=boxmask(cx,cz,rx,rz,phase)
        height={(x,z):3+int(max(0,1-((x-cx)**2*rz*rz+(z-cz)**2*rx*rx)/(rx*rx*rz*rz))*maxh) for x,z in pts}
        for x,z in pts:
            dx=x-cx;dz=z-cz
            edge=any((x+a,z+b)not in pts for a,b in DIR)
            h=height[x,z]
            put((x,y-1,z),'tuff');put((x,y,z),ground)
            for k in range(1,h+1):put((x,y+k,z),shell if edge or k==h else 'air')
            # A few exposed bands track the contour of the existing shell,
            # giving the growing tissue an underlying attachment.
            if edge and (x*7+z*11+phase)%11<3:
                for k in range(1,min(h,3)+1):put((x,y+k,z),'crying_obsidian' if k==2 else 'polished_deepslate')
            if not edge:walk[x,z]=y
        # The actual stepped dome layers connect through full side shoulders.
        # Keep at least three blocks from floor to the first shell block.
        # Borders of the later exact three-wide route remain cut and supported.
        for x,z in pts:
            h=height[x,z]
            nearby=[height[x+a,z+b] for a,b in DIR if (x+a,z+b) in height]
            if nearby:
                for k in range(max(3,min(nearby)),h):put((x,y+k,z),shell)
        return pts
    north=cavern(60,18,33,16,13,variant,8,'deepslate_bricks','tuff')
    west=cavern(18,60,25,14,16,2+variant,8,'cobbled_deepslate','riftstrata:corruption_rock')
    east=cavern(101,59,25,14,15,4+variant,7,'polished_deepslate','deepslate')
    south=cavern(60,102,17,15,14,6+variant,10,'riftstrata:corruption_rock','blackstone')
    works=cavern(36,22,25,10,8,8+variant,5,'cobbled_deepslate','tuff')
    ward=cavern(84,22,25,8,12,11+variant,7,'deepslate_bricks','deepslate_tiles')
    root_gallery=cavern(34,83,17,11,8,13+variant,8,'riftstrata:corruption_rock','polished_blackstone')
    cistern=cavern(86,83,17,8,12,16+variant,9,'polished_deepslate','blackstone')

    # A broken ancestral entry chapel retains a broad axial nave and irregular
    # tall ribs. The red-purple parasite is concentrated at joints, not random.
    for x in (48,72):
        for z in (11,19,26):
            for k in range(1,6):put((x,33+k,z),'deepslate_tiles' if k<=3 else 'cracked_deepslate_bricks')
            put((x,39,z),'chiseled_deepslate')
    for x in range(49,72):
        if abs(x-60)>3:
            put((x,40,11),'deepslate_bricks')
            put((x,39,11),'blackstone')
    for x,z in ((50,22),(70,23),(52,12),(67,12)):
        put((x,34,z),'polished_deepslate');put((x,35,z),'purple_stained_glass')
    # The west lobe has mineral growth through a cracked ancient mine wall,
    # deliberately asymmetrical ribs and clear alternate foot routes.
    for x,z in ((7,53),(9,65),(12,71),(23,48),(27,66),(24,72)):
        for h in range(1,5):put((x,25+h,z),'polished_basalt',{'axis':'y'})
        put((x,30,z),'amethyst_block')
        if x<18:put((x+1,28,z),'crying_obsidian')
    # East archive retains worn beams and relic niches; its plan is not a
    # mirrored cavern copy. Actual ledges, old stairs and material crates.
    for x in (92,110):
        for z in (50,56,65):
            for h in range(1,5):put((x,25+h,z),'stripped_dark_oak_log',{'axis':'y'})
            put((x,30,z),'chiseled_deepslate')
    for x in (96,98,104,106):
        put((x,26,70),'cracked_deepslate_bricks')
        put((x,27,70),'amethyst_block')
    # Deep nursery ribs converge on a higher, clearly visible organic heart
    # while leaving a two-sided ring for actual retreat and tactical movement.
    for x,z in ((48,98),(50,108),(54,114),(70,98),(68,108),(64,114)):
        for h in range(1,6):put((x,17+h,z),'riftstrata:corruption_rock')
        put((x,23,z),'crying_obsidian');put((x,24,z),'polished_basalt',{'axis':'y'})
    for x,z in product(range(57,64),range(96,99)):
        put((x,18,z),'blackstone')
    for x,z in product(range(59,62),range(96,98)):
        put((x,19,z),'amethyst_block')
    # A compact broken works gallery exposes the old mineral handling line.
    # Timber rows stop exactly at a fractured support instead of random holes.
    for z in (17,21,27):
        for x in (29,43):
            for y in range(26,29):put((x,y,z),'stripped_spruce_log',{'axis':'y'})
            if z!=21:put((x,29,z),'spruce_planks')
    for z in range(18,26):put((29,26,z),'rail',{'shape':'north_south','waterlogged':'false'})
    for x,z in ((32,18),(40,25),(42,22)):put((x,26,z),'raw_iron_block')
    # Eastern quarantine ward: cracked masonry screen and two alcoves,
    # visible breach with corruption intruding along the old column joints.
    for x in (78,90):
        for z in (15,23,30):
            for y in range(26,30):put((x,y,z),'cracked_deepslate_bricks')
            put((x,30,z),'crying_obsidian')
    for z in (18,19,20):
        put((92,26,z),'polished_deepslate');put((92,27,z),'chiseled_deepslate')
    # Root gallery crawls over the collapsed original mine; side route still dry.
    for x,z in ((27,78),(27,87),(40,77),(41,85)):
        for h in range(1,5):put((x,17+h,z),'riftstrata:corruption_rock')
        put((x,22,z),'amethyst_block')
    # The cistern's real water pocket sits behind a raised blackstone curb,
    # not across the mandatory dry return path.
    for x in (79,84):
        for z in range(75,82):put((x,18,z),'polished_blackstone_bricks')
    for z in (75,81):
        for x in range(79,85):put((x,18,z),'polished_blackstone_bricks')
    for x in range(80,84):
        for z in range(76,81):put((x,18,z),'water',{'level':'0'})
    for x,z in ((90,75),(91,83),(90,91)):
        for h in range(1,5):put((x,17+h,z),'polished_basalt',{'axis':'y'})
    # Corridors are 3-wide clear lanes, with attached shell only on the sides
    # and one block graded rises. The topology is a true loop, not disconnected rooms.
    def tube(a,b):
        x,z,y=a;X,Z,Y=b;dx=0 if X==x else (1 if X>x else -1);dz=0 if Z==z else (1 if Z>z else -1)
        assert (dx==0)!=(dz==0);steps=abs(X-x)+abs(Z-z);assert steps>=abs(Y-y)
        for i in range(steps+1):
            gx=x+dx*i;gz=z+dz*i;gy=y+(1 if Y>=y else -1)*min(abs(Y-y),i)
            changing=i>0 and i<=abs(Y-y);face=None
            if changing:
                # Stair ascends toward its facing; reverse for descending.
                ix,iz=(dx,dz)if Y>y else(-dx,-dz)
                face={(1,0):'east',(-1,0):'west',(0,1):'south',(0,-1):'north'}[(ix,iz)]
            for side in (-1,0,1):
                px=gx-dz*side;pz=gz+dx*side
                grade(px,pz,gy,'deepslate_brick_stairs'if face else 'cobbled_deepslate',roof=True,stair=face)
            # Low broken support bays and directional lamps extend from the
            # same roof on an actual side; never intersect the walkable throat.
            if i%7==3:
                side=2;x2=gx-dz*side;z2=gz+dx*side
                if 0<=x2<121 and 0<=z2<121:
                    put((x2,gy,z2),'polished_deepslate');put((x2,gy+1,z2),'soul_lantern',{'hanging':'false','waterlogged':'false'})
    # Top ring/reliable entrances; old pad links emerge on the east and west
    # boundaries of the old native core at their exact original elevation.
    tube((60,0,33),(60,42,33));tube((60,42,33),(36,42,33));tube((60,42,33),(84,42,33))
    tube((0,42,33),(36,42,33));tube((84,42,33),(120,42,33))
    tube((36,42,33),(36,64,33));tube((36,64,33),(44,64,33))
    tube((84,42,33),(84,55,33));tube((76,55,33),(84,55,33))
    tube((36,64,33),(18,64,25));tube((84,55,33),(101,55,25))
    tube((18,64,25),(18,102,17));tube((18,102,17),(60,102,17))
    tube((101,55,25),(101,102,17));tube((101,102,17),(60,102,17))
    # Two middle pockets are actual alternate descent paths, not dead-end
    # galleries. The lower two pockets create a second shorter ring and
    # three ways through the nursery approach.
    tube((36,42,33),(36,22,25));tube((36,22,25),(18,22,25));tube((18,22,25),(18,64,25))
    tube((84,42,33),(84,22,25));tube((84,22,25),(101,22,25));tube((101,22,25),(101,55,25))
    tube((18,83,17),(34,83,17));tube((34,83,17),(34,90,17));tube((34,90,17),(60,90,17))
    tube((101,83,17),(86,83,17));tube((86,83,17),(86,90,17));tube((86,90,17),(60,90,17));tube((60,90,17),(60,102,17))
    # Explicitly clear the previously omitted ladder-head air so native terrain
    # cannot seal either preserved shaft. Do not replace archived source solids.
    for hx,hz in ((55,55),(65,64)):
        for y in (34,35):put((hx,y,hz),'air',pad=True)
    # Different uses are physically legible at player height. Every piece
    # must sit on an existing exact solid floor and occupy air with no old
    # cell or known route/caches/actor anchor replaced. Shape differences,
    # not a common prefab, give each former room its own story.
    reserved={p for p in LOOT.values()} | {p for _,p in BIRTHS}
    def furnishing(x,y,z,name,props=None,height=1):
        # y is actual feet height; no independent workbench system is added.
        for dy in range(height):
            p=(x,y+dy,z)
            if p in old or any(abs(p[0]-q[0])<=2 and abs(p[2]-q[2])<=2 and abs(p[1]-q[1])<=2 for q in reserved):return False
            if p not in new or new[p][0][b'Name'][1]!=b'minecraft:air':return False
        below=new.get((x,y-1,z))
        if below is None or below[0][b'Name'][1] in (b'minecraft:air',b'minecraft:water',b'minecraft:soul_lantern'):return False
        for dy in range(height):put((x,y+dy,z),name,props)
        return True
    # North chapel: broken benches face the single lowered stone altar,
    # with asymmetrical side rubble and a lost congregation rather than pillars alone.
    for z in (13,19,25):
        for x in (*range(51,55),*range(66,70)):
            furnishing(x,34,z,'dark_oak_stairs',{'facing':'north','half':'bottom','shape':'straight','waterlogged':'false'})
    for x in (58,59,61,62):furnishing(x,34,10,'chiseled_deepslate')
    # Archive: reading tables, low stone desks and genuine book stacks in two
    # blind alcoves, not another duplicate circular combat room.
    for z in range(48,55):
        for x in (94,109):furnishing(x,26,z,'bookshelf',height=2)
    for x in (96,104,106):furnishing(x,26,60,'lectern',{'facing':'north','has_book':'false','powered':'false'})
    for x,z in ((98,62),(104,62),(109,68)):furnishing(x,26,z,'polished_deepslate_slab',{'type':'bottom','waterlogged':'false'})
    # Timber works: actual repair stations and sorting foot space with the
    # rail leading past them; ore and damaged equipment read as useful history.
    for x,z,name,props in ((40,18,'anvil',{'facing':'north'}),(39,23,'stonecutter',{'facing':'west'}),(41,20,'crafting_table',{}),(31,19,'raw_iron_block',{}),(41,25,'raw_copper_block',{})):
        furnishing(x,26,z,name,props)
    # Ward beds became improvised quarantine pallets. Use visible wool and
    # stone thresholds rather than inaccessible/interactable false bed halves.
    for x,z in ((79,18),(89,18),(79,26),(89,26)):
        for dz in (0,1):furnishing(x,26,z+dz,'white_wool')
        furnishing(x,26,z+2,'spruce_slab',{'type':'bottom','waterlogged':'false'})
    # Cistern plumbing grows from the edge of the known enclosed water pocket;
    # the mandatory return path remains clear. The lower gallery has real
    # excavation faces and fragments of timber support.
    for x,z in ((77,75),(77,78),(85,75),(85,80)):
        furnishing(x,18,z,'oxidized_cut_copper',height=2)
    for x,z in ((27,80),(40,84),(32,78),(39,88)):
        furnishing(x,18,z,'raw_iron_block')
    # The west cut is a worked face, with an excavated channel and two step
    # exits. Timber spans its narrow width; the fractured southern support
    # is overtaken by the same tissue seen advancing into the lower gallery.
    def art(p,before,after,props=None):
        assert p not in old and p in new and new[p][1] is None,(variant,p)
        actual=new[p][0][b'Name'][1].decode().split(':',1)[1]
        assert actual==before,(variant,p,actual,before)
        assert not any(all(abs(a-b)<=2 for a,b in zip(p,q)) for q in reserved),(variant,p)
        put(p,after,props)
    def expect(p,name):
        assert p not in old and p in new and new[p][0][b'Name'][1].decode().split(':',1)[1]==name,(variant,p,name)
    for x,z in product(range(10,14),range(54,59)):
        expect((x,24,z),'tuff')
        for y in (26,27,28):expect((x,y,z),'air')
        if (x,z) in ((11,54),(12,58)):
            art((x,25,z),'cobbled_deepslate','deepslate_brick_stairs',
                {'facing':'north' if z==54 else 'south','half':'bottom','shape':'straight','waterlogged':'false'})
        else:
            art((x,25,z),'cobbled_deepslate','air')
    for x,z in ((9,54),(14,54),(9,58),(14,58)):
        expect((x,25,z),'cobbled_deepslate')
        for y in range(26,30):
            art((x,y,z),'air','stripped_spruce_log',{'axis':'y'})
    for x in range(10,14):
        art((x,29,54),'air','stripped_spruce_log',{'axis':'x'})
    for x in (10,11):
        art((x,29,58),'air','stripped_spruce_log',{'axis':'x'})
    for x in (12,13):
        art((x,29,58),'air','riftstrata:corruption_rock')
    art((13,28,58),'air','crying_obsidian')
    # The retained transverse low lintel introduces the old timber work.
    # The fracture then widens sideways while the typed organic roof remains.
    for z in range(82,85):
        art((28,21,z),'deepslate','stripped_spruce_log',{'axis':'z'})
    for x,z in ((29,83),(30,82),(30,83),(31,82),(31,83),(31,84),(32,82),(32,83),(32,84)):
        art((x,21,z),'deepslate','air')
        for y in range(22, {29:25,30:26,31:26,32:27}[x]):expect((x,y,z),'air')
        expect((x,{29:25,30:26,31:26,32:27}[x],z),'polished_blackstone')
    for p in ((31,25,82),(31,24,82),(31,23,82),(32,24,82),(32,23,82),(32,22,82),(32,23,83)):
        art(p,'air','riftstrata:corruption_rock')
    art((32,22,83),'air','crying_obsidian')
    # Approach the nursery along the old three-wide ledge: retain the first
    # lintels, then widen the ceiling split before the chamber is visible.
    for z,xs in ((94,(60,)),(95,(60,61)),(96,(59,60,61)),(97,(59,60)),(98,(59,60,61)),(99,(59,60,61)),(100,(59,60,61))):
        for x in xs:art((x,21,z),'deepslate','air')
    # The nursery's suspended sac grows from two actual existing roof cells;
    # its angular mass leaves the floor, side rings and both actors free.
    expect((60,29,105),'blackstone')
    expect((58,28,106),'blackstone')
    for y in range(26,29):art((60,y,105),'air','riftstrata:corruption_rock')
    for y in (26,27):art((58,y,106),'air','riftstrata:corruption_rock')
    for p in ((59,26,105),(59,26,106),(61,26,105),(62,26,105),(58,25,106),(59,25,106),
              (58,25,105),(59,25,105),(60,25,105),(61,25,105),(62,25,105),(63,25,105),
              (60,25,104),(61,25,104),(60,25,106),(61,25,106),
              (59,24,105),(60,24,105),(61,24,105),(62,24,105),(60,24,104),(60,24,106),
              (60,23,105),(61,23,105),(61,22,105)):
        art(p,'air','riftstrata:corruption_rock')
    for p in ((58,24,105),(62,23,105),(60,23,104),(61,21,105)):
        art(p,'air','crying_obsidian')

    # Close only the untyped flanks of the low western adit, preserving the
    # perpendicular descent and the existing niche lantern.
    boundary=((20,81),(21,81),(22,81),(20,85),(22,85),
              *(((23,85),(24,85)) if variant==0 else ((23,81),(24,81))))
    for x,z in boundary:
        for y in range(17,22):
            p=(x,y,z);assert p not in old and p not in new,(variant,p)
            put(p,'deepslate_bricks' if y in (17,21) else 'cracked_deepslate_bricks')
    expect((21,17,85),'polished_deepslate')
    expect((21,18,85),'soul_lantern')
    for y in (19,20,21):
        p=(21,y,85);assert p not in old and p not in new,(variant,p)
        put(p,'deepslate_bricks')
    for y in (17,18,19):
        p=(21,y,86);assert p not in old and p not in new,(variant,p)
        put(p,'deepslate_bricks')
    # Remove the remaining artificial inner ceiling across the whole reveal,
    # retaining the x28 original timber lintel and the exact exterior dome.
    for x,z in ((29,82),(29,84),(30,84),(33,82),(33,83),(33,84),(34,82),(34,83),(34,84),
                (33,85),(34,85),(35,85),(33,86),(34,86),(35,86),(33,87),(34,87),(35,87)):
        outer=next((y for y in range(22,30) if (x,y,z) in new and
                    new[(x,y,z)][0][b'Name'][1]!=b'minecraft:air'),None)
        assert outer and outer>=24,(variant,x,z,outer)
        expect((x,outer,z),'polished_blackstone')
        art((x,21,z),'deepslate','air')
    # The old side-bearing shafts are split by tissue, still rooted in the
    # original rock. The gallery opens between them to the lower cache turn.
    for x,z in ((29,80),(29,86)):
        expect((x,17,z),'corruption_rock');expect((x,24,z),'polished_blackstone')
        for y in range(18,22):art((x,y,z),'air','stripped_spruce_log',{'axis':'y'})
        art((x,22,z),'air','crying_obsidian')
        art((x,23,z),'air','riftstrata:corruption_rock')
    for x,z in ((29,81),(29,85)):
        expect((x,25,z),'polished_blackstone')
        art((x,23,z),'air','riftstrata:corruption_rock')
        art((x,24,z),'air','riftstrata:corruption_rock')
    # Clear an aperture through the right-angle ring roof, not its floor or
    # side routes. The nursery's suspended sac is now visible while crossing.
    for x,z in product(range(59,62),range(101,104)):
        expect((x,29,z),'blackstone')
        for y in range(22,29):expect((x,y,z),'air')
        art((x,21,z),'deepslate','air')
    # The sac's lower chamber has an asymmetric pair of playable forms:
    # a sunken side channel left, a raised rocky inspection shelf right.
    for x,z in product(range(54,57),range(106,111)):
        expect((x,16,z),'tuff')
        for y in (18,19,20):expect((x,y,z),'air')
        if (x,z) in ((55,106),(55,110)):
            art((x,17,z),'corruption_rock','deepslate_brick_stairs',
                {'facing':'north' if z==106 else 'south','half':'bottom','shape':'straight','waterlogged':'false'})
        else:art((x,17,z),'corruption_rock','air')
    for x,z in ((64,106),(65,106),(64,107),(65,107),(66,107),(64,108),(65,108),(66,108),
                (65,109),(66,109),(65,110),(66,110)):
        expect((x,17,z),'corruption_rock')
        for y in (19,20,21):expect((x,y,z),'air')
        if (x,z) in ((65,106),(65,110)):
            art((x,18,z),'air','deepslate_brick_stairs',
                {'facing':'south' if z==106 else 'north','half':'bottom','shape':'straight','waterlogged':'false'})
        else:art((x,18,z),'air','riftstrata:corruption_rock')


    # The lower return is a T-junction, not a walk into untyped terrain.
    # Keep the original three-wide lane, all lantern niches and both turns.
    def blank_wall(p,name):
        assert p not in old and p not in new,(variant,p)
        assert not any(all(abs(a-b)<=2 for a,b in zip(p,q))for q in reserved),(variant,p)
        put(p,name)
    for z in range(73,103):
        for y in range(17,22):
            p=(16,y,z)
            if z in (74,81,88,95,102) and y in (17,18):
                expect(p,'polished_deepslate' if y==17 else 'soul_lantern')
            else: blank_wall(p,'deepslate_bricks' if y in (17,21) else 'cracked_deepslate_bricks')
        if z in (74,81,88,95,102):blank_wall((15,18,z),'deepslate_bricks')
    for z in range(73,101):
        if z in (82,83,84):continue
        for y in range(17,22):
            p=(20,y,z)
            if z in (81,85):expect(p,'deepslate_bricks' if y in (17,21)else 'cracked_deepslate_bricks')
            else:blank_wall(p,'deepslate_bricks' if y in (17,21)else 'cracked_deepslate_bricks')
    # Continue the closed western return at the southern 90-degree turn.
    for y in range(17,22):blank_wall((17,y,103),'deepslate_bricks')
    for x in range(18,(46,45)[variant]):
        for y in range(17,22):
            p=(x,y,104)
            if x in (21,28,35,42) and y in (17,18):expect(p,'polished_deepslate' if y==17 else 'soul_lantern')
            else:blank_wall(p,'deepslate_bricks')
        if x in (21,28,35,42):blank_wall((x,18,105),'deepslate_bricks')
    for x in range(21,46):
        for y in range(17,22):blank_wall((x,y,100),'deepslate_bricks')
    # Expose the mine's two-step exits: dog-leg the obscuring post one tile
    # back, connected by a high elbow, without changing the cut or floor.
    expect((14,25,59),'cobbled_deepslate')
    for y in (26,27):art((14,y,58),'stripped_spruce_log','air')
    for y in (28,29):art((14,y,58),'stripped_spruce_log','stripped_spruce_log',{'axis':'z'})
    for y in range(26,30):art((14,y,59),'air','stripped_spruce_log',{'axis':'y'})
    # Operational mine lamps mark the actual excavation and return.
    for p in ((16,26,60),(28,18,85),(16,18,81)):
        art(p,'soul_lantern','lantern',{'hanging':'false','waterlogged':'false'})
    for p in ((11,28,54),(29,22,81)):
        art(p,'air','lantern',{'hanging':'true','waterlogged':'false'})
    # One asymmetric split opens the nursery ceiling towards the sunken
    # channel; the upper blackstone envelope remains exactly as before.
    for x,z in ((58,101),(58,102),(58,103),(57,102),(57,103)):
        expect((x,29,z),'blackstone')
        for y in range(22,29):expect((x,y,z),'air')
        art((x,21,z),'deepslate','air')
    for x,y,z in ((58,28,102),(58,27,102),(57,28,103),(57,27,103),(57,26,103)):
        art((x,y,z),'air','riftstrata:corruption_rock')
    art((57,25,103),'air','crying_obsidian')
    # The two visible white faces broke the tissue silhouette in actual
    # first-person views. Recess the same two lights in the upper root.
    # Front/rear tissue baffles leave lateral air paths for indirect spill.
    for x,z in product((60,61),(104,106)):
        art((x,27,z),'air','riftstrata:corruption_rock')
    art((60,27,105),'corruption_rock','pearlescent_froglight',{'axis':'y'})
    art((61,27,105),'air','pearlescent_froglight',{'axis':'y'})
    # A second visible working lamp marks the actual gallery turn beyond
    # the near lintel; its former focal barrel and return lane remain clear.
    expect((36,23,88),'polished_blackstone')
    art((36,22,88),'air','lantern',{'hanging':'true','waterlogged':'false'})
    # Distinguish channel and shelf at their usable edge, not the centerline.
    art((53,18,108),'air','lantern',{'hanging':'false','waterlogged':'false'})
    art((66,19,108),'air','soul_lantern',{'hanging':'false','waterlogged':'false'})

    # Preserve functional loot and rewards, off the main route where the
    # player can stand and open. Native vanilla barrel NBT with real table.
    for name,p in LOOT.items():
        loot=(10,{b'id':(8,b'minecraft:barrel'),b'LootTable':(8,('riftstrata:chests/production/corruption/'+name).encode())})
        put(p,'barrel',{'facing':'up','open':'false'},loot)
    # Close the previously untyped south side of the lower east ring. The
    # adjacent complete authored passage identifies the exact missing wall;
    # retain every existing block/air row, cache and resident.
    start=(76,74)[variant]
    for x in range(start,102):
        for y in range(17,22):
            near=(x,y,103);p=(x,y,104)
            expected='cobbled_deepslate' if y==17 else 'deepslate' if y==21 else 'air'
            assert near in new and new[near]==(state(expected,{}),None),(variant,near)
            assert p not in old and p not in new,(variant,p)
            put(p,'deepslate_bricks')
    # The three exterior throats end before the actual junctions/entrances.
    # Preserve all prior typed cells, including existing open chambers.
    entries=([(60,z,1,0)for z in range(3,40)]+
             [(x,42,0,1)for x in range(3,34)]+
             [(x,42,0,1)for x in range(87,118)])
    def existing(p):
        if p in new:return new[p][0][b'Name'][1].decode()
        if p in old:return pal[int_value(old[p][b'state'][1])][b'Name'][1].decode()
        return None
    def fresh(p,n):
        assert p not in old and p not in new,p
        put(p,n)
    for x,z,dx,dz in entries:
        for sign in (-1,1):
            u,v=x+sign*2*dx,z+sign*2*dz
            profile=[existing((u,y,v))for y in range(32,38)]
            lamp=[None,'minecraft:polished_deepslate','minecraft:soul_lantern',None,None,None]
            if profile not in ([None]*6,lamp):continue
            # A complete wall ties laterally into both the floor base and roof.
            for y,expect_name in ((32,'minecraft:tuff'),(33,'minecraft:cobbled_deepslate'),(37,'minecraft:deepslate')):
                assert existing((x+sign*dx,y,z+sign*dz))==expect_name,(x,z,y)
            distance=z if dx else x if x<36 else 120-x
            for y in range(32,38):
                if existing((u,y,v)) is not None:continue
                material=('tuff' if y==32 else 'deepslate_bricks' if y in (33,37) else
                          'riftstrata:corruption_rock' if distance>=23 and y in (35,36) and distance%7 in (2,3,4) else
                          'cracked_deepslate_bricks' if y==35 and distance%9==5 else 'deepslate_bricks')
                fresh((u,y,v),material)
            if profile==lamp:
                # Keep the original flame visible inside a supported side bay;
                # guard its own outer face without replacing the lamp or aisle.
                U,V=x+sign*3*dx,z+sign*3*dz
                for y in range(32,38):fresh((U,y,V),'tuff' if y==32 else 'deepslate_bricks')
    rows.extend(row for p,row in old.items()if p not in replaced)
    for p,(b,be) in sorted(new.items(),key=lambda row:(row[0][1],row[0][0],row[0][2])):
        if b not in pal:pal.append(b)
        row={b'pos':rawpos(p),b'state':(3,struct.pack('>i',pal.index(b)))}
        if be:row[b'nbt']=be
        rows.append(row)
    doc[b'size']=rawpos(SIZE)
    doc[b'entities']=(9,(10,[actor(m,p)for m,p in BIRTHS]))
    return gzip.compress(write_nbt(head,doc),9,mtime=0),replaced
def validate(raw,old,replaced):
    size,s,kinds,be,entities=decoded(raw);o,os,ok,ob,oe=decoded(old);assert size==SIZE
    for p,b in os.items():
        q=tuple(a+c for a,c in zip(p,OFFSET))
        if q in replaced:assert ok[p] in ('air','cave_air')
        else:assert s[q]==b,(p,q)
    assert all(be[tuple(a+c for a,c in zip(p,OFFSET))]==v for p,v in ob.items())
    assert len(entities[1][1])==len(BIRTHS)
    full={'tuff','cobbled_deepslate','deepslate_bricks','polished_deepslate','deepslate_tiles','blackstone','corruption_rock','riftstrata:corruption_rock','deepslate_brick_stairs','deepslate'}
    def free(p):return kinds.get(p)in ('air','cave_air','ladder')
    def stand(p):
        x,y,z=p
        return 0<=x<121 and 0<=z<121 and 1<=y<44 and free(p) and free((x,y+1,z)) and kinds.get((x,y-1,z))in full
    start=(60,34,0);assert stand(start);seen={start};todo=deque(seen)
    while todo:
        x,y,z=todo.popleft()
        for dx,dz in DIR:
            for dy in (0,1,-1):
                p=x+dx,y+dy,z+dz
                if p not in seen and stand(p):seen.add(p);todo.append(p)
    for p in [(0,34,42),(120,34,42),(18,26,64),(101,26,55),(60,18,102)]:
        assert p in seen,p
    for key,(x,y,z)in LOOT.items():
        assert kinds.get((x,y,z))=='barrel'
        assert any((x+dx,y,z+dz)in seen for dx,dz in DIR),(key,(x,y,z))
    for name,p in BIRTHS:
        assert free(p) and free((p[0],p[1]+1,p[2])),(name,p)
    solid=[p for p,k in kinds.items() if k not in ('air','cave_air')]
    dims=[max(p[i]for p in solid)-min(p[i]for p in solid)+1 for i in range(3)]
    assert dims[0]>=100 and dims[2]>=100 and len(seen)>1200 and {18,26,34}.issubset({p[1]for p in seen})
    return {'size':list(size),'occupiedExtent':dims,'originalRows':len(os),'originalNonAirPreserved':sum(k not in ('air','cave_air')for k in ok.values()),'exactApprovedPadAirOverlays':len(replaced),'typedRows':len(kinds),'reachableFeet':len(seen),'originalCaches':len(ob),'newCaches':len(LOOT),'authoredResidents':len(BIRTHS)}
def pool(items):
    return {'type':'minecraft:chest','pools':[{'rolls':1,'entries':[{'type':'minecraft:item','name':name,**({'functions':[{'function':'minecraft:set_count','count':count}]}if count>1 else {})}]}for name,count in items]}
TABLES={'refuge':pool([('minecraft:torch',10),('minecraft:bread',4),('riftstrata:holy_salt_bottle',1)]),
 'mineshaft':pool([('minecraft:iron_ingot',4),('riftstrata:rusted_iron_parts',3),('minecraft:coal',5)]),
 'archive':pool([('minecraft:amethyst_shard',5),('minecraft:book',2),('riftstrata:mana_crystal',1)]),
 'nursery':pool([('riftstrata:life_crystal',1),('riftstrata:silverlight_arrow',6),('minecraft:gold_ingot',3)]),
 'abandoned_works':pool([('minecraft:iron_ingot',3),('riftstrata:scrap_copper_parts',3)]),
 'old_ward':pool([('minecraft:golden_apple',1),('riftstrata:holy_salt_bottle',2)]),
 'root_gallery':pool([('minecraft:amethyst_shard',5),('minecraft:torch',6)]),
 'cistern':pool([('riftstrata:mana_crystal',1),('minecraft:bread',3)])}
def archive_route_note():
    # One finite original archive record; regular vanilla book reading and
    # existing explicit field-route sensing own all later player interaction.
    pages=[
        json.dumps({'translate':'riftstrata.wayfinding.field.purple_archive_record','extra':[{'text':'\n\n'},{'translate':'riftstrata.wayfinding.clue.living_stone'}]},ensure_ascii=False,separators=(',',':')),
        json.dumps({'translate':'riftstrata.wayfinding.field.tip'},ensure_ascii=False,separators=(',',':')),
    ]
    tag='{title:'+json.dumps('Wayfinding / 寻路',ensure_ascii=False)+',author:"Riftstrata",resolved:1b,pages:['+','.join(json.dumps(page,ensure_ascii=False) for page in pages)+'],RiftstrataFieldClue:{v:1,target:"riftstrata:crimson_nest"}}'
    return {'rolls':1,'entries':[{'type':'minecraft:item','name':'minecraft:written_book','functions':[{'function':'minecraft:set_nbt','tag':tag}]}]}
TABLES['archive']['pools'].append(archive_route_note())
def main():
    a=argparse.ArgumentParser();a.add_argument('--write',action='store_true');args=a.parse_args()
    outputs={};reports=[]
    for i in range(2):
        old=(BASE/f'rift_{i}.nbt').read_bytes();raw,over=template(old,i);rep=validate(raw,old,over)
        name=f'rift_complex_{i}.nbt';rep.update({'asset':name,'sourceSHA256':hashlib.sha256(old).hexdigest(),'assetSHA256':hashlib.sha256(raw).hexdigest()})
        reports.append(rep);outputs[BASE/name]=raw
    for name,value in TABLES.items():outputs[D/'loot_tables/chests/production/corruption'/f'{name}.json']=(json.dumps(value,indent=2)+'\n').encode()
    outputs[R/'docs/world/reshape/corruption-complex-source.json']=(json.dumps({'status':'source only; no native generation, art client or survival verification','variants':reports},indent=2)+'\n').encode()
    for path,raw in outputs.items():
        if args.write:path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(raw)
        else:assert path.read_bytes()==raw,path
    print(json.dumps(reports,ensure_ascii=False,indent=2))
if __name__=='__main__':main()
