package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.EduTeacherSalaryRecord;
import java.math.BigDecimal;
import org.springframework.beans.BeanUtils;

/** 未确认工资更新课时组成（班课按排课，一对一按到课），保留底薪、固定提成和人次单价。预览不写库。 */
public final class SalaryClassProjection {
    private SalaryClassProjection() {}
    private static BigDecimal n(BigDecimal value) { return value==null?BigDecimal.ZERO:value; }
    private static long n(Long value) { return value==null?0:value; }
    private static BigDecimal fees(EduTeacherSalaryRecord r) { return n(r.getPrimaryClassAmount()).add(n(r.getJhClassAmount())).add(n(r.getSpecialClassAmount())).add(n(r.getPrimary1on1Amount())).add(n(r.getJunior1on1Amount())).add(n(r.getSenior1on1Amount())); }
    private static BigDecimal hours(EduTeacherSalaryRecord r) { return n(r.getPrimaryClassHours()).add(n(r.getJhClassHours())).add(n(r.getSpecialClassHours())).add(n(r.getPrimary1on1Hours())).add(n(r.getJunior1on1Hours())).add(n(r.getSenior1on1Hours())); }
    private static long count(EduTeacherSalaryRecord r) { return n(r.getPrimaryClassCount())+n(r.getJhClassCount())+n(r.getSpecialClassCount())+n(r.getPrimary1on1Count())+n(r.getJunior1on1Count())+n(r.getSenior1on1Count()); }
    public static EduTeacherSalaryRecord apply(EduTeacherSalaryRecord saved,EduTeacherSalaryRecord calculated) {
        if("1".equals(saved.getConfirmStatus()))return saved;
        var result=new EduTeacherSalaryRecord();BeanUtils.copyProperties(saved,result);
        BigDecimal delta=fees(calculated).subtract(fees(saved));
        BigDecimal total=n(saved.getTotalAmount()).add(delta);
        if(total.signum()<0 || total.compareTo(new BigDecimal("99999999.99"))>0)throw new ServiceException("课时工资调整后金额超出范围，请核对工资记录");
        result.setTotalAmount(total.setScale(2));
        result.setLessonAmount(n(saved.getLessonAmount()).add(delta).setScale(2));
        result.setTotalHours(n(saved.getTotalHours()).subtract(hours(saved)).add(hours(calculated)).setScale(2));
        result.setTotalLessons(n(saved.getTotalLessons())-count(saved)+count(calculated));
        result.setPrimaryClassCount(calculated.getPrimaryClassCount());result.setPrimaryClassHours(calculated.getPrimaryClassHours());result.setPrimaryClassAmount(calculated.getPrimaryClassAmount());
        result.setJhClassCount(calculated.getJhClassCount());result.setJhClassHours(calculated.getJhClassHours());result.setJhClassAmount(calculated.getJhClassAmount());
        result.setSpecialClassCount(calculated.getSpecialClassCount());result.setSpecialClassHours(calculated.getSpecialClassHours());result.setSpecialClassAmount(calculated.getSpecialClassAmount());
        result.setPrimary1on1Count(calculated.getPrimary1on1Count());result.setPrimary1on1Hours(calculated.getPrimary1on1Hours());result.setPrimary1on1Amount(calculated.getPrimary1on1Amount());
        result.setJunior1on1Count(calculated.getJunior1on1Count());result.setJunior1on1Hours(calculated.getJunior1on1Hours());result.setJunior1on1Amount(calculated.getJunior1on1Amount());
        result.setSenior1on1Count(calculated.getSenior1on1Count());result.setSenior1on1Hours(calculated.getSenior1on1Hours());result.setSenior1on1Amount(calculated.getSenior1on1Amount());
        return result;
    }
}
