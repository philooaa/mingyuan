package com.ruoyi.system.service;

import java.lang.reflect.*;
import java.sql.DriverManager;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.*;
import com.ruoyi.system.mapper.*;
import com.ruoyi.system.service.impl.EduEnrollmentServiceImpl;
import com.ruoyi.system.shop.ShopRepository;
import static org.junit.jupiter.api.Assertions.*;

/** All writes stay in a disposable schema; duplicate names never establish identity. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StudentNameSyncMysqlTest {
    final String schema="codex_student_name_test_"+UUID.randomUUID().toString().replace("-","");
    final String password=System.getenv().getOrDefault("MYSQL_PWD","");
    ShopRepository db; LessonCreditService credits; EduEnrollmentServiceImpl enrollments;

    @BeforeAll void setup() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("student.name.mysql"));
        try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/","root",password)) {
            c.createStatement().execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");
        }
        db=new ShopRepository(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai","root",password));
        for(String sql:List.of(
                "CREATE TABLE sys_user(user_id BIGINT PRIMARY KEY,status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')",
                "CREATE TABLE sys_role(role_id BIGINT PRIMARY KEY,role_key VARCHAR(30),status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')",
                "CREATE TABLE sys_user_role(user_id BIGINT,role_id BIGINT)",
                "CREATE TABLE edu_enrollment_transfer(transfer_id BIGINT PRIMARY KEY,enrollment_id BIGINT,from_schedule_id BIGINT,to_schedule_id BIGINT,operator_id BIGINT,connection_id BIGINT,create_time DATETIME,applied_at DATETIME)",
                "CREATE TABLE edu_tuition_payment(payment_id BIGINT PRIMARY KEY,enrollment_id BIGINT,payment_status VARCHAR(20))",
                "CREATE TABLE sys_dict_data(dict_code BIGINT PRIMARY KEY,dict_type VARCHAR(40),dict_label VARCHAR(40),dict_value VARCHAR(40),dict_sort INT,status CHAR(1))",
                "CREATE TABLE edu_course_schedule(schedule_id BIGINT PRIMARY KEY)",
                "CREATE TABLE edu_student(student_id BIGINT PRIMARY KEY,parent_id BIGINT,student_name VARCHAR(30),student_phone VARCHAR(11),grade_code VARCHAR(20),del_flag CHAR(1) DEFAULT '0',update_by VARCHAR(64),update_time DATETIME)",
                "CREATE TABLE edu_student_lesson_account(account_id BIGINT PRIMARY KEY,parent_id BIGINT,student_id BIGINT,student_name VARCHAR(30),grade_name VARCHAR(30),contact_phone VARCHAR(11),request_key VARCHAR(80),remaining_credits DECIMAL(10,2))",
                "CREATE TABLE edu_enrollment(enrollment_id BIGINT PRIMARY KEY,enrollment_code VARCHAR(32),schedule_id BIGINT,parent_id BIGINT,student_id BIGINT,lesson_account_id BIGINT,student_name VARCHAR(30),student_phone VARCHAR(11),contact_phone VARCHAR(11),remark VARCHAR(255),enrollment_status VARCHAR(20) DEFAULT '报名成功',pay_status VARCHAR(20) DEFAULT '已支付',del_flag CHAR(1) DEFAULT '0',original_amount DECIMAL(10,2) DEFAULT 880,financial_version BIGINT DEFAULT 7,update_by VARCHAR(64),update_time DATETIME,CONSTRAINT name_rollback_check CHECK(student_name<>'回滚测试'))")) db.jdbc().execute(sql);
        db.jdbc().execute("ALTER TABLE edu_enrollment ADD class_date DATE,ADD finance_mode CHAR(1) DEFAULT 'R',ADD discount_amount DECIMAL(10,2) DEFAULT 0,ADD payable_amount DECIMAL(10,2) DEFAULT 880,ADD user_coupon_id BIGINT,ADD fee_title_snapshot VARCHAR(200),ADD campus_name_snapshot VARCHAR(100),ADD history_verification_snapshot VARCHAR(100)");
        String migration=migration();
        db.jdbc().execute(migration.substring(migration.indexOf("CREATE TRIGGER"),migration.indexOf("END$$")+3));
        credits=new LessonCreditService();inject(credits,"db",db);
        enrollments=new EduEnrollmentServiceImpl();inject(enrollments,"db",db);
        inject(enrollments,"scheduleMapper",proxy(EduCourseScheduleMapper.class,(method,args)->{
            if(!method.equals("lockSchedule"))throw new AssertionError(method);
            db.one("SELECT schedule_id FROM edu_course_schedule WHERE schedule_id=? FOR UPDATE",args[0]);
            var result=new EduCourseSchedule();result.setScheduleId((Long)args[0]);return result;
        }));
        inject(enrollments,"eduEnrollmentMapper",proxy(EduEnrollmentMapper.class,(method,args)->{
            if(method.equals("selectEduEnrollmentByEnrollmentId"))return current((Long)args[0]);
            if(!method.equals("updateEduEnrollment"))throw new AssertionError(method);
            var patch=(EduEnrollment)args[0];var values=new LinkedHashMap<String,Object>();
            if(patch.getStudentName()!=null)values.put("student_name",patch.getStudentName());
            if(patch.getContactPhone()!=null)values.put("contact_phone",patch.getContactPhone());
            if(patch.getRemark()!=null)values.put("remark",patch.getRemark());
            values.put("update_by",patch.getUpdateBy());values.put("update_time",patch.getUpdateTime());
            db.update("edu_enrollment","enrollment_id",patch.getEnrollmentId(),values);return 1;
        }));
    }
    @BeforeEach void reset() {
        for(String table:List.of("edu_tuition_payment","edu_enrollment_transfer","sys_user_role","sys_role","edu_enrollment","edu_student_lesson_account","edu_student","sys_user","sys_dict_data","edu_course_schedule"))db.jdbc().update("DELETE FROM "+table);
        db.jdbc().execute("INSERT INTO sys_user(user_id) VALUES(1),(2),(3)");
        db.jdbc().execute("INSERT INTO sys_role(role_id,role_key) VALUES(1,'admin')");
        db.jdbc().execute("INSERT INTO sys_user_role VALUES(1,1)");
        db.jdbc().execute("INSERT INTO sys_dict_data VALUES(1,'edu_grade','五年级','5',1,'0')");
        db.jdbc().execute("INSERT INTO edu_course_schedule VALUES(9)");
        db.jdbc().execute("INSERT INTO edu_student(student_id,parent_id,student_name) VALUES(1,2,'同名孩子'),(2,2,'同名孩子'),(3,3,'同名孩子')");
        db.jdbc().execute("INSERT INTO edu_student_lesson_account VALUES(101,2,1,'创建时的原名','五年级','12345678901','immutable-1',9),(102,2,2,'同名孩子','五年级','','immutable-2',8),(103,3,3,'同名孩子','五年级','','immutable-3',7)");
        db.jdbc().execute("INSERT INTO edu_enrollment(enrollment_id,enrollment_code,schedule_id,parent_id,student_id,lesson_account_id,student_name,del_flag) VALUES(11,'E11',9,2,1,101,'同名孩子','0'),(12,'E12',9,2,NULL,101,'同名孩子','0'),(13,'E13',9,2,1,NULL,'同名孩子','0'),(14,'E14',9,2,1,101,'同名孩子','2'),(21,'E21',9,2,2,102,'同名孩子','0'),(31,'E31',9,3,3,103,'同名孩子','0'),(41,'E41',9,2,NULL,NULL,'同名孩子','0'),(51,'E51',9,2,2,101,'同名孩子','0')");
        db.jdbc().execute("INSERT INTO edu_tuition_payment VALUES(1,11,'SUCCESS'),(2,12,'SUCCESS'),(3,13,'SUCCESS'),(4,14,'SUCCESS')");
        actor(1,"admin");
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    @AfterAll void cleanup() throws Exception {
        if(db==null)return;
        if(!schema.matches("codex_student_name_test_[a-f0-9]{32}"))throw new IllegalStateException("Unsafe test schema");
        try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/","root",password)){c.createStatement().execute("DROP DATABASE "+schema);}
    }
    static void inject(Object target,String field,Object value) throws Exception {var f=target.getClass().getDeclaredField(field);f.setAccessible(true);f.set(target,value);}
    interface Call {Object run(String method,Object[] args);}
    @SuppressWarnings("unchecked") static <T>T proxy(Class<T> type,Call call){return (T)Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},(p,m,a)->call.run(m.getName(),a));}
    static void actor(long id,String role){var user=new SysUser(id);user.setUserName("actor-"+id);var r=new SysRole();r.setRoleKey(role);user.setRoles(List.of(r));var login=new LoginUser(id,null,user,Set.of("*:*:*"));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(login,null,List.of()));}
    <T>T tx(Supplier<T> work){return db.transactions().execute(status->work.get());}
    Long id(Object value){return value==null?null:Long.valueOf(value.toString());}
    EduEnrollment current(long enrollment){var row=db.one("SELECT * FROM edu_enrollment WHERE enrollment_id=?",enrollment);var e=new EduEnrollment();e.setEnrollmentId(enrollment);e.setEnrollmentCode((String)row.get("enrollmentCode"));e.setScheduleId(id(row.get("scheduleId")));e.setParentId(id(row.get("parentId")));e.setStudentId(id(row.get("studentId")));e.setLessonAccountId(id(row.get("lessonAccountId")));e.setStudentName((String)row.get("studentName"));e.setPayStatus((String)row.get("payStatus"));e.setEnrollmentStatus((String)row.get("enrollmentStatus"));e.setDelFlag((String)row.get("delFlag"));return e;}
    EduEnrollment patch(long enrollment,String name){var e=new EduEnrollment();e.setEnrollmentId(enrollment);e.setStudentName(name);return e;}
    LessonCreditService.AccountDraft profile(String name){var body=new LessonCreditService.AccountDraft();body.studentName=name;body.gradeName="五年级";body.contactPhone="13800000000";return body;}
    static String migration() throws Exception {
        var root=java.nio.file.Path.of("").toAbsolutePath();
        while(root!=null&&!java.nio.file.Files.exists(root.resolve("database/migrations/20261208_student_enrollment_name_sync.sql")))root=root.getParent();
        assertNotNull(root);
        return java.nio.file.Files.readString(root.resolve("database/migrations/20261208_student_enrollment_name_sync.sql"));
    }
    void names(String expected){for(long id:new long[]{11,12,13,14})assertEquals(expected,db.one("SELECT student_name FROM edu_enrollment WHERE enrollment_id=?",id).get("studentName"));assertEquals(expected,db.one("SELECT student_name FROM edu_student WHERE student_id=1").get("studentName"));for(long id:new long[]{21,31,41,51})assertEquals("同名孩子",db.one("SELECT student_name FROM edu_enrollment WHERE enrollment_id=?",id).get("studentName"));}

    @Test void parentRenameUpdatesAllLinkedHistoryWithoutMergingSiblingsOrChangingAccountSnapshot(){
        var account=db.one("SELECT * FROM edu_student_lesson_account WHERE account_id=101");var before=db.rows("SELECT * FROM edu_enrollment ORDER BY enrollment_id");
        actor(2,"parent");tx(()->{credits.editChild(101L,profile("  新姓名  "),false);return null;});names("新姓名");assertEquals(account,db.one("SELECT * FROM edu_student_lesson_account WHERE account_id=101"));
        var after=db.rows("SELECT * FROM edu_enrollment ORDER BY enrollment_id");for(int i=0;i<before.size();i++)for(String key:before.get(i).keySet())if(!List.of("studentName","updateBy","updateTime").contains(key))assertEquals(before.get(i).get(key),after.get(i).get(key),key);
    }
    @Test void editingEnrollmentRenamesChildAndAllItsRegistrations(){var e=patch(11,"  报名修改  ");e.setContactPhone("13900000000");assertEquals(1,tx(()->enrollments.updateEduEnrollment(e)));names("报名修改");assertEquals("13900000000",db.one("SELECT contact_phone FROM edu_enrollment WHERE enrollment_id=11").get("contactPhone"));assertNull(db.one("SELECT contact_phone FROM edu_enrollment WHERE enrollment_id=12").get("contactPhone"));}
    @Test void historicalEnrollmentCanResolveChildUsingAccountId(){tx(()->enrollments.updateEduEnrollment(patch(12,"账户关联改名")));names("账户关联改名");}
    @Test void enrollmentWithStudentIdOnlyAlsoRenamesTheRightChild(){tx(()->enrollments.updateEduEnrollment(patch(13,"学生ID改名")));names("学生ID改名");}
    @Test void unlinkedLegacyNameOnlyChangesThatRecord(){tx(()->enrollments.updateEduEnrollment(patch(41,"历史更正")));assertEquals("同名孩子",db.one("SELECT student_name FROM edu_student WHERE student_id=1").get("studentName"));assertEquals(1L,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_enrollment WHERE student_name='历史更正'",Long.class));assertEquals("历史更正",db.one("SELECT student_name FROM edu_enrollment WHERE enrollment_id=41").get("studentName"));}
    @Test void parentCannotRenameAnotherParentsChild(){actor(3,"parent");assertThrows(ServiceException.class,()->tx(()->{credits.editChild(101L,profile("非法改名"),false);return null;}));names("同名孩子");}
    @Test void inconsistentStudentAndAccountIdentityIsRejected(){assertThrows(ServiceException.class,()->tx(()->enrollments.updateEduEnrollment(patch(51,"错误归属"))));names("同名孩子");}
    @Test void failedHistoryUpdateRollsBackChildProfileAndEveryEnrollment(){var before=db.one("SELECT * FROM edu_student WHERE student_id=1");actor(2,"parent");assertThrows(RuntimeException.class,()->tx(()->{credits.editChild(101L,profile("回滚测试"),false);return null;}));names("同名孩子");assertEquals(before,db.one("SELECT * FROM edu_student WHERE student_id=1"));}
    @Test void invalidNameAndFinancialTamperingDoNotChangeAnyName(){for(String name:List.of(" ","名".repeat(31)))assertThrows(ServiceException.class,()->tx(()->enrollments.updateEduEnrollment(patch(11,name))));var e=patch(11,"不能更改收款");e.setPayStatus("未支付");assertThrows(ServiceException.class,()->tx(()->enrollments.updateEduEnrollment(e)));names("同名孩子");}
    @Test void staleEditorCannotOverwriteANewerName(){actor(2,"parent");tx(()->{credits.editChild(101L,profile("家长最新姓名"),false);return null;});actor(1,"admin");var e=patch(11,"旧窗口更名");e.getParams().put("originalStudentName","同名孩子");assertThrows(ServiceException.class,()->tx(()->enrollments.updateEduEnrollment(e)));names("家长最新姓名");}
    @Test void existingNameBackfillUsesStableIdentityAndCanBeRepeated() throws Exception {
        db.jdbc().update("UPDATE edu_student SET student_name='资料现名' WHERE student_id=1");
        String backfill=migration().substring(migration().indexOf("START TRANSACTION;"));
        String sql=Arrays.stream(backfill.split(";")).map(String::trim).filter(part->part.startsWith("UPDATE")).findFirst().orElseThrow();
        assertEquals(4,tx(()->db.jdbc().update(sql)));names("资料现名");
        assertEquals(0,tx(()->db.jdbc().update(sql)));names("资料现名");
    }
    @Test void databaseGuardRejectsUnverifiedRenameFinancialChangesAndUnauditedTransfer() {
        for(String change:List.of("student_name='任意新名'","parent_id=3","finance_mode='S'","del_flag='2'","enrollment_code='OTHER'","original_amount=1","discount_amount=1","payable_amount=1","schedule_id=10","student_id=2,student_name='其他孩子'")) {
            assertThrows(RuntimeException.class,()->tx(()->db.jdbc().update("UPDATE edu_enrollment SET "+change+" WHERE enrollment_id=11")),change);
        }
        names("同名孩子");
    }
    @Test void unlinkedPaidHistoryCannotBeRenamedWithoutVerifyingChildIdentity() {
        db.jdbc().update("INSERT INTO edu_tuition_payment VALUES(5,41,'SUCCESS')");
        assertThrows(ServiceException.class,()->tx(()->enrollments.updateEduEnrollment(patch(41,"历史更正"))));names("同名孩子");
    }
    @Test void auditedCourseTransferStillWorksAndIsSingleUse() {
        tx(()->{
            db.jdbc().update("INSERT INTO edu_enrollment_transfer(transfer_id,enrollment_id,from_schedule_id,to_schedule_id,operator_id,connection_id,create_time) VALUES(1,11,9,10,1,CONNECTION_ID(),NOW())");
            assertEquals(1,db.jdbc().update("UPDATE edu_enrollment SET schedule_id=10 WHERE enrollment_id=11"));
            assertNotNull(db.one("SELECT applied_at FROM edu_enrollment_transfer WHERE transfer_id=1").get("appliedAt"));
            return null;
        });
        assertThrows(RuntimeException.class,()->tx(()->db.jdbc().update("UPDATE edu_enrollment SET schedule_id=9 WHERE enrollment_id=11")));
    }
    @Test void concurrentParentAndEnrollmentRenameRemainConsistent() throws Exception {
        var pool=Executors.newFixedThreadPool(2);var barrier=new CyclicBarrier(2);
        try{var parent=pool.submit(()->{actor(2,"parent");barrier.await();try{return tx(()->{credits.editChild(101L,profile("家长更正"),false);return true;});}finally{SecurityContextHolder.clearContext();}});var admin=pool.submit(()->{actor(1,"admin");barrier.await();try{return tx(()->enrollments.updateEduEnrollment(patch(11,"教务更正")));}finally{SecurityContextHolder.clearContext();}});assertTrue(parent.get(10,TimeUnit.SECONDS));assertEquals(1,admin.get(10,TimeUnit.SECONDS));String actual=(String)db.one("SELECT student_name FROM edu_student WHERE student_id=1").get("studentName");assertTrue(List.of("家长更正","教务更正").contains(actual));names(actual);}finally{pool.shutdownNow();}
    }
}
