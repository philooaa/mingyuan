package com.ruoyi.system.service;

import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.shop.ShopRepository;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

class TeachingStatisticsMysqlTest {
    private TeachingStatisticsService.Filter filter(String stage, Long teacher, Integer lecture) {
        return new TeachingStatisticsService.Filter(2026,"秋季",stage,"数学",teacher,lecture);
    }
    @Test void offlineAttendanceCountsOnlyForConsumptionAndPreservesLectureEligibilityAndStableIdentity() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("teaching.stats.mysql"));
        String schema="codex_teaching_stats_test_"+UUID.randomUUID().toString().replace("-","");
        String password=System.getenv().getOrDefault("MYSQL_PWD","");
        try(var admin=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/?serverTimezone=Asia/Shanghai","root",password)) {
            admin.createStatement().execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");
            try {
                var db=new ShopRepository(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai","root",password));
                var j=db.jdbc();var service=new TeachingStatisticsService(db);
                j.execute("CREATE TABLE sys_user(user_id BIGINT PRIMARY KEY,user_name VARCHAR(60),nick_name VARCHAR(60))");
                j.execute("CREATE TABLE edu_course_schedule(schedule_id BIGINT PRIMARY KEY,course_year INT,term_name VARCHAR(30),period_name VARCHAR(30),class_pattern VARCHAR(30),custom_dates TEXT,start_date DATE,end_date DATE,start_time TIME,end_time TIME,grade_name VARCHAR(30),subject_name VARCHAR(30),class_mode CHAR(1),course_class_name VARCHAR(100),teacher_id BIGINT,teacher_name VARCHAR(60))");
                j.execute("CREATE TABLE edu_attendance_lesson(lesson_id BIGINT PRIMARY KEY,schedule_id BIGINT,lesson_no INT,original_date DATE,class_date DATE,teacher_id BIGINT,start_time TIME,end_time TIME,cancelled TINYINT,locked TINYINT,roster_snapshot TEXT)");
                j.execute("CREATE TABLE edu_schedule_adjustment(schedule_id BIGINT,term_name VARCHAR(30),period_name VARCHAR(30),original_date DATE,adjusted_date DATE)");
                j.execute("CREATE TABLE edu_student(student_id BIGINT PRIMARY KEY,student_name VARCHAR(60),del_flag CHAR(1) DEFAULT '0')");
                j.execute("CREATE TABLE edu_student_lesson_account(account_id BIGINT,parent_id BIGINT,student_id BIGINT)");
                j.execute("CREATE TABLE edu_enrollment(enrollment_id BIGINT PRIMARY KEY,schedule_id BIGINT,student_id BIGINT,lesson_account_id BIGINT,parent_id BIGINT,student_name VARCHAR(60),class_date DATE,del_flag CHAR(1) DEFAULT '0',bill_type VARCHAR(30),enrollment_status VARCHAR(30))");
                j.execute("CREATE TABLE edu_attendance_membership(membership_id BIGINT PRIMARY KEY,schedule_id BIGINT,enrollment_id BIGINT,student_id BIGINT,start_lesson INT,end_lesson INT,source VARCHAR(30))");
                j.execute("CREATE TABLE edu_class_sign_in(sign_in_id BIGINT PRIMARY KEY,schedule_id BIGINT,enrollment_id BIGINT,student_id BIGINT,student_name VARCHAR(60),class_date DATE,del_flag CHAR(1) DEFAULT '0',sign_status CHAR(1),review_stage VARCHAR(30),review_status CHAR(1))");
                j.execute("INSERT INTO sys_user VALUES(10,'同名教师','甲'),(9007199254740993,'同名教师','乙')");
                j.execute("INSERT INTO edu_course_schedule VALUES(1,2026,'秋季','周六','DAILY',NULL,'2026-10-01','2026-10-06','08:00','10:00','初一','数学','1','初一数学甲班',10,'甲'),(2,2026,'秋季','周日','DAILY',NULL,'2026-10-01','2026-10-02','10:15','12:15','初一','数学','1','初一数学乙班',10,'甲'),(3,2026,'秋季','周六','CUSTOM_DATES','[\"2026-10-01\",\"2026-10-03\"]','2026-10-01','2026-10-03','13:15','15:15','六年级','数学','1','小学数学',9007199254740993,'乙'),(4,2026,'秋季','周六','DAILY',NULL,'2026-10-01','2026-10-01','08:00','10:00','高一','数学','2','高中一对一',10,'甲'),(5,2027,'春季','周六','DAILY',NULL,'2027-03-01','2027-03-01','08:00','10:00','初一','英语','1','其他年份学科',10,'甲')");
                j.execute("ALTER TABLE edu_course_schedule ADD del_flag CHAR(1) DEFAULT '0',ADD status CHAR(1) DEFAULT '0',ADD recruit_status CHAR(1) DEFAULT '0'");
                j.execute("INSERT INTO edu_student VALUES(1,'同名学生','0'),(2,'同名学生','0'),(3,'线下生','0'),(4,'试听生','0'),(5,'已取消','0'),(6,'晚入班','0'),(7,'小学学生','0'),(8,'高中学生','0'),(9,'已移出','0')");
                j.execute("INSERT INTO edu_student_lesson_account VALUES(200,500,2)");
                j.execute("INSERT INTO edu_enrollment(enrollment_id,schedule_id,student_id,lesson_account_id,parent_id,student_name,bill_type,enrollment_status) VALUES(1,1,1,NULL,500,'同名学生',NULL,'报名成功'),(2,1,NULL,200,500,'同名学生',NULL,'待确认'),(3,1,1,NULL,500,'同名学生',NULL,'1'),(4,1,5,NULL,500,'已取消',NULL,'已取消'),(5,1,6,NULL,500,'晚入班',NULL,'0'),(6,2,1,NULL,500,'同名学生',NULL,'1'),(7,3,7,NULL,500,'小学学生',NULL,'1'),(8,4,8,NULL,500,'高中学生',NULL,'1'),(9,1,5,NULL,500,'合单', 'CART_ORDER','1'),(10,1,9,NULL,500,'已移出',NULL,'1'),(11,1,5,NULL,500,'已拒绝',NULL,'老师已拒绝')");
                j.execute("ALTER TABLE edu_enrollment ADD pay_status VARCHAR(20) DEFAULT '已支付',ADD billing_status VARCHAR(30) DEFAULT 'OPEN',ADD settlement_method CHAR(1) DEFAULT 'C',ADD order_enrollment_id BIGINT");
                j.execute("INSERT INTO edu_attendance_membership VALUES(1,1,NULL,3,1,NULL,'OFFLINE'),(2,1,NULL,4,1,NULL,'TRIAL'),(3,1,5,6,5,NULL,'ENROLLED'),(4,1,10,9,1,0,'ENROLLED')");
                j.execute("ALTER TABLE edu_attendance_membership ADD payment_status VARCHAR(30) DEFAULT 'HISTORICAL'");
                String snapshot=JSON.toJSONString(List.of(Map.of("studentId","1","enrollmentId","1","source","ENROLLED"),Map.of("studentId","2","enrollmentId","2","source","ENROLLED"),Map.of("studentId","3","source","OFFLINE"),Map.of("studentId","4","source","TRIAL")));
                j.update("INSERT INTO edu_attendance_lesson VALUES(100,1,1,'2026-10-01','2026-10-01',9007199254740993,'08:00','10:00',0,1,?)",snapshot);
                j.execute("INSERT INTO edu_schedule_adjustment VALUES(0,'秋季','周六','2026-10-02',NULL),(1,'秋季','周六','2026-10-02','2026-10-07')");
                j.execute("INSERT INTO edu_class_sign_in(sign_in_id,schedule_id,enrollment_id,student_id,student_name,class_date,sign_status,review_stage,review_status) VALUES(1,1,1,1,'同名学生','2026-10-01','1','FINAL','1'),(2,1,3,1,'同名学生','2026-10-01','1','FINAL','1'),(3,1,2,2,'同名学生','2026-10-01','1','FINAL','1'),(4,1,NULL,4,'试听生','2026-10-01','4','FINAL','1'),(5,1,NULL,3,'线下生','2026-10-01','1','REVIEW','0'),(6,1,NULL,3,'线下生','2026-10-03','1','FINAL','1'),(7,2,6,1,'同名学生','2026-10-01','3','FINAL','1'),(8,4,8,8,'高中学生','2026-10-01','1',NULL,'1'),(9,1,1,1,'未来签到','2099-10-01','1','FINAL','1'),(10,1,1,1,'同名学生','2026-10-02','2','FINAL','1')");

                // Three online students in course 1 plus the same student in course 2. Same-name siblings remain distinct.
                var all=service.report(filter("junior",10L,null));assertEquals(4,all.registered().size());assertEquals(BigDecimal.ONE,all.consumptionCount());
                assertTrue(all.registered().stream().noneMatch(r->Set.of("线下生","试听生","已取消","已移出","已拒绝").contains(r.get("studentName"))));
                assertEquals(3,service.report(filter("junior",null,1)).registered().size()); // 2 in frozen roster + 1 in second course
                assertEquals(2,service.report(filter("junior",9007199254740993L,1)).registered().size());
                assertEquals(1,service.report(filter("junior",10L,1)).registered().size());
                assertEquals(2,service.report(filter("junior",null,3)).registered().size()); // late entry is lecture 5
                assertEquals(3,service.report(filter("junior",null,6)).registered().size());
                var second=service.report(filter("junior",10L,2));
                assertTrue(second.registered().stream().anyMatch(r->"2026-10-03".equals(r.get("classDate"))));
                assertEquals(BigDecimal.ONE,second.consumptionCount());
                var moved=service.report(filter("junior",10L,6));assertEquals(3,moved.registered().size());assertTrue(moved.registered().stream().anyMatch(r->"2026-10-07".equals(r.get("classDate"))));
                assertEquals(new BigDecimal("3"),service.report(filter("junior",9007199254740993L,1)).consumptionCount()); // trial attended still consumes; duplicate sign-in counts once
                assertEquals(new BigDecimal("4"),service.report(filter("junior",null,null)).consumptionCount());
                assertEquals(new BigDecimal("1.5"),service.report(filter("senior",null,null)).consumptionCount());
                assertEquals(1,service.report(filter("primary",9007199254740993L,2)).registered().size());
                assertEquals(0,service.report(new TeachingStatisticsService.Filter(2027,"秋季","","数学",null,null)).registered().size());
                assertEquals(0,service.report(new TeachingStatisticsService.Filter(2027,"春季","junior","英语",10L,1)).consumed().size()); // empty course is valid
                var details=service.details(filter("junior",null,null),"registered",1,2);assertEquals(4,details.get("total"));assertEquals(2,((List<?>)details.get("rows")).size());assertEquals(true,details.get("hasMore"));
                assertEquals(0,((List<?>)service.details(filter("junior",null,null),"registered",100,2).get("rows")).size());
                var grouped=service.students(filter("junior",null,null),"registered",1,30);
                assertEquals(3,grouped.get("total"));assertEquals(4,grouped.get("recordTotal"));assertEquals(new BigDecimal("4"),grouped.get("personCount"));
                assertEquals(2,((List<Map<String,Object>>)grouped.get("rows")).stream().filter(r->"同名学生".equals(r.get("studentName"))).count());
                var studentOne=service.studentDetails(filter("junior",null,null),"registered","studentId:1",1,1);
                assertEquals(2,studentOne.get("total"));assertEquals(true,studentOne.get("hasMore"));
                assertEquals(1,service.studentDetails(filter("junior",null,3),"registered","studentId:1",1,30).get("total")); // selected lecture applies to popup too
                var courseFilter=new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",null,null,1L);
                assertEquals(3,service.courseStudents(courseFilter,1,30).get("registeredCount"));
                assertEquals(new BigDecimal("4"),service.courseStudents(courseFilter,1,30).get("consumedCount"));
                assertEquals(5,service.courseStudents(courseFilter,1,30).get("total")); // three registered students, one trial and one offline attendee
                assertEquals(1,service.courseStudentLessons(courseFilter,"studentId:3",1,30).get("total"));
                assertEquals(0,service.studentDetails(courseFilter,"registered","studentId:3",1,30).get("total"));
                var courseRows=(List<Map<String,Object>>)service.courseStatistics(filter("junior",null,null),1,30).get("rows");
                assertEquals(2,courseRows.size());assertEquals(4,courseRows.stream().mapToInt(r->((Number)r.get("registeredCount")).intValue()).sum());
                var lectures=service.courseStudentLessons(courseFilter,"studentId:1",1,30);
                assertEquals(6,lectures.get("total"));assertEquals(new BigDecimal("1"),lectures.get("personCount"));
                assertEquals(2,service.courseStudentLessons(courseFilter,"studentId:6",1,30).get("total")); // joins at lecture 5
                assertEquals(1,service.courseStudentLessons(courseFilter,"studentId:4",1,30).get("total")); // trial has only actual attendance
                var lectureThree=new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",null,3,1L);
                assertEquals(1,service.courseStudentLessons(lectureThree,"studentId:1",1,30).get("total"));
                var otherCourse=new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",null,null,2L);
                assertEquals(0,service.courseStudentLessons(otherCourse,"studentId:6",1,30).get("total")); // never leak another course's student
                j.execute("INSERT INTO edu_schedule_adjustment VALUES(1,'秋季','周六','2026-10-04',NULL)");
                var withStop=(List<Map<String,Object>>)service.courseStudentLessons(courseFilter,"studentId:1",1,30).get("rows");
                assertEquals(5,withStop.size());
                assertTrue(withStop.stream().noneMatch(r->"2026-10-04".equals(r.get("originalDate"))));
                assertEquals(3,((Number)withStop.stream().filter(r->"2026-10-05".equals(r.get("originalDate"))).findFirst().orElseThrow().get("lessonNo")).intValue());
                assertTrue(withStop.stream().noneMatch(r->r.containsKey("rosterSnapshot")));
                var opts=service.options();assertEquals(3,((List<?>)opts.get("stages")).size());assertTrue(JSON.toJSONString(opts).contains("9007199254740993"));
                assertEquals(1,j.queryForObject("SELECT COUNT(*) FROM edu_attendance_lesson",Integer.class));assertEquals(10,j.queryForObject("SELECT COUNT(*) FROM edu_class_sign_in",Integer.class)); // read-only: no calendar/snapshot materialization
                assertThrows(ServiceException.class,()->service.details(filter("",null,null),"registered",0,30));
                assertThrows(ServiceException.class,()->new TeachingStatisticsService.Filter(1999,"","","",null,null));
                assertThrows(ServiceException.class,()->new TeachingStatisticsService.Filter(2026,"","bogus","",null,null));
                j.update("UPDATE edu_course_schedule SET term_name='寒假二期' WHERE schedule_id=3");
                assertEquals(1,service.report(new TeachingStatisticsService.Filter(2026,"寒假","primary","数学",null,2)).registered().size());

                j.update("UPDATE edu_enrollment SET pay_status='未支付' WHERE enrollment_id IN (1,3)");
                assertEquals(3,service.summary(filter("junior",null,null)).get("registeredCount"));
                j.update("UPDATE edu_enrollment SET pay_status='已支付',billing_status='HISTORY_PENDING' WHERE enrollment_id IN (1,3)");
                assertEquals(3,service.summary(filter("junior",null,null)).get("registeredCount"));
                j.update("UPDATE edu_enrollment SET billing_status='OPEN' WHERE enrollment_id IN (1,3)");
                j.update("UPDATE edu_attendance_membership SET payment_status='UNKNOWN' WHERE membership_id=1");
                assertEquals(4,service.summary(filter("junior",null,null)).get("registeredCount"));
                j.update("UPDATE edu_attendance_membership SET payment_status='HISTORICAL' WHERE membership_id=1");
                assertEquals(4,service.summary(filter("junior",null,null)).get("registeredCount"));
                assertEquals(new BigDecimal("4"),service.summary(filter("junior",null,null)).get("consumedCount"));

                // Disabling/closing recruitment keeps history; deletion excludes every navigation level.
                j.update("UPDATE edu_course_schedule SET status='1' WHERE schedule_id=1");
                j.update("UPDATE edu_course_schedule SET recruit_status='1' WHERE schedule_id=2");
                var history=service.courseStatistics(filter("junior",null,null),1,30);
                assertEquals(4,history.get("registeredCount"));assertEquals(new BigDecimal("4"),history.get("consumedCount"));assertEquals(2,history.get("total"));
                assertEquals(3,service.courseStudents(courseFilter,1,30).get("registeredCount"));
                assertEquals(new BigDecimal("4"),service.courseStudents(courseFilter,1,30).get("consumedCount"));
                assertEquals(1,service.courseStudentLessons(lectureThree,"studentId:1",1,30).get("total"));
                j.update("UPDATE edu_course_schedule SET del_flag='2' WHERE schedule_id=1");
                var remaining=service.courseStatistics(filter("junior",null,null),1,30);
                assertEquals(1,remaining.get("registeredCount"));assertEquals(BigDecimal.ZERO,remaining.get("consumedCount"));assertEquals(1,remaining.get("total"));
                assertEquals("2",((List<Map<String,Object>>)remaining.get("rows")).get(0).get("scheduleId"));
                assertEquals(1,service.summary(filter("junior",null,null)).get("registeredCount"));
                assertEquals(0,service.details(filter("junior",null,null),"consumed",1,30).get("total"));
                assertEquals(1,service.students(filter("junior",null,null),"registered",1,30).get("recordTotal"));
                assertEquals(0,service.courseStudents(courseFilter,1,30).get("total"));
                assertEquals(0,service.courseStudentLessons(courseFilter,"studentId:1",1,30).get("total"));
                assertEquals(0,service.courseStatistics(lectureThree,1,30).get("total"));
                assertEquals(0,service.studentDetails(courseFilter,"consumed","studentId:1",1,30).get("total"));
                assertTrue(((List<Map<String,Object>>)service.options().get("lessons")).stream().noneMatch(o->"6".equals(o.get("value"))));
                assertEquals(10,j.queryForObject("SELECT COUNT(*) FROM edu_class_sign_in",Integer.class)); // data is excluded, never erased

                // A calendar week can include courses whose course year differs from the actual class year.
                j.execute("""
                    INSERT INTO edu_class_sign_in(sign_in_id,schedule_id,student_id,student_name,class_date,sign_status,review_stage,review_status)
                    VALUES(21,5,1,'跨年到课','2025-12-29','1','FINAL','1'),
                          (22,5,1,'跨年到课','2025-12-29','1','FINAL','1'),
                          (23,4,8,'一对一到课','2026-01-04','1','FINAL','1'),
                          (24,5,1,'下一周到课','2026-01-05','1','FINAL','1'),
                          (25,4,8,'尚未终审','2026-01-03','1','PENDING_FINAL','1')
                    """);
                var monday=LocalDate.parse("2025-12-29");
                var crossYear=new TeachingStatisticsService.Filter(2026,"","","",null,null,null,monday);
                var weeklyTotal=service.weeklyLessons(monday).stream()
                    .map(row->(BigDecimal)row.get("consumptionCount")).reduce(BigDecimal.ZERO,BigDecimal::add);
                assertEquals(new BigDecimal("2.5"),weeklyTotal);
                assertEquals(weeklyTotal,service.courseStatistics(crossYear,1,30).get("consumedCount"));
                assertEquals(1,service.lessonDetails(5L,monday).size());
                assertEquals(weeklyTotal,service.weeklyHistory(monday,monday.plusWeeks(1)).get(0).get("consumptionCount"));
                var selectedCourse=new TeachingStatisticsService.Filter(2026,"","","",null,null,4L,monday);
                assertEquals(new BigDecimal("1.5"),service.courseStudents(selectedCourse,1,30).get("consumedCount"));
                assertEquals(1,service.courseStudentLessons(selectedCourse,"studentId:8",1,30).get("total"));
                assertThrows(ServiceException.class,()->new TeachingStatisticsService.Filter(null,"","","",null,null,null,monday));
                assertThrows(ServiceException.class,()->new TeachingStatisticsService.Filter(2026,"","","",null,null,null,monday.plusDays(1)));

            } finally { admin.createStatement().execute("DROP DATABASE "+schema); }
        }
    }
}
