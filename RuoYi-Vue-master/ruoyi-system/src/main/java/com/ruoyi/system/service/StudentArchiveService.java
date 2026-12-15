package com.ruoyi.system.service;

import static com.ruoyi.system.finance.FinanceRules.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.shop.ShopRepository;
import java.util.Map;
import java.util.Objects;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;

/** Remove unused student profiles without erasing registration, attendance or financial history. */
@Service
public class StudentArchiveService {
    private final ShopRepository db;
    public StudentArchiveService(ShopRepository db) { this.db=db; }

    /** A parent binding or a sign-in alone must not turn a supplemental roster entry into an archive. */
    public static String visibleProfileSql() {
        return """
            st.del_flag='0' AND (
                EXISTS (SELECT 1 FROM edu_enrollment e
                    LEFT JOIN edu_student_lesson_account a ON a.account_id=e.lesson_account_id AND a.parent_id=e.parent_id
                    JOIN edu_course_schedule c ON c.schedule_id=e.schedule_id AND c.del_flag='0'
                    WHERE COALESCE(e.student_id,a.student_id)=st.student_id AND e.del_flag='0'
                      AND NOT (COALESCE(e.billing_status,'')='CLOSED' AND COALESCE(e.billing_close_reason,'')
                          IN ('删除未缴费订单','核价后72小时未支付，系统自动取消')))
                OR (NOT EXISTS (SELECT 1 FROM edu_attendance_membership m WHERE m.student_id=st.student_id
                        AND m.source='OFFLINE' AND m.enrollment_id IS NULL)
                    AND (st.parent_id IS NOT NULL
                        OR EXISTS (SELECT 1 FROM edu_attendance_membership m WHERE m.student_id=st.student_id)
                        OR EXISTS (SELECT 1 FROM edu_class_sign_in r WHERE r.student_id=st.student_id AND r.del_flag='0')))
            )
            """;
    }

    public static String deletableSql(String student,String parent) {
        String id=student+".student_id";
        return "(COALESCE(TRIM("+parent+".phonenumber),'')=''"
            +" AND NOT EXISTS(SELECT 1 FROM edu_student_lesson_account a WHERE a.student_id="+id+")"
            +" AND NOT EXISTS(SELECT 1 FROM edu_enrollment e WHERE e.student_id="+id+")"
            +" AND NOT EXISTS(SELECT 1 FROM edu_class_sign_in r WHERE r.student_id="+id+" AND r.del_flag='0')"
            +" AND NOT EXISTS(SELECT 1 FROM edu_attendance_membership m WHERE m.student_id="+id+" AND (m.end_lesson IS NULL OR m.end_lesson>=m.start_lesson))"
            +" AND NOT EXISTS(SELECT 1 FROM edu_attendance_lesson_guest g WHERE g.student_id="+id+"))";
    }

    public Map<String,Object> delete(long studentId,long actor) {
        tuitionStaff(db,actor);
        for(int retry=0;;retry++) {
            var before=db.one("SELECT parent_id FROM edu_student WHERE student_id=?",studentId);
            try {
                return db.transactions().execute(tx->{
                    // Parent -> student matches child management's lock order; binding changes are rechecked.
                    var parents=before.get("parentId")==null?java.util.List.<Map<String,Object>>of():
                        db.rows("SELECT phonenumber FROM sys_user WHERE user_id=? FOR UPDATE",before.get("parentId"));
                    var student=db.one("SELECT parent_id,del_flag FROM edu_student WHERE student_id=? FOR UPDATE",studentId);
                    require(Objects.equals(before.get("parentId"),student.get("parentId")),"档案已更新，请刷新后重试");
                    if("2".equals(str(student,"delFlag")))return Map.of("studentId",String.valueOf(studentId),"deleted",true);
                    require(parents.stream().allMatch(p->str(p,"phonenumber").isBlank()),"已有家长手机号，不能删除档案");
                    require(db.rows("SELECT account_id FROM edu_student_lesson_account WHERE student_id=? FOR UPDATE",studentId).isEmpty(),"已有课次账户，请先核对账户及历史记录");
                    require(db.rows("SELECT enrollment_id FROM edu_enrollment WHERE student_id=? FOR UPDATE",studentId).isEmpty(),"已有报名或历史订单，不能删除档案");
                    require(db.rows("SELECT sign_in_id FROM edu_class_sign_in WHERE student_id=? AND del_flag='0' FOR UPDATE",studentId).isEmpty(),"已有考勤记录，不能删除档案");
                    require(db.rows("SELECT membership_id FROM edu_attendance_membership WHERE student_id=? AND (end_lesson IS NULL OR end_lesson>=start_lesson) FOR UPDATE",studentId).isEmpty(),"仍有有效在班名单，请先核对并移出");
                    require(db.rows("SELECT guest_id FROM edu_attendance_lesson_guest WHERE student_id=? FOR UPDATE",studentId).isEmpty(),"仍有试听或临时调课名单，请先核对并移出");
                    String operator=str(db.one("SELECT user_name FROM sys_user WHERE user_id=?",actor),"userName");
                    db.jdbc().update("UPDATE edu_student SET del_flag='2',update_by=?,update_time=CURRENT_TIMESTAMP(3) WHERE student_id=?",operator,studentId);
                    return Map.of("studentId",String.valueOf(studentId),"deleted",true);
                });
            } catch(PessimisticLockingFailureException busy) {
                if(retry>=2)throw new ServiceException("档案正在处理，请刷新后重试");
            }
        }
    }
}
