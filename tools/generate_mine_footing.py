"""Generate seven finite full-brick foundation assets; no terrain or seed input.
Only d rows below the existing anchor are written. The caller proves exact
protected clearance, pure-water sequence, terminal dry anchor + untouched
bearing below. The old West-26 front/return are unchanged and reused.
"""
from pathlib import Path
import argparse
import hashlib
import json
import struct
import gzip
from generate_mine_grade_v3 import rawdoc, put, pos, ints
from crafts_stonework_veins import int_value

BASE=Path(__file__).resolve().parents[1]/"src/main/resources"
FOLDER=Path("data/riftstrata/structures/ancient")
BRICK=b"minecraft:deepslate_bricks"
def render(source):
    name, d=rawdoc(source)
    assert set(d)=={b"DataVersion",b"size",b"palette",b"blocks",b"entities"}
    assert d[b"DataVersion"][0]==3
    # No copied original structure row, props, tag, entity or oversized palette.
    root={b"DataVersion":d[b"DataVersion"], b"palette":(9,(10,[{b"Name":(8,BRICK)}]))}
    out={}
    for depth in range(1,8):
        rows=[{b"pos":ints((0,y,0)),b"state":(3,struct.pack(">i",0))} for y in range(depth)]
        n=f"expansion_mine_grade_west_footing_v5_depth_{depth}.nbt"
        raw=put(name,root,rows,[],(1,depth,1))
        rn, rd=rawdoc(raw)
        assert rn==name and set(rd)==set(d)
        assert rd[b"DataVersion"]==d[b"DataVersion"] and rd[b"palette"]==root[b"palette"]
        assert tuple(map(int_value,rd[b"size"][1][1]))==(1,depth,1)
        assert rd[b"blocks"][1][1]==rows and rd[b"entities"][1][1]==[]
        assert {pos(r)for r in rd[b"blocks"][1][1]}=={(0,y,0)for y in range(depth)}
        assert all(set(r)=={b"pos",b"state"} and int_value(r[b"state"][1])==0 for r in rd[b"blocks"][1][1])
        out[n]=raw
    return out
def main():
    ap=argparse.ArgumentParser(description=__doc__);ap.add_argument("--check",action="store_true");a=ap.parse_args()
    # Both old arm assets carry the exact original DataVersion/name.
    old=[BASE/FOLDER/f"expansion_mine_grade_west_{arm}_upper_port_26_v4_front.nbt"for arm in (0,1)]
    prev=render(old[0].read_bytes());assert prev==render(old[1].read_bytes())
    result={}
    for n,b in prev.items():
        p=BASE/FOLDER/n
        if p.exists() or p.is_symlink() or a.check:
            assert not p.is_symlink() and p.is_file() and p.read_bytes()==b,p
        else:
            with p.open("xb")as f:f.write(b)
        result[n]=hashlib.sha256(b).hexdigest()
    print(json.dumps(result,indent=2,sort_keys=True))
if __name__=="__main__":main()
