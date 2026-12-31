#!/usr/bin/env python3
"""Check the actual sanctum against its sealed, pre-relief source.

The two propagation passes bracket stair opacity for a static block-light
proxy; neither implements MC skylight, entity AI, saved-world or visual QA.
"""
import gzip
import hashlib
import json
import sys
from collections import deque
from unittest.mock import patch

import generate_realm_royal_court as court

sys.path.insert(0, str(court.R / 'tools/world'))
from check_abyss import nbt_lite

if not __debug__:
    raise SystemExit('Run these checks without python -O.')

ORIGINAL = '4172d6a526b27543a3f85b7967fc3e3217f745d7994058037b6fa7ba251ad959'
AIR = {'air', 'candle', 'chain', 'lantern'}


def decode(raw):
    data = nbt_lite(raw)
    assert data['size'] == [54, 25, 47]
    palette = [(s['Name'].removeprefix('minecraft:'), s.get('Properties', {}))
               for s in data['palette']]
    rows = {}
    for r in data['blocks']:
        p = tuple(v + d for v, d in zip(r['pos'], (-18, 14, 45)))
        assert p not in rows
        rows[p] = (*palette[r['state']], r.get('nbt'))
    assert len(rows) == 53593
    return rows, data['entities']


def standing(rows, height):
    # Include barrel tops, all old stair cells and any potential new ledge.
    return {(x, y, z) for (x, y, z), n in rows.items()
            if n == 'air' and rows.get((x, y-1, z), 'air') not in AIR
            and all(rows.get((x, y+j, z)) == 'air' for j in range(1, height))}


def sources(rows):
    lights = {p: 15 for p, (n, _, _) in rows.items()
              if n in ('lantern', 'ochre_froglight')}
    for p, (n, props, _) in rows.items():
        if n == 'candle':
            assert props['lit'] == 'true' and props['waterlogged'] == 'false'
            lights[p] = 3 * int(props['candles'])
    return lights


def light(rows, lights, clear):
    levels = dict(lights)
    queue = deque(lights)
    while queue:
        x, y, z = queue.popleft()
        value = levels[x, y, z] - 1
        if value > 0:
            for p in ((x+1,y,z), (x-1,y,z), (x,y+1,z), (x,y-1,z), (x,y,z+1), (x,y,z-1)):
                if rows.get(p) in clear and value > levels.get(p, 0):
                    levels[p] = value
                    queue.append(p)
    return levels


def fixtures(rows):
    # Check actual vertical support, not just an emissive palette entry.
    for (x, y, z), (n, props, tag) in rows.items():
        if n == 'candle':
            assert rows[x, y-1, z][0] in ('chiseled_stone_bricks', 'cut_sandstone')
            assert props['candles'] == ('1' if z == 57 else '2')
        if n == 'lantern' and y > 17:
            assert props == {'hanging': 'true', 'waterlogged': 'false'}
            h = y + 1
            while rows[x, h, z][0] == 'chain':
                assert rows[x, h, z][1] == {'axis': 'y', 'waterlogged': 'false'}
                h += 1
            assert h > y + 1 and rows[x, h, z][0] in ('calcite', 'polished_blackstone_bricks')
    for x in (7, 17):
        assert rows[x, 25, 88][0] == 'quartz_pillar'
    for x, backing in ((-17, -18), (34, 35)):
        for z in range(67, 74):
            y = next(j for j in range(21, 31) if rows[x, j, z][0] != 'air')
            assert rows[x, y, z][0] in ('cut_sandstone', 'chiseled_stone_bricks')
            assert rows[backing, y, z][0] in ('chiseled_polished_blackstone', 'polished_blackstone_bricks')
            for j in range(y, 31):
                if x == -17 and z in (68, 72) and j in (23, 24):
                    assert rows[x, j, z][0] == ('candle' if j == 23 else 'air')
                    assert rows[backing, j, z][0] in ('polished_blackstone_bricks', 'chiseled_polished_blackstone')
                else:
                    assert rows[x, j, z][0] not in AIR


