package com.ruoyi.system.finance;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.shop.ShopRepository;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UnpaidEnrollmentMysqlTest {
    String schema="codex_unpaid_test_"+UUID.randomUUID().toString().replace("-","");ShopRepository db;UnpaidEnrollmentService service;
    final Timestamp at=Timestamp.valueOf("2026-12-01 08:00:00");
    @BeforeAll void setup()throws Exception{
        Assumptions.assumeTrue(Boolean.getBoolean("unpaid.mysql"));
        try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/?serverTimezone=Asia/Shanghai","root",System.getenv().getOrDefault("MYSQL_PWD",""))){c.createStatement().execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");}
        db=new ShopRepository(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai","root",System.getenv().getOrDefault("MYSQL_PWD","")));var j=db.jdbc();
        j.execute("CREATE TABLE sys_user(user_id BIGINT PRIMARY KEY,user_name VARCHAR(60),phonenumber VARCHAR(11) DEFAULT '',status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");j.execute("CREATE TABLE sys_role(role_id BIGINT,role_key VARCHAR(30),status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");j.execute("CREATE TABLE sys_user_role(user_id BIGINT,role_id BIGINT)");
        j.execute("INSERT INTO sys_user(user_id,user_name) VALUES(1,'admin'),(2,'parent'),(3,'other'),(4,'education')");j.execute("INSERT INTO sys_role(role_id,role_key) VALUES(1,'admin'),(2,'parent'),(3,'education')");j.execute("INSERT INTO sys_user_role VALUES(1,1),(2,2),(3,2),(4,3)");
        j.execute("CREATE TABLE edu_course_schedule(schedule_id BIGINT PRIMARY KEY,enrolled_count INT,update_time DATETIME)");
        j.execute("CREATE TABLE edu_enrollment(enrollment_id BIGINT PRIMARY KEY,schedule_id BIGINT,parent_id BIGINT DEFAULT 2,student_id BIGINT DEFAULT 10,lesson_account_id BIGINT,order_enrollment_id BIGINT,bill_type VARCHAR(30) DEFAULT 'COURSE',billing_status VARCHAR(30) DEFAULT 'OPEN',enrollment_status VARCHAR(30) DEFAULT '报名成功',pay_status VARCHAR(30) DEFAULT '未支付',settlement_method CHAR(1) DEFAULT 'C',payable_amount DECIMAL(10,2) DEFAULT 100,price_confirmed_time DATETIME,del_flag CHAR(1) DEFAULT '0',financial_version INT DEFAULT 0,cancel_time DATETIME,cancel_reason VARCHAR(255),billing_closed_time DATETIME,billing_close_reason VARCHAR(255),update_by VARCHAR(60),update_time DATETIME)");
        j.execute("CREATE TABLE edu_tuition_payment(payment_id BIGINT PRIMARY KEY,enrollment_id BIGINT,payment_status VARCHAR(30))");j.execute("CREATE TABLE edu_tuition_receipt(receipt_id BIGINT PRIMARY KEY,payment_id BIGINT)");
        j.execute("CREATE TABLE edu_attendance(attendance_id BIGINT PRIMARY KEY,enrollment_id BIGINT,attendance_status VARCHAR(20) DEFAULT '0',status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0',attended_time DATETIME,confirm_by BIGINT,confirm_name VARCHAR(60),update_by VARCHAR(60),update_time DATETIME)");
        j.execute("CREATE TABLE edu_class_sign_in(sign_in_id BIGINT PRIMARY KEY,enrollment_id BIGINT,schedule_id BIGINT,student_id BIGINT,del_flag CHAR(1) DEFAULT '0')");j.execute("CREATE TABLE edu_student_lesson_account(account_id BIGINT,parent_id BIGINT,student_id BIGINT)");
        j.execute("CREATE TABLE edu_attendance_membership(membership_id BIGINT PRIMARY KEY,enrollment_id BIGINT,student_id BIGINT,start_lesson INT DEFAULT 1,end_lesson INT)");
        j.execute("CREATE TABLE edu_student(student_id BIGINT PRIMARY KEY,parent_id BIGINT,student_name VARCHAR(60),student_phone VARCHAR(11),del_flag CHAR(1) DEFAULT '0')");
        j.execute("CREATE TABLE edu_attendance_lesson_guest(guest_id BIGINT PRIMARY KEY,student_id BIGINT)");
        j.execute("CREATE TABLE edu_user_coupon(user_coupon_id BIGINT PRIMARY KEY,coupon_status VARCHAR(30),locked_enrollment_id BIGINT,locked_until DATETIME,version INT DEFAULT 0,update_time DATETIME)");
        j.execute("CREATE TRIGGER protect_payment_history BEFORE UPDATE ON edu_enrollment FOR EACH ROW BEGIN IF EXISTS(SELECT 1 FROM edu_tuition_payment WHERE enrollment_id=OLD.enrollment_id) AND NOT(OLD.del_flag<=>NEW.del_flag) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Financial enrollment ownership and mode are immutable'; END IF; END");
    }
    @BeforeEach void reset(){for(String table:List.of("edu_student","edu_course_schedule","edu_enrollment","edu_tuition_payment","edu_tuition_receipt","edu_attendance","edu_class_sign_in","edu_student_lesson_account","edu_attendance_membership","edu_user_coupon"))db.jdbc().update("DELETE FROM "+table);db.jdbc().update("INSERT INTO edu_course_schedule VALUES(1,10,NULL),(2,10,NULL)");service=new UnpaidEnrollmentService(db);}
    void bill(long id){db.jdbc().update("INSERT INTO edu_enrollment(enrollment_id,schedule_id,price_confirmed_time) VALUES(?,1,?)",id,Timestamp.valueOf(at.toLocalDateTime().minusHours(73)));}
    @AfterAll void cleanup()throws Exception{if(db!=null)try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/","root",System.getenv().getOrDefault("MYSQL_PWD",""))){c.createStatement().execute("DROP DATABASE "+schema);}}
    @Test void removingAnItemDeletesWholeOrderAndReleasesSeatsCouponMembershipOnlyOnce(){
        bill(100);bill(101);bill(102);db.jdbc().update("UPDATE edu_enrollment SET schedule_id=NULL,bill_type='CART_ORDER' WHERE enrollment_id=100");db.jdbc().update("UPDATE edu_enrollment SET order_enrollment_id=100,bill_type='COURSE_ITEM',billing_status='ORDER_BOUND',schedule_id=CASE enrollment_id WHEN 101 THEN 1 ELSE 2 END WHERE enrollment_id IN (101,102)");
        db.jdbc().update("INSERT INTO edu_attendance(attendance_id,enrollment_id) VALUES(1,101),(2,102)");db.jdbc().update("INSERT INTO edu_attendance_membership(membership_id,enrollment_id) VALUES(1,101)");db.jdbc().update("INSERT INTO edu_user_coupon(user_coupon_id,coupon_status,locked_enrollment_id) VALUES(1,'LOCKED',100)");
        assertEquals(3,service.delete(101,2,false).get("count"));assertEquals(3,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_enrollment WHERE del_flag='2' AND billing_status='CLOSED'",Integer.class));
        assertEquals(9,db.jdbc().queryForObject("SELECT enrolled_count FROM edu_course_schedule WHERE schedule_id=1",Integer.class));assertEquals(9,db.jdbc().queryForObject("SELECT enrolled_count FROM edu_course_schedule WHERE schedule_id=2",Integer.class));
        assertEquals("AVAILABLE",db.one("SELECT coupon_status FROM edu_user_coupon").get("couponStatus"));assertEquals(0,db.jdbc().queryForObject("SELECT end_lesson FROM edu_attendance_membership",Integer.class));
        assertEquals(0,service.delete(100,2,false).get("count"));assertEquals(9,db.jdbc().queryForObject("SELECT enrolled_count FROM edu_course_schedule WHERE schedule_id=1",Integer.class));
    }
    @Test void manualDeletionDoesNotDependOnQuoteAge(){
        for(long id=1;id<=3;id++)bill(id);
        db.jdbc().update("UPDATE edu_enrollment SET price_confirmed_time=? WHERE enrollment_id=1",Timestamp.valueOf(at.toLocalDateTime().minusHours(1)));
        db.jdbc().update("UPDATE edu_enrollment SET price_confirmed_time=? WHERE enrollment_id=2",Timestamp.valueOf(at.toLocalDateTime().minusDays(365)));
        db.jdbc().update("UPDATE edu_enrollment SET billing_status='PENDING_PRICE',price_confirmed_time=NULL WHERE enrollment_id=3");
        assertEquals(3,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_enrollment WHERE del_flag='0' AND billing_status IN ('OPEN','PENDING_PRICE')",Integer.class));
        for(long id=1;id<=3;id++)assertEquals(1,service.delete(id,2,false).get("count"));
        assertEquals(3,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_enrollment WHERE del_flag='2' AND billing_close_reason=?",Integer.class,UnpaidEnrollmentService.MANUAL_REASON));
    }
    @Test void receiptsPaymentsAndAttendanceAlwaysProtectUnpaidOrders(){
        for(long id=1;id<=8;id++)bill(id);
        db.jdbc().update("INSERT INTO edu_tuition_payment VALUES(1,1,'SUCCESS'),(2,2,'PENDING'),(3,3,'UNKNOWN')");db.jdbc().update("INSERT INTO edu_tuition_payment VALUES(4,4,'CLOSED')");db.jdbc().update("INSERT INTO edu_tuition_receipt VALUES(1,4)");
        db.jdbc().update("INSERT INTO edu_attendance(attendance_id,enrollment_id,attendance_status) VALUES(1,5,'1')");db.jdbc().update("INSERT INTO edu_class_sign_in(sign_in_id,enrollment_id,schedule_id,student_id) VALUES(1,6,1,NULL)");
        db.jdbc().update("UPDATE edu_enrollment SET schedule_id=2,student_id=11 WHERE enrollment_id=7");db.jdbc().update("INSERT INTO edu_class_sign_in(sign_in_id,enrollment_id,schedule_id,student_id) VALUES(2,NULL,2,11)");
        // Isolate the eligible student from another student's attendance in this course.
        db.jdbc().update("UPDATE edu_enrollment SET student_id=12 WHERE enrollment_id IN (1,2,3,4,5,6,8)");
        assertEquals(1,service.delete(8,1,true).get("count"));assertEquals("2",db.one("SELECT del_flag FROM edu_enrollment WHERE enrollment_id=8").get("delFlag"));
        for(long id=1;id<=7;id++){final long selected=id;assertThrows(ServiceException.class,()->service.delete(selected,1,true));}
        assertEquals(7,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_enrollment WHERE del_flag='0'",Integer.class));
    }
    @Test void formerAutomaticallyCancelledOrdersStayArchivedAndAreNotCancelledTwice(){
        bill(1);db.jdbc().update("INSERT INTO edu_tuition_payment VALUES(1,1,'FAILED')");
        db.jdbc().update("UPDATE edu_enrollment SET billing_status='CLOSED',enrollment_status='已取消',billing_close_reason=? WHERE enrollment_id=1",UnpaidEnrollmentService.LEGACY_EXPIRED_REASON);
        assertEquals(0,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_enrollment e WHERE "+UnpaidEnrollmentService.visibleSql("e"),Integer.class));
        assertEquals(0,service.delete(1,2,false).get("count"));
        assertEquals(10,db.jdbc().queryForObject("SELECT enrolled_count FROM edu_course_schedule WHERE schedule_id=1",Integer.class));
        assertEquals("CLOSED",db.one("SELECT billing_status FROM edu_enrollment WHERE enrollment_id=1").get("billingStatus"));
        assertEquals(1,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_tuition_payment",Integer.class));
    }
    @Test void ownershipAndStaffRolesAreCheckedBeforeIdempotentReturns(){bill(1);assertThrows(ServiceException.class,()->service.delete(1,3,false));assertThrows(ServiceException.class,()->service.delete(1,2,true));assertEquals(1,service.delete(1,4,true).get("count"));assertThrows(ServiceException.class,()->service.delete(1,3,false));}
    @Test void failedPaymentHistoryIsRetainedAndArchivedWithoutViolatingFinancialTriggers(){bill(1);db.jdbc().update("INSERT INTO edu_tuition_payment VALUES(1,1,'FAILED')");assertEquals(1,service.delete(1,1,true).get("count"));var row=db.one("SELECT * FROM edu_enrollment WHERE enrollment_id=1");assertEquals("0",row.get("delFlag"));assertEquals("CLOSED",row.get("billingStatus"));assertEquals(0,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_enrollment e WHERE "+UnpaidEnrollmentService.visibleSql("e"),Integer.class));assertEquals(1,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_tuition_payment",Integer.class));assertEquals(0,service.delete(1,1,true).get("count"));assertEquals(9,db.jdbc().queryForObject("SELECT enrolled_count FROM edu_course_schedule WHERE schedule_id=1",Integer.class));}
    @Test void archiveIncludesDistinctChildrenAndOfflineStudentsButNotEmptyUnlinkedStubs()throws Exception{
        db.jdbc().update("INSERT INTO edu_student(student_id,parent_id,student_name) VALUES(1,2,'左家诚'),(2,2,'左家成'),(3,NULL,'左家诚'),(4,NULL,'线下学生')");db.jdbc().update("INSERT INTO edu_attendance_membership(membership_id,student_id) VALUES(1,4)");
        var controller=new com.ruoyi.system.controller.MiniAppAdminEnrollmentController();var field=controller.getClass().getDeclaredField("db");field.setAccessible(true);field.set(controller,db);
        var rows=(List<Map<String,Object>>)controller.studentProfiles().get("data");assertEquals(3,rows.size());assertTrue(rows.stream().noneMatch(r->"3".equals(r.get("studentId"))));assertTrue(rows.stream().anyMatch(r->"4".equals(r.get("studentId"))));
    }
    @Test void concurrentDeletionAndCollectionCannotDoubleReleaseOrErasePendingMoney()throws Exception{
        bill(1);var pool=Executors.newFixedThreadPool(2);try{var a=pool.submit(()->service.delete(1,1,true));var b=pool.submit(()->service.delete(1,1,true));assertEquals(1,((Number)a.get(10,TimeUnit.SECONDS).get("count")).intValue()+((Number)b.get(10,TimeUnit.SECONDS).get("count")).intValue());assertEquals(9,db.jdbc().queryForObject("SELECT enrolled_count FROM edu_course_schedule WHERE schedule_id=1",Integer.class));
            bill(2);var locked=new CountDownLatch(1);var release=new CountDownLatch(1);
            var collector=pool.submit(()->db.transactions().execute(tx->{db.one("SELECT * FROM edu_enrollment WHERE enrollment_id=2 FOR UPDATE");locked.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){throw new RuntimeException(e);}db.jdbc().update("INSERT INTO edu_tuition_payment VALUES(2,2,'PENDING')");return null;}));
            assertTrue(locked.await(5,TimeUnit.SECONDS));var deletion=pool.submit(()->service.delete(2,1,true));release.countDown();collector.get(10,TimeUnit.SECONDS);assertThrows(ExecutionException.class,()->deletion.get(10,TimeUnit.SECONDS));assertEquals("0",db.one("SELECT del_flag FROM edu_enrollment WHERE enrollment_id=2").get("delFlag"));
        }finally{pool.shutdownNow();}
    }
    @Test void attendanceCommittedWhileDeletionWaitsForTheCourseIsNeverMissedByAnOldSnapshot()throws Exception{
        bill(1);var courseLocked=new CountDownLatch(1);var snapshotRead=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        var observing=new ShopRepository(db.jdbc().getDataSource()){
            @Override public List<Map<String,Object>> rows(String sql,Object...args){var rows=super.rows(sql,args);if(sql.equals("SELECT * FROM edu_enrollment WHERE enrollment_id=?"))snapshotRead.countDown();return rows;}
        };
        try{
            var teacher=pool.submit(()->db.transactions().execute(tx->{db.one("SELECT * FROM edu_course_schedule WHERE schedule_id=1 FOR UPDATE");courseLocked.countDown();try{assertTrue(snapshotRead.await(5,TimeUnit.SECONDS));}catch(InterruptedException e){throw new RuntimeException(e);}db.jdbc().update("INSERT INTO edu_class_sign_in(sign_in_id,enrollment_id,schedule_id,student_id) VALUES(1,1,1,10)");return null;}));
            assertTrue(courseLocked.await(5,TimeUnit.SECONDS));var deletion=pool.submit(()->new UnpaidEnrollmentService(observing).delete(1,1,true));teacher.get(10,TimeUnit.SECONDS);assertThrows(ExecutionException.class,()->deletion.get(10,TimeUnit.SECONDS));assertEquals("0",db.one("SELECT del_flag FROM edu_enrollment WHERE enrollment_id=1").get("delFlag"));assertEquals(10,db.jdbc().queryForObject("SELECT enrolled_count FROM edu_course_schedule WHERE schedule_id=1",Integer.class));
        }finally{pool.shutdownNow();}
    }
}
