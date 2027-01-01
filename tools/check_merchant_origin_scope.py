"""Read-only #330 source and finite counterexample checks; not a native trade test."""
from itertools import product
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1] / "src/main/java/dev/riftstrata/world"
def source(path):
    return (ROOT / path).read_text(encoding="utf-8")

def method(src, name):
    match = re.search(r"(?m)^\s*(?:(?:public|private)\s+)?(?:@Nullable\s+)?static\s+[^\n]*?\b" + name + r"\(", src)
    assert match, name
    start = src.index("{", match.end())
    depth = 1
    for i in range(start + 1, len(src)):
        depth += (src[i] == "{") - (src[i] == "}")
        if not depth:
            return src[start:i + 1]
    raise AssertionError(name)

def compact(src):
    return re.sub(r"\s+", "", src)

def requires(src, *parts):
    s = compact(src)
    for p in parts:
        assert compact(p) in s, p

def excludes(src, *parts):
    s = compact(src)
    for p in parts:
        assert compact(p) not in s, p

def audit(way, trades, maps, checkout):
    requires(way, "record Cached(Result result, long until, BlockPos origin, @Nullable Object completionIdentity)",
             "new Cached(result, until, origin.immutable(), until>=0?completionIdentity:null)",
             "new Cached(previous.result(), AREA_RECHECK, previous.origin(), null)",
             "remember(state, job.key, job.origin, answer,",
             "state.active.clear();state.queue.clear();state.answers.clear();")
    assert way.count("new Cached(") == 2
    requires(way, "final Object completionIdentity=new Object();",
             "level.getGameTime() + life,job.completionIdentity);")
    proof = method(way, "merchantForeignFailure")
    requires(proof, "cached.origin().equals(observed.origin())",
             "cached.completionIdentity()!=null&&cached.completionIdentity()==observed.completionIdentity()",
             "merchantRecoveryNeeded(level,origin,target)")
    excludes(proof, "enqueue(", "getChunk(", ".put(", ".remove(")
    terminal = method(way, "merchantTerminalEvidence")
    requires(terminal, "!level.getServer().isSameThread()", "!spec.dimension().equals(level.dimension())",
             "state.surveyEpoch!=SURVEY_EPOCH.get()", "Key.forOrigin(target,origin)",
             "cached.until()<0", "(!allowExpired&&cached.until()<=level.getGameTime())",
             "state.active.containsKey(key)", "!cached.origin().equals(origin)",
             "r.status()!=Status.UNAVAILABLE", "!level.dimension().equals(r.dimension())",
             '"no_evidence_in_range".equals(r.evidence())||"survey_interrupted".equals(r.evidence())')
    excludes(terminal, "resolve(", "request", "enqueue(", "getChunk(", ".put(", ".remove(", "setDirty(", "consume", ".take(")
    sale = method(way, "cachedMerchantSaleArea")
    requires(sale, "if(current!=null)return level.dimension().equals(current.dimension())&&withinRange(origin,current.position())?current:null;",
             "!level.dimension().equals(r.dimension())||!withinRange(origin,r.position())",
             "state.active.containsKey(key)", "state.currentSaleRoots.get(new SaleRoot(target,r.surveyRoot()))")
    requires(way, "MAX_RANGE = 3072", "REGION_SHIFT = 7")
    requires(method(way, "withinRange"), "horizontalDistance(a,b)<=(long)MAX_RANGE*MAX_RANGE")
    requires(method(way, "horizontalDistance"), "(long)a.getX()-b.getX()", "(long)a.getZ()-b.getZ()", "return x*x+z*z")
    history = method(trades, "rememberOutcome")
    requires(history, "r.evidence().equals(Wayfinding.merchantTerminalEvidence(level,origin,target,false))",
             "outcomes.put(target,r.evidence())", "else outcomes.remove(target)")
    caption = method(trades, "routeStatus")
    requires(caption, "job.origin.equals(watch.origin)?job.outcomes:null",
             "recent.origin().equals(watch.origin)?recent.outcomes():null",
             "Wayfinding.merchantTerminalEvidence(level,watch.origin,route.target(),false)",
             "Wayfinding.merchantTerminalEvidence(level,watch.origin,route.target(),true)",
             "history.get(route.target()).equals(priorEvidence)", "history.remove(route.target())")
    requires(caption, "var freshEvidence=Wayfinding.merchantTerminalEvidence(level,watch.origin,route.target(),false)",
             "result.evidence().equals(freshEvidence)", "history.put(route.target(),freshEvidence)",
             "terminalStatus(route,freshEvidence)",
             "var priorEvidence=Wayfinding.merchantTerminalEvidence(level,watch.origin,route.target(),true)",
             "terminalStatus(route,priorEvidence)")
    excludes(caption,"var exact=Wayfinding.merchantTerminalEvidence(")
    excludes(caption, "requestMerchant(", "enqueue(", ".take(", ".shrink(", "issueMerchantMap(")
    offer = method(maps, "merchantChart")
    requires(offer, "Wayfinding.cachedMerchantSaleArea(level,origin,target)",
             "Wayfinding.saleAnchor(level,target,r.surveyRoot(),r.position())")
    # Existing held-map identity and active native checkout remain independent
    # of the new distance restriction on prospective offers.
    for part in (method(maps, "mapTarget"), method(maps, "isOfferInvalidated"),
                 method(maps, "isOfferUnusableForSale"), method(checkout, "currentlySaleable")):
        excludes(part, "withinRange(", "cachedMerchantSaleArea(", "merchantTerminalEvidence(",
                 "getOrCreateTag", ".put(", ".remove(", ".shrink(", ".take(")
    pickup = method(checkout, "mayPickup")
    requires(pickup, "currentlySaleable(level,out)&&sameOffer(out,player)",
             "sameOffer(out,buyer)?VillageWaypointTrades.currentCheckoutOrigin(level,buyer,menu):null",
             "if(origin==null)", "Wayfinding.requestMerchant(level,origin,target)", "return false;")
    excludes(pickup, ".shrink(", ".take(", "setItem(", "setCount(", "increaseUses(")
    requires(method(checkout, "sameOffer"), "menu.getSlot(2).getItem()!=out",
             "inputs.getActiveOffer()", "row.isOutOfStock()", "menu.getOffers().contains(row)",
             "ItemStack.matches(out,row.getResult())", "row.satisfiedBy(a,b)||row.satisfiedBy(b,a)")
    requires(method(checkout, "allowQuickMove"), "index!=2||mayPickup(menu.getSlot(2).getItem(),player)")

