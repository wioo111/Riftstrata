"""Separate production-only saloon rear kitchen art correction; no terrain or loot change.
Original author snapshot and all prior reviewed overlays remain unchanged.
"""
import hashlib,struct
BASE_GRID='ae260964b974dca91562778d0353a34f4b63dc4c47ffb362d8824e47ce4a93ad'
REAR_KITCHEN={}
def put(p,b,a):
 assert p not in REAR_KITCHEN;REAR_KITCHEN[p]=(b,a)
# Rear service doorway: actual footings, jambs and lintel support the copper
# roof edge. Existing double native open doors and three-high throat remain.
for z,roof in ((101,41),(104,42)):
 put((78,34,z),'oak_planks','smooth_red_sandstone')
 for y in (35,36,37,39):put((78,y,z),'mud_bricks','stripped_dark_oak_log')
 for y in range(40,roof):put((78,y,z),'air','stripped_dark_oak_log')
for z in range(101,105):put((78,38,z),'mud_bricks','dark_oak_log:axis=z')
# Rear wall's two existing corners are actual eave bearings, not trim.
for z in (99,106):
 put((78,34,z),'oak_planks','stone_bricks')
 for y in range(35,40):put((78,y,z),'mud_bricks','stripped_dark_oak_log')
for z in (100,105):put((78,35,z),'mud_bricks','stone_bricks')
# Four existing smokers and chimney have a legible nonflammable hearth:
# a brick work-side heat shield and stone floor pad, no new appliances.
for x in range(84,88):
 for y in range(35,38):put((x,y,99),'mud_bricks','bricks')
 for z in (100,101):put((x,34,z),'oak_planks','stone_bricks')
for x in (86,87):
 for y in (38,39):put((x,y,99),'mud_bricks','bricks')
# Warm working light hung from the actual copper roof above the open bay.
put((81,40,103),'air','chain');put((81,39,103),'air','lantern:hanging=true')
def apply_rear_kitchen(raw,palette,meta):
 assert hashlib.sha256(raw).hexdigest()==BASE_GRID
 names=palette.decode().splitlines();result=bytearray(raw)
 def offset(x,y,z):return ((x*224+z)*112+y)*2
 def at(*p):return names[struct.unpack_from('<H',raw,offset(*p))[0]]
 for z,roof in ((101,41),(104,42)):assert at(78,roof,z)=='weathered_cut_copper' and at(78,33,z)!='air'
 assert at(78,40,99)=='weathered_cut_copper' and at(78,40,106)=='spruce_planks' and all(at(78,33,z)=='red_sandstone'for z in (99,106))
 assert at(81,41,103)=='weathered_cut_copper'
 assert all(at(x,35,100)=='smoker:facing=south'for x in range(84,88))
 assert all(at(x,y,100)=='bricks'for x in (86,87)for y in range(36,44))
 for p,(b,a) in REAR_KITCHEN.items():
  assert at(*p)==b and a in names,(p,at(*p),b,a)
  struct.pack_into('<H',result,offset(*p),names.index(a))
 return bytes(result),palette,{**meta,'rearKitchenArtOverlay':[dict(position=list(p),before=b,after=a)for p,(b,a)in REAR_KITCHEN.items()]}
