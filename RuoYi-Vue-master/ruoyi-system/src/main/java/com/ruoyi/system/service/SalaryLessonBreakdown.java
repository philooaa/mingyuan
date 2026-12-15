package com.ruoyi.system.service;

import com.ruoyi.system.domain.EduTeacherSalaryConfig;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** 与月工资使用同一批排课/终审签到；仅供核对，不修改工资、排课或考勤。 */
public final class SalaryLessonBreakdown {
    private SalaryLessonBreakdown() {}
    private static BigDecimal n(BigDecimal value) { return value==null?BigDecimal.ZERO:value; }
    private static long number(Object value) { return value==null?0:Long.parseLong(value.toString()); }
    private static String key(Map<String,Object> row) { return row.get("teacherId")+":"+row.get("scheduleId")+":"+ScheduleCalendar.date(row.get("classDate")); }
    private static LocalTime time(Object value) {
        if(value==null)return null;
        if(value instanceof LocalTime t)return t;
        if(value instanceof java.sql.Time t)return t.toLocalTime();
        if(value instanceof java.util.Date d)return Instant.ofEpochMilli(d.getTime()).atZone(ZoneId.systemDefault()).toLocalTime();
        return LocalTime.parse(value.toString());
    }
    public static double hours(Map<String,Object> row,EduTeacherSalaryConfig config) {
        if((Boolean.TRUE.equals(row.get("lessonHoursManual")) || "1".equals(String.valueOf(row.get("lessonHoursManual")))) && row.get("lessonHours")!=null)
            return CourseLessonHours.valid(new BigDecimal(row.get("lessonHours").toString())).doubleValue();
        try {
            var value=CourseLessonHours.duration(time(row.get("startTime")),time(row.get("endTime")));
            if(value!=null && value.signum()>0)return value.doubleValue();
        } catch(RuntimeException ignored) { }
        return config!=null && config.getClassHoursPerSession()!=null?config.getClassHoursPerSession().doubleValue():2.0;
    }
    public static int category(Map<String,Object> row) {
        String stage=String.valueOf(row.get("stage"));
        if("2".equals(String.valueOf(row.get("classMode"))))return "junior".equals(stage)?3:"senior".equals(stage)?4:2;
        return "特价课".equals(String.valueOf(row.get("classType")).trim())?5:"primary".equals(stage)?0:1;
    }
    private static BigDecimal rate(EduTeacherSalaryConfig c,int index) {
        if(c==null)return BigDecimal.ZERO;
        return n(switch(index) {
            case 0->c.getRatePrimaryClass();case 1->c.getRateJhClass();case 2->c.getRatePrimary1on1();
            case 3->c.getRateJunior1on1();case 4->c.getRateSenior1on1();default->c.getRateSpecialClass();
        });
    }
    public static Map<String,Object> calculate(long teacher,String month,EduTeacherSalaryConfig config,
            BigDecimal attendancePrice,List<Map<String,Object>> planned,List<Map<String,Object>> approved) {
        YearMonth selected=YearMonth.parse(month);
        var arrivals=new HashMap<String,Long>();
        for(var source:approved)if(!"2".equals(String.valueOf(source.get("classMode")) ))arrivals.merge(key(source),number(source.get("attendedRows")),Math::addExact);
        var sources=new ArrayList<>(planned);
        var plannedKeys=new HashSet<String>();planned.forEach(row->plannedKeys.add(key(row)));
        for(var source:approved) {
            if("2".equals(String.valueOf(source.get("classMode"))))sources.add(source);
            else if(!plannedKeys.contains(key(source))) {
                var attendanceOnly=new HashMap<String,Object>(source);attendanceOnly.put("attendanceOnly",true);sources.add(attendanceOnly);
            }
        }
        var rows=new ArrayList<Map<String,Object>>();
        var buckets=new HashMap<Integer,List<Map<String,Object>>>();
        double[] monthlyHours=new double[6];
        for(var source:sources) {
            LocalDate date=ScheduleCalendar.date(source.get("classDate"));
            if(number(source.get("teacherId"))!=teacher || date==null || !YearMonth.from(date).equals(selected))continue;
            boolean single="2".equals(String.valueOf(source.get("classMode")));
            long times=single?number(source.get("attendedRows")):1;
            if(times<=0)continue;
            int category=category(source);
            double hours=hours(source,config);
            boolean attendanceOnly=Boolean.TRUE.equals(source.get("attendanceOnly"));
            if(!attendanceOnly)monthlyHours[category]+=hours*times;
            var hourlyRate=rate(config,category);
            var billedHours=BigDecimal.valueOf(attendanceOnly?0:hours*times).setScale(2,RoundingMode.HALF_UP);
            long attended=single?times:arrivals.getOrDefault(key(source),0L);
            var row=new LinkedHashMap<String,Object>();
            row.put("key",key(source));row.put("scheduleId",source.get("scheduleId"));
            row.put("courseName",Objects.toString(source.get("courseClassName"),"课程 "+source.get("scheduleId")));
            row.put("classDate",date.toString());row.put("weekday","周"+"一二三四五六日".charAt(date.getDayOfWeek().getValue()-1));
            row.put("lessonNo",source.getOrDefault("displayLessonNo",source.get("lessonNo")));row.put("classMode",single?"2":"1");
            row.put("payBasis",single?"APPROVED_ATTENDANCE":attendanceOnly?"ATTENDANCE_ONLY":"PLANNED");
            row.put("startTime",Objects.toString(source.get("startTime"),""));row.put("endTime",Objects.toString(source.get("endTime"),""));
            row.put("hours",BigDecimal.valueOf(hours).setScale(2,RoundingMode.HALF_UP).toPlainString());row.put("billingHours",billedHours.toPlainString());
            row.put("rate",hourlyRate.setScale(2,RoundingMode.HALF_UP).toPlainString());
            row.put("amount",billedHours.multiply(hourlyRate).setScale(2,RoundingMode.HALF_UP));
            row.put("roundingAdjustment","0.00");row.put("attendedCount",attended);
            row.put("attendanceCommission",single?"0.00":TeacherClassAttendanceService.commission(attended,attendancePrice).toPlainString());
            row.put("category",category);
            rows.add(row);if(!attendanceOnly)buckets.computeIfAbsent(category,k->new ArrayList<>()).add(row);
        }
        // 月工资按类别汇总后四舍五入；将分位尾差归入该类别末讲，确保逐讲合计可对账。
        for(var entry:buckets.entrySet()) {
            int category=entry.getKey();var group=entry.getValue();
            BigDecimal expected=BigDecimal.valueOf(monthlyHours[category]).setScale(2,RoundingMode.HALF_UP).multiply(rate(config,category)).setScale(2,RoundingMode.HALF_UP);
            BigDecimal actual=group.stream().map(row->(BigDecimal)row.get("amount")).reduce(BigDecimal.ZERO,BigDecimal::add);
            long cents=expected.subtract(actual).movePointRight(2).longValueExact();
            for(int index=group.size()-1;cents!=0;index=(index+group.size()-1)%group.size()) {
                var row=group.get(index);BigDecimal step=new BigDecimal(cents>0?"0.01":"-0.01");
                BigDecimal adjusted=((BigDecimal)row.get("amount")).add(step);
                if(adjusted.signum()<0)continue;
                row.put("amount",adjusted);row.put("roundingAdjustment",new BigDecimal(row.get("roundingAdjustment").toString()).add(step).toPlainString());
                cents+=cents>0?-1:1;
            }
        }
        rows.sort(Comparator.comparing((Map<String,Object> row)->row.get("classDate").toString()).thenComparing(row->row.get("startTime").toString()).thenComparing(row->row.get("key").toString()));
        var groups=new TreeMap<LocalDate,List<Map<String,Object>>>();
        BigDecimal classes=BigDecimal.ZERO,singles=BigDecimal.ZERO,commission=BigDecimal.ZERO;long count=0;
        for(var row:rows) {
            BigDecimal amount=(BigDecimal)row.get("amount");row.put("amount",amount.toPlainString());
            if("2".equals(row.get("classMode")))singles=singles.add(amount);
            else {classes=classes.add(amount);count+=number(row.get("attendedCount"));commission=commission.add(new BigDecimal(row.get("attendanceCommission").toString()));}
            var monday=LocalDate.parse(row.get("classDate").toString()).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            groups.computeIfAbsent(monday,k->new ArrayList<>()).add(row);
        }
        var weeks=new ArrayList<Map<String,Object>>();
        groups.forEach((monday,lessons)->weeks.add(Map.of("weekStart",monday.toString(),"weekEnd",monday.plusDays(6).toString(),"lessons",lessons,
                "lessonAmount",lessons.stream().map(row->new BigDecimal(row.get("amount").toString())).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(2).toPlainString())));
        return Map.of("lessonNumberBasis","CONSUMPTION_LIST","weeks",weeks,"classLessonAmount",classes.setScale(2).toPlainString(),"oneToOneLessonAmount",singles.setScale(2).toPlainString(),
                "totalLessonAmount",classes.add(singles).setScale(2).toPlainString(),"automaticAttendanceCount",count,"automaticAttendanceCommission",commission.setScale(2).toPlainString());
    }
}
