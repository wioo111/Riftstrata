#!/usr/bin/env python3
"""Stage an isolated #329 variant of DailyContactAudit. No Java is launched here.
Use --daily /checkout/tools/fixtures/combat/daily --workspace /cloud-workspace --out /cloud-workspace/new-dir.
Run the resulting daily/run.py only through the original exclusive cloud lane after a fresh official build.
The original test remains unchanged. Any change to a borrowed file requires a fresh integration review.
"""
import argparse
import ast
import hashlib
import json
from pathlib import Path

PINS = {
    'daily/DailyContactAudit.java': '4208889183fd4470f5e6d3ca07913c95996a23fef9a9dc66ca8d781a84394bad',
    'daily/run.py': '335b3140d692cd6e83352d454cca24fb9454436ebfb648f7f67ec3bcfc291284',
    'daily/META-INF-mods.toml': 'fd89f558188717e8f2ec19444a2c136e1fe4515123c4bf6ab00e759188d88862',
    'cloud_lane_gate.py': 'a65ea07928e5596a84518c93e5b62efa360208d5c5605bf0f1d5b45f04989834',
}

OBS = r'''
    // Read-only witness: no direct call to an event handler, no artificial EnteringSection
    // event or gate writes. Fail if the actual per-player probe was not admitted.
    Object gate()throws Exception{
        var type=Class.forName("dev.riftstrata.world.wildlife.EverydayWildContact");
        var f=type.getDeclaredField("NEXT");f.setAccessible(true);
        return ((Map<?,?>)f.get(null)).get(p.getUUID());
    }
    long[] deadlines()throws Exception{
        var g=gate();need(g!=null,"actual everyday contact gate");
        var f=g.getClass().getDeclaredField("next");f.setAccessible(true);
        var next=((long[])f.get(g)).clone();
        need(next.length==3,"expected CHOP, WATER, WALK");return next;
    }
    boolean woodDone(){
        var a=w.getServer().getAdvancements().getAdvancement(new ResourceLocation("riftstrata:long_night/trail/wood"));
        need(a!=null,"unchanged wood advancement exists");
        return p.getAdvancements().getOrStartProgress(a).isDone();
    }
    Object prior; long walkAt,actionAt; int crossed; boolean crossing;
    void onSection(net.minecraftforge.event.entity.EntityEvent.EnteringSection e){
        if(crossing&&e.getEntity()==p&&e.didChunkChange())crossed++;
    }
    void emptyWalk(double dx)throws Exception{
        need(w.isNight()&&actor==null,"empty night lane");
        need(w.getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(14,8,14),
            m->dev.riftstrata.world.wildlife.LongNightCreatures.isLongNightCreature(m)).isEmpty(),
            "no incidental long-night actor before actual walk");
        p.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(0,-.08,0));
        need(p.onGround()&&!p.isCrouching()&&!p.isInWater(),"ordinary grounded start");
        Vec3 from=p.position();walkAt=w.getGameTime();crossed=0;crossing=true;
        try{p.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(dx,-.08,0));}finally{crossing=false;}
        need(crossed==1&&p.onGround()&&Math.abs(p.getX()-from.x-dx)<.001,"one real chunk transition by collision");
        prior=gate();var d=deadlines();
        need(d[2]==walkAt+160&&d[0]<=walkAt&&d[1]<=walkAt,"WALK alone reserved");
        row(dx<0?"empty_walk_to_tree":"empty_walk_to_water","gameTime",walkAt,
            "xBefore",from.x,"xAfter",p.getX(),"chunkChanges",crossed,"probeDeadlines",d);
    }
    void checkEmpty(int action)throws Exception{
        var d=deadlines();var now=w.getGameTime();
        need(now>walkAt&&now<walkAt+160&&prior==gate()&&d[action]<=now&&d[2]==walkAt+160,
            "empty walk did not block deliberate action");
    }
    void expected(String name)throws Exception{
        need(sounds.equals(List.of("riftstrata:night."+name)),"exact single .47 real actor cue "+sounds);
        var d=deadlines();need(d[0]==d[1]&&d[1]==d[2]&&d[0]>=actionAt+160&&d[0]<=actionAt+170&&prior!=gate(),
            "real response replaces pending siblings with shared cooldown");
    }
    void logCut(ItemStack stack){
        var q=origin.offset(2,1,0);set(q,Blocks.OAK_LOG.defaultBlockState());beforeMined=mined();sounds.clear();
        held(stack);actionAt=w.getGameTime();
        need(p.gameMode.destroyBlock(q),"real log removed through native survival game mode");
    }
    void counted(){
        need(mined()==beforeMined+1&&!w.getBlockState(origin.offset(2,1,0)).is(BlockTags.LOGS),"actual mined stat + removal");
    }
    void screen(boolean wool){
        for(int z=-8;z<=8;z++)for(int y=0;y<=5;y++)
            set(origin.offset(5,y,z),(wool?Blocks.WHITE_WOOL:Blocks.STONE).defaultBlockState());
    }
'''

