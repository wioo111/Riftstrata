#!/usr/bin/env python3
"""Exact current20cb bell-bottom physical cue and bilingual source proof, not native gameplay."""
import gzip,hashlib,json,re,subprocess
from pathlib import Path
from check_marine_buoy_cues import parse,state,RES,NAMES,seam_proof
from wild_dungeon_loot import parse_spans
from generate_crafts_archaeology import number
from locale_source import apply_contextual_copy,LANGUAGES
ROOT=Path(__file__).resolve().parents[2]
BASE='20cb3bdeb1a9500b8f2eb05c64cde7b570c955e7e178bfd33d9aa8597bae3d2e'
KEY='riftstrata.abyss.sign.bell_under';COPY=['潜至钟底，再上浮','Under bell, rise']
REAR={(x,38,15):state('prismarine_bricks') for x in (3,4,5)}
EAST={(6,38,z):state('sea_lantern') for z in (13,14)}
PRE=REAR|EAST
MOUTH={(x,38,z) for x in (3,4,5) for z in (13,14)}
sha=lambda b:hashlib.sha256(b).hexdigest()
def git(path):return subprocess.check_output(['git','show',BASE+':'+str(path)],cwd=ROOT)
def check(a,b):
    assert set(a)==set(b) and all(a[p]==s for p,s in PRE.items())
    assert {p for p in a if a[p]!=b[p]}==set(PRE)
    assert all(b[p]==state('shroomlight') for p in PRE)
    # Existing complete water opening and actual side corridor air/sill remain intact.
    assert all(a[p]==b[p]==state('water') for p in MOUTH)
    assert all(a[x,39,z]==b[x,39,z]==state('water') for x in (3,4,5) for z in (13,14))
    assert all(a[x,y,z]==b[x,y,z]==state('air') for x in (3,4,5) for y in (40,41) for z in (13,14))
    assert all(a[4,37,z]==b[4,37,z]==state('water') for z in (9,10,11,12,13))
    assert all(b[2,38,z]==a[2,38,z]==state('shroomlight') for z in (13,14))
    assert all(a[4,y,8]==b[4,y,8]==state('bubble_column',drag='false') and a[4,y,9]==b[4,y,9]==state('water') for y in range(37,48))
    assert b[4,36,8]==a[4,36,8]==state('soul_sand')
    sig=b[4,49,13][2];assert sig==a[4,49,13][2]
    assert all(json.loads(sig[side]['messages'][2])=={'translate':KEY} for side in ('front_text','back_text'))
    assert all(a[p]==b[p] for p in a if a[p][2] is not None)
    return True

def byte_delta(a,b):
    a=gzip.decompress(a);b=gzip.decompress(b);x=parse_spans(a);y=parse_spans(b)
    assert len(a)==len(b);old=bytearray(b)
    for ox,ny in zip(x['blocks'][1],y['blocks'][1],strict=True):
        p=tuple(map(number,ox['pos'][1]));assert p==tuple(map(number,ny['pos'][1]));
        if p in PRE:
            end=ox['state'][3];assert end==ny['state'][3];old[end-4:end]=a[end-4:end]
    assert bytes(old)==a # exactly five existing 4-byte indices, no reordered palette/BE/entity or extra rows

def main():
    details=[];negative=0
    for n in NAMES:
        path=RES/(n+'_route.nbt');a=git(path);b=(ROOT/path).read_bytes();sz,e,x=parse(a);newsz,ne,y=parse(b);assert sz==newsz==(31,53,29) and e==ne
        check(x,y);byte_delta(a,b)
        assert (ROOT/(RES/(n+'.nbt'))).read_bytes()==git(RES/(n+'.nbt'))
        for p in PRE:
            bad=dict(y);bad[p]=x[p]
            try:check(x,bad)
            except AssertionError:negative+=1
            else:raise AssertionError('missing rim state')
        for p in sorted(MOUTH|{(4,37,13),(4,40,13),(4,37,8)}):
            bad=dict(y);bad[p]=state('shroomlight')
            try:check(x,bad)
            except AssertionError:negative+=1
            else:raise AssertionError('blocked seal escaped')
        details.append(dict(asset=n,rows=len(x),blockEntities=sum(v[2] is not None for v in x.values()),oldSHA=sha(a),newSHA=sha(b),exact5=True,positionSetExact=True,byteInverse=True))
    for rel in ('tools/contextual_copy.json','src/main/resources/assets/riftstrata/lang/en_us.json','src/main/resources/assets/riftstrata/lang/zh_cn.json'):
        pre=json.loads(git(Path(rel)));post=json.loads((ROOT/rel).read_text());assert pre.keys()==post.keys() and {k for k in pre if pre[k]!=post[k]}=={KEY}
    for i,lang in enumerate(LANGUAGES):
        table=json.loads((ROOT/'src/main/resources/assets/riftstrata/lang'/f'{lang}.json').read_text());assert table[KEY]==COPY[i];apply_contextual_copy(table,lang);assert table[KEY]==COPY[i]
    # Existing ROOT feet, extended shaft and source owner/writer intentionally unchanged.
    src=Path('src/main/java/dev/riftstrata/world/abyss/MarineAdaptivePiece.java');assert (ROOT/src).read_bytes()==git(src)
    route=Path('src/main/java/dev/riftstrata/world/wayfinding/MarineEntranceRoute.java');assert (ROOT/route).read_bytes()==git(route)
    feet=set(tuple(map(int,v)) for v in re.findall(r'\{(\d+),(\d+),(\d+)\}',(ROOT/src).read_text().split('ROOT_FEET=')[1].split(';')[0]));assert len(feet)==15 and not feet&set(PRE)
    assert not any(3<=x<=5 and 7<=z<=9 for x,y,z in PRE)
    print(json.dumps(dict(scope='SOURCE ONLY, no current native or gameplay pass',base=BASE,details=details,negatives=negative,rotationChunkChecks=seam_proof(PRE),exactLocalizedKey=KEY,restoredCopy=COPY,supportFeet=15,stockTemplatesExact=True,allOtherLocaleKeysExact=True,noNewVolume=True),ensure_ascii=False,indent=2))
if __name__=='__main__':main()
