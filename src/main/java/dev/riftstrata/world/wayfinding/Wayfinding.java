package dev.riftstrata.world.wayfinding;

import dev.riftstrata.world.landforms.CrystalEntranceWitness;
import dev.riftstrata.Riftstrata;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** On-demand discovery. Only request() enqueues; passive views only read existing evidence. */
@Mod.EventBusSubscriber(modid = Riftstrata.ID)
public final class Wayfinding {
    public enum Status { ENTRANCE, AREA, UNAVAILABLE }
    /** AREA positions are horizontal leads only, never walking/teleport destinations. */
    public record Result(Status status, ResourceKey<Level> dimension, @Nullable BlockPos position, String evidence,
                         @Nullable Long surveyRoot) {
        public Result(Status status, ResourceKey<Level> dimension, @Nullable BlockPos position, String evidence) {
            this(status,dimension,position,evidence,null);
        }
        public Result {
            if ((status == Status.UNAVAILABLE) != (position == null)) throw new IllegalArgumentException("position/status");
            if (position != null) position = position.immutable();
            if (surveyRoot != null && (status != Status.AREA || !Level.OVERWORLD.equals(dimension)))
                throw new IllegalArgumentException("survey root/status");
        }
    }

    private static final int REGION_SHIFT = 7, LOCAL_RADIUS = 5;
    private static final int MAX_JOBS = 6, MAX_CACHE = 64, WORK_PER_TICK = 4;
    private static final int MAX_RANGE = 3072;
    private static final int STORED_OUTER_RING_TICKS = 2400;
    private static final long MAX_WORK_NANOS = 750_000L, AREA_RECHECK = Long.MIN_VALUE;
    private static final int POSITIVE_TICKS = 600, AREA_TICKS = 1600, MISS_TICKS = 120, FOLLOW_TICKS = 24_000;
    public static final int MERCHANT_REFRESH_TICKS = 4800;
    private static final Map<ServerLevel, State> LEVELS = new WeakHashMap<>();
    private static final java.util.concurrent.atomic.AtomicLong SURVEY_EPOCH=new java.util.concurrent.atomic.AtomicLong();
    private static volatile boolean surveyReady;
    private record SaleRoot(ResourceLocation target,long root){}


    private Wayfinding() {}

    static record Key(ResourceLocation target, int regionX, int regionZ) {
        static Key forOrigin(ResourceLocation id, BlockPos origin) {
            return new Key(id, origin.getX() >> REGION_SHIFT, origin.getZ() >> REGION_SHIFT);
        }
    }
    /** Merchant warm work and native survey answers must share the same spatial key. */
    public static long merchantRegionKey(BlockPos origin) {
        return ((long)(origin.getX() >> REGION_SHIFT) << 32) ^ ((origin.getZ() >> REGION_SHIFT) & 0xffffffffL);
    }
    private record Cached(Result result, long until, BlockPos origin, @Nullable Object completionIdentity) {}
    private record Anchor(ResourceLocation target, BlockPos position) {}
    private record CrystalObservation(ServerPlayer player, ResourceLocation target, BlockPos at) {}
    private record Follow(ResourceLocation target, long until, @Nullable BlockPos lastCrystalApproach, @Nullable net.minecraft.world.phys.Vec3 lastCrystalSample,@Nullable BlockPos door,long nextCheck,@Nullable Long root) {}
    private static final class State {
        final WayfindingDirectory directory;
        long surveyEpoch=SURVEY_EPOCH.get();
        final Map<SaleRoot,BlockPos> currentSaleRoots=new HashMap<>();

        CrystalObservation crystalObservation;
        final Map<UUID, Follow> following = new LinkedHashMap<>();
        State(ServerLevel level) { directory = WayfindingDirectory.get(level); }
        final Map<Key, Cached> answers = new LinkedHashMap<>();
        final Map<Long, Set<Key>> areaByChunk = new HashMap<>();
        final Map<Key, Job> active = new HashMap<>();
        final ArrayDeque<Job> queue = new ArrayDeque<>();
        // Native cancellation is not a guarantee that IOWorker stopped a queued read.
        // Retain ownership through both path and native phases, even after a
        // requesting job times out. Only detached, completed work is reclaimable.
        // No callback captures this level.
        final Set<WayfindingTargets.AbyssScan> abyssInFlight = new java.util.LinkedHashSet<>();
        final Map<Anchor, Long> recentChecks = new LinkedHashMap<>();
        final ArrayDeque<Anchor> recheck = new ArrayDeque<>();
    }
    private static final class Job {
        final Key key;
        // An opaque object carries no Job/world reference and is never reused.
        final Object completionIdentity=new Object();
        final BlockPos origin;
        final WayfindingTargets.Target target;
        final Map<UUID,java.lang.ref.WeakReference<net.minecraft.world.item.ItemStack>> sensing=new LinkedHashMap<>();
        int step;
        long storedOuterRingStarted = -1;
        Result best;
        boolean unresolvedSurvey;
        @Nullable int[] genericSurveyOrder;
        @Nullable WayfindingTargets.AbyssScan abyssScan;
        void detachAbyssScan(){
            if(abyssScan!=null){abyssScan.detach();abyssScan=null;}
        }
        Job(Key key, BlockPos origin, WayfindingTargets.Target target) {
            this.key = key;
            this.origin = origin.immutable();
            this.target = target;
        }
    }

    // Old directory rows and held item NBT are not authority for a new charge.
    // A reload starts a new proof epoch; native inputs may have changed.
    @SubscribeEvent public static void surveyReload(net.minecraftforge.event.AddReloadListenerEvent event){
        surveyReady=false;SURVEY_EPOCH.incrementAndGet();
    }
    @SubscribeEvent public static void surveySynced(net.minecraftforge.event.OnDatapackSyncEvent event){
        if(event.getPlayer()==null)surveyReady=true;
    }
    @SubscribeEvent public static void surveyStarted(net.minecraftforge.event.server.ServerStartedEvent event){
        surveyReady=true;
    }
    @SubscribeEvent public static void surveyStopped(net.minecraftforge.event.server.ServerStoppedEvent event){
        surveyReady=false;SURVEY_EPOCH.incrementAndGet();
    }
    private static void refreshSurveyEpoch(State state){
        long epoch=SURVEY_EPOCH.get();
        if(state.surveyEpoch==epoch)return;
        state.surveyEpoch=epoch;state.currentSaleRoots.clear();
        // Retain ownership of outstanding native reads until actual completion.
        state.active.values().forEach(Job::detachAbyssScan);
        state.active.clear();state.queue.clear();
        state.answers.clear();state.areaByChunk.clear();
    }

    /** Terminal caption proof for the exact origin that actually owned the bounded native job.
     * A coarse regional cache or a warm queue origin alone cannot prove a local miss. */
    public static @Nullable String merchantTerminalEvidence(ServerLevel level,BlockPos origin,ResourceLocation target,boolean allowExpired){
        if(!level.getServer().isSameThread())return null;
        var spec=WayfindingTargets.get(target);var state=LEVELS.get(level);
        if(spec==null||!spec.dimension().equals(level.dimension())||state==null||state.surveyEpoch!=SURVEY_EPOCH.get())return null;
        var key=Key.forOrigin(target,origin);var cached=state.answers.get(key);
        if(cached==null||cached.until()<0||(!allowExpired&&cached.until()<=level.getGameTime())
                ||state.active.containsKey(key)||!cached.origin().equals(origin))return null;
        var r=cached.result();
        if(r.status()!=Status.UNAVAILABLE||!level.dimension().equals(r.dimension()))return null;
        return "no_evidence_in_range".equals(r.evidence())||"survey_interrupted".equals(r.evidence())?r.evidence():null;
    }

    /** Lookups never queue, read chunks or move entries in the cache. Call only on the server thread. */
    public static Result resolve(ServerLevel level, BlockPos origin, ResourceLocation target) {
        if (!level.getServer().isSameThread()) return unavailable(level, "server_thread_only");
        var spec = WayfindingTargets.get(target);
        if (spec == null) return unavailable(level, "unknown_target");
        if (!spec.dimension().equals(level.dimension())) return unavailable(level, "wrong_dimension");
        var state = LEVELS.get(level);
        if (state == null) return unavailable(level, "not_requested");
        if(state.surveyEpoch!=SURVEY_EPOCH.get())return unavailable(level,"area_recheck");
        var key = Key.forOrigin(target, origin);
        var remembered = state.directory.closest(level,target,origin);
        if (remembered != null) return remembered;
        var answer = state.answers.get(key);
        if (answer != null && answer.result().surveyRoot()!=null
                && !state.directory.surveyUsable(WayfindingTargets.surveyId(spec),answer.result().surveyRoot()))
            return unavailable(level,"area_recheck");
        if (answer != null && level.getGameTime() < answer.until()
                && (answer.result().position() == null || level.getWorldBorder().isWithinBounds(answer.result().position())
                && !state.directory.invalid(target,answer.result().position())))
            return answer.result();
        if (state.active.containsKey(key)) return unavailable(level, "pending");
        return unavailable(level, answer != null && answer.until() == AREA_RECHECK ? "area_recheck" : "not_requested");
    }

