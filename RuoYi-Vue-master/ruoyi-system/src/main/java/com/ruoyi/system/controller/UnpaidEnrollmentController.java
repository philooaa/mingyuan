package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.finance.UnpaidEnrollmentService;
import com.ruoyi.system.finance.TuitionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
public class UnpaidEnrollmentController {
    private final UnpaidEnrollmentService unpaid;
    private final TuitionService tuition;
    public UnpaidEnrollmentController(UnpaidEnrollmentService unpaid,TuitionService tuition){this.unpaid=unpaid;this.tuition=tuition;}
    @DeleteMapping({"/system/tuition/{id}/unpaid","/miniapp/admin/enrollment/{id}/unpaid"})
    @PreAuthorize("@ss.hasAnyRoles('admin,business_admin,education') and (@ss.hasPermi('system:enrollment:remove') or @ss.hasPermi('system:tuition:collect'))")
    @Log(title="删除未缴费课程订单",businessType=BusinessType.DELETE,isSaveRequestData=false,isSaveResponseData=false)
    public AjaxResult staff(@PathVariable long id){return AjaxResult.success("未缴费订单已删除",unpaid.delete(id,SecurityUtils.getUserId(),true));}
    @DeleteMapping("/miniapp/parent/tuition/{id}/unpaid")
    @PreAuthorize("@ss.hasRole('parent')")
    public AjaxResult parent(@PathVariable long id,@RequestParam(required=false) Long accountId){if(accountId!=null)tuition.checkChild(id,SecurityUtils.getUserId(),accountId);return AjaxResult.success("未缴费订单已删除",unpaid.delete(id,SecurityUtils.getUserId(),false));}
}
