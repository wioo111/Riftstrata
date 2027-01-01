package dev.riftstrata.world.longnight;

import dev.riftstrata.Riftstrata;
import dev.riftstrata.world.wayfinding.VillageWayfinding;
import dev.riftstrata.world.wayfinding.Wayfinding;
import dev.riftstrata.world.wayfinding.WayfindingMerchantCheckout;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.util.Mth;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Sole owner of the extra navigation offer. Never replaces the vanilla profession pools. */
@Mod.EventBusSubscriber(modid = Riftstrata.ID)
public final class VillageWaypointTrades {
    private static final String NEXT_FREE_LEAD = "riftstrata:wayfinding_next_area_lead";
    private static final ResourceLocation CRYSTAL = id("crystal_cavern");
    private static final ResourceLocation RING = id("far_rift_ring");
    private static final String OFFER_FLAG = "riftstrata:wayfinding_offer_issued";
    private static final int MAX_QUEUED = 24, WARM_EVERY = 40, REFRESH_DELAY = Wayfinding.MERCHANT_REFRESH_TICKS;
    // Six N1 jobs may each use 121 loaded checks plus 26 placement steps.
    // Retain a refused job long enough to outlast the real shared work budget.
    private static final int WARM_RETRY_WINDOW = 2400;
    private static final int MAX_CLOSE_LEADS = 64, OPEN_WINDOW = 2, CLOSE_WINDOW = 12000;
    private static final int MAX_WATCHES = 12, WATCH_TICKS = 1200, RETRY_INTERVAL = 100;
    private static final int MAX_OPEN_OFFERS = 12, OPEN_OFFER_TICKS = 2400, MAX_NATIVE_ROWS = 64;
    private static final double OPEN_ORIGIN_DRIFT_SQR = 4.0D;
    private static final Map<ServerLevel, WarmQueue> WARM = new WeakHashMap<>();

    // Status history is transient and belongs to the same bounded warm region.
    // Exact origin matching is deliberately stricter than its scheduling region.
    private record Recent(int tier, long until, BlockPos origin, Map<ResourceLocation,String> outcomes, long recoveredEpoch) {}
    private record Recovery(BlockPos origin,int tier,long epoch,List<ResourceLocation> targets,
                            UUID visitor,UUID merchant,long clicked,OpenOffers watch) {}
    private static final class WarmJob {
        final BlockPos origin;
        final Object batchIdentity=new Object();
        @javax.annotation.Nullable UUID claimant;
        @javax.annotation.Nullable OpenOffers claimedWatch;
        final java.util.Set<ResourceLocation> sent = new java.util.HashSet<>();
        final Map<ResourceLocation,String> outcomes = new LinkedHashMap<>();
        int tier;
        long firstQueueFull = -1;
        @javax.annotation.Nullable Recovery deferred;
        @javax.annotation.Nullable Recovery recovery;
        WarmJob(BlockPos origin, int tier) { this.origin = origin.immutable(); this.tier = tier; }
        WarmJob(Recovery recovery) { this(recovery.origin(),recovery.tier());this.recovery=recovery; }
    }
    private static final class PurchaseWatch {
        final BlockPos origin;
        final UUID visitor;
        final long until;
        final long delayedCheck;
        long next;
        int markedRetries;
        boolean placementChecked, awaitingLoadedRetry;
        PurchaseWatch(BlockPos origin, UUID visitor, long now) {
            this.origin = origin.immutable(); this.visitor = visitor;
            this.next = now; this.delayedCheck = now + RETRY_INTERVAL; this.until = now + WATCH_TICKS;
        }
    }
    // A container ID, not a Menu object: do not keep a player or level alive in WARM.
    private record TradeLead(UUID merchant, BlockPos origin, long clicked, long expires, @javax.annotation.Nullable ResourceLocation areaTarget,
                             boolean crystalQuestion, int menuId) {}
    // No Menu, player, villager or level reference. Ordinary native rows contain
    // only payment/result data; identity is retained to detect structural edits.
    // A repaired row is only created before a new native menu opens. Keep
    // exact old/new sell tags and the ready chart, never a live level/player.
    private record ChartRepair(int row,net.minecraft.nbt.CompoundTag oldSell,
                               net.minecraft.nbt.CompoundTag newSell,VillageWayfinding.MerchantChart chart) {}
    private static final class OpenOffers {
        // A question, never a destination, request or proof. Do not retain an inventory.
        @javax.annotation.Nullable java.lang.ref.WeakReference<ItemStack> shownItem;
        @javax.annotation.Nullable ResourceLocation shownTarget;
        @javax.annotation.Nullable UUID shownVisitor;
        long shownEpoch=-1;
        final UUID merchant;
        final BlockPos origin;
        final int tier;
        final long clicked,expires;
        int menuId=-1,reputation,hero=-1;
        @javax.annotation.Nullable java.lang.ref.WeakReference<MerchantMenu> recoveryMenu;
        @javax.annotation.Nullable ChartRepair repaired;
        @javax.annotation.Nullable ResourceLocation reopenTarget;
        long statusSession;
        Component lastStatus;
        boolean repeatInitialStatus;
        boolean originPauseNoticeSent; // legacy peer, at most one hint per original opening
        @javax.annotation.Nullable java.lang.ref.WeakReference<MerchantOffers> openedOffers;
        List<MerchantOffer> prefix=List.of();
        final Map<ResourceLocation,Wayfinding.MerchantForeignPending> foreignPending=new LinkedHashMap<>();
        @javax.annotation.Nullable ResourceLocation handoffTarget;
        @javax.annotation.Nullable Wayfinding.MerchantForeignPending handoffProof;
        @javax.annotation.Nullable Object warmBatch;
        long warmEpoch=-1;
        java.util.Set<ResourceLocation> warmTargets=java.util.Set.of();
        OpenOffers(UUID merchant,BlockPos origin,int tier,long now){
            this.merchant=merchant;this.origin=origin.immutable();this.tier=tier;
            clicked=now;expires=now+OPEN_OFFER_TICKS;
        }
    }
    private static final class WarmQueue {
        final LinkedHashMap<Long, WarmJob> pending = new LinkedHashMap<>();
        final LinkedHashMap<Long, Recent> cooldown = new LinkedHashMap<>();
        final LinkedHashMap<Long, PurchaseWatch> visits = new LinkedHashMap<>();
        final LinkedHashMap<UUID, TradeLead> closeLeads = new LinkedHashMap<>();
        final LinkedHashMap<UUID, OpenOffers> openOffers = new LinkedHashMap<>();
    }
    private VillageWaypointTrades() {}

