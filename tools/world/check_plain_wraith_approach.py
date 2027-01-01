#!/usr/bin/env python3
"""Post-travel Wraith source contracts + timing model. Not a Java or player test."""
from itertools import product
from pathlib import Path
import json
import re

ROOT = Path(__file__).resolve().parents[2]
WILD = ROOT / 'src/main/java/dev/riftstrata/world/wildlife'
assert __debug__


def compact(text):
    return re.sub(r'\s+', '', re.sub(r'/\*.*?\*/|//[^\n]*', '', text, flags=re.S))


def check(presence, beast, contact):
    # One pre-existing server-side call after travel; no step probes or new sounds.
    wraith = beast.split('classWraithextendsLongNightBeast{', 1)[1].split('staticfinalclassCoffin', 1)[0]
    assert wraith.count('longnextHum,nextCheck;') == 1
    assert presence.count('privateWraithPresence(){}') == 1
    assert presence.count('staticvoidtick(LongNightBeast.Wraithghost){') == 1
    assert wraith.count('WraithPresence.tick(this);') == 1
    assert 'voidtick(){super.tick();if(!level().isClientSide)WraithPresence.tick(this);}' in wraith
    assert 'distanceToSqr(target)>20;' in wraith and 'WraithPresence.manifested(this);' in wraith
    assert 'WRAITH("wraith",24,.24,7,15,22,30,2.48)' in beast
    listener = contact.split('staticbooleanordinaryNightListener(ServerPlayerp){', 1)[1].split('}', 1)[0]
    assert listener == ('returnallowed(p)&&p.gameMode.getGameModeForPlayer()==net.minecraft.world.level.GameType.SURVIVAL'
                        '&&ordinaryStep(p)&&p.hurtTime==0&&!p.isInvisible()&&loadedStepSupport(p)!=null;')
    assert 'LongNightBeast.Wraith' not in contact
    for key in ('!p.isCreative()&&!p.isSpectator()&&!(pinstanceofFakePlayer)',
                'l.getDifficulty()!=Difficulty.PEACEFUL&&l.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)',
                '!p.isCrouching()&&!p.isSleeping()&&!p.isPassenger()', 'WildRelics.movementNoiseMultiplier(p)>=1',
                'state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)?null:state'):
        assert key in contact, key
    assert presence.count('ghost.cue(') == 2 and presence.count('world.sendParticles(') == 1
    assert presence.count('privatelong') == 0
    assert 'staticlongnextHum' not in wraith and 'staticlongnextCheck' not in wraith
    assert 'privatefinalWraithPresencepresence=' not in wraith
    assert presence.count('for(') == 2
    for key in ('getEntities', 'getNearest', '.players(', 'getChunk(', 'getChunkAt(', 'addFreshEntity(',
                '.spawn(', 'setTarget(', 'setInvisible(', '.discard(', '.kill(', '.gameEvent(', '.reserve(',
                '.playSound(', '.setBlock(', 'getRandom(', '.stream(', 'while(', '@SubscribeEvent'):
        assert key not in presence, key
    cursor = 0
    for key in GUARDS:
        step = presence.find(key, cursor)
        assert step >= 0, key
        cursor = step + len(key)


GUARDS = (
    'privatestaticfinalintHUM_INTERVAL=120;', 'privateWraithPresence(){}',
    'if(!(ghost.level()instanceofServerLevelworld)||!ghost.isAlive()||!world.hasChunkAt(ghost.blockPosition()))return;',
    'doubledx=ghost.getX()-ghost.xo,dz=ghost.getZ()-ghost.zo;',
    'doublespeed=dx*dx+dz*dz;if(!(speed>=.0036&&speed<=1.0))return;',
    'intphase=Math.floorMod(ghost.tickCount+ghost.getId(),HUM_INTERVAL);if(phase%12!=0)return;',
    'doublex=ghost.getX()-dx*1.5,z=ghost.getZ()-dz*1.5,y=ghost.getY()+.32;',
    'if(world.hasChunkAt(BlockPos.containing(x,y,z)))world.sendParticles(ParticleTypes.CLOUD,x,y,z,2,.08,.04,.08,.002);',
    'longnow=world.getGameTime();if(now<ghost.nextHum)return;',
    'if(phase!=0){if(now<ghost.nextCheck||!(ghost.getTarget()instanceofServerPlayerp)||!closing(ghost,p,dx,dz))return;',
    'ghost.nextCheck=now+HUM_INTERVAL;if(!openApproach(world,ghost,p))return;}',
    'ghost.nextHum=now+HUM_INTERVAL;ghost.cue("drift",.42f);',
    'ghost.getSpawnType()!=MobSpawnType.NATURAL||ghost.isPersistenceRequired()',
    '||ghost.requiresCustomPersistence()||ghost.hasRestriction()||ghost.isNoAi()',
    '||ghost.isSilent()||!ghost.isInvisible()||ghost.hasEffect(MobEffects.INVISIBILITY)',
    '||ghost.preparing()||ghost.recovering()||ghost.hurtTime>0||ghost.isPassenger()',
    '||!ghost.onGround()||ghost.isInWater()||ghost.getNavigation().isDone()',
    '||p.level()!=ghost.level()||Math.abs(ghost.getY()-ghost.yo)>1.25)returnfalse;',
    'doublerange=ghost.distanceToSqr(p);returnrange>=64&&range<=225',
    '&&dx*(p.getX()-ghost.getX())+dz*(p.getZ()-ghost.getZ())>0;',
    'if(!world.isNight()||!EverydayWildContact.ordinaryNightListener(p)',
    '||BloodNight.hasSpawnMarker(ghost)||BloodNight.phase(world)!=BloodNight.Phase.NONE)returnfalse;',
    'BlockPosa=ghost.blockPosition(),b=p.blockPosition();',
    'for(intcx=(Math.min(a.getX(),b.getX())-3)>>4;cx<=((Math.max(a.getX(),b.getX())+3)>>4);cx++)',
    'for(intcz=(Math.min(a.getZ(),b.getZ())-3)>>4;cz<=((Math.max(a.getZ(),b.getZ())+3)>>4);cz++)',
    'if(world.getChunkSource().getChunkNow(cx,cz)==null)returnfalse;',
    'returnopenGrassland(world,a)&&openGrassland(world,b)&&ghost.hasLineOfSight(p);',
    'if(!world.getWorldBorder().isWithinBounds(pos)||world.isOutsideBuildHeight(pos.below())',
    '||world.isOutsideBuildHeight(pos.above())||!world.canSeeSky(pos)',
    '||world.getBrightness(LightLayer.BLOCK,pos)!=0||world.getBrightness(LightLayer.BLOCK,pos.above())!=0)returnfalse;',
    'varchunk=world.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);',
    'if(chunk==null||chunk.hasAnyStructureReferences()||!chunk.getAllStarts().isEmpty()',
    '||!chunk.getFluidState(pos).isEmpty())returnfalse;',
    'varfloor=chunk.getBlockState(pos.below());',
    'if(!floor.is(Blocks.GRASS_BLOCK)&&!floor.is(Blocks.DIRT)&&!floor.is(Blocks.COARSE_DIRT))returnfalse;',
    'varbiome=world.getBiome(pos);',
    'return(biome.is(Biomes.PLAINS)||biome.is(Biomes.SUNFLOWER_PLAINS))&&!world.isVillage(pos);',
    'if(ghost.level()instanceofServerLevel&&ghost.isAlive()&&!ghost.isInvisible())ghost.cue("manifest",.68f);',
)