def mixed_clips(old, now, changed):
    # WAYSTATION_COURT starts on the chunk's minimum X/Z. A new clip must
    # work even when *all* its neighbors were generated before this change.
    # Check masonry alone: a chain, candle or lantern cannot brace a wall.
    stone = {p for p in changed if old[p] == 'air' and now[p] not in AIR}
    for turn in range(4):
        def tile(p):
            x, _, z = p
            a, b = ((x,z), (-z,x), (-x,-z), (z,-x))[turn]
            return a // 16, b // 16

        unseen = set(stone)
        while unseen:
            start = unseen.pop()
            clip = tile(start)
            stack = [start]
            rooted = False
            while stack:
                x, y, z = stack.pop()
                for p in ((x+1,y,z), (x-1,y,z), (x,y+1,z), (x,y-1,z), (x,y,z+1), (x,y,z-1)):
                    if tile(p) != clip:
                        continue
                    if p in unseen:
                        unseen.remove(p)
                        stack.append(p)
                    elif old.get(p) in ('calcite', 'chiseled_polished_blackstone', 'cut_sandstone',
                                        'deepslate_bricks', 'polished_blackstone_bricks', 'quartz_pillar',
                                        'stone_bricks') and now[p] not in AIR:
                        rooted = True
            assert rooted, ('unbacked new clip', turn, clip, start)


def check(before, after):
    assert before.keys() == after.keys()
    old = {p: r[0] for p, r in before.items()}
    now = {p: r[0] for p, r in after.items()}
    changed = {p for p in old if before[p] != after[p]}
    edges = {(x, 25-i, 54+i) for x in (10, 14) for i in range(8)}
    inlays = {(x, 33, 84) for x in (8, 16)}
    assert {p for p in changed if old[p] != 'air'} == edges | inlays
    for p in edges:
        assert (old[p], now[p]) == ('stone_bricks', 'cut_sandstone')
    for p in inlays:
        assert old[p] == 'calcite' and after[p] == ('ochre_froglight', {'axis': 'y'}, None)
    for p in changed:
        x, y, z = p
        assert before[p][2] == after[p][2] is None
        if p not in edges:
            assert y >= 21 and -18 < x < 35 and 45 < z < 91 and now[p] != 'air', p
    mixed_clips(old, now, changed)
    fixtures(after)
    for h in range(1, 5):
        assert standing(old, h) == standing(now, h), h
    feet = standing(old, 2)
    original, current = sources(before), sources(after)
    added = {p: v for p, v in current.items() if p not in original}
    assert len(original) == 12 and len(added) == 13 and all(current[p] == original[p] for p in original)
    for clear in (AIR, AIR | {'stone_brick_stairs'}):
        a, b = light(old, original, clear), light(now, current, clear)
        for p in feet:
            assert a.get(p, 0) == b.get(p, 0), p
            x, y, z = p
            # No new light beats the old floor even if nothing blocks it.
            assert all(v-abs(i-x)-abs(j-y)-abs(k-z) <= a.get(p, 0)
                       for (i, j, k), v in added.items()), p
        # The old east lamp already reaches the middle of that door.
        # Preserve it. Opposite the lamp the dark haunch must now read.
        mid = (33, 22, 70)
        assert now[mid] == 'air' and a[mid] == b[mid] == 5
        assert [b[-16, 22, z] for z in range(67, 74)] == [3, 4, 3, 2, 3, 4, 3]
        assert [b[33, 24, z] for z in range(67, 74)] == [5, 4, 3, 3, 4, 5, 6]
        for p in ((12,31,86), (8,32,84), (16,32,84), (-16,22,70), (33,24,68),
                  (9,23,56), (15,23,56), (12,31,64)):
            assert now[p] == 'air' and b.get(p, 0) > a.get(p, 0), p
    return {'rows': len(now), 'changed': len(changed), 'twoHigh': len(feet),
            'addedLights': len(added), 'standingLightDifferences': 0}


if __name__ == '__main__':
    with patch.object(court, 'sanctum_relief', lambda m: None):
        reference = gzip.decompress(court.sanctum().encode()[0])
    assert hashlib.sha256(reference).hexdigest() == ORIGINAL
    before, previous = decode(reference)
    after, entities = decode(gzip.decompress((court.OUT / 'southern_crowned_sanctum.nbt').read_bytes()))
    assert entities == previous
    print(json.dumps(check(before, after)))
