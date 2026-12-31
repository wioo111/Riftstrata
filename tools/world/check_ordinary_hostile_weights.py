#!/usr/bin/env python3
"""Strict source-table regression for #329. No native births or performance claims."""
from pathlib import Path
from dataclasses import dataclass
from itertools import product
import hashlib,json,re,sys,zipfile

if not __debug__:
    raise SystemExit('These checks require assertions. Run without python -O.')

r=Path(__file__).resolve().parents[2]
p=r/'src/main/java/dev/riftstrata/world/landforms/OrdinaryHostileWeights.java'
T={'ZOMBIE','SKELETON','SPIDER','CREEPER'}
ROSTER=set("""badlands bamboo_jungle beach birch_forest cherry_grove cold_ocean dark_forest deep_cold_ocean deep_frozen_ocean deep_lukewarm_ocean deep_ocean desert dripstone_caves eroded_badlands flower_forest forest frozen_ocean frozen_peaks frozen_river grove ice_spikes jagged_peaks jungle lukewarm_ocean lush_caves mangrove_swamp meadow ocean old_growth_birch_forest old_growth_pine_taiga old_growth_spruce_taiga plains river savanna savanna_plateau snowy_beach snowy_plains snowy_slopes snowy_taiga sparse_jungle stony_peaks stony_shore sunflower_plains swamp taiga warm_ocean windswept_forest windswept_gravelly_hills windswept_hills windswept_savanna wooded_badlands""".split())
def norm(s):
    return re.sub(r'\s+','',re.sub(r'/\*.*?\*/|//[^\n]*','',s,flags=re.S))
def require(s,*parts):
    n=norm(s)
    for part in parts: assert norm(part) in n,part
def audit(s):
    assert set(re.findall(r't==EntityType\.([A-Z_]+)',s))==T
    roster=re.findall(r'"([a-z_]+)"',s.split('STOCK_OVERWORLD=Set.of(',1)[1].split(');',1)[0])
    assert len(roster)==len(ROSTER)==51 and set(roster)==ROSTER
    require(s,'STOCK_WEIGHT_PERCENT=15,STOCK_MIN_COUNT=1,STOCK_MAX_COUNT=1',
        'return t==EntityType.ZOMBIE||t==EntityType.SKELETON||t==EntityType.SPIDER||t==EntityType.CREEPER;',
        'return weight==0?0:Math.max(1,(int)((3L*weight+5)/10));',
        'int percent="plains".equals(key)?10:STOCK_WEIGHT_PERCENT;',
        'return weight==0?0:Math.max(1,(int)((percent*(long)weight+50)/100));',
        'return biome.is(BiomeTags.IS_OVERWORLD)||biome.is(new ResourceLocation("riftstrata","corruption"))||biome.is(new ResourceLocation("riftstrata","crimson"));',
        'var key=biome.unwrapKey().orElse(null);if(key==null)return null;',
        'if(id.getNamespace().equals("riftstrata")&&(id.getPath().equals("corruption")||id.getPath().equals("crimson")))return id.getPath();',
        'return biome.is(BiomeTags.IS_OVERWORLD)&&id.getNamespace().equals("minecraft")&&STOCK_OVERWORLD.contains(id.getPath())?id.getPath():null;',
        'if(biome.equals("corruption")||biome.equals("crimson"))return type==EntityType.ZOMBIE||type==EntityType.SPIDER?60:65;',
        'if(type==EntityType.ZOMBIE)return biome.equals("desert")?19:biome.equals("old_growth_pine_taiga")?100:95;',
        'if(type==EntityType.SKELETON)return biome.equals("snowy_plains")||biome.equals("ice_spikes")?20:100;',
        'if(key==null||row.minCount!=4||row.maxCount!=4||row.getWeight().asInt()!=expectedStockWeight(key,row.type))return false;',
        'for(var item:original)if(item.type==row.type){if(item!=row)return false;oldCount++;}',
        'for(var item:rows)if(item.type==row.type)currentCount++;return oldCount==1&&currentCount==1;',
        'if(phase!=Phase.AFTER_EVERYTHING||!targets(biome))return;',
        'var rows=builder.getMobSpawnSettings().getSpawner(MobCategory.MONSTER);if(rows==null)return;',
        'original=biome.value().modifiableBiomeInfo().getOriginalBiomeInfo().mobSpawnSettings().getMobs(MobCategory.MONSTER).unwrap();',
        'catch(RuntimeException unknown){key=null;}',
        'var row=rows.get(i);if(!ordinary(row.type))continue;',
        'boolean stock=exactStockRow(key,original,rows,row);int adjusted=stock?stockWeight(key,old):revised(old);',
        'int min=stock?STOCK_MIN_COUNT:row.minCount,max=stock?STOCK_MAX_COUNT:row.maxCount;',
        'if(adjusted!=old||min!=row.minCount||max!=row.maxCount)rows.set(i,new MobSpawnSettings.SpawnerData(row.type,adjusted,min,max));',
        'if(CragBurrower.ordinaryCaveBiome(biome)){var crag=UndergroundEcology.CRAG_BURROWER.get();',
        'if(rows.stream().noneMatch(row->row.type==crag))rows.add(new MobSpawnSettings.SpawnerData(crag,24,1,1));')
    n=norm(s);assert n.count('rows.set(')==1 and n.count('rows.add(')==1
    assert not any(x in n for x in ('MobSpawnEvent','PotentialSpawns','SubscribeEvent','setResult(','discard(','kill(','getEntities(','getChunk(','ThreadLocal','SavedData','LevelTickEvent','ServerTickEvent'))
