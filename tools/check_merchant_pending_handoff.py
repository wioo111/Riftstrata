"""Finite state and exact source surgery checks. No Forge or Java invocation."""
from pathlib import Path
from itertools import product
import hashlib,json,re
R=Path(__file__).resolve().parents[1]
V='src/main/java/dev/riftstrata/world/longnight/VillageWaypointTrades.java'
W='src/main/java/dev/riftstrata/world/wayfinding/Wayfinding.java'
v=(R/V).read_text(encoding='utf-8');w=(R/W).read_text(encoding='utf-8')
# Exact pre-handoff Wayfinding.java in the R96 tree
# 7b623420ee95fde9072d2b40ce112c820499692a0794181bfdeb297868854a3c.
# Compare against the reviewed original, independent of local Git history.
BASELINE_SHA256 = '4aa9e00847e6ac36740bd4dc2e561cb8ceb7dbec28020c1ae640b50fd6d3f62a'
def require(s,*xs):
 for x in xs:assert s.count(x)>=1,x
def audit(v,w):
 require(v,'final Map<ResourceLocation,Wayfinding.MerchantForeignPending> foreignPending=new LinkedHashMap<>();',
  'Wayfinding.merchantForeignPending(level,origin,route.target())','if(route.level()>Math.max(2,tier))continue;',
  'watch.foreignPending.put(route.target(),observed)','queue.openOffers.get(player.getUUID())!=watch',
  '!watch.origin.equals(currentCheckoutOrigin(level,player,menu))','!idlePayments(menu)||queue.openOffers.get(player.getUUID())!=watch',
  'now-watch.clicked>=WARM_RETRY_WINDOW','e.getValue().epoch()!=epoch',
  'recent.recoveredEpoch()==epoch','pending.recovery!=null||pending.deferred!=null',
  'queue.pending.size()>=MAX_QUEUED','!Wayfinding.merchantForeignFailure(level,watch.origin,target,e.getValue())',
  'ready.stream().anyMatch(c->c.route().target().equals(target))',
  'epoch,List.of(target)','merchant.getUUID(),watch.clicked,watch','!reservationCurrent(level,queue,recovery,epoch)',
  'pending.deferred=recovery','else queueDeferred(level,queue,region,recovery);',
  'watch.handoffTarget=target;','watch.handoffProof=e.getValue();',
  'next.equals(job.recovery.watch().handoffTarget)','!idlePayments(handoffMenu)',
  'job.origin,next,job.recovery.watch().handoffProof)')
 assert v.count('watch.foreignPending.put(')==1 and v.count('handoffForeignPending(level,queue,player,menu,merchant,watch,ready)')==1
 a=v.index('private static void handoffForeignPending(');b=v.index('private static final String MENU_STATUS',a)
 helper=v[a:b]
 assert all(x not in helper for x in ('requestMerchant(','schedule(','markRecoveryAdmitted(','getChunk(','setPos(','new WarmJob('))
 assert helper.index('watch.foreignPending.clear();',helper.index('watch.handoffProof=e.getValue();'))<helper.rindex('return;')
 require(w,'state.active.get(Key.forOrigin(target,origin))','job==null||job.origin.equals(origin)',
  'new MerchantForeignPending(job.origin.immutable(),state.surveyEpoch,level.getGameTime(),job.completionIdentity)',
  'observed.epoch()!=SURVEY_EPOCH.get()','merchantRegionKey(observed.origin())!=merchantRegionKey(origin)',
  'state.active.containsKey(key)','cached.until()-MISS_TICKS>=observed.observedAt()',
  'cached.origin().equals(observed.origin())','cached.result().status()==Status.UNAVAILABLE',
  '"no_evidence_in_range".equals(cached.result().evidence())||"survey_interrupted".equals(cached.result().evidence())',
  '&&merchantRecoveryNeeded(level,origin,target)')
 require(w,'public static boolean merchantUnrequested(ServerLevel level,BlockPos origin,ResourceLocation target)',
  'state.active.containsKey(key)||state.answers.containsKey(key)','"not_requested".equals(present.evidence())')
 a=w.index('    /** Read-only observation captured only');b=w.index('    public static boolean merchantPending(',a)
 require(w,'final Object completionIdentity=new Object();','@Nullable Object completionIdentity',
  'cached.completionIdentity()!=null&&cached.completionIdentity()==observed.completionIdentity()',
  'new Cached(result, until, origin.immutable(),until>=0?completionIdentity:null)',
  'new Cached(previous.result(),AREA_RECHECK,previous.origin(),null)',
  'level.getGameTime() + life,job.completionIdentity)')
 # Prove that only the reviewed identity plumbing and foreign helpers differ from the old native behavior.
 x=w[:a]+w[b:]
 patches=(
 ('private record Cached(Result result, long until, BlockPos origin, @Nullable Object completionIdentity) {}','private record Cached(Result result, long until, BlockPos origin) {}'),
 ('        // An opaque object carries no Job/world reference and is never reused.\n        final Object completionIdentity=new Object();\n',''),
 ('long until,Object completionIdentity) {','long until) {'),
 ('new Cached(result, until, origin.immutable(),until>=0?completionIdentity:null)','new Cached(result, until, origin.immutable())'),
 ('new Cached(previous.result(),AREA_RECHECK,previous.origin(),null)','new Cached(previous.result(),AREA_RECHECK,previous.origin())'),
 ('level.getGameTime() + life,job.completionIdentity)','level.getGameTime() + life)'))
 for n,o in patches:
  assert x.count(n)==1,n
  x=x.replace(n,o)
 # Exact later 9ae0791a8c6441f26a55eab959172db7970f18fde555610f1ce9cdfe36532fc6 survey fairness changes.
 # Both must match completely, once. Retain the original full R96 inverse
 # digest for every remaining byte; an absent/modified fairness hunk fails.
 fairness_patches=(
  ('            if(level.getGameTime()-scan.startedTick()>=(scan.planningStarted?1200:120)){\n                job.unresolvedSurvey=true;\n                // A completed absence whose plan never entered the worker is\n                // one unresolved candidate, not an outstanding I/O timeout.\n                // Retire this exact slot at its original deadline; never\n                // extend it, publish an answer from it, or restart the slot.\n                boolean missedPlanSlot=scan.expiredPlanWait();\n                job.detachAbyssScan();\n                return !missedPlanSlot||distantComplete(job,job.step-1-localCount);\n            }\n',
   '            if(level.getGameTime()-scan.startedTick()>=(scan.planningStarted?1200:120)){\n                job.unresolvedSurvey=true;\n                job.detachAbyssScan();\n                return true;\n            }\n'),
  ('    /** First-ready admission within the existing bounded roster; never enqueue\n     * a native task or inspect world data here. A true return is only permission\n     * to attempt the original guarded submission, not proof of target validity. */\n    static boolean planTurn(ServerLevel level,WayfindingTargets.AbyssScan request){\n        var state=LEVELS.get(level);\n        if(state==null||!surveyReady||state.surveyEpoch!=SURVEY_EPOCH.get()\n                ||!state.abyssInFlight.contains(request))return false;\n        long now=level.getGameTime();\n        WayfindingTargets.AbyssScan first=null;\n        for(var scan:state.abyssInFlight){\n            // Detached/completed native tasks retain their old ownership until\n            // reclaimable. Only attached, ready and currently eligible waiters\n            // can arbitrate a new submission. Ties retain insertion order.\n            if(!scan.readyPlanWait()||scan.nextPlanAttemptTick>now||now-scan.startedTick()>=120)continue;\n            if(first==null||scan.planReadyTick<first.planReadyTick)first=scan;\n        }\n        return first==request;\n    }\n\n',
   ''),
 )
 for n,o in fairness_patches:
  assert x.count(n)==1,n
  x=x.replace(n,o,1)
 from merchant_copy119_inverse import before_wayfinding_copy
 x=before_wayfinding_copy(x)
 from purple_wet125_inverse import before_wet125
 x=before_wet125("Wayfinding",x)
 assert hashlib.sha256(x.encode('utf-8')).hexdigest()==BASELINE_SHA256
