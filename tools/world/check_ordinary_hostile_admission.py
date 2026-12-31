#!/usr/bin/env python3
"""Source-only native recruitment and Crag predicate regression, not native birth evidence."""
from pathlib import Path
from itertools import product
import json,re
if not __debug__:
    raise SystemExit('These checks require assertions. Run without python -O.')

r=Path(__file__).resolve().parents[2]
java=r/'src/main/java/dev/riftstrata/world'
def norm(s):return re.sub(r'\s+','',re.sub(r'/\*.*?\*/|//[^\n]*','',s,flags=re.S))
def require(s,*parts):
    n=norm(s)
    for p in parts:assert norm(p) in n,p
def audit(s,w,c,registration,codec):
    require(s,'private static final ResourceLocation MODIFIER=new ResourceLocation(Riftstrata.ID,"ordinary_hostile_weights");',
        'public static boolean enabled(ServerLevel l){try{return l.registryAccess().registry(ForgeRegistries.Keys.BIOME_MODIFIERS).map(registry->registry.get(MODIFIER) instanceof OrdinaryHostileWeights).orElse(false);}catch(RuntimeException unknown){return false;}}')
    assert norm(s).count('publicstatic')==1
    for src in (s,w):
        n=norm(src)
        assert not any(x in n for x in ('@SubscribeEvent','@Mod.EventBusSubscriber','MobSpawnEvent','PotentialSpawns','setResult(','Result.DENY','finalizeSpawn','discard(','kill(','getEntities(','getAllEntities(','getChunk(','setBlock(','addFreshEntity','setPersistenceRequired','ThreadLocal','SavedData','CompoundTag','LevelTickEvent','ServerTickEvent','StackWalker','WeakHashMap','reserve('))
    assert set(re.findall(r't==EntityType\.([A-Z_]+)',w))=={'ZOMBIE','SKELETON','SPIDER','CREEPER'}
    require(w,'if(phase!=Phase.AFTER_EVERYTHING||!targets(biome))return;',
        'getMobSpawnSettings().getSpawner(MobCategory.MONSTER)','if(!ordinary(row.type))continue;',
        'if(CragBurrower.ordinaryCaveBiome(biome))','noneMatch(row->row.type==crag)','SpawnerData(crag,24,1,1)')
    require(c,'biome.is(ORDINARY_CAVE)&&!biome.is(Biomes.DEEP_DARK)&&!biome.is(CORRUPTION)',
        'if (reason == MobSpawnType.NATURAL || reason == MobSpawnType.CHUNK_GENERATION) {',
        'if (pos.getY() > 35 || reason==MobSpawnType.NATURAL&&!level.hasChunkAt(pos)) return false;',
        'if(level.canSeeSky(pos))return false;',
        'if(!biome.is(CORRUPTION)&&(reason!=MobSpawnType.NATURAL||!level.getLevel().dimension().equals(Level.OVERWORLD)||!ordinaryCaveBiome(biome)||!OrdinaryHostileAdmission.enabled(level.getLevel())))return false;',
        'if (!hasRockFace(level, pos)) return false;',
        'return Monster.checkMonsterSpawnRules(type, level, reason, pos, random);',
        'for (Direction facing : Direction.Plane.HORIZONTAL)','if (!level.hasChunkAt(side)) continue;',
        '(state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.BLACKSTONE))&&state.isFaceSturdy(level, side, facing.getOpposite())) return true;')
    require(registration,'"crag_burrower", () -> EntityType.Builder.<CragBurrower>of(CragBurrower::new, MobCategory.MONSTER)',
        'bus.addListener(UndergroundEcology::placements);','event.put(CRAG_BURROWER.get(), CragBurrower.attributes().build());',
        'event.register(CRAG_BURROWER.get(), SpawnPlacements.Type.ON_GROUND,Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, CragBurrower::canSpawn, SpawnPlacementRegisterEvent.Operation.REPLACE);')
    require(codec,'BIOME_MODIFIER_CODECS.register("ordinary_hostile_weights", OrdinaryHostileWeights::codecValue);')