    @SubscribeEvent
    public static void merchantJoined(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof AbstractVillager merchant
            && merchantTier(merchant) > 0) schedule(level, merchant.blockPosition(), merchantTier(merchant));
    }

    private static int merchantTier(AbstractVillager merchant) {
        if (merchant instanceof WanderingTrader) return 4;
        if (merchant instanceof Villager villager && villager.getVillagerData().getProfession() == VillagerProfession.CARTOGRAPHER)
            return villager.getVillagerData().getLevel();
        return 0;
    }

    private static long regionOf(BlockPos origin) {
        return Wayfinding.merchantRegionKey(origin);
    }

    /** The click's immutable merchant block remains the survey origin for this
     * native menu. Normal villager settling may cross a nearby block face, but
     * never move the origin, broaden the region, or load another chunk. */
    private static boolean merchantOriginStillLocal(ServerLevel level,AbstractVillager merchant,BlockPos origin){
        if(merchant.level()!=level||!merchant.isAlive()||merchant.isBaby())return false;
        var current=merchant.blockPosition();
        return regionOf(current)==regionOf(origin)&&origin.distSqr(current)<=OPEN_ORIGIN_DRIFT_SQR
                &&!level.isOutsideBuildHeight(origin)&&!level.isOutsideBuildHeight(current)
                &&level.getWorldBorder().isWithinBounds(origin)&&level.getWorldBorder().isWithinBounds(current)
                &&level.hasChunkAt(origin)&&level.hasChunkAt(current);
    }


    /** A passive pause for one nearby ledge shell only: never checkout,
     * author a map, redirect work or rebind the immutable opening origin.
     * This is block displacement, not a claim about the actual terrain. */
    private static boolean merchantOriginPauseShell(ServerLevel level,AbstractVillager merchant,BlockPos origin){
        if(merchant.level()!=level||!merchant.isAlive()||merchant.isBaby())return false;
        var current=merchant.blockPosition();
        long dy=(long)current.getY()-origin.getY();
        return Math.abs(dy)<=1&&horizontalDistance(origin,current)<=OPEN_ORIGIN_DRIFT_SQR
                &&regionOf(current)==regionOf(origin)
                &&!level.isOutsideBuildHeight(origin)&&!level.isOutsideBuildHeight(current)
                &&level.getWorldBorder().isWithinBounds(origin)&&level.getWorldBorder().isWithinBounds(current)
                &&level.hasChunkAt(origin)&&level.hasChunkAt(current);
    }

    private static void noteActiveVisit(ServerLevel level, BlockPos origin, net.minecraft.server.level.ServerPlayer visitor) {
        if(VillageWayfinding.merchantChart(level,origin,VillageWayfinding.CORRUPTION).isPresent())return;
        var queue = WARM.computeIfAbsent(level, ignored -> new WarmQueue());
        if (queue.visits.size() < MAX_WATCHES)
            queue.visits.putIfAbsent(regionOf(origin), new PurchaseWatch(origin, visitor.getUUID(), level.getGameTime()));
    }

    // Only an active customer can maintain this short-lived attempt. It shares the normal
    // one-request-per-dimension interval and never loads chunks itself.
    private static boolean retryActiveVisit(ServerLevel level, WarmQueue queue) {
        long now = level.getGameTime();
        var it = queue.visits.entrySet().iterator();
        while (it.hasNext()) {
            var visit = it.next().getValue();
            var visitor = level.getPlayerByUUID(visit.visitor);
            if (now >= visit.until || visitor == null || !level.hasChunkAt(visit.origin)
                || visitor.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(visit.origin)) > 16 * 16) {
                it.remove();
                continue;
            }
            var state = Wayfinding.resolve(level, visit.origin, VillageWayfinding.CORRUPTION);
            if(now<visit.next)continue;
            boolean staleEntrance=state.status()==Wayfinding.Status.ENTRANCE;
            if((staleEntrance||state.status()==Wayfinding.Status.AREA)
                    &&VillageWayfinding.merchantChart(level,visit.origin,VillageWayfinding.CORRUPTION).isPresent()){it.remove();continue;}
            if ("area_recheck".equals(state.evidence())) visit.awaitingLoadedRetry = true;
            boolean marked = visit.awaitingLoadedRetry
                && ("area_recheck".equals(state.evidence()) || "not_requested".equals(state.evidence()));
            // A FULL event may precede writing the first bounded placement hint. One delayed
            // request lets N1 read that already-loaded candidate, without starting another far search.
            boolean race = !visit.placementChecked && now >= visit.delayedCheck && (staleEntrance || state.status() == Wayfinding.Status.AREA
                && "placement_candidate".equals(state.evidence()));
            if ((!marked && !race) || now < visit.next) continue;
            var queued = Wayfinding.requestMerchant(level, visit.origin, VillageWayfinding.CORRUPTION);
            visit.next = now + RETRY_INTERVAL;
            if (marked && "pending".equals(queued.evidence())) {
                visit.awaitingLoadedRetry = false;
                if (++visit.markedRetries >= 2) it.remove();
            } else if (!marked && !"queue_full".equals(queued.evidence())) {
                // The speculative light check must not spend the confirmed FULL-load retry.
                visit.placementChecked = true;
            }
            return true;
        }
        return false;
    }

    private static void schedule(ServerLevel level, BlockPos origin, int merchantTier) {
        if (!level.hasChunkAt(origin)) return;
        int tier = Math.max(2, merchantTier);
        WarmQueue queue = WARM.computeIfAbsent(level, ignored -> new WarmQueue());
        long region = regionOf(origin);
        WarmJob pending = queue.pending.get(region);
        Recent recent = queue.cooldown.get(region);
        if (pending != null) {
            if(pending.recovery==null)pending.tier=Math.max(pending.tier,tier);
            else if(recent==null||recent.until()<=level.getGameTime()||tier>recent.tier()){
                // Ordinary tier work keeps precedence. Preserve only unsubmitted recovery targets.
                var ordinary=new WarmJob(origin,tier);
                var r=pending.recovery;
                var left=r.targets().stream().filter(id->!pending.sent.contains(id)).toList();
                if(!left.isEmpty())ordinary.deferred=new Recovery(r.origin(),r.tier(),r.epoch(),left,r.visitor(),r.merchant(),r.clicked(),r.watch());
                queue.pending.put(region,ordinary);
            }
            return;
        }
        if (queue.pending.size() < MAX_QUEUED
            && (recent == null || recent.until() <= level.getGameTime() || tier > recent.tier()))
            queue.pending.put(region, new WarmJob(origin, tier));
    }

    /** Reserve at most one foreign-origin recovery during an existing regional refresh.
     * Only a genuine player interaction calls this; no passive menu or join event can reserve it. */
    private static void scheduleVisit(ServerLevel level,BlockPos origin,int merchantTier,ServerPlayer visitor,AbstractVillager merchant,OpenOffers watch){
        long region=regionOf(origin),now=level.getGameTime(),epoch=Wayfinding.merchantRecoveryEpoch();
        if(epoch<0){schedule(level,origin,merchantTier);return;}
        var queue=WARM.get(level);
        if(queue!=null){
            var old=queue.pending.get(region);
            if(old!=null&&old.recovery!=null&&!reservationCurrent(level,queue,old.recovery,epoch)){
                queue.pending.remove(region);
            }
            else if(old!=null&&old.deferred!=null&&!reservationCurrent(level,queue,old.deferred,epoch))old.deferred=null;
        }
        schedule(level,origin,merchantTier);
        queue=WARM.get(level);if(queue==null)return;
        var recent=queue.cooldown.get(region);
        if(recent!=null&&recent.until()>now&&recent.recoveredEpoch()==epoch)return;
        var pending=queue.pending.get(region);
        if(pending!=null&&(pending.recovery!=null||pending.deferred!=null))return;
        int tier=Math.max(2,merchantTier);
        var targets=VillageWayfinding.routes().stream().filter(r->r.level()<=tier)
                .map(VillageWayfinding.Route::target)
                .filter(id->Wayfinding.merchantRecoveryNeeded(level,origin,id)).toList();
        if(targets.isEmpty())return;
        var recovery=new Recovery(origin.immutable(),tier,epoch,targets,visitor.getUUID(),merchant.getUUID(),now,watch);
        if(pending!=null){
            pending.deferred=recovery;
        }else if(queue.pending.size()<MAX_QUEUED){
            queueDeferred(level,queue,region,recovery);
        }
    }

    private static boolean reservationCurrent(ServerLevel level,WarmQueue queue,Recovery recovery,long epoch){
        var watch=recovery.watch();
        if(recovery.epoch()!=epoch||queue.openOffers.get(recovery.visitor())!=watch)return false;
        return watch.menuId<0?level.getGameTime()-watch.clicked<=OPEN_WINDOW:recoveryVisitOpen(level,queue,recovery);
    }
    private static boolean recoveryVisitOpen(ServerLevel level,WarmQueue queue,Recovery recovery){
        long now=level.getGameTime();
        if(now<recovery.clicked()||now-recovery.clicked()>=WARM_RETRY_WINDOW)return false;
        var watch=recovery.watch();
        if(queue.openOffers.get(recovery.visitor())!=watch||watch.menuId<0
                ||!watch.merchant.equals(recovery.merchant())||!watch.origin.equals(recovery.origin()))return false;
        return level.getPlayerByUUID(recovery.visitor()) instanceof ServerPlayer visitor
                &&visitor.containerMenu instanceof MerchantMenu menu
                &&watch.recoveryMenu!=null&&watch.recoveryMenu.get()==menu&&menu.containerId==watch.menuId
                &&recovery.origin().equals(currentCheckoutOrigin(level,visitor,menu));
    }
    private static void queueDeferred(ServerLevel level,WarmQueue queue,long region,Recovery recovery){
        if(reservationCurrent(level,queue,recovery,Wayfinding.merchantRecoveryEpoch()))
            queue.pending.put(region,new WarmJob(recovery));
    }
    /** Consume the regional recovery only after this visit actually admitted a new native job. */
    private static void markRecoveryAdmitted(ServerLevel level,WarmQueue queue,long region,WarmJob job){
        var prior=queue.cooldown.get(region);long now=level.getGameTime();
        boolean existing=prior!=null&&prior.until()>now;
        while(!queue.cooldown.containsKey(region)&&queue.cooldown.size()>=4*MAX_QUEUED){
            var expired=queue.cooldown.keySet().iterator();expired.next();expired.remove();
        }
        queue.cooldown.put(region,new Recent(existing?prior.tier():0,existing?prior.until():now+REFRESH_DELAY,
                job.origin,job.outcomes,job.recovery.epoch()));
    }

    @SubscribeEvent
    public static void warm(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)
            || Math.floorMod(level.getGameTime(), WARM_EVERY) != 0) return;
        WarmQueue queue = WARM.get(level);
        if (queue == null) return;
        long leadNow=level.getGameTime();
        queue.closeLeads.entrySet().removeIf(e -> {
            var player=level.getPlayerByUUID(e.getKey()); var lead=e.getValue();
            return player==null || !player.isAlive() || leadNow>lead.expires()
                    || lead.menuId()<0 && leadNow-lead.clicked()>OPEN_WINDOW;
        });
        refreshOpenOffers(level,queue); // one live session only; no new discovery request
        if (retryActiveVisit(level, queue) || queue.pending.isEmpty()) return;
        var take = queue.pending.entrySet().iterator();
        var item = take.next();
        long region = item.getKey();
        WarmJob job = item.getValue();
        take.remove();
        if (!level.hasChunkAt(job.origin)) {
            if(job.deferred!=null)queueDeferred(level,queue,region,job.deferred);
            return;
        }
        if(job.recovery!=null&&(job.recovery.epoch()!=Wayfinding.merchantRecoveryEpoch()||!recoveryVisitOpen(level,queue,job.recovery))){
            return;
        }

        ResourceLocation local = contextual(level, job.origin);
        List<ResourceLocation> remaining = VillageWayfinding.routes().stream().filter(r -> r.level() <= job.tier)
            .map(VillageWayfinding.Route::target).filter(id -> !job.sent.contains(id))
            .filter(id->job.recovery==null||job.recovery.targets().contains(id))
            .sorted(java.util.Comparator.comparingInt(id -> id.equals(VillageWayfinding.CORRUPTION) ? 0
                : id.equals(local) ? 1 : 2)).toList();
        if (!remaining.isEmpty()) {
            ResourceLocation next = remaining.get(0);
            // Transient saturation did not submit this target.
            // Yield to other regions, and do not record the long completed-refresh cooldown.
            // A queued click handoff cannot spend a ticket on a replacement
            // foreign answer or a new active task. Ordinary recovery unchanged.
            if(job.recovery!=null&&next.equals(job.recovery.watch().handoffTarget)
                    &&(!(level.getPlayerByUUID(job.recovery.visitor()) instanceof ServerPlayer handoffPlayer)
                        ||!(handoffPlayer.containerMenu instanceof MerchantMenu handoffMenu)||!idlePayments(handoffMenu)
                        ||job.recovery.watch().handoffProof==null||!Wayfinding.merchantForeignFailure(level,
                        job.origin,next,job.recovery.watch().handoffProof)))return;
            boolean already=job.recovery!=null&&Wayfinding.merchantPending(level,job.origin,next);
            var requestOrigin=warmRequestOrigin(level,queue,job,next);
            var result = requestOrigin.equals(job.origin)
                    ?Wayfinding.requestMerchant(level,job.origin,next,job.recovery==null?-1:job.recovery.epoch())
                    :Wayfinding.requestMerchant(level,requestOrigin,next,-1);
            if(job.recovery!=null&&!already&&"pending".equals(result.evidence())&&Wayfinding.merchantPending(level,job.origin,next))
                markRecoveryAdmitted(level,queue,region,job);
            if ("merchant_recovery_stale".equals(result.evidence()))return;
            if ("queue_full".equals(result.evidence())||"merchant_origin_wait".equals(result.evidence())) {
                long now = level.getGameTime();
                if (job.firstQueueFull < 0) job.firstQueueFull = now;
                if (now - job.firstQueueFull < WARM_RETRY_WINDOW) queue.pending.put(region, job);
                else if(job.deferred!=null)queueDeferred(level,queue,region,job.deferred);
                return;
            }

            // The batch's history belongs to its old origin. A redirected
            // target keeps only the native cache proof at the actual new origin.
            if(requestOrigin.equals(job.origin))rememberOutcome(level,job.origin,job.outcomes,next,result);
            else job.outcomes.remove(next);
            job.sent.add(next);
            if (remaining.size() > 1) { queue.pending.put(region, job); return; }
        }
        // A recovery that reused an answer or coalesced an existing job did not spend a ticket.
        if(job.recovery!=null)return;
        while (!queue.cooldown.containsKey(region)&&queue.cooldown.size() >= 4 * MAX_QUEUED) {
            var expired = queue.cooldown.keySet().iterator();
            expired.next(); expired.remove();
        }
        var prior=queue.cooldown.get(region);
        long now=level.getGameTime();
        boolean existing=prior!=null&&prior.until()>now;
        long recoveredEpoch=existing?prior.recoveredEpoch():-1;
        queue.cooldown.put(region,new Recent(job.tier,now+REFRESH_DELAY,job.origin,job.outcomes,recoveredEpoch));
        if(job.deferred!=null)queueDeferred(level,queue,region,job.deferred);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeTrade(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || event.getEntity().isSpectator()
            || !(event.getLevel() instanceof ServerLevel level) || !(event.getTarget() instanceof AbstractVillager merchant)
            || !merchant.isAlive() || merchant.getTradingPlayer() != null || merchant.isBaby()) return;
        // Skip interaction modes vanilla would not use to open a trade.
        if (event.getEntity().getItemInHand(event.getHand()).is(Items.VILLAGER_SPAWN_EGG)
            || merchant instanceof Villager villager && villager.isSleeping()) return;
        int tier = merchantTier(merchant);
        if (tier <= 0) return;
        BlockPos origin = merchant.blockPosition();
        if (!level.hasChunkAt(origin)) return;
        // Sneak + empty hand asks an experienced cartographer for the free crystal clue.
        // A normal interaction keeps the exact vanilla trade path and usual corruption lead.
        if (tier >= 3 && merchant instanceof Villager
                && event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player
                && !(player instanceof net.minecraftforge.common.util.FakePlayer)
                && player.isShiftKeyDown() && player.getMainHandItem().isEmpty()) {
            clearLead(level,player.getUUID());
            player.displayClientMessage(VillageWayfinding.areaLead(level,origin,CRYSTAL),true);
            Wayfinding.follow(player,CRYSTAL);
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
            return;
        }
        // The first credible corruption chart is available to a novice; all other routes retain their level.
        boolean crystalCapable = tier >= 3 && merchant instanceof Villager;
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer customer)
            noteActiveVisit(level, origin, customer);

        OpenOffers freshWatch=null;
        if(event.getEntity() instanceof ServerPlayer visitor
                && !(visitor instanceof net.minecraftforge.common.util.FakePlayer))
            freshWatch=rememberOpenOffers(level,visitor,merchant,origin,tier);
        if(freshWatch!=null&&event.getEntity() instanceof ServerPlayer visitor)
            scheduleVisit(level,origin,tier,visitor,merchant,freshWatch);
        else schedule(level,origin,tier);
        var candidates=readyCharts(level,merchant,origin,tier,event.getEntity() instanceof ServerPlayer sp?sp:null);
        if (candidates.isEmpty() && !merchant.getPersistentData().getBoolean(OFFER_FLAG)) {
            showAreaLead(event,level,origin,VillageWayfinding.CORRUPTION,crystalCapable); return;
        }

        var offers = merchant.getOffers();
        // Unproven rows are denied by checkout, never discarded and recreated at
        // full stock. Repair only our result, keeping the vanilla offer economy.
        // Never replace an existing row in a live MerchantMenu. This pre-open
        // interaction is only eligible while the merchant has no trading player.
        // Without a bounded real shopper watch, leave an old row intact.
        if(freshWatch!=null&&plainRows(offers))
            freshWatch.repaired=repairOne(level,origin,tier,offers,candidates,0,offers.size());
        var offered=offeredTargets(offers);
        appendReadyOffers(level,merchant,origin,tier,offers,offered,candidates,null);
        if (candidates.isEmpty()) showAreaLead(event,level,origin,unavailableRoute(level,offers,tier),crystalCapable);
        else if (offered.isEmpty() || offers.size()<=MAX_NATIVE_ROWS && !hasAvailableRoute(level,offers)) {
            // Old paid/locked rows keep their exact stock and may block a
            // different, already-verified novice starter. Never silently treat
            // the old row's target ID as a usable map, nor replace it with a
            // differently priced route. The existing free clue can still guide
            // this player to the genuinely ready alternative.
            showAreaLead(event,level,origin,continuationTarget(level,offers,tier,candidates),crystalCapable);
        } else if (crystalCapable && !offered.contains(CRYSTAL)) showCrystalQuestion(event,level,origin);
        // Legacy peer fallback: same ordinary native actionbar, no new packet.
        // The negotiated current peer gets the explicit menu caption below.
        if(freshWatch!=null&&freshWatch.repaired!=null&&event.getEntity() instanceof ServerPlayer visitor
                && !MerchantRouteStatusNetwork.present(visitor))
            visitor.displayClientMessage(refreshedNotice(freshWatch.repaired),true);
    }

    private static List<VillageWayfinding.MerchantChart> readyCharts(ServerLevel level,AbstractVillager merchant,BlockPos origin,int tier,@javax.annotation.Nullable ServerPlayer visitor){
        ResourceLocation preferred = contextual(level, origin);
        boolean ringTier=merchant instanceof Villager && tier>=4;
        var charts = VillageWayfinding.routes().stream().filter(r -> r.level() <= tier)
            .sorted(java.util.Comparator
                .comparingInt((VillageWayfinding.Route route) ->
                    ringTier && RING.equals(route.target()) ? -1 : priority(route.target(), preferred)))
            .map(route -> VillageWayfinding.merchantChart(level, origin, route.target()))
            .flatMap(java.util.Optional::stream).toList();
        // Novices otherwise have only the purple route. The existing warm queue
        // already surveys tier-two routes; let a genuine one serve as a starter
        // if purple is not saleable yet, without inventing a target.
        if (tier != 1 || !(merchant instanceof Villager) || !charts.isEmpty()) return visitor==null?charts:VillageWayfinding.preferUnclaimed(visitor,origin,charts);
        var novice=VillageWayfinding.routes().stream().filter(r -> r.level() == 2)
            .map(route -> VillageWayfinding.merchantChart(level, origin, route.target()))
            .flatMap(java.util.Optional::stream)
            .sorted(java.util.Comparator
                .comparingDouble((VillageWayfinding.MerchantChart c) -> horizontalDistance(origin,c.anchor()))
                .thenComparing(c -> c.route().target().toString()))
            .toList();
        return (visitor==null?novice:VillageWayfinding.preferUnclaimed(visitor,origin,novice)).stream().limit(1).toList();
    }

    private static java.util.Set<ResourceLocation> offeredTargets(MerchantOffers offers){
        var offered=new java.util.HashSet<ResourceLocation>();
        for(MerchantOffer offer:offers){
            var found=VillageWayfinding.mapTarget(offer.getResult());
            if(found!=null)offered.add(found);
        }
        return offered;
    }

    /** Only called for a bounded roster. A genuinely stocked and verified row
     * can be purchased now; exhausted rows retain their original restock policy. */
    private static boolean hasAvailableRoute(ServerLevel level,MerchantOffers offers){
        for(var row:offers){
            var map=row.getResult();
            if(VillageWayfinding.mapTarget(map)!=null&&!row.isOutOfStock()&&WayfindingMerchantCheckout.currentlySaleable(level,map))return true;
        }
        return false;
    }

    private static double horizontalDistance(BlockPos a, BlockPos b){
        double dx=(double)a.getX()-b.getX(),dz=(double)a.getZ()-b.getZ();
        return dx*dx+dz*dz;
    }

    private static boolean roomForLateMap(AbstractVillager merchant,int tier,java.util.Set<ResourceLocation> offered){
        // A novice starter must not permanently displace the purple route.
        if(merchant instanceof Villager && tier==1)
            return offered.isEmpty() || offered.size()==1&&!offered.contains(VillageWayfinding.CORRUPTION);
        return offered.size() < (merchant instanceof Villager ? Math.min(3,tier)+(tier>=4?1:0) : 1);
    }

    private static void appendReadyOffers(ServerLevel level,AbstractVillager merchant,BlockPos origin,int tier,MerchantOffers offers,
            java.util.Set<ResourceLocation> offered,List<VillageWayfinding.MerchantChart> candidates,
            @javax.annotation.Nullable OpenOffers session){
        boolean ringTier=merchant instanceof Villager && tier>=4;
        int baseSlots=merchant instanceof Villager ? Math.min(3,tier) : 1;
        for(var chart:candidates){
            if(session!=null&&offers.size()>=MAX_NATIVE_ROWS)break;
            if(offered.contains(chart.route().target()))continue;
            int slots=baseSlots+(ringTier&&(offered.contains(RING)||RING.equals(chart.route().target()))?1:0);
            boolean latePurple = merchant instanceof Villager && tier==1 && offered.size()==1
                && !offered.contains(VillageWayfinding.CORRUPTION)
                && VillageWayfinding.CORRUPTION.equals(chart.route().target());
            if(offered.size()>=slots&&!latePurple)continue;
            VillageWayfinding.newMerchantRow(level,chart,merchant instanceof WanderingTrader).ifPresent(offer->{
                // Native Villager.updateSpecialPrices runs before the screen opens.
                // A late row receives exactly the original session's calculation;
                // never rerun it over existing offers or reset a live discount.
                if(session!=null && merchant instanceof Villager){
                    if(session.reputation!=0)offer.addToSpecialPriceDiff(-Mth.floor(session.reputation*offer.getPriceMultiplier()));
                    if(session.hero>=0){
                        double fraction=.3D+.0625D*session.hero;
                        int discount=(int)Math.floor(fraction*offer.getBaseCostA().getCount());
                        offer.addToSpecialPriceDiff(-Math.max(discount,1));
                    }
                }
                offers.add(offer);
                offered.add(chart.route().target());
                merchant.getPersistentData().putBoolean(OFFER_FLAG,true);
            });
        }
    }

    private static @javax.annotation.Nullable OpenOffers rememberOpenOffers(ServerLevel level,ServerPlayer player,AbstractVillager merchant,BlockPos origin,int tier){
        var queue=WARM.computeIfAbsent(level,ignored->new WarmQueue());
        if(queue.openOffers.size()>=MAX_OPEN_OFFERS&&!queue.openOffers.containsKey(player.getUUID()))return null;
        var watch=new OpenOffers(merchant.getUUID(),origin,tier,level.getGameTime());
        // Capture only jobs that already belong to a different origin at this click.
        // Later menu refreshes never add targets to this snapshot.
        for(var route:VillageWayfinding.routes()){
            if(route.level()>Math.max(2,tier))continue;
            var observed=Wayfinding.merchantForeignPending(level,origin,route.target());
            if(observed!=null)watch.foreignPending.put(route.target(),observed);
        }
        // Only an already queued ordinary batch, and only its unsent targets.
        // No native work is reserved or moved until the actual menu opens.
        var pending=queue.pending.get(regionOf(origin));long epoch=Wayfinding.merchantRecoveryEpoch();
        if(epoch>=0&&pending!=null&&pending.recovery==null&&pending.claimant==null&&!pending.origin.equals(origin)){
            var targets=VillageWayfinding.routes().stream().filter(r->r.level()<=Math.min(pending.tier,Math.max(2,tier)))
                    .map(VillageWayfinding.Route::target).filter(id->!pending.sent.contains(id))
                    .filter(id->Wayfinding.merchantUnrequested(level,origin,id)).collect(java.util.stream.Collectors.toUnmodifiableSet());
            if(!targets.isEmpty()){
                watch.warmBatch=pending.batchIdentity;watch.warmEpoch=epoch;watch.warmTargets=targets;
            }
        }
        if(epoch>=0&&merchant instanceof Villager&&!player.isShiftKeyDown()
                &&level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)){
            var held=player.getMainHandItem();
            var target=VillageWayfinding.fieldTarget(held);
            if(target!=null&&MerchantRouteStatusNetwork.present(player)){
                watch.shownItem=new java.lang.ref.WeakReference<>(held);
                watch.shownTarget=target;watch.shownVisitor=player.getUUID();watch.shownEpoch=epoch;
            }
        }
        var previous=queue.openOffers.put(player.getUUID(),watch);
        if(previous!=null)forgetShown(previous);
        return watch;
    }

    private static void forgetShown(OpenOffers watch){
        watch.shownItem=null;watch.shownTarget=null;watch.shownVisitor=null;watch.shownEpoch=-1;
    }

    private static void clearOpenOffers(ServerLevel level,UUID visitor){
        var queue=WARM.get(level);if(queue==null)return;
        var removed=queue.openOffers.remove(visitor);
        if(removed!=null)forgetShown(removed);
    }

    private static boolean plainRows(MerchantOffers offers){
        return !offers.isEmpty()&&offers.size()<MAX_NATIVE_ROWS&&offers.stream().allMatch(o->o.getClass()==MerchantOffer.class);
    }

    private static boolean hasRouteRow(MerchantOffers rows){
        for(var row:rows)if(VillageWayfinding.mapTarget(row.getResult())!=null)return true;
        return false;
    }

    /** A previously issued novice starter remains a valid recovery subject when
     * the purple chart later becomes ready. This reads only the existing proof;
     * it neither expands the new-offer roster nor requests another survey. */
    private static java.util.Optional<VillageWayfinding.MerchantChart> recoveryChart(ServerLevel level,
            BlockPos origin,int tier,ResourceLocation target,List<VillageWayfinding.MerchantChart> ready){
        var existing=ready.stream().filter(c->c.route().target().equals(target)).findFirst();
        if(existing.isPresent())return existing;
        var route=VillageWayfinding.routeFor(target);
        return tier==1&&route!=null&&route.level()==2
                ?VillageWayfinding.merchantChart(level,origin,target):java.util.Optional.empty();
    }

    /** Without a saleable chart, prefer the actual retained route over a
     * different default destination. A malformed or unrelated row is ignored. */
    private static ResourceLocation unavailableRoute(ServerLevel level,MerchantOffers offers,int tier){
        if(offers.size()<=MAX_NATIVE_ROWS)for(var row:offers){
            var target=VillageWayfinding.mapTarget(row.getResult());
            var route=VillageWayfinding.routeFor(target);
            if(route!=null&&route.level()<=Math.max(2,tier)
                    &&!WayfindingMerchantCheckout.currentlySaleable(level,row.getResult()))return target;
        }
        return VillageWayfinding.CORRUPTION;
    }

    private static ResourceLocation continuationTarget(ServerLevel level,MerchantOffers offers,int tier,
            List<VillageWayfinding.MerchantChart> ready){
        if(ready.isEmpty())return unavailableRoute(level,offers,tier);
        if(offers.size()<=MAX_NATIVE_ROWS){
            var stock=routeStock(level,offers);
            for(var chart:ready)if(!stock.exhausted().contains(chart.route().target())&&currentChart(level,chart))
                return chart.route().target();
        }
        // Still a free physical clue for a proven but exhausted destination.
        return ready.get(0).route().target();
    }

    /** Replace at most one exact slot, under the same target and proof policy.
     * Preserve native uses, maxUses, reputation, demand, prices, XP, and both
     * payment stacks including custom NBT. Never edit the player's held maps. */
    private static @javax.annotation.Nullable ChartRepair repairOne(ServerLevel level,BlockPos origin,int tier,MerchantOffers rows,
            List<VillageWayfinding.MerchantChart> ready,int first,int count){
        if(rows.isEmpty())return null;
        var checked=new java.util.HashSet<ResourceLocation>();
        for(int i=0;i<Math.min(rows.size(),count);i++){
            int n=Math.floorMod(first+i,rows.size());
            var old=rows.get(n);
            var oldMap=old.getResult();
            var target=VillageWayfinding.mapTarget(oldMap);
            if(target==null||old.getClass()!=MerchantOffer.class||WayfindingMerchantCheckout.currentlySaleable(level,oldMap))continue;
            if(!checked.add(target))continue;
            var candidate=recoveryChart(level,origin,tier,target,ready);
            if(candidate.isEmpty())continue;
            var replacement=VillageWayfinding.issueMerchantMap(level,candidate.get());
            if(replacement.isEmpty())continue;
            var tag=old.createTag();
            var oldSell=oldMap.save(new net.minecraft.nbt.CompoundTag());
            var newSell=replacement.get().save(new net.minecraft.nbt.CompoundTag());
            tag.put("sell",newSell.copy());
            rows.set(n,new MerchantOffer(tag));
            return new ChartRepair(n,oldSell,newSell,candidate.get());
        }
        return null;
    }

    private static boolean unchangedPrefix(MerchantOffers offers,List<MerchantOffer> prefix){
        if(offers.size()!=prefix.size())return false;
        for(int i=0;i<prefix.size();i++)if(offers.get(i)!=prefix.get(i))return false;
        return true;
    }

    private static void openOfferSession(ServerPlayer player,ServerLevel level,WarmQueue queue,
            net.minecraft.world.inventory.AbstractContainerMenu container){
        var watch=queue.openOffers.get(player.getUUID());
        if(watch==null)return;
        if(watch.menuId>=0||level.getGameTime()-watch.clicked>OPEN_WINDOW
                ||!(container instanceof MerchantMenu menu)||player.containerMenu!=menu
                ||!(level.getEntity(watch.merchant) instanceof AbstractVillager merchant)
                ||!merchant.isAlive()||merchant.getTradingPlayer()!=player||!menu.stillValid(player)
                ||merchantTier(merchant)!=watch.tier||!merchant.blockPosition().equals(watch.origin)
                ||menu.getOffers()!=merchant.getOffers()||!plainRows(merchant.getOffers())
                ||!roomForLateMap(merchant,watch.tier,offeredTargets(merchant.getOffers()))&&!hasRouteRow(merchant.getOffers())){
            clearOpenOffers(level,player.getUUID());return;
        }
        watch.menuId=menu.containerId;
        watch.recoveryMenu=new java.lang.ref.WeakReference<>(menu);
        var openedOffers=merchant.getOffers();
        watch.prefix=List.copyOf(openedOffers);
        watch.openedOffers=new java.lang.ref.WeakReference<>(openedOffers);
        claimWarmBatch(level,queue,player,menu,watch);
        if(merchant instanceof Villager villager){
            watch.reputation=villager.getPlayerReputation(player);
            var hero=player.getEffect(MobEffects.HERO_OF_THE_VILLAGE);
            if(hero!=null)watch.hero=hero.getAmplifier();
        }
        if(MerchantRouteStatusNetwork.present(player)){
            watch.statusSession=MerchantRouteStatusNetwork.nextSession();
            updateRouteStatus(level,queue,player,merchant,watch,null);
            watch.repeatInitialStatus=true; // one bounded refresh after native OpenScreen/Offers
        }
    }

    /** The first actual valid idle native menu claims an existing batch, not a
     * recovery ticket. Never replace a prior claimant, even if it later leaves. */
    private static void claimWarmBatch(ServerLevel level,WarmQueue queue,ServerPlayer player,MerchantMenu menu,OpenOffers watch){
        if(watch.warmBatch==null||watch.warmEpoch!=Wayfinding.merchantRecoveryEpoch()||!idlePayments(menu)
                ||!watch.origin.equals(currentCheckoutOrigin(level,player,menu)))return;
        var job=queue.pending.get(regionOf(watch.origin));
        if(job==null||job.recovery!=null||job.claimant!=null||job.batchIdentity!=watch.warmBatch
                ||job.origin.equals(watch.origin))return;
        if(watch.warmTargets.stream().noneMatch(id->!job.sent.contains(id)&&Wayfinding.merchantUnrequested(level,watch.origin,id)))return;
        job.claimant=player.getUUID();job.claimedWatch=watch;
    }

    /** Reuse exactly the old selected target slot; a stale claimant falls back
     * to the existing ordinary origin. No native request is made here. */
    private static BlockPos warmRequestOrigin(ServerLevel level,WarmQueue queue,WarmJob job,ResourceLocation next){
        var watch=job.claimedWatch;
        if(job.recovery!=null||watch==null||job.claimant==null||watch.warmBatch!=job.batchIdentity
                ||watch.warmEpoch!=Wayfinding.merchantRecoveryEpoch()||!watch.warmTargets.contains(next)||job.sent.contains(next)
                ||queue.openOffers.get(job.claimant)!=watch||regionOf(watch.origin)!=regionOf(job.origin)
                ||!(level.getPlayerByUUID(job.claimant) instanceof ServerPlayer player)
                ||!(player.containerMenu instanceof MerchantMenu menu)||!idlePayments(menu)
                ||!watch.origin.equals(currentCheckoutOrigin(level,player,menu))
                ||!Wayfinding.merchantUnrequested(level,watch.origin,next))return job.origin;
        return watch.origin;
    }

    /** Read-only frozen opening origin for an explicitly denied native checkout.
     * A small same-region merchant movement does not change that origin; all
     * native menu, trader, row and reach checks still apply. */
    public static @javax.annotation.Nullable BlockPos currentCheckoutOrigin(ServerLevel level,ServerPlayer player,MerchantMenu menu){
        if(!level.getServer().isSameThread()||player.serverLevel()!=level||player.containerMenu!=menu||!player.isAlive()||player.isSpectator()
                ||player instanceof net.minecraftforge.common.util.FakePlayer
                ||player.connection==null||!player.connection.isAcceptingMessages())return null;
        var queue=WARM.get(level);if(queue==null)return null;
        var watch=queue.openOffers.get(player.getUUID());
        if(watch==null||watch.menuId<0||menu.containerId!=watch.menuId
                ||watch.recoveryMenu==null||watch.recoveryMenu.get()!=menu||level.getGameTime()>=watch.expires
                ||!(level.getEntity(watch.merchant) instanceof AbstractVillager merchant)||!merchant.isAlive()||merchant.isBaby()
                ||merchant.getTradingPlayer()!=player||!menu.stillValid(player)||merchantTier(merchant)!=watch.tier
                ||!merchantOriginStillLocal(level,merchant,watch.origin)
                ||player.distanceToSqr(merchant)>64||menu.getOffers()!=merchant.getOffers())return null;
        var offers=merchant.getOffers();
        if(!plainRows(offers)||!unchangedPrefix(offers,watch.prefix))return null;
        return watch.origin;
    }

    private static boolean idlePayments(MerchantMenu menu){
        return menu.getCarried().isEmpty() && menu.getFutureTraderXp()==0
            &&menu.getSlot(0).getItem().isEmpty()&&menu.getSlot(1).getItem().isEmpty()&&menu.getSlot(2).getItem().isEmpty();
    }

    private static void refreshOpenOffers(ServerLevel level,WarmQueue queue){
        if(queue.openOffers.isEmpty())return;
        var first=queue.openOffers.entrySet().iterator();
        var row=first.next();UUID visitor=row.getKey();OpenOffers watch=row.getValue();first.remove();
        long now=level.getGameTime();
        if(!(level.getPlayerByUUID(visitor) instanceof ServerPlayer player)
                ||!player.isAlive()||player.isSpectator()
                ||player instanceof net.minecraftforge.common.util.FakePlayer
                ||player.connection==null||!player.connection.isAcceptingMessages())return;
        if(now>=watch.expires){clearRouteStatus(player,watch);return;}
        if(watch.menuId<0){if(now-watch.clicked<=OPEN_WINDOW)queue.openOffers.put(visitor,watch);return;}
        if(!(player.containerMenu instanceof MerchantMenu menu)||menu.containerId!=watch.menuId
                ||watch.recoveryMenu==null||watch.recoveryMenu.get()!=menu
                ||!(level.getEntity(watch.merchant) instanceof AbstractVillager merchant)||!merchant.isAlive()||merchant.isBaby()
                ||merchant.getTradingPlayer()!=player||!menu.stillValid(player)||merchantTier(merchant)!=watch.tier
                ||player.distanceToSqr(merchant)>64){clearRouteStatus(player,watch);return;}
        if(!merchantOriginStillLocal(level,merchant,watch.origin)){
            // No economic operation outside the original radius. A still
            // valid idle menu may retain only its bounded passive status;
            // do not evaluate ready charts or hand off any recovery.
            // The original opened list is weakly retained for passive checks.
            // Do not call a live getOffers() outside the original radius:
            // vanilla can lazily create a list. Current authority is rechecked
            // by the original strict branch if the merchant returns.
            var saved=watch.openedOffers==null?null:watch.openedOffers.get();
            if(!idlePayments(menu)||saved==null||!plainRows(saved)||!unchangedPrefix(saved,watch.prefix)
                    ||saved.size()>=MAX_NATIVE_ROWS
                    ||!roomForLateMap(merchant,watch.tier,offeredTargets(saved))&&!hasRouteRow(saved)){
                clearRouteStatus(player,watch);return;
            }
            boolean terminal=!merchantOriginPauseShell(level,merchant,watch.origin);
            if(terminal){
                // A terminal notice is not another pause. Stay within the
                // same live, loaded menu, trader and original world boundary.
                var current=merchant.blockPosition();
                if(merchant.level()!=level||level.isOutsideBuildHeight(watch.origin)
                        ||level.isOutsideBuildHeight(current)||!level.getWorldBorder().isWithinBounds(watch.origin)
                        ||!level.getWorldBorder().isWithinBounds(current)||!level.hasChunkAt(watch.origin)
                        ||!level.hasChunkAt(current)){
                    clearRouteStatus(player,watch);return;
                }
            }
            var notice=menuStatus("origin_moved");
            if(watch.statusSession!=0&&MerchantRouteStatusNetwork.present(player)){
                if(terminal||!notice.equals(watch.lastStatus)){
                    MerchantRouteStatusNetwork.send(player,watch.menuId,watch.statusSession,notice);
                    watch.lastStatus=notice;watch.repeatInitialStatus=false;
                }
            }else if(terminal||!watch.originPauseNoticeSent){
                // Chat survives the native trade screen for a legacy peer.
                player.displayClientMessage(notice,!terminal);watch.originPauseNoticeSent=true;
            }
            if(terminal){
                // No null packet after the final caption: the client clears it
                // on closing/opening that screen. This watch was already removed.
                var prior=queue.closeLeads.get(visitor);
                if(prior!=null&&prior.menuId()==watch.menuId)clearLead(level,visitor);
                watch.recoveryMenu=null;
                forgetShown(watch);
                watch.lastStatus=null;
                return;
            }
            // Same watch, same queue capacity/expiry. If the merchant returns
            // within the original radius the ordinary refresh may resume.
            queue.openOffers.put(visitor,watch);
            return;
        }
        if(menu.getOffers()!=merchant.getOffers()){clearRouteStatus(player,watch);return;}
        var offers=merchant.getOffers();
        // Structural changes by leveling or another mod require ordinary reopen.
        // Same-object native uses/demand/price changes are left intact and sent.
        if(!plainRows(offers)||!unchangedPrefix(offers,watch.prefix)){clearRouteStatus(player,watch);return;}
        if(watch.openedOffers==null||watch.openedOffers.get()!=offers)watch.openedOffers=new java.lang.ref.WeakReference<>(offers);
        var offered=offeredTargets(offers);
        List<VillageWayfinding.MerchantChart> ready=null;
        if(idlePayments(menu)){
            int size=offers.size();
            ready=readyCharts(level,merchant,watch.origin,watch.tier,player);
            // Never replace even an unpaid selected row in this native menu.
            // Same-route repairs wait for a new ordinary opening. Idle new
            // rows may still append behind the exact existing row identities.
            if(roomForLateMap(merchant,watch.tier,offered))
                appendReadyOffers(level,merchant,watch.origin,watch.tier,offers,offered,ready,watch);
            if(offers.size()>size){
                watch.prefix=List.copyOf(offers);
                // Snapshot the list (native packet holds its argument by reference).
                player.sendMerchantOffers(menu.containerId,new MerchantOffers(offers.createTag()),
                    merchant instanceof Villager?watch.tier:1,merchant.getVillagerXp(),
                    merchant.showProgressBar(),merchant.canRestock());
            }
        }
        updateRouteStatus(level,queue,player,merchant,watch,ready);
        if(offers.size()<MAX_NATIVE_ROWS&&(roomForLateMap(merchant,watch.tier,offered)||hasRouteRow(offers))){
            queue.openOffers.put(visitor,watch);
            if(ready!=null)handoffForeignPending(level,queue,player,menu,merchant,watch,ready);
        }
        else clearRouteStatus(player,watch);
    }

    /** Complete a reservation deferred by an actual foreign active job at click.
     * One exact target, one existing regional ticket, no ordinary schedule call. */
    private static void handoffForeignPending(ServerLevel level,WarmQueue queue,ServerPlayer player,
            MerchantMenu menu,AbstractVillager merchant,OpenOffers watch,List<VillageWayfinding.MerchantChart> ready){
        if(watch.foreignPending.isEmpty()||!idlePayments(menu)||queue.openOffers.get(player.getUUID())!=watch
                ||!watch.origin.equals(currentCheckoutOrigin(level,player,menu)))return;
        long now=level.getGameTime(),epoch=Wayfinding.merchantRecoveryEpoch(),region=regionOf(watch.origin);
        if(epoch<0||now-watch.clicked>=WARM_RETRY_WINDOW||now<watch.clicked){watch.foreignPending.clear();return;}
        watch.foreignPending.entrySet().removeIf(e->e.getValue().epoch()!=epoch);
        var recent=queue.cooldown.get(region);
        if(recent!=null&&recent.until()>now&&recent.recoveredEpoch()==epoch){watch.foreignPending.clear();return;}
        var pending=queue.pending.get(region);
        if(pending!=null&&(pending.recovery!=null||pending.deferred!=null))return;
        if(pending==null&&queue.pending.size()>=MAX_QUEUED)return;
        for(var e:watch.foreignPending.entrySet()){
            var target=e.getKey();
            if(ready.stream().anyMatch(c->c.route().target().equals(target)))continue;
            if(!Wayfinding.merchantForeignFailure(level,watch.origin,target,e.getValue()))continue;
            var recovery=new Recovery(watch.origin,Math.max(2,watch.tier),epoch,List.of(target),
                    player.getUUID(),merchant.getUUID(),watch.clicked,watch);
            if(!reservationCurrent(level,queue,recovery,epoch))return;
            if(pending!=null)pending.deferred=recovery;
            else queueDeferred(level,queue,region,recovery);
            watch.handoffTarget=target;
            watch.handoffProof=e.getValue();
            // Never rearm this menu, even if queued work is later refused.
            // Existing markRecoveryAdmitted alone consumes the regional ticket.
            watch.foreignPending.clear();
            return;
        }
    }

    private static final String MENU_STATUS="riftstrata.wayfinding.menu.";
    private static Component menuStatus(String state,Object... args){
        return switch(state){
            case "survey_only" -> Component.translatableWithFallback(MENU_STATUS+state,"%1$s survey chart. Entrance unverified · %2$s.",args);
            case "reopen_required" -> Component.translatableWithFallback(MENU_STATUS+state,"Old %s chart invalid. Close and reopen to review any new chart.",args);
            case "origin_moved" -> Component.translatableWithFallback(MENU_STATUS+state,"The cartographer moved. Reopen trades to check again.",args);
            case "reopen_closed" -> Component.translatableWithFallback(MENU_STATUS+state,"Old %s chart needs checking. Reopen trades to review any new chart.",args);
            case "refreshed" -> Component.translatableWithFallback(MENU_STATUS+state,"Updated %s chart. Check its marker again.",args);
            case "continue_local" -> Component.translatableWithFallback(MENU_STATUS+state,"No trail? Ask in another village.",args);
            case "novice_chart" -> Component.translatableWithFallback(MENU_STATUS+state,"%1$s available · %2$s. Trade up to Apprentice to ask about other routes.",args);
            case "shown_chart" -> Component.translatableWithFallback(MENU_STATUS+state,"%1$s available · %2$s.",args);
            case "shown_rank" -> Component.translatableWithFallback(MENU_STATUS+state,"No %1$s here. Ask at %2$s rank or sneak-use your clue in open air.",args);
            case "shown_unlisted" -> Component.translatableWithFallback(MENU_STATUS+state,"No %1$s for sale. %2$s",args);
            case "mine_board" -> Component.translatableWithFallback(MENU_STATUS+state,"Read the Lost Village sign empty-handed.",args);
            default -> Component.translatable(MENU_STATUS+state,args);
        };
    }
    private static boolean terminalEvidence(Wayfinding.Result r){
        return r.status()==Wayfinding.Status.UNAVAILABLE
            && ("no_evidence_in_range".equals(r.evidence())||"survey_interrupted".equals(r.evidence()));
    }
    private static void rememberOutcome(ServerLevel level,BlockPos origin,Map<ResourceLocation,String> outcomes,ResourceLocation target,Wayfinding.Result r){
        // Only an actual observed terminal result is remembered. Pending, an
        // expired/unknown cache, and queue saturation are never a failed search.
        if(terminalEvidence(r)&&r.evidence().equals(Wayfinding.merchantTerminalEvidence(level,origin,target,false)))outcomes.put(target,r.evidence());
        else outcomes.remove(target);
    }
    private static Component physicalClue(VillageWayfinding.Route route){
        return Component.translatable("riftstrata.wayfinding.sign."+route.clue());
    }
    private static Component terminalStatus(VillageWayfinding.Route route,String evidence){
        return menuStatus("survey_interrupted".equals(evidence)?"interrupted":"not_found",
            Component.translatable(route.shortKey()),physicalClue(route)).copy().append(" · ").append(menuStatus("continue_local"));
    }

    // The same genuine proof used by the original offer path; passive only.
    private static boolean currentChart(ServerLevel level,VillageWayfinding.MerchantChart chart){
        var target=chart.route().target();
        return chart.surveyRoot()==null?Wayfinding.saleEntrance(level,target,chart.anchor()):
            Wayfinding.saleAnchor(level,target,chart.surveyRoot(),chart.anchor());
    }
    private record RouteStock(java.util.Set<ResourceLocation> stale,java.util.Set<ResourceLocation> exhausted,
                              boolean entrance, @javax.annotation.Nullable VillageWayfinding.Route survey) {
        boolean available(){return entrance||survey!=null;}
    }
    private static RouteStock routeStock(ServerLevel level,MerchantOffers offers){
        return routeStock(level,offers,null,null);
    }
    private static RouteStock routeStock(ServerLevel level,MerchantOffers offers,
            @javax.annotation.Nullable ResourceLocation focus,
            @javax.annotation.Nullable java.util.EnumSet<Wayfinding.Status> exact){
        var stale=new java.util.HashSet<ResourceLocation>();
        var valid=new java.util.HashSet<ResourceLocation>();
        var exhausted=new java.util.HashSet<ResourceLocation>();
        boolean entrance=false;
        VillageWayfinding.Route survey=null;
        for(var offer:offers){
            var map=offer.getResult();
            var target=VillageWayfinding.mapTarget(map);
            if(target==null)continue;
            if(!WayfindingMerchantCheckout.currentlySaleable(level,map)){stale.add(target);continue;}
            valid.add(target);
            if(!offer.isOutOfStock()){
                // Collect the matching kind in this same validation pass;
                // keep the original stock summary and all old callers intact.
                boolean area=VillageWayfinding.isSurvey(map);
                if(exact!=null&&target.equals(focus))exact.add(area?Wayfinding.Status.AREA:Wayfinding.Status.ENTRANCE);
                if(!area)entrance=true;
                else if(survey==null)survey=VillageWayfinding.routeFor(target);
            }else exhausted.add(target);
        }
        // If a currently usable row of that type exists, don't claim the
        // shopper needs a replacement just because a duplicate old row exists.
        stale.removeAll(valid);
        return new RouteStock(stale,exhausted,entrance,survey);
    }
    private static @javax.annotation.Nullable ResourceLocation sameTargetReady(ServerLevel level,OpenOffers watch,RouteStock stock,
            List<VillageWayfinding.MerchantChart> ready){
        return sameTargetReady(level,watch,stock,ready,null);
    }
    private static @javax.annotation.Nullable ResourceLocation sameTargetReady(ServerLevel level,OpenOffers watch,RouteStock stock,
            @javax.annotation.Nullable List<VillageWayfinding.MerchantChart> ready,
            @javax.annotation.Nullable VillageWayfinding.Route shown){
        if(ready==null)return null;
        // Check at most once per stale target. The question comes first;
        // absent a question the original recovery order remains intact.
        if(shown!=null&&stock.stale().contains(shown.target())){
            var match=recoveryChart(level,watch.origin,watch.tier,shown.target(),ready);
            if(match.isPresent()&&currentChart(level,match.get()))return shown.target();
        }
        for(var route:VillageWayfinding.routes()){
            if(route.equals(shown)||!stock.stale().contains(route.target()))continue;
            var chart=recoveryChart(level,watch.origin,watch.tier,route.target(),ready);
            if(chart.isPresent()&&currentChart(level,chart.get()))return route.target();
        }
        return null;
    }
    private static Component refreshedNotice(ChartRepair repair){
        return menuStatus("refreshed",Component.translatable(repair.chart().route().shortKey()));
    }
    private static @javax.annotation.Nullable Component verifiedRefreshed(ServerLevel level,OpenOffers watch,MerchantOffers offers,AbstractVillager merchant){
        var repair=watch.repaired;
        if(repair==null||repair.row()<0||repair.row()>=offers.size())return null;
        var row=offers.get(repair.row());
        // Only this newly issued exact row in this opening, never a different
        // map sharing the icon/name/price and never an invalid destination.
        if(!repair.newSell().equals(row.getResult().save(new net.minecraft.nbt.CompoundTag()))
                ||!WayfindingMerchantCheckout.currentlySaleable(level,row.getResult()))return null;
        var notice=refreshedNotice(repair).copy();
        if(row.isOutOfStock())notice.append(" · ").append(menuStatus(merchant.canRestock()?"restock":"sold_out"));
        return notice;
    }
    // Only the negotiated caption and exact closing menu can use this.
    // A mid-trade hand change can drop a question, never acquire one.
    private static @javax.annotation.Nullable VillageWayfinding.Route shownRoute(ServerPlayer player,OpenOffers watch){
        if(watch.shownItem==null)return null;
        var held=player.getMainHandItem();
        if(player.getUUID().equals(watch.shownVisitor)&&watch.shownEpoch==Wayfinding.merchantRecoveryEpoch()
                &&player.containerMenu instanceof MerchantMenu menu&&menu.containerId==watch.menuId
                &&watch.recoveryMenu!=null&&watch.recoveryMenu.get()==menu&&idlePayments(menu)
                &&!held.isEmpty()&&watch.shownItem.get()==held&&watch.shownTarget!=null
                &&watch.shownTarget.equals(VillageWayfinding.fieldTarget(held)))
            return VillageWayfinding.routeFor(watch.shownTarget);
        forgetShown(watch);
        return null;
    }

    private static Component shownStatus(ServerLevel level,AbstractVillager merchant,OpenOffers watch,
            VillageWayfinding.Route route,RouteStock stock,java.util.EnumSet<Wayfinding.Status> exact,
            @javax.annotation.Nullable List<VillageWayfinding.MerchantChart> ready){
        var target=route.target();
        var chartName=Component.translatable(route.nameKey());
        var name=Component.translatable(route.shortKey());
        if(exact.contains(Wayfinding.Status.ENTRANCE))return menuStatus("shown_chart",chartName,physicalClue(route));
        if(exact.contains(Wayfinding.Status.AREA))return menuStatus("survey_only",name,physicalClue(route));
        if(stock.exhausted().contains(target))
            return name.append(" · ").append(menuStatus(merchant.canRestock()?"restock":"sold_out"));
        if(!stock.available()&&ready!=null)for(var chart:ready){
            if(!route.equals(chart.route())||!currentChart(level,chart))continue;
            return menuStatus(chart.surveyRoot()==null?"alternate_entrance":"alternate_area",
                name,VillageWayfinding.direction(watch.origin,chart.anchor()),physicalClue(route));
        }
        // A real novice starter above rank takes precedence. Do not promise
        // that levelling guarantees a chart, or call a different row a match.
        if(route.level()>watch.tier)
            return menuStatus("shown_rank",chartName,Component.translatable("merchant.level."+route.level()));
        var tip=Component.translatable("riftstrata.wayfinding.field.tip");
        if(Wayfinding.merchantPending(level,watch.origin,target))
            return Component.translatable("riftstrata.wayfinding.search.seeking",name,tip);
        var evidence=Wayfinding.merchantTerminalEvidence(level,watch.origin,target,false);
        if(evidence!=null){
            var next=target.equals(id("expansion_mine"))?menuStatus("mine_board"):tip;
            return Component.translatable("survey_interrupted".equals(evidence)?
                "riftstrata.wayfinding.search.incomplete":"riftstrata.wayfinding.search.not_found",name,next);
        }
        return menuStatus("shown_unlisted",chartName,tip);
    }

    /** Passive, current-session view only. Reuse the existing warm budget and
     * checkout proof. Never issue an item, start a search, or follow a route. */
    private static Component routeStatus(ServerLevel level,WarmQueue queue,ServerPlayer player,
            AbstractVillager merchant,OpenOffers watch,@javax.annotation.Nullable List<VillageWayfinding.MerchantChart> ready){
        var offers=merchant.getOffers();
        var shown=shownRoute(player,watch);
        var exact=java.util.EnumSet.noneOf(Wayfinding.Status.class);
        var stock=routeStock(level,offers,shown==null?VillageWayfinding.CORRUPTION:shown.target(),exact);
        if(ready==null&&(!stock.stale().isEmpty()||!stock.available()))
            ready=readyCharts(level,merchant,watch.origin,watch.tier,player);
        watch.reopenTarget=sameTargetReady(level,watch,stock,ready,shown);
        var refreshed=verifiedRefreshed(level,watch,offers,merchant);
        if(refreshed!=null&&(shown==null||watch.repaired!=null&&shown.target().equals(watch.repaired.chart().route().target())))
            return refreshed;
        if(watch.reopenTarget!=null&&(shown==null||shown.target().equals(watch.reopenTarget)))
            return menuStatus("reopen_required",Component.translatable("riftstrata.wayfinding.short."+watch.reopenTarget.getPath()));
        if(shown!=null)return shownStatus(level,merchant,watch,shown,stock,exact,ready);
        if(watch.tier==1&&merchant instanceof Villager&&exact.contains(Wayfinding.Status.ENTRANCE)
                &&player.containerMenu instanceof MerchantMenu menu&&idlePayments(menu)){
            var purple=VillageWayfinding.routeFor(VillageWayfinding.CORRUPTION);
            if(purple!=null)return menuStatus("novice_chart",Component.translatable(purple.nameKey()),physicalClue(purple));
        }
        if(stock.entrance())return menuStatus("available");
        if(stock.survey()!=null)return menuStatus("survey_only",
            Component.translatable(stock.survey().shortKey()),physicalClue(stock.survey()));
        if(ready!=null)for(var chart:ready){
            if(stock.exhausted().contains(chart.route().target()))continue;
            // This is the very same genuine ready candidate as the native
            // offer path. Its direction starts at this merchant, not the player.
            // A verified area still does not assert a verified entrance.
            if(!currentChart(level,chart))continue;
            return menuStatus(chart.surveyRoot()==null?"alternate_entrance":"alternate_area",
                Component.translatable(chart.route().shortKey()),VillageWayfinding.direction(watch.origin,chart.anchor()),
                physicalClue(chart.route()));
        }
        if(!stock.exhausted().isEmpty())return menuStatus(merchant.canRestock()?"restock":"sold_out");

        long region=regionOf(watch.origin),now=level.getGameTime();
        var job=queue.pending.get(region);
        var recent=queue.cooldown.get(region);
        boolean interval=recent!=null&&recent.until()>now;
        // Wayfinding's native result key is finer than the warm queue region.
        // Do not report a different merchant's terminal result as our own.
        Map<ResourceLocation,String> history=job!=null?(job.origin.equals(watch.origin)?job.outcomes:null):
            interval&&recent.origin().equals(watch.origin)?recent.outcomes():null;
        ResourceLocation preferred=contextual(level,watch.origin);
        ResourceLocation retained=VillageWayfinding.routes().stream()
            .filter(r->r.level()<=Math.max(2,watch.tier)&&stock.stale().contains(r.target()))
            .map(VillageWayfinding.Route::target).findFirst().orElse(VillageWayfinding.CORRUPTION);
        var routes=VillageWayfinding.routes().stream().filter(r->r.level()<=Math.max(2,watch.tier))
            .sorted(java.util.Comparator.comparingInt(r->r.target().equals(retained)?0:
                r.target().equals(VillageWayfinding.CORRUPTION)?1:r.target().equals(preferred)?2:3)).toList();
        Component pending=null,terminal=null,remembered=null;
        for(var route:routes){
            var result=Wayfinding.resolve(level,watch.origin,route.target());
            if(Wayfinding.merchantPending(level,watch.origin,route.target())){
                if(pending==null)pending=menuStatus("pending",Component.translatable(route.shortKey()),physicalClue(route));
                if(history!=null)history.remove(route.target());
            }else if(terminalEvidence(result)){
                var freshEvidence=Wayfinding.merchantTerminalEvidence(level,watch.origin,route.target(),false);
                if(result.evidence().equals(freshEvidence)){
                    if(history!=null)history.put(route.target(),freshEvidence);
                    if(terminal==null)terminal=terminalStatus(route,freshEvidence);
                }else if(history!=null)history.remove(route.target());
            }else if(history!=null){
                // Only expired/not-requested reads may use actually observed
                // earlier results, during the same bounded scheduling cycle.
                if(result.status()!=Wayfinding.Status.UNAVAILABLE||!"not_requested".equals(result.evidence()))
                    history.remove(route.target());
                else if(history.containsKey(route.target())){
                    var priorEvidence=Wayfinding.merchantTerminalEvidence(level,watch.origin,route.target(),true);
                    if(!history.get(route.target()).equals(priorEvidence))history.remove(route.target());
                    else if(remembered==null)remembered=terminalStatus(route,priorEvidence);
                }
            }
        }
        if(pending!=null)return pending;
        // A terminal result for one target does not mean this visit's
        // remaining genuine queued searches have finished.
        if(job!=null&&(job.recovery==null&&job.origin.equals(watch.origin)
                ||job.recovery!=null&&job.recovery.epoch()==Wayfinding.merchantRecoveryEpoch()&&job.recovery.watch()==watch&&watch.recoveryMenu!=null&&watch.recoveryMenu.get()==player.containerMenu
                ||job.deferred!=null&&job.deferred.epoch()==Wayfinding.merchantRecoveryEpoch()&&job.deferred.watch()==watch&&watch.recoveryMenu!=null&&watch.recoveryMenu.get()==player.containerMenu))
            return menuStatus("queued",physicalClue(routes.get(0)));
        if(terminal!=null)return terminal;
        if(remembered!=null)return remembered;
        // The old region cooldown may remain after the native short result
        // expires. Do not invent a completion or countdown in that interval.
        return menuStatus(interval?"interval":"unknown",physicalClue(routes.get(0))).copy()
            .append(" · ").append(menuStatus("continue_local"));
    }

    private static void updateRouteStatus(ServerLevel level,WarmQueue queue,ServerPlayer player,
            AbstractVillager merchant,OpenOffers watch,@javax.annotation.Nullable List<VillageWayfinding.MerchantChart> ready){
        if(watch.statusSession==0||!MerchantRouteStatusNetwork.present(player)){
            // An old peer has no caption. Retain one truthful close cue only
            // from the same existing bounded idle evaluation, no new survey.
            if(ready!=null)watch.reopenTarget=sameTargetReady(level,watch,routeStock(level,merchant.getOffers()),ready);
            return;
        }
        var text=routeStatus(level,queue,player,merchant,watch,ready);
        if(!text.equals(watch.lastStatus)||watch.repeatInitialStatus){
            MerchantRouteStatusNetwork.send(player,watch.menuId,watch.statusSession,text);
            watch.lastStatus=text;watch.repeatInitialStatus=false;
        }
    }
    private static void clearRouteStatus(ServerPlayer player,OpenOffers watch){
        if(watch.statusSession!=0&&watch.lastStatus!=null&&player.containerMenu instanceof MerchantMenu menu
                &&menu.containerId==watch.menuId&&MerchantRouteStatusNetwork.present(player))
            MerchantRouteStatusNetwork.send(player,watch.menuId,watch.statusSession,null);
        forgetShown(watch);
        watch.lastStatus=null;
    }

    private static void showCrystalQuestion(PlayerInteractEvent.EntityInteract event, ServerLevel level, BlockPos origin) {
        var player = freeLeadVisitor(event,level);
        if (player == null || !needsCrystalQuestion(player,level,origin)) return;
        player.getPersistentData().putLong(NEXT_FREE_LEAD,level.getGameTime()+100);
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("riftstrata.wayfinding.ask_crystal"),true);
        rememberLead(event,level,player,origin,null,true);
        // A hint only. No offer changes, no tracking, and the normal merchant interaction continues.
    }

    private static boolean needsCrystalQuestion(net.minecraft.server.level.ServerPlayer player, ServerLevel level, BlockPos origin) {
        if (VillageWayfinding.chart(level,origin,CRYSTAL).isPresent()) return false;
        var inventory=player.getInventory();
        for (int i=0;i<inventory.getContainerSize();i++) {
            var stack=inventory.getItem(i);
            if (!CRYSTAL.equals(VillageWayfinding.mapTarget(stack))
                    || net.minecraft.world.item.MapItem.getMapId(stack)==null) continue;
            var tag=stack.getTagElement(VillageWayfinding.MAP_TAG);
            if (tag!=null&&tag.contains("anchor",net.minecraft.nbt.Tag.TAG_LONG)
                    &&level.dimension().location().toString().equals(tag.getString("dimension"))
                    &&!VillageWayfinding.isOfferInvalidated(level,stack)) return false;
        }
        return true;
    }

    private static net.minecraft.server.level.ServerPlayer freeLeadVisitor(PlayerInteractEvent.EntityInteract event,
                                                                           ServerLevel level) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                || !player.getItemInHand(event.getHand()).isEmpty()
                || player.getPersistentData().getLong(NEXT_FREE_LEAD)>level.getGameTime()) return null;
        return player;
    }

    /** A genuine direction must name its destination and physical clue,
     * including the default purple service. If a later close/recheck no longer
     * confirms a direction, areaLead already supplies a truthful target-specific
     * search state and next physical step. */
    private static net.minecraft.network.chat.MutableComponent merchantAreaLead(ServerLevel level,BlockPos origin,ResourceLocation target){
        var notice=VillageWayfinding.merchantAreaLead(level,origin,target);
        if(!(notice.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents content)
                || !("riftstrata.wayfinding.entrance".equals(content.getKey())||"riftstrata.wayfinding.area".equals(content.getKey())))
            return terminalContinuationReady(level,origin,target)
                    ?notice.append(" · ").append(menuStatus("continue_local")):notice;
        for(var route:VillageWayfinding.routes())if(route.target().equals(target))
            return net.minecraft.network.chat.Component.translatable(route.shortKey()).append(" · ").append(notice)
                    .append(" · ").append(net.minecraft.network.chat.Component.translatable("riftstrata.wayfinding.sign."+route.clue()));
        return notice;
    }

    /** The actionbar is a brief physical cue while a search is active. Only
     * a real terminal result, without remaining regional work, may suggest
     * leaving for another village. All checks read existing bounded state. */
    private static boolean terminalContinuationReady(ServerLevel level,BlockPos origin,ResourceLocation target){
        if(Wayfinding.merchantTerminalEvidence(level,origin,target,false)==null)return false;
        var queue=WARM.get(level);
        if(queue!=null&&queue.pending.containsKey(regionOf(origin)))return false;
        for(var route:VillageWayfinding.routes())
            if(Wayfinding.merchantPending(level,origin,route.target()))return false;
        return true;
    }

    private static void showAreaLead(PlayerInteractEvent.EntityInteract event, ServerLevel level, BlockPos origin, ResourceLocation target, boolean crystalQuestion) {
        var player = freeLeadVisitor(event,level);
        if (player == null) return;
        player.getPersistentData().putLong(NEXT_FREE_LEAD,level.getGameTime()+100);
        var notice=merchantAreaLead(level,origin,target);
        if (crystalQuestion && needsCrystalQuestion(player,level,origin))
            notice.append(" · ").append(net.minecraft.network.chat.Component.translatable("riftstrata.wayfinding.ask_crystal"));
        player.displayClientMessage(notice,true);
        rememberLead(event,level,player,origin,target,crystalQuestion);
        Wayfinding.follow(player,target);
    }

    private static void rememberLead(PlayerInteractEvent.EntityInteract event, ServerLevel level,
                                    net.minecraft.server.level.ServerPlayer player, BlockPos origin,
                                    @javax.annotation.Nullable ResourceLocation areaTarget, boolean crystalQuestion) {
        if (player instanceof net.minecraftforge.common.util.FakePlayer || !(event.getTarget() instanceof AbstractVillager merchant)) return;
        var queue=WARM.computeIfAbsent(level,ignored->new WarmQueue());
        if(queue.closeLeads.size()>=MAX_CLOSE_LEADS && !queue.closeLeads.containsKey(player.getUUID()))return;
        long now=level.getGameTime();
        queue.closeLeads.put(player.getUUID(),new TradeLead(merchant.getUUID(),origin.immutable(),now,now+CLOSE_WINDOW,areaTarget,crystalQuestion,-1));
    }

    private static void clearLead(ServerLevel level,UUID visitor){
        var queue=WARM.get(level);if(queue!=null)queue.closeLeads.remove(visitor);
    }

    @SubscribeEvent public static void tradeOpened(net.minecraftforge.event.entity.player.PlayerContainerEvent.Open event){
        if(!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player))return;
        var level=player.serverLevel();var queue=WARM.get(level);if(queue==null)return;
        openOfferSession(player,level,queue,event.getContainer());
        var lead=queue.closeLeads.get(player.getUUID());if(lead==null)return;
        if(lead.menuId()>=0 || level.getGameTime()-lead.clicked()>OPEN_WINDOW
                || !(event.getContainer() instanceof net.minecraft.world.inventory.MerchantMenu menu)
                || !(level.getEntity(lead.merchant()) instanceof AbstractVillager merchant)
                || !merchant.isAlive() || merchant.getTradingPlayer()!=player){clearLead(level,player.getUUID());return;}
        queue.closeLeads.put(player.getUUID(),new TradeLead(lead.merchant(),lead.origin(),lead.clicked(),lead.expires(),lead.areaTarget(),lead.crystalQuestion(),menu.containerId));
    }

    @SubscribeEvent public static void tradeClosed(net.minecraftforge.event.entity.player.PlayerContainerEvent.Close event){
        if(!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player))return;
        var level=player.serverLevel();var queue=WARM.get(level);if(queue==null)return;
        var watch=queue.openOffers.get(player.getUUID());
        Component reopen=null;
        if(watch!=null && event.getContainer() instanceof MerchantMenu && watch.menuId==event.getContainer().containerId
                && watch.recoveryMenu!=null&&watch.recoveryMenu.get()==event.getContainer()
                && player.containerMenu==event.getContainer()){
            // Native removed() precedes Close. Only suppress unrelated messages;
            // the exact closing menu cannot authorize a fresh sale or a search.
            var shown=watch.statusSession!=0&&MerchantRouteStatusNetwork.present(player)
                    &&level.getGameTime()<watch.expires?shownRoute(player,watch):null;
            watch.recoveryMenu.clear();
            // Same actual menu/merchant, ordinary close; no hand requirement,
            // follow or extra queue. The cue refers to the prior observation,
            // so a new proof still has to exist at the next ordinary open.
            if(watch.reopenTarget!=null&&(shown==null||shown.target().equals(watch.reopenTarget))
                    &&player.isAlive()&&!player.isSpectator()&&player.connection!=null
                    &&player.connection.isAcceptingMessages()&&level.getGameTime()<=watch.expires
                    &&player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(watch.origin))<=16*16
                    &&level.getEntity(watch.merchant) instanceof AbstractVillager merchant
                    &&merchantTier(merchant)==watch.tier&&merchantOriginStillLocal(level,merchant,watch.origin)
                    &&event.getContainer() instanceof MerchantMenu menu
                    &&menu.getOffers()==merchant.getOffers()&&plainRows(merchant.getOffers())
                    &&unchangedPrefix(merchant.getOffers(),watch.prefix))
                reopen=menuStatus("reopen_closed",Component.translatable("riftstrata.wayfinding.short."+watch.reopenTarget.getPath()));
            if(shown==null&&reopen==null&&!queue.closeLeads.containsKey(player.getUUID())
                    &&player.isAlive()&&!player.isSpectator()&&player.connection!=null
                    &&player.connection.isAcceptingMessages()&&level.getGameTime()<watch.expires
                    &&level.getEntity(watch.merchant) instanceof AbstractVillager merchant
                    &&merchantTier(merchant)==watch.tier&&merchantOriginStillLocal(level,merchant,watch.origin)
                    &&player.distanceToSqr(merchant)<=64&&event.getContainer() instanceof MerchantMenu menu
                    &&menu.getOffers()==merchant.getOffers()&&plainRows(merchant.getOffers())
                    &&unchangedPrefix(merchant.getOffers(),watch.prefix)&&!hasAvailableRoute(level,merchant.getOffers())){
                // A normal close (including a nonempty hand or older peer) still
                // gives a free next step. Re-read actual evidence, no new job.
                var ready=readyCharts(level,merchant,watch.origin,watch.tier,player);
                var target=continuationTarget(level,merchant.getOffers(),watch.tier,ready);
                reopen=merchantAreaLead(level,watch.origin,target);
            }
            if(shown!=null){
                // A failed empty-hand click within OPEN_WINDOW may have left
                // an older cue attached to this menu. Do not replay it.
                var prior=queue.closeLeads.get(player.getUUID());
                if(prior!=null&&prior.menuId()==watch.menuId)clearLead(level,player.getUUID());
            }
            clearOpenOffers(level,player.getUUID());
        }
        var lead=queue.closeLeads.get(player.getUUID());
        if(lead==null || lead.menuId()<0 || !(event.getContainer() instanceof net.minecraft.world.inventory.MerchantMenu menu)
                || lead.menuId()!=menu.containerId || player.containerMenu!=menu){
            if(reopen!=null)player.displayClientMessage(reopen,true);
            return;
        }
        clearLead(level,player.getUUID()); // exactly once, even if following preconditions fail
        if(!player.isAlive()||player.isSpectator()||player.connection==null||!player.connection.isAcceptingMessages()
                ||level.getGameTime()>lead.expires()
                || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(lead.origin()))>16*16
                || !(level.getEntity(lead.merchant()) instanceof AbstractVillager merchant)
                || merchantTier(merchant)<=0||!merchantOriginStillLocal(level,merchant,lead.origin())){
            if(reopen!=null)player.displayClientMessage(reopen,true);
            return;
        }
        net.minecraft.network.chat.MutableComponent notice=null;
        if(lead.areaTarget()!=null)notice=merchantAreaLead(level,lead.origin(),lead.areaTarget());
        if(lead.crystalQuestion() && needsCrystalQuestion(player,level,lead.origin())){
            var question=net.minecraft.network.chat.Component.translatable("riftstrata.wayfinding.ask_crystal");
            if(notice==null)notice=question;else notice.append(" · ").append(question);
        }
        if(notice==null){
            if(reopen!=null)player.displayClientMessage(reopen,true);
            return;
        }
        player.getPersistentData().putLong(NEXT_FREE_LEAD,Math.max(player.getPersistentData().getLong(NEXT_FREE_LEAD),level.getGameTime()+100));
        if(reopen!=null)notice=reopen.copy().append(" · ").append(notice);
        player.displayClientMessage(notice,true); // native close packet already sent; do not replace navigation/follow
    }

    @SubscribeEvent public static void leadLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p){clearLead(p.serverLevel(),p.getUUID());clearOpenOffers(p.serverLevel(),p.getUUID());}
    }
    @SubscribeEvent public static void leadDimension(net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent e){
        if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p){var old=p.getServer().getLevel(e.getFrom());if(old!=null){clearLead(old,p.getUUID());clearOpenOffers(old,p.getUUID());}}
    }
    @SubscribeEvent public static void leadDeath(net.minecraftforge.event.entity.living.LivingDeathEvent e){
        if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p){clearLead(p.serverLevel(),p.getUUID());clearOpenOffers(p.serverLevel(),p.getUUID());}
    }
    @SubscribeEvent public static void openOffersUnload(net.minecraftforge.event.level.LevelEvent.Unload e){
        if(e.getLevel() instanceof ServerLevel level){
            var queue=WARM.get(level);
            if(queue!=null){queue.openOffers.values().forEach(VillageWaypointTrades::forgetShown);queue.openOffers.clear();}
        }
    }

    private static int priority(ResourceLocation target, ResourceLocation context) {
        if (target.equals(context)) return 0;
        return target.equals(VillageWayfinding.CORRUPTION) ? 1 : 2;
    }

    private static ResourceLocation contextual(ServerLevel level, BlockPos origin) {
        var biome = level.getBiome(origin);
        if (biome.is(BiomeTags.IS_BADLANDS)) return id("wild_badlands_settlement");
        if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_BEACH)) return id("deep_sea_trench");
        if (biome.is(net.minecraft.world.level.biome.Biomes.SNOWY_PLAINS)
            || biome.is(net.minecraft.world.level.biome.Biomes.SNOWY_TAIGA)
            || biome.is(net.minecraft.world.level.biome.Biomes.ICE_SPIKES)) return id("ice_temple");
        return VillageWayfinding.CORRUPTION;
    }

    private static ResourceLocation id(String value) { return new ResourceLocation(Riftstrata.ID, value); }
}
