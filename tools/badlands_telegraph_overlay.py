"""Production-only exact crossarm restore: immutable art snapshot stays historical.
weathering.py writes a chain into the two already authored horizontal beam cells;
retain the intended beam and both lower chain segments, existing upper wall posts.
"""
import hashlib,struct
TELEGRAPH_BEAM={(102,41,181):'stripped_spruce_log:axis=x',(106,41,181):'stripped_spruce_log:axis=x'}
def apply_telegraph_beam(raw,palette,meta):
    assert hashlib.sha256(raw).hexdigest()=='1f9421a5270d1b7abceeeccf87f057cc00421d49918578e74f995a293dc6af7c'
    names=palette.decode().splitlines();assert 'chain' in names and 'stripped_spruce_log:axis=x' in names
    result=bytearray(raw)
    def pos(x,y,z):return ((x*224+z)*112+y)*2
    def at(x,y,z):return names[struct.unpack_from('<H',raw,pos(x,y,z))[0]]
    for x,z,h in ((102,209,12),(102,195,11),(104,181,8),(115,167,9)):
        for a in range(x-3,x+4):
            assert at(a,33+h,z)==('chain' if (a,33+h,z) in TELEGRAPH_BEAM else 'stripped_spruce_log:axis=x')
    for (x,y,z),state in TELEGRAPH_BEAM.items():
        assert at(x,y-2,z)==at(x,y-1,z)=='chain' and at(x,y+1,z)=='cobblestone_wall'
        struct.pack_into('<H',result,pos(x,y,z),names.index(state))
    return bytes(result),palette,{**meta,'telegraphBeamOverlay':[dict(position=list(q),before='chain',after=s)for q,s in TELEGRAPH_BEAM.items()]}
