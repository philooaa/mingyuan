package com.ruoyi.system.service;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named="MINIAPP_SIGN_TEST",matches="true")
class ScheduleAdjustmentArchiveMysqlTest {
    @Test void archivesAtomicallyPreservesIdentitiesAndSupportsNewAdjustments() throws Exception {
        var f=new AttendanceLessonRosterMysqlTest();f.setup();
        try {
            f.tx(()->{for(String name:List.of("20261106_attendance_lesson_roster.sql","20261118_attendance_lesson_guests.sql","20261122_attendance_makeup.sql","20261123_teacher_led_makeup.sql"))
                for(String sql:Files.readString(Path.of("../../database/migrations/"+name)).split(";"))if(!sql.isBlank())f.db.jdbc().execute(sql);return null;});
            String ddl=Files.readString(Path.of("../../database/migrations/20261123_schedule_rules.sql"));
            var matcher=java.util.regex.Pattern.compile("CREATE TABLE IF NOT EXISTS edu_schedule_rule(?:_date)? \\(.*?;",java.util.regex.Pattern.DOTALL).matcher(ddl);
            while(matcher.find())f.db.jdbc().execute(matcher.group());
            var d=f.date;
            f.db.jdbc().update("UPDATE edu_course_schedule SET class_pattern='DAILY',start_date=?,end_date=? WHERE schedule_id=1",d.toString(),d.plusDays(4).toString());
            AttendanceLessonRosterMysqlTest.principal(1,"admin");
            var service=new AttendanceLessonRosterService(f.db);
            f.tx(()->service.lessons(1));
            f.db.jdbc().update("INSERT INTO edu_schedule_adjustment(schedule_id,original_date,adjusted_date) VALUES(1,?,NULL),(1,?,?)",d.plusDays(1).toString(),d.plusDays(2).toString(),d.plusDays(1).toString());
            f.tx(()->{var c=new com.ruoyi.system.domain.EduCourseSchedule();c.setScheduleId(1L);c.setTermName("秋季");c.setPeriodName("周六");c.setClassPattern("DAILY");c.setStartDate(java.sql.Date.valueOf(d));c.setEndDate(java.sql.Date.valueOf(d.plusDays(4)));new ScheduleRuleCatalog(f.db,"test").convert(c);ScheduleRuleCatalog.save(f.db,c);return null;});
            var before=f.tx(()->service.lessons(1));var last=before.get(3);
            f.db.jdbc().update("UPDATE edu_attendance_lesson SET locked=1,roster_snapshot='[]' WHERE lesson_id=?",last.get("lessonId"));
            f.db.jdbc().update("INSERT INTO edu_class_sign_in(schedule_id,class_date,student_id,student_name,review_stage) VALUES(1,?,1,'历史','FINAL')",d.plusDays(4).toString());
            var history=f.db.rows("SELECT * FROM edu_class_sign_in");
            var ranges=f.db.rows("SELECT * FROM edu_attendance_membership");
            assertThrows(IllegalStateException.class,()->f.tx(()->ScheduleAdjustmentArchive.run(f.db,x->{throw new IllegalStateException("archive failed");})));
            assertEquals(2,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_schedule_adjustment",Integer.class));
            var beforePreview=f.db.rows("SELECT * FROM edu_attendance_lesson ORDER BY lesson_id");
            f.db.transactions().execute(tx->{tx.setRollbackOnly();return ScheduleAdjustmentArchive.run(f.db,x->{});});
            assertEquals(beforePreview,f.db.rows("SELECT * FROM edu_attendance_lesson ORDER BY lesson_id"));
            assertEquals(2,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_schedule_adjustment",Integer.class));
            var result=f.tx(()->ScheduleAdjustmentArchive.run(f.db,x->{assertEquals(2,((List<?>)x.get("adjustments")).size());}));
            assertEquals(2,result.get("archived"));
            assertEquals(0,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_schedule_adjustment",Integer.class));
            var after=f.tx(()->service.lessons(1));
            for(var row:before) {
                var match=after.stream().filter(l->l.get("lessonId").equals(row.get("lessonId"))).findFirst().orElseThrow();
                for(String key:List.of("classDate","lessonNo","displayLessonNo","membershipNo","cancelled"))
                    assertEquals(row.get(key),match.get(key),key);
            }
            assertEquals(history,f.db.rows("SELECT * FROM edu_class_sign_in"));
            assertEquals(ranges,f.db.rows("SELECT * FROM edu_attendance_membership"));
            assertEquals("[]",f.db.one("SELECT roster_snapshot FROM edu_attendance_lesson WHERE lesson_id=?",last.get("lessonId")).get("rosterSnapshot"));
            assertEquals(0,f.tx(()->ScheduleAdjustmentArchive.run(f.db,x->fail())).get("archived"));
            var saved=f.db.one("SELECT * FROM edu_course_schedule WHERE schedule_id=1");
            var expected=ScheduleCalendar.dates(saved,List.of());
            assertEquals(4,expected.size());
            assertEquals(expected,f.db.rows("SELECT class_date FROM edu_schedule_rule_date WHERE rule_id=?",saved.get("scheduleRuleId")).stream().map(r->ScheduleCalendar.date(r.get("classDate"))).collect(java.util.stream.Collectors.toCollection(TreeSet::new)));
            assertTrue(after.stream().allMatch(l->ScheduleCalendar.date(l.get("originalDate")).getYear()>=d.getYear()));
            assertEquals(expected,ScheduleCalendar.dates(saved,ScheduleRuleCatalog.lockAdjustments(f.db,1L,"秋季","周六")));
            f.db.jdbc().update("INSERT INTO edu_schedule_adjustment(schedule_id,original_date,adjusted_date) VALUES(1,?,NULL)",d.plusDays(3).toString());
            f.tx(()->{AttendanceLessonRosterService.refreshExisting(f.db,1);return null;});
            assertEquals(3,f.tx(()->service.lessons(1)).stream().filter(LessonOrder::active).count());
            f.db.jdbc().update("DELETE FROM edu_schedule_adjustment");
            f.tx(()->{AttendanceLessonRosterService.refreshExisting(f.db,1);return null;});
            assertEquals(4,f.tx(()->service.lessons(1)).stream().filter(LessonOrder::active).count());
            f.db.jdbc().update("INSERT INTO edu_schedule_adjustment(schedule_id,original_date,adjusted_date) VALUES(1,?,?)",d.plusDays(3).toString(),d.plusDays(8).toString());
            var moved=f.tx(()->service.lessons(1)).stream().filter(LessonOrder::active).toList();
            assertEquals(d.plusDays(8).toString(),moved.get(3).get("classDate"));assertEquals(4,moved.get(3).get("displayLessonNo"));
            assertEquals(history,f.db.rows("SELECT * FROM edu_class_sign_in"));
        } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext();f.cleanup(); }
    }
}
