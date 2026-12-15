package com.ruoyi.system.service;

import com.ruoyi.system.domain.EduTeacherSalaryConfig;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SalaryLessonBreakdownTest {
    Map<String,Object> session(long id,String date,String mode) {
        var row=new HashMap<String,Object>();row.put("teacherId",10L);row.put("scheduleId",id);row.put("classDate",date);
        row.put("classMode",mode);row.put("stage","primary");row.put("startTime","08:00");row.put("endTime","10:00");
        row.put("courseClassName","测试课程");return row;
    }
    @SuppressWarnings("unchecked") List<Map<String,Object>> rows(Map<String,Object> detail) {
        return ((List<Map<String,Object>>)detail.get("weeks")).stream().flatMap(w->((List<Map<String,Object>>)w.get("lessons")).stream()).toList();
    }
    @Test void lectureNumbersContinueAcrossMonthsAndExcludeCancelledDates() {
        var course=session(1,"2026-10-24","1");course.put("classPattern","WEEKLY");course.put("periodName","周六");
        course.put("startDate","2026-10-24");course.put("endDate","2026-11-21");
        var cancel=new HashMap<String,Object>();cancel.put("scheduleId",1L);cancel.put("originalDate","2026-10-31");cancel.put("adjustedDate",null);
        var moved=Map.<String,Object>of("scheduleId",1L,"originalDate","2026-11-14","adjustedDate","2026-12-05");
        var november=PlannedClassSalary.sessions("2026-11",List.of(course),List.of(cancel,moved),List.of());
        assertEquals(List.of(2,3),november.stream().map(r->r.get("displayLessonNo")).toList());
        assertEquals(List.of(3L,5L),november.stream().map(r->r.get("lessonNo")).toList());
        assertEquals(4,PlannedClassSalary.sessions("2026-12",List.of(course),List.of(cancel,moved),List.of()).get(0).get("displayLessonNo"));
    }
    @Test void perLectureFeesAndApprovedAttendanceRemainSeparateAcrossClassTypes() {
        var config=new EduTeacherSalaryConfig();config.setRatePrimaryClass(new BigDecimal("100"));config.setRateSpecialClass(new BigDecimal("40"));config.setRateJunior1on1(new BigDecimal("200"));
        var primary=session(1,"2026-11-07","1");primary.put("lessonNo",1L);
        var special=session(2,"2026-11-14","1");special.put("classType","特价课");special.put("lessonHoursManual",true);special.put("lessonHours",new BigDecimal("1.5"));
        var attended=new HashMap<>(primary);attended.put("attendedRows",5L);
        var single=session(3,"2026-11-15","2");single.put("stage","junior");single.put("attendedRows",2L);single.put("endTime","09:30");
        var result=SalaryLessonBreakdown.calculate(10,"2026-11",config,new BigDecimal("2.35"),List.of(primary,special),List.of(attended,single));
        assertEquals("260.00",result.get("classLessonAmount"));assertEquals("600.00",result.get("oneToOneLessonAmount"));
        assertEquals("860.00",result.get("totalLessonAmount"));assertEquals(5L,result.get("automaticAttendanceCount"));assertEquals("11.75",result.get("automaticAttendanceCommission"));
        assertEquals(3,rows(result).size());assertEquals("3.00",rows(result).get(2).get("billingHours"));
        assertTrue(SalaryLessonBreakdown.calculate(11,"2026-11",config,BigDecimal.ZERO,List.of(primary),List.of(attended)).get("weeks") instanceof List<?> empty && empty.isEmpty());
    }
    @Test void fractionalCentAllocationReconcilesTheMonthWithoutNegativeLessonFees() {
        var config=new EduTeacherSalaryConfig();config.setRatePrimaryClass(new BigDecimal("0.50"));
        var planned=new ArrayList<Map<String,Object>>();
        for(int i=1;i<=100;i++){var row=session(i,"2026-11-07","1");row.put("lessonHoursManual",true);row.put("lessonHours",new BigDecimal("0.01"));planned.add(row);}
        var result=SalaryLessonBreakdown.calculate(10,"2026-11",config,BigDecimal.ZERO,planned,List.of());
        assertEquals("0.50",result.get("totalLessonAmount"));
        assertEquals(new BigDecimal("0.50"),rows(result).stream().map(r->new BigDecimal(r.get("amount").toString())).reduce(BigDecimal.ZERO,BigDecimal::add));
        assertTrue(rows(result).stream().allMatch(r->new BigDecimal(r.get("amount").toString()).signum()>=0));
    }
    @Test void historicalApprovedClassAttendanceStillExplainsCommissionWithoutCreatingLessonFees() {
        var config=new EduTeacherSalaryConfig();config.setRatePrimaryClass(new BigDecimal("100"));
        var approved=session(1,"2026-11-07","1");approved.put("attendedRows",3L);
        var result=SalaryLessonBreakdown.calculate(10,"2026-11",config,new BigDecimal("2"),List.of(),List.of(approved));
        assertEquals("0.00",result.get("totalLessonAmount"));assertEquals("6.00",result.get("automaticAttendanceCommission"));
        assertEquals("ATTENDANCE_ONLY",rows(result).get(0).get("payBasis"));
    }
    @Test void salaryUsesContinuousConsumptionNumbersWithoutChangingFees() {
        var course=session(1,"2026-11-07","1");course.put("classPattern","WEEKLY");course.put("periodName","周六");
        course.put("startDate","2026-11-07");course.put("endDate","2026-11-28");
        var stopped=new HashMap<String,Object>();stopped.put("scheduleId",1L);stopped.put("lessonId",101L);stopped.put("lessonNo",11L);
        stopped.put("originalDate","2026-11-07");stopped.put("classDate",null);stopped.put("cancelled",true);stopped.put("frozen",true);
        var old=Map.<String,Object>of("scheduleId",1L,"lessonId",102L,"lessonNo",12L,"originalDate","2026-11-14","classDate","2026-11-14","frozen",true);
        var next=Map.<String,Object>of("scheduleId",1L,"lessonId",103L,"lessonNo",13L,"originalDate","2026-11-21","classDate","2026-11-21");
        var planned=PlannedClassSalary.sessions("2026-11",List.of(course),List.of(),List.of(stopped,old,next));
        assertEquals(List.of(12L,13L,14L),planned.stream().map(r->r.get("lessonNo")).toList());
        var config=new EduTeacherSalaryConfig();config.setRatePrimaryClass(new BigDecimal("100"));
        var result=SalaryLessonBreakdown.calculate(10,"2026-11",config,BigDecimal.ZERO,planned,List.of());
        assertEquals(List.of(1,2,3),rows(result).stream().map(r->((Number)r.get("lessonNo")).intValue()).toList());
        assertEquals("600.00",result.get("totalLessonAmount"));assertEquals("CONSUMPTION_LIST",result.get("lessonNumberBasis"));
    }
}
