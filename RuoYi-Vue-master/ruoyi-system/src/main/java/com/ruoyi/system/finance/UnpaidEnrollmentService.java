package com.ruoyi.system.finance;

import static com.ruoyi.system.finance.FinanceRules.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.shop.ShopRepository;
import java.sql.Timestamp;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Unpaid course orders are withdrawn as one atomic group, never physically erased. */
@Service
public class UnpaidEnrollmentService {
    public static final String MANUAL_REASON="删除未缴费订单",EXPIRED_REASON="核价后72小时未支付，系统自动取消";
    /** Failed/closed payment history makes del_flag immutable; the closed reason also marks archival. */
    public static String visibleSql(String alias){return "NOT ("+alias+".billing_status='CLOSED' AND COALESCE("+alias+".billing_close_reason,'') IN ('"+MANUAL_REASON+"','"+EXPIRED_REASON+"'))";}
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(UnpaidEnrollmentService.class);
    private final ShopRepository db;
    @Value("${tuition.unpaid-expiry.enabled:true}") private boolean enabled=true;
    private long cursor;
    public UnpaidEnrollmentService(ShopRepository db){this.db=db;}
    private <T>T transaction(Supplier<T> action){for(int n=0;;n++)try{return db.transactions().execute(tx->action.get());}catch(PessimisticLockingFailureException e){if(n>=2)throw new ServiceException("订单正在处理，请刷新重试");}}

    public Map<String,Object> delete(long enrollment,long actor,boolean staff) {
        if(staff)tuitionStaff(db,actor);
        else require(db.jdbc().queryForObject("SELECT COUNT(*) FROM sys_user u JOIN sys_user_role ur ON ur.user_id=u.user_id JOIN sys_role r ON r.role_id=ur.role_id WHERE u.user_id=? AND u.status='0' AND u.del_flag='0' AND r.role_key='parent' AND r.status='0' AND r.del_flag='0'",Integer.class,actor)>0,"无权删除订单");
        String operator=str(db.one("SELECT user_name FROM sys_user WHERE user_id=?",actor),"userName");
        return transaction(()->remove(enrollment,staff?null:actor,operator,false,now()));
    }

