"""R117 cartographer menu: source and constructed controls only (no JVM/GUI claim)."""
from pathlib import Path
from itertools import product
import hashlib,json,re,ast
from locale_source import LANGUAGES,read_locales,apply_contextual_copy
from check_contextual_copy_polish import placeholder_signature
if not __debug__:raise RuntimeError('Use Python with assertions enabled')
ROOT=Path(__file__).resolve().parents[1]
J=ROOT/'src/main/java/dev/riftstrata/world'
V=J/'longnight/VillageWaypointTrades.java'
BASE='aa61db9d5f0200a5f856b3c6e8512412db385dbcae5bdf8e3d80a27cb1a3c88a'
text=V.read_text(encoding='utf-8')
def between(s,start,end):
    a=s.index(start)
    return s[a:s.index(end,a+len(start))]
def ordered(s,*keys):
    i=0
    for k in keys:i=s.index(k,i)+len(k)
def guard(block,start):
    """Extract one actual Java if condition; support only this small boolean grammar."""
    a=block.index('if('+start)+3;depth=1
    for i in range(a,len(block)):
        depth+=(block[i]=='(')-(block[i]==')')
        if not depth:return block[a:i]
    raise AssertionError(start)

def predicate(expr):
    for src,key in (
        ('shown.target().equals(watch.repaired.chart().route().target())','sameRepair'),
        ('shown.target().equals(watch.reopenTarget)','sameReopen'),
        ('watch.reopenTarget!=null','hasReopen'),('watch.repaired!=null','hasRepair'),
        ('refreshed!=null','verified'),('shown==null','noFocus'),('shown!=null','hasFocus'),
        ('reopen==null','noNotice'),('!queue.closeLeads.containsKey(player.getUUID())','noLead')):
        expr=expr.replace(src,key)
    tree=ast.parse(expr.replace('&&',' and ').replace('||',' or ').strip(),mode='eval')
    def run(t,env):
        if isinstance(t,ast.Name):return env[t.id]
        assert isinstance(t,ast.BoolOp) and isinstance(t.op,(ast.And,ast.Or)),ast.dump(t)
        op=all if isinstance(t.op,ast.And) else any
        return op(run(x,env) for x in t.values)
    return lambda row:run(tree.body,row)

def project(source):
    # Model only these actual predicates from routeStatus, not a substitute
    # for execution of MerchantMenu or any Minecraft proof resolver.
    status=between(source,'private static Component routeStatus(', 'private static void updateRouteStatus(')
    repaired=predicate(guard(status,'refreshed!=null'))
    reopen=predicate(guard(status,'watch.reopenTarget!=null'))
    focused=predicate(guard(status,'shown!=null'))
    def show(focus,fresh,replacement):
        row=dict(hasFocus=focus is not None,noFocus=focus is None,hasRepair=fresh is not None,verified=fresh is not None,
                 sameRepair=focus==fresh,hasReopen=replacement is not None,sameReopen=focus==replacement)
        if repaired(row):return 'repair',fresh
        if reopen(row):return 'reopen',replacement
        if focused(row):return 'question',focus
        return 'general',None
    return show

def priority_controls(s):
    actual=project(s)
    close=between(s,'void tradeClosed(', 'void leadLogout(')
    # The existing player/menu/origin/stock checks form the remainder.
    may_close=predicate(guard(close,'watch.reopenTarget!=null').split('&&player.isAlive()',1)[0].strip())
    may_offer=predicate(guard(close,'shown==null&&reopen==null').split('&&player.isAlive()',1)[0].strip())
    choices=[None,'mine','purple','lost']
    checks=0
    for focus,fresh,replacement in product(choices,repeat=3):
        expected=('general',None) if not focus else ('question',focus)
        if replacement and (not focus or replacement==focus):expected=('reopen',replacement)
        if fresh and (not focus or fresh==focus):expected=('repair',fresh)
        assert actual(focus,fresh,replacement)==expected,(focus,fresh,replacement)
        checks+=1
        for prior in (False,True):
            row=dict(noFocus=not focus,hasReopen=bool(replacement),sameReopen=focus==replacement,noLead=not prior)
            allowed=may_close(row)
            assert allowed==bool(replacement and (not focus or focus==replacement))
            assert may_offer(dict(row,noNotice=not allowed))==(not focus and not allowed and not prior)
            checks+=1
    for focus in choices:
        for stale in product((False,True),repeat=3):
            for proofs in product((False,True),repeat=3):
                order=choices[1:];picked={k for k,x,y in zip(order,stale,proofs) if x and y}
                query=[focus] if focus and stale[order.index(focus)] else []
                query.extend(k for k,x in zip(order,stale) if x and k!=focus)
                assert len(query)==len(set(query))==sum(stale)
                expected=focus if focus in picked else next((k for k in order if k in picked),None)
                assert next((k for k in query if k in picked),None)==expected
                checks+=1
    return checks