audit(v,w)
# Source negative mutations preserve all other source bytes.
mut=[(v,w,'watch.foreignPending.put(route.target(),observed)','watch.foreignPending.put(route.target(),null)',0),
(v,w,'!idlePayments(menu)||queue.openOffers','false||queue.openOffers',0),
(v,w,'epoch,List.of(target)','epoch,List.of()',0),
(v,w,'watch.handoffProof=e.getValue();','watch.handoffProof=null;',0),
(v,w,'!idlePayments(handoffMenu)','false',0),
(v,w,'cached.origin().equals(observed.origin())','true',1),
(v,w,'cached.until()-MISS_TICKS>=observed.observedAt()','true',1),
(v,w,'observed.epoch()!=SURVEY_EPOCH.get()','false',1)]
for vs,ws,a,b,i in mut:
 try:audit(vs.replace(a,b,1) if i==0 else vs,ws.replace(a,b,1) if i==1 else ws)
 except AssertionError:pass
 else:raise AssertionError(a)
# Model the new grant only. Existing ordinary region limits and menu gates are independent inputs.
def reserve(captured,foreign_terminal,still_valid,epoch,room,existing,recovered,idle,positive,expired,already):
 return captured and foreign_terminal and still_valid and epoch and room and not existing and not recovered and idle and not positive and not expired and not already
