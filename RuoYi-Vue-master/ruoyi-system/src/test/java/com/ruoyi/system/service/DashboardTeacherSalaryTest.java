package com.ruoyi.system.service;
import com.ruoyi.system.domain.EduTeacherSalaryRecord;
import com.ruoyi.common.exception.ServiceException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DashboardTeacherSalaryTest {
 @Test void onlyAttendanceCommissionChangesAndManualTotalDifferenceIsRetained(){
  var r=new EduTeacherSalaryRecord();r.setTotalAmount(new BigDecimal("2000.00"));r.setBaseSalary(new BigDecimal("1000.00"));r.setLessonAmount(new BigDecimal("810.00"));r.setClassAttendanceUnitPrice(new BigDecimal("2.35"));r.setClassAttendanceCommission(new BigDecimal("11.75"));r.setConfirmStatus("1");
  assertEquals(new BigDecimal("2016.45"),DashboardTeacherSalaryService.adjustedTotal(r,12));assertEquals(new BigDecimal("1988.25"),DashboardTeacherSalaryService.adjustedTotal(r,0));
  assertEquals(new BigDecimal("2000.00"),r.getTotalAmount());assertEquals("1",r.getConfirmStatus());assertEquals(new BigDecimal("810.00"),r.getLessonAmount());
 }
 @Test void zeroPriceAndOldNullComponentsRemainValid(){var r=new EduTeacherSalaryRecord();r.setTotalAmount(new BigDecimal("1234.56"));assertEquals(new BigDecimal("1234.56"),DashboardTeacherSalaryService.adjustedTotal(r,100));}
 @Test void rejectsNegativeOrOverflowingAdjustedWages(){
  var r=new EduTeacherSalaryRecord();r.setTotalAmount(new BigDecimal("1.00"));r.setClassAttendanceUnitPrice(new BigDecimal("2.00"));r.setClassAttendanceCommission(new BigDecimal("10.00"));assertThrows(ServiceException.class,()->DashboardTeacherSalaryService.adjustedTotal(r,0));
  r.setTotalAmount(new BigDecimal("99999999.99"));r.setClassAttendanceCommission(BigDecimal.ZERO);assertThrows(ServiceException.class,()->DashboardTeacherSalaryService.adjustedTotal(r,1));
 }
}
