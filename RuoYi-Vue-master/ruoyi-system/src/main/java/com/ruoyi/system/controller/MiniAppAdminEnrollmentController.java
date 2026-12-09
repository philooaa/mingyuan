package com.ruoyi.system.controller;

import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.system.domain.EduEnrollment;
import com.ruoyi.system.mapper.MiniAppAdminEnrollmentMapper;
import com.ruoyi.system.service.IEduEnrollmentService;
import com.ruoyi.system.service.StudentArchiveService;

/** 小程序管理员报名管理：复用既有报名查询、统计及取消事务。 */
@RestController
@RequestMapping("/miniapp/admin/enrollment")
@PreAuthorize("@ss.hasAnyRoles('admin,education')")
public class MiniAppAdminEnrollmentController extends BaseController
{
    @Autowired private MiniAppAdminEnrollmentMapper viewMapper;
    @Autowired private IEduEnrollmentService enrollmentService;
    @Autowired private com.ruoyi.system.service.EnrollmentTransferService transfers;
    @Autowired private com.ruoyi.system.shop.ShopRepository db;
    @Autowired private StudentArchiveService archives;

    @PreAuthorize("@ss.hasAnyRoles('admin,education') and @ss.hasPermi('system:enrollment:list')")
    @GetMapping("/student-profiles")
    public AjaxResult studentProfiles() {
        return success(db.rows("SELECT st.student_id,st.parent_id,st.student_name,st.student_phone,u.phonenumber parent_phone,"
                +StudentArchiveService.deletableSql("st","u")+" can_delete,"
                +"(SELECT GROUP_CONCAT(a.account_id ORDER BY a.account_id) FROM edu_student_lesson_account a WHERE a.student_id=st.student_id AND a.parent_id=st.parent_id) account_ids FROM edu_student st LEFT JOIN sys_user u ON u.user_id=st.parent_id WHERE st.del_flag='0' AND (st.parent_id IS NOT NULL OR EXISTS(SELECT 1 FROM edu_enrollment e WHERE e.student_id=st.student_id AND e.del_flag='0' AND NOT(e.billing_status='CLOSED' AND COALESCE(e.billing_close_reason,'') IN ('删除未缴费订单','核价后72小时未支付，系统自动取消'))) OR EXISTS(SELECT 1 FROM edu_attendance_membership m WHERE m.student_id=st.student_id) OR EXISTS(SELECT 1 FROM edu_class_sign_in r WHERE r.student_id=st.student_id AND r.del_flag='0')) ORDER BY st.student_id"));
    }

    @DeleteMapping("/student-profiles/{studentId}")
    @PreAuthorize("@ss.hasAnyRoles('admin,business_admin,education') and @ss.hasPermi('system:enrollment:remove')")
    @Log(title="删除未报名学生档案",businessType=BusinessType.DELETE,isSaveRequestData=false,isSaveResponseData=false)
    public AjaxResult deleteStudentProfile(@PathVariable long studentId) {
        return success(archives.delete(studentId,getUserId()));
    }

    @GetMapping("/grades")
    public AjaxResult grades() { return success(viewMapper.selectGrades()); }

    @GetMapping("/schedules")
    public TableDataInfo schedules(@RequestParam(required = false) String gradeName, @RequestParam(required = false) String subjectName, @RequestParam(required = false) String classMode, @RequestParam(required = false) Long courseYear, @RequestParam(required = false) String termName, @RequestParam(required = false) String periodName, @RequestParam(required = false) String teacherKeyword)
    {
        startPage();
        return getDataTable(viewMapper.selectSchedules(gradeName, subjectName, classMode, courseYear, termName, periodName, teacherKeyword));
    }
    @GetMapping("/filter-options")
    public AjaxResult filterOptions() { return success(viewMapper.selectFilterOptions()); }

    @GetMapping("/schedule/{scheduleId}")
    public AjaxResult schedule(@PathVariable Long scheduleId)
    {
        Map<String, Object> schedule = viewMapper.selectSchedule(scheduleId);
        return schedule == null ? error("班次不存在或已删除") : success(schedule);
    }

    @GetMapping("/list")
    public TableDataInfo list(@RequestParam(required = false) Long scheduleId,
                             @RequestParam(defaultValue = "") String keyword,
                             @RequestParam(required = false) String gradeName, @RequestParam(required = false) String subjectName,
                             @RequestParam(required = false) String classMode, @RequestParam(required = false) Long courseYear,
                             @RequestParam(required = false) String termName, @RequestParam(required = false) String periodName, @RequestParam(required = false) String teacherKeyword)
    {
        EduEnrollment query = new EduEnrollment();
        query.setScheduleId(scheduleId);
        query.setDelFlag("0");
        query.getParams().put("adminKeyword", keyword.trim());
        query.getParams().put("adminGrade",gradeName); query.getParams().put("adminSubject",subjectName);
        query.getParams().put("adminMode",classMode); query.getParams().put("adminYear",courseYear);
        query.getParams().put("adminTerm",termName); query.getParams().put("adminPeriod",periodName); query.getParams().put("adminTeacher",teacherKeyword);
        startPage();
        return getDataTable(enrollmentService.selectEduEnrollmentList(query));
    }

    @GetMapping("/{enrollmentId}")
    public AjaxResult detail(@PathVariable Long enrollmentId)
    {
        EduEnrollment enrollment = enrollmentService.selectEduEnrollmentByEnrollmentId(enrollmentId);
        if (enrollment == null || !"0".equals(enrollment.getDelFlag()) || !"0".equals(enrollment.getCourseDelFlag())) return error("报名不存在");
        Map<String, Object> data = new HashMap<>();
        data.put("enrollment", enrollment);
        data.put("schedule", viewMapper.selectSchedule(enrollment.getScheduleId()));
        data.put("history", viewMapper.selectHistory(enrollmentId));
        data.put("transfers", transfers.history(enrollmentId,getUserId()));
        return success(data);
    }

    @GetMapping("/{enrollmentId}/transfer-options")
    public AjaxResult transferOptions(@PathVariable long enrollmentId,
        @RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="1") int page) {
        return success(transfers.options(enrollmentId,keyword,page,getUserId()));
    }

    @PutMapping("/{enrollmentId}/transfer")
    @Log(title="小程序学生换课",businessType=BusinessType.UPDATE)
    public AjaxResult transfer(@PathVariable long enrollmentId,
        @RequestBody com.ruoyi.system.service.EnrollmentTransferService.TransferRequest body) {
        if(body.fromScheduleId()==null || body.targetScheduleId()==null) return error("请选择原课程和目标课程");
        transfers.transfer(enrollmentId,body.fromScheduleId(),body.targetScheduleId(),body.reason(),getUserId());
        return success("换课成功，原缴费记录保留");
    }

    @PreAuthorize("@ss.hasRole('admin') or (@ss.hasRole('education') and @ss.hasPermi('system:enrollment:remove'))")
    @PutMapping("/{enrollmentId}/cancel")
    @Log(title = "小程序取消报名", businessType = BusinessType.UPDATE)
    public AjaxResult cancel(@PathVariable Long enrollmentId)
    {
        int count = enrollmentService.cancelEduEnrollmentByEnrollmentIds(new Long[] {enrollmentId});
        return AjaxResult.success(count == 0 ? "报名已取消" : "取消报名成功", count);
    }
}
