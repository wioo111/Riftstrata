"""No JVM: cancellation scope/source anchors and finite work-conservation model."""
from pathlib import Path
from itertools import product
from dataclasses import dataclass
import hashlib, json
if not __debug__:
    raise RuntimeError('Run this checker with Python assertions enabled')
ROOT=Path(__file__).resolve().parents[1]
W='src/main/java/dev/riftstrata/world/wayfinding/Wayfinding.java'
T='src/main/java/dev/riftstrata/world/wayfinding/WayfindingTargets.java'
N='src/main/java/dev/riftstrata/world/reshape/NativeStructureProtection.java'
# Baseline: public stage 1d7b9794 and local parent c02bd39b share tree
# 0a47e1ab380fb688bfae29f47239e2cb5297f286b0078d6e6024487431095ca7.
# Hash the full inverse source as UTF-8 LF, matching the Git blob bytes.
BASE_SHA256 = {
    W: '97bb84db748bd4a2647846fe25066b31acc3d7ccdb7436d473165ae429e89a75',
    T: 'aa164c65c0176382e6d4e1352e7c25046053c21f4b41653bf59378314387ca01',
    N: '430eed905f1725b7abe453d7d58999355aa21557f00096655ffff7df3022e1c8',
}
def source(f):
    raw=(ROOT/f).read_bytes().replace(b"\r\n",b"\n")
    assert b"\r" not in raw, 'unsupported bare CR in '+f
    return raw.decode("utf-8")
