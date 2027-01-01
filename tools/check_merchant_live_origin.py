"""Source/finite regression for the native cartographer menu opening origin.
No Minecraft, JVM or synthetic success claim. Run from the current source tree.
"""
from itertools import product
from pathlib import Path
import subprocess,re,json

ROOT=Path(__file__).resolve().parents[1]
J='src/main/java/dev/riftstrata/world/longnight/VillageWaypointTrades.java'
BASE='987c4f29c71a65e702fdffb5b6b864b815ab5e96e30f3c647f9d2fa3681a55e6'
old=subprocess.check_output(['git','-C',str(ROOT),'show',BASE+':'+J],text=True)
new=(ROOT/J).read_text()
def method(s,name):
    m=re.search(r'(?m)^\s*(?:@SubscribeEvent\s+)?(?:public|private)\s+static\s+[^\n]*?\b'+name+r'\(',s)
    assert m,name
    a=s.index('{',m.end());depth=1
    for i in range(a+1,len(s)):
        if s[i]=='{':depth+=1
        elif s[i]=='}':depth-=1
        if not depth:return s[a:i+1]
    raise AssertionError(name)
def compact(s):return re.sub(r'\s+','',s)
def requires(s,*need):
    for n in need:assert compact(n) in compact(s),n
def audit(s):
    requires(s,'OPEN_ORIGIN_DRIFT_SQR = 4.0D','this.origin=origin.immutable()')
    live=method(s,'merchantOriginStillLocal')
    requires(live,'merchant.level()!=level','!merchant.isAlive()','merchant.isBaby()','var current=merchant.blockPosition()',
             'regionOf(current)==regionOf(origin)','origin.distSqr(current)<=OPEN_ORIGIN_DRIFT_SQR',
             '!level.isOutsideBuildHeight(origin)','!level.isOutsideBuildHeight(current)',
             'level.getWorldBorder().isWithinBounds(origin)','level.getWorldBorder().isWithinBounds(current)',
             'level.hasChunkAt(origin)','level.hasChunkAt(current)')
    assert not any(x in live for x in ('getChunk(','setPos(','teleport','requestMerchant(','setNoAi(','getPlayer'))
    for n in ('currentCheckoutOrigin','refreshOpenOffers'):
        body=method(s,n)
        assert body.count('!merchantOriginStillLocal(level,merchant,watch.origin)')==1
        assert body.replace('!merchantOriginStillLocal(level,merchant,watch.origin)',
                            '!merchant.blockPosition().equals(watch.origin)||!level.hasChunkAt(watch.origin)')==method(old,n)
    for n in ('openOfferSession','beforeTrade','scheduleVisit','schedule','reservationCurrent','recoveryVisitOpen',
              'warm','readyCharts','routeStatus','updateRouteStatus','idlePayments','unchangedPrefix','appendReadyOffers'):
        assert method(s,n)==method(old,n),n
    requires(method(s,'openOfferSession'),'!merchant.blockPosition().equals(watch.origin)',
             'watch.recoveryMenu=new java.lang.ref.WeakReference<>(menu)','watch.prefix=List.copyOf(merchant.getOffers())')
    requires(method(s,'currentCheckoutOrigin'),'return watch.origin;')
    requires(method(s,'recoveryVisitOpen'),'recovery.origin().equals(currentCheckoutOrigin(level,visitor,menu))')
    close=method(s,'tradeClosed')
    assert close.count('merchantOriginStillLocal(level,merchant,watch.origin)')==2
    assert close.count('merchantOriginStillLocal(level,merchant,lead.origin())')==1
    requires(close,'player.containerMenu==event.getContainer()','watch.recoveryMenu.get()==event.getContainer()',
             'merchantTier(merchant)==watch.tier','menu.getOffers()==merchant.getOffers()',
             'unchangedPrefix(merchant.getOffers(),watch.prefix)','clearOpenOffers(level,player.getUUID())',
             'clearLead(level,player.getUUID())')
    assert not any(x in close for x in ('requestMerchant(','Wayfinding.follow(','setPos(','teleport','setNoAi('))
audit(new)
mutants=[
 ('origin-region','regionOf(current)==regionOf(origin)','true'),
 ('origin-radius','origin.distSqr(current)<=OPEN_ORIGIN_DRIFT_SQR','true'),
 ('origin-load','level.hasChunkAt(origin)&&level.hasChunkAt(current)','level.hasChunkAt(origin)'),
 ('current-border','level.getWorldBorder().isWithinBounds(current)','true'),
 ('same-level','merchant.level()!=level','false'),
 ('baby','merchant.isBaby()','false'),
 ('height','!level.isOutsideBuildHeight(current)','true'),
 ('frozen','return watch.origin;','return merchant.blockPosition();'),
 ('recovery-watch','recovery.origin().equals(currentCheckoutOrigin(level,visitor,menu))','true'),
 ('refresh','!merchantOriginStillLocal(level,merchant,watch.origin)','false'),
 ('close','merchantOriginStillLocal(level,merchant,lead.origin())','true'),
 ('radius','OPEN_ORIGIN_DRIFT_SQR = 4.0D','OPEN_ORIGIN_DRIFT_SQR = 16.0D'),
]
for name,a,b in mutants:
    assert a in new,name
    try:audit(new.replace(a,b,1))
    except AssertionError:pass
    else:raise AssertionError('source mutant accepted: '+name)
# Model uses exact integer block displacement (not cumulative steps or buyer origin).
def region(p):return p[0]>>7,p[2]>>7
def local(o,p,flags):
    return all(flags) and region(o)==region(p) and sum((a-b)**2 for a,b in zip(o,p))<=4
def session(o,p,local_flags,session_flags):
    return o if local(o,p,local_flags) and all(session_flags) else None
# Original M94 readback coordinates. Other conditions true from actual archived watch line.
A=(1314,67,-1821); B=(1313,67,-1821)
assert A!=B and region(A)==region(B) and session(A,B,[True]*9,[True]*13)==A
# Do not grant a new session origin on in-menu movement; explicit reopen captures B.
assert session(B,B,[True]*9,[True]*13)==B
cases=0
origins=(A,(127,67,0),(128,67,0),(-128,67,0),(-129,67,0),(0,67,-1))
for origin in origins:
    for delta in product(range(-3,4),repeat=3):
        p=tuple(a+b for a,b in zip(origin,delta))
        expected=(origin[0]//128,origin[2]//128)==(p[0]//128,p[2]//128) and sum(d*d for d in delta)<=4
        assert local(origin,p,[True]*9)==expected
        cases+=1
assert not local((127,67,0),(128,67,0),[True]*9)
assert not local((-128,67,0),(-129,67,0),[True]*9)
assert not local(A,(1316,68,-1821),[True]*9)
# Same-world, alive, adult, both height, both border, both chunk flags.
for f in product((False,True),repeat=9):
    assert local(A,B,f)==all(f);cases+=1
# Existing server thread, menu/id/weak watch, player identity/alive/nonspectator,
# connected, exact merchant/trader, stillValid, same tier, offer-list/prefix and reach.
for f in product((False,True),repeat=13):
    assert session(A,B,[True]*9,f)==(A if all(f)else None);cases+=1
print(json.dumps(dict(status='PASS_SOURCE_ONLY',actualNative=False,actualCompile=False,sourceMutantsRejected=len(mutants),finiteCases=cases,m94Coordinates=[A,B],sameOriginRetained=True,reopenNewOrigin=True),sort_keys=True))
