"""Fresh-version real NBT route, safety-landing, and paired shafts source check.
No native flow, visibility, oxygen timing, chunk generation or player claims.
"""
from pathlib import Path
from collections import deque,Counter
from functools import lru_cache
import gzip,hashlib,json,sys
from generate_marine_shaft_access import ROOT,BASE,PIN,digest,rows,i,read_nbt
R=BASE.parent
C=((0,27),(48,78),(88,0),(8,-78),(-88,-30)); K=((48,27),(88,78),(88,-78),(-88,-78))
PORTS=((5,5),(19,5),(5,19),(19,19));NAMES=('archive','market','foundry','ossuary','relay')
DELTA=((1,0,0),(-1,0,0),(0,1,0),(0,-1,0),(0,0,1),(0,0,-1))
NEUTRAL={'water','bubble_column'}
SWIM=NEUTRAL|{'air','kelp','kelp_plant','spruce_sign','spruce_wall_sign'}
def add(a,b):return a[0]+b[0],a[1]+b[1],a[2]+b[2]
@lru_cache(maxsize=48)
def read(path):
    _,t=read_nbt(gzip.decompress(path.read_bytes()));pal,by=rows(t)
    return {p:(pal[i(r[b'state'][1])][b'Name'][1].decode().split(':')[-1],tuple(sorted((a.decode(),b[1].decode()) for a,b in pal[i(r[b'state'][1])].get(b'Properties',(10,{}))[1].items())),r.get(b'nbt')) for p,r in by.items()}
def get(table,p):return table.get(p,('UNOWNED',(),None))[0]
def state(s,**k):return (s,tuple(sorted(k.items())),None)
def reachable(table,starts,accept):
    seen=set(starts);q=deque(starts)
    assert all(accept(s) for s in starts)
    while q:
        p=q.popleft()
        for d in DELTA:
            n=add(p,d)
            if n not in seen and accept(n):seen.add(n);q.append(n)
    return seen
def path(table,a,b,accept):
    assert accept(a) and accept(b),(a,b,get(table,a),get(table,b))
    seen={a:None};q=deque([a])
    while q:
        p=q.popleft()
        if p==b:
            out=[]
            while p is not None:out.append(p);p=seen[p]
            return list(reversed(out))
        for d in DELTA:
            n=add(p,d)
            if n not in seen and accept(n):seen[n]=p;q.append(n)
    raise AssertionError(('no owned swim path',a,b))
def shaft_check(old,new,up):
    assert set(old)==set(new) and len(new)==675 and all(x[2] is None for x in new.values())
    expected={}
    for y in range(4,25):
        if y%7:
            for x,z in ((0,2),(4,2),(2,0),(2,4)):expected[x,y,z]=state('glass')
    for y in (1,2,3):
        for a in (1,2,3):
            for x,z in ((0,a),(4,a),(a,0),(a,4)):
                if get(old,(x,y,z))!='water':expected[x,y,z]=state('water')
    if not up:
        for x in (1,3):expected[x,0,2]=state('dark_prismarine')
    assert {p for p in old if old[p]!=new[p]}==set(expected)
    assert all(new[p]==s for p,s in expected.items())
    assert new[2,0,2]==state('soul_sand' if up else 'magma_block')
    assert all(new[2,y,2]==state('bubble_column',drag='false' if up else 'true') for y in range(1,25))
    assert all(new[2,y,2]==state('water')for y in (25,26))
    for y in (7,14,21,25,26):
        # All existing directional light layers and top mouth remain.
        assert all(old[p]==new[p] for p in old if p[1]==y)
    assert all(get(new,(x,y,z))=='water'for y in (1,2,3)for a in (1,2,3)for x,z in ((0,a),(4,a),(a,0),(a,4)))
    assert all(get(new,(x,y,z))=='water' for x in (1,2,3) for z in (1,2,3) for y in (25,26))
    lower=[p for p in new if p[1]==0 and 1<=p[0]<=3 and 1<=p[2]<=3 and get(new,p)=='water']
    assert len(lower)==(8 if up else 6)
    # At any point in the sinking source column immediately above the
    # hazard, either side contains a full two-high still-water landing.
    # The first horizontal step exits the down-current; the two lower
    # platforms are solid non-hot floors, not another pull column.
    if not up:
        for x in (1,3):
            assert new[x,0,2]==state('dark_prismarine')
            for h in (1,2,3):
                assert new[x,h,2]==state('water')
                assert new[0 if x==1 else 4,h,2]==state('water')
    return len(expected),lower

