package com.ruoyi.system.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.system.service.MiniAppPasswordService;

@RestController
public class MiniAppPasswordController {
    private final MiniAppPasswordService passwords;
    public MiniAppPasswordController(MiniAppPasswordService passwords) { this.passwords = passwords; }
    public record ChangeRequest(String oldPassword, String newPassword) {}
    public record ResetRequest(String newPassword) {}
    @GetMapping("/miniapp/account/password")
    public AjaxResult status() { return AjaxResult.success(passwords.status()); }
    @PutMapping("/miniapp/account/password")
    @Log(title="修改本人小程序密码", businessType=BusinessType.UPDATE)
    public AjaxResult change(@RequestBody ChangeRequest body) { passwords.change(body.oldPassword(), body.newPassword());return AjaxResult.success(); }
    @PreAuthorize("@ss.hasAnyRoles('admin,education,business_admin')")
    @GetMapping({"/miniapp/admin/password-users", "/system/miniappPassword/users"})
    public AjaxResult users(@RequestParam(defaultValue="") String keyword, @RequestParam(defaultValue="1") int pageNum,
            @RequestParam(defaultValue="20") int pageSize) { return AjaxResult.success(passwords.users(keyword, pageNum, pageSize)); }
    @PreAuthorize("@ss.hasAnyRoles('admin,education,business_admin')")
    @PutMapping({"/miniapp/admin/password-users/{userId}", "/system/miniappPassword/users/{userId}"})
    @Log(title="管理用户小程序密码", businessType=BusinessType.UPDATE)
    public AjaxResult reset(@PathVariable Long userId, @RequestBody ResetRequest body) { passwords.reset(userId, body.newPassword());return AjaxResult.success(); }
}
