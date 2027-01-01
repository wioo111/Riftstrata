#!/usr/bin/env python3
"""#329 source + event-order model. Run in repo; --original path/to/old/checkout is optional.
No Forge, timing, sound delivery, spawning, or survival claim. The native fixture is separate.
"""
from itertools import permutations, product
from pathlib import Path
import argparse
import hashlib
import json
import re

ROOT = Path(__file__).resolve().parents[2]
WORLD = Path('src/main/java/dev/riftstrata/world')
CONTACT = WORLD / 'wildlife/EverydayWildContact.java'
OLD_SHA = '99b47ac3c10439125173a036f9abe3e2009622bbd8e99a63b7869e53aca7615e'
ACTIONS = ('CHOP', 'WATER', 'WALK')


def need(ok, what):
    if not ok:
        raise ValueError(what)


def clean(text):
    return re.sub(r'\s+', '', re.sub(r'//[^\n]*|/\*.*?\*/', '', text, flags=re.S))


def between(s, start, end):
    need(s.count(start) == 1 and end in s.split(start)[1], start)
    return s.split(start)[1].split(end)[0]


def legacy_projection(source):
    """Re-run all original STEP and action path controls on their exact slice."""
    source = source.replace('import net.minecraft.world.level.EmptyBlockGetter;\n', '')
    source = source.replace('import net.minecraft.world.level.block.state.BlockState;\n', '')
    source = source.replace('import net.minecraftforge.event.TickEvent;\n', '')
    a = source.index('    // A four-tick sample')
    b = source.index('    private static final Map<UUID,Gate> NEXT', a)
    source = source[:a] + source[b:]
    a = source.index('    @SubscribeEvent(priority=EventPriority.LOWEST)\n    public static void acceptedWalk(')
    b = source.index('    private static boolean ordinaryStep(', a)
    source = source[:a] + source[b:]
    source = source.replace('\n        WALK_SAMPLES.remove(p.getUUID());', '')
    source = source.replace('WALK_SAMPLES.remove(e.getEntity().getUUID());', '')
    source = source.replace('WALK_SAMPLES.clear();', '')
    return source


def inspect_fallback(source):
    s = clean(source)
    f = between(s, 'voidacceptedWalk(', 'privatestaticbooleanordinaryFloor(')
    floor = between(s, 'privatestaticbooleanordinaryFloor(', 'privatestaticbooleanordinaryStep(')
    for x in (
        'WALK_SAMPLE_INTERVAL=4;', 'Map<UUID,WalkSample>WALK_SAMPLES=newHashMap<>();',
        'e.phase!=TickEvent.Phase.END||!(e.playerinstanceofServerPlayerp)',
        'Math.floorMod(now+id.hashCode(),WALK_SAMPLE_INTERVAL)==0',
        'if(!due&&before==null)return;', '!allowed(p)||!l.isNight()||!ordinaryStep(p)||p.hurtTime>0',
        'gate!=null&&now<gate.next[Action.WALK.ordinal()]', 'WALK_SAMPLES.remove(id);return;',
        'if(!due)return;', 'varfloor=p.getOnPos().immutable();',
        'if(!ordinaryFloor(l,floor))', 'Stats.CUSTOM.get(Stats.WALK_ONE_CM)',
        'Stats.CUSTOM.get(Stats.SPRINT_ONE_CM)', 'Stats.CUSTOM.get(Stats.CROUCH_ONE_CM)',
        'WALK_SAMPLES.put(id,after);', 'before.player()!=p||before.level()!=l||now-before.tick()!=WALK_SAMPLE_INTERVAL',
        'walk<0||sprint<0||after.crouch()!=before.crouch()||distance<5||distance>150',
        '!(motion>=.0025&&motion<=2.25)', 'Math.abs(here.y-before.position().y)>.125',
        'Math.sqrt(motion)*100>distance+4', 'floor.getY()!=before.floor().getY()',
        'Math.abs(floor.getX()-before.floor().getX())>2||Math.abs(floor.getZ()-before.floor().getZ())>2',
        'if(!ordinaryFloor(l,newBlockPos(x,floor.getY(),z)))return;',
        'if(reserve(p,Action.WALK)==null)return;', 'respond(l,p,here,Action.WALK);'):
        need(x in s,x)
    for x in ('isOutsideBuildHeight(floor)','getChunkNow(floor.getX()>>4,floor.getZ()>>4)',
              'if(c==null)returnfalse;', 'c.getBlockState(floor)', '!state.isAir()',
              'state.getFluidState().isEmpty()', '!state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)',
              'state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,floor)'):
        need(x in floor,x)
    need(f.index('if(!due)return;')<f.index('getStats()')<f.index('WALK_SAMPLES.put(id,after)')<f.index('reserve(p,Action.WALK)')<f.index('respond(l,p,here,Action.WALK)'), 'accepted stats before one shared probe')
    need(s.count('respond(l,p,here,Action.WALK);')==1 and s.count('l.getEntities(')==1 and s.count('mob.cue(')==1,'no new response')
    need(s.count('WALK_SAMPLES.clear();')==1 and 'NEXT.remove(e.getEntity().getUUID());WALK_SAMPLES.remove(e.getEntity().getUUID());' in s and 'NEXT.put(p.getUUID(),newGate(p.serverLevel().getGameTime()+INTERVAL));WALK_SAMPLES.remove(p.getUUID());' in s,'session reset')
    for x in ('gameEvent(', '.awardStat(', '.getChunk(', '.setTarget(', '.addFreshEntity(', 'getPlayers(', 'getEntities('):
        need(x not in f and x not in floor,x)