def audit(s):
    gate=between(s,'public static void beforeTrade(', 'private static List<VillageWayfinding.MerchantChart> readyCharts')
    ordered(gate,'event.getHand() != InteractionHand.MAIN_HAND','merchant.getTradingPlayer() != null','player.isShiftKeyDown() && player.getMainHandItem().isEmpty()','freshWatch=rememberOpenOffers','scheduleVisit(','readyCharts(','appendReadyOffers(')
    assert 'shown' not in gate
    ask=between(s,'private static @javax.annotation.Nullable OpenOffers rememberOpenOffers','private static boolean plainRows(')
    ordered(ask,'queue.openOffers.size()>=MAX_OPEN_OFFERS','long epoch=Wayfinding.merchantRecoveryEpoch();',
            'if(epoch>=0&&merchant instanceof Villager&&!player.isShiftKeyDown()',
            '&&level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)',
            'var held=player.getMainHandItem();','var target=VillageWayfinding.fieldTarget(held);',
            'if(target!=null&&MerchantRouteStatusNetwork.present(player))',
            'watch.shownItem=new java.lang.ref.WeakReference<>(held);',
            'watch.shownTarget=target;watch.shownVisitor=player.getUUID();watch.shownEpoch=epoch;',
            'if(previous!=null)forgetShown(previous);',
            'watch.shownItem=null;watch.shownTarget=null;watch.shownVisitor=null;watch.shownEpoch=-1;',
            'if(removed!=null)forgetShown(removed);')
    assert s.count('watch.shownItem=new')==1
    assert 'java.lang.ref.WeakReference<ItemStack> shownItem;' in s
    assert 'record ShownRoute' not in s and 'class ShownRoute' not in s
    assert 'boolean entrance, @javax.annotation.Nullable VillageWayfinding.Route survey)' in s
    assert 'queue.openOffers.values().forEach(VillageWaypointTrades::forgetShown);queue.openOffers.clear();' in s
    assert 'forgetShown(watch);\n        watch.lastStatus=null;' in s
    shown=between(s,'VillageWayfinding.Route shownRoute(', '/** Passive, current-session')
    ordered(shown,'if(watch.shownItem==null)return null;', 'var held=player.getMainHandItem();',
            'player.getUUID().equals(watch.shownVisitor)&&watch.shownEpoch==Wayfinding.merchantRecoveryEpoch()',
            'player.containerMenu instanceof MerchantMenu menu&&menu.containerId==watch.menuId',
            'watch.recoveryMenu!=null&&watch.recoveryMenu.get()==menu&&idlePayments(menu)',
            '!held.isEmpty()&&watch.shownItem.get()==held&&watch.shownTarget!=null',
            'watch.shownTarget.equals(VillageWayfinding.fieldTarget(held))','return VillageWayfinding.routeFor(watch.shownTarget);',
            'forgetShown(watch);','return null;', 'private static Component shownStatus(',
            'if(exact.contains(Wayfinding.Status.ENTRANCE))return menuStatus("shown_chart",chartName,physicalClue(route));',
            'if(exact.contains(Wayfinding.Status.AREA))return menuStatus("survey_only",name,physicalClue(route));',
            'stock.exhausted().contains(target)','merchant.canRestock()?"restock":"sold_out"',
            'if(!stock.available()&&ready!=null)for(var chart:ready)',
            'if(!route.equals(chart.route())||!currentChart(level,chart))continue;',
            'chart.surveyRoot()==null?"alternate_entrance":"alternate_area"',
            'VillageWayfinding.direction(watch.origin,chart.anchor())','if(route.level()>watch.tier)',
            'menuStatus("shown_rank",chartName,Component.translatable("merchant.level."+route.level()))',
            'if(Wayfinding.merchantPending(level,watch.origin,target))',
            'Wayfinding.merchantTerminalEvidence(level,watch.origin,target,false)',
            'if(evidence!=null)', 'target.equals(id("expansion_mine"))?menuStatus("mine_board"):tip;',
            '"survey_interrupted".equals(evidence)','return menuStatus("shown_unlisted",chartName,tip);')
    assert shown.count('VillageWayfinding.direction(')==shown.count('currentChart(')==1
    for action in ('requestMerchant(', 'enqueue(', 'follow(', 'schedule(', 'request(', 'merchantChart(',
                   'getChunk(', 'getChunkNow(', 'getBiome(', 'appendReadyOffers(', 'getInventory(', 'new ItemStack(',
                   'getOffhandItem(', 'getOrCreateTag(', 'displayClientMessage(', 'send(', 'setCanceled('):
        assert action not in shown and action not in ask,action
    stock=between(s,'private static RouteStock routeStock(', 'ResourceLocation sameTargetReady(')
    ordered(stock,'return routeStock(level,offers,null,null);','if(!WayfindingMerchantCheckout.currentlySaleable(level,map)){stale.add(target);continue;}',
            'if(!offer.isOutOfStock()){','boolean area=VillageWayfinding.isSurvey(map);',
            'if(exact!=null&&target.equals(focus))exact.add(area?Wayfinding.Status.AREA:Wayfinding.Status.ENTRANCE);',
            'if(!area)entrance=true;', 'else if(survey==null)survey=VillageWayfinding.routeFor(target);',
            'else exhausted.add(target);','stale.removeAll(valid);')
    assert stock.count('currentlySaleable(')==stock.count('for(var offer:offers)')==1
    status=between(s,'private static Component routeStatus(', 'private static void updateRouteStatus(')
    ordered(status,'var shown=shownRoute(player,watch);','var exact=java.util.EnumSet.noneOf(Wayfinding.Status.class);',
            'var stock=routeStock(level,offers,shown==null?VillageWayfinding.CORRUPTION:shown.target(),exact);',
            'watch.reopenTarget=sameTargetReady(level,watch,stock,ready,shown);',
            'var refreshed=verifiedRefreshed(level,watch,offers,merchant);',
            'if(refreshed!=null&&(shown==null||watch.repaired!=null&&shown.target().equals(watch.repaired.chart().route().target())))',
            'return refreshed;',
            'if(watch.reopenTarget!=null&&(shown==null||shown.target().equals(watch.reopenTarget)))',
            'return menuStatus("reopen_required"',
            'if(shown!=null)return shownStatus(level,merchant,watch,shown,stock,exact,ready);',
            'if(watch.tier==1&&merchant instanceof Villager&&exact.contains(Wayfinding.Status.ENTRANCE)',
            'player.containerMenu instanceof MerchantMenu menu&&idlePayments(menu)',
            'var purple=VillageWayfinding.routeFor(VillageWayfinding.CORRUPTION);',
            'menuStatus("novice_chart",Component.translatable(purple.nameKey()),physicalClue(purple))',
            'if(stock.entrance())return menuStatus("available");',
            'if(stock.survey()!=null)return menuStatus("survey_only",')
    reopen=between(s,'ResourceLocation sameTargetReady(', 'private static Component refreshedNotice(')
    ordered(reopen,'return sameTargetReady(level,watch,stock,ready,null);','if(ready==null)return null;',
            'if(shown!=null&&stock.stale().contains(shown.target())){',
            'var match=recoveryChart(level,watch.origin,watch.tier,shown.target(),ready);',
            'if(match.isPresent()&&currentChart(level,match.get()))return shown.target();',
            'for(var route:VillageWayfinding.routes()){',
            'if(route.equals(shown)||!stock.stale().contains(route.target()))continue;',
            'var chart=recoveryChart(level,watch.origin,watch.tier,route.target(),ready);',
            'if(chart.isPresent()&&currentChart(level,chart.get()))return route.target();')
    assert reopen.count('recoveryChart(')==reopen.count('currentChart(')==2
    closed=between(s,'void tradeClosed(', 'void leadLogout(')
    ordered(closed,'watch.recoveryMenu.get()==event.getContainer()','player.containerMenu==event.getContainer()',
            'var shown=watch.statusSession!=0&&MerchantRouteStatusNetwork.present(player)',
            '&&level.getGameTime()<watch.expires?shownRoute(player,watch):null;','watch.recoveryMenu.clear();',
            'if(watch.reopenTarget!=null&&(shown==null||shown.target().equals(watch.reopenTarget))',
            'reopen=menuStatus("reopen_closed",','if(shown==null&&reopen==null&&!queue.closeLeads.containsKey(player.getUUID())',
            'var target=continuationTarget(level,merchant.getOffers(),watch.tier,ready);',
            'if(shown!=null){','if(prior!=null&&prior.menuId()==watch.menuId)clearLead(level,player.getUUID());',
            'clearOpenOffers(level,player.getUUID());')
    assert not any(k in closed for k in ('requestMerchant(','follow(','newMerchantRow(','appendReadyOffers('))
    empty=between(s,'ServerPlayer freeLeadVisitor(', '/** A genuine direction')
    assert '!player.getItemInHand(event.getHand()).isEmpty()' in empty
    area=between(s,'void showAreaLead(', 'void rememberLead(')
    ordered(area,'var player = freeLeadVisitor(event,level);','if (player == null) return;', 'player.displayClientMessage(', 'Wayfinding.follow(player,target);')
    crystal=between(s,'void showCrystalQuestion(', 'boolean needsCrystalQuestion(')
    ordered(crystal,'var player = freeLeadVisitor(event,level);','if (player == null || !needsCrystalQuestion','player.displayClientMessage(')
    update=between(s,'private static void updateRouteStatus(', 'private static void clearRouteStatus(')
    ordered(update,'if(watch.statusSession==0||!MerchantRouteStatusNetwork.present(player)){','return;',
            'var text=routeStatus(', 'if(!text.equals(watch.lastStatus)||watch.repeatInitialStatus){',
            'MerchantRouteStatusNetwork.send(player,watch.menuId,watch.statusSession,text);',
            'watch.lastStatus=text;watch.repeatInitialStatus=false;')
    assert s.count('MerchantRouteStatusNetwork.send(')==3
    assert s.count('routeStatus(level,queue,player,merchant,watch,ready)')==1
    assert 'MAX_OPEN_OFFERS = 12, OPEN_OFFER_TICKS = 2400, MAX_NATIVE_ROWS = 64' in s
    assert 'MAX_QUEUED = 24, WARM_EVERY = 40' in s
    assert 'return offered.isEmpty() || offered.size()==1&&!offered.contains(VillageWayfinding.CORRUPTION);' in s
    assert 'if(offered.size()>=slots&&!latePurple)continue;' in s
    assert 'if (tier != 1 || !(merchant instanceof Villager) || !charts.isEmpty())' in s