    /** Use a different observed entrance without scanning, generating or marking an old chunk as invalid. */
    public static java.util.Optional<Result> otherEntrance(ServerLevel level, BlockPos origin, ResourceLocation target,
                                                           BlockPos excludeCenter, int exclusionRadius) {
        if (!level.getServer().isSameThread() || exclusionRadius < 0 || exclusionRadius > 3072)
            return java.util.Optional.empty();
        var type = WayfindingTargets.get(target);
        var state = LEVELS.get(level);
        if (type == null || state == null || !level.dimension().equals(type.dimension()))
            return java.util.Optional.empty();
        var checked=new HashSet<BlockPos>();
        return firstUsableAlternative(
                () -> state.directory.closest(level,target,origin,excludeCenter,(long)exclusionRadius*exclusionRadius,checked),
                candidate -> checked.add(candidate.position())&&saleEntrance(level,target,candidate.position()));
    }

    /** A brush record may point at another observed site. A large native town's own entrance can be
     * beyond the historical local exclusion radius; compare against the door's actual source instance. */
    public static java.util.Optional<Result> archaeologyOtherEntrance(ServerLevel level,BlockPos source,ResourceLocation target,int radius){
        if(!level.getServer().isSameThread()||radius<0||radius>3072)return java.util.Optional.empty();
        var type=WayfindingTargets.get(target);var state=LEVELS.get(level);
        if(type==null||state==null||!type.dimension().equals(level.dimension()))return java.util.Optional.empty();
        var checked=new HashSet<BlockPos>();
        return firstUsableAlternative(
                ()->state.directory.closest(level,target,source,source,(long)radius*radius,checked),
                r->checked.add(r.position())&&saleEntrance(level,target,r.position())
                    &&!WayfindingTargets.ownArchaeologyEntrance(level,type,source,r.position()));
    }

    /** A transiently inaccessible nearest doorway must not hide the next independently verified doorway.
     * No chunk requests, no deletion, at most the other seven directory entries. */
    static java.util.Optional<Result> nextKnownEntrance(ServerLevel level,BlockPos origin,ResourceLocation target,BlockPos skipped){
        return nextUnrecordedEntrance(level,origin,target,java.util.Set.of(skipped));
    }
    static java.util.Optional<Result> nextUnrecordedEntrance(ServerLevel level,BlockPos origin,ResourceLocation target,java.util.Set<BlockPos> skipped){
        if(!level.getServer().isSameThread())return java.util.Optional.empty();var state=LEVELS.get(level);
        var spec=WayfindingTargets.get(target);
        if(state==null||spec==null||!level.dimension().equals(spec.dimension())||state.surveyEpoch!=SURVEY_EPOCH.get())return java.util.Optional.empty();
        var tried=new HashSet<BlockPos>(skipped);
        return firstUsableAlternative(()->state.directory.closest(level,target,origin,origin,-1L,tried),
                r->tried.add(r.position())&&saleEntrance(level,target,r.position()));
    }

    // UNKNOWN may be temporary and must not demolish a map. Skip every tested candidate locally.
    static java.util.Optional<Result> firstUsableAlternative(java.util.function.Supplier<Result> closest,
                                                               java.util.function.Predicate<Result> usable) {
        for (int i = 0; i < WayfindingDirectory.PER_TARGET; i++) {
            var observed = closest.get();
            if (observed == null) break;
            if (usable.test(observed)) return java.util.Optional.of(observed);
        }
        return java.util.Optional.empty();
    }

    public static net.minecraft.world.item.ItemStack rechartedMap(ServerLevel level,int oldId) {
        return WayfindingDirectory.get(level).replacement(oldId);
    }

    public static boolean canRememberRechart(ServerLevel level) {
        return WayfindingDirectory.get(level).canRememberRechart();
    }

    public static void rememberRechart(ServerLevel level,int oldId,net.minecraft.world.item.ItemStack replacement) {
        WayfindingDirectory.get(level).rememberRechart(oldId,replacement);
    }

    /** True only for an anchor whose already-loaded evidence was seen failing after an edit. */
    public static boolean isInvalidated(ServerLevel level, ResourceLocation target, BlockPos position) {
        if (!level.getServer().isSameThread()) return false;
        var state = LEVELS.get(level);
        if (state == null) return false;
        if (!state.directory.contains(target,position)) return false;
        var known = new Anchor(target,position);
        long now = level.getGameTime();
        var checked = state.recentChecks.get(known);
        if (checked == null || checked != now) {
            if (state.recentChecks.size() >= MAX_CACHE)
                state.recentChecks.remove(state.recentChecks.keySet().iterator().next());
            state.recentChecks.put(known,now);
            revalidate(level,state,known);
        }
        return state.directory.invalid(target,position);
    }

    /** Payment rechecks the specific offered entrance, never the nearest replacement.
     * The saved chart in a player's inventory is never modified by this operation. */
    public static boolean saleEntrance(ServerLevel level,ResourceLocation target,BlockPos at){
        var state=LEVELS.get(level);
        if(state==null||!surveyReady||!level.getServer().isSameThread()||state.surveyEpoch!=SURVEY_EPOCH.get()
                ||!state.directory.positiveEntrance(target,at)||isInvalidated(level,target,at))return false;
        var spec=WayfindingTargets.get(target);
        if(spec==null||!spec.dimension().equals(level.dimension()))return false;
        if(WayfindingTargets.modernSurfaceUncertain(level,spec,at)){
            // Partial, obstructed or unsupported modern proof may not charge a player.
            // Leave the old saved chart intact so a missing route can become readable again.
            var now=WayfindingTargets.loaded(level,spec,at.getX()>>4,at.getZ()>>4,at);
            return now!=null&&now.status()==Status.ENTRANCE&&at.equals(now.position());
        }
        return true;
    }

    /** Cartography requires a positive demolition observation, not a general inability to reach the chart. */
    public static boolean isDemolished(ServerLevel level,ResourceLocation target,BlockPos position) {
        if (!isInvalidated(level,target,position)) return false;
        var state=LEVELS.get(level);
        return state!=null && state.directory.demolished(target,position);
    }

    private static void revalidate(ServerLevel level, State state, Anchor anchor) {
        var t = WayfindingTargets.get(anchor.target());
        var at = anchor.position();
        if (t == null) return;
        if (WayfindingTargets.crystal(t)) {
            var check = CrystalEntranceWitness.recheck(level,at);
            if (check != CrystalEntranceWitness.Check.UNKNOWN)
                state.directory.note(anchor.target(),at,"verified_crystal_mouth",
                        check != CrystalEntranceWitness.Check.OPEN,check == CrystalEntranceWitness.Check.DEMOLISHED);
            return;
        }
        if (!WayfindingTargets.remainsCheckable(level, at)) return;
        var result = WayfindingTargets.loaded(level,t,at.getX() >> 4,at.getZ() >> 4,at);
        if(WayfindingTargets.modernSurfaceUncertain(level,t,at)){
            if(result!=null&&result.status()==Status.ENTRANCE&&at.equals(result.position()))
                state.directory.note(anchor.target(),at,result.evidence(),false,false);
            return; // UNKNOWN is not demolition, including partial native route visibility.
        }
        if (result == null) {
            // Compatibility: old "verified_village" covered three natural variants. Only
            // a loaded, authored wrong variant at this anchor can invalidate the old offer.
            if ("lost_village".equals(t.recipe())
                    && dev.riftstrata.world.longnight.LongNightVillages.siteAt(level,at).stream().anyMatch(site ->
                        site.id().equals(dev.riftstrata.world.longnight.LongNightVillages.CURSED)
                        || site.id().equals(dev.riftstrata.world.longnight.LongNightVillages.DECLINING)))
                state.directory.note(anchor.target(),at,"verified_wrong_village",true);
            return; // missing references/roots are still inconclusive
        }
        boolean ruined = result.status() != Status.ENTRANCE || !at.equals(result.position());
        state.directory.note(anchor.target(),at,"verified_" + t.recipe(),ruined,
                ruined && WayfindingTargets.missingEntranceFabric(level,t,at));
    }

    /** Confirm a cached Overworld site against resident terrain. No search or chunk load, for optics and arrival. */
    @Nullable public static Result observedOverworldSite(ServerLevel level,ResourceLocation target,BlockPos at){
        return observedOverworldSite(level,target,at,null);
    }
    @Nullable public static Result observedOverworldSite(ServerLevel level,ResourceLocation target,BlockPos at,@Nullable Long root){
        if(!level.getServer().isSameThread()||!Level.OVERWORLD.equals(level.dimension())||level.isOutsideBuildHeight(at)
                ||!level.getWorldBorder().isWithinBounds(at))return null;
        var type=WayfindingTargets.get(target);if(type==null||!type.dimension().equals(level.dimension()))return null;
        if(WayfindingTargets.crystal(type))return CrystalEntranceWitness.recheck(level,at)==CrystalEntranceWitness.Check.OPEN
                ?new Result(Status.ENTRANCE,level.dimension(),at,"verified_crystal_mouth"):null;
        if(type.structure()==null)return null;
        var current=WayfindingTargets.loadedForRoot(level,type,at.getX()>>4,at.getZ()>>4,at,root);
        return current!=null&&at.equals(current.position())?current:null;
    }

