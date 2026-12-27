"""Read-only source/locale regression for the private #330 candidate (no JVM).
Usage: python -B tools/check_merchant_route_status_candidate.py [git revision]
This is not a proof of native packet order, rendering, or ordinary gameplay.
"""
import json,re,subprocess,sys
from pathlib import Path
BASE="1472af28394744560d8cb8651ed7084d14cfe45ed9c9684e0ef13806e44615d5"
REV=sys.argv[1] if len(sys.argv)>1 else "HEAD"
def load(rev,path):
    return subprocess.check_output(["git","show",rev+":"+path],text=True)
J="src/main/java/dev/riftstrata/"
L=J+"world/longnight/VillageWaypointTrades.java"
V=J+"world/wayfinding/VillageWayfinding.java"
N=J+"world/longnight/MerchantRouteStatusNetwork.java"
C=J+"client/MerchantRouteStatusClient.java"
b,t=load(BASE,L),load(REV,L)
def span(s,a,z):return s[s.index(a):s.index(z,s.index(a))]
# Preserve the originals, including active follow, checkout, offer writes,
# native economic mutation boundary and exact old-client behavior.
for a,z in (
 ("private static void schedule","@SubscribeEvent\n    public static void warm"),
 ("@SubscribeEvent(priority = EventPriority.LOWEST)","private static List<VillageWayfinding.MerchantChart> readyCharts"),
 ("private static List<VillageWayfinding.MerchantChart> readyCharts","private static void rememberOpenOffers"),
 ("private static boolean plainRows","private static void openOfferSession"),
 ("private static boolean idlePayments","private static void refreshOpenOffers"),
 ("private static void showCrystalQuestion","private static int priority"),
):assert span(b,a,z)==span(t,a,z),a
assert load(BASE,V).replace("private static Component direction(","public static Component direction(")==load(REV,V)
passive=span(t,"private static final String MENU_STATUS","private static void showCrystalQuestion")
assert not any(x in passive for x in ("requestMerchant(","Wayfinding.request(","Wayfinding.follow(","newMerchantRow(","issueMerchantMap(","sendMerchantOffers(",".setItem(",".putBoolean(",".setCount("))
for x in ("currentlySaleable(level,map)","!offer.isOutOfStock()","merchant.canRestock()","saleEntrance(level,target,chart.anchor())","saleAnchor(level,target,chart.surveyRoot(),chart.anchor())","job.origin.equals(watch.origin)","recent.origin().equals(watch.origin)","no_evidence_in_range","survey_interrupted","not_requested","if(pending!=null)return pending","if(terminal!=null)return terminal","if(remembered!=null)return remembered","text.equals(watch.lastStatus)","watch.repeatInitialStatus"):
    assert x in passive,x
assert t.count("Wayfinding.requestMerchant(")==b.count("Wayfinding.requestMerchant(")
assert "rememberOutcome(job.outcomes,next,result);" in t
assert "OPEN_OFFER_TICKS = 2400" in t and "MAX_OPEN_OFFERS = 12" in t and "WARM_EVERY = 40" in t
n,c=load(REV,N),load(REV,C)
for x in ("NetworkDirection.PLAY_TO_CLIENT","NetworkRegistry.ABSENT.version()","NetworkRegistry.ACCEPTVANILLA","CHANNEL.isRemotePresent(player.connection.connection)","buf.writeComponent(view.text())","buf.readComponent()"):
    assert x in n,x
assert "PLAY_TO_SERVER" not in n and "getString()" not in n
for x in ("mc.player.containerMenu!=current.getMenu()","current.getMenu().containerId!=view.menuId()","view.session()<=highestSession","activeSession!=view.session()","ScreenEvent.Opening","ScreenEvent.Closing","LoggingOut","mc.font.split(text,width-12)","y+h>current.height-2"):
    assert x in c,x
