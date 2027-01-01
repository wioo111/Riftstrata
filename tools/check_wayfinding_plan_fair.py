"""Bounded first-ready admission controls; actual source anchors and explicit offline model."""
from pathlib import Path
from dataclasses import dataclass
from itertools import product,permutations
import json
ROOT=Path(__file__).resolve().parents[1]
P=ROOT/'src/main/java/dev/riftstrata/world/wayfinding'
t=(P/'WayfindingTargets.java').read_text();w=(P/'Wayfinding.java').read_text()
def contract(t,w):
    wait=t.split('boolean readyPlanWait(){',1)[1].split('boolean expiredPlanWait()',1)[0]
    for x in ('!detached','!planningStarted','nativeStarted','canPlanVirgin','planReadyTick>=0','future.isDone()','presence!=null','presence.provenAbsent()'):assert x in wait
    assert 'boolean expiredPlanWait(){return planBackpressured&&readyPlanWait();}' in t
    b=t.split('if(request.nativeStarted){',1)[1].split('if(result==RegionSlot.EMPTY_EXISTING_FILE',1)[0]
    checks=['!request.presence.provenAbsent()','if(!request.canPlanVirgin)','if(request.planReadyTick<0)request.planReadyTick=level.getGameTime();','if(NATIVE_PLAN_WORKER.isShutdown())return false;','if(level.getGameTime()<request.nextPlanAttemptTick)return true;','!Wayfinding.planTurn(level,request)||NATIVE_PLAN_WORKER.getActiveCount()!=0','request.planBackpressured=true;return true;','DetachedSurveyInputs.capture','!inputs.current(level,t)','()->NativeStructureProtection.cancellableDetachedSurvey(abandoned::get,inputs::plan),NATIVE_PLAN_WORKER)','request.planningStarted=true','request.planBusyRetries>=2)return false;','request.planBusyRetries++;','request.nextPlanAttemptTick=level.getGameTime()+20;']
    ix=[b.index(x) for x in checks];assert ix==sorted(ix)
    assert b.count('supplyAsync(')==1 and b.count('DetachedSurveyInputs.capture(')==1
    assert all(x not in b for x in ('scanChunk(','getChunk(','new AbyssScan(','.cancel(','.join(','startedTick='))
    turn=w.split('static boolean planTurn(',1)[1].split('private static boolean distantComplete',1)[0]
    for x in ('state==null||!surveyReady||state.surveyEpoch!=SURVEY_EPOCH.get()','!state.abyssInFlight.contains(request)','for(var scan:state.abyssInFlight)','!scan.readyPlanWait()||scan.nextPlanAttemptTick>now||now-scan.startedTick()>=120','scan.planReadyTick<first.planReadyTick','return first==request;'):assert x in turn
    assert not any(x in '\n'.join(line.split('//',1)[0] for line in turn.splitlines()) for x in ('getChunk','scanChunk','add(','remove(','submit(','supplyAsync','new '))
    cut=w.split('if(level.getGameTime()-scan.startedTick()>=(scan.planningStarted?1200:120)){',1)[1].split('if(!scan.future().isDone())',1)[0]
    assert 'job.unresolvedSurvey=true;' in cut and cut.index('boolean missedPlanSlot=scan.expiredPlanWait();')<cut.index('job.detachAbyssScan();')<cut.index('return !missedPlanSlot||distantComplete(job,job.step-1-localCount);')
    assert 'int i = job.step++;' in w and 'if (!WayfindingTargets.storedOnlySurvey(job.target) || distant >= 49) return true;' in w
    assert 'if (distant >= 25)' in w and 'STORED_OUTER_RING_TICKS = 2400' in w
    assert 'new java.util.concurrent.SynchronousQueue<>()' in t and 'new java.util.concurrent.ThreadPoolExecutor(0,1,30' in t
    assert 'MAX_JOBS = 6, MAX_CACHE = 64, WORK_PER_TICK = 4' in w and 'MAX_WORK_NANOS = 750_000L' in w and 'Math.floorMod(level.getGameTime(),4)!=0' in w
    assert 'state.abyssInFlight.removeIf(WayfindingTargets.AbyssScan::reclaimable)' in w and 'state.active.values().forEach(Job::detachAbyssScan)' in w and 'removed.active.values().forEach(Job::detachAbyssScan)' in w
contract(t,w)
mutations=[('t','NATIVE_PLAN_WORKER.getActiveCount()!=0','false'),('t','request.planReadyTick<0','true'),('t','!planningStarted&&nativeStarted','nativeStarted'),('t','&&planReadyTick>=0&&future.isDone()','&&planReadyTick>=0'),('t','&&presence.provenAbsent();',';'),('t','return planBackpressured&&readyPlanWait();','return readyPlanWait();'),('t','request.planBusyRetries>=2','request.planBusyRetries>=200'),('t','new java.util.concurrent.SynchronousQueue<>()','new java.util.concurrent.LinkedBlockingQueue<>()'),('w','scan.planReadyTick<first.planReadyTick','scan.planReadyTick<=first.planReadyTick'),('w','||now-scan.startedTick()>=120',''),('w','||scan.nextPlanAttemptTick>now',''),('w','!state.abyssInFlight.contains(request)','false'),('w','boolean missedPlanSlot=scan.expiredPlanWait();','boolean missedPlanSlot=true;'),('w','return !missedPlanSlot||distantComplete(job,job.step-1-localCount);','return false;'),('w','MAX_JOBS = 6, MAX_CACHE = 64','MAX_JOBS = 7, MAX_CACHE = 64'),('w','(scan.planningStarted?1200:120)','(scan.planningStarted?1200:240)')]
for file,old,new in mutations:
 src=t if file=='t' else w;assert old in src
 try:contract(src.replace(old,new,1) if file=='t'else t,src.replace(old,new,1) if file=='w'else w)
 except (AssertionError,ValueError,IndexError):pass
 else:raise AssertionError('mutation accepted '+old)
