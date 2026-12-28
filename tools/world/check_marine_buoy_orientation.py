#!/usr/bin/env python3
"""Exact R15→orientation source check. Native/first-person acceptance remains independent."""
import argparse,hashlib,json,subprocess
from pathlib import Path
from check_marine_buoy_cues import parse,state,RES,NAMES,guards,lower_guards,seam_proof,intended,intended_lower,old,exact_additions
ROOT=Path(__file__).resolve().parents[2]
BASE='105b0b2db169c100a8562aecf1e4825018e0366d3d8bc97f53acce9e264cf091'
SIGN=(5,50,14);LOW=(4,49,13)
ARCH={(3,49,11):'stripped_spruce_log',(3,50,11):'stripped_spruce_log',(3,51,11):'sea_lantern',(3,52,11):'stripped_spruce_log',(4,52,11):'stripped_spruce_log',(5,49,11):'stripped_spruce_log',(5,50,11):'stripped_spruce_log',(5,51,11):'sea_lantern',(5,52,11):'stripped_spruce_log'}
RAIL={(2,48,16):'stripped_spruce_log',(6,48,16):'stripped_spruce_log',(2,49,15):'dark_oak_fence',(2,49,16):'dark_oak_fence',(3,49,16):'dark_oak_fence',(5,49,16):'dark_oak_fence',(6,49,16):'dark_oak_fence',(6,49,15):'dark_oak_fence'}
FLOOR={(4,48,14):'stripped_spruce_log'}
ADDED=ARCH|RAIL|FLOOR
PATH=((4,49,15),(3,49,15),(3,49,14),(3,49,13),(3,49,12),(4,49,12),(4,49,11),(4,48,11),(4,48,10),(4,48,9))
CENTER_PATH=tuple((4,49,z)for z in (16,15,14,13,12))
PROTECTED={(x,y,z) for x in (3,4,5)for z in (7,8,9)for y in range(53)}|{(4,y,11)for y in (49,50,51)}|{(4,y,16)for y in (49,50,51)}|{(4,49,15),(4,50,15)}
FENCE={(2,49,15):'ns',(2,49,16):'ne',(3,49,16):'w',(5,49,16):'e',(6,49,16):'nw',(6,49,15):'ns'}
def blob(p):return subprocess.check_output(['git','show',BASE+':'+p.as_posix()],cwd=ROOT)
def messages(row):return [[json.loads(x)['text']for x in row[2][face]['messages']]for face in ('front_text','back_text')]
def prove(before,after):
 assert len(ADDED)==18 and not set(ADDED)&PROTECTED and set(after)-set(before)==set(ADDED) and set(before)<=set(after)
 assert {k for k in before if before[k]!=after[k]}=={SIGN} and before[SIGN][:2]==after[SIGN][:2] and before[SIGN][2]['is_waxed']==after[SIGN][2]['is_waxed']==1
 assert after[SIGN][2]['id']==before[SIGN][2]['id']=='minecraft:sign'
 assert all(after[SIGN][2][f]['has_glowing_text']==before[SIGN][2][f]['has_glowing_text']==1 and after[SIGN][2][f]['color']==before[SIGN][2][f]['color']=='white'for f in ('front_text','back_text'))
 assert messages(before[SIGN])==[['木栈尽头下潜','Follow planks ↓','暖灯·气泡返程','Bubbles ↑']]*2
 assert messages(after[SIGN])==[['蓝灯入口下潜','Blue arch ↓','暖灯·气泡返程','Warm bubbles ↑']]*2 and before[LOW]==after[LOW]
 assert all(after[q][0]=='minecraft:'+n and after[q][2] is None for q,n in ADDED.items())
 for x in (3,5):
  assert before[x,48,11]==state('stripped_spruce_log',axis='z') and after[x,48,11]==before[x,48,11]
  assert all(after[x,y,11]==state('stripped_spruce_log',axis='y')for y in (49,50)) and after[x,51,11]==state('sea_lantern') and after[x,52,11]==state('stripped_spruce_log',axis='x')
 assert after[4,52,11]==state('stripped_spruce_log',axis='x')
 assert (4,48,14)not in before and all(after[4,48,z]==state('stripped_spruce_log',axis='x')for z in (12,13,14,15,16))
 assert all((q==LOW and after[q]==before[q] and after[q][0]=='minecraft:spruce_sign' or after.get(q,state('air'))==state('air')) and after.get((q[0],q[1]+1,q[2]),state('air'))==state('air')for q in CENTER_PATH)
 for x in (2,6):assert before[x,48,15]==state('stripped_spruce_log',axis='x')and after[x,48,16]==state('stripped_spruce_log',axis='x')
 for q,sides in FENCE.items():
  x,y,z=q;assert after[q]==state('dark_oak_fence',waterlogged='false',**{side:'true' if ch in sides else 'false'for ch,side in zip('nesw',('north','east','south','west'))})
  support=after[x,y-1,z];assert support[0] in ('minecraft:stripped_spruce_log','minecraft:spruce_planks') and support[2]is None
  # Actual source fence neighbours are other fence or full stock marker solids, never adjacent unknown emitted block.
  for ch,(dx,dz)in zip('nesw',((0,-1),(1,0),(0,1),(-1,0))):
   n=after.get((x+dx,y,z+dz));connected=n is not None and n[0] in ('minecraft:dark_oak_fence','minecraft:dark_oak_log','minecraft:stripped_dark_oak_log','minecraft:red_wool','minecraft:white_wool')
   assert connected==(ch in sides),(q,ch,n)
 # Continuous dry path, entry through three unoccupied cells in middle of arch;
 # old authentic wet slot and existing first refuge/reverse route are not repainted.
 for q in PATH:
  x,y,z=q;assert q not in ADDED and (x,y+1,z)not in ADDED
  if q in after:assert after[q][0] in ('minecraft:water','minecraft:air')
 for q in PATH[:6]:
  x,y,z=q;assert after[x,y-1,z][0] in ('minecraft:spruce_planks','minecraft:stripped_spruce_log')
 assert all((4,y,16)not in after for y in (49,50,51))and after[4,48,16][0]=='minecraft:stripped_spruce_log'
 assert (5,49,16) in FENCE and (3,49,16)in FENCE # actual wrong-side accident blocked, deliberate central exit intact
 assert all((4,y,11)not in after for y in (49,50,51)) and after[4,48,9]==state('water')
 return True
