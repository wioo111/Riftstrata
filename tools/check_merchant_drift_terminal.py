"""Terminal-only feedback, not economic authority; no JVM or human acceptance."""
from pathlib import Path
import itertools,json,re,hashlib
if not __debug__:raise RuntimeError('assertions required')
ROOT=Path(__file__).resolve().parents[1]
V=ROOT/'src/main/java/dev/riftstrata/world/longnight/VillageWaypointTrades.java'
s=V.read_text()
def audit(s):
    a=s.index('        if(!merchantOriginStillLocal(level,merchant,watch.origin)){')
    b=s.index('        if(menu.getOffers()!=merchant.getOffers()){clearRouteStatus',a)
    branch=s[a:b]
    p=s[s.index('    private static void refreshOpenOffers('):a]
    for v in ('first.remove();','!player.isAlive()','player.isSpectator()','FakePlayer','!player.connection.isAcceptingMessages()',
              'if(now>=watch.expires)','menu.containerId!=watch.menuId','watch.recoveryMenu.get()!=menu','level.getEntity(watch.merchant)',
              'merchant.getTradingPlayer()!=player','!menu.stillValid(player)','merchantTier(merchant)!=watch.tier','player.distanceToSqr(merchant)>64'):
        assert v in p,v
    keys=('watch.openedOffers==null?null:watch.openedOffers.get()','if(!idlePayments(menu)||saved==null||!plainRows(saved)||!unchangedPrefix(saved,watch.prefix)',
          '||saved.size()>=MAX_NATIVE_ROWS','||!roomForLateMap(merchant,watch.tier,offeredTargets(saved))&&!hasRouteRow(saved)',
          'boolean terminal=!merchantOriginPauseShell(level,merchant,watch.origin);','if(terminal){',
          'merchant.level()!=level','level.isOutsideBuildHeight(watch.origin)','level.isOutsideBuildHeight(current)',
          '!level.getWorldBorder().isWithinBounds(watch.origin)','!level.getWorldBorder().isWithinBounds(current)',
          '!level.hasChunkAt(watch.origin)','!level.hasChunkAt(current)',
          'var notice=menuStatus("origin_moved");','if(watch.statusSession!=0&&MerchantRouteStatusNetwork.present(player)){',
          'if(terminal||!notice.equals(watch.lastStatus))','MerchantRouteStatusNetwork.send(player,watch.menuId,watch.statusSession,notice);',
          'else if(terminal||!watch.originPauseNoticeSent)','player.displayClientMessage(notice,!terminal);',
          'if(terminal){','var prior=queue.closeLeads.get(visitor);','if(prior!=null&&prior.menuId()==watch.menuId)clearLead(level,visitor);',
          'watch.recoveryMenu=null;','forgetShown(watch);','watch.lastStatus=null;\n                return;','queue.openOffers.put(visitor,watch);\n            return;')
    cursor=0
    for k in keys:cursor=branch.index(k,cursor)+len(k)
    for k in ('getOffers(', 'readyCharts(', 'requestMerchant(', 'appendReadyOffers(', 'handoffForeignPending(', 'sendMerchantOffers(', 'watch.origin=', 'watch.expires=', 'watch.prefix=', 'schedule(', 'getChunk(', 'new WarmJob(', 'setPos('):
        assert k not in re.sub(r'//[^\n]*','',branch),k
    tail=branch.split('if(terminal){',2)[2].split('queue.openOffers.put',1)[0]
    assert tail.count('return;')==1 and 'clearRouteStatus' not in re.sub(r'//[^\n]*','',tail)
    assert branch.count('MerchantRouteStatusNetwork.send(')==1 and branch.count('queue.openOffers.put(')==1
    assert 'origin.distSqr(current)<=OPEN_ORIGIN_DRIFT_SQR' in s and 'Math.abs(dy)<=1&&horizontalDistance(origin,current)<=OPEN_ORIGIN_DRIFT_SQR' in s
    return keys
keys=audit(s)
cursor=s.index('        if(!merchantOriginStillLocal(level,merchant,watch.origin)){')
for k in keys:
    a=cursor
    # Some tokens repeat; remove the specific terminal branch beyond the preceding cursor.
    pos=s.find(k,a);assert pos!=-1,k
    cursor=pos+len(k)
    try:audit(s[:pos]+s[pos:].replace(k,'/* mutation */',1))
    except (AssertionError,ValueError):continue
    raise AssertionError(k)
def outcome(strict,shell,scope,identity,idle,stock,negotiated,oldNotice,priorSame):
    if not scope or not identity:return ('DROP',None,False,False)
    if strict:return ('STRICT',None,True,False)
    if not idle or not stock:return ('DROP',None,False,False)
    if shell:return ('PAUSE',None if oldNotice else 'caption' if negotiated else 'actionbar',True,False)
    return ('TERMINAL','caption' if negotiated else 'chat',False,priorSame)
def geom(dx,dy,dz,sameRegion=True):
    q=dx*dx+dz*dz
    return sameRegion and q+dy*dy<=4,sameRegion and q<=4 and abs(dy)<=1
# Actual tick 95 menu origin [1306,68,-1830], later [1305,68,-1828].
g=geom(-1,0,2);assert g==(False,False)
assert outcome(*g,True,True,True,True,True,False,True)==('TERMINAL','caption',False,True)
assert outcome(*g,True,True,True,True,False,False,False)==('TERMINAL','chat',False,False)
assert outcome(*geom(0,1,2),True,True,True,True,True,False,True)==('PAUSE','caption',True,False)
n=0
for dx,dy,dz in itertools.product(range(-3,4),repeat=3):
    for region,scope,identity,idle,stock,peer,prior,notice in itertools.product((False,True),repeat=8):
        strict,shell=geom(dx,dy,dz,region)
        state,message,retained,clearLead=outcome(strict,shell,scope,identity,idle,stock,peer,notice,prior)
        assert state!='STRICT' or strict
        assert state!='PAUSE' or shell and not strict
        if state=='TERMINAL':
            assert not retained and scope and identity and idle and stock and not strict and not shell
            assert message==('caption'if peer else'chat') and clearLead==prior
        if state=='DROP':assert not retained and message is None
        n+=1
print(json.dumps(dict(status='PASS_SOURCE_ONLY',sourceSHA=hashlib.sha256(s.encode()).hexdigest(),guardRemovals=len(keys),finiteCases=n,actualCompile=False,actualNative=False,actualClient=False,scope='Drift terminal caption/chat, no retained watch, no checkout/search changes; actual position geometry substituted, eligibility conditional.'),sort_keys=True))
