"""#330 live MerchantMenu chart row freeze, exact-source guard and finite cases.
Run from any repository holding the exact official5151 parent + candidate:
    git show COMMIT:tools/check_merchant_row_freeze_candidate.py | python -B - COMMIT
No JVM. Native connected client A/B preview and paid effect remain separate.
"""
import json,re,subprocess,sys
BASE="5151d661d843fe5278b1fc3c60f1bac381e5813b7c5d78d7fc31b3578b058b01"
REV=sys.argv[1] if len(sys.argv)>1 else "HEAD"
J="src/main/java/dev/riftstrata/"
L=J+"world/longnight/VillageWaypointTrades.java"
def load(rev,p):return subprocess.check_output(["git","show",rev+":"+p],text=True)
base,source=load(BASE,L),load(REV,L)
def method(text,name):
    m=re.search(r"(?:public|private) static [^\n]*?\b"+name+r"\(",text)
    assert m,name
    i=text.index("{",m.end());j=i+1;d=1
    while d:
        if text[j]=="{":d+=1
        if text[j]=="}":d-=1
        j+=1
    return text[m.start():j]
def frozen(text):
    refresh=method(text,"refreshOpenOffers")
    assert "repairOne(" not in refresh and "rows.set(" not in refresh and "offers.set(" not in refresh
    assert "if(idlePayments(menu)){" in refresh and "appendReadyOffers(" in refresh and "if(offers.size()>size)" in refresh
    assert refresh.index("if(idlePayments(menu))")<refresh.index("appendReadyOffers(")<refresh.index("watch.prefix=List.copyOf(offers)")
    assert "new MerchantOffers(offers.createTag())" in refresh
    assert text.count("repairOne(")==2
    opening=method(text,"beforeTrade");assert "merchant.getTradingPlayer() != null" in opening
    assert opening.index("merchant.getTradingPlayer() != null")<opening.index("freshWatch=rememberOpenOffers(")<opening.index("freshWatch.repaired=repairOne(")<opening.index("appendReadyOffers(")
    assert "if(freshWatch!=null&&plainRows(offers))" in opening
try:frozen(base)
except AssertionError:pass
else:raise AssertionError("old actual5151 live repair incorrectly passed new freeze")
frozen(source)
# Existing true native economy and budget, source route and old holdings unchanged.
for n in ("merchantJoined","merchantTier","regionOf","noteActiveVisit","retryActiveVisit","schedule","warm","readyCharts","offeredTargets","hasSaleableRoute",
          "horizontalDistance","roomForLateMap","appendReadyOffers","clearOpenOffers","plainRows","unchangedPrefix","idlePayments","showCrystalQuestion","needsCrystalQuestion","freeLeadVisitor","merchantAreaLead","showAreaLead","rememberLead","clearLead","tradeOpened","leadLogout","leadDimension","leadDeath","openOffersUnload","priority","contextual","id"):
    assert method(base,n)==method(source,n),n
assert source.count("Wayfinding.requestMerchant(")==base.count("Wayfinding.requestMerchant(")
r=method(source,"repairOne")
for part in (
    "WayfindingMerchantCheckout.currentlySaleable(level,oldMap)",
    "c.route().target().equals(target)",
    "VillageWayfinding.issueMerchantMap(level,candidate.get())",
    "var tag=old.createTag()",
    'tag.put("sell",newSell.copy())',
    "rows.set(n,new MerchantOffer(tag))",
    "new ChartRepair(n,oldSell,newSell,candidate.get())"):
    assert part in r,part
assert r.count("issueMerchantMap(")==1 and r.count("rows.set(")==1 and "return null;" in r
for part in ("increaseUses","resetUses","setUses","setToOutOfStock","rechart","requestMerchant","getInventory","setItem"):
    assert part not in r,part
# Exact existing same target validity, current real updated row and idle append.
st=method(source,"routeStock");rr=method(source,"sameTargetReady");rf=method(source,"verifiedRefreshed");rs=method(source,"routeStatus")
assert "stale.removeAll(valid)" in st and "!WayfindingMerchantCheckout.currentlySaleable(level,map)" in st and "!offer.isOutOfStock()" in st
assert "stock.stale().contains(chart.route().target())&&currentChart(level,chart)" in rr
assert "Wayfinding.saleEntrance(level,target,chart.anchor())" in method(source,"currentChart")
assert "Wayfinding.saleAnchor(level,target,chart.surveyRoot(),chart.anchor())" in method(source,"currentChart")
assert "repair.newSell().equals(row.getResult().save(new net.minecraft.nbt.CompoundTag()))" in rf and "currentlySaleable(level,row.getResult())" in rf and "row.isOutOfStock()" in rf
assert rs.index("watch.reopenTarget=sameTargetReady")<rs.index("verifiedRefreshed(")<rs.index('menuStatus("reopen_required"')<rs.index('menuStatus("available")')
assert "stock.exhausted().contains(chart.route().target())" in rs
assert "updateRouteStatus(level,queue,player,merchant,watch,ready)" in method(source,"refreshOpenOffers")
for n in ("routeStock","sameTargetReady","currentChart","verifiedRefreshed","routeStatus","updateRouteStatus"):
    m=method(source,n)
    for bad in ("requestMerchant(","Wayfinding.request(","Wayfinding.follow(","newMerchantRow(","issueMerchantMap(",".setItem(",".setCount(",".setUses(",".setToOutOfStock("):
        assert bad not in m,(n,bad)
