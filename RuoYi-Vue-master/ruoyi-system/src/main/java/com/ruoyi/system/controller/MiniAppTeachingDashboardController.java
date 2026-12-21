package com.ruoyi.system.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.system.shop.ShopRepository;
import java.time.*;
import org.springframework.format.annotation.DateTimeFormat;
import com.ruoyi.system.service.TeachingStatisticsService;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/miniapp/admin/teaching-dashboard")
@PreAuthorize("@ss.hasRole('admin') and @ss.hasPermi('system:enrollment:list') and @ss.hasPermi('system:tuition:list')")
public class MiniAppTeachingDashboardController {
    private final ShopRepository db;
    private final TeachingStatisticsService statistics;
    public MiniAppTeachingDashboardController(ShopRepository db,TeachingStatisticsService statistics) { this.db = db;this.statistics=statistics; }

    @GetMapping("/statistics/options")
    public AjaxResult statisticsOptions(){return AjaxResult.success(statistics.options());}
    @GetMapping("/statistics/summary")
    public AjaxResult statisticsSummary(@RequestParam(required=false) Integer courseYear,@RequestParam(required=false) String termName,@RequestParam(required=false) String stage,@RequestParam(required=false) String subjectName,@RequestParam(required=false) Long teacherId,@RequestParam(required=false) Integer lessonNo,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate weekStart){
        return AjaxResult.success(statistics.summary(new TeachingStatisticsService.Filter(courseYear,termName,stage,subjectName,teacherId,lessonNo,null,weekStart)));
    }
    @GetMapping("/statistics/details")
    public AjaxResult statisticsDetails(@RequestParam(required=false) Integer courseYear,@RequestParam(required=false) String termName,@RequestParam(required=false) String stage,@RequestParam(required=false) String subjectName,@RequestParam(required=false) Long teacherId,@RequestParam(required=false) Integer lessonNo,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate weekStart,@RequestParam String metric,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int pageSize){
        return AjaxResult.success(statistics.details(new TeachingStatisticsService.Filter(courseYear,termName,stage,subjectName,teacherId,lessonNo,null,weekStart),metric,page,pageSize));
    }

    @GetMapping("/statistics/students")
    public AjaxResult statisticsStudents(@RequestParam(required=false) Integer courseYear,@RequestParam(required=false) String termName,@RequestParam(required=false) String stage,@RequestParam(required=false) String subjectName,@RequestParam(required=false) Long teacherId,@RequestParam(required=false) Integer lessonNo,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate weekStart,@RequestParam String metric,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int pageSize){
        return AjaxResult.success(statistics.students(new TeachingStatisticsService.Filter(courseYear,termName,stage,subjectName,teacherId,lessonNo,null,weekStart),metric,page,pageSize));
    }
    @GetMapping("/statistics/student-details")
    public AjaxResult statisticsStudentDetails(@RequestParam(required=false) Integer courseYear,@RequestParam(required=false) String termName,@RequestParam(required=false) String stage,@RequestParam(required=false) String subjectName,@RequestParam(required=false) Long teacherId,@RequestParam(required=false) Integer lessonNo,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate weekStart,@RequestParam String metric,@RequestParam String studentKey,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int pageSize){
        return AjaxResult.success(statistics.studentDetails(new TeachingStatisticsService.Filter(courseYear,termName,stage,subjectName,teacherId,lessonNo,null,weekStart),metric,studentKey,page,pageSize));
    }

