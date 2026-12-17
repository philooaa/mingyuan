"""Run only on an isolated pre-conversion fixture with legacy adjustments."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys

script = Path(__file__).resolve().parents[1] / "schedule_maintenance.py"
schema = os.environ["MYSQL_DATABASE"]
if not re.fullmatch(r"codex_schedule_[a-f0-9]{32}", schema) or int(os.environ["MYSQL_PORT"]) == 3306:
    raise SystemExit("Use a disposable schema on a dedicated test port")
jar, root = sys.argv[1:]
common = [sys.executable, str(script), "--jar", jar, "--backup-root", root, "--maintenance-window"]


def run(action, preview=None, fail=False):
    args = common + [action] + (["--apply", str(preview)] if preview else [])
    result = subprocess.run(args, stdout=subprocess.PIPE, text=True)
    if (result.returncode != 0) != fail:
        raise RuntimeError("Unexpected maintenance exit: " + result.stdout)
    return Path(result.stdout.splitlines()[0].split(": ", 1)[1])


def read(folder, name):
    return json.loads((folder / (name + ".json")).read_text(encoding="utf-8"))


run("check")
schema_plan = run("schema")
run("schema", schema_plan)
plan = run("convert")
before = read(plan, "preview")
assert before["conversion"]["converted"] > 0 and before["adjustments"] > 0
assert not (plan / "committed.json").exists()
old_archive = run("archive")
run("archive", plan, fail=True)
done = run("convert", plan)
assert read(done, "verified")["remaining_adjustments"] == before["adjustments"]
assert read(done, "committed") == before
stale = run("archive", old_archive, fail=True)
assert "Preview again" in (stale / "maintenance.log").read_text(encoding="utf-8")
assert not (stale / "committed.json").exists()
archive = run("archive")
assert read(archive, "preview")["conversion"]["converted"] == 0
final = run("archive", archive)
assert read(final, "verified")["remaining_adjustments"] == 0
assert read(final, "committed")["archive"]["archived"] == before["adjustments"]
again = read(run("convert"), "preview")
assert again["conversion"]["converted"] == 0
assert (again["courses"], again["dates"]) == (before["courses"], before["dates"])
print("Verified backup, preview, conversion, stale-plan rejection, archive and repeat:", again)