@dataclass
class Scan:
    ident:int; started:int=0; ready:int=-1; retry:int=0; next:int=0
    native:bool=True; virgin:bool=True; done:bool=True; absent:bool=True
    detached:bool=False; planning:bool=False; pressured:bool=False
    def eligible(self):
        return not self.detached and not self.planning and self.native and self.virgin and self.ready>=0 and self.done and self.absent
def first(scans,now):
    candidates=[s for s in scans if s.eligible() and s.next<=now and now-s.started<120]
    return min(candidates,key=lambda s:s.ready) if candidates else None
def expire(s,now,distant,best=False):
    if now-s.started<(1200 if s.planning else 120):return 'NOT_EXPIRED'
    missed=s.pressured and s.eligible()
    s.detached=True
    # next step still bounded by original distant ring logic. Never mark a hit.
    return 'UNKNOWN_NEXT_SLOT' if missed and not(best and distant in (8,24)) else 'UNKNOWN_END'
# Explicit source-level finite model checks across flags. No simulation of actual terrain or executor scheduling.
finite=0
for flags in product((False,True),repeat=7):
 native,virgin,done,absent,detached,planning,pressured=flags
 for ready,now in product((-1,0,16),(119,120,1199,1200)):
    a=Scan(1,ready=ready,native=native,virgin=virgin,done=done,absent=absent,detached=detached,planning=planning,pressured=pressured)
    expected=not detached and not planning and native and virgin and ready>=0 and done and absent and pressured
    actual=expire(a,now,9)
    assert (actual=='UNKNOWN_NEXT_SLOT')==(expected and now>=120)
    if planning and now<1200:assert actual=='NOT_EXPIRED'
    finite+=1
# First eligible ready time wins; insertion order breaks equal-time ties.
for r in permutations(range(6)):
    ss=[Scan(i,ready=i%3)for i in r];win=first(ss,8)
    assert win.ident==next(i for i in r if i%3==0)
    win.next=20;assert first(ss,8) is not win
    win.detached=True;assert first(ss,20) is not win
    finite+=1
# One worker is occupied until tick 68; real rejections on otherwise idle
# attempts are still limited to 3 and spaced20. By not offering work while
# busy, older ready A can receive the first actual vacancy before its deadline.
def poll(s,scans,now,busy=False,reject=False):
    if now-s.started>=120:return expire(s,now,9)
    if not s.eligible():return 'UNKNOWN_END'
    if now<s.next:return 'WAIT'
    if first(scans,now) is not s or busy:s.pressured=True;return 'WAIT'
    if reject:
        if s.retry>=2:return 'UNKNOWN_END'
        s.retry+=1;s.next=now+20;s.pressured=True;return 'WAIT'
    s.planning=True;return 'START'
a,b=Scan(1,ready=4),Scan(2,ready=8)
for tick in range(8,68,4):assert poll((a if tick%8==0 else b),[a,b],tick,busy=True)=='WAIT'
assert a.retry==b.retry==0 and poll(b,[a,b],68)=='WAIT' and poll(a,[a,b],72)=='START'
assert poll(b,[a,b],76,busy=True)=='WAIT' and poll(b,[a,b],80)=='START'
s=Scan(1,ready=0)
assert poll(s,[s],0,reject=True)=='WAIT';assert poll(s,[s],4,reject=True)=='WAIT' and s.retry==1
assert poll(s,[s],20,reject=True)=='WAIT';assert poll(s,[s],40,reject=True)=='UNKNOWN_END' and s.retry==2
s=Scan(1,ready=0)
for tick in range(0,120,4):assert poll(s,[s],tick,busy=True)=='WAIT'
assert poll(s,[s],120,busy=True)=='UNKNOWN_NEXT_SLOT' and s.retry==0 and s.detached
# Existing original 25 candidate cap; no reset/revisit of consumed slots.
step=121; consumed=[]; unresolved=False; live=None
while True:
    distant=step-121
    if distant>=25:break
    assert live is None and distant not in consumed
    consumed.append(distant);step+=1;live=Scan(distant,started=distant*124,ready=distant*124+4,pressured=True)
    assert expire(live,live.started+120,distant)=='UNKNOWN_NEXT_SLOT'
    assert live.detached;unresolved=True;live=None
assert consumed==list(range(25)) and live is None and unresolved
# No more work after an attached request was lost by existing ownership teardown.
aa=Scan(1,ready=0,pressured=True);bb=Scan(2,ready=4,pressured=True)
for item in (aa,bb):item.detached=True
assert first([aa,bb],20) is None and not aa.eligible() and not bb.eligible()
assert expire(Scan(9,ready=0,pressured=True,done=False),120,4)=='UNKNOWN_END'
assert expire(Scan(9,ready=0,pressured=True,planning=True),1200,4)=='UNKNOWN_END'
assert expire(Scan(9,ready=0,pressured=True),120,8,best=True)=='UNKNOWN_END'
print(json.dumps(dict(status='PASS_SOURCE_ONLY',sourceMutantsRejected=len(mutations),finiteCases=finite,explicitCases=['busy-vacancy-first-ready','cooldown-real-retry','deadline-unknown-next','unchanged-native-timeout','25-slot-no-repeat','detach-prevents-new-submission','existing-positive-ring-exit'],actualCompile=False,actualNative=False,scope='Static anchors and constructed state machine only; no native timing or chart claim.'),sort_keys=True))
