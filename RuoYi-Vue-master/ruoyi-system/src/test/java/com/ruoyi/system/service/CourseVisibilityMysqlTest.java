package com.ruoyi.system.service;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import com.ruoyi.system.controller.MiniAppTeachingDashboardController;
import com.ruoyi.system.controller.MiniAppAdminHomeStatsController;

/** Real SQL in a disposable schema: deleted courses disappear, stopped courses and financial facts survive. */
@EnabledIfEnvironmentVariable(named="MINIAPP_SIGN_TEST",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CourseVisibilityMysqlTest {
    final AttendanceLessonRosterMysqlTest f=new AttendanceLessonRosterMysqlTest();
    LocalDate today=LocalDate.now(ZoneId.of("Asia/Shanghai"));
    LocalDate previous=today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
    @BeforeAll void setup() throws Exception {
        f.date=today.minusDays(1);f.setup();var j=f.db.jdbc();
        j.execute("ALTER TABLE edu_course_schedule ADD teacher_name VARCHAR(64)");
        j.execute("ALTER TABLE edu_class_sign_in ADD sign_status CHAR(1)");
        j.execute("UPDATE edu_course_schedule SET status='1',teacher_name='历史教师' WHERE schedule_id=1");
        for(int id=2;id<=4;id++)j.update("INSERT INTO edu_course_schedule(schedule_id,course_class_name,course_year,term_name,period_name,class_pattern,start_date,end_date,start_time,end_time,teacher_id,class_mode,status,recruit_status,del_flag) VALUES(?,?,?,'秋季','周一','DAILY',?,?,'00:00:00','00:01:00',10,'1','0',?,?)",id,"班级"+id,today.getYear(),previous,today,id==2?"1":"0",id==3?"1":id==4?"2":"0");
        for(int id=2;id<=4;id++)j.update("INSERT INTO edu_enrollment(enrollment_id,schedule_id,student_id,parent_id,student_name) VALUES(?,?,1,30,'同名孩子')",id+1,id);
        for(int id=1;id<=4;id++)for(LocalDate day:List.of(today,previous))j.update("INSERT INTO edu_class_sign_in(schedule_id,class_date,student_id,enrollment_id,student_name,source_type,review_stage,review_status,sign_status) VALUES(?,?,1,?,'同名孩子','1','FINAL','1','1')",id,day,id==1?1:id+1);
        f.tx(()->{
            for(String file:List.of("20261106_attendance_lesson_roster.sql","20261118_attendance_lesson_guests.sql","20261122_attendance_makeup.sql","20261123_teacher_led_makeup.sql"))
                for(String sql:Files.readString(Path.of("../../database/migrations/"+file)).split(";"))if(!sql.isBlank())j.execute(sql);
            return null;
        });
        j.execute("CREATE TABLE edu_tuition_payment(payment_id BIGINT PRIMARY KEY,enrollment_id BIGINT,finance_mode VARCHAR(20),payment_status VARCHAR(20),amount DECIMAL(10,2),paid_time DATETIME)");
        // Shared attendance fixture includes refund facts used by makeup eligibility.
        j.execute("INSERT INTO edu_tuition_payment VALUES(1,4,'REAL','SUCCESS',100,NOW())");j.execute("INSERT INTO edu_tuition_refund(refund_id,payment_id,approved_amount,refund_status,completed_time) VALUES(1,1,10,'SUCCESS',NOW())");
        AttendanceLessonRosterMysqlTest.principal(1,"admin");
    }
    @AfterAll void cleanup() throws Exception { f.cleanup(); }
    @Test void offlineSignInsCountInWeeklyTotalsAndDetails() {
        var j=f.db.jdbc();
        var dashboard=new MiniAppTeachingDashboardController(f.db,new TeachingStatisticsService(f.db));
        j.update("INSERT INTO edu_attendance_membership(schedule_id,student_id,start_lesson,source,payment_status,reason,operator_id) VALUES(2,3,1,'OFFLINE','UNKNOWN','线下补录',20)");
        try {
            for(LocalDate day:List.of(today,previous))
                j.update("INSERT INTO edu_class_sign_in(schedule_id,class_date,student_id,student_name,source_type,review_stage,review_status,sign_status) VALUES(2,?,3,'线下学生','1','FINAL','1','1')",day);
            assertEquals(2,((List<?>)dashboard.lessonDetails(2L,previous.toString()).get("data")).size());
            var weeks=(List<?>)dashboard.weeklyHistory(0).get("data");
            assertEquals("3",((Map<?,?>)weeks.get(0)).get("actualCount").toString());
            var data=(Map<?,?>)dashboard.dashboard(today.toString()).get("data");
            var lessons=(List<?>)data.get("lessons");
            assertEquals(2,lessons.size());
            for (Object entry:lessons) {
                var lesson=(Map<?,?>)entry;
                assertEquals("2".equals(lesson.get("scheduleId").toString())?"2":"1",lesson.get("actualCount").toString());
            }
        } finally {
            j.update("DELETE FROM edu_class_sign_in WHERE student_id=3");
            j.update("DELETE FROM edu_attendance_membership WHERE student_id=3");
        }
    }
    @SuppressWarnings("unchecked")
    @Test void allTeachingSummariesExcludeBothDeletionFlagsButKeepDisabledStoppedCoursesAndFinancialHistory() {
        var stats=new TeachingStatisticsService(f.db);var dashboard=new MiniAppTeachingDashboardController(f.db,stats);var home=new MiniAppAdminHomeStatsController(f.db);
        var filter=new TeachingStatisticsService.Filter(today.getYear(),"秋季","","",null,null);
        var report=stats.courseStatistics(filter,1,100);assertEquals(2,report.get("total"));assertEquals(3,report.get("registeredCount"));
        var data=(Map<String,Object>)dashboard.dashboard(today.toString()).get("data");
        var lessons=(List<Map<String,Object>>)data.get("lessons");assertEquals(2,lessons.size());assertTrue(lessons.stream().allMatch(row->Set.of("1","2").contains(row.get("scheduleId"))));
        var teachers=(List<Map<String,Object>>)data.get("teachers");assertEquals(2,teachers.size());assertTrue(teachers.stream().allMatch(row->Set.of("1","2").contains(row.get("scheduleId"))));
        assertEquals(1,((List<?>)data.get("refunds")).size(),"deleted course refunds remain financial facts");
        assertTrue(((List<?>)dashboard.lessonDetails(3L,today.toString()).get("data")).isEmpty());
        assertTrue(((List<?>)dashboard.lessonDetails(4L,today.toString()).get("data")).isEmpty());
        var weeks=(List<Map<String,Object>>)dashboard.weeklyHistory(0).get("data");assertEquals(1,weeks.size());assertEquals("2",weeks.get(0).get("actualCount").toString());
        assertEquals("2.0",new java.math.BigDecimal(((Map<?,?>)home.attendance().get("data")).get("completedCount").toString()).setScale(1).toString());
        var money=(Map<String,Object>)home.finance().get("data");assertEquals("100.00",money.get("income"));assertEquals("10.00",money.get("refund"));
        assertEquals(8,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_class_sign_in",Integer.class));
        assertEquals(1,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_tuition_payment",Integer.class));
        assertEquals(1,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_tuition_refund",Integer.class));
    }
}
