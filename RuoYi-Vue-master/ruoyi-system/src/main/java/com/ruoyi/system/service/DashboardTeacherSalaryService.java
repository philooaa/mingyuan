package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.domain.EduTeacherSalaryRecord;
import com.ruoyi.system.mapper.EduTeacherSalaryRecordMapper;
import com.ruoyi.system.shop.ShopRepository;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 看板中的单个教师月工资明细及人次调整，不触发其他教师的工资重算。 */
@Service
public class DashboardTeacherSalaryService {
    private final ShopRepository db;
    private final EduTeacherSalaryRecordMapper records;
    private final IEduTeacherSalaryRecordService payroll;
    private final TeacherClassAttendanceService attendance;

    public DashboardTeacherSalaryService(ShopRepository db, EduTeacherSalaryRecordMapper records,
            IEduTeacherSalaryRecordService payroll, TeacherClassAttendanceService attendance) {
        this.db=db;this.records=records;this.payroll=payroll;this.attendance=attendance;
    }

    public record AttendanceEdit(BigDecimal count, Long recordId, BigDecimal expectedTotalAmount,
        Long expectedCount, BigDecimal expectedUnitPrice, BigDecimal expectedCommission) {}

    private void validate(long teacherId, String month) {
        try {
            if (teacherId<=0 || month==null || !month.matches("\\d{4}-\\d{2}")) throw new IllegalArgumentException();
            int year=YearMonth.parse(month).getYear();
            if (year<2000 || year>2100) throw new IllegalArgumentException();
        } catch (RuntimeException e) { throw new ServiceException("请选择有效教师和工资月份"); }
    }

    private EduTeacherSalaryRecord preview(long teacherId, String month) {
        return payroll.previewMonth(month).stream().filter(r -> Objects.equals(r.getTeacherId(),teacherId))
            .findFirst().orElseThrow(() -> new ServiceException("教师不存在或无法计算工资"));
    }

    public Map<String,Object> detail(long teacherId, String month) {
        validate(teacherId,month);
        var saved=records.selectRecordByTeacherMonth(teacherId,month);
        var record=saved==null || !"1".equals(saved.getConfirmStatus()) ? preview(teacherId,month) : saved;
        Map<String,Object> counts=null;
        String unavailable=null;
        try { counts=attendance.counts(teacherId,month); }
        catch (ServiceException e) { unavailable=e.getMessage(); }
        return view(record,saved==null,counts,unavailable);
    }

    private Map<String,Object> view(EduTeacherSalaryRecord record, boolean missing,
            Map<String,Object> counts, String unavailable) {
        var result=new LinkedHashMap<String,Object>();
        result.put("record",record);result.put("missing",missing);result.put("attendance",counts);
        result.put("attendanceError",unavailable);
        try {
            result.put("lessonDetails",payroll.lessonDetails(record.getTeacherId(),record.getSalaryMonth(),money(record.getClassAttendanceUnitPrice())));
        } catch(ServiceException e) { result.put("lessonDetailsError",e.getMessage()); }
        result.put("lessonDetailsBasis","CURRENT_SCHEDULE_AND_RATES");
        // 历史手录或总额修改不能冒充底薪或课时费，单独展示差额。
        result.put("otherAdjustment",money(record.getTotalAmount()).subtract(money(record.getBaseSalary()))
            .subtract(money(record.getLessonAmount())).subtract(money(record.getCommissionAmount()))
            .subtract(money(record.getClassAttendanceCommission())));
        return result;
    }

    static BigDecimal money(BigDecimal value) { return value==null ? BigDecimal.ZERO : value; }

    static BigDecimal adjustedTotal(EduTeacherSalaryRecord record, long count) {
        BigDecimal commission=TeacherClassAttendanceService.commission(count,record.getClassAttendanceUnitPrice());
        BigDecimal total=money(record.getTotalAmount()).subtract(money(record.getClassAttendanceCommission())).add(commission);
        if (total.signum()<0 || total.compareTo(new BigDecimal("99999999.99"))>0)
            throw new ServiceException("调整后的工资总额超出范围，请先核对原工资总额");
        return total.setScale(2);
    }

    private void checkExpected(EduTeacherSalaryRecord record, boolean missing, AttendanceEdit body) {
        if (body==null || !Objects.equals(missing?null:record.getRecordId(),body.recordId())
            || body.expectedTotalAmount()==null || body.expectedCount()==null || body.expectedUnitPrice()==null || body.expectedCommission()==null
            || money(record.getTotalAmount()).compareTo(body.expectedTotalAmount())!=0
            || (record.getClassAttendanceCount()==null?0:record.getClassAttendanceCount())!=body.expectedCount()
            || money(record.getClassAttendanceUnitPrice()).compareTo(body.expectedUnitPrice())!=0
            || money(record.getClassAttendanceCommission()).compareTo(body.expectedCommission())!=0)
            throw new ServiceException("工资或单价已变化，请刷新明细后重试");
    }

