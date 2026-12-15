package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/** 只读展开班课排课：不依赖点名，复用课表日期和调停课规则。 */
public final class PlannedClassSalary {
    private PlannedClassSalary() {}
    private static String key(Object id) { return Objects.toString(id, ""); }
    private static boolean yes(Object value) { return Boolean.TRUE.equals(value)||"1".equals(key(value)); }
    public static List<Map<String,Object>> sessions(String month,List<Map<String,Object>> courses,
            List<Map<String,Object>> adjustments,List<Map<String,Object>> lessons) {
        var changes=group(adjustments);var snapshots=group(lessons);var result=new ArrayList<Map<String,Object>>();
        YearMonth selected=YearMonth.parse(month);
        for(var course:courses) {
            String id=key(course.get("scheduleId"));
            if("2".equals(key(course.get("classMode"))) || "1".equals(key(course.get("status"))) || "2".equals(key(course.get("delFlag"))))continue;
            var existing=snapshots.getOrDefault(id,List.of());var occupied=new HashSet<LocalDate>();
            var expanded=new ArrayList<Map<String,Object>>();
            if(yes(course.get("customMakeup"))) {
                for(var lesson:existing)if(!yes(lesson.get("cancelled")))add(expanded,course,lesson,ScheduleCalendar.date(lesson.get("originalDate")),ScheduleCalendar.date(lesson.get("classDate")),occupied);
                numberAndAppend(result,expanded,existing,List.of(),selected);
                continue;
            }
            SortedSet<LocalDate> originals;
            try { originals=ScheduleCalendar.dates(course,List.of()); }
            catch(RuntimeException e) {throw new ServiceException("课程 "+id+" 的排课日期异常，请核对");}
            var byOriginal=new HashMap<LocalDate,Map<String,Object>>();
            for(var lesson:existing)byOriginal.put(ScheduleCalendar.date(lesson.get("originalDate")),lesson);
            var moved=new HashMap<LocalDate,LocalDate>();
            for(var change:changes.getOrDefault(id,List.of())) {
                LocalDate original=ScheduleCalendar.date(change.get("originalDate"));
                if(original==null || moved.containsKey(original))throw new ServiceException("课程 "+id+" 的调课日期冲突，请核对");
                moved.put(original,ScheduleCalendar.date(change.get("adjustedDate")));
            }
            for(LocalDate original:originals) {
                var old=byOriginal.get(original);boolean frozen=old!=null&&yes(old.get("frozen"));
                if(frozen&&yes(old.get("cancelled")))continue;
                LocalDate actual=frozen?ScheduleCalendar.date(old.get("classDate")):moved.containsKey(original)?moved.get(original):original;
                add(expanded,course,frozen?old:null,original,actual,occupied);
            }
            // 已提交讲次的教师、日期、时段保持冻结，与点名课表一致。
            for(var old:existing)if(yes(old.get("frozen"))&&!yes(old.get("cancelled"))&&!originals.contains(ScheduleCalendar.date(old.get("originalDate"))))
                add(expanded,course,old,ScheduleCalendar.date(old.get("originalDate")),ScheduleCalendar.date(old.get("classDate")),occupied);
            numberAndAppend(result,expanded,existing,originals,selected);
        }
        return result;
    }
    private static void numberAndAppend(List<Map<String,Object>> result,List<Map<String,Object>> expanded,
            List<Map<String,Object>> existing,Collection<LocalDate> originals,YearMonth month) {
        var byOriginal=new HashMap<LocalDate,Map<String,Object>>();
        long next=0;
        for(var row:existing) {
            byOriginal.put(ScheduleCalendar.date(row.get("originalDate")),row);
            if(row.get("lessonNo")!=null)next=Math.max(next,Long.parseLong(row.get("lessonNo").toString()));
        }
        // Match attendance materialization: allocate every original date, including stopped lessons.
        // Cancelled occurrences are excluded from pay, but their stable lesson numbers remain reserved.
        var numbers=new HashMap<LocalDate,Long>();
        for(var old:existing)if(old.get("lessonNo")!=null)
            numbers.put(ScheduleCalendar.date(old.get("originalDate")),Long.parseLong(old.get("lessonNo").toString()));
        for(var original:originals)if(!numbers.containsKey(original))numbers.put(original,++next);
        for(var row:expanded) {
            LocalDate original=ScheduleCalendar.date(row.get("originalDate"));
            var old=byOriginal.get(original);
            if(old!=null && old.get("lessonId")!=null)row.put("lessonId",old.get("lessonId"));
            if(!numbers.containsKey(original))numbers.put(original,++next);
            row.put("lessonNo",numbers.get(original));
        }
        LessonOrder.number(expanded);
        for(var row:expanded) {
            if(YearMonth.from(ScheduleCalendar.date(row.get("classDate"))).equals(month))result.add(row);
        }
    }
    private static Map<String,List<Map<String,Object>>> group(List<Map<String,Object>> rows) {
        var result=new HashMap<String,List<Map<String,Object>>>();
        for(var row:rows)result.computeIfAbsent(key(row.get("scheduleId")),k->new ArrayList<>()).add(row);
        return result;
    }
    private static void add(List<Map<String,Object>> result,Map<String,Object> course,Map<String,Object> snapshot,
            LocalDate original,LocalDate actual,Set<LocalDate> occupied) {
        if(actual==null)return;
        if(!occupied.add(actual))throw new ServiceException("课程 "+course.get("scheduleId")+" 存在重叠讲次，请核对");
        var row=new HashMap<String,Object>(course);row.put("classDate",actual);row.put("originalDate",original==null?actual:original);row.put("classMode","1");
        if(snapshot!=null) {
            for(String field:List.of("teacherId","startTime","endTime"))if(snapshot.get(field)!=null)row.put(field,snapshot.get(field));
            // 手动课时是明确的计薪设置；自动课时尊重已冻结讲次的实际时间。
            if(!yes(course.get("lessonHoursManual")))row.put("lessonHours",null);
        }
        result.add(row);
    }
}