def step_support_controls(source, interval):
    s=clean(source)
    f=between(s,'voidwalked(','privatestaticBlockStateloadedStepSupport(')
    support=between(s,'privatestaticBlockStateloadedStepSupport(','@SubscribeEvent')
    for x in ('varaffected=e.getContext().affectedState();','varsupport=loadedStepSupport(p);',
              'if(affected==null||support==null||!affected.equals(support))return;',
              'if(!p.position().equals(pos))return;',
              'if(g==null)return;','e.isCanceled()','loadedStepSupport(actual)==null'):
        need(x in f,x)
    need(f.index('loadedStepSupport(p)') < f.index('reserve(p,Action.WALK)') and
         f.index('loadedStepSupport(actual)==null') < f.index('respond(l,actual,pos,Action.WALK)'), 'support before both entry and response')
    for x in ('varat=p.getOnPos();','isOutsideBuildHeight(at)','getChunkNow(at.getX()>>4,at.getZ()>>4)',
              'if(c==null)returnnull;','c.getBlockState(at)','state.isAir()||state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)?null:state'):
        need(x in support,x)
    need('isCollisionShapeFullBlock' not in support and '.getChunk(' not in support,'native non-full support retained')
    def old(affected,present,world,wool,pos):
        return not(affected is not None and affected=='wool') and pos<=2.25
    def accepted(affected,present,world,wool,pos):
        return present and affected is not None and affected==world and not wool and world!='air' and pos==0
    # Reproduce the actual old predicate on precisely the reported synthetic
    # null-context fake STEP while a real moving player stands on wool.
    need(old(None,True,'wool',True,0) and not accepted(None,True,'wool',True,0),'old null-state wool false accept')
    need(old('stone',True,'wool',True,0) and not accepted('stone',True,'wool',True,0),'old mismatch wool false accept')
    need(all(accepted(s,True,s,False,0)for s in ('stone','slab','stairs')),'native shaped support positives')
    fails=[(None,True,'stone',False,0),('wool',True,'wool',True,0),('stone',True,'wool',True,0),
           ('stone',False,'stone',False,0),('stone',True,'slab',False,0),('air',True,'air',False,0),
           ('stone',True,'stone',False,.0001)]
    need(all(not accepted(*x)for x in fails),'precise support rejection')
    t=Timeline(interval)
    q=t.submit('WALK',10);t.resolve(q,11,'wolf',confirmed=False)
    need(not t.cues and t.searches==0,'deferred support now absent/wool')
    mutations=[
        ('affected==null||support==null||!affected.equals(support)','affected!=null&&affected.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)'),
        ('!p.position().equals(pos)','false'),('loadedStepSupport(actual)==null','false'),
        ('if(c==null)return null;','if(c==null)return Blocks.STONE.defaultBlockState();'),
        ('state.isAir()||state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)?null:state','state'),
    ]
    # These exact source mutations are separate from the original suite.
    for old_text,new_text in mutations:
        need(old_text in source,old_text)
        mutated=source.replace(old_text,new_text,1)
        mf=between(clean(mutated),'voidwalked(','privatestaticBlockStateloadedStepSupport(')
        ms=between(clean(mutated),'privatestaticBlockStateloadedStepSupport(','@SubscribeEvent')
        must=('affected==null||support==null||!affected.equals(support)','!p.position().equals(pos)','loadedStepSupport(actual)==null','if(c==null)returnnull;','state.isAir()||state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)?null:state')
        need(not all(x in mf+ms for x in must),'accepted support mutant '+old_text)
    return dict(oldFalsePositives=2,positive=3,negative=len(fails),mutants=len(mutations),deferredWoolReject=True,actualNative=False,scope='state/position consistency, not producer authentication')