    /** Telescope-only horizontal memory of already generated, witnessed structure roots. */
    public static Result requestLandmark(ServerLevel level, BlockPos origin, ResourceLocation target) {
        var spec=WayfindingTargets.get(target);
        if (!level.getServer().isSameThread() || !WayfindingTargets.telescopeLandmark(target) || spec==null
                || !spec.dimension().equals(level.dimension()) || !level.getWorldBorder().isWithinBounds(origin))
            return unavailable(level,"landmark_context");
        var current=resolve(level,origin,target);
        if (current.status()==Status.ENTRANCE) return current;
        var state=LEVELS.computeIfAbsent(level,State::new);
        // A cached generated AREA can only be used after witnessing its genuine loaded root.
        // In particular, stale short-cache areas from an invalidated root never bypass the directory.
        if (current.status()==Status.AREA && confirmedStructure(current)) {
            var root=WayfindingTargets.loadedLandmarkRoot(level,target,current.position());
            if (root!=null) state.directory.observeLandmarkRoot(target,root.getPos().toLong(),current.position());
            else unindex(state,Key.forOrigin(target,origin));
        }
        var remembered=state.directory.closestLandmark(level,target,origin);
        if (remembered!=null) return remembered;
        return request(level,origin,target);
    }

    /** Queue one player-initiated request. Repeated requests in the same region coalesce. */
    public static Result request(ServerLevel level, BlockPos origin, ResourceLocation target) {
        var present = resolve(level, origin, target);
        // Only an explicit request may consult the one already loaded candidate, never passive map reads.
        if (candidateNowLoaded(level,present)) present = unavailable(level,"area_recheck");
        if (!present.evidence().equals("not_requested") && !present.evidence().equals("area_recheck")) return present;
        return enqueue(level,origin,target);
    }

    /** Only a real merchant visit can reserve a recovery of a shared out-of-range AREA
     * or another origin's bounded terminal miss. A miss at this exact origin
     * is not a new opportunity. Existing regional admission budget is unchanged. */
    public static long merchantRecoveryEpoch(){
        return surveyReady?SURVEY_EPOCH.get():-1;
    }
    public static boolean merchantRecoveryNeeded(ServerLevel level,BlockPos origin,ResourceLocation target){
        if(!level.getServer().isSameThread()||!surveyReady||!level.getWorldBorder().isWithinBounds(origin))return false;
        var spec=WayfindingTargets.get(target);var state=LEVELS.get(level);
        if(spec==null||!WayfindingTargets.isSurveyTarget(target)||!spec.dimension().equals(level.dimension())
                ||state==null||state.surveyEpoch!=SURVEY_EPOCH.get())return false;
        var cached=state.answers.get(Key.forOrigin(target,origin));
        if(cached==null||cached.origin().equals(origin))return false;
        var r=cached.result();
        long now=level.getGameTime();
        if(!level.dimension().equals(r.dimension()))return false;
        boolean foreignMiss=r.status()==Status.UNAVAILABLE&&cached.until()>=0
                &&("no_evidence_in_range".equals(r.evidence())||"survey_interrupted".equals(r.evidence()))
                &&(cached.until()>now||now-cached.until()<MERCHANT_REFRESH_TICKS-MISS_TICKS);
        boolean foreignArea=r.status()==Status.AREA
                &&(cached.until()>now||merchantAreaGrace(cached,now))
                &&!withinRange(origin,r.position())&&level.getWorldBorder().isWithinBounds(r.position())
                &&!state.directory.invalid(target,r.position());
        if(!foreignMiss&&!foreignArea)return false;
        var present=resolve(level,origin,target);
        return present.status()!=Status.ENTRANCE||!saleEntrance(level,target,present.position())
                &&nextKnownEntrance(level,origin,target,present.position()).isEmpty();
    }

    /** Read-only observation captured only by a real merchant click. Never retain a Job,
     * ServerLevel or mutable position in the menu. */
    public record MerchantForeignPending(BlockPos origin,long epoch,long observedAt,Object completionIdentity) {}
    public static @Nullable MerchantForeignPending merchantForeignPending(ServerLevel level,BlockPos origin,ResourceLocation target){
        if(!level.getServer().isSameThread()||!surveyReady||!WayfindingTargets.isSurveyTarget(target))return null;
        var state=LEVELS.get(level);var spec=WayfindingTargets.get(target);
        if(state==null||spec==null||!spec.dimension().equals(level.dimension())||state.surveyEpoch!=SURVEY_EPOCH.get())return null;
        var job=state.active.get(Key.forOrigin(target,origin));
        if(job==null||job.origin.equals(origin))return null;
        return new MerchantForeignPending(job.origin.immutable(),state.surveyEpoch,level.getGameTime(),job.completionIdentity);
    }
    /** A still-retained, real failure at the observed foreign origin, completed
     * after the click. No cache mutation, new query or inference from mere absence. */
    public static boolean merchantForeignFailure(ServerLevel level,BlockPos origin,ResourceLocation target,MerchantForeignPending observed){
        if(!level.getServer().isSameThread()||!surveyReady||observed.epoch()!=SURVEY_EPOCH.get()
                ||observed.observedAt()>level.getGameTime()||observed.origin().equals(origin)
                ||merchantRegionKey(observed.origin())!=merchantRegionKey(origin))return false;
        var state=LEVELS.get(level);if(state==null||state.surveyEpoch!=observed.epoch())return false;
        var key=Key.forOrigin(target,origin);if(state.active.containsKey(key))return false;
        var cached=state.answers.get(key);
        return cached!=null&&cached.until()>=0&&cached.until()-MISS_TICKS>=observed.observedAt()
                &&cached.completionIdentity()!=null&&cached.completionIdentity()==observed.completionIdentity()
                &&cached.origin().equals(observed.origin())&&cached.result().status()==Status.UNAVAILABLE
                &&("no_evidence_in_range".equals(cached.result().evidence())||"survey_interrupted".equals(cached.result().evidence()))
                &&merchantRecoveryNeeded(level,origin,target);
    }

    /** True only for a survey target with no native admission or cached answer in
     * this region. A queued ordinary warm target may choose its first origin;
     * an expired answer, an active task or a directory result never qualifies. */
    public static boolean merchantUnrequested(ServerLevel level,BlockPos origin,ResourceLocation target){
        if(!level.getServer().isSameThread()||!surveyReady||!level.getWorldBorder().isWithinBounds(origin)
                ||!WayfindingTargets.isSurveyTarget(target))return false;
        var spec=WayfindingTargets.get(target);if(spec==null||!spec.dimension().equals(level.dimension()))return false;
        var state=LEVELS.get(level);var key=Key.forOrigin(target,origin);
        if(state!=null&&(state.surveyEpoch!=SURVEY_EPOCH.get()||state.active.containsKey(key)||state.answers.containsKey(key)))return false;
        var present=resolve(level,origin,target);
        return present.status()==Status.UNAVAILABLE&&"not_requested".equals(present.evidence());
    }

    public static boolean merchantPending(ServerLevel level,BlockPos origin,ResourceLocation target){
        if(!level.getServer().isSameThread())return false;
        var state=LEVELS.get(level);
        if(state==null||state.surveyEpoch!=SURVEY_EPOCH.get())return false;
        var job=state.active.get(Key.forOrigin(target,origin));
        return job!=null&&job.origin.equals(origin);
    }

    /** A historical directory entrance can remain useful to its original chart
     * while blocking this sale. Never let that memory hide a fresh survey request. */
    public static Result requestMerchant(ServerLevel level,BlockPos origin,ResourceLocation target){
        return requestMerchant(level,origin,target,-1);
    }

    /** Recovery is reserved by the bounded explicit-visit scheduler, not passive lookups.
     * A foreign active job must finish before this exact origin can own a job. */
    public static Result requestMerchant(ServerLevel level,BlockPos origin,ResourceLocation target,long recoveryEpoch){
        boolean recovery=recoveryEpoch>=0;
        if(recovery&&(!level.getServer().isSameThread()||!level.getWorldBorder().isWithinBounds(origin)
                ||recoveryEpoch!=merchantRecoveryEpoch()||!WayfindingTargets.isSurveyTarget(target)))
            return unavailable(level,"merchant_recovery_stale");
        var present=resolve(level,origin,target);
        if(present.status()==Status.ENTRANCE&&saleEntrance(level,target,present.position()))
            return recovery?present:request(level,origin,target);
        boolean staleEntrance=present.status()==Status.ENTRANCE;
        if(staleEntrance){
            var next=nextKnownEntrance(level,origin,target,present.position());if(next.isPresent())return next.get();
        }
        var state=LEVELS.get(level);
        if(state==null||!surveyReady)return recovery?unavailable(level,"merchant_recovery_stale"):
                staleEntrance?present:request(level,origin,target);
        var key=Key.forOrigin(target,origin);
        var cached=state.answers.get(key);
        if(recovery){
            if(state.surveyEpoch!=recoveryEpoch)return unavailable(level,"merchant_recovery_stale");
            var active=state.active.get(key);
            if(active!=null)return unavailable(level,active.origin.equals(origin)?"pending":"merchant_origin_wait");
            var share=cachedMerchantSaleArea(level,origin,target);
            if(share!=null&&saleAnchor(level,target,share.surveyRoot(),share.position()))return share;
            if(merchantRecoveryNeeded(level,origin,target))return enqueue(level,origin,target);
            // The reservation may have waited behind ordinary work. A newer
            // own-origin answer, eviction or expired foreign proof cancels
            // this target's special admission, even if resolve now says
            // not_requested. Never fall through to ordinary discovery.
            return unavailable(level,"merchant_recovery_not_needed");
        }
        if(!staleEntrance)return request(level,origin,target);
        if(cached!=null&&cached.until()>level.getGameTime()&&cached.result().status()!=Status.ENTRANCE)
            return cached.result(); // retain real miss backoff/AREA or pending scout
        return enqueue(level,origin,target);
    }

