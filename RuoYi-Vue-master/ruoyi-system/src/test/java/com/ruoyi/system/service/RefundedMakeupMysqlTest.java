package com.ruoyi.system.service;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named="MINIAPP_SIGN_TEST",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RefundedMakeupMysqlTest {
    final AttendanceLessonRosterMysqlTest f=new AttendanceLessonRosterMysqlTest();
    AttendanceLessonRosterService rosters;AttendanceMakeupService makeup;AttendanceLeaveReportService report;
    long first,second,target,next;
    @BeforeAll void setup()throws Exception{
        f.date=LocalDate.now().minusDays(30);f.setup();var db=f.db;
        db.jdbc().execute("ALTER TABLE edu_class_sign_in ADD sign_status CHAR(1)");
        db.jdbc().execute("ALTER TABLE edu_course_schedule ADD teacher_name VARCHAR(64)");
        f.tx(()->{for(String file:List.of("20261106_attendance_lesson_roster.sql","20261118_attendance_lesson_guests.sql","20261122_attendance_makeup.sql","20261123_teacher_led_makeup.sql"))for(String sql:Files.readString(Path.of("../../database/migrations/"+file)).split(";"))if(!sql.isBlank())db.jdbc().execute(sql);return null;});
        db.jdbc().update("INSERT INTO edu_course_schedule(schedule_id,course_class_name,course_year,term_name,period_name,class_pattern,start_date,end_date,start_time,end_time,teacher_id,class_mode) VALUES(2,'补课目标',2026,'秋季','周一','DAILY',?,?,'14:00','15:00',10,'1')",LocalDate.now().plusDays(10),LocalDate.now().plusDays(12));
        rosters=new AttendanceLessonRosterService(db);makeup=new AttendanceMakeupService(db,rosters);report=new AttendanceLeaveReportService(db);
    }
    @BeforeEach void reset(){
        var j=f.db.jdbc();for(String table:List.of("edu_attendance_makeup","edu_attendance_lesson_guest","edu_class_sign_in","edu_tuition_refund","edu_attendance_membership_history","edu_attendance_membership"))j.update("DELETE FROM "+table);
        j.update("UPDATE edu_enrollment SET enrollment_status='1',pay_status='已支付',billing_status='OPEN'");j.update("UPDATE edu_attendance_lesson SET locked=0,roster_snapshot=NULL");
        AttendanceLessonRosterMysqlTest.principal(1,"admin");f.tx(()->rosters.lessons(1));var targets=f.tx(()->rosters.lessons(2));target=Long.parseLong(targets.get(0).get("lessonId").toString());next=Long.parseLong(targets.get(1).get("lessonId").toString());
        first=leave(1);second=leave(2);AttendanceLessonRosterMysqlTest.principal(10,"teacher");
    }
    long leave(long student){return f.db.insert("edu_class_sign_in",Map.of("schedule_id",1,"student_id",student,"enrollment_id",student,"student_name","同名孩子","class_date",f.date.toString(),"source_type","1","sign_status","3","review_status","1","review_stage","FINAL"));}
    @AfterAll void cleanup()throws Exception{f.cleanup();}
    @Test void onlySuccessfulSessionRefundClearsItsOwnLeaveAndBlocksCachedArrange(){
        assertEquals(2,report.report(Map.of()).get("pendingCount"));
        f.db.jdbc().update("INSERT INTO edu_tuition_refund(refund_id,class_sign_in_id,refund_kind,refund_status) VALUES(1,?,'SESSION','WAIT_ADMIN')",first);
        assertEquals(2,report.report(Map.of()).get("pendingCount"));
        f.db.jdbc().update("UPDATE edu_tuition_refund SET refund_status='SUCCESS' WHERE refund_id=1");
        assertEquals(1,report.report(Map.of()).get("pendingCount"));
        assertThrows(Exception.class,()->f.tx(()->makeup.arrange(new AttendanceMakeupService.ArrangeRequest(first,target,"旧页面请求"))));
        assertEquals(false,f.tx(()->makeup.options(first,null,"")).get("canManageMakeup"));
        f.db.jdbc().update("INSERT INTO edu_tuition_refund(refund_id,refund_kind,refund_status) VALUES(2,'PARTIAL','SUCCESS')");
        f.db.jdbc().update("UPDATE edu_enrollment SET pay_status='部分退款' WHERE enrollment_id=2");
        assertEquals(1,report.report(Map.of()).get("pendingCount"),"ordinary fee adjustment retains remaining makeup obligation");
        assertEquals(2L,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_class_sign_in",Long.class));
    }
    @Test void explicitlyRemovedOfflineStudentDisappearsButFiniteRangeAndFutureRemovalDoNot(){
        f.db.jdbc().update("UPDATE edu_class_sign_in SET enrollment_id=NULL WHERE sign_in_id=?",first);
        long membership=f.db.insert("edu_attendance_membership",Map.of("schedule_id",1,"student_id",1,"start_lesson",1,"end_lesson",1,"source","OFFLINE","payment_status","HISTORICAL","reason","课次范围","operator_id",20));
        assertEquals(2,report.report(Map.of()).get("pendingCount"));
        f.db.insert("edu_attendance_membership_history",Map.of("membership_id",membership,"action","REMOVE","after_snapshot","{}","operator_id",20,"reason","录入有误"));
        f.db.jdbc().update("UPDATE edu_attendance_lesson SET class_date=? WHERE schedule_id=1 AND lesson_no>1",LocalDate.now().plusDays(10));
        assertEquals(2,report.report(Map.of()).get("pendingCount"),"future effective removal must not clear current entitlement");
        f.db.jdbc().update("UPDATE edu_attendance_lesson SET class_date=original_date WHERE schedule_id=1 AND lesson_no>1");
        assertEquals(1,report.report(Map.of()).get("pendingCount"));
        assertThrows(Exception.class,()->f.tx(()->makeup.arrange(new AttendanceMakeupService.ArrangeRequest(first,target,"不应再补课"))));
    }
    @Test void withdrawalRetiresPendingPlanWithoutTouchingCompletedMakeupOrOriginalLeave(){
        var pending=f.tx(()->makeup.arrange(new AttendanceMakeupService.ArrangeRequest(first,target,"待补")));
        var completed=f.tx(()->makeup.arrange(new AttendanceMakeupService.ArrangeRequest(second,next,"已补")));
        var lesson=f.db.one("SELECT schedule_id,class_date FROM edu_attendance_lesson WHERE lesson_id=?",next);
        long actual=f.db.insert("edu_class_sign_in",Map.of("schedule_id",lesson.get("scheduleId"),"class_date",lesson.get("classDate"),"student_id",2,"student_name","同名孩子","source_type","3","sign_status","5","review_status","1","review_stage","FINAL"));
        var source=f.db.one("SELECT * FROM edu_class_sign_in WHERE sign_in_id=?",first);var done=f.db.one("SELECT * FROM edu_class_sign_in WHERE sign_in_id=?",actual);
        f.tx(()->{f.db.jdbc().update("UPDATE edu_enrollment SET enrollment_status='2',billing_status='CLOSED' WHERE enrollment_id IN (1,2)");MakeupEligibility.retireForRefund(f.db,1,null,20,"已退课");MakeupEligibility.retireForRefund(f.db,2,null,20,"已退课");return null;});
        assertEquals(1,((Number)f.db.one("SELECT cancelled FROM edu_attendance_makeup WHERE plan_id=?",pending.get("planId")).get("cancelled")).intValue());
        assertEquals(0L,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_attendance_lesson_guest WHERE guest_id=?",Long.class,pending.get("guestId")));
        assertEquals(0,((Number)f.db.one("SELECT cancelled FROM edu_attendance_makeup WHERE plan_id=?",completed.get("planId")).get("cancelled")).intValue());
        assertEquals(source,f.db.one("SELECT * FROM edu_class_sign_in WHERE sign_in_id=?",first));assertEquals(done,f.db.one("SELECT * FROM edu_class_sign_in WHERE sign_in_id=?",actual));
        assertEquals(0,report.report(Map.of()).get("pendingCount"));assertEquals(1,report.report(Map.of()).get("makeupCount"));
    }
}