def expected(b,t):
    if b in ('corruption','crimson'):return 60 if t in ('ZOMBIE','SPIDER') else 65
    if t=='ZOMBIE':return {'desert':19,'old_growth_pine_taiga':100}.get(b,95)
    if t=='SKELETON':return 20 if b in ('snowy_plains','ice_spikes') else 100
    return 100
@dataclass(eq=False,frozen=True)
class Row:
    kind:str;weight:int;minimum:int;maximum:int
def rewrite(key,original,rows,active=True,cave=False):
    if not active:return list(rows)
    out=list(rows)
    for i,row in enumerate(out):
        if row.kind not in T:continue
        old=[x for x in original if x.kind==row.kind]
        now=[x for x in out if x.kind==row.kind]
        stock=key is not None and row.minimum==row.maximum==4 and row.weight==expected(key,row.kind) and len(old)==len(now)==1 and old[0] is row
        pct=(10 if key=='plains' else 15) if stock else 30
        n=0 if not row.weight else max(1,(pct*row.weight+50)//100)
        a,b=(1,1) if stock else (row.minimum,row.maximum)
        if (n,a,b)!=(row.weight,row.minimum,row.maximum):out[i]=Row(row.kind,n,a,b)
    if cave and not any(x.kind=='CRAG' for x in out):out.append(Row('CRAG',24,1,1))
    return out
def main():
    src=p.read_text(encoding='utf-8');audit(src)
    mutants=[
        ('t==EntityType.CREEPER','t==EntityType.ENDERMAN'),('Phase.AFTER_EVERYTHING','Phase.ADD'),
        ('STOCK_WEIGHT_PERCENT=15','STOCK_WEIGHT_PERCENT=30'),('"plains".equals(key)?10','"plains".equals(key)?15'),
        ('biome.equals("desert")?19','biome.equals("desert")?95'),('biome.equals("old_growth_pine_taiga")?100','biome.equals("old_growth_pine_taiga")?95'),
        ('biome.equals("ice_spikes")?20','biome.equals("ice_spikes")?100'),
        ('if(item!=row)return false;',''),('currentCount==1','currentCount>=1'),
        ('row.minCount!=4||row.maxCount!=4','row.minCount!=4'),('max=stock?STOCK_MAX_COUNT:row.maxCount','max=1'),
        ('if(!ordinary(row.type))continue;',''),('noneMatch(row->row.type==crag)','anyMatch(row->row.type==crag)'),
        ('catch(RuntimeException unknown){key=null;}','catch(RuntimeException unknown){}')]
    for a,b in mutants:
        assert src.count(a)==1,a
        try:audit(src.replace(a,b))
        except (AssertionError,IndexError):pass
        else:raise AssertionError('accepted mutant '+a)
    for w in (0,1,2,3,4,5,10,20,50,75,100,150,2147483647):
        n=0 if not w else max(1,(3*w+5)//10)
        assert 0<=n<=w and (w<4 or abs(n-.3*w)<=.5)
    cases=0
    for key,t,identity,duplicate,altered,active,cave in product(sorted(ROSTER|{'corruption','crimson'})+[None],sorted(T),(False,True),(False,True),(False,True),(False,True),(False,True)):
        w=expected(key,t) if key else 100
        original=Row(t,w,4,4);row=original if identity and not altered else Row(t,w if not altered else w+1,4,4 if not altered else 3)
        rare=[Row(x,5,1,2) for x in ('ZOMBIE_VILLAGER','HUSK','STRAY','CAVE_SPIDER','WITCH','ENDERMAN','SLIME','DROWNED','OTHER_MOD','CRAG')]
        rows=[row,*rare]+([Row(t,w,2,3)] if duplicate else [])
        out=rewrite(key,[original],rows,active,cave)
        stock=bool(key and identity and not duplicate and not altered)
        pct=(10 if key=='plains' else 15) if stock else 30
        expected_weight=max(1,(pct*row.weight+50)//100)
        if active:assert (out[0].weight,out[0].minimum,out[0].maximum)==(expected_weight,1 if stock else row.minimum,1 if stock else row.maximum)
        else:assert out==rows
        assert all(out[i+1] is item for i,item in enumerate(rare))
        assert len(out)==len(rows) # existing CRAG never duplicated
        if active and duplicate:assert (out[-1].minimum,out[-1].maximum)==(2,3)
        cases+=1
    for cave,active in product((False,True),repeat=2):
        out=rewrite(None,[],[],active,cave)
        assert len(out)==int(cave and active)
        if out:assert (out[0].kind,out[0].weight,out[0].minimum,out[0].maximum)==('CRAG',24,1,1)
        cases+=1
    res=r/'src/main/resources/data/riftstrata'
    for b in ('corruption','crimson'):
        rows=json.loads((res/f'worldgen/biome/{b}.json').read_text(encoding='utf-8'))['spawners']['monster']
        selected=[x for x in rows if x['type'].startswith('minecraft:') and x['type'].split(':')[1].upper() in T]
        assert len(selected)==4 and {x['type'] for x in selected}=={'minecraft:'+t.lower() for t in T}
        assert all(x['weight']==expected(b,x['type'].split(':')[1].upper()) and x['minCount']==x['maxCount']==4 for x in selected)
        assert {'minecraft:zombie_villager','minecraft:witch','minecraft:enderman','minecraft:slime','minecraft:drowned'} <= {x['type'] for x in rows}
    mods=res/'forge/biome_modifier'
    assert json.loads((mods/'ordinary_hostile_weights.json').read_text(encoding='utf-8'))=={'type':'riftstrata:ordinary_hostile_weights'}
    # A second resource key using the same codec would apply both reductions.
    modifiers=[path for path in (r/'src/main/resources/data').glob('*/forge/biome_modifier/**/*.json')
               if json.loads(path.read_text(encoding='utf-8')).get('type')=='riftstrata:ordinary_hostile_weights']
    assert modifiers==[mods/'ordinary_hostile_weights.json'],modifiers
    a,b=[json.loads((mods/x).read_text(encoding='utf-8')) for x in ('ordinary_cave_shrieker.json','long_night_shriek_wraith.json')]
    tag=json.loads((res/'tags/worldgen/biome/long_night_wraith_surface.json').read_text(encoding='utf-8'))
    assert not set(tag['values'])&set(b['biomes'])
    assert a['spawners']['type']==b['spawners']['type']=='riftstrata:shriek_wraith'
    assert a['spawners']['minCount']==a['spawners']['maxCount']==b['spawners']['minCount']==b['spawners']['maxCount']==1
    # Exact installed official client-extra resource data, not hand-authored samples.
    jar=Path(sys.argv[1]) if len(sys.argv)==2 else r.parents[1]/'runtime/official-compile-exact36/client-extra.jar'
    assert len(sys.argv)<=2
    native=0
    if len(sys.argv)==2 and not jar.is_file():raise FileNotFoundError(jar)
    if jar.is_file():
        assert hashlib.sha256(jar.read_bytes()).hexdigest()=='f43d1ac034a8907edab190a17501fd4ca2b0af107d4231da364eeca8ab5ee317'
        with zipfile.ZipFile(jar) as z:
            for b in ROSTER:
                rows=json.loads(z.read('data/minecraft/worldgen/biome/'+b+'.json'))['spawners']['monster']
                for kind in T:
                    selected=[x for x in rows if x['type']=='minecraft:'+kind.lower()]
                    assert len(selected)==1 and selected[0]['weight']==expected(b,kind) and selected[0]['minCount']==selected[0]['maxCount']==4
                    native+=1
        assert native==204
    print(f'PASS source-table contracts; {len(mutants)} rejected source mutations, {cases} model cases; official stock rows checked={native}'+(' (official stock archive absent; resource verification pending)' if not native else '')+'; native births/density not established')
if __name__=='__main__':main()