def natural_inputs():
    fields=(J/'wayfinding/FieldRouteReading.java').read_text(encoding='utf8')
    ordered(fields,'if(stack.is(Items.FILLED_MAP))', 'MapItem.getMapId(stack)==null','!tag.contains("anchor",Tag.TAG_LONG)',
            '!Level.OVERWORLD.location().toString().equals(tag.getString("dimension"))',
            'else if(stack.is(Items.WRITTEN_BOOK))', '!"Riftstrata".equals(tag.getString("author"))',
            '!"Wayfinding / 寻路".equals(tag.getString("title"))','mark.getInt("v")!=1','VillageWayfinding.routeFor(target)!=null')
    route=(J/'wayfinding/VillageWayfinding.java').read_text(encoding='utf8')
    for k in ('route("expansion_mine", 8, 2, "abandoned_rails");','route("corruption_ravine", 12, 1, "purple_outcrop");',
              'new ItemStack(Items.EMERALD,route.emeralds()),new ItemStack(Items.COMPASS),map,wandering?1:4,5,.05f',
              'fieldTarget(ItemStack item){return FieldRouteReading.target(item);}', 'FieldRouteReading.mark(book,level,target)'):
        assert k in route,k
    loot=(J/'longnight/FieldRouteLoot.java').read_text(encoding='utf8')
    ordered(loot,'Map.entry("minecraft:chests/abandoned_mineshaft","expansion_mine")',
            'if(name.equals("expansion_mine"))','MinecartChest.class','!nativeUnpack(true)','!spare(loot,empty',
            'BiomeTags.IS_BADLANDS','VillageWayfinding.fieldTarget(inv.getItem(slot))',
            'VillageWayfinding.newExplorationMap(level,at,target).orElseGet(()->VillageWayfinding.newClueBook(level,at,target))')
    read=(J/'wayfinding/SummonSensing.java').read_text(encoding='utf8')
    ordered(read,'void sense(PlayerInteractEvent.RightClickItem event)','!player.isShiftKeyDown()',
            'var field=FieldRouteReading.target(held);','!aimsAtAir(player, level)',
            'FieldRouteReading.readMarked(player,held,route)','Wayfinding.requestMerchant(level,origin,route)')
    board=(J/'longnight/LongNightRouteReaders.java').read_text(encoding='utf8')
    ordered(board,'OLD_RAILS=new ResourceLocation(Riftstrata.ID,"expansion_mine")','!event.getItemStack().isEmpty()',
            'player.isShiftKeyDown()', 'if (!stockBoard(sign,site.fullVillage())) return;',
            'site.id().equals(LongNightVillages.LOST)?OLD_RAILS','Wayfinding.requestMerchant(level,pos,target);')
    return len(re.findall(r'(?m)^\s+route\("',route))