def trace(offset, length, moving, closing, admitted):
    """Independent interval model; actual light, motion, pursuit and LOS not inferred."""
    old, new, probes, mist = [], [], [], []
    for tick in range(length):
        phase = (tick + offset) % 120
        if not moving(tick) or phase % 12:
            continue
        mist.append(tick)
        if phase == 0:
            old.append(tick)
        if new and tick - new[-1] < 120:
            continue
        if phase:
            if not closing(tick) or (probes and tick - probes[-1] < 120):
                continue
            probes.append(tick)
            if not admitted(tick):
                continue
        new.append(tick)
    for series in (new, probes):
        assert all(b - a >= 120 for a, b in zip(series, series[1:]))
        assert len(series) <= (length + 119) // 120 and set(series) <= set(mist)
    return old, new, probes, mist


def timing():
    yes = lambda t: True
    no = lambda t: False
    short = {}
    for length in (1, 10, 12, 20, 30):
        old = new = 0
        for offset in range(120):
            a, b, _, _ = trace(offset, length, yes, yes, yes)
            old += bool(a)
            new += bool(b)
        assert (old, new) == (length, min(120, 10 * length))
        short[length] = dict(original=old, shifted=new)
    n = 0
    for offset, move, approach, scene in product(range(120),
            (yes, no, lambda t: t % 31 < 12, lambda t: 103 <= t < 900),
            (yes, no, lambda t: t % 101 < 35),
            (yes, no, lambda t: t % 89 < 31)):
        old, new, probes, mist = trace(offset, 1200, move, approach, scene)
        if scene == no or approach == no:
            assert old == new
        if approach == no:
            assert not probes
        n += 1
    # No catch-up burst after a previous phase-zero cue, and a failed scene
    # check cannot block a native ambient pulse or cause a probe on every tick.
    assert trace(0, 120, yes, yes, yes)[:3] == ([0], [0], [])
    assert trace(108, 121, yes, yes, yes)[:3] == ([12], [0, 120], [0, 120])
    assert trace(108, 121, yes, yes, no)[:3] == ([12], [12], [0])
    return n, short


if __name__ == '__main__':
    files = tuple(compact((WILD / (k + '.java')).read_text()) for k in
                  ('WraithPresence', 'LongNightBeast', 'EverydayWildContact'))
    check(*files)
    for pattern in GUARDS:
        assert files[0].count(pattern) == 1
        try:
            check(files[0].replace(pattern, '', 1), *files[1:])
        except AssertionError:
            continue
        raise AssertionError('accepted guard removal: ' + pattern)
    # Preserve the old field-declaration mutation at its new owner as an extra negative.
    for needle, replacement in (('longnextHum,nextCheck;', ''), ('longnextHum,nextCheck;', 'staticlongnextHum,nextCheck;'), ('WraithPresence.tick(this);','')):
        try:
            check(files[0],files[1].replace(needle,replacement,1),files[2])
        except AssertionError:
            continue
        raise AssertionError('accepted owner mutation: '+needle)
    n, short = timing()
    print(json.dumps(dict(scope='Source and interval model only. Fresh, continuously eligible windows; no likelihood inferred.',
                          rejectedGuardRemovals=len(GUARDS), timingTraces=n, freshOffsetsOutOf120=short,
                          javaCompiled=False, nativeRoute=False, full329Acceptance=False), sort_keys=True))
