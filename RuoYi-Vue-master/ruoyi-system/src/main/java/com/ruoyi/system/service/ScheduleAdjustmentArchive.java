package com.ruoyi.system.service;

import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.EduCourseSchedule;
import com.ruoyi.system.shop.ShopRepository;
import java.time.LocalDate;
import java.util.*;

/** Explicit maintenance operation. Caller backs up the database, archives the supplied snapshot and owns the transaction. */
public final class ScheduleAdjustmentArchive {
    private ScheduleAdjustmentArchive() {}
    public static Map<String,Object> run(ShopRepository db, java.util.function.Consumer<Map<String,Object>> archive) {
        var adjustments=db.rows("SELECT * FROM edu_schedule_adjustment ORDER BY adjustment_id FOR UPDATE");
        if(adjustments.isEmpty())return Map.of("archived",0,"courses",0);
        var courses=db.rows("SELECT * FROM edu_course_schedule WHERE del_flag='0' ORDER BY schedule_id FOR UPDATE");
        var lessons=db.rows("SELECT * FROM edu_attendance_lesson ORDER BY lesson_id FOR UPDATE");
        var originalLessons=JSON.parseArray(JSON.toJSONString(lessons),Map.class);
        var grouped=new HashMap<String,List<Map<String,Object>>>();
        for(var l:lessons)grouped.computeIfAbsent(l.get("scheduleId").toString(),k->new ArrayList<>()).add(l);
        var dates=new LinkedHashMap<Long,SortedSet<LocalDate>>();
        for(var c:courses) {
            long id=Long.parseLong(c.get("scheduleId").toString());
            var changes=ScheduleRuleCatalog.lockAdjustments(db,id,(String)c.get("termName"),(String)c.get("periodName"));
            if(changes.isEmpty())continue;
            var actual=ScheduleCalendar.dates(c,changes);
            if("2".equals(c.get("classMode")) || !db.rows("SELECT schedule_id FROM edu_attendance_makeup_session WHERE schedule_id=?",id).isEmpty()) {
                if(!actual.equals(ScheduleCalendar.dates(c,List.of())))throw new ServiceException("独立预约或补课仍依赖调课记录，请先处理课程 "+id);
                continue;
            }
            if(!ScheduleCalendar.CUSTOM_DATES.equals(c.get("classPattern")))throw new ServiceException("请先转换班课 "+id);
            var existing=grouped.getOrDefault(String.valueOf(id),List.of());
            var present=new TreeSet<LocalDate>();
            for(var l:existing)if(LessonOrder.active(l)) {
                var day=ScheduleCalendar.date(l.get("classDate"));
                if(!present.add(day)||!actual.contains(day))throw new ServiceException("课次日期与实际课表不一致 "+id);
            }
            // An incomplete materialization is permitted. Every existing identity must still have a matching actual date.
            dates.put(id,actual);
        }
        var snapshot=new LinkedHashMap<String,Object>();
        snapshot.put("adjustments",adjustments);snapshot.put("courses",courses);snapshot.put("lessons",originalLessons);
        archive.accept(snapshot);
        var catalog=new ScheduleRuleCatalog(db,"adjustment-archive");
        int activeDates=0,renamed=0;
        for(var entry:dates.entrySet()) {
            long id=entry.getKey();var actual=entry.getValue();
            var existing=grouped.getOrDefault(String.valueOf(id),List.of());
            var occupied=new HashSet<LocalDate>();
            for(var l:existing)occupied.add(ScheduleCalendar.date(l.get("originalDate")));
            occupied.addAll(actual);
            var available=new TreeSet<LocalDate>(occupied);
            available.removeAll(actual);
            for(var l:existing)if(!LessonOrder.active(l))available.remove(ScheduleCalendar.date(l.get("originalDate")));
            var targets=new LinkedHashMap<Object,LocalDate>();
            LocalDate spare=LocalDate.of(1001,1,1);
            for(var l:existing) {
                LocalDate original=ScheduleCalendar.date(l.get("originalDate"));
                LocalDate target=LessonOrder.active(l)?ScheduleCalendar.date(l.get("classDate")):original;
                if(!LessonOrder.active(l)&&actual.contains(original)) {
                    if(available.isEmpty())throw new ServiceException("停课日期与新日期存在无法保留的关联，请先核对课程 "+id);
                    target=available.pollFirst();
                }
                if(!original.equals(target))targets.put(l.get("lessonId"),target);
            }
            // Release unique original-date keys together before placing move destinations.
            for(var key:targets.keySet()) {
                while(occupied.contains(spare))spare=spare.plusDays(1);
                db.jdbc().update("UPDATE edu_attendance_lesson SET original_date=? WHERE lesson_id=?",java.sql.Date.valueOf(spare),key);
                occupied.add(spare);
            }
            for(var e:targets.entrySet())db.jdbc().update("UPDATE edu_attendance_lesson SET original_date=? WHERE lesson_id=?",java.sql.Date.valueOf(e.getValue()),e.getKey());
            renamed+=targets.size();
            var course=new EduCourseSchedule();course.setScheduleId(id);
            catalog.materialize(course,actual);ScheduleRuleCatalog.save(db,course);
            var saved=db.one("SELECT * FROM edu_course_schedule WHERE schedule_id=?",id);
            if(!actual.equals(ScheduleCalendar.dates(saved,List.of())))throw new ServiceException("转换校验失败 "+id);
            activeDates+=actual.size();
        }
        var preserved=db.rows("SELECT * FROM edu_attendance_lesson ORDER BY lesson_id");
        if(preserved.size()!=lessons.size())throw new ServiceException("课次数量发生变化");
        for(int i=0;i<lessons.size();i++) {
            var before=new LinkedHashMap<>(lessons.get(i));var after=new LinkedHashMap<>(preserved.get(i));
            before.remove("originalDate");after.remove("originalDate");
            if(!before.equals(after))throw new ServiceException("课次历史发生变化");
        }
        int deleted=db.jdbc().update("DELETE FROM edu_schedule_adjustment");
        if(deleted!=adjustments.size())throw new ServiceException("调课记录发生并发变化");
        return Map.of("archived",deleted,"courses",dates.size(),"dates",activeDates,"rekeyedLessons",renamed);
    }
}