assert "setScreen(" not in c and "new MerchantScreen(" not in c and "RegisterGuiOverlaysEvent" not in c
# The two guard regressions are source-exact. Preserve a4ff as an actual rejected
# negative for both, rather than silently evaluating only the repaired branch.
PREVIOUS="a4ff7d5d9310acdfc0061495305d564a591b14dbb67568078175f4fce5b16cf7"
def stock_guard(text):
    view=span(text,"private static Component routeStatus","long region=regionOf(watch.origin)")
    assert "var exhaustedTargets=new java.util.HashSet<ResourceLocation>();" in view
    assert view.index("var target=VillageWayfinding.mapTarget(map);") < view.index("if(target==null||!WayfindingMerchantCheckout.currentlySaleable(level,map))continue;") < view.index('if(!offer.isOutOfStock())return menuStatus("available");') < view.index("exhaustedTargets.add(target);")
    assert view.count("exhaustedTargets.add(")==1
    assert "if(exhaustedTargets.contains(chart.route().target()))continue;" in view
    assert "offered.contains(" not in view and "offeredTargets(" not in view
    assert view.index("if(exhaustedTargets.contains(chart.route().target()))continue;") < view.index("Wayfinding.saleEntrance(level,target,chart.anchor())") < view.index('if(!exhaustedTargets.isEmpty())return menuStatus(merchant.canRestock()?"restock":"sold_out");')
    return view
def background_guard(text):
    assert "render(ScreenEvent.BackgroundRendered e)" in text
    assert "ScreenEvent.Render.Post" not in text
for guard,original in ((stock_guard,load(PREVIOUS,L)),(background_guard,load(PREVIOUS,C))):
    try:
        guard(original)
    except AssertionError:
        pass
    else:
        raise AssertionError("original a4ff unexpectedly satisfied corrected guard")
stock_guard(t)
background_guard(c)

# Static truth table for the exact set-membership guard above. Each row is
# (target, current native proof, exhausted) and each ready candidate is already
# proof-checked. This is a method-level abstract control, not native execution.
def decision(rows,ready):
    exhausted_targets=set()
    for target,saleable,exhausted in rows:
        if target is None or not saleable:continue
        if not exhausted:return "available"
        exhausted_targets.add(target)
    for target in ready:
        if target not in exhausted_targets:return ("alternative",target)
    return "sold_out" if exhausted_targets else "no_verified"
assert decision([("A",True,True),("B",False,True)],["B"])==("alternative","B")
assert decision([("A",True,True),("B",False,False)],["A","B"])==("alternative","B")
assert decision([("A",True,True)],["A"])=="sold_out"
assert decision([("A",True,False),("B",False,True)],["B"])=="available"
assert decision([("B",False,True)],[])=="no_verified"
assert decision([("A",True,True),("B",True,True)],["B"])=="sold_out"

source="tools/contextual_copy.json"
old,new=(json.loads(load(x,source)) for x in (BASE,REV))
added={k:v for k,v in new.items() if k not in old}
assert len(added)==11 and all(k.startswith("riftstrata.wayfinding.menu.") for k in added)
assert {k:new[k] for k in old}==old
for i,lang in enumerate(("zh_cn","en_us")):
    path="src/main/resources/assets/riftstrata/lang/"+lang+".json"
    old,new=(json.loads(load(x,path)) for x in (BASE,REV))
    assert new=={**old,**{k:v[i] for k,v in added.items()}}
    for k,pair in added.items():
        assert pair[i] and sorted(re.findall(r"%[123]\$s|%s",pair[0]))==sorted(re.findall(r"%[123]\$s|%s",pair[1])),k
# Java cross-package accessibility is part of the read-only status contract.
# Keep the native validation body and private overload byte-identical.
way="world/wayfinding/Wayfinding.java"
old_sig="    static boolean saleAnchor(ServerLevel level,ResourceLocation target,long root,BlockPos site){"
public_sig=old_sig.replace("static","public static",1)
def visibility_guard(text):
    assert text.count(public_sig)==1,"saleAnchor is inaccessible from world.longnight"
    assert text.count("    static boolean saleAnchor(ServerLevel level,ResourceLocation target,long root,BlockPos site,boolean legacyMidpoint){")==1
    assert text.replace(public_sig,old_sig)==load(BASE,J+way),"unexpected Wayfinding semantic/source change"
try:
    visibility_guard(load("efe202ae0d11d3f1671e1af5fd335d74ac01048861ce903f38aabaf81e29ef65",J+way))
except AssertionError:
    pass
else:
    raise AssertionError("original inaccessible saleAnchor unexpectedly passed")
visibility_guard(load(REV,J+way))
for path in ("world/wayfinding/WayfindingDirectory.java","world/wayfinding/WayfindingRegionRead.java","world/wayfinding/WayfindingMerchantCheckout.java","progression/ProgressionNetwork.java"):
    assert load(BASE,J+path)==load(REV,J+path),path
print("PASS source-only original mechanics, native proof boundaries, optional packet, view lifecycle, locale authority; 3 original guard negatives including cross-package visibility, 6 abstract stock cases; native GUI NOT RUN")