def fallback_controls(source, interval):
    """Derived accepted-stat snapshots, not mocked successful Forge output."""
    from math import hypot
    base=dict(walk=50,sprint=0,crouch=0,dx=.5,dz=0,dy=0,dt=4,same=True,
              ordinary=True,night=True,quiet=False,ground=True,loaded=True,solid=True,wool=False,gate=True)
    def ok(c):
        d=c['walk']+c['sprint'];m=c['dx']**2+c['dz']**2
        return (c['same'] and c['dt']==4 and c['ordinary'] and c['night'] and not c['quiet']
                and c['ground'] and c['loaded'] and c['solid'] and not c['wool'] and c['gate']
                and c['walk']>=0 and c['sprint']>=0 and c['crouch']==0 and 5<=d<=150
                and .0025<=m<=2.25 and abs(c['dy'])<=.125 and hypot(c['dx'],c['dz'])*100<=d+4)
    # Exact flat dy=0 with native STEP absent: old source never reserves WALK,
    # but accepted-stat fallback does, in the same chunk/ordinary floor.
    need(ok(base) and ok(base|dict(walk=0,sprint=100,dx=1)), 'flat accepted walk and sprint')
    cases=[dict(walk=0,dx=0),dict(walk=0),dict(walk=-1,sprint=60),dict(crouch=1),
           dict(dx=2),dict(walk=151),dict(dx=.8),dict(dy=.2),dict(dt=8),dict(dt=0),
           dict(same=False),dict(ordinary=False),dict(night=False),dict(quiet=True),
           dict(ground=False),dict(loaded=False),dict(solid=False),dict(wool=True),dict(gate=False)]
    need(all(not ok(base|c)for c in cases),'fallback rejection')
    t=Timeline(interval)
    step=t.submit('WALK',100);need(step and not t.submit('WALK',100),'shared STEP reservation')
    t.resolve(step,101,'wolf');need(not t.submit('WALK',260),'success cooldown')
    t.resolve(t.submit('WALK',261),261,'other')
    need(len(t.cues)==2,'subsequent permitted action')
    t=Timeline(interval)
    for now in range(0,1600,4):t.resolve(t.submit('WALK',now),now,None)
    need(t.searches==10,'exact bounded miss cadence')
    mutants=[
       ('WALK_SAMPLE_INTERVAL=4','WALK_SAMPLE_INTERVAL=1'),('Stats.WALK_ONE_CM','Stats.CROUCH_ONE_CM'),
       ('Stats.SPRINT_ONE_CM','Stats.WALK_ONE_CM'),('after.crouch()!=before.crouch()','false'),
       ('before.player()!=p','false'),('before.level()!=l','false'),
       ('now-before.tick()!=WALK_SAMPLE_INTERVAL','false'),('distance<5','false'),
       ('distance>150','false'),('Math.sqrt(motion)*100>distance+4','false'),
       ('!ordinaryFloor(l,new BlockPos(x,floor.getY(),z))','false'),
       ('state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,floor)','true'),
       ('!state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)','true'),
       ('if(reserve(p,Action.WALK)==null)return;',''),
       ('WALK_SAMPLES.clear();','')]
    for a,b in mutants:
        need(a in source,a)
        try:inspect_fallback(source.replace(a,b,1))
        except ValueError:continue
        raise ValueError('fallback accepted mutant '+a)
    return dict(syntheticFlatMovementNoSTEP=True,syntheticSprint=True,negatives=len(cases),mutants=len(mutants),sameLane=True,missSearches=t.searches,actualNative=False)


