package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.EduCourseSchedule;
import com.ruoyi.system.shop.ShopRepository;
import java.time.LocalDate;
import java.util.*;

/** Runs under the course lock. lesson_no is the permanent membership key, not the displayed ordinal. */
public final class ScheduleLessonChange {
    private ScheduleLessonChange() {}
    private record Slot(LocalDate original, LocalDate actual) {}
    private static boolean yes(Object v) { return Boolean.TRUE.equals(v) || "1".equals(String.valueOf(v)); }

    public static void reconcile(ShopRepository db, EduCourseSchedule old, EduCourseSchedule next,
                                 List<Map<String,Object>> changes) {
        long id = old.getScheduleId();
        var previous = ScheduleCalendar.dates(old,List.of());
        var requested = ScheduleCalendar.dates(next,List.of());
        var moves = new HashMap<LocalDate,LocalDate>();
        for (var c:changes) {
            var from = ScheduleCalendar.date(c.get("originalDate"));
            if (from==null || moves.containsKey(from)) throw new ServiceException("调课记录重复，请先核对");
            moves.put(from,ScheduleCalendar.date(c.get("adjustedDate")));
        }
        // A converted template omits cancelled dates and already includes move destinations.
        // Restore the corresponding original keys, including chained postponements.
        var originals = new TreeSet<>(requested);
        var restore = new TreeSet<LocalDate>();
        for (var from : previous) {
            if (!moves.containsKey(from)) continue;
            var to = moves.get(from);
            if (to==null || requested.contains(to)) {
                if (to!=null) originals.remove(to);
                restore.add(from);
            }
        }
        originals.addAll(restore);
        var slots = new ArrayList<Slot>();
        var actuals = new HashSet<LocalDate>();
        for (var from:originals) {
            var to = moves.getOrDefault(from,from);
            if (to==null) continue;
            if (!actuals.add(to)) throw new ServiceException(to+" 调课后出现重复课次");
            slots.add(new Slot(from,to));
        }
        slots.sort(Comparator.comparing(Slot::actual));
        ScheduleRuleCatalog.snapshot(next,originals);
        if (previous.equals(originals)) return;

        var rows = db.rows("""
            SELECT lesson_id,lesson_no,original_date,class_date,cancelled,locked,roster_snapshot IS NOT NULL frozen,
              EXISTS(SELECT 1 FROM edu_attendance_lesson_guest g WHERE g.lesson_id=l.lesson_id OR g.source_lesson_id=l.lesson_id)
              OR EXISTS(SELECT 1 FROM edu_attendance_makeup m WHERE m.source_lesson_id=l.lesson_id OR m.target_lesson_id=l.lesson_id)
              OR EXISTS(SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.source_lesson_id=l.lesson_id) linked
            FROM edu_attendance_lesson l WHERE schedule_id=? ORDER BY class_date,lesson_id FOR UPDATE
            """,id);
        var protectedDates = new HashSet<LocalDate>();
        for (String sql:List.of(
                "SELECT sign_in_id,class_date FROM edu_class_sign_in WHERE schedule_id=? AND del_flag='0' FOR UPDATE",
                "SELECT leave_id,class_date FROM edu_class_leave_request WHERE schedule_id=? AND state IN ('PENDING','APPROVED') FOR UPDATE",
                "SELECT enrollment_id,class_date FROM edu_enrollment WHERE schedule_id=? AND class_date IS NOT NULL AND del_flag='0' FOR UPDATE")) {
            for (var r:db.rows(sql,id)) protectedDates.add(ScheduleCalendar.date(r.get("classDate")));
        }
        if (!db.rows("SELECT attendance_id FROM edu_attendance WHERE schedule_id=? AND attendance_status='1' AND del_flag='0' FOR UPDATE",id).isEmpty())
            throw new ServiceException("存在无法定位讲次的旧版上课记录，请先核对");
        // An unmaterialized course can still have legacy attendance. Its ordinal is based on
        // actual dates, skipping cancellations, just like roster materialization.
        if (rows.isEmpty()) {
            int i=0;
            var ordered = previous.stream().filter(day->moves.getOrDefault(day,day)!=null)
                    .sorted(Comparator.comparing(day->moves.getOrDefault(day,day))).toList();
            for (var from:ordered) {
                var date=moves.getOrDefault(from,from);
                if (protectedDates.remove(date) && (i>=slots.size() || !slots.get(i).equals(new Slot(from,date))))
                    throw locked(i,date);
                i++;
            }
        }
        var updates = new LinkedHashMap<Object,Slot>();
        int index=0;
        for (var row:rows) {
            LocalDate original = ScheduleCalendar.date(row.get("originalDate"));
            LocalDate actual = ScheduleCalendar.date(row.get("classDate"));
            boolean fixed = yes(row.get("locked")) || yes(row.get("frozen")) || yes(row.get("linked"));
            // A stop can be saved before anyone next opens the roster. Do not shift
            // following lessons just because the generated row is still stale.
            if (previous.contains(original) && moves.containsKey(original) && moves.get(original)==null) {
                if ((fixed || protectedDates.contains(actual)) && actual!=null && !yes(row.get("cancelled")))
                    throw new ServiceException("停课与已记录的讲次冲突，请先核对 "+actual);
                if (!yes(row.get("cancelled")) && !fixed)
                    db.jdbc().update("UPDATE edu_attendance_lesson SET cancelled=1,class_date=NULL WHERE lesson_id=? AND locked=0",row.get("lessonId"));
                continue;
            }
            if (yes(row.get("cancelled")) || actual==null) {
                if (originals.contains(original) && moves.getOrDefault(original,original)!=null)
                    throw new ServiceException(original+" 已停课，请通过调课管理恢复");
                continue;
            }
            var target=index<slots.size()?slots.get(index):null;
            boolean attended=protectedDates.remove(actual);
            if (!new Slot(original,actual).equals(target)) {
                if (fixed || attended) throw locked(index,actual);
                updates.put(row.get("lessonId"),target);
            }
            index++;
        }
        if (!protectedDates.isEmpty()) throw new ServiceException("有考勤、请假或预约未匹配讲次，请先核对 "+protectedDates);
        // Release unique (schedule_id, original_date) keys before shifting adjacent dates.
        // No signed or referenced row is updated. All writes roll back on any failure.
        int spare=0;
        for (var key:updates.keySet()) {
            if (db.jdbc().update("UPDATE edu_attendance_lesson SET original_date=? WHERE lesson_id=? AND locked=0",
                    java.sql.Date.valueOf(LocalDate.of(1001,1,1).plusDays(spare++)),key)!=1)
                throw new ServiceException("讲次状态已变化，请刷新");
        }
        for (var entry:updates.entrySet()) {
            var slot=entry.getValue();
            if (slot==null) {
                // Only obsolete, unused, unsubmitted generated placeholders can be removed.
                if (db.jdbc().update("DELETE FROM edu_attendance_lesson WHERE lesson_id=? AND locked=0 AND roster_snapshot IS NULL",entry.getKey())!=1)
                    throw new ServiceException("讲次状态已变化，请刷新");
            } else {
                db.jdbc().update("UPDATE edu_attendance_lesson SET original_date=?,class_date=? WHERE lesson_id=?",
                        java.sql.Date.valueOf(slot.original()),java.sql.Date.valueOf(slot.actual()),entry.getKey());
            }
        }
    }

    private static ServiceException locked(int index,LocalDate date) {
        return new ServiceException("第"+(index+1)+"讲（"+date+"）已有出勤、请假或关联安排，不能改变该讲日期或讲次顺序");
    }
}