def terminal_model(own, epoch, dimension, active, until, now, allow_expired, status, evidence):
    if not own or not epoch or not dimension or active or until < 0 or (not allow_expired and until <= now):
        return None
    return evidence if status == "UNAVAILABLE" and evidence in ("no_evidence_in_range", "survey_interrupted") else None

def main():
    args = (source("wayfinding/Wayfinding.java"), source("longnight/VillageWaypointTrades.java"),
            source("wayfinding/VillageWayfinding.java"), source("wayfinding/WayfindingMerchantCheckout.java"))
    audit(*args)
    # Actual source negative mutations must be rejected by the audit.
    mutants = [
        (0, "completionIdentity()==observed.completionIdentity()", "completionIdentity()!=null"),
        (0, "until>=0?completionIdentity:null", "completionIdentity"),
        (0, "level.getGameTime() + life,job.completionIdentity)", "level.getGameTime() + life,null)"),
        (0, "||!cached.origin().equals(origin)", ""),
        (0, "return level.dimension().equals(current.dimension())&&withinRange(origin,current.position())?current:null;", "return current;"),
        (0, "||state.active.containsKey(key)||!cached.origin().equals(origin)", "||!cached.origin().equals(origin)"),
        (0, "new Cached(previous.result(),AREA_RECHECK,previous.origin(),null)", "new Cached(previous.result(),AREA_RECHECK,origin,null)"),
        (1, "r.evidence().equals(Wayfinding.merchantTerminalEvidence(level,origin,target,false))", "true"),
        (1, "recent.origin().equals(watch.origin)?recent.outcomes():null", "true?recent.outcomes():null"),
        (3, "return !proof.contains(\"kind\")&&Wayfinding.saleEntrance(level,target,at);",
            "return Wayfinding.withinRange(BlockPos.ZERO,at)&&Wayfinding.saleEntrance(level,target,at);"),
    ]
    for i, before, after in mutants:
        variant = list(args)
        assert variant[i].count(before) == 1
        variant[i] = variant[i].replace(before, after)
        try:
            audit(*variant)
        except AssertionError:
            pass
        else:
            raise AssertionError("undetected source regression: " + before)
    # Two origins in one spatial cache cell; different Y still means different BlockPos.
    a, b, c = (0, 64, 0), (127, 64, 0), (0, 65, 0)
    assert (a[0] >> 7, a[2] >> 7) == (b[0] >> 7, b[2] >> 7) == (c[0] >> 7, c[2] >> 7)
    checks = 0
    for origin, epoch, dim, active, ttl, allow, status, reason in product(
        (a, b, c), (False, True), (False, True), (False, True), (-1, 99, 100, 101),
        (False, True), ("UNAVAILABLE", "AREA"), ("no_evidence_in_range", "survey_interrupted", "pending")):
        got = terminal_model(origin == a, epoch, dim, active, ttl, 100, allow, status, reason)
        expected = reason if origin == a and epoch and dim and not active and ttl >= 0 and (allow or ttl > 100) and status == "UNAVAILABLE" and reason != "pending" else None
        assert got == expected
        checks += 1
    # Cache region and range are separate: endpoint at 3199 is 3072 from B,
    # 3199 from A. Valid old held map is not edited; checkout remains native.
    dist = lambda u, v: (u[0] - v[0]) ** 2 + (u[2] - v[2]) ** 2
    assert dist(a, (3072, 64, 0)) == 3072**2 < dist(a, (3073, 64, 0))
    assert dist(b, (3199, 64, 0)) == 3072**2 < dist(a, (3199, 64, 0))
    old_bug = terminal_model(True, True, True, False, 101, 100, False, "UNAVAILABLE", "no_evidence_in_range")
    assert old_bug and terminal_model(False, True, True, False, 101, 100, False, "UNAVAILABLE", "no_evidence_in_range") is None
    print(f"PASS source contracts; {len(mutants)} rejected source mutations, {checks} finite origin cases; native/old-save/purchase verification pending.")

if __name__ == "__main__":
    main()
