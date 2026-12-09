package com.ruoyi.system.service;

import java.util.Map;
import java.util.Objects;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.shop.ShopRepository;
import org.springframework.dao.DuplicateKeyException;

/** Rename a stable student identity without inferring identity from a display name. */
public final class StudentNameSync {
    private StudentNameSync() {}

    public static String name(String value) {
        if (value == null || value.trim().isEmpty() || value.trim().length() > 30)
            throw new ServiceException("请填写30字以内的学生姓名");
        return value.trim();
    }

    private static Long id(Object value) { return value == null ? null : Long.valueOf(value.toString()); }

    /** Lock parent, account and student before the caller locks the enrollment row. */
    public static Long lockEnrollmentChild(ShopRepository db, Map<String,Object> enrollment) {
        Long student = id(enrollment.get("studentId")), accountId = id(enrollment.get("lessonAccountId"));
        if (student == null && accountId == null) return null;
        Long parent = id(enrollment.get("parentId"));
        if (parent == null) throw new ServiceException("请先核对报名关联的家长和孩子");
        db.one("SELECT user_id FROM sys_user WHERE user_id=? FOR UPDATE",parent);
        if (accountId != null) {
            var account = db.one("SELECT student_id FROM edu_student_lesson_account WHERE account_id=? AND parent_id=? FOR UPDATE",accountId,parent);
            Long accountStudent = id(account.get("studentId"));
            if (student != null && !Objects.equals(student,accountStudent))
                throw new ServiceException("报名与孩子账户的关联不一致，请先核对");
            student = accountStudent;
        }
        if (student == null) throw new ServiceException("请先核对报名关联的孩子");
        db.one("SELECT student_id FROM edu_student WHERE student_id=? AND parent_id=? AND del_flag='0' FOR UPDATE",student,parent);
        return student;
    }

    /** Caller owns the student lock and transaction. Account creation payloads stay immutable for retries. */
    public static void rename(ShopRepository db, Long student, Long parent, String value) {
        String normalized = name(value), actor = SecurityUtils.getUsername();
        db.one("SELECT student_id FROM edu_student WHERE student_id=? AND parent_id=? AND del_flag='0' FOR UPDATE",student,parent);
        db.jdbc().update("UPDATE edu_student SET student_name=?,update_by=?,update_time=NOW() WHERE student_id=? AND parent_id=?",
                normalized,actor,student,parent);
        try {
            // Include cancelled/deleted history and cart bills. Explicit student IDs take precedence.
            db.jdbc().update("UPDATE edu_enrollment e LEFT JOIN edu_student_lesson_account a ON a.account_id=e.lesson_account_id AND a.parent_id=e.parent_id "
                    + "SET e.student_name=?,e.update_by=?,e.update_time=NOW() WHERE e.parent_id=? "
                    + "AND (e.student_id=? OR (e.student_id IS NULL AND a.student_id=?)) AND NOT(e.student_name <=> ?)",
                    normalized,actor,parent,student,student,normalized);
        } catch (DuplicateKeyException collision) {
            throw new ServiceException("该姓名与历史报名冲突，请先核对学生关联");
        }
    }
}
