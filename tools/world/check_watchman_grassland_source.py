#!/usr/bin/env python3
"""Source contract + identity-sensitive finite model; no runtime claim."""
from itertools import product,permutations
from pathlib import Path
import hashlib,json,re
ROOT=Path(__file__).resolve().parents[2]
PATH='src/main/java/dev/riftstrata/world/landforms/GrasslandNightSource.java'
assert __debug__
s=(ROOT/PATH).read_text()
tokens=[
 'source.modify(biome,phase,builder);','if(!source.biomes().contains(biome))return;',
 '||!biome.is(GRASSLAND)||biome.is(OLD_DOG))return;', 'if(source.spawners().size()!=1)return null;',
 'row.getWeight().asInt()==144&&row.minCount==1&&row.maxCount==2','if(result!=-1||row!=owner)return -1;',
 'if(phase!=Phase.ADD&&phase!=Phase.AFTER_EVERYTHING)return;',
 'if(rows.stream().noneMatch(row->row.type==watchman.type))rows.add(watchman);',
 'rows.removeIf(row->row==dog||row==watchman);','boolean watchmanAllowed=uniqueOwnedIndex(rows,watchman)>=0;',
 'rows.removeIf(row->row==watchman);',
 'rows.set(wraithIndex,watchmanAllowed?budget:new SpawnerData(wraith.type,72,1,1));',
 'super(LongNightCreatures.type("wraith"),72,1,1);',
 'wraith=new SpawnerData(type,60,1,1);','watchman=new SpawnerData(WildCreatures.LAMPLESS_WATCHMAN.get(),12,1,1);',
 'watchman=budget.watchman;',
 '@SubscribeEvent(priority=EventPriority.LOWEST)','if(event.getMobCategory()!=MobCategory.MONSTER',
 '||!(event.getLevel() instanceof ServerLevel level)',
 '||!level.getServer().isSameThread()||!level.dimension().equals(Level.OVERWORLD)',
 '||!level.isNight())return;','if(owned!=null)return;',
 'if(owned==null||uniqueOwnedIndex(rows,owned)<0)return;',
 'for(var row:rows)if(row.type==owned.watchman.type)return;',
 'if(level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null',
 '||!level.canSeeSky(pos))return;',
 'if(event.removeSpawnerData(owned)){','event.addSpawnerData(owned.wraith);','event.addSpawnerData(owned.watchman);']
def contract(s):
 for t in tokens:assert t in s,t
 assert s.index('rows.set(wraithIndex,watchmanAllowed?budget:')<s.index('rows.removeIf(row->row==watchman);')
 runtime=chr(10).join(line.split('//',1)[0] for line in s.split('public static void candidates(',1)[1].splitlines())
 for forbidden in ('new ','.stream(', 'getBiome(', 'getEntities(', 'getChunk(', 'getAllReferences(', 'spawnOverrides(', 'discard(', 'kill(', 'setResult(', 'addFreshEntity(', 'MobSpawnEvent', 'SavedData','getRandom('):
  assert forbidden not in runtime,forbidden
contract(s)
for t in tokens:
 try:contract(s.replace(t,'/*mutant*/'))
 except AssertionError:pass
 else:raise AssertionError(t)
# Pinned exact unchanged source sections from the verified Joint83 parent.
# Keep this test usable on a clean clone or source-only archive, without a
# local stage commit or dirty-worktree requirement.
raw=(ROOT/PATH).read_bytes()
for start,end,expected in ((b'private static final Codec<List<SpawnerData>>', b'private final SpawnerData dog;', 'ad733ed2e75fc5322b89ed7eb62a40ac8505cc6de08f28c484995a7605cabac5'), (b'static Codec<GrasslandNightSource> codecValue()', b'@Override public void modify(', '6f4335624a56e6b7fa88fa34b1364b90831efd78fb178f823b6bb4cd7a3bddce')):
 assert hashlib.sha256(raw.split(start,1)[1].split(end,1)[0]).hexdigest()==expected
# Unique row identity labels; same type/weight from foreign source has distinct label.
types={'W':'w','B':'w','M':'w','H':'w','X':'w','D':'d','Y':'d','G':'g','Z':'g','O':'other'}
mass={'W':144,'B':60,'M':72,'H':72,'X':8,'D':60,'Y':17,'G':12,'Z':12,'O':100}
def unique(rows,row):
 found=[i for i,x in enumerate(rows)if types[x]==types[row]]
 return found[0] if len(found)==1 and rows[found[0]]==row else -1
def original(rows,eligible):
 if not eligible:return rows
 if min(unique(rows,'W'),unique(rows,'D'))<0:return [x for x in rows if x!='D']
 return ['H'if x=='W'else x for x in rows]
def after(rows,eligible):
 if not eligible:return rows
 if min(unique(rows,'W'),unique(rows,'D'))<0:return [x for x in rows if x not in ('D','G')]
 w=unique(rows,'W');allow=unique(rows,'G')>=0
 rows=rows[:];rows[w]='M' if allow else 'H'
 return [x for x in rows if x!='G']