def inspect(source):
    s = clean(legacy_projection(source))
    for invalid in ('getMainHandItem(', 'AxeItem', '.setTarget(', '.moveTo(', '.discard(',
                    '.setBlock(', 'addFreshEntity(', 'setChunkForced(', '.getChunk(', 'TickEvent',
                    'displayClientMessage', 'sendSystemMessage', 'triggerAnim(', 'markHuntTrace('):
        need(invalid not in s, invalid)
    for wanted in (
        'enumAction{CHOP,WATER,WALK}', 'INTERVAL=160;', 'RADIUS=12,MAX_ACTORS=8;',
        'newlong[Action.values().length];', 'Gate(longstart){java.util.Arrays.fill(next,start);}',
        'intslot=action.ordinal();if(now<next[slot])returnfalse;next[slot]=now+INTERVAL;returntrue;',
        'Gategate=NEXT.computeIfAbsent(p.getUUID(),id->newGate(now));returngate.reserve(action,now)?gate:null;',
        'voidcooldown(ServerPlayerp){NEXT.put(p.getUUID(),newGate(p.serverLevel().getGameTime()+INTERVAL));}',
        'returnallowed(p)&&p.level()==l&&NEXT.get(p.getUUID())==g;',
        'NEXT.remove(e.getEntity().getUUID());', 'NEXT.clear();LAST_ACTOR.clear();',
        'l.dimension().equals(Level.OVERWORLD)&&p.isAlive()&&!p.isRemoved()',
        '!p.isCreative()&&!p.isSpectator()&&!(pinstanceofFakePlayer)',
        'p.connection!=null&&p.connection.isAcceptingMessages()',
        'l.getDifficulty()!=Difficulty.PEACEFUL&&l.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)',
        'l.getServer().isSameThread()&&l.getServer().getPlayerList().getPlayer(p.getUUID())==p;',
        'if(!mob.isAlive()||mob.isNoAi()||mob.getTarget()!=null||mob.preparing()||mob.recovering()',
        '||mob.hurtTime>0||mob.isPassenger()||mob.position().distanceToSqr(origin)>RADIUS*RADIUS',
        '||LAST_ACTOR.getOrDefault(mob,Long.MIN_VALUE)>now-240)returnfalse;',
        'caseCHOP->mobinstanceofLongNightBeast.Wendigo||mobinstanceofLongNightBeast.Werewolf;',
        'caseWATER->mobinstanceofLongNightBeast.Drowner;',
        'm->eligible(m,action,origin,now),candidates,MAX_ACTORS);',
        'if(!loadedRay(l,origin,mob.getEyePosition())||SoundMemory.occludedByWool(l,origin,mob.getEyePosition()))continue;',
        'if(action==Action.WATER&&!actualWaterRipple(l,mob))continue;',
        'cooldown(p);mob.getLookControl().setLookAt(origin.x,origin.y,origin.z,25,25);'
        'mob.cue(cue,.47f);LAST_ACTOR.put(mob,now);return;',
        'if(l.getChunkSource().getChunkNow(cx,cz)==null)returnfalse;',
        'if(!fluid.is(FluidTags.WATER))returnfalse;',
    ):
        need(wanted in s, wanted)
    need(s.count('NEXT.put(') == 1 and s.count('cooldown(p);') == 4, 'one success + three invalidations')
    need(s.count('l.getEntities(') == 1 and s.count('mob.cue(') == 1, 'only one bounded response path')
    for trigger in ('teleport', 'clone', 'dimension'):
        need('cooldown(p);' in between(s, 'void' + trigger + '(', '}'), trigger)
    for action, name in zip(ACTIONS, ('chopped', 'filled', 'walked')):
        f = between(s, 'void' + name + '(', '@SubscribeEvent')
        needed = ['!allowed(p)', 'Gateg=reserve(p,Action.' + action + ');if(g==null)return;',
                  'server.tell(newTickTask(', 'actual==null||!current(actual,l,g)', 'l.getGameTime()>now+10',
                  'respond(l,actual,', ',Action.' + action + ');']
        if action != 'WALK':
            needed[1:1] = ['e.getLevel()!=p.level()', 'Stats.BLOCK_MINED.get(original)' if action == 'CHOP'
                           else 'Stats.ITEM_USED.get(Items.BUCKET)', 'before=p.getStats().getValue(stat);']
            needed[7:7] = ['e.isCanceled()']
            needed[-2:-2] = ['actual.distanceToSqr(Vec3.atCenterOf(at))>36', 'actual.getStats().getValue(stat)<=before']
        if action == 'CHOP':
            need('||!e.getState().is(BlockTags.LOGS))return;' in f, 'logs regardless of tool')
            need('if(c!=null&&!c.getBlockState(at).is(original))respond(' in f, 'loaded, removed')
        if action == 'WATER':
            need('!e.getEmptyBucket().is(Items.BUCKET)' in f, 'empty bucket')
            need('if(c==null||!c.getFluidState(at).is(FluidTags.WATER)||!c.getFluidState(at).isSource())return;' in f,
                 'only actual water source')
        if action == 'WALK':
            need('e.getVanillaEvent()!=GameEvent.STEP' in f and '!(e.getCause()instanceofServerPlayerp)' in f and
                 'if(motion<.0025||motion>2.25||Math.abs(p.getY()-p.yo)>1.25)return;' in f and
                 '||!ordinaryStep(actual)||actual.position().distanceToSqr(pos)>9' in f and
                 '(!loadedRay(l,p.getEyePosition(),mob.getEyePosition())||!mob.hasLineOfSight(p))' in s and
                 'WildRelics.movementNoiseMultiplier(p)>=1' in f and 'e.isCanceled()' in f
                 and 'didChunkChange' not in f, 'native step and protected walking controls')
        offset = 0
        for term in needed:
            ix = f.find(term, offset)
            need(ix >= 0, name + ': ' + term)
            offset = ix + len(term)
    result = between(s, 'voidrespond(', 'private static boolean actualWaterRipple'.replace(' ', ''))
    need(result.index('occludedByWool') < result.index('actualWaterRipple') < result.index('cooldown(p);'),
         'no shared lock for misses')
    return int(re.search(r'INTERVAL=(\d+);', s)[1])


