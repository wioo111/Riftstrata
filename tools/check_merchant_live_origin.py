"""Source/finite regression for the native cartographer menu opening origin.
No Minecraft, JVM or synthetic success claim. Run from the current source tree.
"""
from itertools import product
from pathlib import Path
import hashlib,re,json

ROOT=Path(__file__).resolve().parents[1]
J='src/main/java/dev/riftstrata/world/longnight/VillageWaypointTrades.java'
# SHA-256 of the 15 pre-change method bodies in the R91 source tree
# d9e2947a42c63c34f3080b0b42e89c55627b7a67d7132b2fca829c6e92e1ee8c.
# Keep the exact body comparison valid in shallow clones and source archives.
BASELINE = {
    'currentCheckoutOrigin': 'bc0f7c6092a2cbe0bcf773ab6afb2e8ee0a0e2c1e17e15149c1122e0441ff884',
    'refreshOpenOffers': '143d6a43bc0e11d7d15c25c57b7d5c4fca641f14e53f83d4590ecc30e2b12b08',
    'openOfferSession': 'c02a19c8c00108241cf173d70e307dd7be3f54c10b0b4f023fcbdfca4a658fa5',
    'beforeTrade': 'fddd6f6bb386d1fe02c070d09bf48b70ab01af74fde15d0b2b6d519a8b7a1313',
    'scheduleVisit': '68f1b82ecdd7a9b2540b26d62cd7d4c23ef0fb399c245d8577ecda10cdc8071f',
    'schedule': 'e88410dbeff09146f3a546298d35f7b361345f64a1956a06472a7ba2c6f87324',
    'reservationCurrent': '8e252ab74c9cf09c1498cbaa57ef959577812fec3a04fade4f35f058f41cd096',
    'recoveryVisitOpen': 'd1180b4e89eca173c9e8ce4552dab899bc39a6b7091b748baea6f7d308ed3c15',
    'warm': '78e6923eae2ff9fe2abf5444bb7ea8831eedad25336d35afb8542923fc911bf4',
    'readyCharts': 'a01a61574c8a18199c89fff13d1aba169d872df0c7cbbb35d3c1e7d28608d6f3',
    'routeStatus': '335750123aeaba42003caa14939ffdc2df6c709a573c0358691ab545037a8e07',
    'updateRouteStatus': 'a61bb6a68519259b0e8f9606e2d0fc640e4a9b6be89886260b1ad34878d10974',
    'idlePayments': '5828a7a945421844b83f66cae19b5f80f744c15172e22f7615f7f6cd3e1d274d',
    'unchangedPrefix': '15d7603f1dcddab31a5014d9385f51b0ffa0a40988846707e21a77f8913fd561',
    'appendReadyOffers': '17a49666040b8e71fa5b01bcbc4665e26a9c91ed63833927fc1135f432d1a20f',
}
def matches_baseline(name, body):
    return hashlib.sha256(body.encode('utf-8')).hexdigest() == BASELINE[name]

