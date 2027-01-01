"""M98 source/control-only; original regional warm batch, no extra native request."""
from pathlib import Path
import hashlib,json
R=Path(__file__).resolve().parents[1]
V=R/'src/main/java/dev/riftstrata/world/longnight/VillageWaypointTrades.java'
W=R/'src/main/java/dev/riftstrata/world/wayfinding/Wayfinding.java'
v=V.read_text();w=W.read_text()
def audit(v,w):
 def need(s,*xs):
  for x in xs:assert x in s,x
 need(v,'final Object batchIdentity=new Object();','pending.recovery==null&&pending.claimant==null',
      'Math.min(pending.tier,Math.max(2,tier))','.map(VillageWayfinding.Route::target).filter(id->!pending.sent.contains(id))',
      'watch.warmBatch=pending.batchIdentity;watch.warmEpoch=epoch;watch.warmTargets=targets',
      'job.batchIdentity!=watch.warmBatch','job.origin.equals(watch.origin))return;',
      'job.claimant=player.getUUID();job.claimedWatch=watch;',
      '!job.sent.contains(id)&&Wayfinding.merchantUnrequested(level,watch.origin,id)',
      'job.recovery!=null||watch==null||job.claimant==null||watch.warmBatch!=job.batchIdentity',
      'watch.warmEpoch!=Wayfinding.merchantRecoveryEpoch()||!watch.warmTargets.contains(next)||job.sent.contains(next)',
      'queue.openOffers.get(job.claimant)!=watch||regionOf(watch.origin)!=regionOf(job.origin)',
      '!(player.containerMenu instanceof MerchantMenu menu)||!idlePayments(menu)',
      '!watch.origin.equals(currentCheckoutOrigin(level,player,menu))',
      '!Wayfinding.merchantUnrequested(level,watch.origin,next))return job.origin;',
      ':Wayfinding.requestMerchant(level,requestOrigin,next,-1);',
      'if(requestOrigin.equals(job.origin))rememberOutcome(level,job.origin,job.outcomes,next,result);',
      'else job.outcomes.remove(next);')
 assert v.count('watch.warmBatch=pending.batchIdentity;')==v.count('job.claimant=player.getUUID();')==1
 assert v.count('warmRequestOrigin(level,queue,job,next)')==1
 a=v.index('private static BlockPos warmRequestOrigin');b=v.index('/** Read-only frozen opening origin',a)
 assert 'requestMerchant(' not in v[a:b] and 'return watch.origin;' in v[a:b]
 need(w,'state.active.containsKey(key)||state.answers.containsKey(key)',
      'present.status()==Status.UNAVAILABLE&&"not_requested".equals(present.evidence())',
      '!level.getServer().isSameThread()||!surveyReady||!level.getWorldBorder().isWithinBounds(origin)',
      '!WayfindingTargets.isSurveyTarget(target)','!spec.dimension().equals(level.dimension())')
 a=w.index('public static boolean merchantUnrequested');b=w.index('public static boolean merchantPending',a)
 assert all(x not in w[a:b]for x in ('enqueue(','request(','remember(','put(','remove(','getChunk('))
audit(v,w)
mutations=[
 (0,'pending.recovery==null&&pending.claimant==null','true'),(0,'job.batchIdentity!=watch.warmBatch','false'),
 (0,'.map(VillageWayfinding.Route::target).filter(id->!pending.sent.contains(id))','.map(VillageWayfinding.Route::target).filter(id->true)'),(0,'Math.min(pending.tier,Math.max(2,tier))','99'),
 (0,'job.claimant=player.getUUID();job.claimedWatch=watch;','job.claimedWatch=null;'),
 (0,'watch.warmBatch!=job.batchIdentity','false'),(0,'!watch.warmTargets.contains(next)','false'),
 (0,'queue.openOffers.get(job.claimant)!=watch','false'),(0,'!(player.containerMenu instanceof MerchantMenu menu)||!idlePayments(menu)','false'),
 (0,'!Wayfinding.merchantUnrequested(level,watch.origin,next))return job.origin;','false)return job.origin;'),
 (1,'state.active.containsKey(key)||state.answers.containsKey(key)','false'),
 (0,'else job.outcomes.remove(next);','else rememberOutcome(level,job.origin,job.outcomes,next,result);')]