def copy_checks():
    assets=ROOT/'src/main/resources/assets/riftstrata'
    tables=read_locales(assets)
    s=json.loads((ROOT/'tools/contextual_copy.json').read_text(encoding='utf-8'))
    for i,lang in enumerate(LANGUAGES):
        tb=tables[lang]
        apply_contextual_copy(tb,lang)
        assert (json.dumps(tb,ensure_ascii=False,indent=2)+'\n').encode()==(assets/'lang'/(lang+'.json')).read_bytes()
        for k,n in [('novice_chart',2),('shown_chart',2),('shown_rank',2),('shown_unlisted',2),('mine_board',0),('survey_only',2),('reopen_required',1),('origin_moved',0),('reopen_closed',1),('refreshed',1),('continue_local',0)]:
            key='riftstrata.wayfinding.menu.'+k
            assert s[key][i]==tb[key]
            assert placeholder_signature(tb[key])==placeholder_signature('%s'*n)
            assert ('case "'+k+'" -> Component.translatableWithFallback(MENU_STATUS+state,"'+s[key][1]+'",args);') in text
            if k!='mine_board':assert not any(t in tb[key].lower() for t in ('mine','矿井','矿坑','失落村庄'))
    return len(s),{l:len(tables[l]) for l in LANGUAGES}