new=(ROOT/J).read_text(encoding='utf-8')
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
# R118: exact new terminal-notice block; historical assertions below execute
# against the exact R117 projection after this source guard.
DRIFT_OLD = '            if(!idlePayments(menu)||!merchantOriginPauseShell(level,merchant,watch.origin)\n                    ||saved==null||!plainRows(saved)||!unchangedPrefix(saved,watch.prefix)\n                    ||saved.size()>=MAX_NATIVE_ROWS\n                    ||!roomForLateMap(merchant,watch.tier,offeredTargets(saved))&&!hasRouteRow(saved)){\n                clearRouteStatus(player,watch);return;\n            }\n            var notice=menuStatus("origin_moved");\n            if(watch.statusSession!=0&&MerchantRouteStatusNetwork.present(player)){\n                if(!notice.equals(watch.lastStatus)){\n                    MerchantRouteStatusNetwork.send(player,watch.menuId,watch.statusSession,notice);\n                    watch.lastStatus=notice;watch.repeatInitialStatus=false;\n                }\n            }else if(!watch.originPauseNoticeSent){\n                player.displayClientMessage(notice,true);watch.originPauseNoticeSent=true;\n            }\n'
DRIFT_NEW = '            if(!idlePayments(menu)||saved==null||!plainRows(saved)||!unchangedPrefix(saved,watch.prefix)\n                    ||saved.size()>=MAX_NATIVE_ROWS\n                    ||!roomForLateMap(merchant,watch.tier,offeredTargets(saved))&&!hasRouteRow(saved)){\n                clearRouteStatus(player,watch);return;\n            }\n            boolean terminal=!merchantOriginPauseShell(level,merchant,watch.origin);\n            if(terminal){\n                // A terminal notice is not another pause. Stay within the\n                // same live, loaded menu, trader and original world boundary.\n                var current=merchant.blockPosition();\n                if(merchant.level()!=level||level.isOutsideBuildHeight(watch.origin)\n                        ||level.isOutsideBuildHeight(current)||!level.getWorldBorder().isWithinBounds(watch.origin)\n                        ||!level.getWorldBorder().isWithinBounds(current)||!level.hasChunkAt(watch.origin)\n                        ||!level.hasChunkAt(current)){\n                    clearRouteStatus(player,watch);return;\n                }\n            }\n            var notice=menuStatus("origin_moved");\n            if(watch.statusSession!=0&&MerchantRouteStatusNetwork.present(player)){\n                if(terminal||!notice.equals(watch.lastStatus)){\n                    MerchantRouteStatusNetwork.send(player,watch.menuId,watch.statusSession,notice);\n                    watch.lastStatus=notice;watch.repeatInitialStatus=false;\n                }\n            }else if(terminal||!watch.originPauseNoticeSent){\n                // Chat survives the native trade screen for a legacy peer.\n                player.displayClientMessage(notice,!terminal);watch.originPauseNoticeSent=true;\n            }\n            if(terminal){\n                // No null packet after the final caption: the client clears it\n                // on closing/opening that screen. This watch was already removed.\n                var prior=queue.closeLeads.get(visitor);\n                if(prior!=null&&prior.menuId()==watch.menuId)clearLead(level,visitor);\n                watch.recoveryMenu=null;\n                forgetShown(watch);\n                watch.lastStatus=null;\n                return;\n            }\n'
def before_drift(s):
    from merchant_copy119_inverse import before_merchant_copy
    s=before_merchant_copy(s)
    # Restore only the seven reviewed local references for the historic body check.
    assert s.count('freshEvidence')==4 and s.count('priorEvidence')==3
    s=s.replace('freshEvidence','exact').replace('priorEvidence','exact')
    assert hashlib.sha256(s.encode()).hexdigest()=='f6af3d0c68cad11c9dd6e29e0115e99aa32d05fd697b759182578bee5e1536d0'
    assert s.count(DRIFT_NEW)==1
    return s.replace(DRIFT_NEW,DRIFT_OLD)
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
        if n=='refreshOpenOffers':
            # R116: exact passive branch only, then retain the original historical inverse.
            pause = '        if(!merchantOriginStillLocal(level,merchant,watch.origin)){\n            // No economic operation outside the original radius. A still\n            // valid idle menu may retain only its bounded passive status;\n            // do not evaluate ready charts or hand off any recovery.\n            // The original opened list is weakly retained for passive checks.\n            // Do not call a live getOffers() outside the original radius:\n            // vanilla can lazily create a list. Current authority is rechecked\n            // by the original strict branch if the merchant returns.\n            var saved=watch.openedOffers==null?null:watch.openedOffers.get();\n            if(!idlePayments(menu)||!merchantOriginPauseShell(level,merchant,watch.origin)\n                    ||saved==null||!plainRows(saved)||!unchangedPrefix(saved,watch.prefix)\n                    ||saved.size()>=MAX_NATIVE_ROWS\n                    ||!roomForLateMap(merchant,watch.tier,offeredTargets(saved))&&!hasRouteRow(saved)){\n                clearRouteStatus(player,watch);return;\n            }\n            var notice=menuStatus("origin_moved");\n            if(watch.statusSession!=0&&MerchantRouteStatusNetwork.present(player)){\n                if(!notice.equals(watch.lastStatus)){\n                    MerchantRouteStatusNetwork.send(player,watch.menuId,watch.statusSession,notice);\n                    watch.lastStatus=notice;watch.repeatInitialStatus=false;\n                }\n            }else if(!watch.originPauseNoticeSent){\n                player.displayClientMessage(notice,true);watch.originPauseNoticeSent=true;\n            }\n            // Same watch, same queue capacity/expiry. If the merchant returns\n            // within the original radius the ordinary refresh may resume.\n            queue.openOffers.put(visitor,watch);\n            return;\n        }\n'
            if pause in body:
                assert body.count(pause)==1
                body=body.replace(pause,'')
                after='        if(menu.getOffers()!=merchant.getOffers()){clearRouteStatus(player,watch);return;}\n'
                capture='        if(watch.openedOffers==null||watch.openedOffers.get()!=offers)watch.openedOffers=new java.lang.ref.WeakReference<>(offers);\n'
                assert body.count(after)==body.count(capture)==1
                body=body.replace(after,'').replace(capture,'')
                anchor='                ||player.distanceToSqr(merchant)>64){clearRouteStatus(player,watch);return;}'
                assert body.count(anchor)==1
                body=body.replace(anchor,'                ||!merchantOriginStillLocal(level,merchant,watch.origin)\n                ||player.distanceToSqr(merchant)>64||menu.getOffers()!=merchant.getOffers()){clearRouteStatus(player,watch);return;}')
            hook='''        if(offers.size()<MAX_NATIVE_ROWS&&(roomForLateMap(merchant,watch.tier,offered)||hasRouteRow(offers))){
            queue.openOffers.put(visitor,watch);
            if(ready!=null)handoffForeignPending(level,queue,player,menu,merchant,watch,ready);
        }'''
            assert body.count(hook)==1 and s.count('handoffForeignPending(level,queue,player,menu,merchant,watch,ready)')==1
            assert body.index('if(!plainRows(offers)||!unchangedPrefix(offers,watch.prefix))')<body.index(hook)
            body=body.replace(hook,'        if(offers.size()<MAX_NATIVE_ROWS&&(roomForLateMap(merchant,watch.tier,offered)||hasRouteRow(offers)))queue.openOffers.put(visitor,watch);')
        assert body.count('!merchantOriginStillLocal(level,merchant,watch.origin)')==1
        assert matches_baseline(n, body.replace('!merchantOriginStillLocal(level,merchant,watch.origin)',
                            '!merchant.blockPosition().equals(watch.origin)||!level.hasChunkAt(watch.origin)')), n
    for n in ('openOfferSession','beforeTrade','scheduleVisit','schedule','reservationCurrent','recoveryVisitOpen',
              'warm','readyCharts','routeStatus','updateRouteStatus','idlePayments','unchangedPrefix','appendReadyOffers'):
        body=method(s,n)
        if n=='openOfferSession':
            capture='        var openedOffers=merchant.getOffers();\n        watch.prefix=List.copyOf(openedOffers);\n        watch.openedOffers=new java.lang.ref.WeakReference<>(openedOffers);'
            if capture in body:
                assert body.count(capture)==1
                body=body.replace(capture,'        watch.prefix=List.copyOf(merchant.getOffers());')
            claim='        claimWarmBatch(level,queue,player,menu,watch);\n'
            assert body.count(claim)==1 and s.count('claimWarmBatch(level,queue,player,menu,watch)')==1
            assert body.index('watch.prefix=List.copyOf(merchant.getOffers());')<body.index(claim)
            body=body.replace(claim,'')
        if n=='warm':
            redirect='''            var requestOrigin=warmRequestOrigin(level,queue,job,next);
            var result = requestOrigin.equals(job.origin)
                    ?Wayfinding.requestMerchant(level,job.origin,next,job.recovery==null?-1:job.recovery.epoch())
                    :Wayfinding.requestMerchant(level,requestOrigin,next,-1);'''
            history='''            // The batch's history belongs to its old origin. A redirected
            // target keeps only the native cache proof at the actual new origin.
            if(requestOrigin.equals(job.origin))rememberOutcome(level,job.origin,job.outcomes,next,result);
            else job.outcomes.remove(next);'''
            assert body.count(redirect)==body.count(history)==1 and s.count('warmRequestOrigin(level,queue,job,next)')==1
            assert body.index(redirect)<body.index(history)<body.index('job.sent.add(next);')
            body=body.replace(history,'            rememberOutcome(level,job.origin,job.outcomes,next,result);').replace(redirect,'            var result = Wayfinding.requestMerchant(level,job.origin,next,job.recovery==null?-1:job.recovery.epoch());')
            hook='''            // A queued click handoff cannot spend a ticket on a replacement
            // foreign answer or a new active task. Ordinary recovery unchanged.
            if(job.recovery!=null&&next.equals(job.recovery.watch().handoffTarget)
                    &&(!(level.getPlayerByUUID(job.recovery.visitor()) instanceof ServerPlayer handoffPlayer)
                        ||!(handoffPlayer.containerMenu instanceof MerchantMenu handoffMenu)||!idlePayments(handoffMenu)
                        ||job.recovery.watch().handoffProof==null||!Wayfinding.merchantForeignFailure(level,
                        job.origin,next,job.recovery.watch().handoffProof)))return;
'''
            assert body.count(hook)==1 and body.index(hook)<body.index('Wayfinding.requestMerchant(level,job.origin,next')
            body=body.replace(hook,'')
        if n=='routeStatus':
            # Only the three exact reviewed display hooks. No skipped lines.
            for hook,original in (
                ('        var offers=merchant.getOffers();\n        var shown=shownRoute(player,watch);\n        var exact=java.util.EnumSet.noneOf(Wayfinding.Status.class);\n        var stock=routeStock(level,offers,shown==null?VillageWayfinding.CORRUPTION:shown.target(),exact);', '        var offers=merchant.getOffers();\n        var stock=routeStock(level,offers);'),
                ('        if(shown!=null)return shownStatus(level,merchant,watch,shown,stock,exact,ready);\n        if(watch.tier==1&&merchant instanceof Villager&&exact.contains(Wayfinding.Status.ENTRANCE)\n                &&player.containerMenu instanceof MerchantMenu menu&&idlePayments(menu)){\n            var purple=VillageWayfinding.routeFor(VillageWayfinding.CORRUPTION);\n            if(purple!=null)return menuStatus("novice_chart",Component.translatable(purple.nameKey()),physicalClue(purple));\n        }\n        if(stock.entrance())return menuStatus("available");', '        if(stock.entrance())return menuStatus("available");'),
                ('        watch.reopenTarget=sameTargetReady(level,watch,stock,ready,shown);\n        var refreshed=verifiedRefreshed(level,watch,offers,merchant);\n        if(refreshed!=null&&(shown==null||watch.repaired!=null&&shown.target().equals(watch.repaired.chart().route().target())))\n            return refreshed;\n        if(watch.reopenTarget!=null&&(shown==null||shown.target().equals(watch.reopenTarget)))\n            return menuStatus("reopen_required",Component.translatable("riftstrata.wayfinding.short."+watch.reopenTarget.getPath()));', '        watch.reopenTarget=sameTargetReady(level,watch,stock,ready);\n        var refreshed=verifiedRefreshed(level,watch,offers,merchant);\n        if(refreshed!=null)return refreshed;\n        if(watch.reopenTarget!=null)return menuStatus("reopen_required",\n            Component.translatable("riftstrata.wayfinding.short."+watch.reopenTarget.getPath()));'),
            ):
                assert body.count(hook)==1
                body=body.replace(hook,original)
        assert matches_baseline(n, body),n
    opened=method(s,'openOfferSession')
    capture='        var openedOffers=merchant.getOffers();\n        watch.prefix=List.copyOf(openedOffers);\n        watch.openedOffers=new java.lang.ref.WeakReference<>(openedOffers);'
    if capture in opened:
        assert opened.count(capture)==1
        opened=opened.replace(capture,'        watch.prefix=List.copyOf(merchant.getOffers());')
    requires(opened,'!merchant.blockPosition().equals(watch.origin)',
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
new=before_drift(new)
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
    if name=='frozen':
        # The same literal is now in warmRequestOrigin. Mutate the original checkout method.
        start=new.index('public static @javax.annotation.Nullable BlockPos currentCheckoutOrigin(')
        mutant=new[:start]+new[start:].replace(a,b,1)
    else:mutant=new.replace(a,b,1)
    try:audit(mutant)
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
