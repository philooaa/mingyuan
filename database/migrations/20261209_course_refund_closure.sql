-- Back up before applying. Additive only: existing refunds and financial facts are retained.
-- Prerequisite: tuition finance, offline refunds and attendance membership migrations.
CREATE TABLE IF NOT EXISTS edu_course_refund (
 course_refund_id BIGINT PRIMARY KEY AUTO_INCREMENT,
 refund_no VARCHAR(64) NOT NULL UNIQUE,
 enrollment_id BIGINT NOT NULL,
 bill_enrollment_id BIGINT NOT NULL,
 schedule_id BIGINT NOT NULL,
 parent_id BIGINT NOT NULL,
 student_id BIGINT NULL,
 student_name VARCHAR(64) NOT NULL,
 course_name VARCHAR(100) NOT NULL,
 amount DECIMAL(10,2) NOT NULL,
 refund_status VARCHAR(24) NOT NULL DEFAULT 'WAIT_ADMIN',
 reason VARCHAR(500) NOT NULL,
 applicant_id BIGINT NOT NULL,
 admin_id BIGINT NULL,
 admin_time DATETIME NULL,
 admin_remark VARCHAR(500) NULL,
 archive_by BIGINT NULL,
 archive_time DATETIME NULL,
 archive_remark VARCHAR(500) NULL,
 evidence_keys LONGTEXT NULL,
 version INT NOT NULL DEFAULT 0,
 idempotency_key VARCHAR(64) NOT NULL,
 request_hash VARCHAR(64) NOT NULL,
 create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 active_enrollment_id BIGINT GENERATED ALWAYS AS (CASE WHEN refund_status IN ('WAIT_ADMIN','WAIT_ARCHIVE') THEN enrollment_id END) STORED,
 UNIQUE KEY uq_course_refund_intent(applicant_id,idempotency_key),
 UNIQUE KEY uq_course_refund_active(active_enrollment_id),
 KEY idx_course_refund_bill(bill_enrollment_id,refund_status),
 KEY idx_course_refund_parent(parent_id),
 CONSTRAINT ck_course_refund_amount CHECK(amount>0),
 CONSTRAINT ck_course_refund_stage CHECK(refund_status IN ('WAIT_ADMIN','WAIT_ARCHIVE','SUCCESS','REJECTED')),
 CONSTRAINT ck_course_refund_approval CHECK(refund_status NOT IN ('WAIT_ARCHIVE','SUCCESS') OR (admin_id IS NOT NULL AND admin_time IS NOT NULL)),
 CONSTRAINT ck_course_refund_archive CHECK(refund_status<>'SUCCESS' OR (archive_by IS NOT NULL AND archive_time IS NOT NULL AND evidence_keys IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS edu_course_refund_payment (
 allocation_id BIGINT PRIMARY KEY AUTO_INCREMENT,
 course_refund_id BIGINT NOT NULL,
 payment_id BIGINT NOT NULL,
 amount DECIMAL(10,2) NOT NULL,
 finance_refund_id BIGINT NULL,
 UNIQUE KEY uq_course_refund_payment(course_refund_id,payment_id),
 UNIQUE KEY uq_course_refund_financial_record(finance_refund_id),
 KEY idx_course_refund_payment(payment_id),
 CONSTRAINT ck_course_refund_allocation CHECK(amount>0),
 CONSTRAINT fk_course_refund_allocation FOREIGN KEY(course_refund_id) REFERENCES edu_course_refund(course_refund_id),
 CONSTRAINT fk_course_refund_payment FOREIGN KEY(payment_id) REFERENCES edu_tuition_payment(payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO sys_menu(menu_name,parent_id,path,menu_type,perms,create_by,create_time)
 SELECT '教务退费归档',menu_id,'#','F','system:tuitionRefund:archive','SYSTEM',NOW() FROM sys_menu
 WHERE perms='system:tuitionRefund:list' AND NOT EXISTS(SELECT 1 FROM sys_menu WHERE perms='system:tuitionRefund:archive');
INSERT INTO sys_role_menu(role_id,menu_id)
 SELECT r.role_id,m.menu_id FROM sys_role r JOIN sys_menu m ON m.perms='system:tuitionRefund:archive'
 WHERE r.role_key IN ('admin','education') AND r.status='0' AND r.del_flag='0'
 AND NOT EXISTS(SELECT 1 FROM sys_role_menu x WHERE x.role_id=r.role_id AND x.menu_id=m.menu_id);