    /** Read-only cue resolution. An old chart may stay on the wall even when its entrance
     * cannot currently be proven. Never let that memory hide a different, real survey result. */
    static Result currentLead(ServerLevel level,BlockPos origin,ResourceLocation target,Result first){
        if(first.status()==Status.UNAVAILABLE)return first;
        if(first.position()==null||!level.dimension().equals(first.dimension())
                ||level.isOutsideBuildHeight(first.position())||!level.getWorldBorder().isWithinBounds(first.position()))
            return unavailable(level,"invalid_lead");
        if(first.status()==Status.ENTRANCE){
            if(saleEntrance(level,target,first.position()))return first;
            var next=nextKnownEntrance(level,origin,target,first.position());if(next.isPresent())return next.get();
        }
        if(WayfindingTargets.isSurveyTarget(target)){
            var r=cachedSaleArea(level,origin,target);
            if(r!=null&&saleAnchor(level,target,r.surveyRoot(),r.position()))return r;
            return unavailable(level,"no_verified_lead");
        }
        return first.status()==Status.AREA?first:unavailable(level,"no_verified_lead");
    }

    /** A different chart must not leave the previous route armed while its new check is pending. */
    static void stopFieldFollow(ServerPlayer player){
        var state=LEVELS.get(player.serverLevel());
        if(state!=null)state.following.remove(player.getUUID());
    }

    /** One completion cue per explicit gesture from this player's most recent active survey.
     * Save only UUID and original item in the existing bounded job; retain no player, level or extra queue. */
    static void stopAwaitSense(ServerPlayer player){
        var state=LEVELS.get(player.serverLevel());if(state!=null)
            for(var pending:state.active.values())pending.sensing.remove(player.getUUID());
    }
    static boolean awaitSense(ServerPlayer player,BlockPos origin,ResourceLocation route,net.minecraft.world.item.ItemStack item){
        var state=LEVELS.get(player.serverLevel());if(state==null||item.isEmpty())return false;
        var job=state.active.get(Key.forOrigin(route,origin));if(job==null)return false;
        if(job.sensing.size()>=8)return false;
        job.sensing.put(player.getUUID(),new java.lang.ref.WeakReference<>(item));return true;
    }

    private static Result enqueue(ServerLevel level,BlockPos origin,ResourceLocation target){
        if(!level.getServer().isSameThread())return unavailable(level,"server_thread_only");
        var spec = WayfindingTargets.get(target);
        if(spec==null||!spec.dimension().equals(level.dimension()))return unavailable(level,"wrong_dimension");
        if (!level.getWorldBorder().isWithinBounds(origin)) return unavailable(level, "outside_border");
        var state = LEVELS.computeIfAbsent(level, State::new);
        refreshSurveyEpoch(state);
        // Backpressure is not a new terrain result. Keep the existing AREA anchor
        // and its chunk-load index intact until a search actually gets admitted.
        var key = Key.forOrigin(target, origin);
        // A still-valid cached AREA can be returned ahead of an active job by resolve().
        // If its candidate is now loaded, repeat requests must reuse that job rather than
        // replacing its active index while appending another copy to the queue.
        if (state.active.containsKey(key)) return unavailable(level, "pending");
        if (state.active.size() >= MAX_JOBS) return unavailable(level, "queue_full");
        var job = new Job(key, origin, spec);
        state.active.put(key, job);
        state.queue.addLast(job);
        return unavailable(level, "pending");
    }

    private static boolean candidateNowLoaded(ServerLevel level, Result result) {
        if (!"placement_candidate".equals(result.evidence()) && !"detached_corruption_plan".equals(result.evidence())
                && !"stored_corruption_site".equals(result.evidence())
                && !"detached_structure_plan".equals(result.evidence()) && !("stored_structure_site".equals(result.evidence())||"stored_verified_site".equals(result.evidence()))) return false;
        var pos = result.surveyRoot()==null ? new ChunkPos(result.position()) : new ChunkPos(result.surveyRoot());
        return level.getChunkSource().getChunkNow(pos.x,pos.z) != null;
    }

    private static void unindex(State state, Key key) {
        var removed = state.answers.remove(key);
        if (removed == null || !nearLoadCanImprove(removed.result())) return;
        var pos = removed.result().surveyRoot()==null ? new ChunkPos(removed.result().position()) : new ChunkPos(removed.result().surveyRoot());
        var keys = state.areaByChunk.get(pos.toLong());
        if (keys != null && keys.remove(key) && keys.isEmpty()) state.areaByChunk.remove(pos.toLong());
    }

    private static boolean nearLoadCanImprove(Result result) {
        return result.status() == Status.AREA && ("placement_candidate".equals(result.evidence())
                || "generated_structure_area".equals(result.evidence())
                || "detached_corruption_plan".equals(result.evidence()) || "stored_corruption_site".equals(result.evidence())
                || "detached_structure_plan".equals(result.evidence()) || ("stored_structure_site".equals(result.evidence())||"stored_verified_site".equals(result.evidence())));
    }

    private static void remember(State state, Key key, BlockPos origin, Result result, long until,Object completionIdentity) {
        unindex(state,key);
        if (state.answers.size() >= MAX_CACHE) unindex(state,state.answers.keySet().iterator().next());
        state.answers.put(key, new Cached(result, until, origin.immutable(),until>=0?completionIdentity:null));
        if (nearLoadCanImprove(result))
            state.areaByChunk.computeIfAbsent(result.surveyRoot()==null?new ChunkPos(result.position()).toLong():result.surveyRoot(), ignored -> new HashSet<>()).add(key);
    }

