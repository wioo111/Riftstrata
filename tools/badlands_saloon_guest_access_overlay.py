"""Restore ordinary upstairs guest access to the exact reviewed saloon.
Two existing partitions have intentional broken two-high passage openings;
the source author snapshot, beams, flooring, atrium guards and assets remain.
"""
from hashlib import sha256
from struct import unpack_from,pack_into
BASE_GRID='a862c3c1534b185b9e5e9ba44884456d374a55683da1696608e256f2ece219d0'
GUEST_ACCESS={
 (88,41,125):('stripped_mangrove_log','air'),
 (88,42,125):('stripped_mangrove_log','air'),
 (84,41,108):('spruce_planks','air'),
 (84,42,108):('spruce_planks','air'),
}
def apply_guest_access(raw,palette,meta):
 assert sha256(raw).hexdigest()==BASE_GRID
 names=palette.decode().splitlines();assert names[0]=='air'
 def off(x,y,z):return ((x*224+z)*112+y)*2
 def at(*p):return names[unpack_from('<H',raw,off(*p))[0]]
 for x,z in ((88,125),(84,108)):
  assert at(x,40,z) in ('stripped_spruce_log','spruce_planks')
  assert at(x,43,z)!='air'
 # Adjacent jambs and all original support surfaces stay.
 assert at(89,41,125)==at(89,42,125)=='stripped_dark_oak_log'
 assert at(84,41,107)==at(84,42,107)==at(84,41,109)==at(84,42,109)=='spruce_planks'
 for x,z in ((88,124),(88,126),(83,108),(85,108)):
  assert at(x,40,z)=='spruce_planks' and at(x,41,z)==at(x,42,z)=='air'
 assert all(at(x,41,110)=='spruce_fence' for x in range(85,90))
 assert all(at(x,40,111)=='air' for x in range(85,90))
 result=bytearray(raw)
 for q,(before,after) in GUEST_ACCESS.items():
  assert at(*q)==before and after=='air';pack_into('<H',result,off(*q),0)
 return bytes(result),palette,{**meta,'saloonGuestAccessOverlay':[dict(position=list(q),before=b,after=a)for q,(b,a)in GUEST_ACCESS.items()]}
