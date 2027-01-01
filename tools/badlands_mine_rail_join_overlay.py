"""Restore the one missing authored underground rail at z80 (new world only)."""
from hashlib import sha256
from struct import unpack_from,pack_into
BASE_GRID="c1bee2d5db13065260b0b0f6a6f3aacf21b3e90dd290c179b7c83e7c5d7b607f"
MINE_RAIL_JOIN={
 (98,14,80):("gravel","stripped_spruce_log:axis=x"),
 (98,15,80):("air","rail:shape=north_south"),
}
def apply_mine_rail_join(raw,palette,meta):
 assert sha256(raw).hexdigest()==BASE_GRID
 names=palette.decode().splitlines()
 def off(x,y,z):return ((x*224+z)*112+y)*2
 def at(x,y,z):return names[unpack_from("<H",raw,off(x,y,z))[0]]
 assert at(98,15,79)==at(98,15,81)=="rail:shape=north_south"
 assert at(98,13,80)=="stone"
 assert all(at(98,y,z)=="air" for y in (16,17) for z in (79,80,81))
 result=bytearray(raw)
 for q,(before,after) in MINE_RAIL_JOIN.items():
  assert at(*q)==before and after in names
  pack_into("<H",result,off(*q),names.index(after))
 return bytes(result),palette,{**meta,"mineRailJoinOverlay":[dict(position=list(q),before=b,after=a) for q,(b,a) in MINE_RAIL_JOIN.items()],"mineRailJoinBand":dict(column=[98,80],before=[11,35],after=[10,35])}
