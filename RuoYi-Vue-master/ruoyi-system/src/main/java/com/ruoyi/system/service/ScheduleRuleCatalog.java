package com.ruoyi.system.service;

import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.EduCourseSchedule;
import com.ruoyi.system.shop.ShopRepository;
import java.time.LocalDate;
import java.util.*;

/** Caller owns the transaction. Rules are matched by effective calendar, never by label or lesson count. */
public final class ScheduleRuleCatalog {
    public static final String EMPTY = "暂无排课";
    private final ShopRepository db;
    private final String operator;
    private final Map<List<LocalDate>, Rule> rules = new LinkedHashMap<>();
    private int created;
    private boolean preview;

    private record Rule(long id, String name, long version) {}
    public ScheduleRuleCatalog(ShopRepository db, String operator) {
        this.db = db;
        this.operator = operator;
        // Lock in ID order so simultaneous imports cannot create duplicate templates.
        for (var r : db.rows("SELECT rule_id,rule_name,version FROM edu_schedule_rule WHERE status='0' AND del_flag='0' ORDER BY rule_id FOR UPDATE")) {
            long id = Long.parseLong(r.get("ruleId").toString());
            var dates = db.rows("SELECT class_date FROM edu_schedule_rule_date WHERE rule_id=? ORDER BY class_date FOR UPDATE",id)
                    .stream().map(d -> ScheduleCalendar.date(d.get("classDate"))).toList();
            String name = r.get("ruleName").toString();
            if (!dates.isEmpty() || EMPTY.equals(name))
                rules.putIfAbsent(dates,new Rule(id,name,Long.parseLong(r.get("version").toString())));
        }
    }

    private Rule resolve(SortedSet<LocalDate> actual) {
        return rules.computeIfAbsent(List.copyOf(actual), dates -> {
            String name = dates.isEmpty() ? EMPTY : "自动排课 " + actual.first() + " 至 " + actual.last() + " · " + dates.size() + "讲";
            if (preview) return new Rule(-(++created),name,1);
            var values = new LinkedHashMap<String,Object>();
            values.put("rule_name",name);
            values.put("create_by",operator);
            values.put("update_by",operator);
            values.put("create_time",new java.sql.Timestamp(System.currentTimeMillis()));
            values.put("update_time",values.get("create_time"));
            long id = db.insert("edu_schedule_rule",values);
            if (!dates.isEmpty()) {
                name += " #" + id;
                db.jdbc().update("UPDATE edu_schedule_rule SET rule_name=? WHERE rule_id=?",name,id);
                db.jdbc().batchUpdate("INSERT INTO edu_schedule_rule_date(rule_id,class_date) VALUES (?,?)",
                        dates, 200, (ps,d) -> { ps.setLong(1,id); ps.setDate(2,java.sql.Date.valueOf(d)); });
            }
            created++;
            return new Rule(id,name,1);
        });
    }

    public static List<Map<String,Object>> lockAdjustments(ShopRepository db, Long id, String term, String period) {
        return db.rows("""
            SELECT a.original_date,a.adjusted_date FROM edu_schedule_adjustment a
            WHERE a.schedule_id=? OR (a.schedule_id=0 AND a.term_name=? AND a.period_name=?
              AND NOT EXISTS (SELECT 1 FROM edu_schedule_adjustment x WHERE x.schedule_id=? AND x.original_date=a.original_date))
            ORDER BY a.original_date FOR UPDATE
            """, id,term,period,id);
    }

    // Templates describe actual dates. Course snapshots retain the input dates of moves/stops
    // so the existing adjustment history is still reversible and applied exactly once.
    public void convert(EduCourseSchedule course) {
        var changes = lockAdjustments(db,course.getScheduleId(),course.getTermName(),course.getPeriodName());
        var originals = ScheduleCalendar.dates(course,List.of());
        var actual = originals.isEmpty() ? originals : ScheduleCalendar.customDates(originals,changes);
        var rule = resolve(actual);
        course.setScheduleRuleId(rule.id());
        course.setScheduleRuleName(rule.name());
        course.setScheduleRuleVersion(rule.version());
        snapshot(course,originals);
        if (!ScheduleCalendar.dates(course,changes).equals(actual)) throw new ServiceException("转换前后上课日期不一致");
    }

    public void materialize(EduCourseSchedule course,SortedSet<LocalDate> actual) {
        var rule=resolve(actual);
        course.setScheduleRuleId(rule.id());
        course.setScheduleRuleName(rule.name());
        course.setScheduleRuleVersion(rule.version());
        snapshot(course,actual);
    }

