"""Source-only R125b local shaft risk cues and actual historical shaft replay."""
import argparse,json
from pathlib import Path
from itertools import product
from locale_source import read_locales, apply_contextual_copy
from purple_wet125_inverse import PATCHES, verified_before_wet125
from check_wayfinding_marine_rail_sources import actual

ROOT=Path(__file__).resolve().parents[1]
JAVA=ROOT/'src/main/java/dev/riftstrata/world/wayfinding'
PREFIX='riftstrata.summon_sensing.near.corruption_ravine_'
PAIRS={'wet':('梯井积水，备好水肺药水','Flooded ladder shaft. Bring a Water Breathing potion.'),
       'broken':('梯子断了，先补上','Ladder broken. Fix it first.'),
       'blocked':('梯口堵住，先清理','Shaft mouth blocked. Clear it first.'),
       'inspect':('先探明井底与梯道','Check the shaft and ladder before descending.'),
       'broken_wet':('井内积水，先补好断梯','Flooded shaft. Fix the ladder first.'),
       'blocked_wet':('井内积水，先清开梯口','Flooded shaft. Clear the mouth first.'),
       'inspect_wet':('井内积水，先探明梯道','Flooded shaft. Check the ladder first.')}
def chosen(facts):
    for priority in ('broken','blocked','inspect'):
        if priority in facts:return priority+'_wet' if 'wet' in facts else priority
    return 'wet' if 'wet' in facts else None
def model(exact,modern,dimension,near,anchor,first,mouth,rungs,head,below):
    # Model of bounded classifier, not Minecraft. States deliberately separate
    # positive water from unknown, broken rung and actual fully blocked head.
    if not (exact and not modern and dimension and near and anchor):return ()
    wet=any(r in ('wet','wrong_wet','water') for r in rungs+head)
    broken=any(r not in ('dry','wet','unknown') for r in rungs)
    blocked='stone' in head
    unknown=not mouth or any(r in ('unknown','lava') for r in rungs+head) or 'other' in head
    for step,cell in enumerate(below[:7]):
        if cell=='water':wet=True;continue
        if cell=='air':continue
        if first or step!=0 or cell!='floor':unknown=True
        break
    return tuple(k for k,yes in (('broken',broken),('blocked',blocked),('inspect',unknown),('wet',wet)) if yes)

