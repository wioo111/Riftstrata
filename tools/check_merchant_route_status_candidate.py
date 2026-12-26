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
for path in ("world/wayfinding/Wayfinding.java","world/wayfinding/WayfindingDirectory.java","world/wayfinding/WayfindingRegionRead.java","world/wayfinding/WayfindingMerchantCheckout.java","progression/ProgressionNetwork.java"):
    assert load(BASE,J+path)==load(REV,J+path),path
print("PASS source-only original mechanics, native proof boundaries, optional packet, view lifecycle, locale authority; native GUI NOT RUN")
