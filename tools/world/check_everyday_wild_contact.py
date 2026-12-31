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


def inspect(source):
    s = clean(source)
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
            need('!e.didChunkChange()||!p.serverLevel().isNight()||p.isCrouching()' in f and
                 'if(motion<.0025||motion>2.25||Math.abs(pos.y-prior.y)>1.25)return;' in f and
                 '||!l.isNight()||actual.isCrouching()||actual.isPassenger()||!actual.onGround()' in f,
                 'existing walking controls')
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
    a, b = map(clean, (old.decode(), candidate))
    need('instanceofAxeItem' in a and a.count('Gateg=reserve(p);') == 3 and
         'Gatetoken=newGate(now+160);NEXT.put(id,token);returntoken;' in a, 'must reproduce prior shared gate')
    # Bytecode and the user route still need separate tests. Here compare all Java tokens
    # outside the intended tool check, gate internals, call signatures and one success write.
    for txt in (a, b):
        need('privatestaticbooleanallowed(' in txt and 'privatestaticbooleancurrent(' in txt, 'baseline anchors')
    def untouched(s):
        s = s.replace('importnet.minecraft.world.item.AxeItem;', '')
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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--original', type=Path)
    args = parser.parse_args()
    source = (ROOT / CONTACT).read_text()
    interval = inspect(source)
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
                          **traces(interval)), sort_keys=True))


if __name__ == '__main__':
    main()
