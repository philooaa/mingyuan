package com.ruoyi.system.finance;

import static org.junit.jupiter.api.Assertions.*;
import static com.ruoyi.system.finance.FinanceRules.*;
import com.ruoyi.system.service.PaidClassAdmission;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;

/** Isolated financial fixture: course-level withdrawal must never cancel a sibling item. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CourseRefundMysqlTest {
    final TuitionMysqlTest f=new TuitionMysqlTest();
    CourseRefundService service;TuitionService tuition;
    @BeforeAll void setup()throws Exception{
        f.setup();
        for(String column:List.of("student_id","lesson_account_id","order_enrollment_id"))
            if(f.db.jdbc().queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='edu_enrollment' AND column_name=?",Integer.class,column)==0)
                f.db.jdbc().execute("ALTER TABLE edu_enrollment ADD "+column+" BIGINT");
        f.db.jdbc().execute("ALTER TABLE edu_enrollment ADD settlement_method CHAR(1) DEFAULT 'C'");
        // Adopt the production cart billing-state constraint without unrelated credit-package tables.
        String cart=java.nio.file.Files.readString(java.nio.file.Path.of("../../database/migrations/20261029_course_price_and_cart_order.sql"));
        int start=cart.indexOf("ALTER TABLE edu_enrollment ADD CONSTRAINT ck_te_bill CHECK (");
        f.db.jdbc().execute("ALTER TABLE edu_enrollment DROP CHECK ck_te_bill");
        f.db.jdbc().execute(cart.substring(start,cart.indexOf(';',start)));
        f.db.jdbc().execute("CREATE TABLE edu_student(student_id BIGINT PRIMARY KEY,parent_id BIGINT,student_name VARCHAR(64),del_flag CHAR(1) DEFAULT '0')");
        f.db.jdbc().execute("CREATE TABLE edu_student_lesson_account(account_id BIGINT PRIMARY KEY,parent_id BIGINT,student_id BIGINT)");
        f.db.jdbc().execute("INSERT INTO edu_student VALUES(1,2,'孩子A','0'),(2,2,'孩子B','0')");
        f.runMigration("20261106_attendance_lesson_roster.sql","20261209_course_refund_closure.sql","20261209_course_refund_closure.sql");
        tuition=(TuitionService)f.service("TuitionService");service=new CourseRefundService(f.db,tuition,new CouponService(f.db),f.storage);
    }
    @AfterAll void cleanup()throws Exception{f.cleanup();}
    private Map<String,Object> createPaid(){
        long root=f.fresh();tuition.price(root,1,f.priceBody("MOCK"));long payment=f.lid(tuition.createPayment(root,1,true,f.payBody(1,"course-"+root)),"paymentId");tuition.confirmPayment(payment,1,true,Map.of());
        f.db.jdbc().update("UPDATE edu_enrollment SET bill_type='CART_ORDER' WHERE enrollment_id=?",root);
        long first=item(root,1,"800.00"),second=item(root,2,"200.00");return values("root",root,"payment",payment,"first",first,"second",second);
    }
    private long item(long root,int student,String amount){return f.db.insert("edu_enrollment",values("enrollment_code",code("ITEM").substring(0,30),"schedule_id",1,"parent_id",2,"student_id",student,"student_name","孩子"+student+"-"+root,"bill_type","COURSE_ITEM","order_enrollment_id",root,"billing_status","ORDER_BOUND","pay_status","已支付","enrollment_status","报名成功","original_amount",amount,"payable_amount",amount,"finance_mode","MOCK","settlement_method","C"));}
    private Map<String,Object> request(long enrollment,String amount){return values("enrollmentId",enrollment,"amount",amount,"reason","扣除已上课费用，退出这一门课程","idempotencyKey",code("REQ"));}
    @Test @Order(1) void confirmationDoesNotWithdrawAndEvidenceClosesOnlySelectedCourse()throws Exception{
        var data=createPaid();long first=id(data.get("first")),second=id(data.get("second"));
        long membership=f.db.insert("edu_attendance_membership",values("schedule_id",1,"student_id",1,"enrollment_id",first,"start_lesson",1,"source","ENROLLED","payment_status","ENROLLMENT","reason","正式报名","operator_id",1));
        f.db.jdbc().update("INSERT INTO edu_attendance_lesson(schedule_id,lesson_no,original_date,class_date,cancelled,locked,roster_snapshot) VALUES(1,1,'2026-01-01','2026-01-01',0,1,'[{\"studentId\":\"1\"}]')");
        long sign=f.signIn(first,"2026-01-01");var oldSign=f.db.one("SELECT * FROM edu_class_sign_in WHERE sign_in_id=?",sign);
        var body=request(first,"600.00");var applied=service.create(5,body);long refund=id(applied.get("courseRefundId"));
        assertEquals(refund,id(service.create(5,body).get("courseRefundId")));
        assertEquals("WAIT_ADMIN",applied.get("refundStatus"));
        assertThrows(Exception.class,()->service.create(5,request(first,"100.00")));
        assertThrows(Exception.class,()->service.confirm(refund,5,Map.of("version",0,"approved",true)));
        assertThrows(Exception.class,()->service.archive(refund,5,Map.of("version",0,"evidenceKeys",List.of("invalid"))));
        var confirmed=service.confirm(refund,4,Map.of("version",0,"approved",true));assertEquals("WAIT_ARCHIVE",confirmed.get("refundStatus"));
        assertEquals("报名成功",f.db.one("SELECT enrollment_status FROM edu_enrollment WHERE enrollment_id=?",first).get("enrollmentStatus"));
        assertEquals(0L,f.db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_tuition_refund WHERE refund_status='SUCCESS'",Long.class));
        assertThrows(Exception.class,()->service.confirm(refund,4,Map.of("version",0,"approved",true)));
        var financial=f.db.one("SELECT finance_refund_id FROM edu_course_refund_payment WHERE course_refund_id=?",refund);
        assertThrows(Exception.class,()->tuition.markRefunded(id(financial.get("financeRefundId")),1,Map.of("version",0)));
        String proof=service.upload(refund,5,new FinanceFilesTest.FilePart("refund.png",FinanceFilesTest.png())).get("evidenceKey").toString();
        var archiveBody=values("version",1,"evidenceKeys",List.of(proof),"remark","实际退款凭证已核对");
        var archived=service.archive(refund,5,archiveBody);assertEquals("SUCCESS",archived.get("refundStatus"));assertEquals(1,archived.get("evidenceCount"));assertFalse(archived.containsKey("evidenceKeys"));
        assertEquals("已取消",f.db.one("SELECT enrollment_status FROM edu_enrollment WHERE enrollment_id=?",first).get("enrollmentStatus"));
        assertEquals("报名成功",f.db.one("SELECT enrollment_status FROM edu_enrollment WHERE enrollment_id=?",second).get("enrollmentStatus"));
        assertEquals("部分退款",f.db.one("SELECT pay_status FROM edu_enrollment WHERE enrollment_id=?",data.get("root")).get("payStatus"));
        assertEquals(oldSign,f.db.one("SELECT * FROM edu_class_sign_in WHERE sign_in_id=?",sign));
        assertEquals("[{\"studentId\":\"1\"}]",f.db.one("SELECT roster_snapshot FROM edu_attendance_lesson WHERE schedule_id=1 AND lesson_no=1").get("rosterSnapshot"));
        assertEquals(1,((Number)f.db.one("SELECT end_lesson FROM edu_attendance_membership WHERE membership_id=?",membership).get("endLesson")).intValue());
        assertEquals("600.00",f.db.one("SELECT approved_amount FROM edu_tuition_refund WHERE refund_id=?",financial.get("financeRefundId")).get("approvedAmount"));
        assertEquals(1,PaidClassAdmission.registrations(f.db,List.of(values("scheduleId","1","enrollmentId",String.valueOf(first),"studentId","1"),values("scheduleId","1","enrollmentId",String.valueOf(second),"studentId","2"))).size());
        assertEquals("SUCCESS",service.archive(refund,5,archiveBody).get("refundStatus"));
        assertTrue(java.nio.file.Files.exists(service.evidence(refund,0,4)));
        assertThrows(Exception.class,()->service.evidence(refund,0,2));
        assertThrows(Exception.class,()->service.create(5,request(first,"1.00")));
        assertEquals("WAIT_ADMIN",service.create(5,request(second,"200.00")).get("refundStatus"));
    }
    @Test @Order(2) void rejectReleasesBudgetAndUnpaidOrForeignEvidenceCannotCloseCourse()throws Exception{
        var data=createPaid();long first=id(data.get("first"));
        assertThrows(Exception.class,()->service.create(5,request(f.fresh(),"1.00")));
        assertThrows(Exception.class,()->service.create(2,request(first,"1.00")));
        assertThrows(Exception.class,()->service.create(5,request(first,"800.01")));
        var rejected=service.create(5,request(first,"700.00"));long refund=id(rejected.get("courseRefundId"));
        service.confirm(refund,4,values("version",0,"approved",false,"remark","金额需重核"));
        assertEquals("REJECTED",service.detail(refund,5).get("refundStatus"));
        var next=service.create(5,request(first,"800.00"));long nextId=id(next.get("courseRefundId"));service.confirm(nextId,4,Map.of("version",0,"approved",true));
        assertThrows(Exception.class,()->service.archive(nextId,5,Map.of("version",1,"evidenceKeys",List.of())));
        assertThrows(Exception.class,()->service.archive(nextId,5,Map.of("version",1,"evidenceKeys",List.of("evidence/00000000000000000000000000000000.png"))));
        String foreign=f.proof(5,"COURSE_REFUND",refund);
        assertThrows(Exception.class,()->service.archive(nextId,5,Map.of("version",1,"evidenceKeys",List.of(foreign))));
        assertEquals("报名成功",f.db.one("SELECT enrollment_status FROM edu_enrollment WHERE enrollment_id=?",first).get("enrollmentStatus"));
    }
    @Test @Order(3) void receiptSharesRoundToCentsAndPreserveActualTotal(){
        var result=CourseRefundService.shares(List.of(values("enrollmentId","1","payableAmount","1.00"),values("enrollmentId","2","payableAmount","1.00"),values("enrollmentId","3","payableAmount","1.00")),new BigDecimal("1.00"));
        assertEquals(new BigDecimal("0.34"),result.get("1"));assertEquals(new BigDecimal("1.00"),result.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add));
    }
}