def main():
    paths=['landforms/OrdinaryHostileAdmission.java','landforms/OrdinaryHostileWeights.java','underground/CragBurrower.java','underground/UndergroundEcology.java','landforms/LandformFeatures.java']
    args=[(java/p).read_text(encoding='utf-8') for p in paths];audit(*args)
    # No second broad ordinary-admission event hook, while distinct local
    # encounter/respite mechanics are deliberately not outlawed.
    all_java=list(java.rglob('*.java'))
    for p in all_java:
        n=norm(p.read_text(encoding='utf-8'))
        if 'OrdinaryHostileAdmission' in n:assert p in (java/paths[0],java/paths[2]),p
        if 'OrdinaryHostileWeights' in n:assert p in (java/paths[0],java/paths[1],java/paths[4]),p
    mutations=[
       (0,'instanceof OrdinaryHostileWeights','!=null'),(0,'orElse(false)','orElse(true)'),
       (0,'private OrdinaryHostileAdmission(){}','private OrdinaryHostileAdmission(){} @SubscribeEvent static void x(){}'),
       (1,'Phase.AFTER_EVERYTHING','Phase.ADD'),(1,'if(!ordinary(row.type))continue;',''),
       (2,'&&!biome.is(Biomes.DEEP_DARK)',''),(2,'&&!biome.is(CORRUPTION)',''),
       (2,'pos.getY() > 35','pos.getY() > 99'),(2,'if(level.canSeeSky(pos))return false;',''),
       (2,'!OrdinaryHostileAdmission.enabled(level.getLevel())','false'),
       (2,'if (!level.hasChunkAt(side)) continue;',''),(2,'if (!hasRockFace(level, pos)) return false;',''),
       (2,'return Monster.checkMonsterSpawnRules(type, level, reason, pos, random);','return true;'),
       (3,'CragBurrower::canSpawn','(a,b,c,d,e)->true'),(4,'OrdinaryHostileWeights::codecValue','null')]
    for i,a,b in mutations:
        m=list(args);assert m[i].count(a)==1,a;m[i]=m[i].replace(a,b)
        try:audit(*m)
        except AssertionError:pass
        else:raise AssertionError('accepted mutant '+a)
    tag=json.loads((r/'src/main/resources/data/riftstrata/tags/worldgen/biome/ordinary_cave_ecology.json').read_text(encoding='utf-8'))
    assert tag=={'replace':False,'values':['#riftstrata:long_night_wraith_surface','minecraft:dark_forest','minecraft:swamp','minecraft:snowy_plains','minecraft:taiga','minecraft:dripstone_caves','minecraft:lush_caves']}
    assert json.loads((r/'tools/fixtures/reshape_ecology/control_datapack/data/riftstrata/forge/biome_modifier/ordinary_hostile_weights.json').read_text(encoding='utf-8'))=={'type':'forge:none'}
    # Preserve all still-applicable original Crag controls; broaden all 16 native reasons.
    reasons=('NATURAL','CHUNK_GENERATION','SPAWNER','STRUCTURE','BREEDING','MOB_SUMMONED','JOCKEY','EVENT','CONVERSION','REINFORCEMENT','TRIGGERED','BUCKET','SPAWN_EGG','COMMAND','DISPENSER','PATROL')
    cases=0
    for reason,corruption,ordinary,deepdark,world,loaded,low,sky,rock,native,enabled in product(reasons,*((False,True),)*10):
        old=native and (reason not in ('NATURAL','CHUNK_GENERATION') or (low and corruption and not sky and rock))
        new=native and (reason not in ('NATURAL','CHUNK_GENERATION') or (low and (reason!='NATURAL' or loaded) and not sky and rock and (corruption or (reason=='NATURAL' and world and ordinary and not deepdark and enabled))))
        if reason not in ('NATURAL','CHUNK_GENERATION') or corruption and (reason!='NATURAL' or loaded):assert new==old
        if new and not old:assert reason=='NATURAL' and not corruption and ordinary and not deepdark and world and loaded and low and not sky and rock and native and enabled
        cases+=1
    print(f'PASS source-only ordinary recruitment / Crag native placement; {len(mutations)} rejected source mutations, {cases} finite cases; native births/density not established')
if __name__=='__main__':main()
