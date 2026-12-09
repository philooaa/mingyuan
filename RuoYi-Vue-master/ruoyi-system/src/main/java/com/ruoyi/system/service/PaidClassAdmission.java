package com.ruoyi.system.service;

import java.util.*;
import java.util.stream.Collectors;
import com.ruoyi.system.shop.ShopRepository;

/** Admission uses confirmed bill state, never a client-supplied payment flag or a student's name. */
public final class PaidClassAdmission {
    private PaidClassAdmission() {}
    private static String text(Object value) { return value == null ? "" : value.toString(); }

    public static String paidCondition(String e, String bill) {
        return e+".del_flag='0' AND COALESCE("+e+".bill_type,'')<>'CART_ORDER'"
            +" AND COALESCE("+e+".enrollment_status,'') IN ('0','1','待确认','已确认','报名成功')"
            +" AND COALESCE("+e+".settlement_method,'C')<>'P'"
            +" AND (CASE WHEN "+e+".bill_type='COURSE_ITEM' THEN "+bill+".pay_status ELSE "+e+".pay_status END) IN ('1','已支付','部分退款','已减免')"
            +" AND COALESCE(CASE WHEN "+e+".bill_type='COURSE_ITEM' THEN "+bill+".billing_status ELSE "+e+".billing_status END,'')<>'HISTORY_PENDING'"
            +" AND (COALESCE("+e+".bill_type,'')<>'COURSE_ITEM' OR ("+bill+".del_flag='0' AND COALESCE("+bill+".enrollment_status,'') IN ('0','1','待确认','已确认','报名成功')))";
    }

    private static List<Map<String,Object>> paid(ShopRepository db, Set<String> schedules, boolean lock) {
        if (schedules.isEmpty()) return List.of();
        return db.rows("SELECT e.enrollment_id,e.schedule_id,COALESCE(e.student_id,a.student_id) student_id FROM edu_enrollment e JOIN edu_course_schedule visible_course ON visible_course.schedule_id=e.schedule_id AND visible_course.del_flag='0' "
            +"LEFT JOIN edu_student_lesson_account a ON a.account_id=e.lesson_account_id AND a.parent_id=e.parent_id "
            +"LEFT JOIN edu_enrollment bill ON e.bill_type='COURSE_ITEM' AND bill.enrollment_id=e.order_enrollment_id AND bill.parent_id=e.parent_id "
            +"WHERE e.schedule_id IN ("+schedules.stream().map(s->"?").collect(Collectors.joining(","))+") AND "+paidCondition("e","bill")
            +" ORDER BY e.enrollment_id"+(lock?" FOR UPDATE":""),schedules.toArray());
    }

    static List<Map<String,Object>> enrollmentsForStudent(ShopRepository db,long schedule,long student) {
        return paid(db,Set.of(String.valueOf(schedule)),true).stream()
                .filter(row -> String.valueOf(student).equals(text(row.get("studentId")))).toList();
    }

    /** Batch-filter formal statistics; verified offline history is an explicitly allowed paid source. */
    public static List<Map<String,Object>> registrations(ShopRepository db, List<Map<String,Object>> rows) {
        var schedules=rows.stream().map(r->text(r.get("scheduleId"))).collect(Collectors.toCollection(LinkedHashSet::new));
        return filter(rows,paid(db,schedules,false),Map.of(),false);
    }