def baseline(old, candidate):
    need(hashlib.sha256(old).hexdigest() == OLD_SHA, 'old checkout is not the recorded baseline')
    a, b = map(clean, (old.decode(), legacy_projection(candidate)))
    need('instanceofAxeItem' in a and a.count('Gateg=reserve(p);') == 3 and
         'Gatetoken=newGate(now+160);NEXT.put(id,token);returntoken;' in a, 'must reproduce prior shared gate')
    # Bytecode and the user route still need separate tests. Here compare all Java tokens
    # outside the intended tool check, gate internals, call signatures and one success write.
    for txt in (a, b):
        need('privatestaticbooleanallowed(' in txt and 'privatestaticbooleancurrent(' in txt, 'baseline anchors')
    def untouched(s):
        s = s.replace('importnet.minecraft.world.item.AxeItem;', '')
        # This revision deliberately replaces the old section-boundary WALK
        # contract; verify the remainder of the historical comparison.
        for imp in ('importdev.riftstrata.world.relics.WildRelics;',
                    'importnet.minecraftforge.event.entity.EntityEvent;',
                    'importnet.minecraftforge.event.VanillaGameEvent;',
                    'importnet.minecraft.world.level.gameevent.GameEvent;'):
            s=s.replace(imp,'')
        a=s.index('@SubscribeEvent(priority=EventPriority.LOWEST)publicstaticvoidwalked(')
        b=s.index('@SubscribeEventpublicstaticvoidteleport(',a)
        s=s[:a]+s[b:]
        s=s.replace('if(action==Action.WALK&&(!loadedRay(l,p.getEyePosition(),mob.getEyePosition())||!mob.hasLineOfSight(p)))continue;','')
        s = s[:s.index('enumAction{')] + s[s.index('privatestaticfinalMap<UUID,Gate>'):]
        s = s[:s.index('privatestaticGatereserve(')] + s[s.index('privatestaticbooleancurrent('):]
        s = s.replace('||!(p.getMainHandItem().getItem()instanceofAxeItem)', '')
        s = s.replace('NEXT.put(p.getUUID(),newGate(p.serverLevel().getGameTime()+160));', 'cooldown(p);')
        s = s.replace('cooldown(p);mob.getLookControl()', 'mob.getLookControl()')
        return re.sub(r'Gateg=reserve\(p,Action\.\w+\);', 'Gateg=reserve(p);', s)
    need(untouched(a) == untouched(b), 'unexpected change to the existing event/actor paths')


