#!/usr/bin/env python3
"""Exact b853→current source-only central dry raft repair, never a native pass."""
from pathlib import Path
import argparse,hashlib,json,subprocess,gzip
from check_marine_buoy_cues import parse,state,RES,NAMES,seam_proof
from wild_dungeon_loot import parse_spans
from generate_crafts_archaeology import number
ROOT=Path(__file__).resolve().parents[2];BASE='b853e8d0b1e1fb6db5f6d7f79408cfd8130749d58000599262fc8ba9fe33bbfa';P=(4,48,14)
def raw(n):return subprocess.check_output(['git','show',BASE+':'+n.as_posix()],cwd=ROOT)
def sha(b):return hashlib.sha256(b).hexdigest()
def check(a,b):
 assert P not in a and set(b)-set(a)=={P}and set(a)<=set(b)and all(a[k]==b[k]for k in a)
 assert all(b[4,48,z]==state('stripped_spruce_log',axis='x')for z in (12,13,14,15,16))
 assert all(b[4,48,z]==state('water')for z in (9,10,11))
 assert all(b.get((4,y,z),state('air'))==state('air')for z in (12,13,14,15,16)for y in (49,50)if (y,z)!=(49,13))
 assert b[4,49,13]==a[4,49,13] and b[4,49,13][0:2]==('minecraft:spruce_sign',{'rotation':'0','waterlogged':'false'})
 assert all(b[4,y,8]==state('bubble_column',drag='false')and b[4,y,9]==state('water')for y in range(37,48))
def byte_structure(pre,post):
 a=gzip.decompress(pre);b=gzip.decompress(post);x=parse_spans(a);y=parse_spans(b)
 def span(d,n):return d[min(v[2]for v in n.values()):max(v[3]for v in n.values())+1]
 for k in ('palette','entities'):
  assert [span(a,n)for n in x[k][1]]==[span(b,n)for n in y[k][1]]
 rows0=[span(a,n)for n in x['blocks'][1]];rows1=[span(b,n)for n in y['blocks'][1]if tuple(map(number,n['pos'][1]))!=P];assert rows0==rows1 and len(y['blocks'][1])==len(x['blocks'][1])+1
def main():
 p=argparse.ArgumentParser();p.add_argument('--actual-route',type=Path,required=True);v=p.parse_args();route=json.loads(v.actual_route.read_bytes());assert sha(v.actual_route.read_bytes())=='aac552502a78e941f0f0abbb4401afc0dd523a5b5eeb29ec97926a005d46e399'and len(route['route'])==296
 assert all(P not in {(x,y,z),(x,y+1,z)}for a in route['route']for x,y,z in [a['local']])
 result=[];negative=0
 for n in NAMES:
  a=RES/(n+'_route.nbt');old=raw(a);new=(ROOT/a).read_bytes();size,e,x=parse(old);size1,e1,y=parse(new);assert size==size1==(31,53,29)and e==e1;check(x,y);byte_structure(old,new)
  stock=RES/(n+'.nbt');assert (ROOT/stock).read_bytes()==raw(stock)
  for k,badstate in [(P,None),(P,state('stone')),(P,state('stripped_spruce_log',axis='z')),((4,48,9),state('stone')),((4,49,14),state('stone')),((4,37,8),state('water'))]:
   z=dict(y)
   if badstate is None:z.pop(k)
   else:z[k]=badstate
   try:check(x,z)
   except AssertionError:negative+=1
   else:raise AssertionError(k)
  result.append(dict(asset=n,oldRows=len(x),newRows=len(y),sourceAdded=[4,48,14],oldSHA=sha(old),newSHA=sha(new),oldBE=sum(s[2]is not None for s in x.values()),newBE=sum(s[2]is not None for s in y.values()),entities=len(e),preservedRawOriginalRows=True,stockByteSame=True))
 print(json.dumps(dict(scope='actual b853 source-only, no native or gameplay claim',base=BASE,actualOldRouteNodesPreserved=296,exactThreeAliases=result,negative=negative,rotationChunkResidueChecks=seam_proof({P:state('stripped_spruce_log',axis='x')})),sort_keys=True,indent=2))
if __name__=='__main__':main()
