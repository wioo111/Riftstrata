#!/usr/bin/env python3
"""Offline detached-bank candidate regression: no game, native terrain or player claims."""
from pathlib import Path
from itertools import product
from check_badlands_adaptive_approach import geometry,rotate

root=Path(__file__).resolve().parents[1]
s=(root/'src/main/java/dev/riftstrata/world/badlands/BadlandsProductionTown.java').read_text()
reader=(root/'src/main/java/dev/riftstrata/world/wayfinding/BadlandsMapRoute.java').read_text()
guards=('private final Long2IntOpenHashMap dryExterior','Heightmap.Types.MOTION_BLOCKING_NO_LEAVES',
        'if(cached!=Integer.MIN_VALUE)return cached;','if(top>lo&&top+3<hi)',
        'BadlandsProductionPiece.stable(floor,p.atY(top))&&!floor.is(Blocks.MAGMA_BLOCK)',
        'BadlandsProductionPiece.stable(backing,p.atY(top-1))&&!backing.is(Blocks.MAGMA_BLOCK)',
        'col.getBlock(top+1).isAir()&&col.getBlock(top+2).isAir()&&col.getBlock(top+3).isAir()',
        'dryExterior.put(key,grade);return grade;','for(int d=1;d<=7;d++)',
        'd>1&&Math.abs((long)grade-previous)>1','if(d==1)first=grade;',
        'd==7&&grade!=previous','new BlockPos(x-1,0,z)','new BlockPos(x+1,0,z)',
        'return first;','int gateZ=positive?255:239;','int end=firstFloor-base;',
        'new Instance(c.chunkPos(),origin,r,VERSION,end,positive?3:4,x)',
        '8_000L+Math.abs((long)end-GROUND)+Math.abs(x-70)',
        '10_000L+Math.abs((long)fallback-GROUND)',
        'private enum ApproachStage { DIRECT, EXTERIOR_BANK, UNGUIDED }',
        'if(excluded.contains(r))continue;',
        'if(stage==ApproachStage.DIRECT){','}else if(stage==ApproachStage.EXTERIOR_BANK){',
        'var alternatives=candidates(c,terrain,stage,excludedRotations);',
        'if(alternatives.isEmpty())continue;',
        'if(survey==null)survey=confined==null?NativeStructureProtection.begin(c):NativeStructureProtection.begin(c,confined);',
        'if(result==Verdict.UNKNOWN)return new NativePlan(result,Optional.empty(),List.of(),q->Verdict.UNKNOWN);')
for token in guards:assert token in s,token
assert '&&dryExit(level,town.world(end),town.world(Direction.SOUTH))' in reader
assert 'getChunkNow(' in reader and 'getChunk(' not in reader
# Exact mathematical model of the newly scoped grade predicate.
def grade(cells):
    previous=None
    for d in range(1,8):
        center=cells.get((0,d))
        if center is None or (previous is not None and abs(center-previous)>1):return None
        if d>=6 and ((d==7 and center!=previous) or cells.get((-1,d))!=center or cells.get((1,d))!=center):return None
        previous=center
    return cells[(0,1)]
ok=bad=0
for changes in product((-1,0,1),repeat=6):
    vals=[30]
    for step in changes:vals.append(vals[-1]+step)
    cells={(0,d):y for d,y in enumerate(vals,1)}
    for d in (6,7):
        for dx in (-1,1):cells[dx,d]=vals[d-1]
    found=grade(cells)
    assert (found==30)==(changes[-1]==0)
    if found is None:bad+=1
    else:ok+=1
base={(0,d):30 for d in range(1,8)}|{(dx,d):30 for dx in (-1,1) for d in (6,7)}
negative=0
for at in base:
    for fault in (None,28,32):
        mutated=dict(base);mutated[at]=fault
        assert grade(mutated) is None,(at,fault)
        negative+=1
    if at[1]>=6:
        mutated=dict(base);mutated[at]=31
        assert grade(mutated) is None
        negative+=1
# Every allowed exterior column of all rotations/lane ranges is in legal
# neighbouring chunk but never among authored approach cells.
ownership=0
for turn in range(4):
    mode=3 if turn in (0,3) else 4
    endZ=255 if mode==3 else 239
    for x in range(66,78):
        for end in (-300,24,34,44,300):
            cells,nodes,gate=geometry(end,mode,x)
            assert gate==endZ and nodes[-1]==(x,end+1,gate,'walk')
            def chunk(a,z):return tuple((v-112)//16 for v in rotate(a,z,turn))
            outside={(x,endZ+d) for d in range(1,8)}|{(x+dx,endZ+d) for dx in (-1,1) for d in (6,7)}
            assert len(outside)==11 and all(max(map(abs,chunk(a,z)))==9 for a,z in outside)
            assert all(max(map(abs,chunk(a,z)))<=8 for a,y,z in cells)
            assert not any((a,z) in outside for a,y,z in cells)
            ownership+=1
# Historical direct and unguided preference: every valid serialized grade.
for end,x in product(range(-384,385),range(66,78)):
    d=abs(end-34);l=abs(x-70)
    assert d*16+l+128<8000+d+l<10000
# Three ordered lazy tiers. An unresolved or clear direct candidate exits before
# any new detached bank probe. Only absent/all-definite-conflict direct reaches bank.
def trial(stages):
    visited=[]
    for kind,options in enumerate(stages):
        visited.append(kind)
        for outcome in options:
            if outcome in ('CLEAR','UNKNOWN'):return outcome,visited
    return 'CONFLICT',visited
for direct in ([],['CONFLICT'],['CONFLICT','CONFLICT'],['CLEAR'],['UNKNOWN'],['CONFLICT','CLEAR'],['CONFLICT','UNKNOWN']):
    result,visited=trial([direct,['CLEAR'],['CLEAR']])
    if 'CLEAR' in direct or 'UNKNOWN' in direct:assert visited==[0]
    else:assert visited==[0,1] and result=='CLEAR'
assert trial([['CONFLICT'],['UNKNOWN'],['CLEAR']])==('UNKNOWN',[0,1])
assert trial([['CONFLICT'],['CONFLICT'],['CLEAR']])==('CLEAR',[0,1,2])
assert max(abs(end-34)*16+7+128 for end in range(-384,385))<8000
print(f'PASS detached bank source contract: {len(guards)} tokens; {ok} accepted/{bad} rejected relative-grade profiles; {negative} missing/step/turnaround negatives; {ownership} owned plans; 9 lazy-tier cases; source only, no native terrain proof.')