    @GetMapping("/statistics/courses")
    public AjaxResult statisticsCourses(@RequestParam(required=false) Integer courseYear,@RequestParam(required=false) String termName,@RequestParam(required=false) String stage,@RequestParam(required=false) String subjectName,@RequestParam(required=false) Long teacherId,@RequestParam(required=false) Integer lessonNo,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate weekStart,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int pageSize){
        return AjaxResult.success(statistics.courseStatistics(new TeachingStatisticsService.Filter(courseYear,termName,stage,subjectName,teacherId,lessonNo,null,weekStart),page,pageSize));
    }
    @GetMapping("/statistics/course-students")
    public AjaxResult statisticsCourseStudents(@RequestParam Long scheduleId,@RequestParam(required=false) Integer courseYear,@RequestParam(required=false) String termName,@RequestParam(required=false) String stage,@RequestParam(required=false) String subjectName,@RequestParam(required=false) Long teacherId,@RequestParam(required=false) Integer lessonNo,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate weekStart,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int pageSize){
        return AjaxResult.success(statistics.courseStudents(new TeachingStatisticsService.Filter(courseYear,termName,stage,subjectName,teacherId,lessonNo,scheduleId,weekStart),page,pageSize));
    }
    @GetMapping("/statistics/course-student-lessons")
    public AjaxResult statisticsCourseStudentLessons(@RequestParam Long scheduleId,@RequestParam String studentKey,@RequestParam(required=false) Integer courseYear,@RequestParam(required=false) String termName,@RequestParam(required=false) String stage,@RequestParam(required=false) String subjectName,@RequestParam(required=false) Long teacherId,@RequestParam(required=false) Integer lessonNo,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate weekStart,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int pageSize){
        return AjaxResult.success(statistics.courseStudentLessons(new TeachingStatisticsService.Filter(courseYear,termName,stage,subjectName,teacherId,lessonNo,scheduleId,weekStart),studentKey,page,pageSize));
    }

    @GetMapping("/lesson-details")
    public AjaxResult lessonDetails(@RequestParam Long scheduleId, @RequestParam String date) {
        LocalDate day=LocalDate.parse(date);
        return AjaxResult.success(statistics.lessonDetails(scheduleId,day));
    }

    @GetMapping("/weekly-history")
    public AjaxResult weeklyHistory(@RequestParam(defaultValue="0") int page) {
        if(page<0 || page>520) throw new com.ruoyi.common.exception.ServiceException("页码无效");
        LocalDate today=LocalDate.now(ZoneId.of("Asia/Shanghai"));
        LocalDate end=TeachingStatisticsService.mondayOf(today).minusWeeks((long) page * 12);
        LocalDate start=end.minusWeeks(12);
        return AjaxResult.success(statistics.weeklyHistory(start,end));
    }

    @GetMapping
    public AjaxResult dashboard(@RequestParam(required=false) String date) {
        LocalDate day = date == null || date.isBlank() ? LocalDate.now(ZoneId.of("Asia/Shanghai")) : LocalDate.parse(date);
        LocalDate start = TeachingStatisticsService.mondayOf(day);
        LocalDate end = start.plusWeeks(1);
        var lessons = statistics.weeklyLessons(start);
        var refunds = db.rows("SELECT r.refund_id,e.student_name,r.approved_amount,DATE_FORMAT(r.completed_time,'%Y-%m-%d %H:%i') completed_time FROM edu_tuition_refund r JOIN edu_tuition_payment p ON p.payment_id=r.payment_id JOIN edu_enrollment e ON e.enrollment_id=p.enrollment_id WHERE p.finance_mode='REAL' AND r.refund_status='SUCCESS' AND r.completed_time>=? AND r.completed_time<? ORDER BY r.completed_time DESC,r.refund_id DESC", start.atStartOfDay(), end.atStartOfDay());
        var teachers = db.rows("SELECT s.teacher_id,COALESCE(NULLIF(TRIM(u.user_name),''),NULLIF(s.teacher_name,''),'教师待配置') teacher_name,s.schedule_id,s.course_class_name,s.time_slot,s.course_year,s.term_name,COUNT(DISTINCT COALESCE(CONCAT('S',COALESCE(e.student_id,a.student_id)),CONCAT('A',e.lesson_account_id),CONCAT('E',e.enrollment_id))) student_count FROM edu_enrollment e JOIN edu_course_schedule s ON s.schedule_id=e.schedule_id AND s.del_flag='0' LEFT JOIN sys_user u ON u.user_id=s.teacher_id LEFT JOIN edu_student_lesson_account a ON a.account_id=e.lesson_account_id AND a.parent_id=e.parent_id WHERE e.del_flag='0' AND COALESCE(e.bill_type,'')<>'CART_ORDER' AND COALESCE(e.enrollment_status,'') NOT IN ('2','3','已取消','已拒绝','老师已拒绝') GROUP BY s.teacher_id,u.user_name,s.teacher_name,s.schedule_id,s.course_class_name,s.time_slot,s.course_year,s.term_name ORDER BY teacher_name,s.course_class_name,s.schedule_id");
        return AjaxResult.success(Map.of("weekStart",start.toString(),"weekEnd",end.minusDays(1).toString(),"lessons",lessons,"refunds",refunds,"teachers",teachers));
    }
}
