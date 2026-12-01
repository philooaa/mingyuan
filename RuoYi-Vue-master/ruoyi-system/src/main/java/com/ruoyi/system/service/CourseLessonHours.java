package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.EduCourseSchedule;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalTime;

/** 每次课程的课时数，独立于实际上课次数和计费课次数。 */
public final class CourseLessonHours {
    private CourseLessonHours() {}
    public static BigDecimal duration(LocalTime start,LocalTime end) {
        if(start==null || end==null || !end.isAfter(start))return null;
        return BigDecimal.valueOf(Duration.between(start,end).getSeconds())
            .divide(BigDecimal.valueOf(3600),2,RoundingMode.HALF_UP);
    }
    public static BigDecimal valid(BigDecimal value) {
        if(value==null || value.signum()<=0 || value.compareTo(new BigDecimal("24"))>0 || value.stripTrailingZeros().scale()>2)
            throw new ServiceException("每课次课时须大于0且不超过24，最多保留两位小数");
        return value.setScale(2,RoundingMode.UNNECESSARY);
    }
    public static void normalize(EduCourseSchedule course) {
        boolean manual=course.getLessonHoursManual()==null ? course.getLessonHours()!=null : course.getLessonHoursManual();
        course.setLessonHoursManual(manual);
        BigDecimal hours=manual ? valid(course.getLessonHours()) : duration(course.getStartTime(),course.getEndTime());
        if(hours!=null)hours=valid(hours);
        course.setLessonHours(hours);
    }
}