    static boolean expired(Map<String,Object> bill,Timestamp instant){
        return "OPEN".equals(str(bill,"billingStatus"))&&bill.get("priceConfirmedTime")!=null
            && !time(bill.get("priceConfirmedTime")).toLocalDateTime().plusHours(72).isAfter(instant.toLocalDateTime())
            && bill.get("payableAmount")!=null&&money(bill.get("payableAmount")).signum()>0;
    }
    private Map<String,Object> remove(long enrollment,Long parent,String operator,boolean automatic,Timestamp instant) {
        var requested=db.one("SELECT * FROM edu_enrollment WHERE enrollment_id=?",enrollment);
        if(parent!=null)require(text(parent).equals(str(requested,"parentId")),"无权删除其他家长的订单");
        long root="COURSE_ITEM".equals(str(requested,"billType"))?id(requested.get("orderEnrollmentId")):enrollment;
        var before=db.one("SELECT * FROM edu_enrollment WHERE enrollment_id=?",root);
        if(parent!=null)require(text(parent).equals(str(before,"parentId")),"订单归属不一致，请联系教务核对");
        // All cash-course mutations serialize on course rows, then the order header and its items.
        var resources=db.rows("SELECT DISTINCT schedule_id FROM edu_enrollment WHERE (enrollment_id=? OR order_enrollment_id=?) AND schedule_id IS NOT NULL ORDER BY schedule_id",root,root);
        for(var resource:resources)db.one("SELECT schedule_id FROM edu_course_schedule WHERE schedule_id=? FOR UPDATE",resource.get("scheduleId"));
        var head=db.one("SELECT * FROM edu_enrollment WHERE enrollment_id=? FOR UPDATE",root);
        if("2".equals(str(head,"delFlag"))||("CLOSED".equals(str(head,"billingStatus"))&&Set.of(MANUAL_REASON,EXPIRED_REASON).contains(str(head,"billingCloseReason"))))return Map.of("enrollmentId",text(root),"deleted",true,"count",0);
        require(Set.of("COURSE","CART_ORDER").contains(str(head,"billType")),"课包购买请使用课包订单入口");
        require(!"P".equals(str(head,"settlementMethod")),"课次账户结算的报名不能作为未缴费订单删除");
        var items=db.rows("SELECT * FROM edu_enrollment WHERE order_enrollment_id=? ORDER BY schedule_id,enrollment_id FOR UPDATE",root);
        var group=new ArrayList<Map<String,Object>>();group.add(head);group.addAll(items);
        var locked=resources.stream().map(r->str(r,"scheduleId")).collect(java.util.stream.Collectors.toSet());
        for(var row:group){require(str(head,"parentId").equals(str(row,"parentId")),"订单明细归属异常，请核对");require(row.get("scheduleId")==null||locked.contains(str(row,"scheduleId")),"课程已发生变化，请刷新重试");require(!"P".equals(str(row,"settlementMethod")),"订单包含课次账户结算记录，不能删除");}
        if(automatic)require(expired(head,instant),"订单尚未超过核价后72小时");
        else require(Set.of("PENDING_PRICE","OPEN").contains(str(head,"billingStatus"))||("CLOSED".equals(str(head,"billingStatus"))&&Set.of("2","已取消","3","已拒绝").contains(str(head,"enrollmentStatus"))),"历史账单须先核验，不能直接删除");
        for(var row:group)require(Set.of("","0","未支付").contains(str(row,"payStatus")),"存在已缴费或退款记录，请走财务处理流程");
        String marks=String.join(",",Collections.nCopies(group.size(),"?"));Object[] ids=group.stream().map(r->r.get("enrollmentId")).toArray();
        var payments=db.rows("SELECT payment_id,enrollment_id,payment_status FROM edu_tuition_payment WHERE enrollment_id IN ("+marks+") ORDER BY payment_id FOR UPDATE",ids);
        require(payments.stream().noneMatch(p->Set.of("SUCCESS","PENDING","UNKNOWN").contains(str(p,"paymentStatus"))),"已有收款、待确认收款或支付结果未知，请先联系财务核对");
        require(db.rows("SELECT r.receipt_id FROM edu_tuition_receipt r JOIN edu_tuition_payment p ON p.payment_id=r.payment_id WHERE p.enrollment_id IN ("+marks+") LIMIT 1 FOR UPDATE",ids).isEmpty(),"已有收据记录，不能删除");
        require(db.rows("SELECT attendance_id FROM edu_attendance WHERE enrollment_id IN ("+marks+") AND del_flag='0' AND (COALESCE(attendance_status,'0') NOT IN ('0','未上课') OR attended_time IS NOT NULL OR confirm_by IS NOT NULL OR COALESCE(confirm_name,'')<>'') LIMIT 1 FOR UPDATE",ids).isEmpty(),"已有上课或确认记录，请由教务人工核对");
        var signArgs=new ArrayList<Object>(Arrays.asList(ids));signArgs.addAll(Arrays.asList(ids));
        require(db.rows("SELECT r.sign_in_id FROM edu_class_sign_in r WHERE r.del_flag='0' AND (r.enrollment_id IN ("+marks+") OR EXISTS(SELECT 1 FROM edu_enrollment e LEFT JOIN edu_student_lesson_account a ON a.account_id=e.lesson_account_id AND a.parent_id=e.parent_id WHERE e.enrollment_id IN ("+marks+") AND e.schedule_id=r.schedule_id AND COALESCE(e.student_id,a.student_id)=r.student_id)) LIMIT 1 FOR UPDATE",signArgs.toArray()).isEmpty(),"已有学生考勤记录，请由教务人工核对");
        String reason=automatic?EXPIRED_REASON:MANUAL_REASON;
        int changed=0;
        for(var row:group) {
            if("2".equals(str(row,"delFlag")))continue;
            boolean active=!Set.of("2","已取消","3","已拒绝","老师已拒绝").contains(str(row,"enrollmentStatus"));
            if(active&&row.get("scheduleId")!=null)db.jdbc().update("UPDATE edu_course_schedule SET enrolled_count=GREATEST(COALESCE(enrolled_count,0)-1,0),update_time=? WHERE schedule_id=?",instant,row.get("scheduleId"));
            String flag=payments.stream().anyMatch(p->str(row,"enrollmentId").equals(str(p,"enrollmentId")))?str(row,"delFlag"):"2";
            db.jdbc().update("UPDATE edu_enrollment SET enrollment_status='已取消',billing_status='CLOSED',del_flag=?,cancel_time=?,cancel_reason=?,billing_closed_time=?,billing_close_reason=?,financial_version=financial_version+1,update_by=?,update_time=? WHERE enrollment_id=?",flag,instant,reason,instant,reason,operator,instant,row.get("enrollmentId"));changed++;
        }
        var args=new ArrayList<Object>(List.of(operator,instant));args.addAll(Arrays.asList(ids));
        db.jdbc().update("UPDATE edu_attendance SET attendance_status='2',status='1',del_flag='2',update_by=?,update_time=? WHERE enrollment_id IN ("+marks+") AND del_flag='0'",args.toArray());
        db.jdbc().update("UPDATE edu_attendance_membership SET end_lesson=start_lesson-1 WHERE enrollment_id IN ("+marks+")",ids);
        var couponArgs=new ArrayList<Object>(List.of(instant));couponArgs.addAll(Arrays.asList(ids));
        db.jdbc().update("UPDATE edu_user_coupon SET coupon_status='AVAILABLE',locked_enrollment_id=NULL,locked_until=NULL,version=version+1,update_time=? WHERE coupon_status='LOCKED' AND locked_enrollment_id IN ("+marks+")",couponArgs.toArray());
        return Map.of("enrollmentId",text(root),"deleted",true,"count",changed);
    }

    /** Cursor avoids a backlog of protected historical orders starving newer eligible orders. */
    public synchronized int expireBatch(Timestamp instant,int limit) {
        require(limit>0&&limit<=500,"批次大小无效");
        var candidates=db.rows("SELECT enrollment_id FROM edu_enrollment WHERE enrollment_id>? AND del_flag='0' AND bill_type IN ('COURSE','CART_ORDER') AND billing_status='OPEN' AND pay_status IN ('0','未支付') AND COALESCE(settlement_method,'C')<>'P' AND payable_amount>0 AND price_confirmed_time<=? ORDER BY enrollment_id LIMIT ?",cursor,Timestamp.valueOf(instant.toLocalDateTime().minusHours(72)),limit);
        int count=0;
        for(var candidate:candidates){long enrollment=id(candidate.get("enrollmentId"));cursor=enrollment;try{var result=transaction(()->remove(enrollment,null,"system:unpaid-expiry",true,instant));if(((Number)result.get("count")).intValue()>0)count++;}catch(ServiceException protectedOrder){LOG.debug("Unpaid expiry retained order {}: {}",enrollment,protectedOrder.getMessage());}}
        if(candidates.size()<limit)cursor=0;return count;
    }
    @Scheduled(fixedDelay=60000,initialDelay=60000)
    public void expireUnpaid(){if(enabled)try{int count=expireBatch(now(),200);if(count>0)LOG.info("Automatically cancelled {} unpaid tuition orders",count);}catch(RuntimeException e){LOG.error("Unpaid tuition expiry failed; retrying next minute",e);}}
}