def unchanged(f, text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()==BASE_SHA256[f]
w,t,n=[source(f) for f in (W,T,N)]
from merchant_copy119_inverse import before_wayfinding_copy, WAYFINDING_NEW_SHA
from purple_wet125_inverse import verified_before_wet125
w=verified_before_wet125("Wayfinding",w)
t=verified_before_wet125("WayfindingTargets",t)
assert hashlib.sha256(w.encode()).hexdigest()==WAYFINDING_NEW_SHA
assert unchanged(W,before_wayfinding_copy(w)), 'queue/deadline/checkout source changed'
# Check the reviewed cancellation additions before undoing them below.
# Inversion alone discards a whole scope and cannot detect extra work in it.
# A deliberate source change needs review against the new public snapshot.
REVIEWED_SHA256 = {  # stage d9252c1e, normalized LF
    T: '96b802277684f82b0a71cd7e6624edc0faf8fff62085753b7bafa6f1bfe8dbdb',
    N: '0d95a51a7026e836d693cb477926c487d0ba8eaa29d3ae35c86ac241c11ae6e7',
}
def reviewed(path, text):
    return hashlib.sha256(text.encode('utf-8')).hexdigest() == REVIEWED_SHA256[path]
for path, text in ((T, t), (N, n)):
    assert reviewed(path, text), 'unreviewed cancellation source: '+path
for mutation in (
    n.replace('var result=work.get();', 'var result=work.get(); work.get();', 1),
    n.replace('if(stopped())return null;',
              'if(stopped())throw new IllegalArgumentException("unexpected scope behavior");\n'
              '            if(stopped())return null;', 1),
):
    assert mutation != n and not reviewed(N, mutation), 'unverified cancellation code accepted'

def contract(t,n):
    assert t.count('abandonedPlan.set(true)')==1
    assert 'if(planningStarted&&!postPlanPreflight&&!future.isDone())abandonedPlan.set(true);' in t
    assert 'boolean reclaimable(){return detached&&future.isDone();}' in t
    assert 'var abandoned=request.abandonedPlan;' in t
    assert '()->NativeStructureProtection.cancellableDetachedSurvey(abandoned::get,inputs::plan),NATIVE_PLAN_WORKER)' in t
    assert 'private final BooleanSupplier abandoned=ABANDONED_SURVEY.get();' in n
    assert 'return abandoned!=null&&abandoned.getAsBoolean();' in n
    assert n.count('throw new java.util.concurrent.CancellationException("abandoned survey")')==2
    assert 'finally{ABANDONED_SURVEY.remove();}' in n
    assert 'if(ABANDONED_SURVEY.get()!=null)throw new IllegalStateException' in n
    assert 'if(stopped())return Start.unknown();' in n
    assert n.count('if(stopped())return Start.unknown();')==2
    assert 'if(stopped())return null;' in n and n.count('if(stopped())return null;')==3
    assert 'if(stopped())plan=DirectedStart.unknown();' in n
    assert 'if(stopped()||++nativeAttempts>96)' in n
    assert 'if(stopped()||!key.getNamespace().equals("minecraft"))return Verdict.UNKNOWN;' in n
    assert 'if(stopped()||a<0||b<0||ownLogical.isEmpty()||ownLogical.size()>512)return Verdict.UNKNOWN;' in n
    assert 'if(stopped()||reaches.isEmpty()||reaches.size()>9)return Optional.empty();' in n
    assert n.count('if(stopped())return Optional.empty();')==2
    assert n.count('if(stopped())return new OutpostEnvelopes(Verdict.UNKNOWN,List.of());')==2
    assert n.count('if(stopped())return Verdict.UNKNOWN;')==2
    assert 'Thread.currentThread().interrupt' not in n+t and '.cancel(' not in t and '.cancel(' not in n
    assert 'new java.util.concurrent.ThreadPoolExecutor(0,1,30' in t
    assert 'new java.util.concurrent.SynchronousQueue<>()' in t
contract(t,n)
mutations=[
 ('t','planningStarted&&!postPlanPreflight&&!future.isDone()','planningStarted'),
 ('t','planningStarted&&!postPlanPreflight&&!future.isDone()','!future.isDone()'),
 ('t','return detached&&future.isDone();','return detached;'),
 ('t','abandoned::get,inputs::plan','()->false,inputs::plan'),
 ('n','abandoned!=null&&abandoned.getAsBoolean()','abandoned.getAsBoolean()'),
 ('n','ABANDONED_SURVEY.remove();','ABANDONED_SURVEY.set(abandoned);'),
 ('n','if(stopped())return Start.unknown();','if(stopped())return Start.empty();'),
 ('n','if(stopped())return null;','if(stopped())return List.of();'),
 ('n','if(stopped())plan=DirectedStart.unknown();','if(stopped())plan=DirectedStart.absent();'),
 ('n','if(stopped()||++nativeAttempts>96)','if(++nativeAttempts>96)'),
 ('n','if(stopped())return new OutpostEnvelopes(Verdict.UNKNOWN,List.of());','if(stopped())return new OutpostEnvelopes(Verdict.CLEAR,List.of());'),
 ('n','if(stopped())return Optional.empty();','if(stopped())return Optional.of(List.of());'),
 ('n','if(stopped())return Verdict.UNKNOWN;','if(stopped())return Verdict.CLEAR;'),
]
for file,a,b in mutations:
    src=t if file=='t' else n
    assert a in src
    try:contract(src.replace(a,b,1) if file=='t' else t,src.replace(a,b,1) if file=='n' else n)
    except AssertionError:pass
    else:raise AssertionError('accepted mutation '+a)
# Exact inverse source proof, including loop braces: false/absent cancellation
# checkpoints leave the old order, budget, and native implementation intact.
rest=t.replace('import dev.riftstrata.world.reshape.NativeStructureProtection;\n','')
a=rest.index('        // Set only when the owning job actually detaches,')
b=rest.index('        boolean reclaimable()',a)
rest=rest[:a]+'        void detach(){detached=true;}\n'+rest[b:]
rest=rest.replace('''                    var abandoned=request.abandonedPlan;
                    request.future=java.util.concurrent.CompletableFuture.supplyAsync(
                            ()->NativeStructureProtection.cancellableDetachedSurvey(abandoned::get,inputs::plan),NATIVE_PLAN_WORKER);''','''                    request.future=java.util.concurrent.CompletableFuture.supplyAsync(inputs::plan,NATIVE_PLAN_WORKER);''')
assert unchanged(T,rest), 'inverse WayfindingTargets source changed'
r=n.replace('import java.util.function.BooleanSupplier;\n','').replace('import java.util.function.Supplier;\n','')
a=r.index('    // Only the detached map-survey worker');b=r.index('    public enum Verdict',a);r=r[:a]+r[b:]
a=r.index('        // Null on ordinary generation');b=r.index('        private record Key(',a);r=r[:a]+r[b:]
r=r.replace('stopped()||','')
r=r.replace('''                for(var root:positions){
                    if(stopped())return null;
                    if(root.x>=loX&&root.x<=hiX&&root.z>=loZ&&root.z<=hiZ&&placement.isStructureChunk(state,root.x,root.z))result.add(root);
                }''','''                for(var root:positions)if(root.x>=loX&&root.x<=hiX&&root.z>=loZ&&root.z<=hiZ&&placement.isStructureChunk(state,root.x,root.z))result.add(root);''')
r=''.join(line for line in r.splitlines(keepends=True) if 'if(stopped())' not in line)
assert unchanged(N,r), 'inverse NativeStructureProtection source changed'
@dataclass
class Owner:
    phase:str
    done:bool=False
    detached:bool=False
    token:bool=False
    def detach(self):
        self.detached=True
        if self.phase=='PLAN' and not self.done:self.token=True
    def reclaimable(self):return self.detached and self.done
for phase,done in product(('PREFLIGHT','NATIVE_ABSENCE','READY','PLAN','POST_PREFLIGHT','POST_NATIVE'),(False,True)):
    owner=Owner(phase,done)
    owner.detach()
    assert owner.token==(phase=='PLAN' and not done)
    assert owner.reclaimable()==done
    # No task slot reclaimed until original future actually finishes.
    owner.done=True;assert owner.reclaimable()
# A bounded task's work segments are the exact native checks in sequence;
# cancellation becomes visible between segments, not inside native calls.
def work(costs,cancel_at,token_installed=True):
    completed=0;token_reads=0
    def stopped():
        nonlocal token_reads
        if not token_installed:return False
        token_reads+=1
        return cancel_at is not None and completed>=cancel_at
    for cost in costs:
        if stopped():return 'UNKNOWN_NO_RESULT',completed,token_reads
        completed+=cost
        if stopped():return 'UNKNOWN_NO_RESULT',completed,token_reads
    return 'ORIGINAL_RESULT',completed,token_reads
finite=0;saved=0
for costs in product(range(1,5),repeat=5):
    original=sum(costs)
    a=work(costs,None,False);b=work(costs,None,True)
    assert a==('ORIGINAL_RESULT',original,0)and b[:2]==a[:2]
    for at in range(original+1):
        status,executed,_=work(costs,at)
        assert status=='UNKNOWN_NO_RESULT' and at<=executed<=min(original,at+3)
        saved+=original-executed;finite+=1
assert work((30,20,80),1)==('UNKNOWN_NO_RESULT',30,2)
# An attached owner still receives identical results and a later independent
# worker scope does not inherit the departed owner's signal.
assert work((30,20,80),None)==('ORIGINAL_RESULT',130,6)
print(json.dumps(dict(status='PASS_SOURCE_ONLY',exactInverse=['Wayfinding.java after exact R125 cue inverse','WayfindingTargets.java','NativeStructureProtection.java'],sourceMutantsRejected=len(mutations),phaseCases=12,finiteCancellationCases=finite,constructedSavedOperationUnits=saved,naturalTokenReads=0,scope='Source equivalence and constructed checkpoints only; no timing or native map proof.',actualCompile=False,actualNative=False),sort_keys=True))