def model(shown,tier,rank,proof,other,ready,pending,terminal):
    # Constructed branch matrix. Native validation supplies proof, never the item.
    if not shown:return 'novice_chart' if tier==1 and other else 'unchanged'
    if proof=='entrance':return 'shown_chart'
    if proof=='area':return 'survey_only'
    if proof=='sold':return 'sold_out'
    if not other and ready in ('entrance','area'):return 'alternate_'+ready
    if rank>tier:return 'shown_rank'
    if pending:return 'seeking'
    if terminal in ('interrupted','not_found'):return terminal
    return 'shown_unlisted'

def controls():
    runs=0
    for bits in product((True,False),repeat=14):
        # Item capture / identity / epoch / negotiated menu / idle eligibility.
        peer,main,actor,overworld,cartographer,upright,known,same_user,same_epoch,same_menu,same_id,idle,same_item,same_target=bits
        captured=peer and main and actor and overworld and cartographer and upright and known
        active=captured and same_user and same_epoch and same_menu and same_id and idle and same_item and same_target
        assert active==all(bits)
        if not active:
            # A later item is not an acquisition source in this watch.
            kept=captured if active else False
            assert not kept
        runs+=1
    outcomes=set()
    for values in product((False,True),range(1,6),range(1,5),('none','stale','entrance','area','sold'),
            (False,True),('none','other','stale','entrance','area'),(False,True),('none','expired','foreign','interrupted','not_found')):
        shown,tier,rank,proof,other,ready,pending,terminal=values
        answer=model(*values);outcomes.add(answer)
        assert (answer=='shown_chart')==(shown and proof=='entrance')
        assert (answer=='survey_only')==(shown and proof=='area')
        assert (answer=='sold_out')==(shown and proof=='sold')
        if not shown:assert answer in ('novice_chart','unchanged')
        if answer.startswith('alternate_'):
            assert not other and proof in ('none','stale') and ready in ('entrance','area') and answer.endswith(ready)
        if answer=='shown_rank':assert rank>tier and proof in ('none','stale')
        if answer in ('interrupted','not_found'):assert not pending and terminal==answer and rank<=tier
        runs+=1
    assert len(outcomes)==12,outcomes
    # Original cadence, no extending or per-customer loop: at most one poll per 40 ticks.
    polls=[tick for tick in range(72,2472) if (tick+10129)%40==0]
    assert (len(polls),polls[0],polls[-1])==(60,111,2471)
    assert model(False,1,2,'none',True,'none',True,'none')=='novice_chart'
    assert model(True,1,2,'none',True,'none',True,'none')=='shown_rank'
    assert model(True,1,2,'stale',False,'entrance',False,'none')=='alternate_entrance'
    assert model(True,1,2,'area',True,'none',False,'none')=='survey_only'
    assert model(True,2,2,'none',True,'none',False,'expired')=='shown_unlisted'
    return runs

