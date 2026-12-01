package com.ruoyi.system.timetable;

import java.time.LocalTime;
import java.util.*;
import java.util.regex.Pattern;
import com.ruoyi.system.domain.EduCourseSchedule;

/** 可视化课表展示档位，不改变原课程时间或时段字典。 */
public final class TimetableStartBuckets {
    private TimetableStartBuckets() {}
    public static final String OTHER = "其他时间", MISSING = "未指定时段";
    public static final List<String> FIXED = List.of("8:00", "10:15", "13:15", "15:30", "17:30", "18:30");
    private static final Pattern SLOT = Pattern.compile("(\\d{1,2}:\\d{2}(?::\\d{2})?)\\s*[-–—~～至]\\s*(\\d{1,2}:\\d{2}(?::\\d{2})?)");
    public static LocalTime start(EduCourseSchedule course) {
        if (course.getStartTime() != null) return course.getStartTime();
        var match = SLOT.matcher(Objects.toString(course.getTimeSlot(), ""));
        if (!match.find()) return null;
        try { String[] p=match.group(1).split(":");return LocalTime.of(Integer.parseInt(p[0]),Integer.parseInt(p[1]),p.length>2?Integer.parseInt(p[2]):0); }
        catch (RuntimeException ex) { return null; }
    }
    public static String bucket(EduCourseSchedule course) {
        LocalTime time = start(course);if (time == null) return MISSING;
        int minute = time.getHour()*60+time.getMinute();
        if (minute>=480 && minute<=510) return "8:00";
        if (minute>=615 && minute<=630) return "10:15";
        if (minute>=795 && minute<=810) return "13:15";
        if (minute>=900 && minute<=930) return "15:30";
        if (minute==1050) return "17:30";
        if (minute>=1110) return "18:30";
        return OTHER;
    }
    public static List<String> columns(List<EduCourseSchedule> courses) {
        var result = new ArrayList<>(FIXED);
        if (courses.stream().anyMatch(c -> OTHER.equals(bucket(c)))) result.add(OTHER);
        if (courses.stream().anyMatch(c -> MISSING.equals(bucket(c)))) result.add(MISSING);
        return result;
    }
}