def roster(sign,root,fresh):
    c=[(x*sign,z)for x,z in C]; k=[(x*sign,z)for x,z in K]
    out=[(root,(-15,0,-14),0,'root')]
    for i,(x,z) in enumerate(c):
        out.append(('district/body_'+NAMES[i]+'_full',(x-12,12,z-12),0,'body'))
        for a,b in PORTS:out.append(('district/shaft_'+('up' if a==5 else 'down')+('_v2'if fresh else ''),(x-12+a-2,23,z-12+b-2),0,'shaft'))
    for a,b,t in zip(c,c[1:],k):
        face=lambda p:'w'if p[0]<t[0]else'e'if p[0]>t[0]else'n'if p[1]<t[1]else's'
        out.append(('district/turn_'+face(a)+face(b)+'_full',(t[0]-3,13,t[1]-3),0,'turn'))
        for p in (a,b):
            vertical=p[0]==t[0];assert vertical or p[1]==t[1]
            q,corner=(p[1],t[1]) if vertical else (p[0],t[0])
            lo,hi=(q+19,corner-4) if q<corner else (corner+4,q-13)
            length=hi-lo+1;assert length in (18,24,26,32,35,56,58,62,64,74,80)
            out.append(('district/gallery_'+str(length),(p[0]-3,13,lo)if vertical else(lo,13,p[1]+3),0 if vertical else 3,'gallery'))
            for d in (length//4,length//2,3*length//4):out.append(('district/marker_full',(p[0]+5,13,lo+d)if vertical else(lo+d,13,p[1]+5),0,'marker'))
    assert len(out)==62 and Counter(r[3]for r in out)=={'root':1,'body':5,'shaft':20,'gallery':8,'turn':4,'marker':24}
    return out
def rot(p,q):
    x,y,z=p;return ((x,y,z),(-z,y,x),(-x,y,-z),(z,y,-x))[q]
def world(sign,root,fresh):
    out={};owners={}
    for name,origin,q,role in roster(sign,root,fresh):
        for p,row in read(R/(name+'.nbt')).items():
            a=add(origin,rot(p,q));assert a not in out,(name,a,owners.get(a))
            out[a]=row;owners[a]=role
    return out,owners

def air_cavity(t,p):
    # This is static authored sealing, not a tick fluid simulation.
    assert get(t,p)=='air'
    cell=reachable(t,[p],lambda n:get(t,n)=='air')
    assert len(cell)<1000
    for n in cell:
        for d in DELTA:
            q=add(n,d)
            if q in cell:continue
            assert q in t,('unowned air seal',n,q)
            if get(t,q) in NEUTRAL:assert d==(0,-1,0),('side/top fluid',n,q)
    return len(cell)
def city(sign,root):
    original,own=world(sign,root,False);new,own2=world(sign,root,True)
    assert own==own2 and set(original)==set(new)
    changes={p for p in new if new[p]!=original[p]};assert len(changes)==2020
    assert all(own[p]=='shaft' for p in changes)
    # Every previous non-shaft byte-semantic state/BE and authored space untouched.
    a=(-11,48,-5); first=(-11,40,-1);assert get(new,first)=='air'
    # One full original entry -> first breath -> paired lower shaft -> archive
    # refuge -> twenty district shaft tops and all other actual lower/high
    # body refuges. No presumed unowned natural ocean or collision traversal.
    passable=lambda p:get(new,p) in SWIM
    done=reachable(new,[a],passable); assert first in done
    lens={'firstBreath':len(path(new,a,first,passable))-1}
    for x in (-1,1):
        assert all((x,y,7)in done for y in range(17,27))
    safeExit=0;airSizes=[]
    for j,(xx,z) in enumerate(C):
        x=xx*sign; assert (x,14,z) in done
        for dx in (-7,7):
            p=(x+dx,17,z+1);assert p in done and get(new,p)=='air'
            airSizes.append(air_cavity(new,p))
        for a1,b1 in PORTS:
            cx=x-12+a1;cz=z-12+b1
            top=(cx,48,cz);assert top in done
            # Down-current mis-entry: from one voxel above magma, two independent
            # lateral still-water paths into the authored lower body and refuge.
            if a1==19:
                for side in (-1,1):
                    plate=(cx+side,23,cz);exit=(cx+side,24,cz)
                    assert get(new,plate)=='dark_prismarine' and get(new,exit)=='water'
                    assert (cx,24,cz)in done and exit in done
                    # Reaching the lower body never uses the down-current cell
                    # after lateral escape, avoiding the magma hazard.
                    avoid=lambda p:x-12<=p[0]<=x+18 and z-12<=p[2]<=z+18 and 12<=p[1]<=49 and passable(p) and not(p[0]==cx and p[2]==cz and 23<=p[1]<=47)
                    r=path(new,exit,(x+7,17,z+1),avoid)
                    assert all(get(new,p)!='magma_block' for p in r)
                    safeExit+=1
        for a1,b1 in ((27,20),(6,27),(21,27),(27,6),(27,17))[j:j+1]:
            p=(x-12+a1,17,z-12+b1);assert p in done and get(new,p)=='air'
        for a1,b1 in ((4,27),(27,23),(27,4),(27,7),(6,27))[j:j+1]:
            p=(x-12+a1,35,z-12+b1);assert p in done and get(new,p)=='air'
    assert safeExit==20
    # Entry and paired surface return share the original intact start route.
    exit=(-11,48,-6);assert exit in done and get(new,exit)=='water'
    lens['returnFirstBell']=len(path(new,first,exit,passable))-1
    for i in range(4):
        pts={rot(p,i)for p in new};assert len(pts)==len(new)
        assert all(-8<=(8+x)//16<=8 and -8<=(8+z)//16<=8 for x,y,z in pts)
    return dict(root=root,sign=sign,rows=len(new),changed=len(changes),connected=len(done),safeExitRoutes=safeExit,lowerRefugeAirSizes=airSizes,lengths=lens,rigidRotations=4)

def main():
    negatives=0;details={}
    for name in ('up','down'):
        oldpath=BASE/f'shaft_{name}.nbt';assert digest(oldpath.read_bytes())==PIN[name]
        old=read(oldpath);n=read(BASE/f'shaft_{name}_v2.nbt')
        count,lower=shaft_check(old,n,name=='up')
        for p in [(2,0,2),(2,12,2),(0,2,1),(4,5,2),(0,25,2)]+([(1,0,2),(3,0,2)] if name=='down'else []):
            bad=dict(n);bad[p]=state('water') if get(n,p)!='water' else state('prismarine_bricks')
            try:shaft_check(old,bad,name=='up')
            except AssertionError:negatives+=1
            else:raise AssertionError(('accepted unsafe shaft mutation',name,p))
        details[name]=dict(changed=count,lowerSwimCells=len(lower))
    results=[]
    for r in ('trench_living_route','thermal_living_route','trench_living_wreck_pocket_route'):
        for s in (-1,1):
            results.append(city(s,r));print('checked',r,s, file=sys.stderr,flush=True)
    print(json.dumps(dict(scope='real source-only typed route and shaft safety geometry',details=details,cities=results,negativeControls=negatives,actualNative=False,actualFluid=False,actualHuman=False),sort_keys=True))
if __name__=='__main__':main()
