"""Production-only correction of one fixed guard foot; frozen art remains original."""
import hashlib
import json
import struct

ART_INTEGRATION_SHA = '2a64944d938effa58fcb71ddb104d1e38ab4624a6b10fc1260dad9716e06a17e'
GUARD_SLOT = dict(area='mine', site=1, entity='riftstrata:acid_beetle',
                  before=[109, 15, 59], after=[104, 15, 64])
RAILS = {'rail', 'powered_rail', 'detector_rail', 'activator_rail'}


def apply_guard_slot(source, grid, palette, manifest):
    assert hashlib.sha256(source).hexdigest() == ART_INTEGRATION_SHA
    index = json.loads(source)
    assert (json.dumps(index, ensure_ascii=False, indent=2)+'\n').encode() == source
    area = index['areas'][GUARD_SLOT['area']]
    slot = area['spawn_feet'][GUARD_SLOT['site']]
    assert slot == dict(entity=GUARD_SLOT['entity'], block=GUARD_SLOT['before'])
    assert index['size'] == [224, 112, 224] and len(grid) == 224*224*112*2
    pal = palette.decode().splitlines()

    def block(x, y, z):
        assert 0 <= x < 224 and 0 <= z < 224 and 0 <= y < 112
        return pal[struct.unpack_from('<H', grid, ((x*224+z)*112+y)*2)[0]]

    # Original recorded obstruction and same authored mining work area.
    assert block(*GUARD_SLOT['before']).split(':', 1)[0] in RAILS
    x, y, z = GUARD_SLOT['after']
    assert all(a <= p <= b for a, p, b in zip(*[area['bounds_inclusive'][0], [x,y,z], area['bounds_inclusive'][1]]))
    assert block(x,y-1,z) == 'andesite'
    for xx in range(x-1,x+2):
        for zz in range(z-1,z+2):
            assert block(xx,y-1,zz) in {'andesite','tuff','coarse_dirt','gravel'}
            assert all(block(xx,yy,zz) == 'air' for yy in range(y,y+3))
    slot['block'] = list(GUARD_SLOT['after'])
    sites = [s for a in index['areas'].values() for s in a['spawn_feet']]
    assert len(sites) == len({tuple(s['block']) for s in sites}) == 23
    assert all(block(*s['block']).split(':',1)[0] not in RAILS for s in sites)
    return (json.dumps(index, ensure_ascii=False, indent=2)+'\n').encode(), {
        **manifest, 'artIntegrationSHA': ART_INTEGRATION_SHA, 'guardSlotOverlay': GUARD_SLOT}
