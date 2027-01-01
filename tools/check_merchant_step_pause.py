"""R116 strict merchant action gate with bounded passive step-pause. No JVM."""
from pathlib import Path
from itertools import product
import json,hashlib,re
if not __debug__:raise SystemExit("These checks require assertions.")
ROOT=Path(__file__).resolve().parents[1]
V=ROOT/'src/main/java/dev/riftstrata/world/longnight/VillageWaypointTrades.java'
raw=V.read_bytes().replace(b'\r\n',b'\n')
assert b'\r' not in raw
text=raw.decode('utf8')
# The new passive block and old strict branch are both reviewed in full, so an
# additional call in an erased inverse region is not silently accepted.
REVIEWED='f0318c672ef568345b1d2b64e58b2288ad1eb600768a73b852816e9346009c18'
def h(s):return hashlib.sha256(s.encode('utf8')).hexdigest()
def audit(s):
    assert h(s)==REVIEWED
    a=s.index('        if(!merchantOriginStillLocal(level,merchant,watch.origin)){')
    b=s.index('        if(menu.getOffers()!=merchant.getOffers()){clearRouteStatus',a)
    pause=s[a:b];code=re.sub(r'//[^\n]*','',pause)
    assert 'if(!idlePayments(menu)||!merchantOriginPauseShell(level,merchant,watch.origin)'in code
    assert 'saved==null||!plainRows(saved)||!unchangedPrefix(saved,watch.prefix)'in code
    assert 'queue.openOffers.put(visitor,watch);\n            return;'in code
    for forbidden in ('getOffers(', 'readyCharts(', 'requestMerchant(', 'appendReadyOffers(', 'handoffForeignPending(', 'sendMerchantOffers(', 'watch.origin=', 'watch.expires=', 'watch.prefix=', 'schedule(', 'getChunk(', 'new WarmJob(', 'setPos('):
        assert forbidden not in code,forbidden
    assert 'watch.openedOffers==null?null:watch.openedOffers.get()'in code
    assert code.count('displayClientMessage(notice,true)')==1
    assert '!notice.equals(watch.lastStatus)'in code and '!watch.originPauseNoticeSent'in code
    assert s.count('merchantOriginPauseShell(')==2 # definition plus exactly one passive use
    assert 'origin.distSqr(current)<=OPEN_ORIGIN_DRIFT_SQR' in s and 'horizontalDistance(origin,current)<=OPEN_ORIGIN_DRIFT_SQR' in s
    assert 'Math.abs(dy)<=1' in s and 'OPEN_ORIGIN_DRIFT_SQR = 4.0D' in s
    assert s.index('if(now>=watch.expires)')<a and s.index('var offers=merchant.getOffers();',b)>b
audit(text)
mutants=[
('Math.abs(dy)<=1','Math.abs(dy)<=2'),
('horizontalDistance(origin,current)<=OPEN_ORIGIN_DRIFT_SQR','true'),
('||saved==null||!plainRows(saved)','||!plainRows(saved)'),
('||!unchangedPrefix(saved,watch.prefix)',''),
('!idlePayments(menu)||!merchantOriginPauseShell','false||!merchantOriginPauseShell'),
('var saved=watch.openedOffers==null?null:watch.openedOffers.get();','var saved=merchant.getOffers();'),
('queue.openOffers.put(visitor,watch);\n            return;','queue.openOffers.put(visitor,watch);'),
('if(!notice.equals(watch.lastStatus)){','if(true){'),
('}else if(!watch.originPauseNoticeSent){','}else if(true){'),
('OPEN_ORIGIN_DRIFT_SQR = 4.0D','OPEN_ORIGIN_DRIFT_SQR = 5.0D'),
('if(menu.getOffers()!=merchant.getOffers()){clearRouteStatus(player,watch);return;}',''),
('watch.openedOffers=new java.lang.ref.WeakReference<>(openedOffers);','watch.openedOffers=null;'),
]
for old,new in mutants:
    assert old in text
    try:audit(text.replace(old,new,1))
    except AssertionError:pass
    else:raise AssertionError('accepted unreviewed source '+old)
