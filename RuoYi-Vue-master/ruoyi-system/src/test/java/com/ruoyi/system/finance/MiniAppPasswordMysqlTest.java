package com.ruoyi.system.finance;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.service.MiniAppPasswordService;
import static org.junit.jupiter.api.Assertions.*;

/** 只使用随机临时库，验证小程序密码不读写网页凭据。 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MiniAppPasswordMysqlTest {
    final TuitionMysqlTest fixture = new TuitionMysqlTest();
    MiniAppPasswordService service;
    String webHash;
    @BeforeAll void setup() throws Exception {
        fixture.setup();
        fixture.db.jdbc().execute("ALTER TABLE sys_user ADD password VARCHAR(100)");
        for (String role : List.of("teacher", "education", "business_admin"))
            fixture.db.jdbc().update("INSERT INTO sys_role(role_name,role_key,role_sort,status,del_flag) SELECT ?,?,10,'0','0' WHERE NOT EXISTS(SELECT 1 FROM sys_role WHERE role_key=?)",role,role,role);
        fixture.db.jdbc().update("INSERT INTO sys_user(user_id,user_name,nick_name,status,del_flag,phonenumber) VALUES(11,'teacher','教师','0','0','13900000011'),(12,'education-new','教务','0','0','13900000012'),(13,'business','业务管理员','0','0','13900000013'),(14,'disabled','停用家长','1','0','13900000014')");
        for (var entry : Map.of(11,"teacher",12,"education",13,"business_admin",14,"parent").entrySet())
            fixture.db.jdbc().update("INSERT INTO sys_user_role SELECT ?,role_id FROM sys_role WHERE role_key=?",entry.getKey(),entry.getValue());
        fixture.db.jdbc().update("UPDATE sys_user SET phonenumber=CONCAT('1390000000',user_id) WHERE user_id<10");
        webHash = SecurityUtils.encryptPassword("55555555");fixture.db.jdbc().update("UPDATE sys_user SET password=?", webHash);
        fixture.runMigration("20261130_miniapp_password.sql");fixture.runMigration("20261130_miniapp_password.sql");
        service = new MiniAppPasswordService(fixture.db);
    }
    @BeforeEach void reset() { fixture.db.jdbc().update("DELETE FROM edu_miniapp_password");actor(2L); }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    @AfterAll void cleanup() throws Exception { fixture.cleanup(); }
    void actor(long id) {
        var user = new SysUser();user.setUserId(id);user.setUserName("test");
        var login = new LoginUser();login.setUserId(id);login.setUser(user);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(login, null, List.of()));
    }
    <T> T tx(Supplier<T> call) { return fixture.db.transactions().execute(status -> call.get()); }
    Map<String,Object> credential(long id) { return fixture.db.one("SELECT * FROM edu_miniapp_password WHERE user_id=?", id); }
    @Test void existingAccountsHaveIndependentInitialPassword() {
        assertTrue(service.matches(2L, "12341234"));assertFalse(service.matches(2L, "55555555"));
        assertTrue((Boolean) service.status().get("needsPasswordChange"));
        assertNotEquals("12341234", credential(2).get("passwordHash"));assertEquals(webHash, fixture.db.one("SELECT password FROM sys_user WHERE user_id=2").get("password"));
        assertFalse(SecurityUtils.matchesPassword("12341234", webHash));
    }
    @Test void newAccountsReceiveTheSameInitialPasswordWithoutChangingWebPassword() {
        fixture.db.jdbc().update("INSERT INTO sys_user(user_id,user_name,nick_name,status,del_flag,phonenumber,password) VALUES(9,'new-parent','新家长','0','0','13900000009',?)", webHash);
        fixture.db.jdbc().update("INSERT INTO sys_user_role VALUES(9,2)");
        try { actor(9);assertTrue((Boolean) service.status().get("needsPasswordChange"));assertTrue(service.matches(9L, "12341234")); }
        finally { fixture.db.jdbc().update("DELETE FROM edu_miniapp_password WHERE user_id=9");fixture.db.jdbc().update("DELETE FROM sys_user_role WHERE user_id=9");fixture.db.jdbc().update("DELETE FROM sys_user WHERE user_id=9"); }
    }
    @Test void selfChangePreservesLeadingZerosAndStopsFutureReminders() {
        tx(() -> { service.change("12341234", "000012");return null; });
        assertTrue(service.matches(2L, "000012"));assertFalse(service.matches(2L, "12341234"));
        assertEquals(false, service.status().get("needsPasswordChange"));assertEquals(false, service.status().get("needsPasswordChange"));
        assertEquals(webHash, fixture.db.one("SELECT password FROM sys_user WHERE user_id=2").get("password"));
    }
    @Test void wrongOldPasswordOrInvalidNewPasswordCannotChangeCredentials() {
        service.initialize(2L);var before = credential(2);
        assertThrows(ServiceException.class, () -> tx(() -> { service.change("888888", "654321");return null; }));
        for (String invalid : List.of("12345", "abcdef", "１２３４５６", "123 456", "1".repeat(73), "12341234"))
            assertThrows(ServiceException.class, () -> tx(() -> { service.change("12341234", invalid);return null; }));
        assertEquals(before, credential(2));
    }
    @Test void parentsAndTeachersCannotManageOtherUsers() {
        for (long actor : new long[]{2,11}) { actor(actor);assertThrows(ServiceException.class, () -> service.users("",1,20));
            assertThrows(ServiceException.class, () -> tx(() -> { service.reset(3L,"654321");return null; })); }
        assertEquals(0L, fixture.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_miniapp_password", Long.class));
    }
    @Test void educationAndBusinessAdminsCanResetOnlyMiniappCredentialsAndKeepReminders() {
        for (long actor : new long[]{12,13}) { actor(actor);
            tx(() -> { service.reset(2L, "654321");return null; });assertTrue(service.matches(2L,"654321"));
            assertEquals(webHash, fixture.db.one("SELECT password FROM sys_user WHERE user_id=2").get("password"));
        }
        actor(2);assertEquals(true,service.status().get("needsPasswordChange"));
        tx(() -> { service.change("654321","111222");return null; });assertEquals(false,service.status().get("needsPasswordChange"));
    }
    @Test void resetToInitialPasswordRestoresReminderWithoutOverwritingWebHash() {
        tx(() -> { service.change("12341234","654321");return null; });actor(12);
        tx(() -> { service.reset(2L,"12341234");return null; });actor(2);
        assertEquals(true,service.status().get("needsPasswordChange"));assertTrue(service.matches(2L,"12341234"));
        assertEquals(webHash,fixture.db.one("SELECT password FROM sys_user WHERE user_id=2").get("password"));
    }
    @Test void administratorsCanResetAllMiniappRolesIncludingSuperAdmin() {
        for(long administrator:new long[]{1,4,13}) {
            actor(administrator);
            for(long target:new long[]{1,2,4,11,12,13,14}) {
                tx(()->{service.reset(target,"654321");return null;});assertTrue(service.matches(target,"654321"));
                assertEquals(webHash,fixture.db.one("SELECT password FROM sys_user WHERE user_id=?",target).get("password"));
                assertNull(credential(target).get("changedAt"));
            }
            var users=service.users("",1,50);assertEquals(true,users.get("canManageAll"));
            assertTrue(((List<Map<String,Object>>)users.get("rows")).stream().anyMatch(u->"1".equals(u.get("userId"))));
        }
        actor(1);tx(() -> { service.change("654321","111222");return null; });assertFalse((Boolean)service.status().get("needsPasswordChange"));
    }
    @Test void educationCanOnlyResetParentsAndTeachersAndCannotSearchPrivilegedTargets() {
        actor(12);
        for(long target:new long[]{1,4,12,13})assertThrows(ServiceException.class,()->tx(()->{service.reset(target,"654321");return null;}));
        assertEquals(0L,fixture.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_miniapp_password",Long.class));
        for(long target:new long[]{2,11,14}){tx(()->{service.reset(target,"654321");return null;});assertTrue(service.matches(target,"654321"));}
        var result=service.users("",1,50);assertEquals(false,result.get("canManageAll"));
        var ids=((List<Map<String,Object>>)result.get("rows")).stream().map(u->u.get("userId")).toList();
        assertTrue(ids.containsAll(List.of("2","3","11","14")));assertTrue(Collections.disjoint(ids,List.of("1","4","12","13")));
    }
    @Test void multiRoleTeacherWithEducationOrAdministratorIdentityIsProtectedFromEducationReset() {
        actor(12);
        for(String role:List.of("education","admin","business_admin")) {
            fixture.db.jdbc().update("INSERT INTO sys_user_role SELECT 11,role_id FROM sys_role WHERE role_key=?",role);
            try {
                assertEquals(0L,((Number)service.users("13900000011",1,20).get("total")).longValue());
                assertThrows(ServiceException.class,()->tx(()->{service.reset(11L,"654321");return null;}));
            } finally {fixture.db.jdbc().update("DELETE ur FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=11 AND r.role_key=?",role);}
        }
        assertEquals(0L,fixture.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_miniapp_password",Long.class));
    }
    @Test void teacherCanChangeOnlyOwnPasswordAndCannotUseManagementEvenForSelf() {
        service.initialize(2L);var parentBefore=credential(2);actor(11);
        assertThrows(ServiceException.class,()->tx(()->{service.reset(11L,"654321");return null;}));
        tx(()->{service.change("12341234","000012");return null;});assertTrue(service.matches(11L,"000012"));
        assertEquals(false,service.status().get("needsPasswordChange"));assertEquals(parentBefore,credential(2));
        assertEquals(webHash,fixture.db.one("SELECT password FROM sys_user WHERE user_id=11").get("password"));
    }
    @Test void disabledAccountsRemainDisabledAndCannotChangeOwnPassword() {
        actor(14);assertThrows(ServiceException.class, service::status);
        assertThrows(ServiceException.class, () -> tx(() -> { service.change("12341234","654321");return null; }));
        actor(12);tx(() -> { service.reset(14L,"654321");return null; });
        assertEquals("1",fixture.db.one("SELECT status FROM sys_user WHERE user_id=14").get("status"));
    }
    @Test void migrationIsRepeatableAndNeverResetsAnAlreadyChangedPassword() throws Exception {
        tx(() -> { service.change("12341234","654321");return null; });var before = credential(2);
        fixture.runMigration("20261130_miniapp_password.sql");assertEquals(before,credential(2));
        assertTrue(service.matches(2L,"654321"));assertEquals(webHash,fixture.db.one("SELECT password FROM sys_user WHERE user_id=2").get("password"));
    }
    @Test void staffSearchIsPagedAndDoesNotExposePasswordsOrSuperAdmin() {
        actor(12);var page=service.users("13900000002",1,1);
        assertEquals(1L,((Number)page.get("total")).longValue());var rows=(List<?>)page.get("rows");assertEquals(1,rows.size());
        var row=(Map<?,?>)rows.get(0);assertFalse(row.containsKey("password"));assertFalse(row.containsKey("passwordHash"));
        assertEquals(0L,((Number)service.users("admin",1,20).get("total")).longValue());
    }
    @Test void concurrentInitializationCreatesOnlyOneInitialCredential() throws Exception {
        var pool=Executors.newFixedThreadPool(2);
        try { var a=pool.submit(() -> service.matches(3L,"12341234"));var b=pool.submit(() -> service.matches(3L,"12341234"));
            assertTrue(a.get(10,TimeUnit.SECONDS));assertTrue(b.get(10,TimeUnit.SECONDS));
            assertEquals(1L,fixture.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_miniapp_password WHERE user_id=3",Long.class));
        } finally { pool.shutdownNow(); }
    }
}
