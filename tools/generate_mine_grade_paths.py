from pathlib import Path
import sys,itertools,collections,json,hashlib,argparse
ROOT=Path(__file__).resolve().parents[1]
import generate_mine_grade_v3 as g
def rows(n):
 _,d=g.rawdoc((ROOT/g.BASE/(n+'.nbt')).read_bytes());return {g.pos(r):g.state(d,r)for r in d[b'blocks'][1][1]}
def path(c,start,end):
 free={g.AIR,'minecraft:rail','minecraft:powered_rail','minecraft:ladder'}
 def ok(p):
  x,y,z=p
  return c.get(p)in free and c.get((x,y+1,z))in free and (c[p]=='minecraft:ladder' or c.get((x,y-1,z))not in free|{None})
 assert ok(start)and ok(end),(start,end)
 q=collections.deque([start]);seen={start:None}
 while q:
  p=q.popleft()
  if p==end:break
  x,y,z=p
  for n in ((x-1,y,z),(x+1,y,z),(x,y,z-1),(x,y,z+1),(x,y-1,z),(x,y+1,z)):
   if n in seen or not ok(n):continue
   if n[1]!=y and not(c[p]=='minecraft:ladder'and c[n]=='minecraft:ladder'):continue
   seen[n]=p;q.append(n)
 assert end in seen,(start,end)
 out=[];cur=end
 while cur is not None:out.append(cur);cur=seen[cur]
 return list(reversed(out))
P={}
for x in(13,17,26):
 n='reshape/mine/grade/western_sorting_hall'+('_mouth_'+str(x)if x!=13 else'');c=rows(n)
 for role,end in [('RETURN',(21,3,0)),('WORK',(19,3,16))]:
  p=path(c,(x,3,36),end);P[f'SORT_{x}_{role}']=[(a-56,y+6,z-56)for a,y,z in p]
for a in(0,1):
 c=rows(f'ancient/expansion_mine_grade_west_{a}');P[f'CORE_{a}']=path(c,(3,1,22),(8,1,1))
for h,e in itertools.product((18,28),('east','south')):
 c=rows(f'reshape/mine/grade/shaft_{h}_{e}');P[f'SHAFT_{h}_{e.upper()}']=path(c,(3,h-4,0),(6,1,3)if e=='east'else(3,1,6))
s='''package dev.riftstrata.world.reshape;
import java.util.*;
import static dev.riftstrata.world.reshape.MineCavityPlanner.*;
/** Source-determined paths through exact authored assets. No world scan. */
final class MineGradePaths {
'''
for n,p in P.items():s+='    static final List<Point> '+n+'=List.of('+','.join('new Point(%d,%d,%d)'%x for x in p)+');\n'
s+='''    static List<Point> sorting(int profile,boolean work){return switch(profile){case 13->work?SORT_13_WORK:SORT_13_RETURN;case 17->work?SORT_17_WORK:SORT_17_RETURN;case 26->work?SORT_26_WORK:SORT_26_RETURN;default->throw new IllegalArgumentException("mouth");};}
    static List<Point> core(int arm){return switch(arm){case 0->CORE_0;case 1->CORE_1;default->throw new IllegalArgumentException("arm");};}
    static List<Point> shaft(int h,boolean east){return switch(h){case 18->east?SHAFT_18_EAST:SHAFT_18_SOUTH;case 28->east?SHAFT_28_EAST:SHAFT_28_SOUTH;default->throw new IllegalArgumentException("shaft");};}
}
'''
p=argparse.ArgumentParser();p.add_argument('--write',action='store_true');a=p.parse_args()
dst=ROOT/'src/main/java/dev/riftstrata/world/reshape/MineGradePaths.java'
if a.write:dst.write_text(s)
else:assert dst.read_text()==s
print(json.dumps(dict(scope='source-only ordered authored bidirectional paths',pathLengths={n:len(p)for n,p in P.items()},sha=hashlib.sha256(s.encode()).hexdigest()),sort_keys=True,indent=2))
