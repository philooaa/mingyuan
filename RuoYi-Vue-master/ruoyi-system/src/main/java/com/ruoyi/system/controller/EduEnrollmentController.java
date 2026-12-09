package com.ruoyi.system.controller;

import java.util.List;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.system.domain.EduEnrollment;
import com.ruoyi.system.service.IEduEnrollmentService;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.common.utils.poi.ExcelUtil;
import com.ruoyi.common.core.page.TableDataInfo;

/**
 * 课程报名Controller
 * 
 * @author ruoyi
 * @date 2026-08-05
 */
@RestController
@RequestMapping("/system/enrollment")
public class EduEnrollmentController extends BaseController
{
    @Autowired
    private IEduEnrollmentService eduEnrollmentService;

    @Autowired private com.ruoyi.system.service.EnrollmentTransferService transfers;

    @PreAuthorize("@ss.hasAnyRoles('admin,education')")
    @GetMapping("/{enrollmentId}/transfer-options")
    public AjaxResult transferOptions(@PathVariable long enrollmentId,
        @org.springframework.web.bind.annotation.RequestParam(defaultValue="") String keyword,
        @org.springframework.web.bind.annotation.RequestParam(defaultValue="1") int page) {
        return success(transfers.options(enrollmentId,keyword,page,getUserId()));
    }

    @PreAuthorize("@ss.hasAnyRoles('admin,education')")
    @Log(title="学生换课",businessType=BusinessType.UPDATE)
    @PutMapping("/{enrollmentId}/transfer")
    public AjaxResult transfer(@PathVariable long enrollmentId,
        @RequestBody com.ruoyi.system.service.EnrollmentTransferService.TransferRequest body) {
        if(body.fromScheduleId()==null || body.targetScheduleId()==null) return error("请选择原课程和目标课程");
        transfers.transfer(enrollmentId,body.fromScheduleId(),body.targetScheduleId(),body.reason(),getUserId());
        return success("换课成功，原缴费记录保留");
    }

    /**
     * 查询课程报名列表
     */
    @PreAuthorize("@ss.hasPermi('system:enrollment:list')")
    @GetMapping("/list")
    public TableDataInfo list(EduEnrollment eduEnrollment)
    {
        eduEnrollment.getParams().put("showSingleFinance", SecurityUtils.hasPermi("system:tuition:query"));
        eduEnrollment.setDelFlag("0");
        startPage();
        List<EduEnrollment> list = eduEnrollmentService.selectEduEnrollmentList(eduEnrollment);
        return getDataTable(list);
    }

    /**
     * 导出课程报名列表
     */
    @PreAuthorize("@ss.hasPermi('system:enrollment:export')")
    @Log(title = "课程报名", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    public void export(HttpServletResponse response, EduEnrollment eduEnrollment)
    {
        eduEnrollment.setDelFlag("0");
        eduEnrollment.getParams().remove("showSingleFinance");
        List<EduEnrollment> list = eduEnrollmentService.selectEduEnrollmentList(eduEnrollment);
        ExcelUtil<EduEnrollment> util = new ExcelUtil<EduEnrollment>(EduEnrollment.class);
        util.exportExcel(response, list, "课程报名数据");
    }

    /**
     * 获取课程报名详细信息
     */
    @PreAuthorize("@ss.hasPermi('system:enrollment:query')")
    @GetMapping(value = "/{enrollmentId}")
    public AjaxResult getInfo(@PathVariable("enrollmentId") Long enrollmentId)
    {
        EduEnrollment row = eduEnrollmentService.selectEduEnrollmentByEnrollmentId(enrollmentId);
        if (row != null && row.getScheduleId() != null && !"0".equals(row.getCourseDelFlag()))
            return error("课程不存在或已删除");
        return success(row);
    }

    /**
     * 新增课程报名
     */
    @PreAuthorize("@ss.hasPermi('system:enrollment:add')")
    @Log(title = "课程报名", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody EduEnrollment eduEnrollment)
    {
        return toAjax(eduEnrollmentService.insertEduEnrollment(eduEnrollment));
    }

    /**
     * 修改课程报名
     */
    @PreAuthorize("@ss.hasPermi('system:enrollment:edit')")
    @Log(title = "课程报名", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody EduEnrollment eduEnrollment)
    {
        return toAjax(eduEnrollmentService.updateEduEnrollment(eduEnrollment));
    }

    /**
     * 取消课程报名；保留原删除地址与权限，兼容已有菜单和客户端。
     */
    @PreAuthorize("@ss.hasPermi('system:enrollment:remove')")
    @Log(title = "取消课程报名", businessType = BusinessType.UPDATE)
	@DeleteMapping("/{enrollmentIds}")
    public AjaxResult remove(@PathVariable Long[] enrollmentIds)
    {
        return cancelResult(enrollmentIds);
    }

    @PreAuthorize("@ss.hasPermi('system:enrollment:remove')")
    @Log(title = "取消课程报名", businessType = BusinessType.UPDATE)
    @PutMapping("/{enrollmentIds}/cancel")
    public AjaxResult cancel(@PathVariable Long[] enrollmentIds)
    {
        return cancelResult(enrollmentIds);
    }

    private AjaxResult cancelResult(Long[] enrollmentIds)
    {
        int count = eduEnrollmentService.cancelEduEnrollmentByEnrollmentIds(enrollmentIds);
        return AjaxResult.success(count == 0 ? "所选报名已取消" : "取消报名成功", count);
    }
}
