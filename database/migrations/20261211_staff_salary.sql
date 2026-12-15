-- 综合岗（教务）薪资独立保存，不迁移或改写教师工资和账号数据。可重复执行。
CREATE TABLE IF NOT EXISTS edu_staff_salary_config (
  user_id BIGINT NOT NULL PRIMARY KEY,
  base_salary DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '月底薪（元）',
  version INT NOT NULL DEFAULT 1,
  create_by VARCHAR(64) NOT NULL DEFAULT '',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_by VARCHAR(64) NOT NULL DEFAULT '',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='综合岗薪资标准';

CREATE TABLE IF NOT EXISTS edu_staff_salary_record (
  record_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  salary_month CHAR(7) NOT NULL,
  base_salary DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '保存时底薪快照',
  commission_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '当月提成金额，非比例',
  total_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  version INT NOT NULL DEFAULT 1,
  create_by VARCHAR(64) NOT NULL DEFAULT '',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_by VARCHAR(64) NOT NULL DEFAULT '',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_staff_month (user_id, salary_month),
  KEY idx_staff_salary_month (salary_month)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='综合岗月工资';
