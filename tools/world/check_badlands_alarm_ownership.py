#!/usr/bin/env python3
"""Source-contract checks and deterministic warning-slot model (NOT Forge)."""
import copy
import json
import subprocess
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "src/main/java/dev/riftstrata/world/badlands"
A = (SRC / "BadlandsProductionAtmosphere.java").read_text()
E = (SRC / "BadlandsProductionEncounters.java").read_text()
resource = "src/main/resources/data/riftstrata/badlands_production/integration.json"
path = ROOT / resource
data = json.loads(path.read_bytes() if path.exists() else subprocess.check_output(
    ["git", "show", "HEAD:" + resource], cwd=ROOT))
alarm = data["areas"]["alarm"]
SPAWN = alarm["spawn_tick"]
CUES = [c["tick"] for c in alarm["cues"]]
assert SPAWN == 17 and CUES == [0, 14]
assert [s["block"] for s in alarm["spawn_feet"]] == [[125, 40, 127], [116, 35, 111]]
for group in ("gate", "alarm"):
    for suffix, both in (("BothSitesEligible", "true"), ("HasLiveOwner", "false")):
        assert f'{group}{suffix}(ServerLevel l,BadlandsProductionTown.Instance i)' in E
        assert f'warningPairHasOwners(l,i,"{group}",{both})' in E
assert "if(both&&!first||!both&&first)return first;" in E
assert "alarmBothSitesEligible(p.serverLevel(),i)" in A
assert "alarmHasLiveOwner(level,i)" in A
assert '("gate".equals(area)||"alarm".equals(area))?warningSiteHasLiveOwner' in E
assert "Blocks.TRIPWIRE_HOOK" in A and "TripWireHookBlock.POWERED" in A
assert "s.due[site]=time+60" in A and "READY_WAIT=200" in A
assert "if(!s.committed&&!s.complete)return null;" in A
assert "if(old!=null)return old.getType()" in E
assert "case SPAWNED,SKIP -> {s.done|=bit;s.committed=true;}" in A

@dataclass
class Slot:
    elapsed: int = 0
    done: set = field(default_factory=set)
    retry: set = field(default_factory=set)
    due: list = field(default_factory=lambda: [0, 0])
    wait: list = field(default_factory=lambda: [0, 0])
    committed: bool = False
    complete: bool = False

class Town:
    def __init__(self, corrected=True):
        self.corrected = corrected
        self.slot = None
        self.births = []
        self.cues = []
        self.attempts = []

    def tick(self, *, pulse=False, participants=(True, True), in_town=True,
             ordinary=True, normal=True, spawning=True, ready=(True, True),
             outcomes=("SPAWNED", "SPAWNED")):
        owners = tuple(bool(x and ordinary and normal and spawning) for x in participants)
        if not in_town:
            if self.slot and not self.slot.committed:
                self.slot = None
            elif self.slot:
                self.slot.done = {0, 1}
            return
        if self.slot is None:
            if not pulse or self.corrected and not all(owners):
                return
            self.slot = Slot()
        s = self.slot
        if s.complete:
            return
        t = s.elapsed
        if self.corrected and t >= SPAWN and not s.committed and not any(owners):
            self.slot = None
            return
        if t == SPAWN:
            waiting = False
            for n in range(2):
                if n not in s.done and n not in s.retry and owners[n] and not ready[n]:
                    s.wait[n] += 1
                    if s.wait[n] >= 200:
                        s.done.add(n)
                        s.committed = True
                    else:
                        waiting = True
            if waiting:
                return
        awaiting = False
        if t >= SPAWN:
            for n in range(2):
                if n in s.done or t < s.due[n]:
                    continue
                result = outcomes[n] if owners[n] else "SKIP"
                self.attempts.append((t, n, result))
                if result == "RETRY_NOT_READY":
                    s.wait[n] += 1
                    if s.wait[n] >= 200:
                        s.done.add(n)
                        s.committed = True
                    elif n not in s.retry and t == SPAWN:
                        awaiting = True
                    else:
                        s.due[n] = t + 1
                elif result == "RETRY_OCCUPIED" and n not in s.retry:
                    s.retry.add(n)
                    s.due[n] = t + 60
                    s.wait[n] = 0
                    s.committed = True
                else:
                    if result == "SPAWNED":
                        assert n not in self.births, "duplicate site birth"
                        self.births.append(n)
                    s.done.add(n)
                    s.committed = True
        if awaiting:
            return
        if t in CUES:
            self.cues.append(t)
        if t >= SPAWN and s.done == {0, 1}:
            s.complete = s.committed = True
        s.elapsed += 1

    def advance(self, n, **kwargs):
        for _ in range(n):
            self.tick(**kwargs)

    def reload(self):
        # Slot.read deliberately drops uncommitted warnings.
        self.slot = copy.deepcopy(self.slot) if self.slot and self.slot.committed else None

