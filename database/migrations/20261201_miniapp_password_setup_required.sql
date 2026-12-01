-- 发布前备份并暂停旧后端。首次执行清空全部小程序密码；不修改网页密码。
-- password_set 是一次性切换标记：重复执行保留切换后本人／工作人员明确设置的密码。
CREATE TABLE IF NOT EXISTS edu_miniapp_password (
 user_id BIGINT NOT NULL PRIMARY KEY,
 password_hash VARCHAR(100) NULL DEFAULT NULL,
 password_set TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否明确设置过密码',
 changed_at DATETIME NULL,
 version BIGINT NOT NULL DEFAULT 0,
 updated_by BIGINT NULL,
 create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
SET @password_flag_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='edu_miniapp_password' AND column_name='password_set');
SET @password_flag_sql=IF(@password_flag_exists=0,'ALTER TABLE edu_miniapp_password ADD COLUMN password_set TINYINT(1) NOT NULL DEFAULT 0 COMMENT "是否明确设置过密码"','SELECT 1');
PREPARE password_flag_stmt FROM @password_flag_sql;
EXECUTE password_flag_stmt;
DEALLOCATE PREPARE password_flag_stmt;
ALTER TABLE edu_miniapp_password MODIFY COLUMN password_hash VARCHAR(100) NULL DEFAULT NULL;
UPDATE edu_miniapp_password SET password_hash=NULL,changed_at=NULL,updated_by=NULL,version=version+1,update_time=NOW()
 WHERE password_set=0 AND (password_hash IS NOT NULL OR changed_at IS NOT NULL OR updated_by IS NOT NULL);
