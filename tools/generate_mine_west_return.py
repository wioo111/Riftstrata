"""Generate the two dense port-26 west-core templates from authored port 25.

Canonical station front is unchanged. The rear return wall is recessed one
block, with a complete new inner wall, while preserving fixture/loot/entity
identity. No world/seed input; old assets are read only.
"""
from pathlib import Path
import argparse
import copy
import hashlib
import itertools
import json
import struct

from generate_mine_grade_v3 import rawdoc, put, pos, shift_row
from crafts_stonework_veins import int_value

H = lambda b: hashlib.sha256(b).hexdigest()
BASE = Path(__file__).resolve().parents[1] / "src/main/resources"
FOLDER = Path("data/riftstrata/structures/ancient")
OLD_SHA = (
    "0911672e51c4d9065947e559f356f01b6bc5cec699adea2143bb9abe883f0c6e",
    "156c80ed3c415a545db747793475a0b1b97b1962394ad8d04be5fbc46d4598ec",
)
FULL = {"minecraft:deepslate_bricks", "minecraft:polished_deepslate",
        "minecraft:deepslate_tiles", "minecraft:andesite",
        "minecraft:polished_andesite", "minecraft:tuff",
        "minecraft:cobbled_deepslate", "minecraft:spruce_log",
        "minecraft:stripped_spruce_log"}
AIR = "minecraft:air"
BRICK = "minecraft:deepslate_bricks"


def coords(size, offset=(0, 0, 0)):
    return set(itertools.product(*(range(o, o + n) for o, n in zip(offset, size))))


def render(blob, arm):
    assert H(blob) == OLD_SHA[arm], "unexpected port-25 source; re-review required"
    name, d = rawdoc(blob)
    pal = d[b"palette"][1][1]
    rows = {pos(row): row for row in d[b"blocks"][1][1]}
    before = copy.deepcopy(rows)
    entities = d[b"entities"][1][1]
    assert set(rows) == coords((10, 11, 23)) and len(entities) == (1 if arm == 0 else 0)
    def state(row):
        return pal[int_value(row[b"state"][1])][b"Name"][1].decode()
    def is_full(row):
        return b"nbt" not in row and state(row) in FULL
    brick = pal.index({b"Name": (8, BRICK.encode())})
    chain, chain_dst = (1, 3, 17), (2, 3, 17)
    assert state(rows[chain]) == "minecraft:chain" and state(rows[chain_dst]) == AIR
    assert b"nbt" not in rows[chain] and b"nbt" not in rows[chain_dst]
    rows[chain_dst][b"state"] = rows[chain][b"state"]
    strip = coords((1, 11, 8), (0, 0, 15))
    wall = coords((1, 11, 8), (1, 0, 15))
    for p in strip:
        assert state(rows[p]) == BRICK and b"nbt" not in rows[p]
        del rows[p]
    for p in wall:
        row = rows[p]
        if not is_full(row):
            assert state(row) == AIR or p == chain
            row[b"state"] = (3, struct.pack(">i", brick))
    assert all(is_full(rows[p]) for p in wall)
    changed = {p for p, row in rows.items() if row != before[p]}
    assert len(changed) == 38 and changed <= wall | {chain_dst}
    assert {p: r[b"nbt"] for p, r in rows.items() if b"nbt" in r} == {
        p: r[b"nbt"] for p, r in before.items() if b"nbt" in r}
    specs = (("front", (0, 0, 0), (10, 11, 15)),
             ("return", (1, 0, 15), (9, 11, 8)))
    covered = set()
    out = {}
    for label, offset, size in specs:
        points = coords(size, offset)
        assert not covered & points
        covered |= points
        selected = [shift_row(row, tuple(-v for v in offset))
                    for p, row in rows.items() if p in points]
        assert len(selected) == len(points)
        residents = entities if label == "front" else []
        for e in entities:
            at = tuple(map(int_value, e[b"blockPos"][1][1]))
            assert at in coords((10, 11, 15))
        b = put(name, d, selected, residents, size)
        _, reread = rawdoc(b)
        assert reread[b"size"][1][1] == [struct.pack(">i", v) for v in size]
        assert reread[b"blocks"][1][1] == selected and reread[b"entities"][1][1] == residents
        if label == "return":
            # At canonical (3,8,22) and (5,8,19), flush warm full-block lamps
            # replace two already-dry roof bricks. Same local row occupancy.
            lamp_rows = {(2, 8, 7), (4, 8, 4)}
            rn, rd = rawdoc(b)
            rp = rd[b"palette"][1][1]
            before = copy.deepcopy(rd[b"blocks"][1][1])
            lamp = {b"Name": (8, b"minecraft:ochre_froglight"),
                    b"Properties": (10, {b"axis": (8, b"y")})}
            assert lamp not in rp
            rp.append(lamp)
            for row in rd[b"blocks"][1][1]:
                if pos(row) in lamp_rows:
                    assert b"nbt" not in row and rp[int_value(row[b"state"][1])][b"Name"][1] == BRICK.encode()
                    row[b"state"] = (3, struct.pack(">i", len(rp) - 1))
            assert {pos(x) for x,y in zip(rd[b"blocks"][1][1],before) if x != y} == lamp_rows
            b = put(rn, rd, rd[b"blocks"][1][1], rd[b"entities"][1][1], size)
            _, check = rawdoc(b)
            assert check == rd
        out[f"expansion_mine_grade_west_{arm}_upper_port_26_v4_{label}.nbt"] = b
    assert covered == set(rows) and len(covered) == 2442
    return out


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--source-dir", type=Path, default=BASE)
    ap.add_argument("--output-dir", type=Path, default=BASE)
    ap.add_argument("--check", action="store_true", help="verify existing outputs, write nothing")
    a = ap.parse_args()
    result = {}
    for arm in (0, 1):
        source = a.source_dir / FOLDER / f"expansion_mine_grade_west_{arm}_upper_port_25_v3.nbt"
        for n, b in render(source.read_bytes(), arm).items():
            dest = a.output_dir / FOLDER / n
            if dest.exists() or dest.is_symlink() or a.check:
                assert dest.is_file() and not dest.is_symlink() and dest.read_bytes() == b, dest
            else:
                dest.parent.mkdir(parents=True, exist_ok=True)
                with dest.open("xb") as f:
                    f.write(b)
            result[str(FOLDER / n)] = H(b)
    print(json.dumps(result, sort_keys=True, indent=2))


if __name__ == "__main__":
    main()
