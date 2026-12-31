#!/usr/bin/env python3
"""Grassland data/source contracts; no claim of new Forge/native density."""
from collections import Counter
from functools import lru_cache
from itertools import product
from pathlib import Path
import hashlib,json,os,subprocess,sys,tempfile,zipfile

ROOT=Path(__file__).resolve().parents[2]
BASE='371f012ee87a1c7722432a13afb7eb3253ccbcbd8a2c8397fd44b7f2c28f9974'
DATA=Path('src/main/resources/data/riftstrata')
MOD=DATA/'forge/biome_modifier'
TAG=DATA/'tags/worldgen/biome'
GRASS={'minecraft:plains','minecraft:sunflower_plains'}
assert __debug__
@lru_cache(maxsize=None)
def old(p):
    return json.loads(subprocess.check_output(['git','show',f'{BASE}:{p.as_posix()}'],cwd=ROOT))
@lru_cache(maxsize=None)
def current(p):
    return json.loads((ROOT/p).read_text())
def biomes(v, reader):
    if isinstance(v,list):return set().union(*(biomes(x,reader) for x in v))
    if v.startswith('#riftstrata:'):
        return biomes(reader(TAG/(v.split(':')[1]+'.json'))['values'],reader)
    return {v}
def rows(b,reader,files):
    out=[]
    for name in files:
        doc=reader(MOD/name)
        if doc.get('type') not in ('forge:add_spawns','riftstrata:grassland_night_source') or b not in biomes(doc['biomes'],reader):continue
        for row in doc['spawners'] if isinstance(doc['spawners'],list) else [doc['spawners']]:
            out.append((row['type'],row['weight'],row['minCount'],row['maxCount']))
    return Counter(out)
def source_contract():
    source=(ROOT/'src/main/java/dev/riftstrata/world/wildlife/CorpseDogHabitat.java').read_text()
    def audit(s):
        for required in (
            'if(!level.isNight()||!level.canSeeSky(feet))return false;',
            'boolean oldDry=biome.is(DRY_SURFACE);',
            'if(!oldDry&&!biome.is(GRASSLAND))return false;',
            'if(!level.getFluidState(feet).isEmpty())return false;',
            'if(!oldDry)return floor.is(Blocks.GRASS_BLOCK)||floor.is(Blocks.COARSE_DIRT)||floor.is(Blocks.DIRT);',
            'if(reason==MobSpawnType.CHUNK_GENERATION)return false;',
            'if(!Level.OVERWORLD.equals(level.dimension())||!level.hasChunkAt(feet))return false;',
            'if(drySurface(level,feet))return Monster.checkMonsterSpawnRules(type,world,reason,feet,random);',
        ):assert required in s
        for prohibited in ('discard(', 'kill(', 'addFreshEntity(', 'getAllEntities(', 'getChunk(', '@SubscribeEvent'):
            assert prohibited not in s
        assert s.count('level.getEntities(')==2 # exact old Crimson-only query count
    audit(source)
    for a,b in [('!level.isNight()||!level.canSeeSky(feet)','!level.isNight()'),('!oldDry&&!biome.is(GRASSLAND)','false'),
                ('if(!level.getFluidState(feet).isEmpty())return false;',''),
                ('floor.is(Blocks.GRASS_BLOCK)||floor.is(Blocks.COARSE_DIRT)||floor.is(Blocks.DIRT);','true;'),
                ('if(reason==MobSpawnType.CHUNK_GENERATION)return false;',''),
                ('||!level.hasChunkAt(feet)',''),('return Monster.checkMonsterSpawnRules(type,world,reason,feet,random);','return true;')]:
        assert a in source
        try:audit(source.replace(a,b))
        except AssertionError:pass
        else:raise AssertionError('accepted mutant '+a)
    # Exact old branch retained where it matters: no additional scans or special-source edits.
    oldsrc=subprocess.check_output(['git','show',BASE+':src/main/java/dev/riftstrata/world/wildlife/CorpseDogHabitat.java'],cwd=ROOT).decode()
    assert source.split(' static boolean canSpawn',1)[1]==oldsrc.split(' static boolean canSpawn',1)[1]
    for oldDry,grass,night,sky,dry,loaded,overworld,natural,vanilla,floor in product(*[(False,True)]*9,('grass','coarse','dirt','sand','red_sand','terracotta','stone')):
        oldallowed=oldDry and night and sky and dry and loaded and overworld and natural and vanilla and floor!='stone'
        newallowed=(oldDry or grass and floor in ('grass','coarse','dirt')) and night and sky and dry and loaded and overworld and natural and vanilla and floor!='stone'
        assert not oldallowed or newallowed
        if newallowed and not oldallowed:
            assert grass and not oldDry and floor in ('grass','coarse','dirt') and all((night,sky,dry,loaded,overworld,natural,vanilla))
    return 7,2**9*7