for i,a,b in mutations:
 assert a in (w if i else v)
 try:audit(v.replace(a,b,1) if not i else v,w.replace(a,b,1) if i else w)
 except AssertionError:pass
 else:raise AssertionError(a)
# Independent state model of one pre-existing batch and immutable menu captures.
class Batch:
 def __init__(self,origin,targets):
  self.id=object();self.origin=origin;self.targets=set(targets);self.sent=set();self.owner=None;self.calls=[]
 def capture(self,who,origin,epoch,eligible,unrequested):
  return self.id,who,origin,epoch,frozenset(self.targets-self.sent&eligible&unrequested)
 def claim(self,c,valid,idle,epoch,unrequested):
  if self.owner is None and c[0]is self.id and c[2]!=self.origin and valid and idle and c[3]==epoch and c[4]-self.sent & unrequested:self.owner=c
 def dispatch(self,target,valid,idle,epoch,unrequested,admitted=True):
  assert target in self.targets-self.sent
  c=self.owner;o=self.origin
  if c and c[0]is self.id and target in c[4] and valid and idle and c[3]==epoch and target in unrequested:o=c[2]
  self.calls.append((target,o))
  if admitted:self.sent.add(target)
  return o
A=(1312,68,-1829);B=(1310,68,-1830);C=(1314,68,-1829);mine='mine';corruption='corruption';other='other'
def make():
 b=Batch(A,{mine,corruption,other});b.sent.add(corruption)
 c=b.capture('first',B,7,{mine,corruption},{mine,other});assert c[4]=={mine}
 return b,c
b,c=make();b.claim(c,True,True,7,{mine});second=b.capture('second',C,7,{mine},{mine});b.claim(second,True,True,7,{mine});assert b.owner==c
assert b.dispatch(mine,True,True,7,{mine})==B and b.sent=={mine,corruption}
assert b.dispatch(other,True,True,7,{other})==A and len(b.calls)==2
# Capture precludes swapping in a different batch or an already sent target.
b,c=make();replacement=Batch(A,{mine});replacement.claim(c,True,True,7,{mine});assert replacement.owner is None
b.claim(c,False,True,7,{mine});assert b.owner is None # never opened
b.claim(c,True,False,7,{mine});assert b.owner is None # payment underway
b.claim(c,True,True,8,{mine});assert b.owner is None # epoch changed
b.sent.add(mine);b.claim(c,True,True,7,{mine});assert b.owner is None
# After actual admission to owner, closing, payment, reload, cache or another active job
# returns original batch origin without adding a request or new recovery.
for valid,idle,epoch,free in [(False,True,7,True),(True,False,7,True),(True,True,8,True),(True,True,7,False)]:
 b,c=make();b.claim(c,True,True,7,{mine});assert b.dispatch(mine,valid,idle,epoch,{mine}if free else set())==A and len(b.calls)==1
# True queue_full consumes no target; retry existing ordinary slot once, no parallel work.
b,c=make();b.claim(c,True,True,7,{mine});assert b.dispatch(mine,True,True,7,{mine},False)==B and mine not in b.sent
assert b.dispatch(mine,False,True,7,{mine})==A and mine in b.sent
print(json.dumps(dict(status='PASS_SOURCE_ONLY',sourceMutantsRejected=len(mutations),actualCompile=False,actualNative=False,firstClaimPreserved=True,batchReplacementDenied=True,closedBusyEpochCachedFallback=True,oneExistingSlot=True),sort_keys=True))
