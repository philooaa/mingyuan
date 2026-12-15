package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.service.StaffSalaryService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/miniapp/admin/staff-salary")
@PreAuthorize("@ss.hasRole('admin')")
public class MiniAppStaffSalaryController {
    private final StaffSalaryService service;
    public MiniAppStaffSalaryController(StaffSalaryService service) {this.service=service;}
    @GetMapping("/people")
    @PreAuthorize("@ss.hasRole('admin') and @ss.hasPermi('system:salaryConfig:list')")
    public AjaxResult people() {return AjaxResult.success(service.people());}
    @PutMapping("/config/{userId}")
    @PreAuthorize("@ss.hasRole('admin') and @ss.hasPermi('system:salaryConfig:list') and @ss.hasPermi('system:salaryConfig:edit')")
    @Log(title="综合岗底薪标准",businessType=BusinessType.UPDATE)
    public AjaxResult config(@PathVariable long userId,@RequestBody StaffSalaryService.ConfigEdit body) {
        if(body!=null && body.expectedVersion()==null && !SecurityUtils.hasPermi("system:salaryConfig:add"))throw new com.ruoyi.common.exception.ServiceException("没有新增薪资标准权限");
        return AjaxResult.success(service.saveConfig(userId,body,SecurityUtils.getUsername()));
    }
    @GetMapping("/months")
    @PreAuthorize("@ss.hasRole('admin') and @ss.hasPermi('system:finance:list') and @ss.hasPermi('system:salaryRecord:list')")
    public AjaxResult months(@RequestParam String salaryMonth) {return AjaxResult.success(service.salaries(salaryMonth));}
    @PutMapping("/months/{userId}")
    @PreAuthorize("@ss.hasRole('admin') and @ss.hasPermi('system:finance:list') and @ss.hasPermi('system:salaryRecord:list') and @ss.hasPermi('system:salaryRecord:edit')")
    @Log(title="综合岗月提成与工资",businessType=BusinessType.UPDATE)
    public AjaxResult saveMonth(@PathVariable long userId,@RequestParam String salaryMonth,@RequestBody StaffSalaryService.MonthEdit body) {
        if(body!=null && body.expectedVersion()==null && !SecurityUtils.hasPermi("system:salaryRecord:add"))throw new com.ruoyi.common.exception.ServiceException("没有新增工资权限");
        return AjaxResult.success(service.saveMonth(userId,salaryMonth,body,SecurityUtils.getUsername()));
    }
}
