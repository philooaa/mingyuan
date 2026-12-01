package com.ruoyi.system.service;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.shop.ShopRepository;

/** 小程序独立凭据，始终不读写 sys_user.password。 */
@Service
public class MiniAppPasswordService {
    private static final String MINI_ROLES = "'parent','teacher','education','business_admin','admin'";
    private enum ManagementScope {
        ROOT(Set.of()), ADMIN(Set.of("admin")), BUSINESS(Set.of("admin","business_admin")),
        EDUCATION(Set.of("admin","business_admin","education"));

        final Set<String> blockedRoles;
        ManagementScope(Set<String> blockedRoles) { this.blockedRoles=blockedRoles; }
    }
    private final ShopRepository db;
    public MiniAppPasswordService(ShopRepository db) { this.db = db; }

    public static void validatePassword(String password) {
        if (password == null || !password.matches("[0-9]{6,72}"))
            throw new ServiceException("密码须为6位及以上数字，最长72位");
    }
    private void eligible(Long userId, boolean active) {
        if (userId == null || db.rows("SELECT u.user_id FROM sys_user u WHERE u.user_id=? AND u.del_flag='0' "
                + (active ? "AND u.status='0' " : "")
                + "AND EXISTS(SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id "
                + "WHERE ur.user_id=u.user_id AND r.role_key IN (" + MINI_ROLES + ") AND r.status='0' AND r.del_flag='0')", userId).isEmpty())
            throw new ServiceException("用户不存在、已停用或未分配小程序身份");
    }
    private Map<String,Object> credential(Long userId, boolean lock) {
        var rows = db.rows("SELECT password_hash,password_set,changed_at,version FROM edu_miniapp_password WHERE user_id=?" + (lock ? " FOR UPDATE" : ""), userId);
        return rows.isEmpty() ? Collections.emptyMap() : rows.get(0);
    }
    private boolean configured(Map<String,Object> row) {
        return row != null && Set.of("1","true").contains(String.valueOf(row.get("passwordSet")))
                && row.get("passwordHash") != null && !row.get("passwordHash").toString().isBlank();
    }
    private boolean phoneVerified() {
        return Boolean.TRUE.equals(SecurityUtils.getLoginUser().getMiniappPhoneVerified());
    }
    public boolean matches(Long userId, String password) {
        if (password == null || !password.matches("[0-9]{6,72}")) return false;
        var row = credential(userId, false);
        return configured(row) && SecurityUtils.matchesPassword(password, row.get("passwordHash").toString());
    }
    public Map<String,Object> status() {
        Long userId = SecurityUtils.getUserId();eligible(userId, true);
        var row = credential(userId, false);boolean set = configured(row);
        return Map.of("passwordSet",set,"needsPasswordChange",!set || row.get("changedAt") == null,
                "canSetPassword",set || phoneVerified());
    }
    @Transactional(rollbackFor=Exception.class)
    public void change(String oldPassword, String newPassword) {
        Long userId = SecurityUtils.getUserId();eligible(userId, true);validatePassword(newPassword);
        // Serialize first setup and staff resets, including when no credential row exists yet.
        db.one("SELECT user_id FROM sys_user WHERE user_id=? AND del_flag='0' FOR UPDATE",userId);
        var row = credential(userId, true);
        if (configured(row)) {
            if (oldPassword == null || !oldPassword.matches("[0-9]{6,72}")
                    || !SecurityUtils.matchesPassword(oldPassword, row.get("passwordHash").toString()))
                throw new ServiceException("原小程序密码错误");
            if (SecurityUtils.matchesPassword(newPassword, row.get("passwordHash").toString()))
                throw new ServiceException("新密码不能与原密码相同");
        } else if (!phoneVerified()) {
            throw new ServiceException("请先通过手机号快捷登录，再设置小程序密码");
        }
        saveCredential(userId,newPassword,true);
    }
    private void saveCredential(Long userId,String password,boolean self) {
        db.jdbc().update("INSERT INTO edu_miniapp_password(user_id,password_hash,password_set,changed_at,version,updated_by) VALUES(?,?,1,"
                + (self?"NOW()":"NULL") + ",1,?) ON DUPLICATE KEY UPDATE password_hash=VALUES(password_hash),password_set=1,changed_at=VALUES(changed_at),version=version+1,updated_by=VALUES(updated_by),update_time=NOW()",
                userId,SecurityUtils.encryptPassword(password),SecurityUtils.getUserId());
    }
    private ManagementScope staff() {
        Long actor = SecurityUtils.getUserId();eligible(actor, true);
        var roles=db.rows("SELECT r.role_key FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id "
                + "WHERE ur.user_id=? AND r.status='0' AND r.del_flag='0'",actor).stream().map(row->String.valueOf(row.get("roleKey"))).toList();
        if(SecurityUtils.isAdmin(actor))return ManagementScope.ROOT;
        if(roles.contains("admin"))return ManagementScope.ADMIN;
        if(roles.contains("business_admin"))return ManagementScope.BUSINESS;
        if(roles.contains("education"))return ManagementScope.EDUCATION;
        throw new ServiceException("仅教务或管理员可管理小程序密码");
    }
    @Transactional(rollbackFor=Exception.class)
    public void reset(Long userId, String newPassword) {
        var scope=staff();
        if(SecurityUtils.isAdmin(userId))throw new ServiceException("超级管理员请通过本人入口设置小程序密码");
        eligible(userId, false);
        db.one("SELECT user_id FROM sys_user WHERE user_id=? AND del_flag='0' FOR UPDATE",userId);
        if(!scope.blockedRoles.isEmpty()){
            // Current role reads prevent stale sessions and multi-role accounts from bypassing the boundary.
            var roles=db.rows("SELECT r.role_key,r.status FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=? AND r.del_flag='0' FOR UPDATE",userId);
            boolean protectedRole=roles.stream().anyMatch(r->scope.blockedRoles.contains(String.valueOf(r.get("roleKey"))));
            if(protectedRole)throw new ServiceException("只能代设权限低于自己的账号密码");
            if(scope==ManagementScope.EDUCATION && roles.stream().noneMatch(r->"0".equals(String.valueOf(r.get("status")))
                    && Set.of("parent","teacher").contains(String.valueOf(r.get("roleKey")))))
                throw new ServiceException("教务只能代设家长和老师的小程序密码");
        }
        validatePassword(newPassword);
        // 代设即启用密码登录；用户下次登录仍可选择本人改密。
        saveCredential(userId,newPassword,false);
    }
    public Map<String,Object> users(String keyword, int pageNum, int pageSize) {
        var scope=staff();String search = keyword == null ? "" : keyword.trim();
        if (search.length() > 100) throw new ServiceException("搜索内容过长");
        int size = Math.max(1, Math.min(50, pageSize)), page = Math.max(1, Math.min(100000, pageNum));
        String where = " FROM sys_user u WHERE u.del_flag='0' AND u.user_id<>1 "
                + "AND EXISTS(SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id "
                + "AND r.role_key IN (" + MINI_ROLES + ") AND r.status='0' AND r.del_flag='0') "
                + (scope==ManagementScope.EDUCATION
                   ? "AND EXISTS(SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id AND r.role_key IN ('parent','teacher') AND r.status='0' AND r.del_flag='0') " : "")
                + (scope.blockedRoles.isEmpty() ? ""
                   : "AND NOT EXISTS(SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id AND r.role_key IN ('"
                     + String.join("','",scope.blockedRoles) + "') AND r.del_flag='0') ")
                + "AND (?='' OR u.user_name LIKE ? OR u.nick_name LIKE ? OR u.phonenumber LIKE ?)";
        Object[] args = {search, "%"+search+"%", "%"+search+"%", "%"+search+"%"};
        Long total = db.jdbc().queryForObject("SELECT COUNT(*)" + where, Long.class, args);
        var parameters = new ArrayList<Object>(Arrays.asList(args));parameters.add(size);parameters.add((page-1)*size);
        var rows = db.rows("SELECT u.user_id,u.user_name,u.nick_name,u.phonenumber,u.status,"
                + "(SELECT GROUP_CONCAT(DISTINCT r.role_name ORDER BY r.role_id SEPARATOR '、') FROM sys_user_role ur "
                + "JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id AND r.role_key IN (" + MINI_ROLES + ") AND r.status='0' AND r.del_flag='0') AS role_names"
                + where + " ORDER BY u.user_id DESC LIMIT ? OFFSET ?", parameters.toArray());
        return Map.of("rows", rows, "total", total == null ? 0 : total,"canManageAll",scope==ManagementScope.ROOT);
    }
}
