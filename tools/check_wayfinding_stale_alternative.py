"""#330 narrow source/finite-case audit; never claims a native transaction."""
from pathlib import Path
import hashlib,itertools,json,re,subprocess
ROOT=Path(__file__).resolve().parents[1]
BASE='1722290c229bdd2007f7bd8f05d3e38f42ec30ec57358dba1d547acd251b4a7e'
FILE='src/main/java/dev/riftstrata/world/longnight/VillageWaypointTrades.java'
def gitshow(commit,path):return subprocess.check_output(['git','show',commit+':'+path],cwd=ROOT).decode('utf-8')
before=gitshow(BASE,FILE);after=(ROOT/FILE).read_text()
def expect(text,old,new):
    assert text.count(old)==1,(old,text.count(old));return text.replace(old,new,1)
def method(source,name):
    m=re.search(r'(?:public|private) static [^\n]*?\b'+name+r'\(',source)
    assert m,name
    i=source.index('{',m.end());depth=1;j=i+1
    while depth:
        if source[j]=='{':depth+=1
        elif source[j]=='}':depth-=1
        j+=1
    return source[m.start():j]
# Existing stock economics, native offer creation/repair and late-purple
# behavior, session refresh, no-fake following/cooldown remain byte exact.
PRESERVED=('merchantJoined','merchantTier','regionOf','noteActiveVisit','retryActiveVisit','schedule','warm',
    'readyCharts','offeredTargets','horizontalDistance','roomForLateMap','appendReadyOffers','rememberOpenOffers','clearOpenOffers',
    'plainRows','hasRouteRow','repairOne','unchangedPrefix','openOfferSession','idlePayments','refreshOpenOffers',
    'needsCrystalQuestion','freeLeadVisitor','clearLead','leadLogout','leadDimension','leadDeath','openOffersUnload','priority','contextual','id')
for name in PRESERVED:assert method(before,name)==method(after,name),name
start=method(before,'beforeTrade');end=method(after,'beforeTrade')
old='''        if (candidates.isEmpty()||offered.isEmpty()) showAreaLead(event,level,origin,crystalCapable);
        else if (crystalCapable && !offered.contains(CRYSTAL)) showCrystalQuestion(event,level,origin);'''
new='''        if (candidates.isEmpty()) showAreaLead(event,level,origin,VillageWayfinding.CORRUPTION,crystalCapable);
        else if (offered.isEmpty() || offers.size()<=MAX_NATIVE_ROWS && !hasSaleableRoute(level,offers)) {
            // Old paid/locked rows keep their exact stock and may block a
            // different, already-verified novice starter. Never silently treat
            // the old row's target ID as a usable map, nor replace it with a
            // differently priced route. The existing free clue can still guide
            // this player to the genuinely ready alternative.
            showAreaLead(event,level,origin,candidates.get(0).route().target(),crystalCapable);
        } else if (crystalCapable && !offered.contains(CRYSTAL)) showCrystalQuestion(event,level,origin);'''
