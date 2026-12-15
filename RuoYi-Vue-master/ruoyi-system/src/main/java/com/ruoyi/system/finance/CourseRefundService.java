package com.ruoyi.system.finance;

import static com.ruoyi.system.finance.FinanceRules.*;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.system.shop.ShopRepository;
import java.math.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/** One withdrawal per course; split financial reservations retain the original payment ledger. */
@Service
public class CourseRefundService {
    private final ShopRepository db;
    private final TuitionService tuition;
    private final CouponService coupons;
    private final FinancePrivateStorage storage;
    private static final String ACTIVE="('0','1','待确认','已确认','报名成功')";
    private static final String REFUNDS="('PENDING_REVIEW','APPROVED','PROCESSING','UNKNOWN','WAIT_EDU','WAIT_ADMIN')";
    public CourseRefundService(ShopRepository db,TuitionService tuition,CouponService coupons,FinancePrivateStorage storage){this.db=db;this.tuition=tuition;this.coupons=coupons;this.storage=storage;}

    private Map<String,Object> course(long enrollment){
        return db.one("SELECT e.*,s.course_class_name course_name,COALESCE(e.student_id,a.student_id) identity_student_id "
            +"FROM edu_enrollment e JOIN edu_course_schedule s ON s.schedule_id=e.schedule_id "
            +"LEFT JOIN edu_student_lesson_account a ON a.account_id=e.lesson_account_id AND a.parent_id=e.parent_id "
            +"WHERE e.enrollment_id=? AND e.del_flag='0' AND s.del_flag='0'",enrollment);
    }
    private long bill(Map<String,Object> e){return "COURSE_ITEM".equals(str(e,"billType"))?id(e.get("orderEnrollmentId")):id(e.get("enrollmentId"));}
    private void eligible(Map<String,Object> e,Map<String,Object> root){
        require(!CreditPackageService.isPackage(e)&&!"LESSON_PACKAGE".equals(str(e,"billType"))&&!"P".equals(str(e,"settlementMethod")),"课包结算请按原课次账户流程办理");
        require(Set.of("0","1","待确认","已确认","报名成功").contains(str(e,"enrollmentStatus")),"该课程已退出或报名无效");
        require(!"CLOSED".equals(str(root,"billingStatus"))&&!"HISTORY_PENDING".equals(str(root,"billingStatus"))
            &&Set.of("1","已支付","部分退款").contains(str(root,"payStatus")),"只能选择已支付且收费已核对的课程");
        require(Objects.equals(str(e,"parentId"),str(root,"parentId")),"课程与收款家长不一致");
        require(e.get("classDate")==null,"一对一单次预约请先按原预约取消与退费流程处理");
    }
    private List<Map<String,Object>> payments(long bill,boolean lock){
        return db.rows("SELECT * FROM edu_tuition_payment WHERE enrollment_id=? AND payment_status='SUCCESS' AND amount>0 ORDER BY payment_id"+(lock?" FOR UPDATE":""),bill);
    }
    private BigDecimal paymentAvailable(long payment){
        var row=db.one("SELECT COALESCE(SUM(CASE WHEN refund_status='PENDING_REVIEW' THEN requested_amount ELSE approved_amount END),0) amount,"
            +"SUM(refund_status IN "+REFUNDS+") pending FROM edu_tuition_refund WHERE payment_id=? AND refund_status IN ('SUCCESS','PENDING_REVIEW','APPROVED','PROCESSING','UNKNOWN','WAIT_EDU','WAIT_ADMIN')",payment);
        if(row.get("pending")!=null&&new BigDecimal(row.get("pending").toString()).signum()>0)return BigDecimal.ZERO;
        return money(db.one("SELECT amount FROM edu_tuition_payment WHERE payment_id=?",payment).get("amount")).subtract(money(row.get("amount"))).max(BigDecimal.ZERO);
    }
    /** Allocate actual receipts (including order discounts) to item prices, deterministically to cents. */
    static Map<String,BigDecimal> shares(List<Map<String,Object>> items,BigDecimal paid){
        var out=new LinkedHashMap<String,BigDecimal>();
        BigDecimal weight=items.stream().map(i->money(i.get("payableAmount"))).reduce(BigDecimal.ZERO,BigDecimal::add);
        require(weight.signum()>0,"订单课程金额缺失，请先核对收费明细");
        long cents=paid.movePointRight(2).longValueExact(),used=0;
        var fractions=new ArrayList<Map.Entry<String,BigDecimal>>();
        for(var i:items){String key=str(i,"enrollmentId");BigDecimal exact=BigDecimal.valueOf(cents).multiply(money(i.get("payableAmount"))).divide(weight,12,RoundingMode.DOWN);long floor=exact.longValue();used+=floor;out.put(key,BigDecimal.valueOf(floor,2));fractions.add(Map.entry(key,exact.subtract(BigDecimal.valueOf(floor))));}
        fractions.sort(Map.Entry.<String,BigDecimal>comparingByValue().reversed().thenComparing(e->Long.valueOf(e.getKey())));
        for(long n=0;n<cents-used;n++){String key=fractions.get((int)n).getKey();out.put(key,out.get(key).add(new BigDecimal("0.01")));}
        return out;
    }
    private Map<String,Object> balance(Map<String,Object> e,Map<String,Object> root,List<Map<String,Object>> payments){
        BigDecimal paid=payments.stream().map(p->money(p.get("amount"))).reduce(BigDecimal.ZERO,BigDecimal::add),share=paid;
        if("COURSE_ITEM".equals(str(e,"billType"))){
            var items=db.rows("SELECT enrollment_id,payable_amount FROM edu_enrollment WHERE order_enrollment_id=? ORDER BY enrollment_id",root.get("enrollmentId"));
            share=shares(items,paid).getOrDefault(str(e,"enrollmentId"),BigDecimal.ZERO);
        }
        BigDecimal returned=money(db.one("SELECT COALESCE(SUM(amount),0) amount FROM edu_course_refund WHERE enrollment_id=? AND refund_status='SUCCESS'",e.get("enrollmentId")).get("amount"));
        BigDecimal available=payments.stream().map(p->paymentAvailable(id(p.get("paymentId")))).reduce(BigDecimal.ZERO,BigDecimal::add);
        boolean pending=!db.rows("SELECT course_refund_id FROM edu_course_refund WHERE enrollment_id=? AND refund_status IN ('WAIT_ADMIN','WAIT_ARCHIVE')",e.get("enrollmentId")).isEmpty();
        return values("paidAmount",share,"returnedAmount",returned,"refundableAmount",pending?BigDecimal.ZERO:share.subtract(returned).max(BigDecimal.ZERO).min(available));
    }
    public Map<String,Object> candidates(long actor,Map<String,String> q){
        tuitionStaff(db,actor);String keyword=str(q,"keyword");require(keyword.length()<=100,"搜索内容过长");
        var result=CouponService.page(db,"SELECT e.enrollment_id,e.enrollment_code,e.student_name,e.parent_id,u.phonenumber parent_phone,"
            +parentNameSql("u")+" parent_name,s.course_class_name course_name,s.term_name,s.course_year,s.period_name,s.grade_name,s.subject_name,TIME_FORMAT(s.start_time,'%H:%i') start_time,TIME_FORMAT(s.end_time,'%H:%i') end_time,s.campus_name "
            +candidateFrom()+" ORDER BY e.enrollment_id DESC","SELECT COUNT(*) "+candidateFrom(),List.of("%"+keyword+"%","%"+keyword+"%","%"+keyword+"%"),q);
        for(var object:(List<?>)result.get("rows")){var row=(Map<String,Object>)object;var e=course(id(row.get("enrollmentId")));var root=db.one("SELECT * FROM edu_enrollment WHERE enrollment_id=?",bill(e));row.putAll(balance(e,root,payments(bill(e),false)));}
        return result;
    }
    private String candidateFrom(){return "FROM edu_enrollment e JOIN edu_course_schedule s ON s.schedule_id=e.schedule_id "
        +"JOIN sys_user u ON u.user_id=e.parent_id LEFT JOIN edu_enrollment b ON b.enrollment_id=e.order_enrollment_id AND b.parent_id=e.parent_id "
        +"WHERE e.del_flag='0' AND s.del_flag='0' AND u.del_flag='0' AND e.enrollment_status IN "+ACTIVE+" AND e.class_date IS NULL "
        +"AND COALESCE(e.settlement_method,'C')<>'P' AND COALESCE(e.bill_type,'') NOT IN ('CREDIT_PACKAGE','LESSON_PACKAGE','CART_ORDER') "
        +"AND (CASE WHEN e.bill_type='COURSE_ITEM' THEN b.pay_status ELSE e.pay_status END) IN ('1','已支付','部分退款') "
        +"AND (CASE WHEN e.bill_type='COURSE_ITEM' THEN b.billing_status ELSE e.billing_status END)<>'HISTORY_PENDING' "
        +"AND (e.student_name LIKE ? OR u.phonenumber LIKE ? OR s.course_class_name LIKE ?) ";}
    private static final String SELECT="SELECT r.*,c.course_year,c.term_name,c.period_name,TIME_FORMAT(c.start_time,'%H:%i') start_time,TIME_FORMAT(c.end_time,'%H:%i') end_time,c.campus_name,u.phonenumber parent_phone,"+parentNameSql("u")+" parent_name,"
        +"(SELECT nick_name FROM sys_user WHERE user_id=r.applicant_id) applicant_name,"
        +"(SELECT nick_name FROM sys_user WHERE user_id=r.admin_id) admin_name,"
        +"(SELECT nick_name FROM sys_user WHERE user_id=r.archive_by) archive_name FROM edu_course_refund r JOIN sys_user u ON u.user_id=r.parent_id LEFT JOIN edu_course_schedule c ON c.schedule_id=r.schedule_id ";
    public Map<String,Object> list(long actor,Map<String,String> q){
        tuitionStaff(db,actor);String where=" WHERE (r.student_name LIKE ? OR u.phonenumber LIKE ? OR r.course_name LIKE ?)";String keyword="%"+str(q,"keyword")+"%";var args=new ArrayList<Object>(List.of(keyword,keyword,keyword));
        if(!str(q,"refundStatus").isEmpty()){require(Set.of("WAIT_ADMIN","WAIT_ARCHIVE","SUCCESS","REJECTED").contains(q.get("refundStatus")),"退费状态无效");where+=" AND r.refund_status=?";args.add(q.get("refundStatus"));}
        var result=CouponService.page(db,SELECT+where+" ORDER BY FIELD(r.refund_status,'WAIT_ADMIN','WAIT_ARCHIVE','SUCCESS','REJECTED'),r.course_refund_id DESC","SELECT COUNT(*) FROM edu_course_refund r JOIN sys_user u ON u.user_id=r.parent_id"+where,args,q);
        for(var row:(List<?>)result.get("rows"))view((Map<String,Object>)row);return result;
    }
    private Map<String,Object> view(Map<String,Object> row){var keys=JSON.parseArray(str(row,"evidenceKeys").isEmpty()?"[]":str(row,"evidenceKeys"),String.class);row.remove("evidenceKeys");row.remove("requestHash");row.remove("idempotencyKey");row.put("evidenceCount",keys.size());return row;}
    public Map<String,Object> detail(long refund,long actor){tuitionStaff(db,actor);return view(db.one(SELECT+" WHERE r.course_refund_id=?",refund));}
    private Map<String,Object> lock(long refund,long actor){
        var before=db.one("SELECT * FROM edu_course_refund WHERE course_refund_id=?",refund);
        db.one("SELECT schedule_id FROM edu_course_schedule WHERE schedule_id=? FOR UPDATE",before.get("scheduleId"));
        tuition.lockCourseRefundBill(id(before.get("billEnrollmentId")),actor);
        return db.one("SELECT * FROM edu_course_refund WHERE course_refund_id=? FOR UPDATE",refund);
    }
    private void version(Map<String,Object> row,Map<String,Object> body){require(integer(body.get("version"),0,Integer.MAX_VALUE)==integer(row.get("version"),0,Integer.MAX_VALUE),"退费记录已变化，请刷新核对");}
    private void update(long id,Map<String,Object> row,Map<String,Object> changes){changes.put("version",integer(row.get("version"),0,Integer.MAX_VALUE)+1);changes.put("update_time",now());db.update("edu_course_refund","course_refund_id",id,changes);}
    public Map<String,Object> create(long actor,Map<String,Object> body){
        tuitionPreparation(db,actor);long enrollment=id(body.get("enrollmentId"));BigDecimal amount=money(body.get("amount"));require(amount.signum()>0,"退费金额必须大于0");String reason=reason(body,"reason",500),key=key(body),hash=fingerprint(enrollment,body,"amount","reason");
        return db.transactions().execute(status->{
            var e=course(enrollment);db.one("SELECT schedule_id FROM edu_course_schedule WHERE schedule_id=? FOR UPDATE",e.get("scheduleId"));
            var root=tuition.lockCourseRefundBill(bill(e),actor);e=course(enrollment);
            var prior=db.rows("SELECT course_refund_id,request_hash FROM edu_course_refund WHERE applicant_id=? AND idempotency_key=?",actor,key);
            if(!prior.isEmpty()){require(hash.equals(prior.get(0).get("requestHash")),"同一请求编号内容不同，请刷新");return detail(id(prior.get(0).get("courseRefundId")),actor);}
            eligible(e,root);var payments=payments(bill(e),true);var balance=balance(e,root,payments);
            require(amount.compareTo(money(balance.get("refundableAmount")))<=0,"金额超过本课程可退上限，或当前收款已有退费处理中");
            long request=db.insert("edu_course_refund",values("refund_no",code("CR"),"enrollment_id",enrollment,"bill_enrollment_id",bill(e),"schedule_id",e.get("scheduleId"),"parent_id",e.get("parentId"),"student_id",e.get("identityStudentId"),"student_name",e.get("studentName"),"course_name",e.get("courseName"),"amount",amount,"reason",reason,"applicant_id",actor,"idempotency_key",key,"request_hash",hash));
            BigDecimal remaining=amount;
            for(var p:payments){BigDecimal part=remaining.min(paymentAvailable(id(p.get("paymentId"))));if(part.signum()==0)continue;
                long finance=db.insert("edu_tuition_refund",values("refund_no",code("TF"),"payment_id",p.get("paymentId"),"refund_kind","PARTIAL","requested_amount",null,"approved_amount",part,"refund_status","WAIT_ADMIN","reason",reason,"reviewer_id",actor,"review_time",now(),"review_remark","按课程退费："+e.get("courseName"),"calculation_snapshot",JSON.toJSONString(values("ruleVersion","tuition-refund-offline-v2","courseRefundId",String.valueOf(request),"courseEnrollmentId",String.valueOf(enrollment),"courseName",e.get("courseName"),"receivedAmount",p.get("amount"))),"applicant_id",actor,"idempotency_key","course-"+request+"-"+p.get("paymentId"),"request_hash",hash,"create_by",coupons.username(actor),"update_by",coupons.username(actor)));
                db.insert("edu_course_refund_payment",values("course_refund_id",request,"payment_id",p.get("paymentId"),"amount",part,"finance_refund_id",finance));remaining=remaining.subtract(part);if(remaining.signum()==0)break;
            }
            require(remaining.signum()==0,"可退收款发生变化，请刷新重试");return detail(request,actor);
        });
    }
    public Map<String,Object> confirm(long refund,long actor,Map<String,Object> body){
        coupons.admin(actor);require(body.get("approved") instanceof Boolean,"请选择确认或驳回");String remark=str(body,"remark");require(remark.length()<=500,"审核说明过长");
        return db.transactions().execute(status->{var r=lock(refund,actor);version(r,body);require("WAIT_ADMIN".equals(r.get("refundStatus")),"该申请已处理，请刷新");boolean approved=Boolean.TRUE.equals(body.get("approved"));if(!approved)reason(body,"remark",500);
            update(refund,r,values("refund_status",approved?"WAIT_ARCHIVE":"REJECTED","admin_id",actor,"admin_time",now(),"admin_remark",remark));
            if(!approved)for(var a:db.rows("SELECT finance_refund_id FROM edu_course_refund_payment WHERE course_refund_id=? ORDER BY payment_id",refund))db.jdbc().update("UPDATE edu_tuition_refund SET refund_status='REJECTED',version=version+1,update_time=?,update_by=? WHERE refund_id=? AND refund_status='WAIT_ADMIN'",now(),coupons.username(actor),a.get("financeRefundId"));
            return detail(refund,actor);
        });
    }
    public Map<String,Object> upload(long refund,long actor,MultipartFile file)throws Exception{
        tuitionPreparation(db,actor);require("WAIT_ARCHIVE".equals(db.one("SELECT refund_status FROM edu_course_refund WHERE course_refund_id=?",refund).get("refundStatus")),"需先由管理员确认退费金额");return storage.uploadEvidence(actor,"COURSE_REFUND",refund,file);
    }
    public Map<String,Object> archive(long refund,long actor,Map<String,Object> body){
        tuitionPreparation(db,actor);require(body.get("evidenceKeys") instanceof List<?>,"请上传实际退款凭证");var raw=(List<?>)body.get("evidenceKeys");require(!raw.isEmpty()&&raw.size()<=6,"请上传1至6份退款凭证");var keys=raw.stream().map(String::valueOf).toList();require(new HashSet<>(keys).size()==keys.size(),"退款凭证不能重复");String remark=str(body,"remark");require(remark.length()<=500,"归档说明过长");
        return db.transactions().execute(status->{var r=lock(refund,actor);
            if("SUCCESS".equals(r.get("refundStatus"))){require(str(r,"archiveBy").equals(String.valueOf(actor))&&JSON.parseArray(str(r,"evidenceKeys"),String.class).equals(keys)&&remark.equals(str(r,"archiveRemark"))&&integer(body.get("version"),0,Integer.MAX_VALUE)+1==integer(r.get("version"),0,Integer.MAX_VALUE),"该退费已归档，请勿重复修改");return detail(refund,actor);}
            version(r,body);require("WAIT_ARCHIVE".equals(r.get("refundStatus")),"需先由管理员确认退费金额");
            var e=course(id(r.get("enrollmentId")));eligible(e,db.one("SELECT * FROM edu_enrollment WHERE enrollment_id=?",r.get("billEnrollmentId")));
            for(String key:keys)storage.validateEvidence(key,actor,"COURSE_REFUND",refund);
            for(var a:db.rows("SELECT finance_refund_id FROM edu_course_refund_payment WHERE course_refund_id=? ORDER BY payment_id FOR UPDATE",refund))tuition.completeCourseRefundAllocation(id(a.get("financeRefundId")),refund,actor,keys.get(0));
            tuition.withdrawRefundedCourse(id(r.get("enrollmentId")),actor,"课程退费归档："+r.get("refundNo"));
            closeMembership(e,actor,str(r,"refundNo"));
            update(refund,r,values("refund_status","SUCCESS","archive_by",actor,"archive_time",now(),"archive_remark",remark,"evidence_keys",JSON.toJSONString(keys)));return detail(refund,actor);
        });
    }
    private void closeMembership(Map<String,Object> e,long actor,String refundNo){
        if(e.get("identityStudentId")==null)return;
        // A genuine second paid registration for this course retains its own eligibility.
        var other=db.rows("SELECT enrollment_id FROM edu_enrollment WHERE schedule_id=? AND student_id=? AND enrollment_id<>? AND del_flag='0' AND enrollment_status IN "+ACTIVE+" AND pay_status IN ('1','已支付','部分退款','已减免')",e.get("scheduleId"),e.get("identityStudentId"),e.get("enrollmentId"));if(!other.isEmpty())return;
        for(var m:db.rows("SELECT * FROM edu_attendance_membership WHERE schedule_id=? AND student_id=? FOR UPDATE",e.get("scheduleId"),e.get("identityStudentId"))){
            int last=db.jdbc().queryForObject("SELECT COALESCE(MAX("+com.ruoyi.system.service.LessonOrder.slotSql("l")+"),0) FROM edu_attendance_lesson l WHERE l.schedule_id=? AND (l.locked=1 OR EXISTS(SELECT 1 FROM edu_class_sign_in s WHERE s.schedule_id=l.schedule_id AND s.class_date=l.class_date AND s.del_flag='0'))",Integer.class,e.get("scheduleId"));
            var changed=new LinkedHashMap<String,Object>(m);int end=m.get("endLesson")==null?last:Math.min(last,((Number)m.get("endLesson")).intValue());changed.put("endLesson",end);
            db.update("edu_attendance_membership","membership_id",id(m.get("membershipId")),values("end_lesson",end,"update_time",now()));
            db.insert("edu_attendance_membership_history",values("membership_id",m.get("membershipId"),"action","WITHDRAWAL","before_snapshot",JSON.toJSONString(m),"after_snapshot",JSON.toJSONString(changed),"operator_id",actor,"reason","课程退费归档："+refundNo));
        }
    }
    public java.nio.file.Path evidence(long refund,int index,long actor){tuitionStaff(db,actor);var r=db.one("SELECT refund_status,evidence_keys FROM edu_course_refund WHERE course_refund_id=?",refund);require("SUCCESS".equals(r.get("refundStatus")),"尚未归档退款凭证");var keys=JSON.parseArray(str(r,"evidenceKeys"),String.class);require(index>=0&&index<keys.size(),"凭证不存在");return storage.resolveEvidence(keys.get(index));}
}
