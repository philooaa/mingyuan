package com.ruoyi.system.service;

import static org.junit.jupiter.api.Assertions.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.EduTeacherSalaryRecord;
import com.ruoyi.system.finance.SalaryPrintPdf;
import java.math.BigDecimal;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class SalaryPrintTest {
    static EduTeacherSalaryRecord teacher() {
        var r=new EduTeacherSalaryRecord();r.setTeacherId(9007199254740993L);r.setTeacherName("同名员工");r.setSalaryMonth("2026-12");
        r.setBaseSalary(new BigDecimal("3000"));r.setPrimaryClassAmount(new BigDecimal("120.50"));r.setSpecialClassAmount(new BigDecimal("30"));r.setJunior1on1Amount(new BigDecimal("500"));
        r.setClassAttendanceCount(10L);r.setClassAttendanceUnitPrice(new BigDecimal("2"));r.setClassAttendanceCommission(new BigDecimal("20"));r.setCommissionAmount(new BigDecimal("100"));r.setTotalAmount(new BigDecimal("3700"));r.setConfirmStatus("1");return r;
    }
    @Test void teacherAndStaffPayrollRemainSeparateEvenForTheSameAccount() {
        var teachers=new DashboardTeacherSalaryService(null,null,null,null){@Override public List<EduTeacherSalaryRecord> month(String month){return List.of(teacher());}};
        var staff=new StaffSalaryService(null){@Override public List<Map<String,Object>> salaries(String month){return List.of(Map.of("userId","9007199254740993","employeeName","同名员工","baseSalary","500","commissionAmount","50","totalAmount","550","recordId","5"),Map.of("userId","2","employeeName","同名员工","baseSalary","1000","totalAmount","1000"));}};
        var service=new SalaryPrintService(teachers,staff);
        var rows=service.rows("2026-12","teachers");assertEquals(1,rows.size());
        var dual=rows.stream().filter(r->r.get("id").equals("9007199254740993")).findFirst().orElseThrow();
        assertEquals("教师",dual.get("role"));assertEquals(new BigDecimal("3700"),dual.get("total"));
        BigDecimal parts=BigDecimal.ZERO;for(String key:List.of("base","attendance","classes","singles","commission","other"))parts=parts.add((BigDecimal)dual.get(key));
        assertEquals(0,parts.compareTo((BigDecimal)dual.get("total")));assertEquals(new BigDecimal("-70.50"),dual.get("other"));
        assertEquals(1,service.rows("2026-12","teachers").size());assertEquals(2,service.rows("2026-12","staff").size());
        var sameStaff=service.rows("2026-12","staff").stream().filter(r->dual.get("id").equals(r.get("id"))).findFirst().orElseThrow();
        assertEquals("综合岗",sameStaff.get("role"));assertEquals(new BigDecimal("550"),sameStaff.get("total"));assertEquals(new BigDecimal("500"),sameStaff.get("base"));assertEquals(new BigDecimal("50"),sameStaff.get("commission"));
        assertEquals(dual,SalaryPrintService.selected(rows,List.of("9007199254740993")).get(0));
        for(var ids:List.of(List.<String>of(),List.of("1"),List.of("2","2"),List.of("-2")))assertThrows(ServiceException.class,()->SalaryPrintService.selected(rows,ids));
        assertThrows(ServiceException.class,()->service.rows("2026-13","all"));assertThrows(ServiceException.class,()->service.rows("2026-12","parent"));
        assertThrows(ServiceException.class,()->service.rows("2026-12","all"));
    }
    @Test void landscapePdfRepeatsHeadersAndReconcilesAllRowsAndTotal() throws Exception {
        var rows=new ArrayList<Map<String,Object>>();
        for(int i=0;i<72;i++){var row=SalaryPrintService.teacher(teacher());row.put("name","测试员工姓名"+i);rows.add(row);}
        byte[] pdf=SalaryPrintPdf.render("2026-12","teachers",rows);
        try(var doc=Loader.loadPDF(pdf)) {
            assertTrue(doc.getNumberOfPages()>1);var stripper=new PDFTextStripper();String text=stripper.getText(doc).replaceAll("\\s+","");
            assertTrue(text.contains("2026-12"));assertTrue(text.contains("测试员工姓名71"));assertTrue(text.contains("266400.00"));assertTrue(text.contains("-70.50"));
            for(var page:doc.getPages())assertTrue(page.getMediaBox().getWidth()>page.getMediaBox().getHeight());
            for(int p=1;p<=doc.getNumberOfPages();p++){stripper.setStartPage(p);stripper.setEndPage(p);assertTrue(stripper.getText(doc).contains("教师姓名"));}
        }
    }
    @Test void staffPdfHasOnlyItsOwnFormulaAndTeacherOptionalColumnsAreConditional() throws Exception {
        var row=new LinkedHashMap<String,Object>();row.put("id","1");row.put("name","综合岗测试员工");row.put("scope","staff");row.put("status","已保存");row.put("base",new BigDecimal("3000"));row.put("commission",new BigDecimal("600"));row.put("total",new BigDecimal("3600"));
        try(var doc=Loader.loadPDF(SalaryPrintPdf.render("2026-12","staff",List.of(row)))) {
            String text=new PDFTextStripper().getText(doc).replaceAll("\\s+","");
            assertTrue(text.contains("综合岗工资单"));assertTrue(text.contains("月工资＝底薪＋当月提成金额"));assertTrue(text.contains("3600.00"));
            for(String unwanted:List.of("班课","一对一","人次","其他调整","额外固定提成"))assertFalse(text.contains(unwanted));
        }
        assertThrows(IllegalArgumentException.class,()->SalaryPrintPdf.render("2026-12","teachers",List.of(row)));
        var teacher=SalaryPrintService.teacher(teacher());teacher.put("commission",BigDecimal.ZERO);teacher.put("other",BigDecimal.ZERO);
        try(var doc=Loader.loadPDF(SalaryPrintPdf.render("2026-12","teachers",List.of(teacher)))) {
            String text=new PDFTextStripper().getText(doc).replaceAll("\\s+","");assertFalse(text.contains("其他调整"));assertFalse(text.contains("额外固定提成"));assertTrue(text.contains("班课人次提成"));
        }
    }
}