def main():
 p=argparse.ArgumentParser();p.add_argument('--actual-route',type=Path);a=p.parse_args();allrows=0;negative=0;detail=[]
 for n in NAMES:
  path=RES/(n+'_route.nbt');pre=blob(path);post=(ROOT/path).read_bytes();size,e,before=parse(pre);sz,ee,after=parse(post);assert size==sz==(31,53,29)and e==ee;prove(before,after);allrows+=len(before)
  # Existing baseline f321 comparison remains exact, including all prior route guards.
  _,_,historical=parse(old(path));exact_additions(historical,after,intended());guards(historical,after,intended());lower_guards(historical,after)
  for q in ADDED:
   bad=dict(after);bad.pop(q)
   try:prove(before,bad)
   except AssertionError:negative+=1
   else:raise AssertionError('missing authored orientation element escaped')
  for q,st in ((SIGN,before[SIGN]),((4,49,16),state('dark_oak_fence')),((4,49,11),state('stripped_spruce_log')),((4,48,9),state('stone'))):
   bad=dict(after);bad[q]=st
   try:prove(before,bad)
   except AssertionError:negative+=1
   else:raise AssertionError('route/notice disruption escaped')
  detail.append(dict(asset=n+'_route',oldRows=len(before),newRows=len(after),oldBE=sum(x[2]is not None for x in before.values()),newBE=sum(x[2]is not None for x in after.values()),entities=len(e),oldSHA=hashlib.sha256(pre).hexdigest(),newSHA=hashlib.sha256(post).hexdigest()))
  assert (ROOT/(RES/(n+'.nbt'))).read_bytes()==blob(RES/(n+'.nbt'))
 handled=0
 if a.actual_route:
  raw=a.actual_route.read_bytes();assert hashlib.sha256(raw).hexdigest()=='aac552502a78e941f0f0abbb4401afc0dd523a5b5eeb29ec97926a005d46e399';r=json.loads(raw);assert len(r['route'])==296
  for row in r['route']:
   x,y,z=row['local'];assert not {(x,y,z),(x,y+1,z)}&set(ADDED);handled+=1
 print(json.dumps(dict(scope='Source only, exact R15 geometry/route/loot/BE and historical source guards; native/visibility/survival acceptance pending',base=BASE,variants=detail,priorRowsExactExceptOneSignPerAlias=allrows-3,additionsPerAlias=18,oldRouteVisitsPreserved=handled,negative=negative,rotationChunkResidueChecks=seam_proof(ADDED),legacyHistoricalGeometryGuards=True,centralRearAlternateOpen=True,sourceNoNewAir=True),sort_keys=True,indent=2))
if __name__=='__main__':main()
