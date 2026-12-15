package com.ruoyi.system.finance;

import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.shop.ShopRepository;
import java.util.*;
import java.util.function.Predicate;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** One bill or refund application is one task, regardless of payment rows or course items. */
@Service
public class FinancePendingService {
    private final ShopRepository db;
    private final boolean mock;
    public FinancePendingService(ShopRepository db,Environment env) {
        this.db=db;this.mock=FinanceRules.mockAllowed(env.getActiveProfiles(),env.getProperty("payment.mode","disabled"));
    }
    @Transactional(readOnly=true)
    public Map<String,Long> counts(long actor,String workspace) {return counts(actor,workspace,SecurityUtils::hasPermi);}
    Map<String,Long> counts(long actor,String workspace,Predicate<String> permission) {
        var roles=db.rows("SELECT r.role_key FROM sys_user u JOIN sys_user_role ur ON ur.user_id=u.user_id JOIN sys_role r ON r.role_id=ur.role_id WHERE u.user_id=? AND u.status='0' AND u.del_flag='0' AND r.status='0' AND r.del_flag='0'",actor).stream().map(r->r.get("roleKey").toString()).toList();
        boolean education="education".equals(workspace),admin="admin".equals(workspace);
        FinanceRules.require(education && roles.contains("education") || admin && (roles.contains("admin") || roles.contains("business_admin")),"无权查看当前身份的财务待办");
        long price=0,collect=0,confirm=0,refundConfirm=0,archive=0;
        if(permission.test("system:tuition:list")) {
            if(education && permission.test("system:tuition:price"))price=bills("e.billing_status='PENDING_PRICE' AND "+unpaid());
            if(education && permission.test("system:tuition:collect"))collect=bills("e.billing_status='OPEN' AND "+unpaid());
            if(admin && permission.test("system:tuition:confirm"))confirm=bills("e.billing_status='OPEN' AND EXISTS(SELECT 1 FROM edu_tuition_payment p WHERE p.enrollment_id=e.enrollment_id AND p.payment_status IN ('PENDING','UNKNOWN'))");
        }
        if(permission.test("system:tuitionRefund:list")) {
            if(admin && permission.test("system:tuitionRefund:markRefunded"))refundConfirm=refunds("WAIT_ADMIN");
            if((education || actor==1 && admin) && permission.test("system:tuitionRefund:archive"))archive=refunds("WAIT_ARCHIVE");
        }
        long tuition=price+collect+confirm,refund=refundConfirm+archive;
        return Map.of("tuition",tuition,"refund",refund,"total",tuition+refund,"price",price,"collect",collect,"confirm",confirm,"refundConfirm",refundConfirm,"archive",archive);
    }
    private static String unpaid() {
        return "COALESCE(e.pay_status,'0') NOT IN ('1','已支付','部分退款','已退款','2','已减免') AND NOT EXISTS(SELECT 1 FROM edu_tuition_payment p WHERE p.enrollment_id=e.enrollment_id AND p.payment_status IN ('SUCCESS','PENDING','UNKNOWN'))";
    }
    private long bills(String stage) {
        return db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_enrollment e WHERE e.bill_type<>'COURSE_ITEM' AND e.del_flag='0' AND e.enrollment_status NOT IN ('2','3','已取消','已拒绝','老师已拒绝') AND "+UnpaidEnrollmentService.visibleSql("e")+(mock?"":" AND e.finance_mode='REAL'")+" AND "+stage,Long.class);
    }
    private long refunds(String status) {
        return db.jdbc().queryForObject("SELECT COUNT(*) FROM edu_course_refund r JOIN sys_user u ON u.user_id=r.parent_id WHERE r.refund_status=?",Long.class,status);
    }
}
