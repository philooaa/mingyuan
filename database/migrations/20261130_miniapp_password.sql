-- 小程序独立密码；不得读写 sys_user.password。默认不设置密码，必须手机号登录后自行设置或由有权限的工作人员代设。
CREATE TABLE IF NOT EXISTS edu_miniapp_password (
 user_id BIGINT NOT NULL PRIMARY KEY,
 password_hash VARCHAR(100) NULL DEFAULT NULL,
 password_set TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否明确设置过密码',
 changed_at DATETIME NULL COMMENT '本人修改时间；NULL表示每次登录应提醒',
 version BIGINT NOT NULL DEFAULT 0,
 updated_by BIGINT NULL,
 create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

SET @password_parent=(SELECT menu_id FROM sys_menu WHERE menu_name='教务工具' AND menu_type='M' ORDER BY menu_id LIMIT 1);
SET @password_parent=COALESCE(@password_parent,(SELECT parent_id FROM sys_menu WHERE component IN ('system/schedule/index','system/timetable/index') ORDER BY menu_id LIMIT 1),0);
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time,remark)
SELECT '小程序密码管理',@password_parent,25,'miniappPassword','system/miniappPassword/index',1,0,'C','0','0','miniapp:password:list','password','admin',NOW(),'仅管理小程序密码，不修改网页登录密码'
WHERE NOT EXISTS(SELECT 1 FROM sys_menu WHERE component='system/miniappPassword/index');
SET @password_menu=(SELECT menu_id FROM sys_menu WHERE component='system/miniappPassword/index' ORDER BY menu_id LIMIT 1);
INSERT IGNORE INTO sys_role_menu(role_id,menu_id)
SELECT role_id,@password_menu FROM sys_role WHERE role_key IN ('admin','business_admin','education') AND del_flag='0' AND @password_menu IS NOT NULL;
