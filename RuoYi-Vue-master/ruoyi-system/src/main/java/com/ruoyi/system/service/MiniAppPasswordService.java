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
    public static final String INITIAL_PASSWORD = "12341234";
    private static final String MINI_ROLES = "'parent','teacher','education','business_admin','admin'";
    private static final Set<String> STAFF_ROLES=Set.of("admin","business_admin","education");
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
    /** 旧账号首次使用、以及之后快捷注册的账号，都只初始化一次。 */
    public void initialize(Long userId) {
        if (db.rows("SELECT user_id FROM edu_miniapp_password WHERE user_id=?", userId).isEmpty())
            db.jdbc().update("INSERT IGNORE INTO edu_miniapp_password(user_id,password_hash) VALUES(?,?)",
                    userId, SecurityUtils.encryptPassword(INITIAL_PASSWORD));
    }
    private Map<String,Object> credential(Long userId, boolean lock) {
        initialize(userId);
        return db.one("SELECT password_hash,changed_at,version FROM edu_miniapp_password WHERE user_id=?" + (lock ? " FOR UPDATE" : ""), userId);
    }
    public boolean matches(Long userId, String password) {
        if (password == null || !password.matches("[0-9]{6,72}")) return false;
        return SecurityUtils.matchesPassword(password, String.valueOf(credential(userId, false).get("passwordHash")));
    }
    public Map<String,Object> status() {
        Long userId = SecurityUtils.getUserId();eligible(userId, true);
        return Map.of("needsPasswordChange", credential(userId, false).get("changedAt") == null);
    }
    @Transactional(rollbackFor=Exception.class)
    public void change(String oldPassword, String newPassword) {
        Long userId = SecurityUtils.getUserId();eligible(userId, true);validatePassword(newPassword);
        var row = credential(userId, true);
        if (oldPassword == null || !oldPassword.matches("[0-9]{6,72}")
                || !SecurityUtils.matchesPassword(oldPassword, row.get("passwordHash").toString()))
            throw new ServiceException("原小程序密码错误");
        if (INITIAL_PASSWORD.equals(newPassword) || SecurityUtils.matchesPassword(newPassword, row.get("passwordHash").toString()))
            throw new ServiceException("新密码不能与原密码或初始密码相同");
        db.jdbc().update("UPDATE edu_miniapp_password SET password_hash=?,changed_at=NOW(),version=version+1,updated_by=?,update_time=NOW() WHERE user_id=?",
                SecurityUtils.encryptPassword(newPassword), userId, userId);
    }
    /** Returns whether this staff member may manage every miniapp identity. */
    private boolean staff() {
        Long actor = SecurityUtils.getUserId();eligible(actor, true);
        var roles=db.rows("SELECT r.role_key FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id "
                + "WHERE ur.user_id=? AND r.status='0' AND r.del_flag='0'",actor).stream().map(row->String.valueOf(row.get("roleKey"))).toList();
        if(SecurityUtils.isAdmin(actor)||roles.contains("admin")||roles.contains("business_admin"))return true;
        if(roles.contains("education"))return false;
        throw new ServiceException("仅教务或管理员可管理小程序密码");
    }
    @Transactional(rollbackFor=Exception.class)
    public void reset(Long userId, String newPassword) {
        boolean administrator=staff();
        eligible(userId, false);
        db.one("SELECT user_id FROM sys_user WHERE user_id=? AND del_flag='0' FOR UPDATE",userId);
        if(!administrator){
            // Current role reads prevent stale sessions and multi-role accounts from bypassing the boundary.
            var roles=db.rows("SELECT r.role_key,r.status FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=? AND r.del_flag='0' FOR UPDATE",userId);
            boolean ordinary=roles.stream().anyMatch(r->"0".equals(String.valueOf(r.get("status")))&&Set.of("parent","teacher").contains(String.valueOf(r.get("roleKey"))));
            boolean privileged=roles.stream().anyMatch(r->STAFF_ROLES.contains(String.valueOf(r.get("roleKey"))));
            if(SecurityUtils.isAdmin(userId)||!ordinary||privileged)throw new ServiceException("教务只能修改家长和老师的小程序密码，不能修改教务或管理员密码");
        }
        validatePassword(newPassword);credential(userId, true);
        // 他人代设密码不算用户本人已改密，下一次登录仍提醒。
        db.jdbc().update("UPDATE edu_miniapp_password SET password_hash=?,changed_at=NULL,version=version+1,updated_by=?,update_time=NOW() WHERE user_id=?",
                SecurityUtils.encryptPassword(newPassword), SecurityUtils.getUserId(), userId);
    }
    public Map<String,Object> users(String keyword, int pageNum, int pageSize) {
        boolean administrator=staff();String search = keyword == null ? "" : keyword.trim();
        if (search.length() > 100) throw new ServiceException("搜索内容过长");
        int size = Math.max(1, Math.min(50, pageSize)), page = Math.max(1, Math.min(100000, pageNum));
        String where = " FROM sys_user u WHERE u.del_flag='0' "
                + "AND EXISTS(SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id "
                + "AND r.role_key IN (" + MINI_ROLES + ") AND r.status='0' AND r.del_flag='0') "
                + (administrator?"":"AND u.user_id<>1 AND EXISTS(SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id AND r.role_key IN ('parent','teacher') AND r.status='0' AND r.del_flag='0') AND NOT EXISTS(SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id AND r.role_key IN ('admin','business_admin','education') AND r.del_flag='0') ")
                + "AND (?='' OR u.user_name LIKE ? OR u.nick_name LIKE ? OR u.phonenumber LIKE ?)";
        Object[] args = {search, "%"+search+"%", "%"+search+"%", "%"+search+"%"};
        Long total = db.jdbc().queryForObject("SELECT COUNT(*)" + where, Long.class, args);
        var parameters = new ArrayList<Object>(Arrays.asList(args));parameters.add(size);parameters.add((page-1)*size);
        var rows = db.rows("SELECT u.user_id,u.user_name,u.nick_name,u.phonenumber,u.status,"
                + "(SELECT GROUP_CONCAT(DISTINCT r.role_name ORDER BY r.role_id SEPARATOR '、') FROM sys_user_role ur "
                + "JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id AND r.role_key IN (" + MINI_ROLES + ") AND r.status='0' AND r.del_flag='0') AS role_names"
                + where + " ORDER BY u.user_id DESC LIMIT ? OFFSET ?", parameters.toArray());
        return Map.of("rows", rows, "total", total == null ? 0 : total,"canManageAll",administrator);
    }
}
