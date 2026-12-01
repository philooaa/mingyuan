package com.ruoyi.system.service;
import java.util.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PlannedClassSalaryTest {
 Map<String,Object> course(String pattern,String first,String last){var c=new HashMap<String,Object>();c.put("scheduleId",1L);c.put("teacherId",10L);c.put("classMode","1");c.put("classPattern",pattern);c.put("periodName","周六");c.put("startDate",first);c.put("endDate",last);c.put("lessonHours",new BigDecimal("1.5"));c.put("lessonHoursManual",false);return c;}
 Map<String,Object> change(String from,String to){var c=new HashMap<String,Object>();c.put("scheduleId",1L);c.put("originalDate",from);c.put("adjustedDate",to);return c;}
 @Test void weeklyDailyAndCustomDatesCountScheduledClassesWithoutAnyAttendance(){
  assertEquals(4,PlannedClassSalary.sessions("2026-11",List.of(course("WEEKLY","2026-11-01","2026-11-30")),List.of(),List.of()).size());
  assertEquals(6,PlannedClassSalary.sessions("2026-11",List.of(course("DAILY_6_1","2026-11-01","2026-11-07")),List.of(),List.of()).size());
  var custom=course("CUSTOM_DATES","2026-11-03","2026-11-08");custom.put("customDates","[\"2026-11-03\",\"2026-11-04\",\"2026-11-08\"]");var adjustments=List.of(change("2026-11-04",null),change("2026-11-08","2026-12-01"));
  assertEquals(1,PlannedClassSalary.sessions("2026-11",List.of(custom),adjustments,List.of()).size());assertEquals(1,PlannedClassSalary.sessions("2026-12",List.of(custom),adjustments,List.of()).size());
 }
 @Test void frozenLessonsRetainTheirTeacherDateAndActualTimes(){
  var c=course("WEEKLY","2026-11-07","2026-11-07");var frozen=new HashMap<String,Object>();frozen.put("scheduleId",1L);frozen.put("originalDate","2026-11-07");frozen.put("classDate","2026-11-08");frozen.put("teacherId",22L);frozen.put("startTime","09:00");frozen.put("endTime","10:00");frozen.put("frozen",true);frozen.put("cancelled",false);
  var rows=PlannedClassSalary.sessions("2026-11",List.of(c),List.of(change("2026-11-07","2026-12-01")),List.of(frozen));assertEquals(1,rows.size());assertEquals(22L,rows.get(0).get("teacherId"));assertEquals("09:00",rows.get(0).get("startTime"));assertNull(rows.get(0).get("lessonHours"));
  frozen.put("cancelled",true);assertTrue(PlannedClassSalary.sessions("2026-11",List.of(c),List.of(),List.of(frozen)).isEmpty());
 }
 @Test void inactiveAndUnscheduledCoursesAreExcludedAndCustomMakeupIsCountedOnce(){
  var c=course("OTHER","2026-11-01","2026-11-30");assertTrue(PlannedClassSalary.sessions("2026-11",List.of(c),List.of(),List.of()).isEmpty());
  c.put("customMakeup",true);var lesson=Map.<String,Object>of("scheduleId",1L,"classDate","2026-11-10","teacherId",10L,"cancelled",0);assertEquals(1,PlannedClassSalary.sessions("2026-11",List.of(c),List.of(),List.of(lesson)).size());
  c.put("status","1");assertTrue(PlannedClassSalary.sessions("2026-11",List.of(c),List.of(),List.of(lesson)).isEmpty());
 }
}