    /** Re-evaluate even frozen rosters without rewriting the saved snapshot or historical attendance. */
    public static List<Map<String,Object>> roster(ShopRepository db, long schedule, List<Map<String,Object>> rows, boolean lock) {
        var schedules=new LinkedHashSet<String>();schedules.add(String.valueOf(schedule));
        var transfers=new HashMap<String,Map<String,Object>>();
        if(rows.stream().anyMatch(r->"TRANSFER".equals(text(r.get("source")))&&r.get("guestId")!=null)) {
            for (var g : db.rows("""
                    SELECT g.guest_id, origin.schedule_id,
                        EXISTS(SELECT 1 FROM edu_attendance_membership m
                            WHERE m.schedule_id=origin.schedule_id AND m.student_id=g.student_id
                            AND m.source='OFFLINE' AND m.enrollment_id IS NULL AND m.payment_status='HISTORICAL'
                            AND m.start_lesson<=origin.lesson_no AND (m.end_lesson IS NULL OR m.end_lesson>=origin.lesson_no)) historical_paid,
                        (mp.plan_id IS NOT NULL AND mp.cancelled=0 AND leave_record.enrollment_id IS NULL
                            AND leave_record.del_flag='0' AND leave_record.sign_status='3'
                            AND leave_record.review_status='1' AND COALESCE(leave_record.review_stage,'') IN ('','FINAL')
                            AND leave_record.student_id=g.student_id) approved_offline_makeup,
                        (mp.plan_id IS NOT NULL AND (mp.cancelled=1 OR (%s))) closed_makeup
                    FROM edu_attendance_lesson_guest g
                    JOIN edu_attendance_lesson origin ON origin.lesson_id=g.source_lesson_id
                    JOIN edu_course_schedule origin_course ON origin_course.schedule_id=origin.schedule_id AND origin_course.del_flag='0'
                    JOIN edu_attendance_lesson target ON target.lesson_id=g.lesson_id
                    LEFT JOIN edu_attendance_makeup mp ON mp.guest_id=g.guest_id AND mp.target_lesson_id=g.lesson_id
                        AND mp.source_lesson_id=g.source_lesson_id AND mp.student_id=g.student_id
                    LEFT JOIN edu_class_sign_in leave_record ON leave_record.sign_in_id=mp.sign_in_id
                    LEFT JOIN edu_enrollment leave_enrollment ON leave_enrollment.enrollment_id=leave_record.enrollment_id
                    WHERE target.schedule_id=?
                    """.formatted(MakeupEligibility.closedSql("leave_record","leave_enrollment")),schedule)) {
                transfers.put(text(g.get("guestId")),g);schedules.add(text(g.get("scheduleId")));
            }
        }
        return filter(rows,paid(db,schedules,lock),transfers,true);
    }

    private static boolean flag(Object value) {
        return Boolean.TRUE.equals(value) || "1".equals(text(value));
    }

    private static List<Map<String,Object>> filter(List<Map<String,Object>> rows,List<Map<String,Object>> paid,Map<String,Map<String,Object>> transfers,boolean trials) {
        var enrollmentIds=new HashSet<String>();var students=new HashSet<String>();
        for(var e:paid) {enrollmentIds.add(text(e.get("enrollmentId")));if(e.get("studentId")!=null)students.add(text(e.get("scheduleId"))+"@"+e.get("studentId"));}
        var result=new ArrayList<Map<String,Object>>();
        for(var row:rows) {
            String source=text(row.get("source"));
            if("TRIAL".equals(source)) {if(trials&&row.get("enrollmentId")==null)result.add(row);continue;}
            if(row.get("enrollmentId")!=null) {if(enrollmentIds.contains(text(row.get("enrollmentId"))))result.add(row);continue;}
            if("OFFLINE".equals(source)&&"HISTORICAL".equals(text(row.get("paymentStatus")))) {result.add(row);continue;}
            String schedule=text(row.get("scheduleId"));
            if("TRANSFER".equals(source)&&row.get("guestId")!=null) {
                var origin=transfers.get(text(row.get("guestId")));
                if (origin==null || flag(origin.get("closedMakeup"))) continue;
                if (flag(origin.get("historicalPaid")) || flag(origin.get("approvedOfflineMakeup"))) {result.add(row);continue;}
                schedule=text(origin.get("scheduleId"));
            }
            if(row.get("studentId")!=null&&students.contains(schedule+"@"+row.get("studentId")))result.add(row);
        }
        return result;
    }
}
