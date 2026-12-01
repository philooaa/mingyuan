package com.ruoyi.system.service;
import com.ruoyi.system.domain.EduCourseSchedule;
import com.ruoyi.common.exception.ServiceException;
import java.math.BigDecimal;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CourseLessonHoursTest {
 @Test void computesDurationFromTimesAndKeepsManualValueUntilReset(){
  var c=new EduCourseSchedule();c.setClassMode("1");c.setStartTime(LocalTime.of(8,30));c.setEndTime(LocalTime.of(10,0));CourseLessonHours.normalize(c);assertEquals(new BigDecimal("1.50"),c.getLessonHours());assertFalse(c.getLessonHoursManual());
  c.setEndTime(LocalTime.of(10,30));CourseLessonHours.normalize(c);assertEquals(new BigDecimal("2.00"),c.getLessonHours());
  c.setLessonHours(new BigDecimal("1.75"));c.setLessonHoursManual(true);CourseLessonHours.normalize(c);assertEquals(new BigDecimal("1.75"),c.getLessonHours());
  c.setEndTime(LocalTime.of(11,0));CourseLessonHours.normalize(c);assertEquals(new BigDecimal("1.75"),c.getLessonHours());
  c.setLessonHoursManual(false);CourseLessonHours.normalize(c);assertEquals(new BigDecimal("2.50"),c.getLessonHours());
 }
 @Test void acceptsExplicitHoursWithoutFlagAndRejectsZeroNegativeOrExcessPrecision(){
  var c=new EduCourseSchedule();c.setLessonHours(new BigDecimal("1.5"));CourseLessonHours.normalize(c);assertTrue(c.getLessonHoursManual());
  for(String value:new String[]{"0","-1","24.01","1.234"})assertThrows(ServiceException.class,()->CourseLessonHours.valid(new BigDecimal(value)));
 }
 @Test void incompleteCoursesRemainUnknownAndSingleCoursesSupportAutomaticAndManualHours(){var c=new EduCourseSchedule();CourseLessonHours.normalize(c);assertNull(c.getLessonHours());c.setClassMode("2");c.setStartTime(LocalTime.of(8,0));c.setEndTime(LocalTime.of(10,0));CourseLessonHours.normalize(c);assertEquals(new BigDecimal("2.00"),c.getLessonHours());c.setLessonHours(new BigDecimal("1.50"));c.setLessonHoursManual(true);CourseLessonHours.normalize(c);assertEquals(new BigDecimal("1.50"),c.getLessonHours());assertTrue(c.getLessonHoursManual());}
}
