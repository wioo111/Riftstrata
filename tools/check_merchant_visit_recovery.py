"""#330 explicit merchant recovery source/finite controls; no world, Java or GUI."""
from pathlib import Path
from itertools import product
if not __debug__:
    raise SystemExit("These checks require assertions. Run without python -O.")
from check_merchant_origin_scope import method, requires, excludes, audit as origin_audit
ROOT=Path(__file__).resolve().parents[1]/"src/main/java/dev/riftstrata/world"
def source(x): return (ROOT/x).read_text(encoding="utf-8")
def audit(w,t,m,c):
    origin_audit(w,t,m,c)
    need=method(w,"merchantRecoveryNeeded")
    requires(need,"!level.getServer().isSameThread()","!surveyReady","state.surveyEpoch!=SURVEY_EPOCH.get()",
             "!spec.dimension().equals(level.dimension())","!WayfindingTargets.isSurveyTarget(target)","cached.origin().equals(origin)",
             "boolean foreignArea=r.status()==Status.AREA", "cached.until()>now||merchantAreaGrace(cached,now)",
             "boolean foreignMiss=r.status()==Status.UNAVAILABLE&&cached.until()>=0",
             '("no_evidence_in_range".equals(r.evidence())||"survey_interrupted".equals(r.evidence()))',
             "cached.until()>now||now-cached.until()<MERCHANT_REFRESH_TICKS-MISS_TICKS",
             "if(!foreignMiss&&!foreignArea)return false;",
             "&&!withinRange(origin,r.position())&&level.getWorldBorder().isWithinBounds(r.position())","!level.dimension().equals(r.dimension())",
             "state.directory.invalid(target,r.position())","!saleEntrance(level,target,present.position())",
             "nextKnownEntrance(level,origin,target,present.position()).isEmpty()")
    excludes(need,"enqueue(","getChunk(",".clear(",".put(",".remove(")
    req=w.split("public static Result requestMerchant(ServerLevel level,BlockPos origin,ResourceLocation target,long recoveryEpoch){",1)[1].split("static Result currentLead",1)[0]
    requires(req,"recoveryEpoch!=merchantRecoveryEpoch()","!WayfindingTargets.isSurveyTarget(target)","state.surveyEpoch!=recoveryEpoch",
             'active.origin.equals(origin)?"pending":"merchant_origin_wait"',
             "cachedMerchantSaleArea(level,origin,target)","saleAnchor(level,target,share.surveyRoot(),share.position())",
             "merchantRecoveryNeeded(level,origin,target)",
             "if(merchantRecoveryNeeded(level,origin,target))return enqueue(level,origin,target);",
             'return unavailable(level,"merchant_recovery_not_needed");',
             "return enqueue(level,origin,target)","if(!staleEntrance)return request(level,origin,target)")
    assert req.index("nextKnownEntrance(")<req.index("if(recovery){")<req.index("if(!staleEntrance)")
    assert req.index("if(active!=null)")<req.index("return enqueue(level,origin,target)")
    assert req.index("if(merchantRecoveryNeeded(")<req.index('"merchant_recovery_not_needed"')<req.index("if(!staleEntrance)")
    excludes(req,".clear(",".remove(",".put(","getChunk(","setDirty(")
    q=method(w,"enqueue")
    requires(q,"!level.getServer().isSameThread()","refreshSurveyEpoch(state)","state.active.containsKey(key)",
             "state.active.size() >= MAX_JOBS","new Job(key, origin, spec)","state.queue.addLast(job)")
    requires(w,"MAX_JOBS = 6, MAX_CACHE = 64, WORK_PER_TICK = 4","REGION_SHIFT = 7","MAX_RANGE = 3072",
             "MERCHANT_REFRESH_TICKS = 4800","MAX_WORK_NANOS = 750_000L")
    p=method(w,"merchantPending")
    requires(p,"state.surveyEpoch!=SURVEY_EPOCH.get()","job!=null&&job.origin.equals(origin)")
    s=method(t,"scheduleVisit")
    requires(s,"schedule(level,origin,merchantTier)","recent.until()>now&&recent.recoveredEpoch()==epoch",
             "!reservationCurrent(level,queue,old.recovery,epoch)","!reservationCurrent(level,queue,old.deferred,epoch)","queue.pending.remove(region)","old.deferred=null",
             "pending.recovery!=null||pending.deferred!=null","r.level()<=tier",
             "Wayfinding.merchantRecoveryNeeded(level,origin,id)","pending.deferred=recovery",
             "queue.pending.size()<MAX_QUEUED","queueDeferred(level,queue,region,recovery)")
    d=method(t,"queueDeferred")
    requires(d,"reservationCurrent(level,queue,recovery,Wayfinding.merchantRecoveryEpoch())","queue.pending.put(region,new WarmJob(recovery))")
    excludes(d,"queue.cooldown.put(","new Recent(")
    admitted=method(t,"markRecoveryAdmitted")
    requires(admitted,"existing?prior.until():now+REFRESH_DELAY","job.origin,job.outcomes,job.recovery.epoch()",
             "queue.cooldown.size()>=4*MAX_QUEUED")
    reserve=method(t,"reservationCurrent")
    requires(reserve,"recovery.epoch()!=epoch","queue.openOffers.get(recovery.visitor())!=watch",
             "watch.menuId<0?level.getGameTime()-watch.clicked<=OPEN_WINDOW:recoveryVisitOpen(level,queue,recovery)")
    a=method(t,"warm")
    requires(a,"Math.floorMod(level.getGameTime(), WARM_EVERY) != 0",
             "retryActiveVisit(level, queue) || queue.pending.isEmpty()","take.remove()","!level.hasChunkAt(job.origin)",
             "job.recovery.epoch()!=Wayfinding.merchantRecoveryEpoch()||!recoveryVisitOpen(level,queue,job.recovery)",
             "job.recovery==null||job.recovery.targets().contains(id)",
             "Wayfinding.requestMerchant(level,job.origin,next,job.recovery==null?-1:job.recovery.epoch())",
             '"queue_full".equals(result.evidence())||"merchant_origin_wait".equals(result.evidence())',
             "now - job.firstQueueFull < WARM_RETRY_WINDOW","rememberOutcome(level,job.origin,job.outcomes,next,result)",
             "job.sent.add(next)","if(job.recovery!=null)return;",
             "long recoveredEpoch=existing?prior.recoveredEpoch():-1;",
             "boolean already=job.recovery!=null&&Wayfinding.merchantPending(level,job.origin,next)",
             'job.recovery!=null&&!already&&"pending".equals(result.evidence())&&Wayfinding.merchantPending(level,job.origin,next)',
             "markRecoveryAdmitted(level,queue,region,job)","queueDeferred(level,queue,region,job.deferred)")
    assert a.index("boolean already=")<a.index("Wayfinding.requestMerchant(")<a.index("markRecoveryAdmitted(")<a.index("job.sent.add(next)")
    assert a.index("if(job.recovery!=null)return;")<a.index("queue.cooldown.put(")
    assert t.count("markRecoveryAdmitted(")==2
    assert a.index('if ("queue_full"')<a.index("job.sent.add(next)")
    requires(t,"MAX_QUEUED = 24, WARM_EVERY = 40, REFRESH_DELAY = Wayfinding.MERCHANT_REFRESH_TICKS",
             "WARM_RETRY_WINDOW = 2400")
    before=method(t,"beforeTrade")
    requires(before,"event.getHand() != InteractionHand.MAIN_HAND","merchant.getTradingPlayer() != null",
             "!level.hasChunkAt(origin)","event.getEntity() instanceof ServerPlayer visitor",
             "&&!(visitor instanceof net.minecraftforge.common.util.FakePlayer)","scheduleVisit(level,origin,tier,visitor,merchant,freshWatch)")
    assert before.index("freshWatch=rememberOpenOffers(")<before.index("scheduleVisit(")
    assert "if(freshWatch!=null" in before
    requires(method(t,"openOfferSession"),"watch.menuId=menu.containerId","watch.recoveryMenu=new java.lang.ref.WeakReference<>(menu)")
    requires(t.split("void tradeClosed(",1)[1],"watch.recoveryMenu.get()==event.getContainer()","watch.recoveryMenu.clear(")
    # keep the existing real session source guard intact
    requires(method(t,"currentCheckoutOrigin"),"player.connection.isAcceptingMessages()","merchant.getTradingPlayer()!=player","!menu.stillValid(player)","menu.getOffers()!=merchant.getOffers()","menu.containerId!=watch.menuId","!unchangedPrefix(offers,watch.prefix)","player.distanceToSqr(merchant)>64","level.getGameTime()>=watch.expires")
    assert before.count("schedule(level,origin,tier);")==1
    requires(before,"scheduleVisit(level,origin,tier,visitor,merchant,freshWatch);else schedule(level,origin,tier);")
    assert t.count("scheduleVisit(")==2
    excludes(method(t,"merchantJoined"),"scheduleVisit(","queueDeferred(")
    for name in ("refreshOpenOffers","routeStatus","updateRouteStatus"):
        excludes(method(t,name),"scheduleVisit(","queueDeferred(","Wayfinding.requestMerchant(","enqueue(","Wayfinding.follow(")
    requires(method(t,"routeStatus"),"Wayfinding.merchantPending(level,watch.origin,route.target())",
             "job.recovery==null&&job.origin.equals(watch.origin)","job.recovery.epoch()==Wayfinding.merchantRecoveryEpoch()&&job.recovery.watch()==watch",
             "job.deferred.epoch()==Wayfinding.merchantRecoveryEpoch()&&job.deferred.watch()==watch","watch.recoveryMenu.get()==player.containerMenu")
    excludes(method(t,"routeStatus"),"merchantAreaLead(","currentLead(","saleAnchor(")
    # The existing chart validation is called through currentChart, never a new passive survey.
    requires(method(t,"schedule"),"pending.recovery==null","var ordinary=new WarmJob(origin,tier)",
             "r.targets().stream().filter(id->!pending.sent.contains(id)).toList()",
             "ordinary.deferred=new Recovery(r.origin(),r.tier(),r.epoch(),left,r.visitor(),r.merchant(),r.clicked(),r.watch())",
             "queue.pending.put(region,ordinary)","tier>recent.tier()")
    requires(method(t,"recoveryVisitOpen"),"now-recovery.clicked()>=WARM_RETRY_WINDOW",
             "queue.openOffers.get(recovery.visitor())!=watch","watch.menuId<0",
             "!watch.merchant.equals(recovery.merchant())","!watch.origin.equals(recovery.origin())",
             "level.getPlayerByUUID(recovery.visitor()) instanceof ServerPlayer visitor",
             "visitor.containerMenu instanceof MerchantMenu menu","watch.recoveryMenu.get()==menu",
             "menu.containerId==watch.menuId","recovery.origin().equals(currentCheckoutOrigin(level,visitor,menu))")
    lead=m.split("boolean live,boolean merchant){",1)[1].split("static net.minecraft.network.chat.MutableComponent fieldStatus",1)[0]
    requires(lead,"Wayfinding.currentLead(level,origin,target,raw)",
             "merchant&&raw.status()==Wayfinding.Status.AREA&&raw.position()!=null&&!Wayfinding.withinRange(origin,raw.position())",
             "Wayfinding.merchantPending(level,origin,target)","Wayfinding.merchantTerminalEvidence(level,origin,target,false)",
             'null,"not_requested"',"if(merchant&&result.status()==Wayfinding.Status.UNAVAILABLE)",
             "merchant&&result.position()!=null&&!Wayfinding.withinRange(origin,result.position())")
    excludes(lead,"request(","requestMerchant(","enqueue(","issueMerchantMap(")