assert end==expect(expect(start,'showAreaLead(event,level,origin,crystalCapable); return;','showAreaLead(event,level,origin,VillageWayfinding.CORRUPTION,crystalCapable); return;'),old,new)
assert end.index('repairOne(level,origin')<end.index('appendReadyOffers(')<end.index('!hasSaleableRoute(level,offers)')
valid=method(after,'hasSaleableRoute')
assert 'var map=row.getResult();'in valid and 'VillageWayfinding.mapTarget(map)!=null&&WayfindingMerchantCheckout.currentlySaleable(level,map)'in valid
assert all(x not in valid for x in ('isOutOfStock','getCost','newMerchantRow','issueMerchantMap','remove','put','request','set(','save('))
# Exact target stored once through original menu binding/close and normal
# near/identity/death/dimension/logout limits.
old_rec='private record TradeLead(UUID merchant, BlockPos origin, long clicked, long expires, boolean area,'
new_rec='private record TradeLead(UUID merchant, BlockPos origin, long clicked, long expires, @javax.annotation.Nullable ResourceLocation areaTarget,'
assert old_rec in before and new_rec in after
assert method(after,'showCrystalQuestion')==expect(method(before,'showCrystalQuestion'),'rememberLead(event,level,player,origin,false,true);','rememberLead(event,level,player,origin,null,true);')
a=method(before,'showAreaLead')
a=expect(a,'BlockPos origin, boolean crystalQuestion)','BlockPos origin, ResourceLocation target, boolean crystalQuestion)')
a=expect(a,'var notice = VillageWayfinding.areaLead(level, origin, VillageWayfinding.CORRUPTION);','var notice=merchantAreaLead(level,origin,target);')
a=expect(a,'rememberLead(event,level,player,origin,true,crystalQuestion);\n        Wayfinding.follow(player, VillageWayfinding.CORRUPTION);','rememberLead(event,level,player,origin,target,crystalQuestion);\n        Wayfinding.follow(player,target);')
assert method(after,'showAreaLead')==a
a=method(before,'rememberLead')
a=expect(a,'boolean area, boolean crystalQuestion)','@javax.annotation.Nullable ResourceLocation areaTarget, boolean crystalQuestion)')
a=expect(a,'now,now+CLOSE_WINDOW,area,crystalQuestion,-1','now,now+CLOSE_WINDOW,areaTarget,crystalQuestion,-1')
assert method(after,'rememberLead')==a
assert method(after,'tradeOpened')==expect(method(before,'tradeOpened'),'lead.expires(),lead.area(),lead.crystalQuestion(),menu.containerId','lead.expires(),lead.areaTarget(),lead.crystalQuestion(),menu.containerId')
assert method(after,'tradeClosed')==expect(method(before,'tradeClosed'),'if(lead.area())notice=VillageWayfinding.areaLead(level,lead.origin(),VillageWayfinding.CORRUPTION);','if(lead.areaTarget()!=null)notice=merchantAreaLead(level,lead.origin(),lead.areaTarget());')
named=method(after,'merchantAreaLead')
assert 'VillageWayfinding.areaLead(level,origin,target)'in named and 'if(VillageWayfinding.CORRUPTION.equals(target))return notice;'in named
assert 'TranslatableContents content' in named and 'riftstrata.wayfinding.entrance' in named and 'riftstrata.wayfinding.area' in named
assert 'if(route.target().equals(target))'in named and 'Component.translatable(route.shortKey()).append(" · ").append(notice)'in named and '"riftstrata.wayfinding.sign."+route.clue()'in named
# Existing real locale keys only. Recheck the current stage sources even
# though the worktree is sparse and the shared files are deliberately read-only.
vpath='src/main/java/dev/riftstrata/world/wayfinding/VillageWayfinding.java'
cpath='src/main/java/dev/riftstrata/world/wayfinding/WayfindingMerchantCheckout.java'
wpath='src/main/java/dev/riftstrata/world/wayfinding/Wayfinding.java'
v=gitshow(BASE,vpath);checkout=gitshow(BASE,cpath);way=gitshow(BASE,wpath)
for n in (vpath,cpath,wpath):assert gitshow('HEAD',n)==gitshow(BASE,n),n
assert 'public static void follow(ServerPlayer player, ResourceLocation target) { followSite(player,target,null,null); }'in way
follow=way.split('private static void followSite(',1)[1].split('@SubscribeEvent public static void loaded(',1)[0]
assert 'state.following.put('in follow and all(x not in follow for x in ('enqueue(','requestMerchant(','issueMerchantMap(','getChunk('))
assert 'public static boolean currentlySaleable(ServerLevel level,ItemStack out)'in checkout
routes=re.findall(r'route\("([^"]+)",\s*\d+,\s*\d+,\s*"([^"]+)"\);',v)
assert len(routes)==10
for lang in ('zh_cn','en_us'):
 path=f'src/main/resources/assets/riftstrata/lang/{lang}.json'
 assert gitshow('HEAD',path)==gitshow(BASE,path)
 tr=json.loads(gitshow(BASE,path))
 for route,clue in routes:assert tr['riftstrata.wayfinding.short.'+route] and tr['riftstrata.wayfinding.sign.'+clue]
 assert tr['riftstrata.wayfinding.entrance'] and tr['riftstrata.wayfinding.area']
# Finite dispatch cases illustrate the reviewed branch, not native execution.
# 'valid' means the original real checkout can verify its map, independent
# of ordinary sold-out status. An over-limit roster is never scanned.
PURPLE='corruption_ravine';A='expansion_mine';B='lost_village'
def original_due(candidates,offered):return PURPLE if not candidates or not offered else None
def new_due(candidates,offered,rowcount,saleable):
    if not candidates:return PURPLE
    if not offered or rowcount<=64 and not saleable:return candidates[0]
    return None
assert original_due([B],{A}) is None and new_due([B],{A},2,False)==B
assert new_due([B],{A},2,True)is None                # valid old row/restock
assert new_due([B],{A},65,False)is None               # conservative bounded proof
assert new_due([B],set(),2,False)==B                 # no actual mod row
assert new_due([],{A},2,False)==PURPLE                # original no-candidate cue
assert new_due([PURPLE],{A,PURPLE},3,True)is None     # late purple still saleable
assert new_due([B],{A,B},3,True)is None               # actual B row not redundant cue
cases=0
for cand,rows,rc,usable in itertools.product(([],[PURPLE],[B],[B,PURPLE]),(set(),{A},{A,B}), (0,2,64,65),(False,True)):
    got=new_due(cand,rows,rc,usable)
    if not cand:assert got==PURPLE
    elif not rows or rc<=64 and not usable:assert got==cand[0]
    else:assert got is None
    cases+=1
print('PASS exact source: preserved methods',len(PRESERVED),'finite branch cases',cases,'original no-fix and named candidate not run natively')
print('baseline',BASE,'before',hashlib.sha256(before.encode()).hexdigest(),'after',hashlib.sha256(after.encode()).hexdigest())
