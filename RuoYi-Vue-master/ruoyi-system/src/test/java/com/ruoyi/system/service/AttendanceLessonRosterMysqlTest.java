package com.ruoyi.system.service;

import static org.junit.jupiter.api.Assertions.*;
import com.ruoyi.common.exception.ServiceException;
import java.nio.file.*;
import java.util.*;
import java.time.*;
import java.sql.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import com.ruoyi.system.shop.ShopRepository;
import com.ruoyi.common.core.domain.model.MiniAppSignSubmitBody;

/** Explicit disposable-MySQL regression suite; inherited setup rejects business schemas. */
@EnabledIfEnvironmentVariable(named="MINIAPP_SIGN_TEST",matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AttendanceLessonRosterMysqlTest {
    final String schema="codex_attendance_roster_"+UUID.randomUUID().toString().replace("-","");
    ShopRepository db; long course=1,enrollment=1,sibling=2,teacher=10,otherTeacher=11,parent=30;
    LocalDate date=LocalDate.now(ZoneId.of("Asia/Shanghai")).plusYears(2);
    static long id(Map<String,Object> row,String key){return Long.parseLong(row.get(key).toString());}
    static void principal(long actor,String role){ScheduleCrudTest.principal(actor,role);}
    <T> T tx(Callable<T> work){return db.transactions().execute(status->{try{return work.call();}catch(RuntimeException ex){throw ex;}catch(Exception ex){throw new RuntimeException(ex);}});}
    @BeforeAll void setup()throws Exception {
        String password=System.getenv().getOrDefault("MYSQL_PWD","");
        try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/","root",password)){c.createStatement().execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");}
        db=new ShopRepository(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai","root",password));
        db.jdbc().execute("CREATE TABLE sys_user(user_id BIGINT PRIMARY KEY,user_name VARCHAR(64),nick_name VARCHAR(64),phonenumber VARCHAR(20),status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");
        db.jdbc().execute("CREATE TABLE sys_role(role_id BIGINT PRIMARY KEY,role_key VARCHAR(30),status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");
        db.jdbc().execute("CREATE TABLE sys_user_role(user_id BIGINT,role_id BIGINT)");
        db.jdbc().execute("CREATE TABLE edu_course_schedule(schedule_id BIGINT PRIMARY KEY AUTO_INCREMENT,schedule_code VARCHAR(32),time_slot VARCHAR(30),recruit_status CHAR(1),enrolled_count INT,lesson_location VARCHAR(200),course_class_name VARCHAR(100),grade_name VARCHAR(64) DEFAULT '一年级',subject_name VARCHAR(64) DEFAULT '数学',course_year INT,term_name VARCHAR(64),period_name VARCHAR(30),class_pattern VARCHAR(30),schedule_rule_id BIGINT,schedule_rule_name VARCHAR(100),schedule_rule_version BIGINT,custom_dates TEXT,start_date DATE,end_date DATE,start_time TIME,end_time TIME,teacher_id BIGINT,class_mode CHAR(1),status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");
        db.jdbc().execute("CREATE TABLE edu_student(student_id BIGINT PRIMARY KEY AUTO_INCREMENT,parent_id BIGINT,student_name VARCHAR(64),grade_code VARCHAR(30),create_by VARCHAR(64),update_by VARCHAR(64),update_time DATETIME,del_flag CHAR(1) DEFAULT '0')");
        db.jdbc().execute("CREATE TABLE edu_enrollment(enrollment_id BIGINT PRIMARY KEY,schedule_id BIGINT,student_id BIGINT,parent_id BIGINT,student_name VARCHAR(64),contact_phone VARCHAR(20),class_date DATE,enrollment_status VARCHAR(20) DEFAULT '1',del_flag CHAR(1) DEFAULT '0')");
        db.jdbc().execute("ALTER TABLE edu_enrollment ADD billing_close_reason VARCHAR(100),ADD lesson_account_id BIGINT,ADD order_enrollment_id BIGINT,ADD bill_type VARCHAR(30) DEFAULT 'COURSE',ADD pay_status VARCHAR(20) DEFAULT '已支付',ADD billing_status VARCHAR(30) DEFAULT 'OPEN',ADD settlement_method CHAR(1) DEFAULT 'C'");
        db.jdbc().execute("CREATE TABLE edu_tuition_refund(refund_id BIGINT PRIMARY KEY,payment_id BIGINT,refund_kind VARCHAR(24),refund_status VARCHAR(24),class_sign_in_id BIGINT,approved_amount DECIMAL(10,2),completed_time DATETIME)");
        db.jdbc().execute("CREATE TABLE edu_student_lesson_account(account_id BIGINT PRIMARY KEY AUTO_INCREMENT,student_id BIGINT UNIQUE,parent_id BIGINT,student_name VARCHAR(30),grade_name VARCHAR(20),request_key VARCHAR(100),create_by VARCHAR(64),create_time DATETIME)");
        db.jdbc().execute("CREATE TABLE edu_schedule_adjustment(adjustment_id BIGINT PRIMARY KEY AUTO_INCREMENT,schedule_id BIGINT,term_name VARCHAR(64),period_name VARCHAR(64),original_date DATE,adjusted_date DATE,reason VARCHAR(255))");
        db.jdbc().execute("CREATE TABLE edu_class_sign_in(sign_in_id BIGINT PRIMARY KEY AUTO_INCREMENT,schedule_id BIGINT,class_date DATE,student_id BIGINT,enrollment_id BIGINT,student_name VARCHAR(64),source_type CHAR(1),review_stage VARCHAR(24),review_status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");
        db.jdbc().update("INSERT INTO sys_user(user_id,user_name) VALUES(1,'admin'),(10,'teacher'),(11,'other'),(30,'parent'),(20,'education'),(40,'business')");
        db.jdbc().update("INSERT INTO sys_role(role_id,role_key) VALUES(1,'teacher'),(2,'parent'),(3,'education'),(4,'business_admin')");
        db.jdbc().update("INSERT INTO sys_user_role VALUES(10,1),(11,1),(30,2),(20,3),(40,4)");
        db.jdbc().update("INSERT INTO edu_student(student_id,parent_id,student_name) VALUES(1,30,'同名孩子'),(2,30,'同名孩子'),(3,30,'线下学生')");
        db.jdbc().update("INSERT INTO edu_course_schedule(schedule_id,course_class_name,course_year,term_name,period_name,class_pattern,start_date,end_date,start_time,end_time,teacher_id,class_mode) VALUES(1,'隔离测试',?,'秋季','周一','DAILY',?,?,'00:00:00','00:01:00',10,'1')",date.getYear(),date.toString(),date.plusDays(5).toString());
        db.jdbc().update("INSERT INTO edu_enrollment(enrollment_id,schedule_id,student_id,parent_id,student_name) VALUES(1,1,1,30,'同名孩子'),(2,1,2,30,'同名孩子')");
    }
    @AfterAll void cleanup()throws Exception{if(db!=null)try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/","root",System.getenv().getOrDefault("MYSQL_PWD",""))){c.createStatement().execute("DROP DATABASE "+schema);}}
    MiniAppSignSubmitBody submitBody(String day){var b=new MiniAppSignSubmitBody();b.setScheduleId(course);b.setClassDate(day);var a=new MiniAppSignSubmitBody.Detail();a.setEnrollmentId(enrollment);var c=new MiniAppSignSubmitBody.Detail();c.setEnrollmentId(sibling);b.setDetails(List.of(a,c));return b;}
    @Test void runRoster() throws Exception {
        String schema=db.jdbc().queryForObject("SELECT DATABASE()",String.class);
        assertTrue(schema.matches("codex_[a-zA-Z0-9_]+"),"Disposable schema required");
        String migration=Files.readString(Path.of("../../database/migrations/20261106_attendance_lesson_roster.sql"))+Files.readString(Path.of("../../database/migrations/20261118_attendance_lesson_guests.sql"))+Files.readString(Path.of("../../database/migrations/20261122_attendance_makeup.sql"))+Files.readString(Path.of("../../database/migrations/20261123_teacher_led_makeup.sql"));
        for(int repeat=0;repeat<2;repeat++)tx(()->{for(String statement:migration.split(";"))if(!statement.isBlank())db.jdbc().execute(statement);return null;});
        var service=new AttendanceLessonRosterService(db);
        db.jdbc().update("UPDATE edu_course_schedule SET class_pattern='DAILY',start_date=?,end_date=?,start_time='00:00:00',end_time='00:01:00' WHERE schedule_id=?",date.toString(),date.plusDays(5).toString(),course);
        principal(1,"admin");var lessons=tx(()->service.lessons(course));assertEquals(6,lessons.size());
        db.jdbc().update("UPDATE edu_attendance_lesson SET class_date=NULL,cancelled=1 WHERE schedule_id=? AND lesson_no=6",course);
        assertDoesNotThrow(()->tx(()->service.lessons(course)));
        assertTrue(tx(()->service.hasLessonInRange(course,date.toString(),date.toString())));
        assertFalse(tx(()->service.hasLessonInRange(course,date.minusDays(1).toString(),date.minusDays(1).toString())));
        assertTrue(tx(()->service.hasLessonInRange(course,null,date.toString())));
        assertThrows(ServiceException.class,()->tx(()->service.hasLessonInRange(course,date.plusDays(1).toString(),date.toString())));
        long first=id(lessons.get(0),"lessonId"),third=id(lessons.get(2),"lessonId"),fifth=id(lessons.get(4),"lessonId");
        var initial=tx(()->service.roster(course,first));assertEquals(2,initial.size());assertEquals(2,initial.stream().map(r->r.get("studentId")).distinct().count());
        // An old client may still submit a cached unpaid student: both reads and writes must reject it.
        for(String stage:List.of("未支付","已退款")) {
            db.jdbc().update("UPDATE edu_enrollment SET pay_status=? WHERE enrollment_id=1",stage);
            assertEquals(1,tx(()->service.roster(course,first)).size());
            principal(teacher,"teacher");assertThrows(ServiceException.class,()->tx(()->{service.validateSubmission(submitBody(date.toString()));return null;}));principal(1,"admin");
        }
        db.jdbc().update("UPDATE edu_enrollment SET pay_status='已减免' WHERE enrollment_id=1");
        assertEquals(2,tx(()->service.roster(course,first)).size());
        db.jdbc().update("UPDATE edu_enrollment SET pay_status='已支付',billing_status='HISTORY_PENDING' WHERE enrollment_id=1");
        assertEquals(1,tx(()->service.roster(course,first)).size());
        db.jdbc().update("INSERT INTO edu_enrollment(enrollment_id,parent_id,student_name,bill_type,pay_status,billing_status) VALUES(99,30,'同名孩子','CART_ORDER','已支付','OPEN')");
        db.jdbc().update("UPDATE edu_enrollment SET bill_type='COURSE_ITEM',order_enrollment_id=99,pay_status='未支付',billing_status='OPEN' WHERE enrollment_id=1");
        assertEquals(2,tx(()->service.roster(course,first)).size());
        db.jdbc().update("UPDATE edu_enrollment SET pay_status='已减免' WHERE enrollment_id=99");
        assertEquals(2,tx(()->service.roster(course,first)).size(),"确认零元的购物车账单仍可点名");
        db.jdbc().update("UPDATE edu_enrollment SET pay_status='未支付' WHERE enrollment_id=99");
        db.jdbc().update("UPDATE edu_enrollment SET pay_status='已支付' WHERE enrollment_id=1");
        assertEquals(1,tx(()->service.roster(course,first)).size());
        assertThrows(ServiceException.class,()->tx(()->service.add(new AttendanceLessonRosterService.MembershipRequest(course,1L,1L,1,null,"ENROLLED","ENROLLMENT","未付款不可插班"))));
        db.jdbc().update("UPDATE edu_enrollment SET bill_type='COURSE',order_enrollment_id=NULL,billing_status='OPEN' WHERE enrollment_id=1");
        db.jdbc().update("DELETE FROM edu_enrollment WHERE enrollment_id=99");
        long child=id(db.one("SELECT student_id FROM edu_enrollment WHERE enrollment_id=?",enrollment),"studentId");
        var financeBefore=db.rows("SELECT * FROM edu_enrollment ORDER BY enrollment_id");
        long member=tx(()->service.add(new AttendanceLessonRosterService.MembershipRequest(course,child,enrollment,3,null,"ENROLLED","ENROLLMENT","第三讲插班")));
        assertEquals(1,tx(()->service.roster(course,first)).size());assertEquals(2,tx(()->service.roster(course,third)).size());
        principal(teacher,"teacher");var invalid=submitBody(date.toString());assertThrows(ServiceException.class,()->tx(()->{service.validateSubmission(invalid);return null;}));
        principal(1,"admin");tx(()->{service.lockLesson(course,date.plusDays(2).toString(),teacher);return null;});
        var snapshot=tx(()->service.roster(course,third));
        var storedSnapshot=db.one("SELECT roster_snapshot FROM edu_attendance_lesson WHERE lesson_id=?",third).get("rosterSnapshot");
        db.jdbc().update("UPDATE edu_enrollment SET pay_status='未支付' WHERE enrollment_id=1");
        assertEquals(1,tx(()->service.roster(course,third)).size());
        assertEquals(storedSnapshot,db.one("SELECT roster_snapshot FROM edu_attendance_lesson WHERE lesson_id=?",third).get("rosterSnapshot"));
        db.jdbc().update("UPDATE edu_enrollment SET pay_status='已支付' WHERE enrollment_id=1");

        assertThrows(ServiceException.class,()->tx(()->{service.remove(member,new AttendanceLessonRosterService.RemovalRequest(course,3,"不能更改本讲"));return null;}));
        tx(()->{service.remove(member,new AttendanceLessonRosterService.RemovalRequest(course,5,"第五讲起移出"));return null;});
        assertEquals(snapshot,tx(()->service.roster(course,third)));assertEquals(1,tx(()->service.roster(course,fifth)).size());
        var collision=new LinkedHashMap<String,Object>();collision.put("schedule_id",course);collision.put("original_date",date.toString());collision.put("adjusted_date",date.plusDays(2).toString());collision.put("reason","不得覆盖已提交讲次");long collisionId=db.insert("edu_schedule_adjustment",collision);
        db.jdbc().update("INSERT INTO edu_class_sign_in(schedule_id,class_date,student_name,source_type,review_stage) VALUES(1,?,'已提交','1','PENDING_FIRST')",date.plusDays(2).toString());
        var beforeCollision=db.rows("SELECT * FROM edu_attendance_lesson ORDER BY lesson_id");assertThrows(ServiceException.class,()->tx(()->service.lessons(course)));assertEquals(beforeCollision,db.rows("SELECT * FROM edu_attendance_lesson ORDER BY lesson_id"));
        db.jdbc().update("UPDATE edu_schedule_adjustment SET adjusted_date=? WHERE adjustment_id=?",date.plusDays(1).toString(),collisionId);assertThrows(ServiceException.class,()->tx(()->service.lessons(course)));assertEquals(beforeCollision,db.rows("SELECT * FROM edu_attendance_lesson ORDER BY lesson_id"));
        db.jdbc().update("DELETE FROM edu_schedule_adjustment WHERE adjustment_id=?",collisionId);db.jdbc().update("DELETE FROM edu_class_sign_in WHERE schedule_id=1");

        assertEquals(financeBefore,db.rows("SELECT * FROM edu_enrollment ORDER BY enrollment_id"));
        var adjustment=new LinkedHashMap<String,Object>();adjustment.put("schedule_id",course);adjustment.put("original_date",date.toString());adjustment.put("adjusted_date",date.plusDays(10).toString());adjustment.put("reason","调课身份测试");db.insert("edu_schedule_adjustment",adjustment);
        var moved=tx(()->service.lessons(course));var last=moved.get(moved.size()-1);
        assertEquals(first,id(last,"lessonId"));assertEquals(date.plusDays(10).toString(),last.get("classDate"));
        assertEquals(moved.size(),id(last,"displayLessonNo"));assertEquals(1,id(moved.get(0),"displayLessonNo"));
        assertEquals(snapshot,tx(()->service.roster(course,third)));
        principal(teacher,"teacher");
        assertTrue((Boolean)tx(()->service.teacherLesson(course,first)).get("upcoming"));
        assertThrows(ServiceException.class,()->tx(()->{
            service.requireStarted(course,date.toString(),first);
            return null;
        }),"调课前的日期不能继续提交");
        assertThrows(ServiceException.class,()->tx(()->{
            service.requireStarted(course,date.plusDays(10).toString(),first);
            return null;
        }),"实际开课前不能提交");
        principal(1,"admin");
        db.jdbc().update("UPDATE edu_course_schedule SET teacher_id=?,start_date=? WHERE schedule_id=?",otherTeacher,date.plusDays(1).toString(),course);
        var locked=tx(()->service.lessons(course)).stream().filter(r->id(r,"lessonId")==third).findFirst().orElseThrow();assertEquals(String.valueOf(teacher),locked.get("teacherId"));assertEquals(3,((Number)locked.get("lessonNo")).intValue());
        assertEquals(2,id(locked,"displayLessonNo"));
        assertEquals(storedSnapshot,db.one("SELECT roster_snapshot FROM edu_attendance_lesson WHERE lesson_id=?",third).get("rosterSnapshot"));
        var projected=tx(()->service.roster(course,third));
        assertEquals(2,id(projected.get(1),"displayStartLesson"));
        projected.forEach(row->row.remove("displayStartLesson"));snapshot.forEach(row->row.remove("displayStartLesson"));
        assertEquals(snapshot,projected);
        principal(teacher,"teacher");var returned=submitBody(date.plusDays(2).toString());tx(()->{service.validateSubmission(returned);return null;});assertEquals(2,tx(()->service.teacherRoster(course,date.plusDays(2).toString())).size());
        assertEquals(String.valueOf(teacher),tx(()->service.teacherLesson(course,third)).get("teacherId"));
        var ownHistoricalCourses=(List<Map<String,Object>>)tx(()->service.todos("teacher",true)).get("courses");
        assertTrue(ownHistoricalCourses.stream().anyMatch(row->String.valueOf(course).equals(row.get("scheduleId"))),"历史快照教师仍可从班级入口找到课程");
        principal(otherTeacher,"teacher");assertThrows(ServiceException.class,()->tx(()->service.teacherLesson(course,third)));
        principal(otherTeacher,"teacher");assertThrows(ServiceException.class,()->tx(()->{service.validateSubmission(submitBody(date.plusDays(2).toString()));return null;}));assertThrows(ServiceException.class,()->tx(()->service.teacherRoster(course,date.plusDays(2).toString())));
        long offline=3;principal(1,"admin");
        long unpaid=tx(()->service.add(new AttendanceLessonRosterService.MembershipRequest(course,offline,null,5,null,"OFFLINE","UNPAID","线下名单不创建账单")));
        assertTrue(unpaid>0);assertEquals(financeBefore,db.rows("SELECT * FROM edu_enrollment ORDER BY enrollment_id"));
        assertThrows(ServiceException.class,()->tx(()->service.add(new AttendanceLessonRosterService.MembershipRequest(course,offline,null,5,null,"OFFLINE","PAID","禁止伪造缴费"))));
        principal(parent,"parent");assertThrows(ServiceException.class,()->service.courses(""));assertThrows(ServiceException.class,()->service.students(""));assertThrows(ServiceException.class,()->tx(()->service.todos("education")));
        principal(teacher,"teacher");assertThrows(ServiceException.class,()->service.students(""));assertThrows(ServiceException.class,()->tx(()->service.lessons(course)));assertThrows(ServiceException.class,()->tx(()->service.todos("business_admin")));
        principal(otherTeacher,"teacher");
        var canonical=new MiniAppSignSubmitBody();canonical.setScheduleId(course);canonical.setClassDate(date.plusDays(4).toString());
        var linked=new MiniAppSignSubmitBody.Detail();linked.setEnrollmentId(sibling);linked.setStudentName("伪造姓名");linked.setSourceType("3");
        var temp=new MiniAppSignSubmitBody.Detail();temp.setStudentId(offline);temp.setStudentName("伪造姓名");temp.setSourceType("2");canonical.setDetails(List.of(linked,temp));
        temp.setSignStatus("1");
        tx(()->{service.validateSubmission(canonical);return null;});
        assertTrue(tx(()->service.teacherRoster(course,date.plusDays(4).toString())).stream().anyMatch(row->"3".equals(row.get("studentId"))));
        db.jdbc().update("UPDATE edu_attendance_membership SET payment_status='HISTORICAL' WHERE membership_id=?",unpaid);
        tx(()->{service.validateSubmission(canonical);return null;});assertEquals("同名孩子",linked.getStudentName());assertEquals("线下学生",temp.getStudentName());assertEquals("1",temp.getSourceType());
        var dup=new MiniAppSignSubmitBody.Detail();dup.setStudentId(linked.getStudentId());canonical.setDetails(List.of(linked,temp,dup));assertThrows(ServiceException.class,()->tx(()->{service.validateSubmission(canonical);return null;}));
        var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);var jobs=new ArrayList<Future<?>>();
        try {for(int effective:List.of(5,6))jobs.add(pool.submit(()->{principal(1,"admin");try{gate.await();tx(()->{service.remove(unpaid,new AttendanceLessonRosterService.RemovalRequest(course,effective,"并发移出"));return null;});}catch(ServiceException expected){}catch(Exception ex){throw new RuntimeException(ex);}}));gate.countDown();for(var job:jobs)job.get(10,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
        assertEquals(4,((Number)db.one("SELECT end_lesson FROM edu_attendance_membership WHERE membership_id=?",unpaid).get("endLesson")).intValue());
        principal(1,"admin");var expectedSummary=tx(()->service.summary(course,null,null));assertEquals(7L,expectedSummary.get("expectedPersonOccurrences"));assertEquals(0L,expectedSummary.get("formalExpectedPersonOccurrences"));assertEquals(2,((Number)tx(()->service.courseOverviewLessons(course,date.plusDays(2).toString(),date.plusDays(2).toString())).get(0).get("expectedCount")).intValue());
        db.jdbc().update("INSERT INTO edu_class_sign_in(schedule_id,class_date,student_name,source_type,review_stage,review_status) VALUES(1,?,'终审名单','1','FINAL','1')",date.plusDays(2).toString());assertEquals(2L,tx(()->service.summary(course,null,null)).get("formalExpectedPersonOccurrences"));db.jdbc().update("DELETE FROM edu_class_sign_in WHERE schedule_id=1");
        var today=LocalDate.now(ZoneId.of("Asia/Shanghai"));
        db.jdbc().update("INSERT INTO edu_course_schedule(schedule_id,course_class_name,course_year,term_name,period_name,class_pattern,start_date,end_date,start_time,end_time,teacher_id,class_mode) VALUES(2,'待办测试',?,'秋季','周一','DAILY',?,?,'00:00:00','00:00:01',10,'1')",today.getYear(),today.minusDays(1).toString(),today.plusDays(1).toString());
        db.jdbc().update("UPDATE sys_user SET nick_name='王老师' WHERE user_id=?",teacher);
        principal(teacher,"teacher");assertEquals(2,((Number)tx(()->service.todos("teacher")).get("count")).intValue());
        var todoRows=(List<Map<String,Object>>)tx(()->service.todos("teacher")).get("items");
        var courseOptions=(List<Map<String,Object>>)tx(()->service.todos("teacher",true)).get("courses");
        var classTwo=courseOptions.stream().filter(c->"2".equals(String.valueOf(c.get("scheduleId")))).findFirst().orElseThrow();
        assertEquals("周一",classTwo.get("periodName"));assertEquals("00:00–00:00",classTwo.get("timeSlot"));
        assertEquals("一年级",todoRows.get(0).get("gradeName"));assertEquals("数学",todoRows.get(0).get("subjectName"));assertEquals("王老师",todoRows.get(0).get("teacherName"));assertEquals(2L,tx(()->service.todos("teacher")).get("overdueCount"));
        String bookedDay=today.minusDays(1).toString(), openDay=today.plusDays(1).toString();
        db.jdbc().update("INSERT INTO edu_course_schedule(schedule_id,course_class_name,course_year,term_name,period_name,class_pattern,start_date,end_date,start_time,end_time,teacher_id,class_mode) VALUES(70,'一对一签到测试',?,'秋季','周一','DAILY',?,?,'08:00','10:00',10,'2')",
                today.getYear(),bookedDay,openDay);
        db.jdbc().update("INSERT INTO edu_enrollment(enrollment_id,schedule_id,student_id,parent_id,student_name,class_date,enrollment_status) VALUES(70,70,3,30,'已确认学员',?,'已确认'),(71,70,2,30,'已取消学员',?,'2'),(72,70,1,30,'待确认学员',?,'待确认')",bookedDay,openDay,today.toString());
        var singleResult=tx(()->service.todos("teacher",true));
        var singleCourse=((List<Map<String,Object>>)singleResult.get("courses")).stream().filter(c->id(c,"scheduleId")==70L).findFirst().orElseThrow();
        assertEquals("2",singleCourse.get("classMode"));
        var singleItems=((List<Map<String,Object>>)singleResult.get("items")).stream().filter(c->id(c,"scheduleId")==70L).toList();
        assertEquals(3,singleItems.size());
        var booked=singleItems.stream().filter(l->bookedDay.equals(l.get("classDate"))).findFirst().orElseThrow();
        assertEquals("UNSUBMITTED",booked.get("stage"));
        assertEquals(1L,booked.get("expectedCount"));
        assertEquals("BOOKING_PENDING",singleItems.stream().filter(l->today.toString().equals(l.get("classDate"))).findFirst().orElseThrow().get("stage"));
        assertEquals("NO_BOOKING",singleItems.stream().filter(l->openDay.equals(l.get("classDate"))).findFirst().orElseThrow().get("stage"));
        assertEquals(1,((List<Map<String,Object>>)tx(()->service.todos("teacher")).get("items")).stream().filter(c->id(c,"scheduleId")==70L).count());
        principal(otherTeacher,"teacher");
        assertFalse(((List<Map<String,Object>>)tx(()->service.todos("teacher",true)).get("items")).stream().anyMatch(c->id(c,"scheduleId")==70L));
        db.jdbc().update("DELETE FROM edu_enrollment WHERE schedule_id=70");
        db.jdbc().update("DELETE FROM edu_course_schedule WHERE schedule_id=70");
        db.jdbc().update("INSERT INTO edu_class_sign_in(schedule_id,class_date,student_name,source_type,review_stage) VALUES(2,?,'旧点名','2','PENDING_FIRST')",today.minusDays(1).toString());
        principal(20,"education");assertEquals(1,tx(()->service.todos("education")).get("count"));
        db.jdbc().update("INSERT INTO edu_class_sign_in(schedule_id,class_date,student_name,source_type,review_stage) VALUES(2,?,'旧点名','2','PENDING_FINAL')",today.toString());
        assertEquals(1L,service.pendingReviewCount("education").get("count"));
        assertThrows(ServiceException.class,()->service.pendingReviewCount("admin"));
        principal(40,"business_admin");
        assertEquals(1L,service.pendingReviewCount("admin").get("count"));
        principal(40,"business_admin");assertEquals(1,tx(()->service.todos("admin")).get("count"));assertThrows(ServiceException.class,()->tx(()->service.todos("education")));
        assertFalse(service.courses("").isEmpty());
        db.jdbc().update("UPDATE sys_role SET status='1' WHERE role_key='business_admin'");assertThrows(ServiceException.class,()->tx(()->service.todos("admin")));
        db.jdbc().execute("CREATE TABLE sys_dict_data(dict_type VARCHAR(30),dict_label VARCHAR(30),dict_value VARCHAR(30),status CHAR(1))");
        db.jdbc().update("INSERT INTO sys_dict_data VALUES ('edu_grade','一年级','1','0')");
        db.jdbc().update("UPDATE sys_user SET phonenumber='13800000000' WHERE user_id=30");
        db.jdbc().update("INSERT INTO edu_course_schedule(schedule_id,course_class_name,course_year,term_name,period_name,class_pattern,start_date,end_date,teacher_id,class_mode) VALUES(3,'补录测试',?,'秋季','周一','DAILY',?,?,10,'1')", today.minusDays(10).getYear(), today.minusDays(10).toString(), today.minusDays(5).toString());
        principal(20,"education");
        var offlineLessons = tx(() -> service.lessons(3));
        long offlineFirst = id(offlineLessons.get(0),"lessonId"), offlineThird = id(offlineLessons.get(2),"lessonId");
        var offlineDraft = new AttendanceLessonRosterService.OfflineStudentRequest(3L,"仅姓名学生",3);
        principal(teacher,"teacher");
        assertThrows(ServiceException.class, () -> tx(() -> service.addOfflineStudent(offlineDraft)));
        principal(20,"education");
        long studentId = tx(() -> service.addOfflineStudent(offlineDraft)).get("studentId");
        assertThrows(ServiceException.class, () -> tx(() -> service.addOfflineStudent(offlineDraft)));
        assertTrue(tx(() -> service.roster(3, offlineFirst)).stream().noneMatch(row -> id(row,"studentId")==studentId));
        assertEquals("UNKNOWN", db.one("SELECT payment_status FROM edu_attendance_membership WHERE student_id=?",studentId).get("paymentStatus"));
        assertTrue(tx(() -> service.roster(3, offlineThird)).stream().anyMatch(row -> id(row,"studentId")==studentId));
        assertNull(db.one("SELECT parent_id FROM edu_student WHERE student_id=?",studentId).get("parentId"));
        db.jdbc().execute("ALTER TABLE edu_course_schedule ADD COLUMN teacher_name VARCHAR(64)");
        db.jdbc().execute("ALTER TABLE edu_class_sign_in ADD COLUMN sign_status CHAR(1)");
        var signs = new com.ruoyi.system.service.impl.EduClassSignInServiceImpl();
        LessonCreditMysqlTest.inject(signs, "singleDb", db);
        LessonCreditMysqlTest.inject(signs, "rosterService", service);
        String firstDate = offlineLessons.get(0).get("classDate").toString();
        String thirdDate = offlineLessons.get(2).get("classDate").toString();
        principal(teacher,"teacher");
        var offlineBody = new MiniAppSignSubmitBody();
        offlineBody.setScheduleId(3L);offlineBody.setClassDate(thirdDate);
        var offlineRow = new MiniAppSignSubmitBody.Detail();offlineRow.setStudentId(studentId);offlineRow.setSignStatus("1");
        offlineBody.setDetails(List.of(offlineRow));
        tx(() -> {service.validateSubmission(offlineBody);return null;});
        assertEquals("仅姓名学生",offlineRow.getStudentName());
        assertNull(offlineRow.getEnrollmentId());
        assertEquals("1",offlineRow.getSourceType());
        principal(20,"education");
        var beforeEntry = tx(() -> signs.attendanceOverview(3L, firstDate, firstDate));
        assertEquals(List.of(), beforeEntry.get("rows"));
        var overview = tx(() -> signs.attendanceOverview(3L, thirdDate, thirdDate));
        assertEquals(1L, overview.get("plannedExpectedCount"));
        var students = (List<?>) overview.get("rows");
        assertEquals(1, students.size());
        var student = (Map<?,?>) students.get(0);
        assertEquals("仅姓名学生", student.get("studentName"));
        assertEquals(false, student.get("temporary"));
        assertEquals(false, ((Map<?,?>) ((List<?>) student.get("cells")).get(0)).get("recorded"));
        var detail = tx(() -> signs.attendanceStudent(3L, "S:" + studentId, false, thirdDate, thirdDate, 1));
        assertEquals("仅姓名学生", ((Map<?,?>) detail.get("student")).get("studentName"));
        assertEquals(0, detail.get("total"));
        assertThrows(ServiceException.class, () -> tx(() -> signs.attendanceStudent(course, "S:" + studentId, false, null, null, 1)));
        tx(() -> {
            service.bindOfflineStudent(studentId, new AttendanceLessonRosterService.ParentBindingRequest("13800000000"));
            return null;
        });
        assertEquals(30L,id(db.one("SELECT parent_id FROM edu_student WHERE student_id=?",studentId),"parentId"));
        assertEquals(30L,id(db.one("SELECT parent_id FROM edu_student_lesson_account WHERE student_id=?",studentId),"parentId"));
        tx(() -> {
            service.remove(tx(() -> service.roster(3, offlineThird)).stream()
                    .filter(row -> id(row,"studentId")==studentId).map(row -> id(row,"membershipId"))
                    .findFirst().orElseThrow(), new AttendanceLessonRosterService.RemovalRequest(3L,3,"修正历史名单"));
            return null;
        });
        assertTrue(tx(() -> service.roster(3, offlineThird)).stream().noneMatch(row -> id(row,"studentId")==studentId));
        assertEquals(financeBefore, db.rows("SELECT * FROM edu_enrollment ORDER BY enrollment_id"));
        long pendingId = tx(() -> service.addOfflineStudent(
                new AttendanceLessonRosterService.OfflineStudentRequest(3L,"线下学生",3))).get("studentId");
        db.jdbc().update("UPDATE edu_attendance_membership SET payment_status='HISTORICAL' WHERE student_id=?",pendingId);
        assertEquals(List.of(3L),service.bindingCandidates(pendingId).stream().map(row -> id(row,"studentId")).toList());
        String historicalDate = offlineLessons.get(4).get("classDate").toString();
        long historicalLesson = id(offlineLessons.get(4),"lessonId");
        tx(() -> { service.lockLesson(3L, historicalDate, teacher); return null; });
        long historicalSign = db.insert("edu_class_sign_in", Map.of("schedule_id",3L,"class_date",historicalDate,
                "student_id",pendingId,"student_name","线下学生","source_type","1","sign_status","3",
                "review_status","1","review_stage","FINAL"));
        var makeupLesson = offlineLessons.get(5);
        long makeupLessonId = id(makeupLesson,"lessonId");
        long makeupGuest = db.insert("edu_attendance_lesson_guest", Map.of("lesson_id",makeupLessonId,
                "source_lesson_id",historicalLesson,"student_id",pendingId,"source","TRANSFER","operator_id",teacher));
        long makeupPlan = db.insert("edu_attendance_makeup", Map.of("sign_in_id",historicalSign,
                "source_lesson_id",historicalLesson,"target_lesson_id",makeupLessonId,"guest_id",makeupGuest,
                "student_id",pendingId,"operator_id",teacher));
        long duplicateSign = db.insert("edu_class_sign_in", Map.of("schedule_id",3L,"class_date",historicalDate,
                "student_id",3L,"student_name","线下学生（既有记录）","source_type","1","sign_status","1"));
        assertThrows(ServiceException.class, () -> tx(() -> {
            service.linkExistingStudent(pendingId,3L);
            return null;
        }));
        assertEquals(pendingId,id(db.one("SELECT student_id FROM edu_class_sign_in WHERE sign_in_id=?",historicalSign),"studentId"));
        assertNotNull(db.one("SELECT student_id FROM edu_student WHERE student_id=? AND del_flag='0'",pendingId).get("studentId"));
        db.jdbc().update("DELETE FROM edu_class_sign_in WHERE sign_in_id=?",duplicateSign);
        assertThrows(ServiceException.class,() -> tx(() -> {
            service.linkExistingStudent(pendingId,1L);
            return null;
        }));
        tx(() -> {
            service.linkExistingStudent(pendingId,3L);
            return null;
        });
        assertTrue(tx(() -> service.roster(3,historicalLesson)).stream().anyMatch(row -> id(row,"studentId")==3L));
        assertEquals("2",db.one("SELECT del_flag FROM edu_student WHERE student_id=?",pendingId).get("delFlag"));
        assertEquals(30L,id(db.one("SELECT parent_id FROM edu_student WHERE student_id=3"),"parentId"));
        var inherited = db.one("SELECT source,enrollment_id FROM edu_attendance_membership WHERE schedule_id=3 AND student_id=3");
        assertEquals("LINKED_OFFLINE",inherited.get("source"));
        assertNull(inherited.get("enrollmentId"));
        assertEquals(financeBefore,db.rows("SELECT * FROM edu_enrollment ORDER BY enrollment_id"));
        assertTrue(tx(() -> service.roster(3, offlineThird)).stream()
                .anyMatch(row -> id(row,"studentId")==3L && "OFFLINE".equals(row.get("source"))));
        var mergedSign = db.one("SELECT * FROM edu_class_sign_in WHERE sign_in_id=?",historicalSign);
        assertEquals(3L,id(mergedSign,"studentId"));
        assertEquals("3",mergedSign.get("signStatus"));
        assertEquals("FINAL",mergedSign.get("reviewStage"));
        assertEquals(3L,id(db.one("SELECT student_id FROM edu_attendance_lesson_guest WHERE guest_id=?",makeupGuest),"studentId"));
        var mergedMakeup = db.one("SELECT student_id,sign_in_id FROM edu_attendance_makeup WHERE plan_id=?",makeupPlan);
        assertEquals(3L,id(mergedMakeup,"studentId"));
        assertEquals(historicalSign,id(mergedMakeup,"signInId"));
        assertTrue(tx(() -> service.roster(3,historicalLesson)).stream().noneMatch(row -> id(row,"studentId")==pendingId));
        assertEquals(1,tx(() -> signs.attendanceStudent(3L,"S:3",false,historicalDate,historicalDate,1)).get("total"));
        assertTrue(service.pendingParentBindings().stream().noneMatch(row -> id(row,"studentId")==pendingId));
        // A registered child with no orders stays visible after accepting a supplemental roster.
        db.jdbc().update("INSERT INTO edu_student(student_id,parent_id,student_name) VALUES(203,30,'注册孩子')");
        String archive = "SELECT st.student_id FROM edu_student st WHERE st.student_name='注册孩子' AND "
                + StudentArchiveService.visibleProfileSql() + " ORDER BY st.student_id";
        assertEquals(List.of(203L),db.jdbc().queryForList(archive,Long.class));
        long supplemental = tx(() -> service.addOfflineStudent(
                new AttendanceLessonRosterService.OfflineStudentRequest(3L,"注册孩子",6))).get("studentId");
        tx(() -> { service.linkExistingStudent(supplemental,203L); return null; });
        assertEquals(List.of(203L),db.jdbc().queryForList(archive,Long.class));
        assertEquals(financeBefore,db.rows("SELECT * FROM edu_enrollment ORDER BY enrollment_id"));
        // Teachers add real, single-lecture profiles without touching enrollment or finance.
        principal(teacher,"teacher");String targetDate=today.minusDays(8).toString();
        var trial=new AttendanceLessonRosterService.GuestRequest(3L,targetDate,null,"临时试听", "TRIAL",null);
        principal(parent,"parent");assertThrows(ServiceException.class,()->tx(()->service.guestStudents(3,targetDate,"临时")));
        principal(otherTeacher,"teacher");assertThrows(ServiceException.class,()->tx(()->service.addGuest(trial)));
        principal(teacher,"teacher");var guest=tx(()->service.addGuest(trial));long trialId=id(guest,"studentId"),guestId=id(guest,"guestId");
        assertEquals("TRIAL",guest.get("source"));assertNull(db.one("SELECT parent_id FROM edu_student WHERE student_id=?",trialId).get("parentId"));
        assertThrows(ServiceException.class,()->tx(()->service.addGuest(trial)));
        assertEquals(1,tx(()->service.guestStudents(3,targetDate,"临时试听")).size());
        assertTrue(tx(()->service.teacherRoster(3L,targetDate)).stream().anyMatch(row->String.valueOf(trialId).equals(row.get("studentId"))));
        assertTrue(tx(()->service.teacherRoster(3L,today.minusDays(7).toString())).stream().noneMatch(row->String.valueOf(trialId).equals(row.get("studentId"))));
        principal(20,"education");assertTrue(service.pendingParentBindings().stream().anyMatch(row->String.valueOf(trialId).equals(row.get("studentId"))));
        tx(()->{service.bindOfflineStudent(trialId,new AttendanceLessonRosterService.ParentBindingRequest("13800000000"));return null;});
        assertEquals("30",db.one("SELECT parent_id FROM edu_student WHERE student_id=?",trialId).get("parentId"));
        long selectedLesson=id(tx(()->service.lessons(3L)).stream().filter(row->targetDate.equals(row.get("classDate"))).findFirst().orElseThrow(),"lessonId");
        principal(teacher,"teacher");
        assertThrows(ServiceException.class,()->tx(()->{service.removeTrialGuest(3L,selectedLesson,guestId);return null;}));
        principal(20,"education");
        tx(()->{service.removeTrialGuest(3L,selectedLesson,guestId);return null;});
        assertTrue(tx(()->service.roster(3L,selectedLesson)).stream().noneMatch(row->String.valueOf(trialId).equals(row.get("studentId"))));
        assertEquals("30",db.one("SELECT parent_id FROM edu_student WHERE student_id=?",trialId).get("parentId"));
        principal(teacher,"teacher");
        long readdedTrial=id(tx(()->service.addGuest(new AttendanceLessonRosterService.GuestRequest(3L,targetDate,trialId,null,"TRIAL",null))),"guestId");
        var choices=tx(()->service.guestSources(3,targetDate,2));assertFalse(choices.isEmpty());
        long originId=id(choices.get(0),"lessonId");String originDate=choices.get(0).get("classDate").toString();
        var transfer=new AttendanceLessonRosterService.GuestRequest(3L,targetDate,2L,null,"TRANSFER",originId);
        var transferred=tx(()->service.addGuest(transfer));long transferId=id(transferred,"guestId");
        assertEquals("TRANSFER",transferred.get("source"));assertNotNull(transferred.get("originText"));
        principal(1,"admin");assertTrue(tx(()->service.roster(1,originId)).stream().noneMatch(row->"2".equals(row.get("studentId"))));
        assertTrue(tx(()->service.roster(1,id(choices.get(1),"lessonId"))).stream().anyMatch(row->"2".equals(row.get("studentId"))));
        // A historical frozen list can still contain the transferred student.
        db.jdbc().update("UPDATE edu_attendance_lesson SET locked=1,roster_snapshot=? WHERE lesson_id=?",
                "[{\"studentId\":\"2\",\"studentName\":\"转出学员\",\"source\":\"OFFLINE\"}]",originId);
        assertTrue(tx(()->service.roster(1,originId)).isEmpty());
        assertTrue(db.one("SELECT roster_snapshot FROM edu_attendance_lesson WHERE lesson_id=?",originId)
                .get("rosterSnapshot").toString().contains("转出学员"));
        db.jdbc().update("UPDATE edu_attendance_lesson SET locked=0,roster_snapshot=NULL WHERE lesson_id=?",originId);
        assertEquals(1,tx(()->service.guestOutgoing(1,originDate)).size());principal(teacher,"teacher");
        assertThrows(ServiceException.class,()->tx(()->service.addGuest(transfer)));
        tx(()->{service.removeGuest(3,targetDate,transferId);return null;});
        principal(1,"admin");assertTrue(tx(()->service.roster(1,originId)).stream().anyMatch(row->"2".equals(row.get("studentId"))));
        principal(teacher,"teacher");transferred=tx(()->service.addGuest(transfer));long readded=id(transferred,"guestId");
        var submit=new MiniAppSignSubmitBody();submit.setScheduleId(3L);submit.setClassDate(targetDate);
        submit.setDetails(tx(()->service.teacherRoster(3L,targetDate)).stream().map(row->{var d=new MiniAppSignSubmitBody.Detail();d.setStudentId(id(row,"studentId"));d.setStudentName("客户端伪造");return d;}).toList());
        tx(()->{service.validateSubmission(submit);return null;});
        assertEquals(1,submit.getDetails().stream().filter(d->"3".equals(d.getSourceType())).count());
        tx(()->{service.lockLesson(3,targetDate,teacher);return null;});
        assertThrows(ServiceException.class,()->tx(()->{service.removeGuest(3,targetDate,readded);return null;}));
        assertThrows(ServiceException.class,()->tx(()->{service.removeGuest(3,targetDate,readdedTrial);return null;}));
        principal(20,"education");
        assertThrows(ServiceException.class,()->tx(()->{service.removeTrialGuest(3L,selectedLesson,readdedTrial);return null;}));
        assertEquals(financeBefore,db.rows("SELECT * FROM edu_enrollment ORDER BY enrollment_id"));
        System.out.println("PASS: stable lesson identity, effective insertion/removal, locked snapshot and teacher, same-name IDs, paid admission and verified historical membership, immutable finance and role checks");
    }
}