mutants=[
 ('watch.reopenTarget=sameTargetReady(level,watch,stock,ready,shown);','watch.reopenTarget=sameTargetReady(level,watch,stock,ready);'),
 ('if(refreshed!=null&&(shown==null||watch.repaired!=null&&shown.target().equals(watch.repaired.chart().route().target())))','if(refreshed!=null)'),
 ('if(watch.reopenTarget!=null&&(shown==null||shown.target().equals(watch.reopenTarget)))','if(watch.reopenTarget!=null)'),
 ('if(route.equals(shown)||!stock.stale().contains(route.target()))continue;', 'if(!stock.stale().contains(route.target()))continue;'),
 ('if(match.isPresent()&&currentChart(level,match.get()))return shown.target();','if(match.isPresent())return shown.target();'),
 ('if(shown!=null&&stock.stale().contains(shown.target())){','if(shown!=null){'),
 ('&&level.getGameTime()<watch.expires?shownRoute(player,watch):null;','?shownRoute(player,watch):null;'),
 ('if(watch.reopenTarget!=null&&(shown==null||shown.target().equals(watch.reopenTarget))\n                    &&player.isAlive()', 'if(watch.reopenTarget!=null&&player.isAlive()'),
 ('if(shown==null&&reopen==null&&!queue.closeLeads.containsKey(player.getUUID())','if(reopen==null&&!queue.closeLeads.containsKey(player.getUUID())'),
 ('if(prior!=null&&prior.menuId()==watch.menuId)clearLead(level,player.getUUID());',''),
 ('!player.getItemInHand(event.getHand()).isEmpty()', 'false'),
 ('if (player == null) return;\n        player.getPersistentData().putLong(NEXT_FREE_LEAD','player.getPersistentData().putLong(NEXT_FREE_LEAD'),
 ('merchant instanceof Villager&&!player.isShiftKeyDown()', 'true'),('&&level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)',''),
 ('var held=player.getMainHandItem();','var held=player.getOffhandItem();'),
 ('if(target!=null&&MerchantRouteStatusNetwork.present(player))','if(target!=null)'),
 ('new java.lang.ref.WeakReference<>(held);','held;'),('if(previous!=null)forgetShown(previous);',''),
 ('if(removed!=null)forgetShown(removed);',''),('queue.openOffers.values().forEach(VillageWaypointTrades::forgetShown);',''),
 ('forgetShown(watch);\n        watch.lastStatus=null;','watch.lastStatus=null;'),
 ('player.getUUID().equals(watch.shownVisitor)','true'),('watch.shownEpoch==Wayfinding.merchantRecoveryEpoch()','true'),
 ('player.containerMenu instanceof MerchantMenu menu&&menu.containerId==watch.menuId','true'),
 ('watch.recoveryMenu!=null&&watch.recoveryMenu.get()==menu&&idlePayments(menu)','true'),
 ('watch.shownItem.get()==held','true'),('watch.shownTarget.equals(VillageWayfinding.fieldTarget(held))','true'),
 ('if(exact!=null&&target.equals(focus))','if(exact!=null)'),
 ('if(!WayfindingMerchantCheckout.currentlySaleable(level,map)){stale.add(target);continue;}',''),
 ('if(!offer.isOutOfStock()){\n                // Collect','if(true){\n                // Collect'),
 ('area?Wayfinding.Status.AREA:Wayfinding.Status.ENTRANCE','Wayfinding.Status.ENTRANCE'),
 ('if(!route.equals(chart.route())||!currentChart(level,chart))continue;',''),
 ('if(!stock.available()&&ready!=null)for(var chart:ready)','if(ready!=null)for(var chart:ready)'),
 ('if(route.level()>watch.tier)','if(false)'),('Wayfinding.merchantTerminalEvidence(level,watch.origin,target,false)','Wayfinding.merchantTerminalEvidence(level,watch.origin,target,true)'),
 ('target.equals(id("expansion_mine"))?menuStatus("mine_board"):tip','menuStatus("mine_board")'),
 ('if(shown!=null)return shownStatus','if(true)return shownStatus'),
 ('var exact=java.util.EnumSet.noneOf(Wayfinding.Status.class);','var exact=java.util.EnumSet.allOf(Wayfinding.Status.class);'),
 ('if(!text.equals(watch.lastStatus)||watch.repeatInitialStatus){','if(true){'),
 ('OPEN_OFFER_TICKS = 2400','OPEN_OFFER_TICKS = 3000'),
 ('var chartName=Component.translatable(route.nameKey());','var chartName=Component.translatable(route.nameKey());Wayfinding.requestMerchant(level,watch.origin,target);'),
 ('var chartName=Component.translatable(route.nameKey());','var chartName=Component.translatable(route.nameKey());level.getChunk(0,0);'),
 ('var chartName=Component.translatable(route.nameKey());','var chartName=Component.translatable(route.nameKey());Wayfinding.follow(player,target);'),
]
if __name__=='__main__':
    audit(text)
    for old,new in mutants:
        assert old in text,old
        try:audit(text.replace(old,new,1))
        except (ValueError,AssertionError):pass
        else:raise AssertionError('accepted source mutation: '+old)
    from merchant_copy119_inverse import before_merchant_copy, MERCHANT_NEW_SHA
    assert hashlib.sha256(text.encode()).hexdigest()==MERCHANT_NEW_SHA
    historical=before_merchant_copy(text)
    assert hashlib.sha256(historical.encode()).hexdigest()==BASE
    # Local renaming is the only change allowed on top of the drift fix.
    assert text.count('freshEvidence')==4 and text.count('priorEvidence')==3
    assert hashlib.sha256(historical.replace('freshEvidence','exact').replace('priorEvidence','exact').encode()).hexdigest()=='f6af3d0c68cad11c9dd6e29e0115e99aa32d05fd697b759182578bee5e1536d0'
    print(json.dumps(dict(sourceSHA=MERCHANT_NEW_SHA,sourceMutantsRejected=len(mutants),finiteCases=controls(),priorityCases=priority_controls(text),routes=natural_inputs(),
         copy=copy_checks(),client=False,native=False,actualCompile=False,scope='SOURCE_AND_MODEL_ONLY'),sort_keys=True))