cases=0
for bits in product((False,True),repeat=11):
 actual=reserve(*bits)
 assert actual== (bits==(True,True,True,True,True,False,False,True,False,False,False))
 cases+=1
# Actual observed M96b sequence, not synthetic native PASS.
args=[True,False,True,True,True,False,False,True,False,False,False]
assert not reserve(*args) # 248 pending foreign
args[1]=True
assert reserve(*args) # 1420 actual foreign terminal: only modeled grant
args[-1]=True
assert not reserve(*args) # no rearm at 1620 even if expired cache remains
# Unique completion authority: source and timestamp alone cannot distinguish A1 and A2.
a1=object();a2=object();other=object()
def authorizes(observed,cached,active,source,same_region,epoch,now,finished,terminal,menu,idle):
 return (cached is not None and cached is observed and not active and source and same_region and epoch
         and finished<=now and terminal and menu and idle)
assert authorizes(a1,a1,False,True,True,True,1420,1419,True,True,True)
for token in (a2,other,None):
 for finished in (248,1419,1420,1620):
  assert not authorizes(a1,token,False,True,True,True,1620,finished,True,True,True)
# Same-coordinate completion at same tick is still a different native job.
assert not authorizes(a1,a2,False,True,True,True,1420,1420,True,True,True)
for flags in product((False,True),repeat=7):
 active,source,region,epoch,terminal,menu,idle=flags
 assert authorizes(a1,a1,active,source,region,epoch,1420,1419,terminal,menu,idle)==(flags==(False,True,True,True,True,True,True))
 cases+=1
for a,b in [('cached.completionIdentity()==observed.completionIdentity()','true'),('until>=0?completionIdentity:null','completionIdentity'),('AREA_RECHECK,previous.origin(),null','AREA_RECHECK,previous.origin(),previous.completionIdentity()'),('level.getGameTime() + life,job.completionIdentity)','level.getGameTime() + life,new Object())')]:
 try:audit(v,w.replace(a,b,1))
 except AssertionError:pass
 else:raise AssertionError(a)
# Negative controls for the exact fairness inverse, plus an unchanged-region mutation.
fair_mutations=[('boolean missedPlanSlot=scan.expiredPlanWait();', 'boolean missedPlanSlot=true;'), ('return !missedPlanSlot||distantComplete(job,job.step-1-localCount);', 'return true;'), ('scan.nextPlanAttemptTick>now', 'scan.nextPlanAttemptTick<now'), ('now-scan.startedTick()>=120', 'now-scan.startedTick()>=121'), ('scan.planReadyTick<first.planReadyTick', 'scan.planReadyTick<=first.planReadyTick'), ('return first==request;', 'return true;'), ('private static boolean distantComplete(Job job, int distant) {', 'private static boolean distantComplete(Job job, int distant) { /* unexpected */')]
for a,b in fair_mutations:
 assert w.count(a)==1,a
 try:audit(v,w.replace(a,b,1))
 except AssertionError:pass
 else:raise AssertionError(a)
print(json.dumps(dict(status='PASS_SOURCE_ONLY',finiteCases=cases,sourceMutantsRejected=len(mut)+4+len(fair_mutations),exactIdentityControls=True,actualNative=False,actualCompile=False),sort_keys=True))
