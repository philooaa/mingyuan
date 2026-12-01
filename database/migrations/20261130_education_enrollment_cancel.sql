-- 授予教务现有的取消报名权限，保留订单和财务历史。
INSERT IGNORE INTO sys_role_menu(role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON m.perms = 'system:enrollment:remove' AND m.status = '0'
WHERE r.role_key = 'education' AND r.status = '0' AND r.del_flag = '0';
