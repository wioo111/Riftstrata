"""Authored construction layers for the two naturally generated prison annexes.

Only existing extended-template coordinates are touched. The compact saved-piece
templates, entrance, complete exterior shell, lower standing space, gallery,
all actor/loot NBT and template dimensions remain unchanged. Actual visual and
natural-play review is separate from these geometry checks.
"""
MASONRY={'deepslate_bricks','deepslate_tiles','cracked_deepslate_bricks','chiseled_deepslate'}
SOLID_ART={'stone_bricks','cracked_stone_bricks','mossy_stone_bricks','polished_andesite','tuff','polished_deepslate','spruce_planks','stripped_spruce_log','bookshelf','lantern','air'}
# A dark low retaining plinth supports lighter old court ashlar at eye height.
# Each cross rib has stepped shoulders, crown and an intact bearing wall;
# the three cross-sections distinguish the main inspection hall, rear holding
# hall and annex hearing room from the low office and washing/service wing.
RIBS=(
    ('inspection_hall',9,0,18),
    ('holding_hall',19,0,18),
    ('hearing_room',12,19,24),
)

def architecture_edits(k):
    edits={}
    def put(p,n,reason,allowed=MASONRY):
        old=k.get(p)
        if old not in allowed:return
        assert p not in edits and n!=old,(p,n,old)
        edits[p]=(n,reason)
    # The cut-stone courses sit above a deepslate retaining base. Keep all
    # authored openings, steps, bars, torch mounts, shelf/cauldron and roof.
    for x,y,z in sorted(k):
        if y not in (3,4,5,6) or k[x,y,z]!='deepslate_bricks':continue
        # Only wall faces visible from the inhabited room (not buried volumes).
        if not any(k.get((x+dx,y,z+dz))=='air' for dx,dz in ((1,0),(-1,0),(0,1),(0,-1))):continue
        # The initial landing's 3-wide native aperture and all stairs stay exact.
        if z<=7 and (abs(x-9)<=1 or abs(x-14)<=1):continue
        # Old holding block exposes dark retaining masonry between
        # light dressed structural courses; newer hearing/evidence wing
        # has heavier ashlar, while the wash room retains rough tuff repair.
        if y==6:n='polished_andesite'
        elif x>=23 and z>=18:n='tuff' if y in (3,4) else 'stone_bricks'
        elif z>=12 and x<=18 and y==3 and x not in (0,18,7,12,17):continue
        elif z>=12 and x<=18 and y==4 and (x in (0,18) or z==22):n='tuff'
        else:n='stone_bricks'
        put((x,y,z),n,'bearing_cornice' if y==6 else 'court_ashlar')
    # Existing inner partition at z10 frames both the locked door and side
    # bypass; lighter dressed stone on jambs and lintel makes the difference
    # visible from the entry without a sign or new interaction.
    for cx in (4,9):
        for x,y in ((cx-1,1),(cx+1,1),(cx-1,2),(cx+1,2),(cx-1,3),(cx+1,3),(cx,3),(cx,4)):
            p=(x,y,10)
            if k.get(p) in MASONRY:
                edits[p]=('polished_andesite','door_frame')
    # Water collection has a physical source: the service cauldron wing and
    # damp lower holding wall, rather than random cracks scattered everywhere.
    for x,y,z in sorted(k):
        if y not in (1,2) or k[x,y,z] not in MASONRY:continue
        wet_service=(x>=23 and z>=18 and z<=21)
        old_drain=(x in (0,7) and 17<=z<=21)
        if (wet_service or old_drain) and any(k.get((x+dx,y,z+dz))=='air' for dx,dz in ((1,0),(-1,0),(0,1),(0,-1))):
            edits[x,y,z]=('mossy_stone_bricks' if y==1 else 'cracked_stone_bricks','damp_wall_base')
    # Worn passage runner: one actual floor only, not every room. Door and
    # step markers, annexe foundation and raised gallery remain exact.
    # The central route moves from inspection aisle toward the side bypass
    # and then into the lower holding block. Stone at the feet also helps
    # distinguish this route when the upper room is in shadow.
    track={(x,0,z) for x,z in (
        *((x,9) for x in range(4,15)),
        *((4,z) for z in range(10,16)),
        *((x,15) for x in range(4,11)),
    )}
    for p in track:
        if k.get((p[0],1,p[2]))!='air' or k.get((p[0],2,p[2]))!='air':continue
        put(p,'polished_deepslate','worn_inspection_route',{'deepslate_tiles'})
    # Real three-dimensional soffit ribs: no new floor/foot collision, and
    # at least four blocks of head space off the original floor. The raised
    # gallery/deck and native entrance ramp are specifically excluded.
    for reason,z,lo,hi in RIBS:
        roof=[(x,6,z) for x in range(lo+1,hi+1)]
        # Entire ribs are authored only if every target is existing air and
        # its actual roof cell is solid. No omitted segments or inferred air.
        for p in roof:
            if p[0]==hi and k.get(p)!='air':continue
            assert k.get(p)=='air' and k.get((p[0],7,z)) in MASONRY,(reason,p,k.get(p))
            assert p not in edits
            edits[p]=('stone_bricks',reason+'_crown')
        for x in (lo+1,lo+2,hi-2,hi-1):
            p=(x,5,z)
            assert k.get(p)=='air' and k.get((x,6,z))=='air',(reason,p,k.get(p))
            # No deck at local Y3/4 or stair below shoulder.
            assert all(k.get((x,y,z)) in ('air','wall_torch') for y in (3,4)),(reason,p)
            edits[p]=('polished_andesite',reason+'_shoulder')
        if reason=='hearing_room':
            p=(hi,5,z)
            assert k.get(p)=='air' and k.get((hi,4,z))=='deepslate_bricks'
            edits[p]=('stone_bricks',reason+'_partition_bearing')
    # The old transverse locked gate and unlocked side bypass acquire
    # actual projecting one-block-deep arch collars on BOTH sides.
    # Jamb shoulders are above player height; centre stays three-high.
    # They join the old bearing wall and continuous roof, no floating trim.
    for cx in (4,9):
        for z in (9,11):
            for x in (cx-1,cx,cx+1):
                for y in range(3 if x!=cx else 4,7):
                    p=(x,y,z)
                    assert k.get(p)=='air',(p,k.get(p))
                    if p in edits:
                        assert edits[p][1].startswith('inspection_hall_')
                        continue # the existing roof rib joins this collar
                    edits[p]=('polished_andesite' if x!=cx and y==3 else 'stone_bricks','projected_gate_arch')
    # Barred holding cells retain every original iron bar, doorway and
    # chain; their independent overhead stone frame separates each narrow
    # cell entrance visually from the broad inspection hall. Raised guard
    # deck starts at z14; the frame stands ONLY on the lower z12 partition.
    for x in range(12,18):
        for y in ((6,) if x in (12,17) else (4,5,6)):
            p=(x,y,12)
            assert k.get(p)=='air' and p not in edits,(p,k.get(p))
            edits[p]=('stone_bricks' if x!=14 else 'polished_andesite','cell_head_arch')
    # Two single-height wall niches use the proven DOUBLE masonry at x18/19
    # between holding block and annex, never the retained exterior shell.
    # A full dressed shelf supports a real vanilla lantern; its neighbouring
    # open niche contains a chipped lintel and visible backing. The opposite
    # evidence-office niche is a recessed record shelf, actual bookshelf
    # flanking a pocket, not a decorative sticker applied to a smooth wall.
    for z,detail in ((13,'lantern'),(14,'air')):
        p=(18,3,z);shelf=(18,2,z);back=(19,3,z)
        assert k.get(p)==k.get(shelf)==k.get(back)=='deepslate_bricks'
        edits[shelf]=('polished_andesite','holding_recess_shelf')
        edits[p]=(detail,'holding_recess_lamp_or_void')
        edits[back]=('cracked_stone_bricks' if detail=='air' else 'stone_bricks','holding_recess_back')
        assert k.get((18,4,z))=='deepslate_bricks'
    for z,detail in ((4,'air'),(5,'bookshelf')):
        p=(19,2,z);back=(18,2,z);shelf=(19,1,z)
        assert k.get(p)==k.get(back)==k.get(shelf)=='deepslate_bricks'
        edits[shelf]=('polished_andesite','evidence_recess_shelf')
        edits[p]=(detail,'evidence_recess_record_or_void')
        edits[back]=('stone_bricks','evidence_recess_back')
        assert k.get((19,3,z))=='deepslate_bricks'
    # The wash/service wing differs materially and spatially: a crude
    # wooden ceiling brace was fitted over the surviving cauldrons after
    # the old masonry damped. It spans between two intact stone walls,
    # with standing and jump space preserved over the ordinary floor.
    for x in range(24,32):
        p=(x,6,19)
        assert k.get(p)=='air' and p not in edits
        edits[p]=('spruce_planks','service_repair_beam')
    for x in (24,25,30,31):
        p=(x,5,19)
        assert k.get(p)=='air' and p not in edits
        edits[p]=('stripped_spruce_log','service_repair_brace')
    assert all(n in SOLID_ART for n,_ in edits.values())
    return edits