def modifier_contract():
    p=ROOT/'src/main/java/dev/riftstrata/world/landforms/GrasslandNightSource.java'
    source=p.read_text()
    def audit(s):
        for wanted in (
            'source=new AddSpawnsBiomeModifier(biomes,spawners);',
            'new ExtraCodecs.EitherCodec<>(SpawnerData.CODEC.listOf(),SpawnerData.CODEC).xmap(',
            'choice->choice.map(rows->rows,List::of), Either::left);',
            'Biome.LIST_CODEC.fieldOf("biomes").forGetter(s->s.source.biomes()),',
            'SPAWNERS.fieldOf("spawners").forGetter(s->s.source.spawners())',
            'codec(){return CODEC;}',
            'source.modify(biome,phase,builder);',
            'if(!source.biomes().contains(biome))return;',
            'if(!(biome.is(Biomes.PLAINS)||biome.is(Biomes.SUNFLOWER_PLAINS))',
            '||!biome.is(GRASSLAND)||biome.is(OLD_DOG))return;',
            'if(source.spawners().size()!=1)return null;',
            'row.type==LongNightCreatures.type("wraith")',
            'row.getWeight().asInt()==144&&row.minCount==1&&row.maxCount==2',
            'if(result!=-1||row!=owner)return -1;',
            'if(phase!=Phase.ADD&&phase!=Phase.AFTER_EVERYTHING)return;',
            'if(uniqueOwnedIndex(rows,wraith)>=0&&rows.stream().noneMatch(row->row.type==dog.type))',
            'rows.add(dog);',
            'if(wraithIndex<0||dogIndex<0)',
            'rows.removeIf(row->row==dog||row==watchman);',
            'rows.set(wraithIndex,watchmanAllowed?budget:new SpawnerData(wraith.type,72,1,1));',
            'dog=new SpawnerData(WildCreatures.CORPSE_DOG.get(),60,1,1);',
        ):assert wanted in s,wanted
        # The one explicitly scoped native pre-draw hook may split only the
        # exact owned wraith budget, never post-filter a generated entity.
        callback='@SubscribeEvent(priority=EventPriority.LOWEST)'+chr(10)+'    public static void candidates(LevelEvent.PotentialSpawns event){'
        assert s.count('@SubscribeEvent')==1 and s.count('LevelEvent.PotentialSpawns')==1 and callback in s
        for forbidden in ('MobSpawnEvent','kill(','discard(','getEntities(','getChunk(','SavedData','addFreshEntity(','setResult(','removeEntity(','getAllEntities(','getChunkAt('):
            assert forbidden not in s
        runtime=s.split(callback,1)[1]
        for wanted in (
            'if(event.getMobCategory()!=MobCategory.MONSTER',
            '||!(event.getLevel() instanceof ServerLevel level)',
            '||!level.getServer().isSameThread()||!level.dimension().equals(Level.OVERWORLD)',
            '||!level.isNight())return;',
            'if(owned!=null)return;',
            'if(owned==null||uniqueOwnedIndex(rows,owned)<0)return;',
            'for(var row:rows)if(row.type==owned.watchman.type)return;',
            'if(level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null',
            '||!level.canSeeSky(pos))return;',
            'if(event.removeSpawnerData(owned)){',
            'event.addSpawnerData(owned.wraith);','event.addSpawnerData(owned.watchman);',
        ):assert wanted in runtime,wanted
        assert runtime.index('||!level.isNight())return;')<runtime.index('event.getSpawnerDataList()')
        assert runtime.index('||!level.canSeeSky(pos))return;')<runtime.index('event.removeSpawnerData(owned)')
        assert runtime.count('event.removeSpawnerData(')==1 and runtime.count('event.addSpawnerData(')==2
        assert s.index('rows.set(wraithIndex,watchmanAllowed?budget:')<s.index('rows.removeIf(row->row==watchman);')
        code=chr(10).join(line.split('//',1)[0] for line in runtime.splitlines())
        for forbidden in ('new ','.stream(','getBiome(','getRandom(','getAllReferences(','spawnOverrides('):
            assert forbidden not in code
    audit(source)
    mutants=[
        ('if(!source.biomes().contains(biome))return;',''),
        ('new ExtraCodecs.EitherCodec<>(SpawnerData.CODEC.listOf(),SpawnerData.CODEC)','Codec.either(SpawnerData.CODEC.listOf(),SpawnerData.CODEC)'),
        ('SpawnerData.CODEC.listOf(),SpawnerData.CODEC','SpawnerData.CODEC,SpawnerData.CODEC.listOf()'),
        ('Either::left','Either::right'),
        ('Biome.LIST_CODEC.fieldOf("biomes")','Biome.LIST_CODEC.fieldOf("broken")'),
        ('SPAWNERS.fieldOf("spawners")','SPAWNERS.fieldOf("broken")'),
        ('codec(){return CODEC;}','codec(){return null;}'),
        ('||biome.is(OLD_DOG)',''),
        ('||!biome.is(GRASSLAND)',''),
        ('source.spawners().size()!=1','source.spawners().size()<1'),
        ('row.getWeight().asInt()==144','row.getWeight().asInt()>0'),
        ('result!=-1||row!=owner','result!=-1'),
        ('noneMatch(row->row.type==dog.type)','anyMatch(row->row.type==dog.type)'),
        ('wraithIndex<0||dogIndex<0','wraithIndex<0&&dogIndex<0'),
        ('rows.removeIf(row->row==dog||row==watchman);','rows.removeIf(row->row.type==dog.type||row==watchman);'),
        ('rows.add(dog);',''),
        ('new SpawnerData(wraith.type,72,1,1)','new SpawnerData(wraith.type,72,1,2)'),
        ('@SubscribeEvent(priority=EventPriority.LOWEST)','@SubscribeEvent(priority=EventPriority.HIGH)'),
        ('LevelEvent.PotentialSpawns event','MobSpawnEvent.PositionCheck event'),
        ('event.addSpawnerData(owned.watchman);','event.addSpawnerData(owned.watchman); @SubscribeEvent'),
        ('event.addSpawnerData(owned.watchman);','event.addSpawnerData(owned.watchman); discard();'),
        ('event.addSpawnerData(owned.watchman);','event.addSpawnerData(owned.watchman); event.addSpawnerData(owned.watchman);'),
        ('if(owned==null||uniqueOwnedIndex(rows,owned)<0)return;','if(owned==null)return;'),
        ('for(var row:rows)if(row.type==owned.watchman.type)return;',''),
        ('||!level.isNight())return;',' )return;'),
        ('||!level.canSeeSky(pos))return;',' )return;'),
        ('event.removeSpawnerData(owned)','event.removeSpawnerData(owned.wraith)'),
        ('event.addSpawnerData(owned.watchman);','event.addSpawnerData(new SpawnerData(owned.watchman.type,12,1,1));'),

    ]
    for a,b in mutants:
        assert a in source
        try:audit(source.replace(a,b))
        except AssertionError:pass
        else:raise AssertionError('accepted mutant '+a)
    # Identity-sensitive model of ADD and AFTER, with externally supplied
    # rows before/after ADD and replacements/removal in normal REMOVE.
    W=object();D=object();WX=object();DX=object();OTHER=object()
    kind={W:'w',WX:'w',D:'d',DX:'d',OTHER:'other'}
    def unique(rows,owner):
        selected=[(i,row) for i,row in enumerate(rows) if kind[row]==kind[owner]]
        return selected[0][0] if len(selected)==1 and selected[0][1] is owner else -1
    cases=0
    for bits in product((False,True),repeat=14):
        source_member,plain,grass_member,overlap,exact,before_w,before_d,late_w,late_d,remove_w,remove_d,replace_w,replace_d,codec_active=bits
        rows=[OTHER]+[WX]*before_w+[DX]*before_d+[W]*source_member
        eligible=codec_active and source_member and plain and grass_member and not overlap and exact
        if eligible and unique(rows,W)>=0 and all(kind[x]!='d' for x in rows):rows.append(D)
        rows += [WX]*late_w+[DX]*late_d
        # Preserve a parallel reference containing all external edits and
        # original wraith, but no newly owned dog.
        if remove_w:rows=[x for x in rows if kind[x]!='w']
        if remove_d:rows=[x for x in rows if kind[x]!='d']
        if replace_w:rows=[WX if x is W else x for x in rows]
        if replace_d:rows=[DX if x is D else x for x in rows]
        wraith_index=unique(rows,W)
        dog_index=unique(rows,D)
        expect=eligible and wraith_index>=0 and dog_index>=0
        old=[x for x in rows if x is not D]
        if eligible:
            if expect:rows[wraith_index]='w72'
            else:rows=[x for x in rows if x is not D]
        if expect:
            assert rows.count('w72')==1 and rows.count(D)==1
            assert [W if x=='w72' else x for x in rows if x is not D]==old
        else:
            # External same-valued duplicate/replacement or removal gets
            # its own row untouched. Never rewrite a different object.
            assert rows==old
        cases+=1
    # Old source tag extension/removal is not frozen into a list; exact
    # external forge:add_spawns resource override opts out of our custom codec.
    return len(mutants),cases

