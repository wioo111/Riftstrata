"""Two original terminal rails: native brake, timber end stop, floor button."""
from hashlib import sha256
from struct import unpack_from, pack_into
from badlands_mine_traction_overlay import POINTS, POWERED, TRACTION
BASE_GRID = '49776cb3c5a5b43d738366233ee5af75c29505e8a5adef41b13f86352f86a14c'
BASE_PALETTE = '8b85771d6ad9f93f8071cefac14bf0324944bd08e8783e0a196d25a391e0a5b2'
BRAKE = 'powered_rail:shape=north_south,powered=false'
BUMPER = 'stripped_spruce_log:axis=x'
BOTTOM_BUTTON = 'stone_button:face=floor,facing=south,powered=false'
TOP_BUTTON = 'stone_button:face=floor,facing=north,powered=false'
STATION_PALETTE_APPEND = (BRAKE, BOTTOM_BUTTON, TOP_BUTTON)
STATION_CHANGES = {
    POINTS[0]: ('rail:shape=north_south', BRAKE),
    (109,15,48): ('air', BUMPER),
    (109,16,48): ('air', BOTTOM_BUTTON),
    POINTS[67]: ('rail:shape=north_south', BRAKE),
    (98,25,106): ('air', BUMPER),
    (98,26,106): ('air', TOP_BUTTON),
}
# Exact original side platforms and lantern, not edited by the station.
STATIONS = ((0,-1,1), (67,1,66))
def station_geometry(get):
    for i, outside, inside in STATIONS:
        x,y,z=POINTS[i]
        if get(x,y,z) != 'rail:shape=north_south':return False
        if get(x,y-1,z) not in ('andesite','stripped_spruce_log:axis=x'):return False
        if get(x,y-1,z+outside)!='andesite':return False
        if any(get(x,y+d,z+outside)!='air' for d in (0,1)):return False
        if any(get(x,y+d,z)!='air' for d in (1,2)):return False
        if get(*POINTS[inside])!='rail:shape=north_south':return False
        if i in POWERED or inside in POWERED:return False
        # Both existing lateral exit spaces remain, no switches or posts.
        for dx in (-1,1):
            if get(x+dx,y-1,z) not in ('andesite','coarse_dirt','tuff','stripped_spruce_log:axis=x'):return False
            if any(get(x+dx,y+d,z)!='air' for d in (0,1,2)):return False
        # Any existing nearby powered/sensitive component must match the exact
        # original traction overlay; no unrecognised live wiring on station cells.
        for a in range(x-2,x+3):
            for b in range(y-2,y+3):
                for c in range(z-2,z+3):
                    q=(a,b,c);name=get(*q).split(':')[0]
                    if any(s in name for s in ('redstone','lever','button','piston','door','tripwire','pressure_plate','repeater','comparator','dispenser','dropper','detector','observer','powered_rail','activator')):
                        if q not in TRACTION or get(*q)!=TRACTION[q][1]:return False
    return get(98,27,106)=='lantern:hanging=true' and get(98,28,106)=='chain'
def apply_mine_stations(raw,palette,meta):
    assert sha256(raw).hexdigest()==BASE_GRID and sha256(palette).hexdigest()==BASE_PALETTE
    names=palette.decode().splitlines()
    assert all(n not in names for n in STATION_PALETTE_APPEND)
    names+=list(STATION_PALETTE_APPEND)
    def off(x,y,z):return ((x*224+z)*112+y)*2
    def get(x,y,z):return names[unpack_from('<H',raw,off(x,y,z))[0]]
    assert station_geometry(get), 'station preconditions'
    result=bytearray(raw)
    for q,(before,after) in STATION_CHANGES.items():
        assert get(*q)==before and after in names
        pack_into('<H',result,off(*q),names.index(after))
    return bytes(result),palette+('\n'.join(STATION_PALETTE_APPEND)+'\n').encode(),{
        **meta,'mineStationOverlay':[dict(position=list(q),before=b,after=a) for q,(b,a) in STATION_CHANGES.items()]}