STAGES = r'''
                case 0 -> {arena();movePlayer(origin,-90,0);deadline=ticks+170;stage=18;}
                case 18 -> {placeMob("wendigo",10,0);deadline=ticks+20;stage=10;}
                case 10 -> {
                    need(p.getInventory().isEmpty()&&mined()==0&&!woodDone(),"fresh empty-handed player");
                    need(actor.isAlive()&&actor.getTarget()==null&&!actor.isNoAi(),"awake existing actor before first log");
                    prior=gate();logCut(ItemStack.EMPTY);
                    deadline=ticks+10;stage=11;
                }
                case 11 -> {
                    counted();expected("wendigo.breath");need(woodDone(),"first-trail observation retained");
                    row("first_hand_log","mined",mined(),"woodObserved",woodDone(),"existingActor",actor.getUUID(),
                        "nativeSound",List.copyOf(sounds),"probeDeadlines",deadlines());
                    var old=actor.getUUID();removeMob();placeMob("wendigo",10,0);
                    need(!old.equals(actor.getUUID()),"fresh second actor avoids per-mob lock");prior=gate();
                    logCut(new ItemStack(Items.IRON_AXE));deadline=ticks+10;stage=12;
                }
                case 12 -> {
                    counted();need(prior==gate()&&sounds.isEmpty()&&woodDone(),"no duplicate contact in shared cooldown");
                    row("cooldown_axe","mined",mined(),"existingActor",actor.getUUID(),"nativeSound",List.copyOf(sounds));
                    removeMob();deadline=ticks+180;stage=13;
                }
                case 13 -> {
                    screen(true);placeMob("wendigo",10,0);prior=gate();logCut(new ItemStack(Items.IRON_AXE));
                    need(deadlines()[0]==w.getGameTime()+160,"wool test actually admitted");
                    deadline=ticks+10;stage=14;
                }
                case 14 -> {
                    counted();need(prior==gate()&&sounds.isEmpty()&&actor.isAlive()&&actor.getTarget()==null,
                        "wool screen suppresses this live awake actor");
                    row("wool_axe","mined",mined(),"existingActor",actor.getUUID(),"nativeSound",List.copyOf(sounds));
                    removeMob();screen(false);deadline=ticks+180;stage=15;
                }
                case 15 -> {emptyWalk(-.85);deadline=ticks+5;stage=16;}
                case 16 -> {checkEmpty(0);placeMob("wendigo",10,0);deadline=ticks+30;stage=1;}
                case 17 -> {emptyWalk(.85);deadline=ticks+5;stage=3;}
'''


def replace(text, old, new):
    if text.count(old) != 1:
        raise ValueError('unexpected upstream anchor: ' + old)
    return text.replace(old, new)


def variant(s):
    s = replace(s, '    void tick(TickEvent.ServerTickEvent e){', OBS + '\n    void tick(TickEvent.ServerTickEvent e){')
    s = replace(s, 'b.addListener(this::start);', 'b.addListener(this::start);b.addListener(this::onSection);')
    s = replace(s, 'origin=new BlockPos(sp.getX(),132,sp.getZ());',
                'origin=new BlockPos((sp.getX()>>4)<<4,132,sp.getZ());')
    s = replace(s, '                case 0 -> {arena();placeMob("wendigo",10,0);movePlayer(origin,-90,0);deadline=ticks+30;stage=1;}', STAGES)
    s = replace(s, 'case 1 -> {', 'case 1 -> {\n                    checkEmpty(0);actionAt=w.getGameTime();')
    s = replace(s, 'row("chop",', 'expected("wendigo.breath");row("chop","walkAgeAtAction",actionAt-walkAt,')
    s = replace(s, 'removeMob();deadline=ticks+180;stage=3;', 'removeMob();deadline=ticks+180;stage=17;')
    s = replace(s, 'placeMob("drowner",9,0);movePlayer(origin,-90,24);',
                'checkEmpty(1);placeMob("drowner",9,0);p.setYRot(-90);p.setXRot(24);p.setYHeadRot(-90);')
    s = replace(s, 'case 4 -> {', 'case 4 -> {\n                    checkEmpty(1);actionAt=w.getGameTime();')
    s = replace(s, 'row("water",', 'expected("drowner.reverse");row("water","walkAgeAtAction",actionAt-walkAt,')
    return s


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--daily', type=Path, default=Path(__file__).resolve().parent)
    p.add_argument('--workspace', type=Path, required=True)
    p.add_argument('--out', type=Path, required=True)
    a = p.parse_args()
    root, source, out = a.workspace.resolve(strict=True), a.daily.resolve(strict=True), a.out.resolve()
    if source.name != 'daily' or not source.is_relative_to(root) or not out.is_relative_to(root) or out.exists():
        raise ValueError('existing cloud workspace, exact upstream daily dir and new output only')
    data = {}
    for key, expected in PINS.items():
        raw = (source.parent / key).read_bytes()
        if hashlib.sha256(raw).hexdigest() != expected:
            raise ValueError('unexpected upstream: ' + key)
        data[key] = raw
    key = 'daily/DailyContactAudit.java'
    data[key] = variant(data[key].decode()).encode()
    runner = replace(data['daily/run.py'].decode(), "==['chop','water','canceled_real_fish'",
                     "==['first_hand_log','cooldown_axe','wool_axe','empty_walk_to_tree','chop',"
                     "'empty_walk_to_water','water','canceled_real_fish'")
    runner = replace(runner, 'Controlled actual native axe, source water,',
                     'Controlled empty-hand, cooldown, wool, empty WALK before axe and bucket,')
    ast.parse(runner)
    data['daily/run.py'] = runner.encode()
    out.mkdir(mode=0o700)
    (out / 'daily').mkdir(mode=0o700)
    for key, content in data.items():
        with (out / key).open('xb') as f:
            f.write(content)
        if (out / key).read_bytes() != content:
            raise ValueError('staging readback: ' + key)
    print(json.dumps({'scope': 'isolated source staged only; no Java, Forge, GUI or survival run',
                      'upstream': PINS, 'staged': {k:hashlib.sha256(v).hexdigest() for k,v in data.items()}},
                     sort_keys=True))


if __name__ == '__main__':
    main()