# Only the original 3D radius is an economic gate; pause can neither rebind
# origin nor acquire an offer, and expires at the original watch deadline.
def state(origin,current,scope,session,expired,idle,weak,prefix,room,live_rows):
    if expired or not all(scope) or not all(session):return 'DROP'
    dx,dy,dz=[b-a for a,b in zip(origin,current)]
    if (origin[0]//128,origin[2]//128)!=(current[0]//128,current[2]//128):return 'DROP'
    if dx*dx+dy*dy+dz*dz<=4:return 'STRICT' if live_rows else 'DROP'
    if dx*dx+dz*dz<=4 and abs(dy)<=1 and idle and weak and prefix and room:return 'PASSIVE'
    return 'DROP'
o=(1307,67,-1824);F=[True]*9;G=[True]*13
def st(p,**kw):return state(o,p,kw.get('scope',F),kw.get('session',G),kw.get('expired',False),kw.get('idle',True),kw.get('weak',True),kw.get('prefix',True),kw.get('room',True),kw.get('live_rows',True))
assert st((1306,66,-1823))=='STRICT' # real 1515
assert st((1307,66,-1822))=='PASSIVE' # real 1516 geometry, new weak-list availability modeled
assert st((1307,67,-1822))=='STRICT' # hypothetical return; original origin unchanged
cases=0
for origin in (o,(127,67,0),(128,67,0),(-128,67,0),(-129,67,0),(0,67,-1),(0,67,128),(0,67,-129)):
    for delta in product(range(-3,4),repeat=3):
        p=tuple(a+b for a,b in zip(origin,delta));x,y,z=delta
        region=(origin[0]//128,origin[2]//128)==(p[0]//128,p[2]//128)
        want='STRICT' if region and x*x+y*y+z*z<=4 else 'PASSIVE' if region and x*x+z*z<=4 and abs(y)<=1 else 'DROP'
        assert state(origin,p,F,G,False,True,True,True,True,True)==want
        cases+=1
for x,z,y in ((2,0,1),(-2,0,1),(0,2,1),(0,-2,1),(2,0,-1),(-2,0,-1),(0,2,-1),(0,-2,-1)):
    assert st((o[0]+x,o[1]+y,o[2]+z))=='PASSIVE';cases+=1
for bits in product((False,True),repeat=9):
    assert st((1307,66,-1822),scope=bits)==('PASSIVE'if all(bits)else'DROP');cases+=1
for bits in product((False,True),repeat=13):
    assert st((1307,66,-1822),session=bits)==('PASSIVE'if all(bits)else'DROP');cases+=1
for expired,idle,weak,prefix,room,live in product((False,True),repeat=6):
    assert st((1307,66,-1822),expired=expired,idle=idle,weak=weak,prefix=prefix,room=room,live_rows=live)==('PASSIVE'if not expired and idle and weak and prefix and room else'DROP')
    assert st(o,expired=expired,idle=idle,weak=weak,prefix=prefix,room=room,live_rows=live)==('STRICT'if not expired and live else'DROP')
    cases+=2
key='riftstrata.wayfinding.menu.origin_moved'
translations=['制图师挪了位置，重新交谈可再查。','The cartographer moved. Reopen trades to check again.']
def unique(rows):
    d={}
    for k,v in rows:assert k not in d;d[k]=v
    return d
def load(p):return json.loads(p.read_bytes(),object_pairs_hook=unique)
assert load(ROOT/'tools/contextual_copy.json')[key]==translations
for lang,value in zip(('zh_cn','en_us'),translations):
    assert load(ROOT/'src/main/resources/assets/riftstrata/lang'/f'{lang}.json')[key]==value
print(json.dumps(dict(status='PASS_SOURCE_ONLY',sourceSHA=h(text),sourceMutantsRejected=len(mutants),finiteCases=cases,actualCompile=False,actualNative=False,actualClient=False,scope='Passive status continuity; original strict checkout and proof required. Old actual failure retained; new weak list/GUI untested.'),sort_keys=True))