    public static void apply(ShopRepository db, EduCourseSchedule course) {
        if (course.getScheduleRuleId()==null || course.getScheduleRuleVersion()==null) throw new ServiceException("请选择排课规则并刷新确认");
        var rules = db.rows("SELECT rule_name,version FROM edu_schedule_rule WHERE rule_id=? AND status='0' AND del_flag='0' FOR UPDATE",course.getScheduleRuleId());
        if (rules.isEmpty()) throw new ServiceException("排课规则不存在或已停用");
        var rule = rules.get(0);
        if (!course.getScheduleRuleVersion().equals(Long.valueOf(rule.get("version").toString())))
            throw new ServiceException("排课规则已修改，请刷新后重新选择");
        String name=rule.get("ruleName").toString();
        var dates = new TreeSet<LocalDate>();
        for (var row:db.rows("SELECT class_date FROM edu_schedule_rule_date WHERE rule_id=? ORDER BY class_date FOR UPDATE",course.getScheduleRuleId()))
            dates.add(ScheduleCalendar.date(row.get("classDate")));
        if (dates.isEmpty() && !EMPTY.equals(name)) throw new ServiceException("排课规则没有上课日期");
        course.setScheduleRuleName(name);
        snapshot(course,dates);
    }

    public static void snapshot(EduCourseSchedule course, SortedSet<LocalDate> dates) {
        course.setClassPattern(ScheduleCalendar.CUSTOM_DATES);
        course.setStartDate(dates.isEmpty() ? null : java.sql.Date.valueOf(dates.first()));
        course.setEndDate(dates.isEmpty() ? null : java.sql.Date.valueOf(dates.last()));
        course.setCustomDatesJson(JSON.toJSONString(dates.stream().map(LocalDate::toString).toList()));
    }

    public static void save(ShopRepository db, EduCourseSchedule s) {
        db.jdbc().update("""
            UPDATE edu_course_schedule SET schedule_rule_id=?,schedule_rule_name=?,schedule_rule_version=?,custom_dates=?,
                class_pattern=?,start_date=?,end_date=? WHERE schedule_id=?
            """,s.getScheduleRuleId(),s.getScheduleRuleName(),s.getScheduleRuleVersion(),s.getCustomDatesJson(),
            s.getClassPattern(),s.getStartDate(),s.getEndDate(),s.getScheduleId());
    }

    /** One-time conversion. Run inside a single transaction after a backup. */
    public static Map<String,Integer> migrate(ShopRepository db, boolean preview) {
        var courses = db.rows("""
            SELECT schedule_id,term_name,period_name,class_pattern,start_date,end_date
            FROM edu_course_schedule s WHERE s.del_flag='0' AND COALESCE(s.class_mode,'1')='1'
              AND COALESCE(s.class_pattern,'')<>'CUSTOM_DATES'
              AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.schedule_id=s.schedule_id)
            ORDER BY schedule_id FOR UPDATE
            """);
        var catalog = new ScheduleRuleCatalog(db,"schedule-conversion");
        catalog.preview=preview;
        int pending=0, lessons=0;
        for (var row : courses) {
            var s = new EduCourseSchedule();
            s.setScheduleId(Long.valueOf(row.get("scheduleId").toString()));
            s.setTermName((String)row.get("termName"));
            s.setPeriodName((String)row.get("periodName"));
            s.setClassPattern((String)row.get("classPattern"));
            if (row.get("startDate")!=null) s.setStartDate(java.sql.Date.valueOf(ScheduleCalendar.date(row.get("startDate"))));
            if (row.get("endDate")!=null) s.setEndDate(java.sql.Date.valueOf(ScheduleCalendar.date(row.get("endDate"))));
            var changes = lockAdjustments(db,s.getScheduleId(),s.getTermName(),s.getPeriodName());
            var before = ScheduleCalendar.dates(s,changes);
            catalog.convert(s);
            if (before.isEmpty()) pending++;
            lessons+=before.size();
            if (preview) continue;
            save(db,s);
            var saved = db.one("SELECT class_pattern,custom_dates,start_date,end_date FROM edu_course_schedule WHERE schedule_id=?",s.getScheduleId());
            if (!before.equals(ScheduleCalendar.dates(saved,changes))) throw new ServiceException("课表校验失败 "+s.getScheduleId());
        }
        return Map.of("converted",courses.size(),"created",catalog.created,"pending",pending,"lessons",lessons);
    }
}