class Timeline:
    """Independent reference model: per-action attempts, session generation and per-mob refractory period."""
    def __init__(self, interval, old=False):
        self.interval, self.old = interval, old
        self.probes, self.generation, self.rest, self.actors = {}, {}, {}, {}
        self.searches, self.cues = 0, []

    def submit(self, a, t, hand=False, player='p'):
        if self.old and a == 'CHOP' and hand:
            return
        k = (player, 'single' if self.old else a)
        if t < self.rest.get(player, 0) or t < self.probes.get(k, 0):
            return
        self.probes[k] = t + self.interval
        return player, self.generation.get(player, 0), a, t

    def reset(self, player, t, reason):
        self.generation[player] = self.generation.get(player, 0) + 1
        self.probes = {k: v for k, v in self.probes.items() if k[0] != player}
        self.rest[player] = t + self.interval if reason != 'logout' else 0

    def resolve(self, token, t, actor=None, confirmed=True, occluded=False):
        if token is None:
            return
        player, generation, action, sent = token
        if generation != self.generation.get(player, 0) or t > sent + 10 or not confirmed:
            return
        self.searches += 1
        if actor is None or occluded or self.actors.get(actor, -240) > t - 240:
            return
        self.cues.append((player, action, t, actor))
        self.actors[actor] = t
        if not self.old:
            self.reset(player, t, 'contact')


