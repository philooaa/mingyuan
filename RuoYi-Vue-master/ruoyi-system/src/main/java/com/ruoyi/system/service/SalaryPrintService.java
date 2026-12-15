package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.EduTeacherSalaryRecord;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Shares the dashboard monthly calculation, including settled amounts and unsaved estimates. */
@Service
public class SalaryPrintService {
    private final DashboardTeacherSalaryService teachers;
    private final StaffSalaryService staff;
    public SalaryPrintService(DashboardTeacherSalaryService teachers,StaffSalaryService staff) {this.teachers=teachers;this.staff=staff;}
    public static void validate(String month,String scope) {
        try {
            if(month==null || !month.matches("\\d{4}-(0[1-9]|1[0-2])") || YearMonth.parse(month).getYear()<2000 || YearMonth.parse(month).getYear()>2100 || !Set.of("teachers","staff").contains(scope))throw new IllegalArgumentException();
        } catch(RuntimeException e) {throw new ServiceException("请选择有效的工资月份和人员类别");}
    }
    static BigDecimal n(Object value) {return value==null?BigDecimal.ZERO:new BigDecimal(value.toString());}
    private static Map<String,Object> row(String id,String name,String role,String status) {
        var row=new LinkedHashMap<String,Object>();row.put("id",id);row.put("name",name);row.put("role",role);row.put("status",status);row.put("scope","教师".equals(role)?"teachers":"staff");
        for(String key:List.of("base","count","price","attendance","classes","singles","commission","other","total"))row.put(key,BigDecimal.ZERO);
        return row;
    }
    static Map<String,Object> teacher(EduTeacherSalaryRecord r) {
        var row=row(r.getTeacherId().toString(),Objects.toString(r.getTeacherName(),"未命名教师"),"教师","1".equals(r.getConfirmStatus())?"已确认":"预估");
        row.put("base",n(r.getBaseSalary()));row.put("count",n(r.getClassAttendanceCount()));row.put("price",n(r.getClassAttendanceUnitPrice()));row.put("attendance",n(r.getClassAttendanceCommission()));
        BigDecimal classes=n(r.getPrimaryClassAmount()).add(n(r.getJhClassAmount())).add(n(r.getSpecialClassAmount()));
        BigDecimal singles=n(r.getPrimary1on1Amount()).add(n(r.getJunior1on1Amount())).add(n(r.getSenior1on1Amount()));
        row.put("classes",classes);row.put("singles",singles);row.put("commission",n(r.getCommissionAmount()));row.put("total",n(r.getTotalAmount()));
        row.put("other",n(r.getTotalAmount()).subtract(n(r.getBaseSalary())).subtract(classes).subtract(singles).subtract(n(r.getCommissionAmount())).subtract(n(r.getClassAttendanceCommission())));
        return row;
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> rows(String month,String scope) {
        validate(month,scope);var result=new LinkedHashMap<String,Map<String,Object>>();
        if("teachers".equals(scope))for(var r:teachers.month(month))result.put(r.getTeacherId().toString(),teacher(r));
        if("staff".equals(scope))for(var r:staff.salaries(month)) {
            String id=r.get("userId").toString();var row=row(id,Objects.toString(r.get("employeeName"),"未命名员工"),"综合岗",r.get("recordId")==null?"预估":"已保存");result.put(id,row);
            row.put("base",n(r.get("baseSalary")));
            row.put("commission",n(r.get("commissionAmount")));
            row.put("total",n(r.get("totalAmount")));
        }
        return result.values().stream().sorted(Comparator.comparing(r->r.get("name").toString())).toList();
    }
    public static List<Map<String,Object>> selected(List<Map<String,Object>> rows,List<String> ids) {
        if(ids==null || ids.isEmpty() || ids.size()>1000 || ids.stream().anyMatch(id->id==null || !id.matches("[1-9]\\d{0,18}")) || new HashSet<>(ids).size()!=ids.size())throw new ServiceException("请勾选需要打印的员工");
        var selected=rows.stream().filter(r->ids.contains(r.get("id").toString())).toList();
        if(selected.size()!=ids.size())throw new ServiceException("人员工资数据已变化，请刷新后重新勾选");
        return selected;
    }
}
