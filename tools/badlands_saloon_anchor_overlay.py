"""Production-only local saloon roof/pendant anchoring, historical art unchanged.
Only five cells: preserve exact chain/web counts and the lower iron-bar ornament.
"""
import hashlib,struct
SALOON_ANCHOR={(102,46,124):('air','dark_oak_log:axis=x'),(87,43,115):('chain','dark_oak_log:axis=z'),(87,43,116):('air','dark_oak_log:axis=z'),(87,42,116):('cobweb','chain'),(87,43,117):('air','cobweb')}
def apply_saloon_anchor(raw,palette,meta):
    assert hashlib.sha256(raw).hexdigest()=='555e4a564eb507e810b72a41c76e9ec5c9d3a60bf867f02fb02fcaf3b2f5d13a'
    names=palette.decode().splitlines()
    result=bytearray(raw)
    def pos(x,y,z):return ((x*224+z)*112+y)*2
    def at(x,y,z):return names[struct.unpack_from('<H',raw,pos(x,y,z))[0]]
    assert at(101,46,124)=='stripped_dark_oak_log' and at(103,46,124)=='dark_oak_log:axis=z'
    assert all(at(87,y,115)=='chain' for y in range(42,50))
    assert all(at(87,y,116)=='chain'for y in range(38,42)) and at(87,37,116)=='iron_bars'
    for q,(before,after) in SALOON_ANCHOR.items():
        assert at(*q)==before and after in names
        struct.pack_into('<H',result,pos(*q),names.index(after))
    return bytes(result),palette,{**meta,'saloonAnchorOverlay':[dict(position=list(q),before=b,after=a)for q,(b,a) in SALOON_ANCHOR.items()],'saloonAnchorBand':dict(column=[102,124],before=[30,40],after=[30,46],addedAirY=[41,42,43,44,45],addedSolidY=46)}