    @Transactional(rollbackFor=Exception.class)
    public Map<String,Object> adjust(long teacherId,String month,AttendanceEdit body) {
        validate(teacherId,month);
        if(body==null)throw new ServiceException("请填写有效人次");
        // 同一教师的创建与编辑串行，防止并发创建以及覆盖旧的工资金额。
        if(db.rows("SELECT user_id FROM sys_user WHERE user_id=? FOR UPDATE",teacherId).isEmpty())
            throw new ServiceException("教师不存在");
        db.rows("SELECT record_id FROM edu_teacher_salary_record WHERE teacher_id=? AND salary_month=? AND del_flag='0' FOR UPDATE",teacherId,month);
        var saved=records.selectRecordByTeacherMonth(teacherId,month);
        boolean missing=saved==null;
        if(missing && !SecurityUtils.hasPermi("system:salaryRecord:add"))throw new ServiceException("没有新增工资权限");
        var record=missing || !"1".equals(saved.getConfirmStatus()) ? preview(teacherId,month) : saved;
        checkExpected(record,missing,body);
        attendance.saveCount(teacherId,month,body.count());
        // 自动统计不受人次覆盖影响；手填整数校验由共享服务完成。
        long count=body.count()==null ? TeacherClassAttendanceService.automaticCounts(records.selectMonthlySessions(month)).getOrDefault(teacherId,0L) : body.count().longValueExact();
        BigDecimal total=adjustedTotal(record,count);
        BigDecimal commission=TeacherClassAttendanceService.commission(count,record.getClassAttendanceUnitPrice());
        record.setClassAttendanceCount(count);record.setClassAttendanceCommission(commission);record.setTotalAmount(total);
        if(missing) {
            record.setCreateBy(SecurityUtils.getUsername());record.setConfirmStatus("0");record.setDelFlag("0");
            records.insertRecord(record);
        } else {
            record.setUpdateBy(SecurityUtils.getUsername());
            if(records.updateRecord(record)!=1)throw new ServiceException("工资保存失败，请刷新后重试");
        }
        // Mapper 写入会清理本次事务的查询缓存，返回实际已保存的人次状态。
        return view(record,false,attendance.counts(teacherId,month),null);
    }
    public java.util.List<EduTeacherSalaryRecord> month(String salaryMonth) { return payroll.previewMonth(salaryMonth); }

    /** 手工总额修改也先采用同一份班课预览，避免预览与已保存金额不一致而无法编辑。 */
    @Transactional(rollbackFor=Exception.class)
    public void editTotal(long recordId,BigDecimal amount,BigDecimal expected) {
        var lock=db.rows("SELECT teacher_id,salary_month FROM edu_teacher_salary_record WHERE record_id=? AND del_flag='0'",recordId);
        if(lock.isEmpty())throw new ServiceException("工资记录不存在");
        long teacherId=Long.parseLong(lock.get(0).get("teacherId").toString());String month=lock.get(0).get("salaryMonth").toString();
        db.rows("SELECT user_id FROM sys_user WHERE user_id=? FOR UPDATE",teacherId);
        db.rows("SELECT record_id FROM edu_teacher_salary_record WHERE record_id=? AND del_flag='0' FOR UPDATE",recordId);
        var saved=records.selectRecordById(recordId);
        if(saved==null || !"0".equals(saved.getDelFlag()))throw new ServiceException("工资记录不存在");
        var current="1".equals(saved.getConfirmStatus())?saved:preview(teacherId,month);
        if(expected==null || money(current.getTotalAmount()).compareTo(expected)!=0)throw new ServiceException("工资记录已变化，请刷新后重试");
        current.setTotalAmount(amount);current.setUpdateBy(SecurityUtils.getUsername());
        if(records.updateRecord(current)!=1)throw new ServiceException("工资保存失败，请刷新后重试");
    }
    @Transactional(rollbackFor=Exception.class)
    public void createTotal(long teacherId,String month,BigDecimal amount) {
        validate(teacherId,month);
        db.rows("SELECT user_id FROM sys_user WHERE user_id=? FOR UPDATE",teacherId);
        if(!db.rows("SELECT record_id FROM edu_teacher_salary_record WHERE teacher_id=? AND salary_month=? AND del_flag='0' FOR UPDATE",teacherId,month).isEmpty())
            throw new ServiceException("该教师本月已有记录，请刷新后核对");
        var record=preview(teacherId,month);
        record.setTotalAmount(amount);record.setConfirmStatus("0");record.setDelFlag("0");
        record.setCreateBy(SecurityUtils.getUsername());record.setRemark("看板手工录入总额，保留薪资组成，差额单独展示");
        if(records.insertRecord(record)!=1)throw new ServiceException("工资保存失败，请刷新后重试");
    }
}