counts=[0,0]
for flags in product((False,True),repeat=15):
 member,plain,grass,overlap,exact,bw,bd,bg,lw,ld,lg,rw,rd,rg,repg=flags
 elig=member and plain and grass and not overlap and exact
 rows=['O']+['X']*bw+['Y']*bd+['Z']*bg+['W']*member
 if elig and unique(rows,'W')>=0 and not any(types[x]=='d'for x in rows):
  rows+=['D']
  if not any(types[x]=='g'for x in rows):rows+=['G']
 rows+=['X']*lw+['Y']*ld+['Z']*lg
 for remove,k in [(rw,'w'),(rd,'d'),(rg,'g')]:
  if remove:rows=[x for x in rows if types[x]!=k]
 if repg:rows=['Z'if x=='G'else x for x in rows]
 result=after(rows,elig);baseline=original([x for x in rows if x!='G'],elig)
 assert [x for x in result if x in 'XYZO']==[x for x in rows if x in 'XYZO']
 if 'M'in result:
  assert 'G'not in result and unique(result,'M')>=0
  assert ['H'if x=='M'else x for x in result]==baseline
  assert sum(mass[x]for x in result)==sum(mass[x]for x in baseline);counts[1]+=1
 else:assert result==baseline
 counts[0]+=1
# Real source R2 ordering reproduced exactly: remove first shifts index.
def old_index_failure(rows):
 rows=list(rows);w=unique(rows,'W');allow=unique(rows,'G')>=0
 rows=[x for x in rows if x!='G'];rows[w]='M'if allow else 'H';return rows
reorder=0;oldWrong=0;oldException=0
for base_rows in [('O','W','D','G'),('O','W','D','G','Z'),('O','W','D','G','X'),('O','W','D','G','Y')]:
 for perm in permutations(base_rows):
  x=list(perm);actual=after(x,True);expect=original([r for r in x if r!='G'],True)
  assert ['H'if q=='M'else q for q in actual]==expect
  if min(unique(x,'W'),unique(x,'D'))>=0:
   try:bad=old_index_failure(x)
   except IndexError:oldException+=1
   else:
    if bad!=actual:oldWrong+=1
  reorder+=1
assert oldWrong>0 and oldException>0
def draw(rows,monster,server,thread,world,night,loaded,sky):
 if not all((monster,server,thread,world,night)):return rows
 if unique(rows,'M')<0 or 'Z'in rows or not loaded or not sky:return rows
 return [x for x in rows if x!='M']+['B','G']
runtime=0;changed=0;early_no_scan=0
for flags in product((False,True),repeat=12):
 monster,server,thread,world,night,loaded,sky,own,other_w,foreign_g,duplicate,foreign_d=flags
 rows=['O']+['M']*int(own)+['X']*other_w+['Z']*foreign_g+['M']*int(duplicate)+['Y']*foreign_d
 result=draw(rows,monster,server,thread,world,night,loaded,sky)
 assert [x for x in result if x in 'OXZY']==[x for x in rows if x in 'OXZY']
 if not all((monster,server,thread,world,night)):early_no_scan+=1
 if 'G'in result:
  assert all((monster,server,thread,world,night,loaded,sky)) and not foreign_g and unique(rows,'M')>=0
  assert sum(mass[x]for x in result)==sum(mass[x]for x in rows);changed+=1
 else:assert rows==result
 runtime+=1
base=['O','M','D'];day=draw(base,True,True,True,True,False,True,True);sky=draw(base,True,True,True,True,True,True,True);cave=draw(base,True,True,True,True,True,True,False)
assert day==cave==base and set(sky)^set(day)=={'M','B','G'}
assert sum(mass[x]for x in day)==sum(mass[x]for x in sky)==232
# Repeated identical dark-sky qualification uses the same row instances.
# Cross-boundary membership simulation would reject selected split rows, but
# actual stock 1/1 pack resets before validation at same mutable position.
for row in ('X','Y','Z','O'):assert draw([row],True,True,True,True,False,True,False)==[row]
print(json.dumps(dict(status='SOURCE_MODEL_GO',actualNative=False,sourceSHA=hashlib.sha256(s.encode()).hexdigest(),rejectedMutants=len(tokens),modifierCases=counts[0],ordinaryOwnedSplitCases=counts[1],preDrawCases=runtime,reorderedRowsCases=reorder,oldIndexWrong=oldWrong,oldIndexException=oldException,changedCases=changed,earlyNoScanCases=early_no_scan,originalMass=132,staticTable={'wraith':72,'dog':60,'watchman':0},openNight={'wraith':60,'dog':60,'watchman':12},coveredOrDay={'wraith':72,'dog':60,'watchman':0},externalRowsUnmodified=True),sort_keys=True,indent=2))