def traces(interval):
    rows = []
    for action, hand, walk in [('CHOP', True, False), ('CHOP', False, True), ('WATER', False, True),
                               ('CHOP', True, True), ('CHOP', False, False), ('WATER', False, False)]:
        totals = []
        for old in (True, False):
            t = Timeline(interval, old)
            if walk:
                t.resolve(t.submit('WALK', 100), 101)
            t.resolve(t.submit(action, 120, hand), 121, 'wet-drowner' if action == 'WATER' else 'wendigo')
            totals.append(len(t.cues))
        need(totals == [int(not (walk or hand)), 1], (action, hand, walk, totals))
        rows.append(dict(action=action, unarmed=hand, afterEmptyWalk=walk, old=totals[0], new=totals[1]))
    cases = 0
    for input_order, callback_order, mask in product(permutations(ACTIONS), permutations(ACTIONS), range(8)):
        t = Timeline(interval)
        q = {a:t.submit(a, 200) for a in input_order}
        need(all(q.values()), 'different pending lanes coexist')
        available = {a for i, a in enumerate(ACTIONS) if (mask >> i) & 1}
        for a in callback_order:
            t.resolve(q[a], 201, a if a in available else None)
        first = next((a for a in callback_order if a in available), None)
        need([c[1] for c in t.cues] == ([] if first is None else [first]), 'first actual response wins')
        need(t.searches == (3 if first is None else callback_order.index(first)+1), 'no late extra search')
        cases += 1
    for reason in ('teleport', 'clone', 'dimension', 'logout'):
        t = Timeline(interval)
        q = [t.submit(a, 100) for a in ACTIONS]
        t.reset('p', 101, reason)
        for item in q:
            t.resolve(item, 102, 'stale')
        need(not t.cues and not t.searches, 'stale callback ' + reason)
        if reason != 'logout':
            need(not any(t.submit(a, 260) for a in ACTIONS), 'protected 159th tick')
        need(all(t.submit(a, 261 if reason != 'logout' else 102) for a in ACTIONS), 'recovery')
    t = Timeline(interval)
    t.resolve(t.submit('WATER', 10), 20, 'a')
    need(not any(t.submit(a, 179) for a in ACTIONS), 'cooldown starts at real response, not earlier reservation')
    t.resolve(t.submit('WALK', 180), 180, 'b')
    t.resolve(t.submit('CHOP', 259, player='p2'), 259, 'a')
    t.resolve(t.submit('CHOP', 260, player='p3'), 260, 'a')
    need([x[2] for x in t.cues] == [20, 180, 260], 'per-player 160, per-actor 240')
    t = Timeline(interval)
    t.resolve(t.submit('WALK', 100), 111, 'late')
    t.resolve(t.submit('WATER', 112), 113, 'invalid', confirmed=False)
    t.resolve(t.submit('CHOP', 114), 115, 'behind-wool', occluded=True)
    need(not t.cues and t.searches == 1, 'late, invalid, wool')
    t = Timeline(interval)
    for tick in range(1600):
        for action in ACTIONS:
            t.resolve(t.submit(action, tick), tick)
    need(t.searches == 30 and not t.cues, 'at most one search per action per interval')
    return dict(cases=rows, callbackOrders=cases, invalidationEvents=4,
                failedProbeStorm={'ticks':1600, 'events':4800, 'searches':t.searches, 'cues':0})


