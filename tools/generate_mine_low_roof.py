"""Author a complete 11-high expansion mine roof variant, never read a world.
Old pool assets remain unchanged; the prospective modular selector references
only the distinct low-roof alias when the original profile cannot fit.
"""
import argparse,gzip,hashlib,json,struct
from pathlib import Path
from crafts_stonework_veins import read_nbt,write_nbt,int_value
BASE=Path(__file__).resolve().parents[1]/'src/main/resources/data/riftstrata/structures/ancient'
H=lambda b:hashlib.sha256(b).hexdigest()
def transform(blob):
 raw=gzip.decompress(blob);name,nbt=read_nbt(raw);assert write_nbt(name,nbt)==raw
 assert tuple(map(int_value,nbt[b'size'][1][1]))==(19,12,23)
 pal=nbt[b'palette'][1][1];blocks=nbt[b'blocks'][1][1];assert len(blocks)==5244
 stone,=[i for i,t in enumerate(pal)if t=={b'Name':(8,b'minecraft:deepslate_bricks')}]
 air,=[i for i,t in enumerate(pal)if t=={b'Name':(8,b'minecraft:air')}]
 seen=set();out=[];removed=filled=0
 for row in blocks:
  p=tuple(map(int_value,row[b'pos'][1][1]));assert p not in seen;seen.add(p)
  assert 0<=p[0]<19 and 0<=p[1]<12 and 0<=p[2]<23
  state=int_value(row[b'state'][1])
  if p[1]==11:
   assert state==stone and b'nbt'not in row;removed+=1;continue
  if p[1]==10 and state==air:
   assert b'nbt'not in row;row=dict(row);row[b'state']=(3,struct.pack('>i',stone));filled+=1
  out.append(row)
 assert removed==437 and filled==306 and len(out)==4807
 nbt[b'blocks']=(9,(10,out));nbt[b'size']=(9,(3,[struct.pack('>i',i)for i in (19,11,23)]))
 return gzip.compress(write_nbt(name,nbt),compresslevel=9,mtime=0)
def main():
 p=argparse.ArgumentParser();p.add_argument('--write',action='store_true');a=p.parse_args();out=[]
 for arm in (0,1):
  src=BASE/f'expansion_mine_{arm}.nbt';dst=BASE/f'expansion_mine_low_{arm}.nbt';raw=transform(src.read_bytes())
  if a.write:dst.write_bytes(raw)
  else:assert dst.read_bytes()==raw
  out.append(dict(arm=arm,original=H(src.read_bytes()),lowRoof=H(raw),rows=4807))
 print(json.dumps(out,indent=2))
if __name__=='__main__':main()
