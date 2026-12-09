package com.ruoyi.system.service;

import com.ruoyi.system.shop.ShopRepository;
import java.util.*;

/** Stable enrollment/student identities decide whether a leave still creates a makeup obligation. */
public final class MakeupEligibility {
    private MakeupEligibility() {}
    // Aliases are code-owned, never request values. Partial fee adjustments do not withdraw a course.
    public static String closedSql(String sign,String enrollment) {
        return "("+sign+".enrollment_id IS NOT NULL AND ("+enrollment+".enrollment_id IS NULL OR "+enrollment+".del_flag<>'0' "
            +"OR "+enrollment+".enrollment_status IN ('2','3','已取消','已拒绝') OR "+enrollment+".pay_status IN ('2','已退款') OR "+enrollment+".billing_status='CLOSED' "
            +"OR ("+enrollment+".bill_type='COURSE_ITEM' AND EXISTS(SELECT 1 FROM edu_enrollment makeup_bill WHERE makeup_bill.enrollment_id="+enrollment+".order_enrollment_id AND makeup_bill.parent_id="+enrollment+".parent_id AND (makeup_bill.enrollment_status IN ('2','3','已取消','已拒绝') OR makeup_bill.pay_status IN ('2','已退款') OR makeup_bill.billing_status='CLOSED'))))) "
            +"OR EXISTS(SELECT 1 FROM edu_tuition_refund makeup_refund WHERE makeup_refund.class_sign_in_id="+sign+".sign_in_id AND makeup_refund.refund_kind='SESSION' AND makeup_refund.refund_status='SUCCESS') "
            +"OR EXISTS(SELECT 1 FROM edu_attendance_membership makeup_member WHERE makeup_member.schedule_id="+sign+".schedule_id AND makeup_member.student_id=COALESCE("+sign+".student_id,"+enrollment+".student_id) AND makeup_member.end_lesson IS NOT NULL "
            +"AND ((SELECT h.action FROM edu_attendance_membership_history h WHERE h.membership_id=makeup_member.membership_id ORDER BY h.history_id DESC LIMIT 1)='WITHDRAWAL' "
            +"OR ((SELECT h.action FROM edu_attendance_membership_history h WHERE h.membership_id=makeup_member.membership_id ORDER BY h.history_id DESC LIMIT 1)='REMOVE' "
            +"AND EXISTS(SELECT 1 FROM edu_attendance_lesson after_range WHERE after_range.schedule_id=makeup_member.schedule_id AND after_range.lesson_no>makeup_member.end_lesson AND COALESCE(after_range.class_date,after_range.original_date)<=CURRENT_DATE()))))";
    }
    public static boolean closed(Map<String,Object> row){Object value=row.get("makeupClosed");return Boolean.TRUE.equals(value)||value!=null&&new java.math.BigDecimal(value.toString()).signum()>0;}

    /** Called inside the existing refund transaction; never edit source attendance or completed makeup. */
    public static void retireForRefund(ShopRepository db,long enrollment,Long signIn,long actor,String reason) {
        var e=db.one("SELECT schedule_id,student_id FROM edu_enrollment WHERE enrollment_id=?",enrollment);
        String scope=signIn!=null?"source.sign_in_id=?":"(source.enrollment_id=? OR (source.enrollment_id IS NULL AND source.schedule_id=? AND source.student_id=?))";
        Object[] args=signIn!=null?new Object[]{signIn}:new Object[]{enrollment,e.get("scheduleId"),e.get("studentId")};
        var plans=db.rows("SELECT p.*,target.schedule_id target_schedule_id,target.class_date target_date,target.locked target_locked "
            +"FROM edu_attendance_makeup p JOIN edu_class_sign_in source ON source.sign_in_id=p.sign_in_id JOIN edu_attendance_lesson target ON target.lesson_id=p.target_lesson_id "
            +"WHERE p.cancelled=0 AND "+scope+" AND NOT EXISTS(SELECT 1 FROM edu_class_sign_in done WHERE done.schedule_id=target.schedule_id AND done.class_date=target.class_date AND COALESCE(done.student_id,(SELECT de.student_id FROM edu_enrollment de WHERE de.enrollment_id=done.enrollment_id))=p.student_id AND done.del_flag='0' AND done.sign_status IN ('1','4','5') AND done.review_status='1' AND COALESCE(done.review_stage,'') IN ('','FINAL')) ORDER BY p.plan_id FOR UPDATE",args);
        for(var p:plans){
            db.jdbc().update("UPDATE edu_attendance_makeup SET cancelled=1,cancel_by=?,cancel_reason=?,cancel_time=NOW() WHERE plan_id=? AND cancelled=0",actor,reason,p.get("planId"));
            if(!"0".equals(String.valueOf(p.get("targetLocked")))||!db.rows("SELECT sign_in_id FROM edu_class_sign_in WHERE schedule_id=? AND class_date=? AND del_flag='0' LIMIT 1",p.get("targetScheduleId"),p.get("targetDate")).isEmpty())continue;
            db.jdbc().update("DELETE FROM edu_attendance_lesson_guest WHERE guest_id=? AND lesson_id=? AND student_id=? AND source_lesson_id=?",p.get("guestId"),p.get("targetLessonId"),p.get("studentId"),p.get("sourceLessonId"));
            db.jdbc().update("UPDATE edu_attendance_lesson l JOIN edu_attendance_makeup_session ms ON ms.schedule_id=l.schedule_id SET l.cancelled=1 WHERE l.lesson_id=? AND l.locked=0 AND NOT EXISTS(SELECT 1 FROM edu_attendance_lesson_guest g WHERE g.lesson_id=l.lesson_id) AND NOT EXISTS(SELECT 1 FROM edu_class_sign_in s WHERE s.schedule_id=l.schedule_id AND s.class_date=l.class_date AND s.del_flag='0')",p.get("targetLessonId"));
            db.jdbc().update("UPDATE edu_course_schedule c JOIN edu_attendance_makeup_session ms ON ms.schedule_id=c.schedule_id JOIN edu_attendance_lesson l ON l.schedule_id=c.schedule_id SET c.status='1' WHERE l.lesson_id=? AND l.cancelled=1",p.get("targetLessonId"));
        }
    }
}
