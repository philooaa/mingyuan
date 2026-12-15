package com.ruoyi.system.finance;

import static org.junit.jupiter.api.Assertions.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.shop.ShopRepository;
import java.sql.DriverManager;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@EnabledIfEnvironmentVariable(named="FINANCE_BADGE_MYSQL_PORT",matches="\\d+")
class FinancePendingMysqlTest {
    @Test void workspaceCountsTrackActualWorkflowAndExcludeDuplicatesAndClosedRecords()throws Exception {
        String port=System.getenv("FINANCE_BADGE_MYSQL_PORT");
        String url="jdbc:mysql://127.0.0.1:"+port+"/",schema="codex_finance_badge_"+UUID.randomUUID().toString().replace("-","");
        String password=System.getenv().getOrDefault("FINANCE_BADGE_MYSQL_PASSWORD","");
        try(var c=DriverManager.getConnection(url,"root",password)) {
            c.createStatement().execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");
            try {
                var db=new ShopRepository(new DriverManagerDataSource(url+schema+"?serverTimezone=Asia/Shanghai","root",password));var j=db.jdbc();
                j.execute("CREATE TABLE sys_user(user_id BIGINT PRIMARY KEY,status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");
                j.execute("CREATE TABLE sys_role(role_id BIGINT PRIMARY KEY,role_key VARCHAR(30),status CHAR(1) DEFAULT '0',del_flag CHAR(1) DEFAULT '0')");
                j.execute("CREATE TABLE sys_user_role(user_id BIGINT,role_id BIGINT)");
                j.execute("INSERT INTO sys_user(user_id) VALUES(1),(5),(9),(80)");j.execute("INSERT INTO sys_role(role_id,role_key) VALUES(1,'admin'),(2,'education'),(3,'business_admin'),(4,'teacher')");j.execute("INSERT INTO sys_user_role VALUES(1,1),(5,2),(9,4),(80,3)");
                j.execute("CREATE TABLE edu_enrollment(enrollment_id BIGINT PRIMARY KEY,bill_type VARCHAR(30) DEFAULT 'COURSE',del_flag CHAR(1) DEFAULT '0',enrollment_status VARCHAR(20) DEFAULT '1',billing_status VARCHAR(30),billing_close_reason VARCHAR(255),finance_mode VARCHAR(10) DEFAULT 'REAL',pay_status VARCHAR(20) DEFAULT '未支付')");
                j.execute("INSERT INTO edu_enrollment(enrollment_id,billing_status) VALUES(1,'PENDING_PRICE'),(2,'OPEN'),(3,'OPEN'),(4,'OPEN'),(5,'CLOSED'),(6,'OPEN'),(7,'OPEN'),(8,'PENDING_PRICE'),(9,'PENDING_PRICE'),(10,'HISTORY_PENDING'),(11,'OPEN'),(12,'PENDING_PRICE'),(13,'OPEN')");
                j.execute("UPDATE edu_enrollment SET enrollment_status='已取消' WHERE enrollment_id=6");j.execute("UPDATE edu_enrollment SET del_flag='2' WHERE enrollment_id=7");j.execute("UPDATE edu_enrollment SET bill_type='COURSE_ITEM' WHERE enrollment_id=8");j.execute("UPDATE edu_enrollment SET finance_mode='MOCK' WHERE enrollment_id=9");j.execute("UPDATE edu_enrollment SET pay_status='已支付' WHERE enrollment_id=11");
                j.execute("CREATE TABLE edu_tuition_payment(payment_id BIGINT PRIMARY KEY,enrollment_id BIGINT,payment_status VARCHAR(20))");
                j.execute("INSERT INTO edu_tuition_payment VALUES(1,3,'PENDING'),(2,3,'PENDING'),(3,4,'SUCCESS'),(4,5,'PENDING'),(5,6,'PENDING'),(6,7,'UNKNOWN'),(7,12,'PENDING'),(8,13,'UNKNOWN')");
                j.execute("CREATE TABLE edu_course_refund(course_refund_id BIGINT PRIMARY KEY,parent_id BIGINT,refund_status VARCHAR(30))");
                j.execute("INSERT INTO edu_course_refund VALUES(1,5,'WAIT_ADMIN'),(2,5,'WAIT_ADMIN'),(3,5,'WAIT_ARCHIVE'),(4,5,'SUCCESS'),(5,5,'REJECTED'),(6,99,'WAIT_ADMIN')");
                var service=new FinancePendingService(db,new StandardEnvironment());
                var edu=service.counts(5,"education",p->true);assertEquals(1L,edu.get("price"));assertEquals(1L,edu.get("collect"));assertEquals(2L,edu.get("tuition"));assertEquals(1L,edu.get("refund"));assertEquals(3L,edu.get("total"));
                var admin=service.counts(80,"admin",p->true);assertEquals(2L,admin.get("confirm"));assertEquals(2L,admin.get("refund"));assertEquals(4L,admin.get("total"));
                assertEquals(5L,service.counts(1,"admin",p->true).get("total"));
                assertEquals(0L,service.counts(5,"education",Set.of("system:tuition:list","system:tuitionRefund:list")::contains).get("total"));
                assertEquals(1L,service.counts(5,"education",Set.of("system:tuition:list","system:tuition:price")::contains).get("total"));
                assertThrows(ServiceException.class,()->service.counts(5,"admin",p->true));assertThrows(ServiceException.class,()->service.counts(9,"education",p->true));
                j.update("UPDATE edu_tuition_payment SET payment_status='SUCCESS' WHERE enrollment_id=3");j.update("UPDATE edu_course_refund SET refund_status='SUCCESS' WHERE refund_status='WAIT_ADMIN'");
                assertEquals(1L,service.counts(80,"admin",p->true).get("total"));
                j.update("UPDATE edu_enrollment SET billing_status='OPEN' WHERE enrollment_id=1");var priced=service.counts(5,"education",p->true);assertEquals(0L,priced.get("price"));assertEquals(2L,priced.get("collect"));
                j.update("UPDATE edu_course_refund SET refund_status='SUCCESS' WHERE refund_status='WAIT_ARCHIVE'");assertEquals(0L,service.counts(5,"education",Set.of("system:tuitionRefund:list","system:tuitionRefund:archive")::contains).get("total"));
            } finally {c.createStatement().execute("DROP DATABASE "+schema);}
        }
    }
}
