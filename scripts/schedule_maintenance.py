"""One-off test server maintenance. Never invoked by application startup."""
import argparse
import collections
import getpass
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
DDL = ROOT / "database/migrations/20261123_schedule_rules.sql"
COMMAND = "com.ruoyi.system.service.ScheduleMaintenanceCommand"
TARGETS = {"edu_schedule_rule", "edu_schedule_rule_date", "edu_course_schedule",
           "edu_schedule_adjustment", "edu_attendance_lesson"}
FIELDS = {"schedule_rule_id", "schedule_rule_name", "schedule_rule_version", "custom_dates"}


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def sha(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def save(path, value):
    with path.open("x", encoding="utf-8") as stream:
        json.dump(value, stream, ensure_ascii=False, indent=2)
        stream.flush()
        os.fsync(stream.fileno())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["check", "schema", "convert", "archive"])
    parser.add_argument("--backup-root", type=Path, required=True)
    parser.add_argument("--jar", type=Path)
    parser.add_argument("--apply", type=Path, metavar="PREVIEW_DIR")
    parser.add_argument("--maintenance-window", action="store_true")
    args = parser.parse_args()
    schema = os.environ.get("MYSQL_DATABASE", "")
    user = os.environ.get("MYSQL_USER", "")
    port = int(os.environ.get("MYSQL_PORT", "3306"))
    require(schema == "mingyuan_test" or re.fullmatch("codex_schedule_[a-z0-9_]+", schema),
            "Only mingyuan_test or an isolated codex_schedule_* database is allowed")
    require(user and 0 < port < 65536, "Set MYSQL_USER and check MYSQL_PORT")
    require(args.action == "check" or args.maintenance_window, "Stop writes and confirm --maintenance-window")
    require(not args.apply or args.action != "check", "check never applies changes")
    data = args.action in ("convert", "archive")
    require(not data or (args.jar and args.jar.is_file()), "Specify --jar from this release")
    os.umask(0o077)
    root = args.backup_root.resolve()
    require(root != ROOT and ROOT not in root.parents, "Use a private backup directory outside the checkout")
    root.mkdir(mode=0o700, parents=True, exist_ok=True)
    folder = Path(tempfile.mkdtemp(prefix="schedule-", dir=root))
    print("Private output:", folder, flush=True)
    password = os.environ.get("MYSQL_PASSWORD") or getpass.getpass("MySQL password: ")
    require(password, "Empty password")
    env = dict(os.environ, MYSQL_PWD=password)
    env.pop("MYSQL_PASSWORD", None)
    opts = ["--no-defaults", "--protocol=TCP", "--host=127.0.0.1", "--port="+str(port),
            "--user="+user, "--default-character-set=utf8mb4"]

    def query(sql):
        return subprocess.check_output(["mysql", *opts, "--batch", "--skip-column-names", schema],
                                       input=sql.encode(), env=env).decode().splitlines()

    identity = query("SELECT DATABASE(),@@server_uuid,@@port")[0].split("\t")
    require(identity[0] == schema and int(identity[2]) == port, "Unexpected database")
    tables = dict(row.split("\t") for row in query(
        "SELECT table_name,engine FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE'"))
    require("edu_course_schedule" in tables and "edu_schedule_adjustment" in tables, "Wrong database")

    def missing():
        cols = {row.split("\t")[0] for row in query("SHOW COLUMNS FROM edu_course_schedule")}
        return sorted((FIELDS - cols) | (TARGETS - set(query("SHOW TABLES"))))

    plan = {"target": identity, "action": args.action, "missing": missing(),
            "ddl": sha(DDL), "jar": sha(args.jar) if data else None}
    print("Target, action, missing:", identity, args.action, plan["missing"])
    if args.action == "check":
        check = ROOT / "database/checks/20261123_schedule_rules.sql"
        if not plan["missing"]:
            plan["checks"] = query(check.read_text(encoding="utf-8-sig"))
            plan["checks"] += query("""
                SELECT 'pending_conversion',COUNT(*) FROM edu_course_schedule s
                WHERE s.del_flag='0' AND COALESCE(s.class_mode,'1')='1'
                  AND COALESCE(s.class_pattern,'')<>'CUSTOM_DATES'
                  AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.schedule_id=s.schedule_id);
                SELECT 'remaining_adjustments',COUNT(*) FROM edu_schedule_adjustment;
                SELECT 'custom_missing_rule',COUNT(*) FROM edu_course_schedule s
                LEFT JOIN edu_schedule_rule r ON r.rule_id=s.schedule_rule_id AND r.del_flag='0'
                WHERE s.del_flag='0' AND COALESCE(s.class_mode,'1')='1' AND s.class_pattern='CUSTOM_DATES'
                  AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.schedule_id=s.schedule_id)
                  AND r.rule_id IS NULL;
            """)
            print(*plan["checks"], sep="\n")
        save(folder / "check.json", plan)
        require(not plan["missing"], "Schema incomplete")
        return

    previous = None
    if args.apply:
        previous = json.loads((args.apply / "plan.json").read_text(encoding="utf-8"))
        require(previous == plan, "Different server, mode, schema or release. Preview again")
        require(sha(args.apply / "full.sql") == json.loads(
            (args.apply / "backup.json").read_text(encoding="utf-8"))["sha256"], "Preview backup changed")
    require(all(e == "InnoDB" for e in tables.values()), "Non-transactional tables require a separate offline backup")
    require(all(re.fullmatch(r"[a-zA-Z0-9_]+", t) for t in tables), "Unexpected table name")
    dump = folder / "full.sql"
    with dump.open("xb") as out:
        subprocess.run(["mysqldump", *opts, "--single-transaction", "--quick", "--routines", "--events",
                        "--triggers", "--hex-blob", "--no-tablespaces", "--set-gtid-purged=OFF",
                        "--skip-extended-insert", schema], env=env, check=True, stdout=out)
        out.flush()
        os.fsync(out.fileno())
    created, counts = set(), collections.Counter()
    line = b""
    with dump.open("rb") as stream:
        for line in stream:
            if line.startswith(b"CREATE TABLE "):
                created.add(line.split(b"`")[1].decode())
            if line.startswith(b"INSERT INTO "):
                counts[line.split(b"`")[1].decode()] += 1
    require(line.startswith(b"-- Dump completed on "), "Dump completion marker missing")
    require(tables.keys() <= created, "Backup missing tables")
    actual = query(" UNION ALL ".join("SELECT '%s',COUNT(*) FROM `%s`" % (t, t) for t in tables))
    for row in actual:
        table, n = row.split("\t")
        require(counts[table] == int(n), "Backup count mismatch: "+table)
    save(folder / "backup.json", {"target": identity, "tables": len(tables), "rows": counts, "sha256": sha(dump)})
    print("Backup verified:", len(tables), "tables,", sum(counts.values()), "rows", flush=True)

    if not data:
        if previous:
            require(set(plan["missing"]) <= FIELDS | {"edu_schedule_rule", "edu_schedule_rule_date"},
                    "Missing prerequisites outside this migration")
            query(DDL.read_text(encoding="utf-8-sig"))
            require(not missing(), "Check schema manually; DDL commits independently")
            checks = ROOT / "database/checks/20261123_schedule_rules.sql"
            save(folder / "schema-applied.json", {"plan": plan, "checks": query(checks.read_text(encoding="utf-8-sig"))})
        else:
            save(folder / "plan.json", plan)
        return

    require(not plan["missing"], "Run schema check before conversion")
    token = "preview"
    if previous:
        token = json.loads((args.apply / "preview.json").read_text(encoding="utf-8"))["plan"]
        require(re.fullmatch("[a-f0-9]{64}", token), "Invalid preview")
    jenv = dict(env, MYSQL_PASSWORD=password)
    jenv.pop("MYSQL_PWD")
    with (folder / "maintenance.log").open("xb") as log:
        subprocess.run(["java", "-Dloader.main="+COMMAND, "-cp", str(args.jar),
                        "org.springframework.boot.loader.launch.PropertiesLauncher",
                        args.action, str(folder), token], env=jenv, stdout=log, stderr=subprocess.STDOUT, check=True)
    report = "committed.json" if previous else "preview.json"
    print((folder / report).read_text(encoding="utf-8"))
    if not previous:
        save(folder / "plan.json", plan)
    else:
        pending = query("""
            SELECT COUNT(*) FROM edu_course_schedule s
            WHERE s.del_flag='0' AND COALESCE(s.class_mode,'1')='1'
              AND COALESCE(s.class_pattern,'')<>'CUSTOM_DATES'
              AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.schedule_id=s.schedule_id);
            SELECT COUNT(*) FROM edu_schedule_adjustment;
        """)
        expected = 0 if args.action == "archive" else counts["edu_schedule_adjustment"]
        require(pending == ["0", str(expected)], "Already committed. Inspect database before resuming writes")
        save(folder / "verified.json", {"pending_conversion": 0, "remaining_adjustments": expected})
        print("Post-commit check passed")


if __name__ == "__main__":
    main()