def main():
    a=argparse.ArgumentParser();a.add_argument('--safety',type=Path);a.add_argument('--counterexamples',type=Path);args=a.parse_args()
    src={n:(JAVA/(n+'.java')).read_text() for n in PATCHES}
    for n,s in src.items():
        verified_before_wet125(n,s)
        for new,_ in PATCHES[n][1]:
            bad=s.replace(new,new+'/* mutated */',1)
            try:verified_before_wet125(n,bad)
            except AssertionError:pass
            else:raise AssertionError(n)
    locales=read_locales(ROOT/'src/main/resources/assets/riftstrata')
    for i,language in enumerate(('zh_cn','en_us')):
        table=locales[language];generated={};apply_contextual_copy(generated,language)
        assert all(table[PREFIX+k]==generated[PREFIX+k]==v[i] for k,v in PAIRS.items())
    t=src['WayfindingTargets'].split('static net.minecraft.network.chat.Component legacyPurpleHazard',1)[1].split('private static BlockPos bestLadder',1)[0]
    assert 'exactSurveyStart(level,target,st)' in t and 'PoolElementStructurePiece piece' in t
    assert 'for(long rootKey:roots){' in t and 'getChunkNow(ChunkPos.getX(rootKey),ChunkPos.getZ(rootKey))' in t
    assert 'for(long key:roots)' not in t and t.count('String key=')==1
    assert t.count('getChunkNow(')==2 and all(x not in t for x in ('getChunk(', 'setBlock(','directory.','request('))
    assert 'if(!anchor.equals(top.above()))continue;' in t
    assert 'step<17' in t and 'step<24' in t and 'wet|=rung.getFluidState().is(FluidTags.WATER)' in t
    assert 'if(rung==null){unknown=true;continue;}' in t
    assert '!=facing)broken=true;' in t
    assert 'if(!anchor.equals(ladder(level,top)))unknown=true;' in t
    assert 'if(cell.isAir())continue;' in t
    assert all(f'"{k}"' in t for k in PAIRS)
    assert 'if(footing(level,anchor.above(step)))blocked=true;' in t
    assert 'String key=broken?(wet?"broken_wet":"broken"):blocked?(wet?"blocked_wet":"blocked")' in t
    assert 'purpleHazard(player,target,at)' in src['SummonSensing']
    assert 'purpleHazard(player,id.getPath(),r.position())' in src['FieldRouteReading']
    assert 'purpleHazard(player,id.getPath(),BlockPos.of(tag.getLong("anchor")))' in src['FieldRouteReading']
    assert 'purpleHazard(player,target.getPath(),at)' in src['Wayfinding']
    assert 'DirectionCue.visibleTrace(player,at,hazard!=null?hazard:Component.translatable(TEXT+"near."+target)' in src['SummonSensing']
    assert 'DirectionCue.point(player,r.position(),text,ParticleTypes.END_ROD)' in src['FieldRouteReading']
    assert 'if(mark==null)return false;' in src['FieldRouteReading']
    assert 'if(honest&&r.status()==Wayfinding.Status.ENTRANCE)Wayfinding.followEntrance(player,id,r.position());' in src['FieldRouteReading']
    # Original local risk only in non-honest feedback; a newly valid alternative uses its own anchor.
    fallback=src['FieldRouteReading'].split('if(!honest){',1)[1].split('}else if(held.is(Items.FILLED_MAP)&&!original){',1)[0]
    assert 'tag.getLong("anchor")' in fallback and 'fieldStatus(route,r,next)' in fallback
    assert all(x not in fallback for x in ('DirectionCue','followEntrance','note(','setTag'))
    for variant in (0,1):
        m=actual(ROOT/f'src/main/resources/data/riftstrata/structures/world/corruption/rift_{variant}.nbt')
        for x,z,face in ((10,7,'east'),(20,16,'west')):
            assert all(m[x,y,z]==('ladder',{'facing':face,'waterlogged':'false'}) for y in range(9,26))
            assert all(m.get((x,y,z),('unplaced',))[0] in ('air','unplaced') for y in range(26,28))
    dry=['dry']*17;wet=dry.copy();wet[8]='wet';clear=['air']*2;empty=['air']*7
    def mutate(seq,i,v):s=seq.copy();s[i]=v;return s
    cases=[(True,True,dry,clear,empty,()),(True,True,wet,clear,empty,('wet',)),
           (True,True,dry,clear,['air']*6+['water'],('wet',)),
           (True,True,dry,clear,['floor','water'],('inspect',)),
           (False,True,dry,clear,['floor','water'],()),
           (True,True,dry,clear,['unknown','water'],('inspect',)),
           (True,True,dry,clear,empty+['water'],()),
           (True,True,mutate(wet,5,'unknown'),clear,empty,('inspect','wet')),
           (True,True,mutate(wet,12,'unknown'),clear,empty,('inspect','wet')),
           (True,True,mutate(wet,5,'missing'),clear,empty,('broken','wet')),
           (True,True,mutate(wet,12,'wrong'),clear,empty,('broken','wet')),
           (True,True,mutate(dry,8,'unknown'),clear,empty,('inspect',)),
           (True,True,mutate(dry,8,'wrong_wet'),clear,empty,('broken','wet')),
           (True,False,mutate(wet,0,'missing'),clear,empty,('broken','inspect','wet')),
           (False,False,dry,['stone','air'],['floor','water'],('blocked','inspect')),
           (True,False,wet,['stone','air'],empty,('blocked','inspect','wet')),
           (True,True,wet,clear,['lava'],('inspect','wet')),
           (True,True,mutate(wet,3,'lava'),clear,empty,('broken','inspect','wet')),
           (True,False,dry,['water','air'],empty,('inspect','wet'))]
    n=0
    for exact,modern,dim,near,anchor in product((False,True),repeat=5):
        valid=exact and not modern and dim and near and anchor
        for first,mouth,rungs,head,below,want in cases:
            got=model(exact,modern,dim,near,anchor,first,mouth,rungs,head,below)
            assert got==(want if valid else ())
            # Compare final localized instruction, not only boolean; unchanged
            # original near text is permitted only when no identified local hazard.
            for i,language in enumerate(('zh_cn','en_us')):
                table=locales[language]
                actual_text=table[PREFIX+chosen(got)] if got else table[PREFIX[:-1]]
                expected=PAIRS[chosen(want)][i] if valid and want else table[PREFIX[:-1]]
                assert actual_text==expected
                if valid and want:
                    assert actual_text!=table[PREFIX[:-1]]
                    assert ('积水' in actual_text if i==0 else 'Flooded' in actual_text)==('wet' in want)
                    assert ' · ' not in actual_text
            n+=1
    for wet_at in range(17):
        for fault_at in range(17):
            for fault in ('unknown','missing','wrong','wrong_wet'):
                r=mutate(mutate(dry,wet_at,'wet'),fault_at,fault)
                facts=model(True,False,True,True,True,True,True,r,clear,empty)
                still_wet=wet_at!=fault_at or fault=='wrong_wet'
                expected=('inspect' if fault=='unknown' else 'broken')+('_wet' if still_wet else '')
                assert chosen(facts)==expected
                for i,language in enumerate(('zh_cn','en_us')):
                    assert locales[language][PREFIX+chosen(facts)]==PAIRS[expected][i]
                n+=1
    notes=[]
    if args.safety:
        saved=json.loads(args.safety.read_text());assert saved['actualMapTag'] and len(saved['shafts'])==2
        for i,s in enumerate(saved['shafts']):
            rungs=['wet' if v['block']['Properties']['waterlogged']=='true' else 'dry' for v in reversed(s['rungs'])]
            below=[{'minecraft:air':'air','minecraft:water':'water'}.get(s['shaftBelow'][str(y)]['Name'],'floor') for y in range(46,39,-1)]
            head=['air' if x['Name']=='minecraft:air' else 'stone' for x in s['mouthHead']]
            got=model(True,False,True,True,True,i==0,i==0,rungs,head,below)
            assert got==(('wet',) if i==0 else ('blocked','inspect'))
            notes.append({'anchor':s['anchor'],'wetRungs':rungs.count('wet'),'below':below,'facts':got,'key':chosen(got),'zh':PAIRS[chosen(got)][0],'en':PAIRS[chosen(got)][1]})
    reviewer_replay=[]
    if args.counterexamples:
        old=json.loads(args.counterexamples.read_text())
        assert old['actualOldAnchor']==[1321,64,-1878] and old['actualOldRungs']==['dry']+['wet']*16
        assert len(old['modelCounterexamples'])==2
        for case,fault in zip(old['modelCounterexamples'],('missing','wrong')):
            assert case['oldTop3StillValid'] and not case['actualModelWetCue'] and case['remainingWet']==15
            facts=model(True,False,True,True,True,True,True,mutate(old['actualOldRungs'],8,fault),clear,['water']*7)
            assert chosen(facts)=='broken_wet'
            reviewer_replay.append({'oldChange':case['change'],'key':chosen(facts),'zh':PAIRS[chosen(facts)][0],'en':PAIRS[chosen(facts)][1]})
    print(json.dumps(dict(status='PASS_SOURCE_MODEL_ONLY',finiteCases=n,actualHistoricalReplay=notes,reviewerReplay=reviewer_replay,actualCompile=False,actualNative=False),ensure_ascii=False))
if __name__=='__main__': main()
