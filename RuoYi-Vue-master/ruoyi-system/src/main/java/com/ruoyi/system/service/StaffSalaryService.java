package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.shop.ShopRepository;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 教务底薪与月提成，与教师课时及人次工资完全独立。 */
@Service
public class StaffSalaryService {
    private final ShopRepository db;
    public StaffSalaryService(ShopRepository db) { this.db=db; }
    private static final String EDUCATION = "EXISTS(SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id AND r.role_key='education' AND r.status='0' AND r.del_flag='0')";
    private static final String NAME = "COALESCE(NULLIF(TRIM(u.nick_name),''),u.user_name)";
    public record ConfigEdit(BigDecimal baseSalary, Integer expectedVersion) {}
    public record MonthEdit(BigDecimal commissionAmount, Integer expectedVersion, Integer configVersion) {}

    static BigDecimal amount(BigDecimal value) {
        if(value==null || value.signum()<0 || value.scale()>2 || value.compareTo(new BigDecimal("99999999.99"))>0)
            throw new ServiceException("金额须为0至99999999.99元，最多两位小数");
        return value.setScale(2);
    }
    static String month(String value) {
        try {
            if(value==null || !value.matches("\\d{4}-(0[1-9]|1[0-2])"))throw new IllegalArgumentException();
            var m=YearMonth.parse(value);
            if(m.getYear()<2000 || m.getYear()>2100)throw new IllegalArgumentException();
            return value;
        } catch(RuntimeException e) {throw new ServiceException("请选择有效工资月份");}
    }
    private static Integer version(Map<String,Object> row) {return row==null?null:Integer.valueOf(row.get("version").toString());}
    private Map<String,Object> config(long user) {
        var rows=db.rows("SELECT base_salary,version FROM edu_staff_salary_config WHERE user_id=?",user);
        return rows.isEmpty()?null:rows.get(0);
    }
    private void lockUser(long user) {
        if(user<=0 || db.rows("SELECT user_id FROM sys_user WHERE user_id=? FOR UPDATE",user).isEmpty())
            throw new ServiceException("人员不存在");
    }
    private void requireEducation(long user) {
        if(db.rows("SELECT u.user_id FROM sys_user u WHERE u.user_id=? AND u.del_flag='0' AND u.status='0' AND "+EDUCATION,user).isEmpty())
            throw new ServiceException("该账号不是在职教务，不能新增薪资标准或月工资");
    }
    public List<Map<String,Object>> people() {
        return db.rows("SELECT u.user_id,"+NAME+" employee_name,u.user_name,u.phonenumber,u.status,c.base_salary,c.version config_version FROM sys_user u LEFT JOIN edu_staff_salary_config c ON c.user_id=u.user_id WHERE u.del_flag='0' AND "+EDUCATION+" ORDER BY u.status,"+NAME+",u.user_id");
    }
    @Transactional(rollbackFor=Exception.class)
    public Map<String,Object> saveConfig(long user,ConfigEdit body,String actor) {
        if(body==null)throw new ServiceException("请填写底薪");
        var base=amount(body.baseSalary());lockUser(user);requireEducation(user);
        var old=config(user);
        if(!Objects.equals(version(old),body.expectedVersion()))throw new ServiceException("底薪标准已变化，请刷新后重试");
        if(old==null)db.jdbc().update("INSERT INTO edu_staff_salary_config(user_id,base_salary,create_by,update_by) VALUES(?,?,?,?)",user,base,actor,actor);
        else db.jdbc().update("UPDATE edu_staff_salary_config SET base_salary=?,version=version+1,update_by=?,update_time=NOW() WHERE user_id=?",base,actor,user);
        return config(user);
    }
    public List<Map<String,Object>> salaries(String salaryMonth) {
        month(salaryMonth);
        // 已保存月工资在离职或角色变更后仍可查；未保存工资仅为在职教务预估。
        return db.rows("SELECT u.user_id,"+NAME+" employee_name,u.status,r.record_id,? salary_month,r.version,c.version config_version,COALESCE(r.base_salary,c.base_salary,0) base_salary,COALESCE(r.commission_amount,0) commission_amount,COALESCE(r.total_amount,c.base_salary,0) total_amount,r.update_time,CASE WHEN r.record_id IS NULL THEN 1 ELSE 0 END missing FROM sys_user u LEFT JOIN edu_staff_salary_config c ON c.user_id=u.user_id LEFT JOIN edu_staff_salary_record r ON r.user_id=u.user_id AND r.salary_month=? WHERE r.record_id IS NOT NULL OR (u.del_flag='0' AND u.status='0' AND "+EDUCATION+") ORDER BY "+NAME+",u.user_id",salaryMonth,salaryMonth);
    }
    @Transactional(rollbackFor=Exception.class)
    public Map<String,Object> saveMonth(long user,String salaryMonth,MonthEdit body,String actor) {
        month(salaryMonth);
        if(body==null)throw new ServiceException("请填写当月提成金额");
        var commission=amount(body.commissionAmount());lockUser(user);
        var rows=db.rows("SELECT * FROM edu_staff_salary_record WHERE user_id=? AND salary_month=? FOR UPDATE",user,salaryMonth);
        var old=rows.isEmpty()?null:rows.get(0);
        if(!Objects.equals(version(old),body.expectedVersion()))throw new ServiceException("月工资已变化，请刷新后重试");
        BigDecimal base;
        if(old==null) {
            requireEducation(user);
            var cfg=config(user);
            if(!Objects.equals(version(cfg),body.configVersion()))throw new ServiceException("底薪标准已变化，请刷新后重试");
            base=cfg==null?BigDecimal.ZERO:new BigDecimal(cfg.get("baseSalary").toString());
        } else base=new BigDecimal(old.get("baseSalary").toString());
        var total=amount(base.add(commission));
        if(old==null)db.jdbc().update("INSERT INTO edu_staff_salary_record(user_id,salary_month,base_salary,commission_amount,total_amount,create_by,update_by) VALUES(?,?,?,?,?,?,?)",user,salaryMonth,base,commission,total,actor,actor);
        else db.jdbc().update("UPDATE edu_staff_salary_record SET commission_amount=?,total_amount=?,version=version+1,update_by=?,update_time=NOW() WHERE user_id=? AND salary_month=?",commission,total,actor,user,salaryMonth);
        return salaries(salaryMonth).stream().filter(r->Long.toString(user).equals(r.get("userId").toString())).findFirst().orElseThrow();
    }
}
