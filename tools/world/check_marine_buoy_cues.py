#!/usr/bin/env python3
"""Exact before/after source readback of the short normal buoy. No runtime claim."""
import argparse,gzip,hashlib,json,subprocess,sys
from pathlib import Path
from check_abyss import nbt_lite
ROOT=Path(__file__).resolve().parents[2]
BASE='f321550403f1cee113c9ee12bb714b5d4c1f4b2466812c19c03d3f1ef3d6f995'
# The later, pre-existing protected-source writer and wayfinding changes
# have their own native validation scope. This asset-only change must leave
# every one of those current implementations exactly intact. Historical
# f321 raw receipts below remain attributed only to f321.
GUARD_BASE='f7ddf12b7aeab354f69bc760385bf213ebf8f94f95a68638a5f56153ee576ea5'
RES=Path('src/main/resources/data/riftstrata/structures/abyss')
NAMES=('trench_living','thermal_living','trench_living_wreck_pocket')
OLD_PROOFS={'physical':'b7ea350c6d8a58ad7e2518840f93d81575f9b07d3b352aad3f9076402e6116fa',
            'cold':'6f1bc601eedc070a1bf1436c08172da04bbd6d55c576c9867cd971c435933fd2'}
def old(path):
    return subprocess.check_output(['git','show',BASE+':'+str(path)],cwd=ROOT)
def guard_base(path):
    return subprocess.check_output(['git','show',GUARD_BASE+':'+str(path)],cwd=ROOT)
def sha(raw):return hashlib.sha256(raw).hexdigest()
def parse(raw):
    t=nbt_lite(gzip.decompress(raw));rows={}
    for b in t['blocks']:
        q=tuple(b['pos']);assert q not in rows
        st=t['palette'][b['state']]
        rows[q]=(st['Name'],st.get('Properties',{}),b.get('nbt'))
    return tuple(t['size']),t['entities'],rows
def state(name,**props):return ('minecraft:'+name,props,None)
def intended():
    # Independently enumerate the fixed new physical roster; no call to generator.
    out={}
    for x in (3,5):
        out[x,48,11]=state('stripped_spruce_log',axis='z')
        out[x,48,10]=state('sea_lantern')
    for y in (37,40,43,46):out[6,y,10]=state('sea_lantern')
    for y in (38,39,41,42,44,45,47):out[6,y,10]=state('chain',axis='y',waterlogged='true')
    for y in (48,49):out[6,y,10]=state('stripped_spruce_log',axis='y')
    out[6,50,10]=state('sea_lantern')
    for z in (11,12):out[6,37,z]=state('sea_lantern')
    for y in (48,49,50):out[2,y,7]=state('stripped_spruce_log',axis='y')
    out[2,51,7]=state('shroomlight')
    for x in (3,5):
        for y in (49,50):out[x,y,11]=state('stripped_spruce_log',axis='y')
        out[x,51,11]=state('sea_lantern');out[x,52,11]=state('stripped_spruce_log',axis='x')
    out[4,52,11]=state('stripped_spruce_log',axis='x')
    out[4,48,14]=state('stripped_spruce_log',axis='x')
    for x in (2,6):out[x,48,16]=state('stripped_spruce_log',axis='x')
    for q,sides in { (2,49,15):'ns',(2,49,16):'ne',(3,49,16):'w',
                     (6,49,15):'ns',(6,49,16):'nw',(5,49,16):'e' }.items():
        out[q]=state('dark_oak_fence',waterlogged='false',
             **{side:'true' if ch in sides else 'false' for ch,side in zip('nesw',('north','east','south','west'))})
    q=(5,50,14)
    lines=['蓝灯入口下潜','Blue arch ↓','暖灯·气泡返程','Warm bubbles ↑']
    side={'color':'white','has_glowing_text':1,'messages':[json.dumps({'text':x},ensure_ascii=False,separators=(',',':')) for x in lines]}
    out[q]=('minecraft:spruce_wall_sign',{'facing':'west','waterlogged':'false'},
        {'id':'minecraft:sign','front_text':side,'back_text':side,'is_waxed':1})
    assert len(out)==43
    return out
def intended_lower():
    # The newly approved bottom crossover is a separate exact delta, not
    # an exemption from the original 25 buoy-cue checks.
    old={(15,17,20):state('cobbled_deepslate'),(15,18,20):state('cobbled_deepslate'),(15,19,20):state('tuff')}
    old.update({(13,y,20):state('cobbled_deepslate')for y in (18,19)})
    new={(15,y,20):state('water')for y in range(17,20)}
    new.update({(13,y,20):state('shroomlight')for y in (18,19)})
    return old,new
