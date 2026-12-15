package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.shop.ShopRepository;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

class TeachingStatisticsTest {
    @Test void groupStudentsBeforePagingAndKeepEveryCourseOrAttendanceInThePopup() {
        var rows=List.of(
            Map.<String,Object>of("studentId","9007199254740993","studentName","同名学生","scheduleId","1","recordKey","a","personCount",1),
            Map.<String,Object>of("studentId","9007199254740993","studentName","同名学生","scheduleId","2","recordKey","b","personCount",1),
            Map.<String,Object>of("studentId","9007199254740993","studentName","同名学生","scheduleId","2","recordKey","c","personCount",new java.math.BigDecimal("1.5")),
            Map.<String,Object>of("studentId","9007199254740994","studentName","同名学生","scheduleId","1","recordKey","d","personCount",1));
        var service=new TeachingStatisticsService(null) {
            @Override public Report report(Filter f){return new Report(rows,rows,new java.math.BigDecimal("4.5"));}
        };
        var filter=new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,3);
        var first=service.students(filter,"consumed",1,1);var second=service.students(filter,"consumed",2,1);
        assertEquals(2,first.get("total"));assertEquals(4,first.get("recordTotal"));assertEquals(new java.math.BigDecimal("4.5"),first.get("personCount"));
        var student=(Map<?,?>)((List<?>)first.get("rows")).get(0);assertEquals(3,student.get("recordCount"));assertEquals(2L,student.get("courseCount"));assertEquals(new java.math.BigDecimal("3.5"),student.get("personCount"));
        assertNotEquals(student.get("studentKey"),((Map<?,?>)((List<?>)second.get("rows")).get(0)).get("studentKey"));
        var detail=service.studentDetails(filter,"consumed",(String)student.get("studentKey"),1,2);
        assertEquals(3,detail.get("total"));assertEquals(true,detail.get("hasMore"));assertEquals(new java.math.BigDecimal("3.5"),detail.get("personCount"));
        assertEquals(1,((List<?>)service.studentDetails(filter,"consumed",(String)student.get("studentKey"),2,2).get("rows")).size());
        assertEquals(0,service.studentDetails(filter,"registered","studentId:does-not-exist",1,30).get("total"));
        assertEquals(2,service.students(filter,"registered",1,30).get("total"));
        assertThrows(ServiceException.class,()->service.studentDetails(filter,"consumed","",1,30));
        assertThrows(ServiceException.class,()->service.students(filter,"unknown",1,30));
    }
    @Test void stagesDoNotMisclassifyUnknownGradesAndFilterRejectsInvalidDimensions() {
        for(String grade:List.of("一年级","六年级","小学三年级"))assertEquals("primary",TeachingStatisticsService.stage(grade));
        for(String grade:List.of("初一","初中二年级","九年级"))assertEquals("junior",TeachingStatisticsService.stage(grade));
        assertEquals("senior",TeachingStatisticsService.stage("高三"));assertEquals("",TeachingStatisticsService.stage("未填写"));
        assertThrows(ServiceException.class,()->new TeachingStatisticsService.Filter(2026,"","","",-1L,null));
        assertThrows(ServiceException.class,()->new TeachingStatisticsService.Filter(2026,"","","",null,0));
    }
    @Test void teacherCanSubmitOfflineAttendanceButCannotInsertAnUnpaidRegistration() {
        String date="2026-12-11";
        var lesson=Map.<String,Object>of("scheduleId","1687","teacherId","10","lessonId","3834","lessonNo",14,"classDate",date);
        var db=new ShopRepository(new DriverManagerDataSource()) {
            @Override public List<Map<String,Object>> rows(String sql,Object...args) {
                if(sql.startsWith("SELECT user_id FROM sys_user"))return List.of(Map.of("userId","10"));
                if(sql.startsWith("SELECT r.role_key"))return List.of(Map.of("roleKey","teacher"));
                if(sql.startsWith("SELECT * FROM edu_course_schedule"))return List.of(Map.of("scheduleId","1687","classMode","1"));
                if(sql.startsWith("SELECT lesson_id,schedule_id,lesson_no,"))return new ArrayList<>(List.of(new HashMap<>(lesson)));
                if(sql.startsWith("SELECT * FROM edu_attendance_lesson WHERE schedule_id=? AND class_date"))return List.of(lesson);
                if(sql.startsWith("SELECT m.membership_id"))return List.of(Map.of("studentId","31","studentName","线下学员","source","OFFLINE","paymentStatus","UNKNOWN"));
                if(sql.startsWith("SELECT e.enrollment_id,e.student_id"))return List.of(Map.of("enrollmentId","32","source","ENROLLED"));
                return List.of();
            }
        };
        var service=new AttendanceLessonRosterService(db);
        var body=new com.ruoyi.common.core.domain.model.MiniAppSignSubmitBody();
        body.setScheduleId(1687L);body.setClassDate(date);
        var detail=new com.ruoyi.common.core.domain.model.MiniAppSignSubmitBody.Detail();
        detail.setStudentId(31L);detail.setSignStatus("1");body.setDetails(List.of(detail));
        try {
            ScheduleCrudTest.principal(10L,"teacher");
            assertEquals(1,service.teacherRoster(1687L,date).size());
            service.validateSubmission(body);
            assertEquals("线下学员",detail.getStudentName());assertEquals("1",detail.getSourceType());
            assertNull(detail.getEnrollmentId());
            detail.setEnrollmentId(32L);
            assertThrows(ServiceException.class,()->service.validateSubmission(body));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }
    @Test void offlineAttendanceCountsOnceInConsumptionAndNeverAsRegistration() {
        var course=Map.<String,Object>of("scheduleId","1","courseYear",2026,"termName","秋季","gradeName","初一",
                "subjectName","数学","classPattern","DAILY","startDate","2026-10-01","endDate","2026-10-03","teacherId","10","classMode","1");
        var sign=Map.<String,Object>of("scheduleId","1","classDate","2026-10-02","studentId","31",
                "studentName","补录生","lessonNo",2,"teacherId","10","signInId","123");
        var db=new ShopRepository(new DriverManagerDataSource()) {
            @Override public List<Map<String,Object>> rows(String sql,Object...args) {
                if(sql.startsWith("SELECT c.schedule_id"))return List.of(course);
                if(sql.startsWith("SELECT m.schedule_id"))return List.of(Map.of("scheduleId","1","studentId","31","source","OFFLINE","paymentStatus","UNKNOWN"));
                if(sql.startsWith("SELECT r.sign_in_id")) {
                    assertFalse(sql.contains("edu_attendance_membership"));
                    return List.of(sign,sign);
                }
                return List.of();
            }
        };
        var service=new TeachingStatisticsService(db);
        var filter=new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,null,1L);
        var summary=service.summary(filter);
        assertEquals(0,summary.get("registeredCount"));
        assertEquals(java.math.BigDecimal.ONE,summary.get("consumedCount"));
        var students=service.courseStudents(filter,1,30);
        assertEquals(1,students.get("total"));
        var row=(Map<?,?>)((List<?>)students.get("rows")).get(0);
        assertEquals(0,row.get("registeredCount"));
        assertEquals(java.math.BigDecimal.ONE,row.get("consumedCount"));
        var detail=service.courseStudentLessons(filter,"studentId:31",1,30);
        assertEquals(1,detail.get("total"));
        assertEquals(true,((Map<?,?>)((List<?>)detail.get("rows")).get(0)).get("consumed"));
    }
    @Test void independentOfflineMembershipAdmitsAttendanceOnlyWithoutChangingPayment() {
        var db=new ShopRepository(new DriverManagerDataSource()) {
            @Override public List<Map<String,Object>> rows(String sql,Object...args) {
                return List.of(Map.of("scheduleId","7","studentId","15","enrollmentId","91"));
            }
        };
        for (String status:List.of("UNKNOWN","UNPAID","HISTORICAL")) {
            var offline=Map.<String,Object>of("scheduleId","7","studentId","15","source","OFFLINE","paymentStatus",status);
            var unpaid=Map.<String,Object>of("scheduleId","7","studentId","16","source","ENROLLED","enrollmentId","92");
            var paid=Map.<String,Object>of("scheduleId","7","studentId","15","source","ENROLLED","enrollmentId","91");
            assertEquals(List.of(offline),PaidClassAdmission.roster(db,7,List.of(offline,unpaid),false));
            assertEquals(List.of(offline),PaidClassAdmission.roster(db,7,List.of(offline,unpaid),true));
            assertEquals(List.of(paid),PaidClassAdmission.registrations(db,List.of(offline,unpaid,paid)));
            assertEquals(status,offline.get("paymentStatus"));
        }
    }
    @Test void stableLectureNumbersRespectCancellationRangesAndNeverWriteOrLeakSnapshots() {
        var course=new HashMap<String,Object>(Map.of("scheduleId","1","courseYear",2026,"termName","秋季","gradeName","初一","subjectName","数学","classPattern","DAILY","startDate","2026-10-01","endDate","2026-10-03","teacherId","10","classMode","1"));
        var snapshot=new HashMap<String,Object>(Map.of("scheduleId","1","lessonNo",9,"originalDate","2026-10-01","classDate","2026-10-01","teacherId","10","locked",1,"cancelled",0,"rosterSnapshot","[{\"studentId\":\"1\",\"source\":\"ENROLLED\"}]"));
        var db=new ShopRepository(new DriverManagerDataSource()) {
            @Override public List<Map<String,Object>> rows(String sql,Object...args) {
                if(sql.startsWith("SELECT c.schedule_id"))return List.of(course);
                if(sql.startsWith("SELECT l.*"))return List.of(snapshot);
                if(sql.startsWith("SELECT s.schedule_id")){var cancelled=new HashMap<String,Object>();cancelled.put("scheduleId","1");cancelled.put("originalDate","2026-10-02");cancelled.put("adjustedDate",null);return List.of(cancelled);}
                if(sql.startsWith("SELECT e.enrollment_id,e.schedule_id"))return List.of(Map.of("scheduleId","1","studentId","1","enrollmentId","71"));
                if(sql.startsWith("SELECT m.schedule_id"))return List.of(Map.of("scheduleId","1","studentId","1","studentName","报名生","source","ENROLLED","startLesson",1,"enrollmentId","71"));
                return List.of();
            }
        };
        var service=new TeachingStatisticsService(db);
        var frozen=service.report(new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,1));assertEquals(1,frozen.registered().size());assertFalse(frozen.registered().get(0).containsKey("rosterSnapshot"));
        assertEquals(0,service.report(new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,3)).registered().size()); // cancellation leaves only two lectures
        assertEquals(1,service.report(new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,2)).registered().size());
        assertEquals(1,service.report(new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,null)).registered().size()); // never multiply enrollment by lecture count
    }
}
