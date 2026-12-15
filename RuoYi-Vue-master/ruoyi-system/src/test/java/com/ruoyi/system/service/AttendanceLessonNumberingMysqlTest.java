package com.ruoyi.system.service;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Cancellations change visible lecture numbers, never persisted attendance identities. */
@EnabledIfEnvironmentVariable(named="MINIAPP_SIGN_TEST", matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AttendanceLessonNumberingMysqlTest {
    final AttendanceLessonRosterMysqlTest f = new AttendanceLessonRosterMysqlTest();
    AttendanceLessonRosterService service;
    @BeforeAll void setup() throws Exception {
        f.setup(); service = new AttendanceLessonRosterService(f.db);
        f.tx(() -> {
            for (String file : List.of("20261106_attendance_lesson_roster.sql", "20261118_attendance_lesson_guests.sql",
                    "20261122_attendance_makeup.sql", "20261123_teacher_led_makeup.sql"))
                for (String sql : Files.readString(Path.of("../../database/migrations/" + file)).split(";"))
                    if (!sql.isBlank()) f.db.jdbc().execute(sql);
            return null;
        });
    }
    @AfterAll void cleanup() throws Exception { f.cleanup(); }
    private static int number(Map<String,Object> row, String key) { return ((Number)row.get(key)).intValue(); }
    @Test @SuppressWarnings("unchecked") void cancelledDatesDoNotOccupyNumbersAndRestoringIsSafe() {
        AttendanceLessonRosterMysqlTest.principal(1,"admin");
        f.db.jdbc().update("UPDATE edu_course_schedule SET end_date=? WHERE schedule_id=1", f.date.plusDays(18).toString());
        var original = f.tx(() -> service.lessons(1));
        assertEquals(19, original.size());
        var ninth = original.get(8);
        Object ninthId = ninth.get("lessonId");
        String ninthDate = ninth.get("classDate").toString();
        f.db.jdbc().update("INSERT INTO edu_class_sign_in(schedule_id,class_date,student_id,enrollment_id,student_name,source_type,review_stage) VALUES(1,?,1,1,'孩子','1','PENDING_FIRST')", ninthDate);
        for (int offset : List.of(2,6))
            f.db.jdbc().update("INSERT INTO edu_schedule_adjustment(schedule_id,original_date,adjusted_date) VALUES(1,?,NULL)", f.date.plusDays(offset).toString());
        var lessons = f.tx(() -> service.lessons(1));
        var active = lessons.stream().filter(l -> l.get("classDate") != null).toList();
        assertEquals(17, active.size());
        for (int i=0; i<active.size(); i++) assertEquals(i+1, number(active.get(i),"displayLessonNo"));
        assertEquals(4, number(active.get(2),"lessonNo"));
        assertEquals(19, number(active.get(16),"lessonNo"));
        assertEquals(2,lessons.stream().filter(l->l.get("displayLessonNo")==null).count());
        var persisted = f.db.rows("SELECT lesson_id,lesson_no,original_date FROM edu_attendance_lesson WHERE schedule_id=1 ORDER BY lesson_no");
        for (int i=0; i<persisted.size(); i++) {
            assertEquals(original.get(i).get("lessonId"), persisted.get(i).get("lessonId"));
            assertEquals(i+1,number(persisted.get(i),"lessonNo"));
        }
        AttendanceLessonRosterMysqlTest.principal(10,"teacher");
        var todos = (List<Map<String,Object>>)f.tx(() -> service.todos("teacher",true)).get("items");
        assertEquals(17,todos.size());
        var detail = f.tx(() -> service.teacherLesson(1, Long.parseLong(ninthId.toString())));
        assertEquals(9,number(detail,"lessonNo")); assertEquals(7,number(detail,"displayLessonNo"));
        assertEquals(ninthId,detail.get("lessonId")); assertEquals(ninthDate,detail.get("classDate").toString());
        AttendanceLessonRosterMysqlTest.principal(20,"education");
        var reviews = (List<Map<String,Object>>)f.tx(() -> service.todos("education")).get("items");
        assertEquals(7,number(reviews.get(0),"displayLessonNo"));
        assertEquals(9,number(reviews.get(0),"lessonNo"));
        String snapshot=f.db.jdbc().queryForObject("SELECT roster_snapshot FROM edu_attendance_lesson WHERE lesson_id=?",String.class,ninthId);
        f.db.jdbc().update("DELETE FROM edu_schedule_adjustment WHERE schedule_id=1");
        var restored=f.tx(() -> service.lessons(1));
        assertEquals(19,restored.stream().filter(l -> l.get("classDate")!=null).count());
        assertEquals(9,number(restored.get(8),"displayLessonNo"));
        assertEquals(snapshot,f.db.jdbc().queryForObject("SELECT roster_snapshot FROM edu_attendance_lesson WHERE lesson_id=?",String.class,ninthId));
        assertEquals(1L,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_class_sign_in WHERE schedule_id=1 AND class_date=?",Long.class,ninthDate));
    }
}
