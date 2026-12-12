package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.shop.ShopRepository;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StudentArchiveMysqlTest {
    final String schema="codex_student_archive_"+UUID.randomUUID().toString().replace("-","");
    ShopRepository db;StudentArchiveService service;
    @BeforeAll void setup()throws Exception{
        Assumptions.assumeTrue(Boolean.getBoolean("archive.mysql"));
        try(var c=connection()){c.createStatement().execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");}
        db=new ShopRepository(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai","root",System.getenv().getOrDefault("MYSQL_PWD","")));
        var j=db.jdbc();
        j.execute("CREATE TABLE sys_user(user_id BIGINT PRIMARY KEY,user_name VARCHAR(60),phonenumber VARCHAR(11),status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");
        j.execute("CREATE TABLE sys_role(role_id BIGINT PRIMARY KEY,role_key VARCHAR(30),status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");
        j.execute("CREATE TABLE sys_user_role(user_id BIGINT,role_id BIGINT)");
        j.execute("INSERT INTO sys_user(user_id,user_name,phonenumber) VALUES(1,'admin',''),(2,'education',''),(3,'teacher',''),(4,'parent','13800138000'),(5,'no-phone-parent','')");
        j.execute("INSERT INTO sys_role(role_id,role_key) VALUES(1,'admin'),(2,'education'),(3,'teacher'),(4,'parent')");
        j.execute("INSERT INTO sys_user_role VALUES(1,1),(2,2),(3,3),(4,4),(5,4)");
        j.execute("CREATE TABLE edu_student(student_id BIGINT PRIMARY KEY,parent_id BIGINT,student_name VARCHAR(30),del_flag CHAR(1) DEFAULT '0',update_by VARCHAR(64),update_time DATETIME(3))");
        j.execute("CREATE TABLE edu_enrollment(enrollment_id BIGINT PRIMARY KEY,student_id BIGINT,del_flag CHAR(1) DEFAULT '0')");
        j.execute("CREATE TABLE edu_student_lesson_account(account_id BIGINT PRIMARY KEY,student_id BIGINT,remaining_credits DECIMAL(12,1))");
        j.execute("CREATE TABLE edu_class_sign_in(sign_in_id BIGINT PRIMARY KEY,student_id BIGINT,del_flag CHAR(1) DEFAULT '0')");
        j.execute("CREATE TABLE edu_attendance_membership(membership_id BIGINT PRIMARY KEY,student_id BIGINT,start_lesson INT,end_lesson INT)");
        j.execute("CREATE TABLE edu_attendance_lesson_guest(guest_id BIGINT PRIMARY KEY,student_id BIGINT)");
        j.execute("ALTER TABLE edu_attendance_membership ADD source VARCHAR(20), ADD enrollment_id BIGINT");
        j.execute("ALTER TABLE edu_enrollment ADD schedule_id BIGINT, ADD parent_id BIGINT, ADD lesson_account_id BIGINT, ADD billing_status VARCHAR(30), ADD billing_close_reason VARCHAR(100)");
        j.execute("ALTER TABLE edu_student_lesson_account ADD parent_id BIGINT");
        j.execute("CREATE TABLE edu_course_schedule(schedule_id BIGINT PRIMARY KEY,del_flag CHAR(1))");
        j.execute("INSERT INTO edu_course_schedule VALUES(8,'0'),(9,'2')");
        service=new StudentArchiveService(db);
    }
    Connection connection()throws SQLException{return DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/?serverTimezone=Asia/Shanghai","root",System.getenv().getOrDefault("MYSQL_PWD",""));}
    @BeforeEach void reset(){
        for(String t:List.of("edu_student","edu_enrollment","edu_student_lesson_account","edu_class_sign_in","edu_attendance_membership","edu_attendance_lesson_guest"))db.jdbc().update("DELETE FROM "+t);
        db.jdbc().update("UPDATE sys_user SET phonenumber='' WHERE user_id=5");
        db.jdbc().update("INSERT INTO edu_student(student_id,student_name) VALUES(100,'同名学员'),(101,'同名学员')");
    }
    @AfterAll void cleanup()throws Exception{if(db!=null)try(var c=connection()){c.createStatement().execute("DROP DATABASE "+schema);}}
    boolean eligible(){var v=db.one("SELECT "+StudentArchiveService.deletableSql("st","u")+" allowed FROM edu_student st LEFT JOIN sys_user u ON u.user_id=st.parent_id WHERE st.student_id=100").get("allowed");return Boolean.TRUE.equals(v)||"1".equals(String.valueOf(v));}
    @Test void offlineOnlyHiddenEvenAfterBindingAndSigningButSeparateEnrollmentStillVisible(){
        var j=db.jdbc();
        String profiles="SELECT st.student_id FROM edu_student st WHERE "+StudentArchiveService.visibleProfileSql()+" ORDER BY st.student_id";
        j.update("INSERT INTO edu_attendance_membership VALUES(1,100,1,NULL,'OFFLINE',NULL)");
        j.update("INSERT INTO edu_class_sign_in VALUES(1,100,'0')");
        j.update("UPDATE edu_student SET parent_id=4");
        assertEquals(List.of(101L),j.queryForList(profiles,Long.class));
        j.update("INSERT INTO edu_enrollment(enrollment_id,student_id,schedule_id) VALUES(1,100,9)");
        assertEquals(List.of(101L),j.queryForList(profiles,Long.class));
        j.update("UPDATE edu_enrollment SET schedule_id=8");
        assertEquals(List.of(100L,101L),j.queryForList(profiles,Long.class));
    }
    @Test void invalidOfflineProfileIsSoftDeletedAndSameNameAndHistoricalMembershipRemain(){
        db.jdbc().update("INSERT INTO edu_attendance_membership(membership_id,student_id,start_lesson,end_lesson) VALUES(1,100,12,11)");assertTrue(eligible());
        assertEquals(true,service.delete(100,2).get("deleted"));assertEquals("2",db.one("SELECT del_flag FROM edu_student WHERE student_id=100").get("delFlag"));
        assertEquals("education",db.one("SELECT update_by FROM edu_student WHERE student_id=100").get("updateBy"));assertEquals("0",db.one("SELECT del_flag FROM edu_student WHERE student_id=101").get("delFlag"));
        assertEquals(1,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_attendance_membership",Integer.class));assertEquals(true,service.delete(100,1).get("deleted"));
    }
    @Test void parentPhoneAndStaffAuthorityAreChecked(){
        db.jdbc().update("UPDATE edu_student SET parent_id=4 WHERE student_id=100");assertFalse(eligible());assertThrows(ServiceException.class,()->service.delete(100,1));
        db.jdbc().update("UPDATE edu_student SET parent_id=NULL WHERE student_id=100");
        for(long actor:List.of(3L,4L))assertThrows(ServiceException.class,()->service.delete(100,actor));assertEquals("0",db.one("SELECT del_flag FROM edu_student WHERE student_id=100").get("delFlag"));
        db.jdbc().update("UPDATE edu_student SET parent_id=5 WHERE student_id=100");assertTrue(eligible());assertEquals(true,service.delete(100,1).get("deleted"));
    }
    @Test void anyRegistrationHistoryOrCreditAccountPreventsDeletion(){
        db.jdbc().update("INSERT INTO edu_enrollment(enrollment_id,student_id,del_flag) VALUES(1,100,'2')");assertFalse(eligible());assertThrows(ServiceException.class,()->service.delete(100,1));
        assertEquals(1,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_enrollment",Integer.class));db.jdbc().update("DELETE FROM edu_enrollment");
        db.jdbc().update("INSERT INTO edu_student_lesson_account(account_id,student_id,remaining_credits) VALUES(1,100,0)");assertFalse(eligible());assertThrows(ServiceException.class,()->service.delete(100,1));
        assertEquals(1,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_student_lesson_account",Integer.class));
    }
    @Test void attendanceActiveRosterAndTrialRosterPreventDeletion(){
        db.jdbc().update("INSERT INTO edu_class_sign_in VALUES(1,100,'0')");assertFalse(eligible());assertThrows(ServiceException.class,()->service.delete(100,1));db.jdbc().update("DELETE FROM edu_class_sign_in");
        db.jdbc().update("INSERT INTO edu_attendance_membership(membership_id,student_id,start_lesson,end_lesson) VALUES(1,100,1,NULL)");assertFalse(eligible());assertThrows(ServiceException.class,()->service.delete(100,1));db.jdbc().update("DELETE FROM edu_attendance_membership");
        db.jdbc().update("INSERT INTO edu_attendance_lesson_guest VALUES(1,100)");assertFalse(eligible());assertThrows(ServiceException.class,()->service.delete(100,1));
        assertEquals("0",db.one("SELECT del_flag FROM edu_student WHERE student_id=100").get("delFlag"));
    }
    @Test void newPhoneOrMembershipAfterListingIsRechecked(){
        db.jdbc().update("UPDATE edu_student SET parent_id=5 WHERE student_id=100");assertTrue(eligible());
        db.jdbc().update("UPDATE sys_user SET phonenumber='13900139000' WHERE user_id=5");assertThrows(ServiceException.class,()->service.delete(100,1));
        db.jdbc().update("UPDATE sys_user SET phonenumber='' WHERE user_id=5");assertTrue(eligible());
        db.jdbc().update("INSERT INTO edu_attendance_membership(membership_id,student_id,start_lesson,end_lesson) VALUES(1,100,1,5)");assertThrows(ServiceException.class,()->service.delete(100,1));
    }
    @Test void phoneCommittedWhileDeletionWaitsForParentIsNeverMissed()throws Exception{
        db.jdbc().update("UPDATE edu_student SET parent_id=5 WHERE student_id=100");var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            var bind=pool.submit(()->db.transactions().execute(tx->{db.one("SELECT user_id FROM sys_user WHERE user_id=5 FOR UPDATE");locked.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){throw new RuntimeException(e);}db.jdbc().update("UPDATE sys_user SET phonenumber='13900139000' WHERE user_id=5");return null;}));
            assertTrue(locked.await(5,TimeUnit.SECONDS));var deleting=pool.submit(()->service.delete(100,1));release.countDown();bind.get(10,TimeUnit.SECONDS);assertThrows(ExecutionException.class,()->deleting.get(10,TimeUnit.SECONDS));
            assertEquals("0",db.one("SELECT del_flag FROM edu_student WHERE student_id=100").get("delFlag"));
        }finally{release.countDown();pool.shutdownNow();}
    }
}