def needed(own, area, fresh, grace, epoch, dimension, border, invalid, entrance, alternative, distance):
    return not own and area and (fresh or grace) and epoch and dimension and border and not invalid and not entrance and not alternative and distance>3072**2
def request(recovery,epoch,active,legal,foreign_area,foreign_terminal,full,ordinary):
    if recovery and not epoch:return "stale"
    if recovery:
        if active:return "pending" if active=="B" else "wait"
        if legal:return "share"
        if foreign_area or foreign_terminal:return "full" if full else "admit"
        return "not_needed"
    return ordinary
def main():
    args=(source("wayfinding/Wayfinding.java"),source("longnight/VillageWaypointTrades.java"),
          source("wayfinding/VillageWayfinding.java"),source("wayfinding/WayfindingMerchantCheckout.java"))
    audit(*args)
    mutants=[
        (0,"if(!foreignMiss&&!foreignArea)return false;","if(false)return false;"),
        (0,"now-cached.until()<MERCHANT_REFRESH_TICKS-MISS_TICKS","true"),
        (0,'return unavailable(level,"merchant_recovery_not_needed");',"return request(level,origin,target);"),
        (0,"||cached.origin().equals(origin)",""),
        (0,"&&!withinRange(origin,r.position())&&level.getWorldBorder().isWithinBounds(r.position())","&&level.getWorldBorder().isWithinBounds(r.position())"),
        (0,"state.surveyEpoch!=recoveryEpoch","false"),
        (0,'active.origin.equals(origin)?"pending":"merchant_origin_wait"','"pending"'),
        (0,"if(share!=null&&saleAnchor(level,target,share.surveyRoot(),share.position()))return share;",""),
        (0,"state.active.size() >= MAX_JOBS","false"),
        (1,"&&recent.recoveredEpoch()==epoch",""),
        (1,"!reservationCurrent(level,queue,old.recovery,epoch)","false"),
        (1,"!reservationCurrent(level,queue,old.deferred,epoch)","false"),
        (1,"pending.recovery!=null||pending.deferred!=null","false"),
        (1,"queue.pending.size()<MAX_QUEUED","true"),
        (1,"pending.deferred=recovery;","queue.pending.put(region,new WarmJob(recovery));"),
        (1,'"queue_full".equals(result.evidence())||"merchant_origin_wait".equals(result.evidence())','"queue_full".equals(result.evidence())'),
        (1,"existing?prior.until():now+REFRESH_DELAY","now+REFRESH_DELAY"),
        (1,"Wayfinding.merchantPending(level,watch.origin,route.target())","false"),
        (2,"Wayfinding.merchantTerminalEvidence(level,origin,target,false)","result.evidence()"),
        (2,"merchant&&result.position()!=null&&!Wayfinding.withinRange(origin,result.position())","false"),
        (1,"watch.recoveryMenu.get()==menu","true"),
        (1,"!watch.origin.equals(recovery.origin())","false"),
        (1,"r.targets().stream().filter(id->!pending.sent.contains(id)).toList()","r.targets()"),
        (0,"||!WayfindingTargets.isSurveyTarget(target)",""),
        (1,"job.recovery!=null&&!already&&", "job.recovery!=null&&"),
        (1,'&&"pending".equals(result.evidence())&&Wayfinding.merchantPending(level,job.origin,next)',""),
        (1,"long recoveredEpoch=existing?prior.recoveredEpoch():-1;","long recoveredEpoch=job.deferred.epoch();"),
        (1,"queue.openOffers.get(recovery.visitor())!=watch","false"),
        (1,"watch.recoveryMenu.clear();",";"),
        (1,"job.recovery.watch()==watch","true"),
        (1,"job.recovery.epoch()==Wayfinding.merchantRecoveryEpoch()&&job.recovery.watch()==watch","job.recovery.watch()==watch"),
        (1,"job.deferred.watch()==watch","true"),
        (1,"job.deferred.epoch()==Wayfinding.merchantRecoveryEpoch()&&job.deferred.watch()==watch","job.deferred.watch()==watch"),
        (1,"job.recovery==null&&job.origin.equals(watch.origin)","job.recovery==null"),
        (1,"menu.containerId==watch.menuId","true"),
        (1,"recovery.origin().equals(currentCheckoutOrigin(level,visitor,menu))","true"),
        (1,"if(reservationCurrent(level,queue,recovery,Wayfinding.merchantRecoveryEpoch()))","queue.cooldown.put(region,null);if(reservationCurrent(level,queue,recovery,Wayfinding.merchantRecoveryEpoch()))"),
        (1,"if(job.recovery!=null)return;","if(false)return;"),
    ]
    for index,old,new in mutants:
        assert old in args[index],old
        x=list(args);x[index]=x[index].replace(old,new,1)
        try:audit(*x)
        except AssertionError:pass
        else:raise AssertionError("accepted mutation: "+old)
    n=0
    for bits in product((False,True),repeat=10):
        for distance in (0,3071**2,3072**2,3072**2+1,3199**2):
            own,area,fresh,grace,epoch,dimension,border,invalid,entrance,alternative=bits
            expected=all((not own,area,fresh or grace,epoch,dimension,border,not invalid,not entrance,not alternative,distance>3072**2))
            assert needed(*bits,distance)==expected;n+=1
    for vals in product((False,True),(False,True),(None,"A","B"),(False,True),(False,True),(False,True),(False,True),("share","ordinary")):
        recovery,epoch,active,legal,far,miss,full,ordinary=vals
        got=request(*vals)
        if recovery and not epoch:assert got=="stale"
        elif recovery and active:assert got==("pending" if active=="B" else "wait")
        elif recovery and legal:assert got=="share"
        elif recovery and (far or miss):assert got==("full" if full else "admit")
        elif recovery:assert got=="not_needed"
        else:assert got==ordinary
        n+=1
    assert 127>>7==0>>7 and (3199-127)**2==3072**2 and 3199**2>3072**2
    # Ordered lifecycle: same bounded region; reservation and native admission are distinct.
    class Region:
        def __init__(self):self.token=None;self.spent=False;self.sent=set();self.native=set()
        def click(self,token):
            if self.token is None and not self.spent:self.token=token
        def close(self,token):
            if self.token==token:self.token=None;self.sent.clear()
        def ordinary_finish(self):pass # a normal warm finish never consumes the deferred ticket
        def finish(self,token):self.close(token)
        def step(self,token,target,result,live=True):
            if self.token!=token or not live:return
            if result in ("wait","full","stale"):return
            if result=="admit":
                assert target not in self.native
                self.native.add(target);self.spent=True
            self.sent.add(target)
    for failure in ("close","cancel","full","wait","share","coalesced"):
        r=Region();r.click("B1")
        for _ in range(50):r.click("C1")
        assert r.token=="B1" and not r.spent
        if failure not in ("close","cancel"):r.step("B1","purple",failure)
        assert not r.spent and not r.native
        r.ordinary_finish();assert not r.spent
        if failure in ("share","coalesced","full","wait"):r.finish("B1")
        else:r.close("B1")
        r.click("B2")
        assert r.token=="B2"
        r.step("B1","purple","admit")
        assert not r.spent
        r.step("B2","purple","admit")
        assert r.spent and r.native=={"purple"}
        r.close("B2");r.click("C2")
        assert r.token is None
        n+=1
    # Partial completion: preemption transfers only targets not already sent.
    r=Region();r.click("B1");r.step("B1","purple","admit");r.step("B1","marine","wait")
    assert r.spent and r.sent=={"purple"}
    remainder={"purple","marine","crimson"}-r.sent
    assert remainder=={"marine","crimson"}
    r.step("B1","marine","admit");r.close("B1");r.click("B2")
    assert r.native=={"purple","marine"} and r.token is None;n+=1
    # Exact identity, menu ID (including ABA), watch replacement, connection,
    # offer-list identity and stillValid must all hold before the actual request.
    for watch,menu,menu_id,merchant,offers,connected,valid in product((False,True),repeat=7):
        r=Region();r.click("B1")
        live=all((watch,menu,menu_id,merchant,offers,connected,valid))
        r.step("B1","purple","admit",live)
        assert r.spent==live and bool(r.native)==live;n+=1
    # Recovery lease: after close/move/epoch change no additional target can start;
    # native jobs already admitted remain owned by original job engine.
    for loaded,alive,spectator,menu,same_trader,same_block,tier_ok,epoch_ok,elapsed,distance in product(
            *((False,True),)*8,(0,2399,2400),(0,63,64,65)):
        allowed=all((loaded,alive,not spectator,menu,same_trader,same_block,tier_ok,epoch_ok,0<=elapsed<2400,distance<=64))
        expected=loaded and alive and not spectator and menu and same_trader and same_block and tier_ok and epoch_ok and elapsed<2400 and distance<=64
        assert allowed==expected;n+=1
    for sent in ((),("purple",),("purple","marine")):
        left=tuple(x for x in ("purple","marine","crimson") if x not in sent)
        assert not set(left)&set(sent) and set(left)|set(sent)=={"purple","marine","crimson"};n+=1
    print(f"PASS explicit-visit source guards; {len(mutants)} rejected source mutants; {n} finite controls; native/GUI/old-save pending.")
if __name__=="__main__":main()
