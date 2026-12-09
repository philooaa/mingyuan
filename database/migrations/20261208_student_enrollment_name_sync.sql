-- Back up before applying. DDL is not transactional in MySQL; apply with writes paused.
-- Keep audited course transfers and all financial protections. Only a canonical, identity-preserving rename is allowed.
-- Prerequisite: 20261103_enrollment_transfer.sql and the child-account/student migrations.
DELIMITER $$
DROP TRIGGER IF EXISTS tuition_bill_guard$$
CREATE TRIGGER tuition_bill_guard BEFORE UPDATE ON edu_enrollment FOR EACH ROW
BEGIN
DECLARE transfer BIGINT DEFAULT NULL;
IF NOT(OLD.schedule_id<=>NEW.schedule_id) THEN
 SELECT MAX(x.transfer_id) INTO transfer FROM edu_enrollment_transfer x
 JOIN sys_user u ON u.user_id=x.operator_id AND u.status='0' AND u.del_flag='0'
 WHERE x.enrollment_id=OLD.enrollment_id AND x.from_schedule_id=OLD.schedule_id AND x.to_schedule_id=NEW.schedule_id
   AND x.connection_id=CONNECTION_ID() AND x.applied_at IS NULL
   AND x.create_time>=DATE_SUB(NOW(),INTERVAL 1 MINUTE)
   AND EXISTS(SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id
       WHERE ur.user_id=u.user_id AND r.role_key IN ('admin','business_admin','education') AND r.status='0' AND r.del_flag='0');
 IF transfer IS NULL OR OLD.class_date IS NOT NULL OR NOT(OLD.class_date<=>NEW.class_date)
   OR OLD.enrollment_status NOT IN ('0','1','待确认','已确认','报名成功')
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Use the audited staff enrollment transfer'; END IF;
 UPDATE edu_enrollment_transfer SET applied_at=NOW() WHERE transfer_id=transfer;
END IF;
IF EXISTS(SELECT 1 FROM edu_tuition_payment WHERE enrollment_id=OLD.enrollment_id) THEN
 IF NOT(OLD.parent_id<=>NEW.parent_id) OR NOT(OLD.enrollment_code<=>NEW.enrollment_code) OR NOT(OLD.finance_mode<=>NEW.finance_mode) OR NOT(OLD.del_flag<=>NEW.del_flag) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Financial enrollment ownership and mode are immutable'; END IF;
 IF NOT(OLD.student_name<=>NEW.student_name) AND (
   NOT(OLD.student_id<=>NEW.student_id) OR NOT(OLD.lesson_account_id<=>NEW.lesson_account_id)
   OR NOT EXISTS(SELECT 1 FROM edu_student st
     WHERE st.student_id=COALESCE(OLD.student_id,
       (SELECT a.student_id FROM edu_student_lesson_account a WHERE a.account_id=OLD.lesson_account_id AND a.parent_id=OLD.parent_id))
       AND st.parent_id=OLD.parent_id AND st.del_flag='0' AND st.student_name=NEW.student_name)
 ) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Rename the linked student profile before synchronizing tuition bills'; END IF;
 IF EXISTS(SELECT 1 FROM edu_tuition_payment WHERE enrollment_id=OLD.enrollment_id AND payment_status='SUCCESS') AND (NOT(OLD.original_amount<=>NEW.original_amount) OR NOT(OLD.discount_amount<=>NEW.discount_amount) OR NOT(OLD.payable_amount<=>NEW.payable_amount) OR NOT(OLD.user_coupon_id<=>NEW.user_coupon_id) OR NOT(OLD.fee_title_snapshot<=>NEW.fee_title_snapshot) OR NOT(OLD.campus_name_snapshot<=>NEW.campus_name_snapshot) OR NOT(OLD.history_verification_snapshot<=>NEW.history_verification_snapshot)) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Successful tuition bill snapshot is immutable'; END IF;
END IF;
END$$
DELIMITER ;

-- Back up first. Refresh registration names using stable student/account IDs only.
-- Includes cancelled/deleted enrollment history; leaves payments, receipts and attendance untouched.
START TRANSACTION;
UPDATE edu_enrollment e
LEFT JOIN edu_student_lesson_account a ON a.account_id=e.lesson_account_id AND a.parent_id=e.parent_id
JOIN edu_student st ON st.student_id=COALESCE(e.student_id,a.student_id) AND st.parent_id=e.parent_id AND st.del_flag='0'
SET e.student_name=st.student_name,e.update_by='student-name-sync',e.update_time=NOW()
WHERE NOT(e.student_name <=> st.student_name)
  AND CHAR_LENGTH(TRIM(st.student_name)) BETWEEN 1 AND 30;
COMMIT;
