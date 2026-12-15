package com.ruoyi.system.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.system.service.SalaryPrintService;
import com.ruoyi.system.finance.SalaryPrintPdf;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/miniapp/admin/salary-print")
@PreAuthorize("@ss.hasRole('admin') and @ss.hasPermi('system:finance:list') and @ss.hasPermi('system:salaryRecord:list')")
public class MiniAppSalaryPrintController {
    private final SalaryPrintService service;
    public MiniAppSalaryPrintController(SalaryPrintService service) {this.service=service;}
    @GetMapping("/rows")
    public AjaxResult rows(@RequestParam String salaryMonth,@RequestParam String scope) {return AjaxResult.success(service.rows(salaryMonth,scope));}
    public record Selection(String salaryMonth,String scope,List<String> ids) {}
    @PostMapping("/file")
    public void file(@RequestBody Selection body,HttpServletResponse response) throws java.io.IOException {
        if(body==null)throw new com.ruoyi.common.exception.ServiceException("请选择月份和员工");
        var rows=SalaryPrintService.selected(service.rows(body.salaryMonth(),body.scope()),body.ids());
        byte[] pdf=SalaryPrintPdf.render(body.salaryMonth(),body.scope(),rows);
        response.setContentType("application/pdf");response.setHeader("Cache-Control","no-store");
        response.setHeader("Content-Disposition","attachment; filename=salary-"+body.scope()+"-"+body.salaryMonth()+".pdf");
        response.setContentLength(pdf.length);response.getOutputStream().write(pdf);
    }
}