    @SubscribeEvent public static void arrived(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)
                || !level.getServer().isSameThread()) return;
        var state = LEVELS.get(level);
        var pos=chunk.getPos();
        // Only genuine server-side FULL root arrivals, bounded to the four registered Far Rift landmarks.
        if (level.dimension().location().equals(new ResourceLocation(Riftstrata.ID,"far_rift"))) {
            state = LEVELS.computeIfAbsent(level,State::new);
            for(var target:WayfindingTargets.TELESCOPE_LANDMARKS){
                var seen=WayfindingTargets.observeLandmark(level,target,chunk);
                if(seen!=null)state.directory.observeLandmarkRoot(target,pos.toLong(),seen.at());
            }
            WayfindingTargets.loadedDistrictMarker(level,chunk,state.directory);
        }
        if(state!=null && Level.OVERWORLD.equals(level.dimension()))
            for(var target:WayfindingTargets.SURVEY_TARGETS) if(state.directory.hasSurvey(target,pos.toLong())){
                var actual=WayfindingTargets.surveyObservation(level,target,chunk);
                if(actual!=null)state.directory.observeSurvey(target,pos.toLong(),actual);
                // A FULL root supersedes the old plan. An unsupported identity is inconclusive,
                // but unloading it must not make the contradicted plan chargeable again.
                var key=new SaleRoot(target,pos.toLong());
                var planned=state.currentSaleRoots.get(key);
                if(planned!=null&&(!Boolean.TRUE.equals(actual)||!planned.equals(WayfindingTargets.liveSaleAnchor(level,target,chunk))))
                    state.currentSaleRoots.remove(key);
            }
        if (state == null || state.areaByChunk.isEmpty()) return;
        long now=level.getGameTime();
        // This only drops confidence in stale coarse results. It does not request, inspect or generate any chunk.
        for (int x=pos.x-1; x<=pos.x+1; x++)
            for (int z=pos.z-1; z<=pos.z+1; z++) {
                var matches=state.areaByChunk.get(ChunkPos.asLong(x,z));
                if (matches == null) continue;
                for (var key:matches) {
                    var previous=state.answers.get(key);
                    if (previous != null && (previous.until() > now || merchantAreaGrace(previous,now)))
                        state.answers.put(key,new Cached(previous.result(),AREA_RECHECK,previous.origin(),null));
                }
            }
    }

    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        var state = LEVELS.get(level);
        if(state==null)return;
        refreshSurveyEpoch(state);
        state.abyssInFlight.removeIf(WayfindingTargets.AbyssScan::reclaimable);
        if(state.queue.isEmpty() && state.recheck.isEmpty() && state.crystalObservation==null)return;
        long begin = System.nanoTime();
        var edited = state.recheck.pollFirst();
        if (edited != null) revalidate(level,state,edited);
        if (System.nanoTime() - begin >= MAX_WORK_NANOS) return;
        // At most one close, explicit-follow observation; no per-chunk crystal scanning.
        var observation = state.crystalObservation;
        if (observation != null) {
            state.crystalObservation = null;
            observeCrystal(level,state,observation);
            if (System.nanoTime() - begin >= MAX_WORK_NANOS) return;
        }
        for (int count = observation == null ? 0 : 1; count < WORK_PER_TICK && !state.queue.isEmpty(); count++) {
            var job = state.queue.removeFirst();
            // A detached native structure plan can be more expensive than a normal
            // cache check. At most one such step every four level ticks, in the
            // existing queue; never search or read metadata inside a trade action.
            boolean surveySlot = WayfindingTargets.surveyId(job.target)!=null
                && job.step >= (LOCAL_RADIUS*2+1)*(LOCAL_RADIUS*2+1);
            if (surveySlot && Math.floorMod(level.getGameTime(),4)!=0) {
                state.queue.addLast(job); continue;
            }
            if (step(level, state, job)) {
                job.detachAbyssScan();
                state.active.remove(job.key);
                var answer = job.best == null ? unavailable(level, job.target.feature() ? "feature_no_fixed_entrance" : job.unresolvedSurvey ? "survey_interrupted" : "no_evidence_in_range") : job.best;
                if (answer.surveyRoot()!=null) {
                    var survey=WayfindingTargets.surveyId(job.target);
                    if (!rememberSurvey(level,survey,answer.surveyRoot()))answer=unavailable(level,"survey_interrupted");
                    else if(surveyReady&&state.surveyEpoch==SURVEY_EPOCH.get()
                            && WayfindingTargets.exactSaleEvidence(job.target,answer.evidence())
                            && state.currentSaleRoots.size()<4096){
                        // A detached answer can finish after its root has already arrived.
                        var pos=new ChunkPos(answer.surveyRoot());
                        var live=level.getChunkSource().getChunkNow(pos.x,pos.z);
                        if(live==null||answer.position().equals(WayfindingTargets.liveSaleAnchor(level,survey,live)))
                            state.currentSaleRoots.put(new SaleRoot(survey,answer.surveyRoot()),answer.position());
                        else answer=unavailable(level,"survey_interrupted");
                    }
                }
                int life = switch (answer.status()) {
                    case ENTRANCE -> POSITIVE_TICKS;
                    case AREA -> AREA_TICKS;
                    case UNAVAILABLE -> MISS_TICKS;
                };
                if (answer.status() == Status.ENTRANCE) {
                    state.directory.note(job.key.target(),answer.position(),answer.evidence(),false);
                } else if (isTelescopeLandmark(job) && answer.status()==Status.AREA && confirmedStructure(answer)) {
                    var root=WayfindingTargets.loadedLandmarkRoot(level,job.key.target(),answer.position());
                    if (root!=null) state.directory.observeLandmarkRoot(job.key.target(),root.getPos().toLong(),answer.position());
                }
                // A placement candidate may become FULL during the same distributed lookup, before its
                // ChunkEvent can invalidate the not-yet-indexed answer. Publish just the recheck signal.
                remember(state, job.key, job.origin, answer, candidateNowLoaded(level,answer) ? AREA_RECHECK : level.getGameTime() + life,job.completionIdentity);
                if(!job.sensing.isEmpty()){
                    var safe=currentLead(level,job.origin,job.key.target(),answer);
                    for(var e:job.sensing.entrySet()){
                        var viewer=level.getPlayerByUUID(e.getKey());
                        if(viewer instanceof ServerPlayer sp&&sp.isAlive()&&!sp.isSpectator()
                                &&horizontalDistance(sp.blockPosition(),job.origin)<=256L*256L)
                            SummonSensing.deliver(sp,job.key.target(),e.getValue().get(),safe);
                    }
                }
            } else state.queue.addLast(job);
            if (surveySlot || System.nanoTime() - begin >= MAX_WORK_NANOS) break;
        }
    }

    /** Called when the player accepts a free, in-world area clue. No new task UI or background search. */
    public static void follow(ServerPlayer player, ResourceLocation target) { followSite(player,target,null,null); }
    static void followArea(ServerPlayer player,ResourceLocation target,@Nullable Long root){followSite(player,target,null,root);}
    static void followEntrance(ServerPlayer player,ResourceLocation target,BlockPos door){followSite(player,target,door,null);}
    private static void followSite(ServerPlayer player,ResourceLocation target,@Nullable BlockPos door,@Nullable Long root){
        if(!player.isAlive()||player.isCreative()||player.isSpectator()||player instanceof net.minecraftforge.common.util.FakePlayer)return;
        var l = player.serverLevel();
        var t = WayfindingTargets.get(target);
        if (!l.getServer().isSameThread() || t == null || !l.dimension().equals(t.dimension())
                || t.structure() == null && !WayfindingTargets.crystal(t)) return;
        var state = LEVELS.computeIfAbsent(l,State::new);
        if (state.following.size() >= 64 && !state.following.containsKey(player.getUUID()))
            state.following.remove(state.following.keySet().iterator().next());
        state.following.put(player.getUUID(), new Follow(target, l.getGameTime() + FOLLOW_TICKS,null,null,door==null?null:door.immutable(),Long.MIN_VALUE,root));
    }

    /** The extended exterior gate can be beyond the ordinary 48-block threshold sample.
     * A fresh in-air reading checks only the exact chart, player footing and actual same-root route. */
    static boolean readTownGate(ServerPlayer player,ResourceLocation target,BlockPos at,@Nullable Long root){
        var level=player.serverLevel();
        if(player.isCreative()||!Level.OVERWORLD.equals(level.dimension())||!level.getServer().isSameThread())return false;
        var crossing=BadlandsMapRoute.nearbyCrossing(level,at,root,player.blockPosition());
        if(crossing==null)return false;
        boolean trusted=player.onGround()&&crossing.standing()&&(root==null
                ?saleEntrance(level,target,at):knownSurvey(level,target,root));
        var seen=trusted?observedOverworldSite(level,target,at,crossing.root()):null;
        if(seen==null||seen.status()!=Status.ENTRANCE){
            player.displayClientMessage(net.minecraft.network.chat.Component.translatableWithFallback(
                    "riftstrata.wayfinding.field.gate_uncertain","Return to dry ground."),true);
            return true;
        }
        LEVELS.get(level).directory.note(target,at,seen.evidence(),false);
        followSite(player,target,at,crossing.root());
        var action=crossing.open()?net.minecraft.network.chat.Component.translatableWithFallback(
                "riftstrata.wayfinding.field.gate_open","Pass the open gate. Follow the red sandstone.")
                :net.minecraft.network.chat.Component.translatableWithFallback(
                "riftstrata.wayfinding.field.gate_closed","Open the gate by hand. Follow the red sandstone.");
        DirectionCue.visibleTrace(player,crossing.gate(),action,net.minecraft.core.particles.ParticleTypes.END_ROD);
        return true;
    }

    static boolean marineSurveyTarget(ResourceLocation target){
        return new ResourceLocation(Riftstrata.ID,"deep_sea_trench").equals(target);
    }

    /** The marine survey marks the authored district center, not the surface buoy.
     * Read the actual route of precisely its resident native root without changing the held map. */
    private static boolean readMarineSurveyDoor(ServerPlayer player,ResourceLocation target,BlockPos anchor,long root){
        var level=player.serverLevel();
        if(!level.getServer().isSameThread()||!Level.OVERWORLD.equals(level.dimension())||player.isCreative()
                ||player.isSpectator()||player.connection==null||!player.connection.isAcceptingMessages())return false;
        var chunk=new ChunkPos(root);
        if(level.getChunkSource().getChunkNow(chunk.x,chunk.z)==null
                ||!knownSurvey(level,target,root)||!saleAnchor(level,target,root,anchor))return false;
        var type=WayfindingTargets.get(target);
        var seen=WayfindingTargets.loadedForRoot(level,type,chunk.x,chunk.z,player.blockPosition(),root);
        if(seen==null||seen.status()!=Status.ENTRANCE||seen.position()==null
                ||!"verified_abyss_breathing_route".equals(seen.evidence())||!level.dimension().equals(seen.dimension()))return false;
        var buoy=seen.position();
        if(level.isOutsideBuildHeight(buoy)||!level.getWorldBorder().isWithinBounds(buoy)
                ||!MarineEntranceRoute.readingRange("deep_sea_trench",buoy,player.blockPosition()))return false;
        var cue=WayfindingTargets.fieldDoorCue(player,"deep_sea_trench",buoy,root);
        if(cue==null)return false;
        DirectionCue.visibleTrace(player,cue.position(),net.minecraft.network.chat.Component.translatable(
                "riftstrata.summon_sensing."+cue.key()),net.minecraft.core.particles.ParticleTypes.GLOW);
        return true;
    }

    static boolean complexSurveyTarget(ResourceLocation target){
        return new ResourceLocation(Riftstrata.ID,"expansion_mine").equals(target)
                ||new ResourceLocation(Riftstrata.ID,"ancient_waystation").equals(target);
    }

    /** Modern complex surveys mark a fixed north/sorting area, not every real gate.
     * Recheck the same resident native root and issue only its witnessed physical route cue. */
    private static boolean readComplexSurveyDoor(ServerPlayer player,ResourceLocation target,BlockPos anchor,long root){
        var level=player.serverLevel();
        if(!level.getServer().isSameThread()||!Level.OVERWORLD.equals(level.dimension())||player.isCreative()
                ||player.isSpectator()||player.connection==null||!player.connection.isAcceptingMessages())return false;
        var chunk=new ChunkPos(root);
        if(level.getChunkSource().getChunkNow(chunk.x,chunk.z)==null
                ||!knownSurvey(level,target,root)||!saleAnchor(level,target,root,anchor))return false;
        boolean mine="expansion_mine".equals(target.getPath());
        var type=WayfindingTargets.get(target);
        var seen=WayfindingTargets.loadedForRoot(level,type,chunk.x,chunk.z,player.blockPosition(),root);
        if(seen==null||seen.status()!=Status.ENTRANCE||seen.position()==null
                ||!(mine?"verified_mine":"verified_ancient").equals(seen.evidence())
                ||!level.dimension().equals(seen.dimension()))return false;
        var door=seen.position();
        if(level.isOutsideBuildHeight(door)||!level.getWorldBorder().isWithinBounds(door)
                ||!MarineEntranceRoute.readingRange(target.getPath(),door,player.blockPosition()))return false;
        var cue=WayfindingTargets.fieldDoorCue(player,target.getPath(),door,root);
        if(cue==null)return false;
        DirectionCue.visibleTrace(player,cue.position(),net.minecraft.network.chat.Component.translatable(
                "riftstrata.summon_sensing."+cue.key()),mine?net.minecraft.core.particles.ParticleTypes.END_ROD:
                net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK);
        return true;
    }

    /** A paid survey may meet its actual gate before the next 40-tick sample, or after a restart.
     * Recheck that exact resident anchor AND its original root. Never promote a chart or a nearby twin. */
    static boolean readSurveyDoor(ServerPlayer player,ResourceLocation target,BlockPos at,long root){
        if(marineSurveyTarget(target))return readMarineSurveyDoor(player,target,at,root);
        if(complexSurveyTarget(target)&&WayfindingTargets.currentComplexSurveyRoot(player.serverLevel(),target,root))
            return readComplexSurveyDoor(player,target,at,root);
        var level=player.serverLevel();
        var origin=player.blockPosition();
        if(player.isCreative()||horizontalDistance(origin,at)>48L*48||origin.distSqr(at)>72L*72
                ||!knownSurvey(level,target,root))return false;
        var seen=observedOverworldSite(level,target,at,root);
        if(seen==null||seen.status()!=Status.ENTRANCE)return false;
        var state=LEVELS.get(level);
        state.directory.note(target,at,seen.evidence(),false);
        if(arrivalFooting(origin,at,player.onGround(),player.isInWater(),player.onClimbable())){
            state.following.remove(player.getUUID());
            atThreshold(player,target,at);
        }else{
            followSite(player,target,at,root);
            arrivalCue(player,target,at);
        }
        return true;
    }

    @SubscribeEvent public static void loaded(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) LEVELS.computeIfAbsent(level,State::new);
    }

    @SubscribeEvent public static void playerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        var level = player.serverLevel();
        var state = LEVELS.get(level);
        if (state == null || state.following.isEmpty()) return;
        var follow = state.following.get(player.getUUID());
        if (follow == null) return;
        if (level.getGameTime() >= follow.until()) {
            state.following.remove(player.getUUID());
            return;
        }
        var target = follow.target();
        var t = WayfindingTargets.get(target);
        var origin = player.blockPosition();
        if(player.isCreative()||player.isSpectator()||!player.isAlive()||player instanceof net.minecraftforge.common.util.FakePlayer){
            state.following.remove(player.getUUID());return;
        }
        if(follow.door()!=null){
            // Keep an explicit destination when somebody merely travels over it or stands on the roof.
            // Cheap position comparison each tick; no repeated survey while travelling.
            var at=follow.door();
            if(!arrivalFooting(origin,at,player.onGround(),player.isInWater(),player.onClimbable()))return;
            // On a temporarily obstructed door, bound resident structure/route checks to one each second.
            long now=level.getGameTime();if(now<follow.nextCheck()&&follow.nextCheck()-now<=20)return;
            var current=observedOverworldSite(level,target,at,follow.root());
            if(current!=null&&current.status()==Status.ENTRANCE){
                state.following.remove(player.getUUID());atThreshold(player,target,at);
            }else state.following.put(player.getUUID(),new Follow(target,follow.until(),null,null,at,now+20,follow.root()));
            return;
        }
        if (WayfindingTargets.crystal(t)) {
            if ((player.tickCount + player.getId()) % 5 != 0 || player.isSpectator()
                    || player instanceof net.minecraftforge.common.util.FakePlayer) return;
            var mouth = CrystalEntranceWitness.approachAnchor(origin);
            var position = player.position();
            var previous = follow.lastCrystalSample();
            // A remote jump or idle pause at a newly teleported position is not walking to a mouth.
            // Minimal movement is sufficient; fast movement still cannot bypass physical terrain checks.
            double movement = previous == null ? 0 : position.distanceToSqr(previous);
            var attempted = mouth != null && mouth.equals(follow.lastCrystalApproach()) ? mouth : null;
            state.following.put(player.getUUID(),new Follow(target,follow.until(),attempted,position,null,Long.MIN_VALUE,follow.root()));
            if (state.crystalObservation == null && mouth != null && attempted == null
                    && movement >= 0.0064 && movement <= 10.5625)
                state.crystalObservation = new CrystalObservation(player,target,mouth);
            return;
        }
        if ((player.tickCount + player.getId()) % 40 != 0) return;
        var result=WayfindingTargets.loadedForRoot(level,t,origin.getX()>>4,origin.getZ()>>4,origin,follow.root());
        if (result != null && result.status() == Status.ENTRANCE
                && horizontalDistance(origin,result.position()) <= 48L * 48) {
            state.directory.note(target,result.position(),result.evidence(),false);
            state.following.put(player.getUUID(),new Follow(target,follow.until(),null,null,result.position(),Long.MIN_VALUE,follow.root()));
            if(arrivalFooting(origin,result.position(),player.onGround(),player.isInWater(),player.onClimbable())){
                state.following.remove(player.getUUID());atThreshold(player,target,result.position());
            }else arrivalCue(player,target,result.position());
        }
    }

    static boolean arrivalFooting(BlockPos feet,BlockPos door,boolean ground,boolean swimming,boolean climbing){
        return feet.getX()==door.getX()&&feet.getZ()==door.getZ()
                &&(ground&&feet.getY()==door.getY()||(swimming||climbing)&&Math.abs((long)feet.getY()-door.getY())<=1);
    }
    private static void atThreshold(ServerPlayer player,ResourceLocation target,BlockPos at){
        var route=VillageWayfinding.routeFor(target);if(route==null)return;
        if(target.getPath().equals("lost_village")&&SummonSensing.traceApproach(player,target.getPath(),at))return;
        var hazard=SummonSensing.purpleHazard(player,target.getPath(),at);
        if(hazard!=null){
            DirectionCue.visibleTrace(player,at,hazard,net.minecraft.core.particles.ParticleTypes.REVERSE_PORTAL);
            return;
        }
        if(target.getPath().equals("wild_badlands_settlement")){
            var approach=BadlandsMapRoute.cartApproach(player.serverLevel(),at);
            if(approach!=null){
                var action=net.minecraft.network.chat.Component.translatableWithFallback(
                        "riftstrata.wayfinding.field.town_cart","Climb the cart steps and open the chest.");
                DirectionCue.visibleTrace(player,approach,action,net.minecraft.core.particles.ParticleTypes.END_ROD);
                return;
            }
        }
        var key=target.getPath().equals("deep_sea_trench")?"at_water_threshold":"at_threshold";
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("riftstrata.wayfinding.field."+key,
                net.minecraft.network.chat.Component.translatable(route.shortKey())),true);
    }

    private static void observeCrystal(ServerLevel level,State state,CrystalObservation observation) {
        var player = observation.player();
        var follow = state.following.get(player.getUUID());
        if (follow == null || level.getGameTime() >= follow.until() || !follow.target().equals(observation.target())
                || player.isRemoved() || !player.isAlive() || player.serverLevel() != level
                || !observation.at().equals(CrystalEntranceWitness.approachAnchor(player.blockPosition()))) return;
        state.following.put(player.getUUID(),new Follow(follow.target(),follow.until(),observation.at(),player.position(),null,Long.MIN_VALUE,follow.root()));
        var entrance = CrystalEntranceWitness.observe(level,player.blockPosition());
        if (entrance != null) {
            state.directory.note(observation.target(),entrance,"verified_crystal_mouth",false);
            if(arrivalFooting(player.blockPosition(),entrance,player.onGround(),player.isInWater(),player.onClimbable())){
                state.following.remove(player.getUUID());atThreshold(player,observation.target(),entrance);
            }else state.following.put(player.getUUID(),new Follow(follow.target(),follow.until(),null,null,entrance,Long.MIN_VALUE,follow.root()));
        }
    }

    /** A new wrapped cartographer cache must still be the actual original native structure marker. */
    public static boolean nativeCartographerCache(ServerLevel level,BlockPos at){return LostVillageMapRoute.cartographerSource(level,at);}

    /** Only the four authored, generated reward barrels can start the two deep adventure links. */
    public static boolean nativeDeepRecordSource(ServerLevel level,BlockPos at,ResourceLocation table){
        return WayfindingTargets.deepRecordSource(level,at,table);
    }

    /** Read-only local state guard for optional passive first landmark cues. */
    public static boolean hasActiveFollow(ServerPlayer player) {
        var state=LEVELS.get(player.serverLevel());
        var follow=state==null?null:state.following.get(player.getUUID());
        return follow!=null&&player.serverLevel().getGameTime()<follow.until();
    }

    /** Complete only the player's explicit follow; the accepted native proof is already in the directory. */
    private static void arrivalCue(ServerPlayer player, ResourceLocation target,BlockPos at) {
        var spec=WayfindingTargets.get(target);
        if (spec==null || player.isRemoved() || !player.isAlive() || player.isCreative() || player.isSpectator()
                || player instanceof net.minecraftforge.common.util.FakePlayer
                || !player.serverLevel().dimension().equals(spec.dimension())
                || horizontalDistance(player.blockPosition(),at)>48L*48
                || player.blockPosition().distSqr(at)>72L*72) return;
        var route=VillageWayfinding.routes().stream().filter(r->r.target().equals(target)).findFirst();
        if(route.isEmpty())return;
        if(SummonSensing.traceApproach(player,target.getPath(),at))return;
        DirectionCue.point(player,at,net.minecraft.network.chat.Component.translatable("riftstrata.summon_sensing.entrance",
                net.minecraft.network.chat.Component.translatable(route.get().shortKey())),net.minecraft.core.particles.ParticleTypes.END_ROD);
    }

    @SubscribeEvent public static void movedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var oldLevel = player.getServer().getLevel(event.getFrom());
        if (oldLevel == null) return;
        var state = LEVELS.get(oldLevel);
        if (state != null){state.following.remove(player.getUUID());for(var job:state.active.values())job.sensing.remove(player.getUUID());}
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var state = LEVELS.get(player.serverLevel());
        if (state != null){state.following.remove(player.getUUID());for(var job:state.active.values())job.sensing.remove(player.getUUID());}
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level){
            var removed=LEVELS.remove(level);
            if(removed!=null){
                removed.active.values().forEach(Job::detachAbyssScan);
                // The native level closes its own IOWorker. Detach all level state;
                // outstanding native scans carry only their selective NBT visitor.
                removed.abyssInFlight.clear();
            }
        }
    }

    @SubscribeEvent public static void broken(BlockEvent.BreakEvent event) {
        if (!event.isCanceled() && event.getLevel() instanceof ServerLevel level) invalidate(level, event.getPos());
    }
    @SubscribeEvent public static void placed(BlockEvent.EntityPlaceEvent event) {
        if (!event.isCanceled() && event.getLevel() instanceof ServerLevel level) invalidate(level, event.getPos());
    }

    private static void invalidate(ServerLevel level, BlockPos pos) {
        var state = LEVELS.get(level);
        if (state == null) return;
        for (var target : WayfindingTargets.withEntrances(level.dimension())) {
            for (var at : state.directory.near(target,pos)) {
                var known = new Anchor(target,at);
                state.recentChecks.remove(known);
                if (state.recheck.size() < MAX_JOBS && !state.recheck.contains(known)) state.recheck.addLast(known);
            }
        }
        state.answers.entrySet().removeIf(x -> {
            BlockPos at = x.getValue().result().position();
            if (x.getValue().result().status() != Status.ENTRANCE || at == null || at.distSqr(pos) > 100)
                return false;
            var anchor = new Anchor(x.getKey().target(), at);
            if (state.recheck.size() < MAX_JOBS && !state.recheck.contains(anchor)) state.recheck.addLast(anchor);
            return true;
        });
    }

    private static boolean step(ServerLevel level, State state, Job job) {
        // Look at nearby loaded chunks only. Never touch absent chunks, including referenced roots.
        int localSide = LOCAL_RADIUS * 2 + 1, localCount = localSide * localSide;
        if (job.target.structure() == null) localCount = 0;
        if(WayfindingTargets.surveyId(job.target)!=null&&!surveyReady){job.unresolvedSurvey=true;return true;}
        if(job.storedOuterRingStarted>=0 && level.getGameTime()-job.storedOuterRingStarted>=STORED_OUTER_RING_TICKS){
            job.unresolvedSurvey=true;
            job.detachAbyssScan();
            return true;
        }
        if(job.abyssScan!=null){
            var scan=job.abyssScan;
            // The deadline spans both preflight and native phases. A timed-out
            // request can complete naturally but never gets a later native dispatch.
            if(level.getGameTime()-scan.startedTick()>=(scan.planningStarted?1200:120)){
                job.unresolvedSurvey=true;
                // A completed absence whose plan never entered the worker is
                // one unresolved candidate, not an outstanding I/O timeout.
                // Retire this exact slot at its original deadline; never
                // extend it, publish an answer from it, or restart the slot.
                boolean missedPlanSlot=scan.expiredPlanWait();
                job.detachAbyssScan();
                return !missedPlanSlot||distantComplete(job,job.step-1-localCount);
            }
            if(!scan.future().isDone())return false;
            if(WayfindingTargets.advanceAbyssScan(level,job.target,scan))
                return false; // same owned slot, a second server-thread survey phase
            var lead=WayfindingTargets.finishAbyssScan(level,job.target,job.origin,scan);
            job.unresolvedSurvey|=scan.unresolved;
            job.detachAbyssScan();
            if(lead!=null && horizontalDistance(job.origin,lead.position())<=(long)MAX_RANGE*MAX_RANGE)
                offer(job,lead);
            return distantComplete(job,job.step-1-localCount);
        }
        int i = job.step++;
        if (i < localCount) {
            int[] offset = ringOffset(i);
            var probe = WayfindingTargets.loaded(level, job.target, SectionPos.blockToSectionCoord(job.origin.getX()) + offset[0],
                    SectionPos.blockToSectionCoord(job.origin.getZ()) + offset[1], job.origin);
            offer(job, probe);
            // Stop expanding at the first near, positively validated entrance.
            if (job.best != null && job.best.status() == Status.ENTRANCE) return true;
            return false;
        }
        int distant = i - localCount;
        if (job.target.feature()) {
            offer(job, WayfindingTargets.featureLead(level, job.target, job.origin));
            return true;
        }
        if (distant == 0 && job.best != null) return true; // genuine generated area outranks a prediction
        if (distant >= 25) {
            // Extend only an unresolved stored-only search. The original near-ring
            // positive, detached planning and telescope behavior remain unchanged.
            if (!WayfindingTargets.storedOnlySurvey(job.target) || distant >= 49) return true;
            if (distant == 25) {
                if (job.best != null) return true;
                job.storedOuterRingStarted = level.getGameTime();
            }
        }
        int offsetIndex=distant;
        if(distant>0&&WayfindingTargets.genericSurvey(job.target)){
            int first=distant<=8?1:9,last=distant<=8?8:24;
            if(distant==first)job.genericSurveyOrder=WayfindingTargets.genericSurveyRingOrder(level,job.target,job.origin,first,last);
            if(job.genericSurveyOrder!=null)offsetIndex=job.genericSurveyOrder[distant-first];
        }
        int[] offset = ringOffset(offsetIndex);
        if(WayfindingTargets.surveyId(job.target)!=null && state.abyssInFlight.size()>=MAX_JOBS){
            job.unresolvedSurvey=true;return true;} // ordinary bounded result/miss; never dispatch a seventh native read
        var lead = WayfindingTargets.potential(level, job.target, job.origin, offset[0], offset[1],job.best,scan->{
            state.abyssInFlight.add(scan);
            job.abyssScan=scan;
        });
        if(job.abyssScan!=null)return false; // one launch, poll this exact candidate on a future survey slot
        if (lead != null && horizontalDistance(job.origin, lead.position()) <= (long)MAX_RANGE * MAX_RANGE) {
            offer(job, lead);
        }
        // Rank nearby lattice points. N4 cannot use an unconfirmed area, so it may
        // finish the existing second ring looking for a real, currently loaded root.
        return distantComplete(job, distant);
    }

    /** First-ready admission within the existing bounded roster; never enqueue
     * a native task or inspect world data here. A true return is only permission
     * to attempt the original guarded submission, not proof of target validity. */
    static boolean planTurn(ServerLevel level,WayfindingTargets.AbyssScan request){
        var state=LEVELS.get(level);
        if(state==null||!surveyReady||state.surveyEpoch!=SURVEY_EPOCH.get()
                ||!state.abyssInFlight.contains(request))return false;
        long now=level.getGameTime();
        WayfindingTargets.AbyssScan first=null;
        for(var scan:state.abyssInFlight){
            // Detached/completed native tasks retain their old ownership until
            // reclaimable. Only attached, ready and currently eligible waiters
            // can arbitrate a new submission. Ties retain insertion order.
            if(!scan.readyPlanWait()||scan.nextPlanAttemptTick>now||now-scan.startedTick()>=120)continue;
            if(first==null||scan.planReadyTick<first.planReadyTick)first=scan;
        }
        return first==request;
    }

    private static boolean distantComplete(Job job, int distant) {
        if (distant == 48 && WayfindingTargets.storedOnlySurvey(job.target)) return true;
        return job.best != null && (job.best.status() == Status.ENTRANCE || distant == 24
                || distant == 8 && (!isTelescopeLandmark(job) || confirmedStructure(job.best)));
    }

    static int[] ringOffset(int index) {
        if (index == 0) return new int[]{0, 0};
        int ring = 1;
        while (index >= (2 * ring + 1) * (2 * ring + 1)) ring++;
        int k = index - (2 * ring - 1) * (2 * ring - 1), side = 2 * ring;
        if (k < side) return new int[]{-ring + k, -ring};
        if (k < 2 * side) return new int[]{ring, -ring + k - side};
        if (k < 3 * side) return new int[]{ring - k + 2 * side, ring};
        return new int[]{-ring, ring - k + 3 * side};
    }

    static boolean withinRange(BlockPos a, BlockPos b) {
        return horizontalDistance(a,b)<=(long)MAX_RANGE*MAX_RANGE;
    }

    static long horizontalDistance(BlockPos a, BlockPos b) {
        long x = (long)a.getX() - b.getX(), z = (long)a.getZ() - b.getZ();
        return x * x + z * z;
    }

    // Only the explicit survey routes use site surveys. This is loaded-only
    // validation of previously witnessed/planned roots; never a terrain lookup.
    public static boolean surveyUsable(ServerLevel level,ResourceLocation target,long root) {
        if(!WayfindingTargets.isSurveyTarget(target) || !level.getServer().isSameThread() || !Level.OVERWORLD.equals(level.dimension())
                || !level.getServer().getWorldData().worldGenOptions().generateStructures()) return false;
        var pos=new ChunkPos(root);
        var site=new BlockPos(pos.getMiddleBlockX(),64,pos.getMiddleBlockZ());
        if(level.isOutsideBuildHeight(site) || !level.getWorldBorder().isWithinBounds(site)) return false;
        var state=LEVELS.get(level);
        if(state==null || !state.directory.surveyUsable(target,root)) return false;
        var c=level.getChunkSource().getChunkNow(pos.x,pos.z);
        if(c==null) return true;
        var actual=WayfindingTargets.surveyObservation(level,target,c);
        if(actual!=null&&state.directory.hasSurvey(target,root))state.directory.observeSurvey(target,root,actual);
        if(!Boolean.TRUE.equals(actual))state.currentSaleRoots.remove(new SaleRoot(target,root));
        return Boolean.TRUE.equals(actual) && state.directory.surveyUsable(target,root);
    }

    static boolean rememberSurvey(ServerLevel level,ResourceLocation target,long root) {
        var state=LEVELS.get(level);
        if(state==null || !surveyUsable(level,target,root)) return false;
        return state.directory.rememberSurvey(target,root);
    }

    public static boolean knownSurvey(ServerLevel level,ResourceLocation target,long root) {
        var state=LEVELS.get(level);
        return state!=null && state.directory.hasSurvey(target,root) && surveyUsable(level,target,root);
    }

    /** Purchase boundary only. Native live root evidence supersedes stale speculation;
     * an unloaded historical Boolean row never authorizes new payment by itself. */
    public static boolean saleSurvey(ServerLevel level,ResourceLocation target,long root){
        if(!surveyReady||!knownSurvey(level,target,root))return false;
        var state=LEVELS.get(level);
        if(state==null||state.surveyEpoch!=SURVEY_EPOCH.get())return false;
        var pos=new ChunkPos(root);
        var loaded=level.getChunkSource().getChunkNow(pos.x,pos.z);
        if(loaded!=null)return true; // knownSurvey rechecked the same FULL root this call.
        return state.currentSaleRoots.containsKey(new SaleRoot(target,root));
    }

    /** No map allocation or disk lookup here. Legacy center markers remain valid;
     * a non-centre chart must match the exact target, root and source anchor. */
    public static boolean saleAnchor(ServerLevel level,ResourceLocation target,long root,BlockPos site){
        return saleAnchor(level,target,root,site,false);
    }
    static boolean saleAnchor(ServerLevel level,ResourceLocation target,long root,BlockPos site,boolean legacyMidpoint){
        if(level.isOutsideBuildHeight(site)||!level.getWorldBorder().isWithinBounds(site)
                ||!saleSurvey(level,target,root)||isInvalidated(level,target,site))return false;
        var pos=new ChunkPos(root);
        if(legacyMidpoint&&site.getX()==pos.getMiddleBlockX()&&site.getY()==64&&site.getZ()==pos.getMiddleBlockZ())return true;
        var loaded=level.getChunkSource().getChunkNow(pos.x,pos.z);
        if(loaded!=null){
            var actual=WayfindingTargets.liveSaleAnchor(level,target,loaded);
            if(site.equals(actual))return true;
            LEVELS.get(level).currentSaleRoots.remove(new SaleRoot(target,root),site);
            return false;
        }
        return site.equals(LEVELS.get(level).currentSaleRoots.get(new SaleRoot(target,root)));
    }
    @Nullable static Result cachedSaleArea(ServerLevel level,BlockPos origin,ResourceLocation target){
        var state=LEVELS.get(level);
        if(state==null||state.surveyEpoch!=SURVEY_EPOCH.get())return null;
        var cached=state.answers.get(Key.forOrigin(target,origin));
        if(cached==null||cached.until()<=level.getGameTime())return null;
        var r=cached.result();
        return r.status()==Status.AREA&&r.surveyRoot()!=null&&exactSaleArea(level,target,r)?r:null;
    }
    // A sale-only grace ends at the existing merchant refresh duration from
    // the exact result's publication (AREA expiry already includes AREA_TICKS).
    // The ordinary navigation TTL is unchanged. A neighbouring FULL arrival
    // marks the same AREA_RECHECK sentinel throughout this extended window.
    private static boolean merchantAreaGrace(@Nullable Cached cached,long now){
        if(cached==null||cached.until()<0||cached.until()>now
                ||cached.result().status()!=Status.AREA||cached.result().surveyRoot()==null)return false;
        return now-cached.until()<MERCHANT_REFRESH_TICKS-AREA_TICKS;
    }

    /** Reuse only a same-epoch exact native root during the bounded merchant
     * grace. Do not survey or resurrect an active or near-load recheck.
     * The merchant must still call saleAnchor at preview, issuance and checkout. */
    @Nullable static Result cachedMerchantSaleArea(ServerLevel level,BlockPos origin,ResourceLocation target){
        if(!level.getServer().isSameThread()||!surveyReady||!Level.OVERWORLD.equals(level.dimension()))return null;
        var state=LEVELS.get(level);
        if(state==null||state.surveyEpoch!=SURVEY_EPOCH.get())return null;
        var current=cachedSaleArea(level,origin,target);
        if(current!=null)return level.dimension().equals(current.dimension())&&withinRange(origin,current.position())?current:null;
        var key=Key.forOrigin(target,origin);
        var cached=state.answers.get(key);
        if(!merchantAreaGrace(cached,level.getGameTime())||state.active.containsKey(key))return null;
        var r=cached.result();
        if(!level.dimension().equals(r.dimension())||!withinRange(origin,r.position())
                ||!r.position().equals(state.currentSaleRoots.get(new SaleRoot(target,r.surveyRoot())))
                ||!exactSaleArea(level,target,r))return null;
        // The original caller independently revalidates native saleAnchor.
        return r;
    }

    private static boolean exactSaleArea(ServerLevel level,ResourceLocation target,Result r){
        return WayfindingTargets.exactSaleEvidence(WayfindingTargets.get(target),r.evidence())
                &&!isInvalidated(level,target,r.position());
    }

    private static int surveyRank(Result r) {
        return "generated_structure_area".equals(r.evidence())?3:
            ("stored_corruption_site".equals(r.evidence())||"stored_structure_site".equals(r.evidence())||"stored_verified_site".equals(r.evidence()))?2:
            ("detached_corruption_plan".equals(r.evidence())||"detached_structure_plan".equals(r.evidence()))?1:0;
    }

    static boolean skipGenericSurveyMetadata(@Nullable Result best,BlockPos origin,BlockPos site){
        if(best==null||best.status()!=Status.AREA)return false;
        int rank=surveyRank(best);
        return rank>2 || rank==2 && horizontalDistance(origin,site)>=horizontalDistance(origin,best.position());
    }

    private static boolean isTelescopeLandmark(Job job) {
        return WayfindingTargets.telescopeLandmark(job.key.target());
    }

    private static boolean confirmedStructure(Result result) {
        return result.status() == Status.ENTRANCE
                || result.status() == Status.AREA && result.evidence().equals("generated_structure_area");
    }

    private static void offer(Job job, @Nullable Result result) {
        if (result == null) return;
        var old = job.best;
        if(old!=null && WayfindingTargets.surveyId(job.target)!=null && old.status()==Status.AREA
                && result.status()==Status.AREA && surveyRank(old)!=surveyRank(result)) {
            if(surveyRank(result)>surveyRank(old)) job.best=result;
            return;
        }
        if (old != null && isTelescopeLandmark(job) && old.status() == Status.AREA && result.status() == Status.AREA
                && confirmedStructure(old) != confirmedStructure(result)) {
            if (confirmedStructure(result)) job.best = result;
            return;
        }
        if (old == null || result.status().ordinal() < old.status().ordinal()
                || result.status() == old.status() && horizontalDistance(job.origin, result.position())
                < horizontalDistance(job.origin, old.position())) job.best = result;
    }

    static Result unavailable(ServerLevel level, String why) { return new Result(Status.UNAVAILABLE, level.dimension(), null, why); }
}