def main(official):
    assert hashlib.sha256(official.read_bytes()).hexdigest()=='f43d1ac034a8907edab190a17501fd4ca2b0af107d4231da364eeca8ab5ee317'
    with zipfile.ZipFile(official) as z:
        vanilla={f'minecraft:{Path(n).stem}':json.loads(z.read(n)) for n in z.namelist()
            if n.startswith('data/minecraft/worldgen/biome/') and n.endswith('.json')}
    assert GRASS<=vanilla.keys() and 'minecraft:meadow' in vanilla
    files={p.name for p in (ROOT/MOD).glob('*.json')}
    oldfiles=files
    assert set(subprocess.check_output(['git','ls-tree','--name-only',f'{BASE}:{MOD.as_posix()}'],cwd=ROOT).decode().splitlines())==oldfiles
    unchanged=set()
    for b in {*vanilla,*{f'riftstrata:{p.stem}' for p in (ROOT/DATA/'worldgen/biome').glob('*.json')}}:
        before,after=rows(b,old,oldfiles),rows(b,current,files)
        # Raw source rows are identical until the exact owner's phase logic.
        assert before==after
        if b in GRASS:
            after=after.copy()
            after[('riftstrata:wraith',144,1,2)]-=1
            after[('riftstrata:wraith',72,1,1)]+=1
            after[('riftstrata:corpse_dog',60,1,1)]+=1
            assert before-after==Counter({('riftstrata:wraith',144,1,2):1})
            assert after-before==Counter({('riftstrata:wraith',72,1,1):1,('riftstrata:corpse_dog',60,1,1):1})
        else:
            assert before==after,b
            unchanged.add(b)
    # All four common entities and other native species stay in official input
    # tables; OrdinaryHostileWeights and its special-case contracts are unchanged.
    for b in GRASS:
        v=vanilla[b]['spawners']['monster']
        assert {'minecraft:'+x for x in ('zombie','skeleton','creeper','spider','slime','enderman','witch','zombie_villager')} <= {row['type'] for row in v}
    old_source=old(MOD/'long_night_wraith_surface.json')
    new_source=current(MOD/'long_night_wraith_surface.json')
    assert new_source==dict(old_source,type='riftstrata:grassland_night_source')
    # Original registry entries/order are exact, with a single approved addition.
    registr=Path('src/main/java/dev/riftstrata/world/landforms/LandformFeatures.java')
    original_reg=subprocess.check_output(['git','show',f'{BASE}:{registr.as_posix()}'],cwd=ROOT).decode()
    final_reg=(ROOT/registr).read_text()
    new_line='        BIOME_MODIFIER_CODECS.register("grassland_night_source", GrasslandNightSource::codecValue);\n'
    assert final_reg.count(new_line)==1 and final_reg.replace(new_line,'')==original_reg
    assert current(TAG/'long_night_wraith_surface.json')==old(TAG/'long_night_wraith_surface.json')
    assert current(TAG/'corpse_dog_dry_surface.json')==old(TAG/'corpse_dog_dry_surface.json')
    assert current(MOD/'ordinary_hostile_weights.json')==old(MOD/'ordinary_hostile_weights.json')
    sys.path.insert(0,str(ROOT/'tools'))
    import long_night_creatures as gen
    with tempfile.TemporaryDirectory(dir=os.environ['TMPDIR']) as path:
        target=Path(path)
        for species in gen.BIOMES:gen.spawn_resources(species,target)
        regenerated=list(target.rglob('*.json'))
        assert len(regenerated)==11
        for p in regenerated:
            assert p.read_bytes()==(ROOT/DATA/p.relative_to(target)).read_bytes(),p
    m,n=source_contract()
    p,q=modifier_contract()
    print(json.dumps({'officialVanillaBiomes':len(vanilla),'unchangedBiomeRows':len(unchanged),'scopedBiomes':sorted(GRASS),
                      'generatedFilesByteExact':len(regenerated),'rejectedSourceMutants':m,'finitePredicateCases':n,
                      'modifierMutants':p,'modifierCases':q,'nativeDensity':'PENDING','nativeRoute':'PENDING'},ensure_ascii=False,indent=2))
if __name__=='__main__':main(Path(sys.argv[1]))
