package com.ruoyi.system.service;

import com.alibaba.fastjson2.JSON;
import com.ruoyi.system.shop.ShopRepository;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Offline only. The deployment script owns the backup and supplies the reviewed plan. */
public final class ScheduleMaintenanceCommand {
    private ScheduleMaintenanceCommand() {}

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }

    private static void write(Path file, Object value) {
        try {
            Files.writeString(file, JSON.toJSONString(value), StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String,SortedSet<LocalDate>> calendar(ShopRepository db, boolean verify) {
        var result = new TreeMap<String,SortedSet<LocalDate>>();
        for (var course : db.rows("""
                SELECT s.* FROM edu_course_schedule s
                WHERE s.del_flag='0' AND COALESCE(s.class_mode,'1')='1'
                  AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.schedule_id=s.schedule_id)
                ORDER BY s.schedule_id FOR UPDATE
                """)) {
            String id = course.get("scheduleId").toString();
            if (verify) {
                check(ScheduleCalendar.CUSTOM_DATES.equals(course.get("classPattern"))
                    && course.get("scheduleRuleId") != null && course.get("scheduleRuleVersion") != null
                    && !db.rows("SELECT rule_id FROM edu_schedule_rule WHERE rule_id=? AND del_flag='0'",
                        course.get("scheduleRuleId")).isEmpty(), "Missing schedule rule for " + id);
            }
            var changes = ScheduleRuleCatalog.lockAdjustments(db, Long.valueOf(id),
                (String)course.get("termName"), (String)course.get("periodName"));
            result.put(id, ScheduleCalendar.dates(course, changes));
        }
        return result;
    }

    // Hash raw JDBC fields, including nulls and fractional timestamps, without exporting student data.
    private static String digest(ShopRepository db, String table, Set<String> ignored) {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            var rows = new ArrayList<String>();
            db.jdbc().query("SELECT * FROM " + table + " FOR UPDATE", (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                var meta = rs.getMetaData();
                for (int i=1; i<=meta.getColumnCount(); i++) {
                    if (ignored.contains(meta.getColumnLabel(i))) continue;
                    byte[] bytes = rs.getBytes(i);
                    int size = bytes == null ? -1 : bytes.length;
                    for (int shift=24; shift>=0; shift-=8) hash.update((byte)(size >>> shift));
                    if (bytes != null) hash.update(bytes);
                }
                rows.add(HexFormat.of().formatHex(hash.digest()));
            });
            Collections.sort(rows);
            for (String row : rows) hash.update(row.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String,String> protectedRows(ShopRepository db, boolean archive) {
        var result = new TreeMap<String,String>();
        for (String table : List.of("edu_enrollment","edu_class_sign_in","edu_attendance_membership",
                "edu_attendance_membership_history","edu_attendance_lesson_guest","edu_attendance_makeup",
                "edu_attendance_makeup_session","edu_tuition_payment","edu_tuition_refund","edu_tuition_receipt")) {
            result.put(table, digest(db,table,Set.of()));
        }
        if (!archive) result.put("edu_schedule_adjustment",digest(db,"edu_schedule_adjustment",Set.of()));
        result.put("edu_attendance_lesson",digest(db,"edu_attendance_lesson",archive ? Set.of("original_date") : Set.of()));
        result.put("edu_course_schedule",digest(db,"edu_course_schedule",Set.of("schedule_rule_id",
            "schedule_rule_name","schedule_rule_version","custom_dates","class_pattern","start_date","end_date")));
        return result;
    }

    static Map<String,Object> run(ShopRepository db, Path dir, boolean archive, String reviewed) {
        boolean preview = reviewed.equals("preview");
        var report = db.transactions().execute(tx -> {
            if (preview) tx.setRollbackOnly();
            var state = new TreeMap<String,String>();
            state.put("server",db.jdbc().queryForObject("SELECT CONCAT(@@server_uuid,'/',DATABASE())",String.class));
            state.put("archive",Boolean.toString(archive));
            for (String table : List.of("edu_schedule_adjustment","edu_course_schedule","edu_attendance_lesson",
                    "edu_schedule_rule","edu_schedule_rule_date","edu_attendance_makeup_session")) {
                state.put(table,digest(db,table,Set.of()));
            }
            String token = db.jdbc().queryForObject("SELECT SHA2(?,256)",String.class,JSON.toJSONString(state));
            check(preview || reviewed.equals(token), "Schedule data or target changed. Preview again.");
            var adjustments = db.rows("SELECT * FROM edu_schedule_adjustment ORDER BY adjustment_id");
            write(dir.resolve("adjustments.json"),adjustments);
            var before = calendar(db,false);
            var history = protectedRows(db,archive);
            var conversion = ScheduleRuleCatalog.migrate(db,false);
            var result = new LinkedHashMap<String,Object>();
            result.put("plan",token);
            result.put("conversion",conversion);
            result.put("adjustments",adjustments.size());
            if (archive) {
                check(!adjustments.isEmpty(),"No adjustments to archive");
                result.put("archive",ScheduleAdjustmentArchive.run(db, snapshot -> write(dir.resolve("before.json"),snapshot)));
                check(db.rows("SELECT adjustment_id FROM edu_schedule_adjustment LIMIT 1").isEmpty(),"Archive incomplete");
            }
            check(before.equals(calendar(db,true)), "Effective dates changed");
            check(history.equals(protectedRows(db,archive)), "Protected records changed");
            result.put("courses",before.size());
            result.put("dates",before.values().stream().mapToInt(Set::size).sum());
            result.put("protectedTables",history.size());
            write(dir.resolve("checked.json"),result);
            return result;
        });
        write(dir.resolve(preview ? "preview.json" : "committed.json"),report);
        return report;
    }

    public static void main(String[] args) {
        check(args.length==3 && Set.of("convert","archive").contains(args[0]), "Use database/migrations/20261217_schedule_conversion.py");
        String schema = System.getenv("MYSQL_DATABASE");
        check("mingyuan_test".equals(schema) || (schema!=null && schema.matches("codex_schedule_[a-z0-9_]+")),
            "Only the test environment or isolated regression schema is supported");
        int port = Integer.parseInt(System.getenv().getOrDefault("MYSQL_PORT","3306"));
        check(port>0 && port<=65535,"Invalid port");
        Path dir = Path.of(args[1]);
        check(Files.isRegularFile(dir.resolve("full.sql")) && Files.isRegularFile(dir.resolve("backup.json")),
            "Verified backup required");
        var db = new ShopRepository(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+port+"/"+schema+
            "?serverTimezone=Asia/Shanghai&characterEncoding=utf8",System.getenv("MYSQL_USER"),System.getenv("MYSQL_PASSWORD")));
        run(db,dir,"archive".equals(args[0]),args[2]);
    }
}
