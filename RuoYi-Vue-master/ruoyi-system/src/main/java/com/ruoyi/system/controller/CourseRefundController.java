package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.finance.CourseRefundService;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.file.Files;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/system/course-refunds")
public class CourseRefundController {
    private final CourseRefundService service;
    public CourseRefundController(CourseRefundService service){this.service=service;}
    @PreAuthorize("@ss.hasPermi('system:tuitionRefund:apply')")
    @GetMapping("/courses") public TableDataInfo courses(@RequestParam Map<String,String> q){return EduTuitionController.table(service.candidates(SecurityUtils.getUserId(),q));}
    @PreAuthorize("@ss.hasPermi('system:tuitionRefund:list')")
    @GetMapping public TableDataInfo list(@RequestParam Map<String,String> q){return EduTuitionController.table(service.list(SecurityUtils.getUserId(),q));}
    @PreAuthorize("@ss.hasPermi('system:tuitionRefund:query')")
    @GetMapping("/{id}") public AjaxResult detail(@PathVariable long id){return AjaxResult.success(service.detail(id,SecurityUtils.getUserId()));}
    @PreAuthorize("@ss.hasPermi('system:tuitionRefund:apply')")
    @Log(title="教务按课程申请退费",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    @PostMapping public AjaxResult create(@RequestBody Map<String,Object> b){return AjaxResult.success(service.create(SecurityUtils.getUserId(),b));}
    @PreAuthorize("@ss.hasPermi('system:tuitionRefund:markRefunded')")
    @Log(title="管理员确认课程退费",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    @PostMapping("/{id}/confirm") public AjaxResult confirm(@PathVariable long id,@RequestBody Map<String,Object> b){return AjaxResult.success(service.confirm(id,SecurityUtils.getUserId(),b));}
    @PreAuthorize("@ss.hasPermi('system:tuitionRefund:archive')")
    @Log(title="教务上传课程退费凭证",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    @PostMapping("/{id}/evidence") public AjaxResult upload(@PathVariable long id,@RequestParam MultipartFile file)throws Exception{return AjaxResult.success(service.upload(id,SecurityUtils.getUserId(),file));}
    @PreAuthorize("@ss.hasPermi('system:tuitionRefund:archive')")
    @Log(title="教务归档课程退费并退班",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    @PostMapping("/{id}/archive") public AjaxResult archive(@PathVariable long id,@RequestBody Map<String,Object> b){return AjaxResult.success(service.archive(id,SecurityUtils.getUserId(),b));}
    @PreAuthorize("@ss.hasPermi('system:tuitionRefund:query')")
    @GetMapping("/{id}/evidence/{index}") public void evidence(@PathVariable long id,@PathVariable int index,HttpServletResponse response)throws Exception{
        var path=service.evidence(id,index,SecurityUtils.getUserId());
        response.setContentType(path.toString().endsWith(".pdf")?"application/pdf":path.toString().endsWith(".png")?"image/png":"image/jpeg");
        response.setHeader("Cache-Control","no-store");response.setHeader("X-Content-Type-Options","nosniff");
        Files.copy(path,response.getOutputStream());
    }
}
