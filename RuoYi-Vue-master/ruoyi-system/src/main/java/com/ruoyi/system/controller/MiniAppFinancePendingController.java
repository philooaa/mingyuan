package com.ruoyi.system.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.finance.FinancePendingService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/miniapp/finance")
public class MiniAppFinancePendingController {
    private final FinancePendingService service;
    public MiniAppFinancePendingController(FinancePendingService service){this.service=service;}
    @PreAuthorize("@ss.hasAnyPermi('system:tuition:list,system:tuitionRefund:list')")
    @GetMapping("/pending-count")
    public AjaxResult counts(@RequestParam String role){return AjaxResult.success(service.counts(SecurityUtils.getUserId(),role));}
}