def real_step_contract(interval):
    """Independent event/timeline model. Fixed coordinates and synthetic native
    event delivery; does not claim Forge emitted an actual step or sound."""
    from math import floor
    start=(4.2,64,4.2);end=(4.7,64,4.2)
    old_chunk_changed=any(floor(a/16)!=floor(b/16)for a,b in zip((start[0],start[2]),(end[0],end[2])))
    need(not old_chunk_changed,'same native chunk fixture')
    def enter(t,now,*,step=True,ordinary=True,night=True,quiet=False,bell=False,ground=True,wool=False,movement=.25):
        if not step or not ordinary or not night or quiet or bell or not ground or wool or not .0025<=movement<=2.25:return None
        return t.submit('WALK',now)
    def outcome(t,q,now,*,wall=False,loaded=True,postQuiet=False,cancelled=False,actor='werewolf'):
        t.resolve(q,now,actor,confirmed=not(postQuiet or cancelled),occluded=wall or not loaded)
    old=Timeline(interval);new=Timeline(interval)
    if old_chunk_changed:outcome(old,enter(old,50),51)
    outcome(new,enter(new,50),51)
    need(not old.cues and len(new.cues)==1,'same-chunk old miss/new opportunity')
    emission_cases=0
    for kwargs in ({'step':False},{'ordinary':False},{'night':False},{'quiet':True},{'bell':True},{'ground':False},{'wool':True},{'movement':0},{'movement':2.3}):
        t=Timeline(interval);outcome(t,enter(t,50,**kwargs),51);need(not t.cues and not t.searches,'cheap rejection '+str(kwargs));emission_cases+=1
    response_cases=0
    for kwargs in ({'wall':True},{'loaded':False},{'postQuiet':True},{'cancelled':True},{'actor':None}):
        t=Timeline(interval);outcome(t,enter(t,50),51,**kwargs);need(not t.cues,'response rejection '+str(kwargs));response_cases+=1
    t=Timeline(interval)
    for i in range(1600):outcome(t,enter(t,i),i,actor=None)
    need(t.searches==10 and not t.cues,'1600 actual-step-shaped misses bounded 10 probes')
    t=Timeline(interval)
    for i in range(1600):outcome(t,enter(t,i),i)
    need(len(t.cues)==5 and all(b[2]-a[2]>=240 for a,b in zip(t.cues,t.cues[1:])),'success and creature cooloff remain')
    return {'sameChunkPoints':[start,end],'oldBoundaryCues':len(old.cues),'newStepCues':len(new.cues),
            'emissionNegatives':emission_cases,'responseNegatives':response_cases,'missStormEvents':1600,
            'missStormSearches':10,'modeledCueStormCues':len(t.cues),'actualNative':False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--original', type=Path)
    args = parser.parse_args()
    source = (ROOT / CONTACT).read_text()
    interval = inspect(source)
    inspect_fallback(source)
    fallback = fallback_controls(source, interval)
    support = step_support_controls(source, interval)
    if args.original:
        baseline((args.original / CONTACT).read_bytes(), source)
    changes = (
        ('||!e.getState().is(BlockTags.LOGS)', '||!e.getState().is(BlockTags.LOGS)||!(p.getMainHandItem().getItem() instanceof AxeItem)'),
        ('reserve(p,Action.WALK)', 'reserve(p,Action.WATER)'), ('if(now<next[slot])', 'if(now<=next[slot])'),
        ('int slot=action.ordinal();', 'int slot=0;'), ('INTERVAL=160;', 'INTERVAL=1;'),
        ('NEXT.get(p.getUUID())==g', 'true'), ('if(!loadedRay(l,origin,mob.getEyePosition())||', 'if('),
        ('SoundMemory.occludedByWool(l,origin,mob.getEyePosition())', 'false'),
        ('!actualWaterRipple(l,mob)', 'false'), ('!c.getFluidState(at).isSource()', 'false'),
        ('cooldown(p);\n            mob.getLookControl()', 'mob.getLookControl()'),
        ('actual.getStats().getValue(stat)<=before', 'false'),
        ('!c.getBlockState(at).is(original)', 'true'), ('e.isCanceled()', 'false'),
        ('NEXT.remove(e.getEntity().getUUID());', ''), ('NEXT.clear();LAST_ACTOR.clear();', ''),
        ('now-240', 'now-1'), ('RADIUS=12', 'RADIUS=120'), ('MAX_ACTORS=8', 'MAX_ACTORS=80'),
        ('e.getVanillaEvent()!=GameEvent.STEP','false'),
        ('WildRelics.movementNoiseMultiplier(p)>=1','true'),
        ('||!ordinaryStep(actual)','||false'),
        ('!mob.hasLineOfSight(p)','false'),
        ('!loadedRay(l,p.getEyePosition(),mob.getEyePosition())','false'),
        ('l.getDifficulty()!=Difficulty.PEACEFUL', 'true'), ('l.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)', 'true'),
    )
    for needle, replacement in changes:
        need(needle in source, 'missing mutation anchor: ' + needle)
        try:
            inspect(source.replace(needle, replacement, 1))
        except ValueError:
            continue
        raise ValueError('accepted mutant: ' + needle)
    print(json.dumps(dict(scope='Java source contracts + independent event model only; no game run',
                          baselineChecked=bool(args.original), rejectedMutants=len(changes),
                          candidate=hashlib.sha256((ROOT / CONTACT).read_bytes()).hexdigest(),
                          stepContract=real_step_contract(interval), fallback=fallback, stepSupport=support, **traces(interval)), sort_keys=True))


if __name__ == '__main__':
    main()
