package com.ruoyi.system.service;

import com.ruoyi.system.shop.ShopRepository;
import com.ruoyi.common.exception.ServiceException;
import java.nio.file.*;
import java.sql.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import com.ruoyi.system.mapper.EduFinanceDashboardMapper;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

class StaffSalaryMysqlTest {
    private Connection admin;
    private String schema;
    private ShopRepository db;
    private StaffSalaryService service;
    private String ddl;
    @BeforeEach void setup() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("salary.mysql"));
        String password=System.getenv().getOrDefault("MYSQL_PWD","");
        schema="codex_staff_salary_"+UUID.randomUUID().toString().replace("-","");
        admin=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/?serverTimezone=Asia/Shanghai","root",password);
        admin.createStatement().execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");
        var source=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai","root",password);
        db=new ShopRepository(source);service=new StaffSalaryService(db);
        Path root=Path.of("").toAbsolutePath();while(root!=null&&!Files.exists(root.resolve("database/migrations/20261211_staff_salary.sql")))root=root.getParent();assertNotNull(root);
        ddl=Files.readString(root.resolve("database/migrations/20261211_staff_salary.sql"));migrate();
        db.jdbc().execute("CREATE TABLE sys_user(user_id BIGINT PRIMARY KEY,user_name VARCHAR(64),nick_name VARCHAR(64),phonenumber VARCHAR(16),status CHAR(1),del_flag CHAR(1))");
        db.jdbc().execute("CREATE TABLE sys_role(role_id BIGINT,role_key VARCHAR(30),status CHAR(1),del_flag CHAR(1))");
        db.jdbc().execute("CREATE TABLE sys_user_role(user_id BIGINT,role_id BIGINT)");
        db.jdbc().update("INSERT INTO sys_user VALUES(1,'edu','教务甲','13800000001','0','0'),(2,'teacher','老师','13800000002','0','0'),(3,'dual','兼任教务','13800000003','0','0')");
        db.jdbc().update("INSERT INTO sys_role VALUES(1,'education','0','0'),(2,'teacher','0','0')");
        db.jdbc().update("INSERT INTO sys_user_role VALUES(1,1),(2,2),(3,1),(3,2)");
    }
    @AfterEach void cleanup() throws Exception {if(admin!=null){try{admin.createStatement().execute("DROP DATABASE "+schema);}finally{admin.close();}}}
    private void migrate() {for(String sql:ddl.split(";"))if(!sql.trim().isEmpty())db.jdbc().execute(sql);}
    private Map<String,Object> cfg(long user,String amount,Integer version) {
        return db.transactions().execute(status->service.saveConfig(user,new StaffSalaryService.ConfigEdit(new BigDecimal(amount),version),"test-admin"));
    }
    private Map<String,Object> wage(long user,String month,String commission,Integer version,Integer configVersion) {
        return db.transactions().execute(status->service.saveMonth(user,month,new StaffSalaryService.MonthEdit(new BigDecimal(commission),version,configVersion),"test-admin"));
    }
    private Map<String,Object> row(long user,String month) {return service.salaries(month).stream().filter(r->Long.toString(user).equals(r.get("userId"))).findFirst().orElseThrow();}
    @Test void monthlyAmountUsesBaseSnapshotAndIndependentCommission() {
        assertEquals(2,service.people().size());assertEquals(2,service.salaries("2026-12").size());
        cfg(1,"3000.10",null);
        assertEquals("3000.10",row(1,"2026-12").get("totalAmount"));
        var first=wage(1,"2026-12","123.45",null,1);
        assertEquals("3123.55",first.get("totalAmount"));assertEquals("123.45",first.get("commissionAmount"));
        cfg(1,"4000.20",1);
        assertEquals("3000.10",row(1,"2026-12").get("baseSalary"));
        assertEquals("4000.20",row(1,"2027-01").get("baseSalary"));
        assertEquals("3000.10",wage(1,"2026-12","0",1,1).get("totalAmount"));
        assertEquals("4010.20",wage(1,"2027-01","10",null,2).get("totalAmount"));
        migrate();assertEquals("3000.10",row(1,"2026-12").get("totalAmount"));
    }
    @Test void staleSavesAndInvalidMoneyAreRejectedWithoutChangingRecords() {
        cfg(1,"1000",null);
        assertThrows(ServiceException.class,()->cfg(1,"9",null));
        assertThrows(ServiceException.class,()->wage(1,"2026-12","20",null,0));
        wage(1,"2026-12","10",null,1);
        assertThrows(ServiceException.class,()->wage(1,"2026-12","20",null,1));
        for(String value:List.of("-1","1.001","100000000"))assertThrows(ServiceException.class,()->wage(1,"2026-12",value,1,1));
        assertThrows(ServiceException.class,()->wage(1,"2026-13","1",1,1));
        assertThrows(ServiceException.class,()->wage(1,"2026-12","99999999.99",1,1));
        assertEquals("1010.00",row(1,"2026-12").get("totalAmount"));
        assertEquals(1,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_staff_salary_record",Integer.class));
    }
    @Test void onlyEducationAccountsCanCreateWagesAndSavedHistorySurvivesLeaving() {
        assertThrows(ServiceException.class,()->cfg(2,"1000",null));
        assertThrows(ServiceException.class,()->wage(2,"2026-12","10",null,null));
        cfg(1,"1000",null);wage(1,"2026-12","10",null,1);
        db.jdbc().update("UPDATE sys_user SET status='1' WHERE user_id=1");
        db.jdbc().update("DELETE FROM sys_user_role WHERE user_id=1");
        assertEquals("1010.00",row(1,"2026-12").get("totalAmount"));
        assertTrue(service.salaries("2027-01").stream().noneMatch(r->"1".equals(r.get("userId"))));
        assertEquals("1020.00",wage(1,"2026-12","20",1,1).get("totalAmount"));
        assertThrows(ServiceException.class,()->wage(1,"2027-01","10",null,1));
    }
    @Test void concurrentMonthlySavesDoNotOverwriteEachOther() throws Exception {
        cfg(1,"1000",null);wage(1,"2026-12","10",null,1);
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            List<Future<Boolean>> results=new ArrayList<>();
            for(String amount:List.of("20","30"))results.add(pool.submit(()->{start.await();try{wage(1,"2026-12",amount,1,1);return true;}catch(ServiceException e){return false;}}));
            start.countDown();int successful=0;for(var future:results)if(future.get(10,TimeUnit.SECONDS))successful++;
            assertEquals(1,successful);assertEquals(2,((Number)row(1,"2026-12").get("version")).intValue());
        } finally {pool.shutdownNow();}
    }
    @Test void financialMonthlyCostsIncludeStaffAndTeacherWagesWithoutChangingTeacherRows() throws Exception {
        cfg(1,"3000.10",null);wage(1,"2026-12","123.45",null,1);
        db.jdbc().execute("CREATE TABLE edu_teacher_salary_record(salary_month CHAR(7),total_amount DECIMAL(10,2),del_flag CHAR(1))");
        db.jdbc().update("INSERT INTO edu_teacher_salary_record VALUES('2026-12',300,'0'),('2026-12',900,'2'),('2027-01',700,'0')");
        var config=new Configuration(new Environment("test",new JdbcTransactionFactory(),db.jdbc().getDataSource()));
        try(var in=getClass().getResourceAsStream("/mapper/system/EduFinanceDashboardMapper.xml")) {
            new XMLMapperBuilder(in,config,"mapper/system/EduFinanceDashboardMapper.xml",config.getSqlFragments()).parse();
        }
        try(var session=new SqlSessionFactoryBuilder().build(config).openSession()) {
            var rows=session.getMapper(EduFinanceDashboardMapper.class).selectSalaryMonthly("2026-12","2026-12");
            assertEquals(1,rows.size());assertEquals(0,new BigDecimal("3423.55").compareTo((BigDecimal)rows.get(0).get("salaryAmount")));
        }
        assertEquals(3,db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_teacher_salary_record",Integer.class));
    }
}
