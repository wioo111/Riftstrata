"""Source-only contention regression: same candidate, no extra native read or deadline."""
from pathlib import Path
import itertools,json
ROOT=Path(__file__).resolve().parents[1]
T=ROOT/'src/main/java/dev/riftstrata/world/wayfinding/WayfindingTargets.java'
W=T.with_name('Wayfinding.java')
def contract(t,w):
    assert 'new java.util.concurrent.ThreadPoolExecutor(0,1,30' in t
    assert 'new java.util.concurrent.SynchronousQueue<>()' in t and 'new java.util.concurrent.ThreadPoolExecutor.AbortPolicy()' in t
    assert 'if(request.detached||request.postPlanNative||!request.future().isDone())return false;' in t
    assert 'if(chunks.getChunkNow(candidate.x,candidate.z)!=null)return false;' in t
    assert 'if(!scan.postPlanNative||scan.proposed==null||scan.presence==null||!scan.presence.provenAbsent())return null;' in t
    branch=t.split('if(request.nativeStarted){',1)[1].split('if(result==RegionSlot.EMPTY_EXISTING_FILE',1)[0]
    checks=['if(request.presence==null||!request.presence.provenAbsent())return false;',
      'if(!request.canPlanVirgin){request.unresolved=false;return false;}',
      'if(level.getGameTime()<request.nextPlanAttemptTick)return true;',
      'var inputs=request.inputs!=null?request.inputs:DetachedSurveyInputs.capture(level,t,candidate);',
      'if(inputs==null||!inputs.current(level,t))return false;', 'request.inputs=inputs;',
      'var abandoned=request.abandonedPlan;',
      'request.future=java.util.concurrent.CompletableFuture.supplyAsync(\n                            ()->NativeStructureProtection.cancellableDetachedSurvey(abandoned::get,inputs::plan),NATIVE_PLAN_WORKER);',
      'request.planningStarted=true;return true;',
      'catch(java.util.concurrent.RejectedExecutionException busy){',
      'if(NATIVE_PLAN_WORKER.isShutdown()||request.planBusyRetries>=2)return false;',
      'request.planBusyRetries++;','request.nextPlanAttemptTick=level.getGameTime()+20;',
      'return true; // unchanged completed absence future; no extra I/O']
    offsets=[branch.index(x) for x in checks];assert offsets==sorted(offsets)
    assert branch.count('supplyAsync(')==branch.count('DetachedSurveyInputs.capture(')==1
    assert not any(x in branch for x in ('scanChunk(', 'getChunk(', 'new AbyssScan(', 'startedTick=', '.cancel(','.join('))
    assert 'catch(RuntimeException unreadableOrBusy){return false;}' in t
    assert 'boolean reclaimable(){return detached&&future.isDone();}' in t
    assert 'state.abyssInFlight.removeIf(WayfindingTargets.AbyssScan::reclaimable);' in w
    assert 'state.active.values().forEach(Job::detachAbyssScan);' in w
    assert 'state.active.clear();state.queue.clear();' in w
    step=w.split('private static boolean step(',1)[1].split('int i = job.step++;',1)[0]
    assert step.index('level.getGameTime()-scan.startedTick()>=(scan.planningStarted?1200:120)')<step.index('WayfindingTargets.advanceAbyssScan')
    assert 'Math.floorMod(level.getGameTime(),4)!=0' in w and 'WORK_PER_TICK = 4' in w
    assert 'MAX_JOBS = 6' in w and 'state.abyssInFlight.size()>=MAX_JOBS' in w
    assert 'state.queue.addLast(job); continue;' in w and '} else state.queue.addLast(job);' in w

t,w=T.read_text(),W.read_text();contract(t,w)
mutants=[('planBusyRetries>=2','planBusyRetries>=200'),('getGameTime()+20','getGameTime()+1'),('request.inputs!=null?request.inputs:DetachedSurveyInputs.capture(level,t,candidate)','DetachedSurveyInputs.capture(level,t,candidate)'),('!inputs.current(level,t)','false'),('catch(java.util.concurrent.RejectedExecutionException busy)','catch(RuntimeException busy)'),('request.detached||','false||'),('!request.presence.provenAbsent()','false'),('request.planningStarted=true;return true;','request.planningStarted=false;return true;'),('request.future=java.util.concurrent.CompletableFuture.supplyAsync(\n                            ()->NativeStructureProtection.cancellableDetachedSurvey(abandoned::get,inputs::plan),NATIVE_PLAN_WORKER);','request.future=java.util.concurrent.CompletableFuture.supplyAsync(inputs::plan);'),('request.nextPlanAttemptTick)return true;','request.nextPlanAttemptTick)return false;')]
mutants.extend([
 ('var abandoned=request.abandonedPlan;', 'var abandoned=new java.util.concurrent.atomic.AtomicBoolean();'),
 ('cancellableDetachedSurvey(abandoned::get,inputs::plan)', 'cancellableDetachedSurvey(()->false,inputs::plan)'),
 ('cancellableDetachedSurvey(abandoned::get,inputs::plan)', 'cancellableDetachedSurvey(abandoned::get,()->null)'),
])
for old,new in mutants:
 assert old in t
 try:contract(t.replace(old,new,1),w)
 except (AssertionError,ValueError):pass
 else:raise AssertionError('source mutation accepted '+old)
# Constructed state-machine model only. Each candidate starts with the exact
# previously completed native absence future. All polls use existing survey slots.
def model(ready,events,change=None,changed_at=999):
    retry=0;next_tick=0;capture=0;attempts=[];success=0;now=ready
    for now in range(ready,124,4):
        if now>=120:return ('DEADLINE',attempts,capture,success,now)
        if now>=changed_at and change in ('epoch','unload','detach','live','invalid'):
            return ('STALE',attempts,capture,success,now)
        if now<next_tick:continue
        if not capture:capture=1
        attempts.append(now);out=events[len(attempts)-1]
        if out=='accepted':success+=1;return ('STARTED',attempts,capture,success,now)
        if out in ('error','shutdown'):return ('UNKNOWN',attempts,capture,success,now)
        assert out=='busy'
        if retry>=2:return ('UNKNOWN',attempts,capture,success,now)
        retry+=1;next_tick=now+20
    raise AssertionError()
count=0
for ready,events,change,when in itertools.product(range(0,120,4),itertools.product(('busy','accepted','error','shutdown'),repeat=3),(None,'epoch','unload','detach','live','invalid'),range(0,124,4)):
    status,attempts,capture,success,now=model(ready,events,change,when)
    assert len(attempts)<=3 and capture<=1 and success<=1
    assert all(b-a>=20 for a,b in zip(attempts,attempts[1:])) and all(a<120 for a in attempts)
    if success:assert status=='STARTED' and events[len(attempts)-1]=='accepted'
    if status=='STALE':assert success==0 and all(a<when for a in attempts)
    if events[0]!='busy' and attempts:assert len(attempts)==1
    count+=1
assert model(0,('busy','accepted','busy'))==('STARTED',[0,20],1,1,20)
assert model(100,('busy','accepted','busy'))==('DEADLINE',[100],1,0,120)
assert model(0,('busy','busy','busy'))==('UNKNOWN',[0,20,40],1,0,40)
assert model(0,('error','accepted','accepted'))==('UNKNOWN',[0],1,0,0)
assert model(0,('busy','accepted','accepted'),'epoch',12)==('STALE',[0],1,0,12)
print(json.dumps(dict(status='PASS_SOURCE_ONLY',sourceMutantsRejected=len(mutants),finiteCases=count,actualCompile=False,actualNative=False,extraNativeRead=False),sort_keys=True))