cases = []
def record(name):
    cases.append(name)

for condition in (dict(participants=(False, False)), dict(ordinary=False),
                  dict(normal=False), dict(spawning=False)):
    t = Town()
    t.tick(pulse=True, **condition)
    assert t.slot is None and not t.cues
    t.tick(pulse=True)
    t.advance(SPAWN)
    assert t.births == [0, 1]
    record(str(condition))
# Baseline model reproduces the source-level peaceful consumption.
old = Town(False)
old.tick(pulse=True, normal=False)
old.advance(SPAWN, normal=False)
assert old.slot.complete and not old.births
old.tick(pulse=True)
assert not old.births
record("baseline peaceful SKIP consumes slot")
# Same-town retreat cancels a warning before any disposition.
t = Town()
t.tick(pulse=True)
t.advance(SPAWN, participants=(False, False))
assert t.slot is None and not t.births
t.tick(pulse=True)
t.advance(SPAWN)
assert t.births == [0, 1]
record("same-town retreat then fresh pulse")
# Multiplayer leaves one site's owner: preserve site-specific disposition.
t = Town()
t.tick(pulse=True)
t.advance(SPAWN, participants=(False, True))
assert t.births == [1] and t.slot.complete and t.attempts[0] == (17, 0, "SKIP")
record("one remaining owner")
# Original impulse can fall immediately. Committed reentry/reload cannot rebirth.
t = Town()
t.tick(pulse=True)
t.advance(SPAWN)
assert t.births == [0, 1] and t.cues == [0, 14]
t.reload()
t.tick(in_town=False)
t.advance(100, pulse=True)
assert t.births == [0, 1]
record("normal wire release, reload, repeated pulse")
# Native preflight delays all at spawn offset; no duplicate warning.
t = Town()
t.tick(pulse=True)
t.advance(SPAWN-1)
t.advance(3, ready=(False, True))
assert t.slot.elapsed == 17 and not t.births and t.cues == [0, 14]
t.tick()
assert t.births == [0, 1]
record("preflight delayed readiness")
# Partial disposition after initial preflight, then reload/retry at same offset.
t = Town()
t.tick(pulse=True)
t.advance(SPAWN-1)
t.tick(outcomes=("SPAWNED", "RETRY_NOT_READY"))
assert t.slot.committed and t.slot.elapsed == 17 and t.births == [0]
t.reload()
t.tick()
assert t.births == [0, 1] and t.slot.complete
record("partial native disposition, reload, no duplicate")
# Occupied slot gets original +60 retry; other site is never attempted twice.
t = Town()
t.tick(pulse=True)
t.advance(SPAWN-1)
t.tick(outcomes=("RETRY_OCCUPIED", "SPAWNED"))
assert t.slot.due[0] == 77 and t.births == [1]
t.reload()
t.advance(59)
assert t.births == [1]
t.tick()
assert t.births == [1, 0] and t.slot.complete
record("occupied retry +60 and reload")
# Second occupancy terminates, no endless reinforcement.
t = Town()
t.tick(pulse=True)
t.advance(SPAWN-1)
t.tick(outcomes=("RETRY_OCCUPIED", "SPAWNED"))
t.advance(60, outcomes=("RETRY_OCCUPIED", "SPAWNED"))
assert t.slot.complete and t.births == [1]
record("second occupancy terminal")
# Depart after a committed site: pending retry is consumed as original.
t = Town()
t.tick(pulse=True)
t.advance(SPAWN-1)
t.tick(outcomes=("RETRY_OCCUPIED", "SPAWNED"))
t.tick(in_town=False)
t.reload()
t.advance(100, pulse=True)
assert t.births == [1]
record("committed site departure and reload")
print(json.dumps({"scope": "static source and deterministic state-transition model, not native",
                  "cases": cases, "passed": len(cases), "native": "NOT_RUN"}, indent=2))