def exact_additions(before,after,expected):
    lower_old,lower_new=intended_lower()
    assert all(before[p]==s for p,s in lower_old.items())
    assert set(before)<=set(after) and all(after[p]==lower_new.get(p,s) for p,s in before.items())
    assert set(after)-set(before)==set(expected) and all(after[p]==s for p,s in expected.items())
def lower_guards(before,after):
    for x,block,drag in ((14,'soul_sand','false'),(16,'magma_block','true')):
        assert before[x,16,21]==after[x,16,21]==state(block)
        assert all(before[x,y,21]==after[x,y,21]==state('bubble_column',drag=drag) for y in range(17,26))
        assert all(after[x,y,20]==state('water')for y in (17,18,19))
    assert all(before[15,y,21]==after[15,y,21]for y in range(16,26))
    assert all(after[15,y,20]==state('water')for y in range(17,20))
    assert before[15,16,20]==after[15,16,20] and before[15,20,20]==after[15,20,20]
    assert all(after[13,y,20]==state('shroomlight')for y in (18,19))
def guards(before,after,desired):
    # Former hard source mechanics and dynamic extra ownership stay exactly available.
    old_top={(4,48,8),(4,48,9),(4,49,8),(4,50,8),(4,48,15),(6,49,14),(2,52,14),(4,49,13)}
    ascent={(4,y,8)for y in range(36,49)}
    descent={(4,y,9)for y in range(37,49)}|{(x,37,z)for x in range(3,6)for z in range(10,13)}
    bell={(4,37,z)for z in range(9,14)}|{(4,y,13)for y in range(38,42)}
    # All four existing surface radial approach checks from the real rising mouth.
    radial={(4+dx*n,y,8+dz*n)for dx,dz in ((1,0),(-1,0),(0,1),(0,-1))for n in (1,2,3)for y in (47,48,49,50)}
    assert not set(desired)&(old_top|ascent|descent|bell|radial)
    assert all(not(3<=x<=5 and 7<=z<=9)for x,y,z in desired)
    assert after[4,36,8]==state('soul_sand')
    assert all(after[4,y,8]==state('bubble_column',drag='false') and after[4,y,9][0]=='minecraft:water'for y in range(37,48))
    assert all(after[4,37,z][0]=='minecraft:water'for z in range(9,14))
    assert all(after[4,y,13][0]=='minecraft:air'for y in (40,41))
    assert after[4,48,8][0]==after[4,48,9][0]=='minecraft:water' and after[4,48,14]==state('stripped_spruce_log',axis='x')
    assert (4,48,14)not in before and all(after[4,48,z]==state('stripped_spruce_log',axis='x')for z in (12,13,14,15,16))
    # Contiguous walking fingers flank, never plug, the true wet opening.
    for x in (3,5):
        assert before[x,48,12][0]=='minecraft:spruce_planks'
        assert after[x,48,11][0]=='minecraft:stripped_spruce_log' and after[x,48,10][0]=='minecraft:sea_lantern'
        assert all((x,y,10)not in after for y in (49,50))
        assert all(after[x,y,11][0] in ('minecraft:stripped_spruce_log','minecraft:sea_lantern') for y in (49,50,51,52))
    assert all(after[4,48,z][0]=='minecraft:water'for z in (9,10,11))
    # Cable stays on the outside of the existing three-wide wet seam; its
    # bottom solid cue strip touches itself toward the existing bell light.
    assert all((6,y,10)in desired for y in range(37,51))
    assert all((6,37,z)in desired for z in (10,11,12))
    assert before[6,38,13][0]=='minecraft:sea_lantern'
    assert before[6,50,14][0]=='minecraft:white_wool' and after[5,50,14][2]['is_waxed']==1
    assert after[2,51,7][0]=='minecraft:shroomlight' and after[6,50,10][0]=='minecraft:sea_lantern'
    # Retain two/three clear cells at the arch, exact rear deliberate center exit.
    assert all((4,y,11)not in after for y in (49,50,51)) and all((4,y,16)not in after for y in (49,50,51))
    assert all(before[x,48,16][0] in ('minecraft:spruce_planks','minecraft:stripped_spruce_log') for x in (3,4,5))
    assert all(after[x,48,16]==state('stripped_spruce_log',axis='x') and before[x,48,15][0]=='minecraft:stripped_spruce_log' for x in (2,6))
