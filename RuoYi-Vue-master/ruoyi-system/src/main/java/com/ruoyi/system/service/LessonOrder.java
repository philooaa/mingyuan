package com.ruoyi.system.service;

import java.time.LocalDate;
import java.util.*;

/** Number the full course before filtering by student, month or teacher. Never renumber persisted IDs. */
public final class LessonOrder {
    private LessonOrder() {}

    public static boolean active(Map<String,Object> lesson) {
        Object cancelled=lesson.get("cancelled");
        return !Boolean.TRUE.equals(cancelled) && !"1".equals(String.valueOf(cancelled))
            && ScheduleCalendar.date(lesson.get("classDate"))!=null;
    }

    public static final Comparator<Map<String,Object>> BY_DATE = Comparator
        .comparing((Map<String,Object> l)->ScheduleCalendar.date(l.get("classDate")),Comparator.nullsLast(LocalDate::compareTo))
        .thenComparing(l->Objects.toString(l.get("startTime"),""))
        .thenComparingLong(l->Long.parseLong(Objects.toString(l.get("lessonId"),"0")));

    /** Membership intervals reserve cancelled positions. Assign remaining slots in chronological order. */
    public static void number(List<Map<String,Object>> rows) {
        rows.sort(BY_DATE);
        var slots=rows.stream().filter(LessonOrder::active)
                .map(r->Integer.valueOf(r.get("lessonNo").toString())).sorted().toList();
        int i=0;
        for (var row:rows) {
            if (!active(row)) {
                row.remove("displayLessonNo");
                row.remove("membershipNo");
                continue;
            }
            row.put("membershipNo",slots.get(i));
            row.put("displayLessonNo",++i);
        }
    }

    /** One active occurrence per schedule/date. Do not restrict the count to the report window. */
    public static String sql(String alias) {
        return "CASE WHEN "+alias+".cancelled=0 AND "+alias+".class_date IS NOT NULL THEN "
            +"(SELECT COUNT(*) FROM edu_attendance_lesson numbered WHERE numbered.schedule_id="+alias+".schedule_id "
            +"AND numbered.cancelled=0 AND numbered.class_date IS NOT NULL AND numbered.class_date<="+alias+".class_date) END";
    }

    /** Same positional mapping as number(), for joins on stored membership boundaries. */
    public static String slotSql(String alias) {
        return "(SELECT MIN(slot.lesson_no) FROM edu_attendance_lesson slot "
            +"WHERE slot.schedule_id="+alias+".schedule_id AND slot.cancelled=0 AND slot.class_date IS NOT NULL "
            +"AND (SELECT COUNT(*) FROM edu_attendance_lesson earlier WHERE earlier.schedule_id=slot.schedule_id "
            +"AND earlier.cancelled=0 AND earlier.class_date IS NOT NULL AND earlier.lesson_no<=slot.lesson_no) = "
            +sql(alias)+")";
    }

    public static void projectRange(Map<String,Object> row,List<Map<String,Object>> ordered) {
        int from=Integer.parseInt(Objects.toString(row.get("startLesson"),"1"));
        int to=Integer.parseInt(Objects.toString(row.get("endLesson"),"2147483647"));
        for(var l:ordered) {
            if(l.get("membershipNo")==null)continue;
            int slot=((Number)l.get("membershipNo")).intValue();
            if(slot<from || slot>to)continue;
            row.putIfAbsent("displayStartLesson",l.get("displayLessonNo"));
            if(row.get("endLesson")!=null)row.put("displayEndLesson",l.get("displayLessonNo"));
        }
    }
}
