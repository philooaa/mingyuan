package com.ruoyi.system.service;
import com.ruoyi.system.domain.EduTeacherSalaryRecord;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SalaryClassProjectionTest {
 @Test void draftsRefreshOnlyClassComponentsAndRepeatedPreviewDoesNotDoubleCount(){
  var saved=new EduTeacherSalaryRecord();saved.setRecordId(1L);saved.setConfirmStatus("0");saved.setBaseSalary(new BigDecimal("1000"));saved.setTotalAmount(new BigDecimal("1236.75"));saved.setLessonAmount(new BigDecimal("200"));saved.setPrimaryClassAmount(new BigDecimal("200"));saved.setPrimaryClassHours(new BigDecimal("2"));saved.setPrimaryClassCount(1L);saved.setTotalHours(new BigDecimal("2"));saved.setTotalLessons(1L);saved.setClassAttendanceUnitPrice(new BigDecimal("2.35"));
  var calc=new EduTeacherSalaryRecord();calc.setPrimaryClassAmount(new BigDecimal("300"));calc.setPrimaryClassHours(new BigDecimal("3"));calc.setPrimaryClassCount(2L);
  var result=SalaryClassProjection.apply(saved,calc);assertEquals(new BigDecimal("1336.75"),result.getTotalAmount());assertEquals(new BigDecimal("1000"),result.getBaseSalary());assertEquals(new BigDecimal("2.35"),result.getClassAttendanceUnitPrice());assertEquals(2L,result.getTotalLessons());assertEquals(new BigDecimal("3.00"),result.getTotalHours());assertEquals(result.getTotalAmount(),SalaryClassProjection.apply(result,calc).getTotalAmount());assertEquals(new BigDecimal("1236.75"),saved.getTotalAmount());
 }
 @Test void confirmedWagesRemainSaved(){var saved=new EduTeacherSalaryRecord();saved.setConfirmStatus("1");assertSame(saved,SalaryClassProjection.apply(saved,new EduTeacherSalaryRecord()));}
 @Test void draftSinglePayUsesTheLatestApprovedHoursWithoutChangingBaseOrCommissionPrice(){
  var old=new EduTeacherSalaryRecord();old.setTotalAmount(new BigDecimal("1400.00"));old.setBaseSalary(new BigDecimal("1000.00"));old.setLessonAmount(new BigDecimal("400.00"));old.setJunior1on1Amount(new BigDecimal("400.00"));old.setJunior1on1Hours(new BigDecimal("2.00"));old.setJunior1on1Count(1L);old.setTotalHours(new BigDecimal("2.00"));old.setTotalLessons(1L);old.setClassAttendanceUnitPrice(new BigDecimal("2.35"));
  var calc=new EduTeacherSalaryRecord();calc.setJunior1on1Amount(new BigDecimal("300.00"));calc.setJunior1on1Hours(new BigDecimal("1.50"));calc.setJunior1on1Count(1L);
  var result=SalaryClassProjection.apply(old,calc);assertEquals(new BigDecimal("1300.00"),result.getTotalAmount());assertEquals(new BigDecimal("1.50"),result.getTotalHours());assertEquals(new BigDecimal("1000.00"),result.getBaseSalary());assertEquals(new BigDecimal("2.35"),result.getClassAttendanceUnitPrice());assertEquals(1L,result.getTotalLessons());
 }
}