close=method(source,"tradeClosed")
assert "watch.menuId==event.getContainer().containerId" in close and "player.containerMenu==event.getContainer()" in close
assert "watch.reopenTarget!=null&&player.isAlive()" in close and "level.hasChunkAt(watch.origin)" in close and "merchant.isAlive()" in close
assert "clearOpenOffers(level,player.getUUID())" in close and 'menuStatus("reopen_closed"' in close
assert "clearLead(level,player.getUUID())" in close and close.count("NEXT_FREE_LEAD")==method(base,"tradeClosed").count("NEXT_FREE_LEAD")
for p in ("world/wayfinding/Wayfinding.java","world/wayfinding/VillageWayfinding.java","world/wayfinding/WayfindingMerchantCheckout.java","world/wayfinding/WayfindingDirectory.java","world/wayfinding/WayfindingRegionRead.java","world/crafts/ChartMaintenance.java","world/longnight/MerchantRouteStatusNetwork.java","client/MerchantRouteStatusClient.java","progression/ProgressionNetwork.java"):
    assert load(BASE,J+p)==load(REV,J+p),p
assert load(BASE,"src/main/resources/coremods/riftstrata_chart_maintenance.js")==load(REV,"src/main/resources/coremods/riftstrata_chart_maintenance.js")
# Exactly three short new keys and one old no-fee instruction changed.
loc="tools/contextual_copy.json"
a,b=(json.loads(load(r,loc)) for r in (BASE,REV))
changed={k:v for k,v in b.items() if a.get(k)!=v}
assert set(changed)=={"riftstrata.wayfinding.menu.reopen_required","riftstrata.wayfinding.menu.reopen_closed","riftstrata.wayfinding.menu.refreshed","riftstrata.wayfinding.field.trade_refresh"}
assert set(a)<=set(b)
for i,lang in enumerate(("zh_cn","en_us")):
    q="src/main/resources/assets/riftstrata/lang/"+lang+".json"
    x,y=(json.loads(load(r,q)) for r in (BASE,REV))
    assert y=={**x,**{k:v[i] for k,v in changed.items()}}
assert "关闭并重新打开" in changed["riftstrata.wayfinding.field.trade_refresh"][0]
assert "close and reopen" in changed["riftstrata.wayfinding.field.trade_refresh"][1]
# Abstract conditions apply only to the above source-exact branch contract,
# not a simulated native offer transaction or proof of user-visible images.
def scene(opened,empty,old_valid,same_b,room,different_b):
    row="A";append=False;fee=0
    if opened:
        append=empty and room and different_b
    elif not old_valid and same_b:
        row="B"
    return row,append,fee
assert scene(True,True,False,True,False,False)==("A",False,0)
assert scene(True,False,False,True,True,True)==("A",False,0)
assert scene(True,True,False,True,True,True)==("A",True,0)
assert scene(True,True,True,True,True,True)==("A",True,0)
assert scene(False,True,False,True,False,False)==("B",False,0)
assert scene(False,True,True,True,False,False)==("A",False,0)
assert scene(False,True,False,False,False,False)==("A",False,0)
print("PASS exact prior source risk negative, current freeze/unchanged native economics and request/checkout/rechart/protocol/locale controls; seven abstract cases; actual GUI purchase NOT RUN")

# The three new captions also travel through the existing component serializer.
# A prior same-version client may not have these new keys. Keep its English
# fallback exact to the authoritative current locale, leave all other calls alone.
FALLBACK_PARENT="a23ec8b612e4caf4a667d3f129bdc3b7e5e137d282476de3d58ac3150446e608"
prior=load(FALLBACK_PARENT,L)
en=json.loads(load(REV,"src/main/resources/assets/riftstrata/lang/en_us.json"))
fallback_keys=("reopen_required","reopen_closed","refreshed")
def fallback_contract(text):
    expected='''private static Component menuStatus(String state,Object... args){
        return switch(state){
'''+"".join("            case "+json.dumps(key)+" -> Component.translatableWithFallback(MENU_STATUS+state,"+json.dumps(en["riftstrata.wayfinding.menu."+key])+",args);\n" for key in fallback_keys)+'''            default -> Component.translatable(MENU_STATUS+state,args);
        };
    }'''
    assert method(text,"menuStatus")==expected
try:fallback_contract(prior)
except AssertionError:pass
else:raise AssertionError("old a23 raw-key-risk method incorrectly accepted")
fallback_contract(source)
assert source.replace(method(source,"menuStatus"),method(prior,"menuStatus"),1)==prior
assert subprocess.check_output(["git","rev-parse",REV+"^"],text=True).strip()==FALLBACK_PARENT
assert set(subprocess.check_output(["git","diff","--name-only",FALLBACK_PARENT,REV],text=True).splitlines())=={L,"tools/check_merchant_row_freeze_candidate.py"}
print("PASS exact three old-client English fallbacks, prior a23 risk negative, all other Java and locale/protocol preserved; native old-client display NOT RUN")
