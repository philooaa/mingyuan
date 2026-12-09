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
    @Test void stableLectureNumbersRespectCancellationRangesAndNeverWriteOrLeakSnapshots() {
        var course=new HashMap<String,Object>(Map.of("scheduleId","1","courseYear",2026,"termName","秋季","gradeName","初一","subjectName","数学","classPattern","DAILY","startDate","2026-10-01","endDate","2026-10-03","teacherId","10","classMode","1"));
        var snapshot=new HashMap<String,Object>(Map.of("scheduleId","1","lessonNo",9,"originalDate","2026-10-01","classDate","2026-10-01","teacherId","10","locked",1,"cancelled",0,"rosterSnapshot","[{\"studentId\":\"1\",\"source\":\"OFFLINE\"}]"));
        var db=new ShopRepository(new DriverManagerDataSource()) {
            @Override public List<Map<String,Object>> rows(String sql,Object...args) {
                if(sql.startsWith("SELECT c.schedule_id"))return List.of(course);
                if(sql.startsWith("SELECT l.*"))return List.of(snapshot);
                if(sql.startsWith("SELECT s.schedule_id")){var cancelled=new HashMap<String,Object>();cancelled.put("scheduleId","1");cancelled.put("originalDate","2026-10-02");cancelled.put("adjustedDate",null);return List.of(cancelled);}
                if(sql.startsWith("SELECT m.schedule_id"))return List.of(Map.of("scheduleId","1","studentId","1","studentName","线下生","source","OFFLINE","startLesson",1,"paymentStatus","HISTORICAL"));
                return List.of();
            }
        };
        var service=new TeachingStatisticsService(db);
        var frozen=service.report(new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,9));assertEquals(1,frozen.registered().size());assertFalse(frozen.registered().get(0).containsKey("rosterSnapshot"));
        assertEquals(0,service.report(new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,10)).registered().size()); // next number is retained for cancelled lecture
        assertEquals(1,service.report(new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,11)).registered().size());
        assertEquals(1,service.report(new TeachingStatisticsService.Filter(2026,"秋季","junior","数学",10L,null)).registered().size()); // never multiply enrollment by lecture count
    }
}