def rotate(x,z,q):return ((x,z),(-z,x),(-x,-z),(z,-x))[q]
def seam_proof(expected):
    checks=0
    for q in range(4):
        for ax in range(16):
            for az in range(16):
                cells=set()
                for x,y,z in expected:
                    u,v=rotate(x,z,q);wx,wz=ax+u,az+v
                    part=(wx//16,wz//16,wx%16,y,wz%16)
                    assert part not in cells and 0<=part[2]<16 and 0<=part[4]<16
                    assert (part[0]*16+part[2],part[1]*16+part[4])==(wx,wz)
                    cells.add(part);checks+=1
    return checks
def old_native_points(path,mode,desired):
    raw=path.read_bytes();assert sha(raw)==OLD_PROOFS[mode]
    p=json.loads(raw);a=p['sourceMechanics'];r=p['rotatedGeometry'];cx,cy,cz=r['center'];q=r['quarter'];ox,oz=rotate(-15,-14,q);ox+=cx;oz+=cz
    def world(pos):x,y,z=pos;u,v=rotate(x,z,q);return ox+u,cy+y,oz+v
    new={world(pos)for pos in desired}
    exact=a['exactInteractionStates'];assert len(exact)==34 and all(x['passed']for x in exact)
    # Twenty-four rows use the ROOT's local frame; ten other rows are
    # independently translated native body refuge coordinates.
    centers={'archive':(0,27),'market':(48,78),'foundry':(88,0),'ossuary':(8,-78),'relay':(-88,-30)}
    body_count=0
    for row in exact:
        name=row['key'].split(' ',1)[0];x,y,z=row['local']
        if name in centers:
            assert row['key'] in (name+' high refuge',name+' lower refuge')
            bx,bz=centers[name];u,v=rotate(bx*r['sign']-12+x,bz-12+z,q)
            at=(cx+u,cy+12+y,cz+v);body_count+=1
        else:at=world(row['local'])
        assert tuple(row['world'])==at and at not in new
    assert body_count==10
    protected=a['previousProtectedWriterCell'];assert protected['source'] is None and protected['actualBE'] is None and tuple(protected['world'])not in new
    return len(exact)+1
def main():
    arg=argparse.ArgumentParser();arg.add_argument('--historical-physical',type=Path,required=True);arg.add_argument('--historical-cold',type=Path,required=True);a=arg.parse_args()
    wanted=intended();allold=0
    for name in NAMES:
        stock=RES/(name+'.nbt');alias=RES/(name+'_route.nbt')
        assert (ROOT/stock).read_bytes()==old(stock)
        size,e,before=parse(old(alias));ns,ne,after=parse((ROOT/alias).read_bytes())
        assert size==ns==(31,53,29)and e==ne
        exact_additions(before,after,wanted);guards(before,after,wanted);lower_guards(before,after);allold+=len(before)
        print(name,'old exact states/BE',len(before)-5,'added only',len(wanted),'new SHA',sha((ROOT/alias).read_bytes()))
        # Each newly specified lower delta is independently required.
        for key in intended_lower()[1]:
            bad=dict(after);bad[key]=before[key]
            try:exact_additions(before,bad,wanted)
            except AssertionError:pass
            else:raise AssertionError('missing lower crossover or marker escaped')
        # Negative controls: one missing, altered former state, wrong support, dynamic lane intrusion.
        for key in (next(iter(wanted)),(4,48,9),(6,50,14),(4,40,13)):
            bad=dict(after);bad.pop(key)
            try:exact_additions(before,bad,wanted)
            except AssertionError:pass
            else:raise AssertionError('missing route/cue escaped')
        bad=dict(after);bad[(4,49,8)]=state('sea_lantern')
        try:exact_additions(before,bad,wanted)
        except AssertionError:pass
        else:raise AssertionError('dynamic encroachment escaped')
    for n in ('MarineAdaptivePiece','MarineFreshSettlement','MarineFreshFooting','OceanDistrictLayout','MarinePlacementWitness'):
        p=Path('src/main/java/dev/riftstrata/world/abyss')/(n+'.java')
        assert (ROOT/p).read_bytes()==guard_base(p)
    r=Path('src/main/java/dev/riftstrata/world/wayfinding/MarineEntranceRoute.java')
    assert (ROOT/r).read_bytes()==guard_base(r)
    # f321 historical point evidence retains its original cue scope; the current
    # b853 diagnosed central floor is separately required by source check and
    # must receive fresh current native evidence, not inherit old f321 PASS.
    historical_wanted={k:v for k,v in wanted.items() if k!=(4,48,14)}
    assert set(wanted)-set(historical_wanted)=={(4,48,14)}
    counts={m:old_native_points(getattr(a,'historical_'+m),m,historical_wanted|intended_lower()[1])for m in OLD_PROOFS}
    assert counts=={'physical':35,'cold':35}
    print('PASS existing',allold-15,'source states+BE unchanged across3 aliases; precise 5 lower cells each; historical 34 exact interactions + protected cell each not touched; rotations/chunk residues',seam_proof(wanted|intended_lower()[1]),'negative controls 30; old f321 cue scope only; b853 central floor requires fresh native; current protected writer source exact; new native/visibility/entry/oxygen pending.')
if __name__=='__main__':main()
