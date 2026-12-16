package com.ruoyi.system.service;

import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.core.domain.model.MiniAppSignSubmitBody;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.system.shop.ShopRepository;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Stable scheduled occurrences and effective membership, independent of tuition accounting. */
@Service
public class AttendanceLessonRosterService {
    private static final List<String> SINGLE_CONFIRMED_STATUSES = List.of("1","已确认","报名成功");
    public static final String SINGLE_CONFIRMED_SQL = "('"+String.join("','",SINGLE_CONFIRMED_STATUSES)+"')";

    public static boolean confirmedSingleBooking(String status) {
        return status!=null && SINGLE_CONFIRMED_STATUSES.contains(status);
    }
    private final ShopRepository db;
    public AttendanceLessonRosterService(ShopRepository db) { this.db=db; }
    private static long id(Object value) { return Long.parseLong(String.valueOf(value)); }
    private static String text(Object value) { return value==null?"":String.valueOf(value); }
    private static void require(boolean condition,String message) { if(!condition) throw new ServiceException(message); }
    private static boolean yes(Object value) { return "1".equals(text(value)) || Boolean.TRUE.equals(value); }
    private Set<String> roles() {
        long actor=SecurityUtils.getUserId();
        var user=db.rows("SELECT user_id FROM sys_user WHERE user_id=? AND status='0' AND del_flag='0'",actor);
        require(!user.isEmpty(),"账号不可用");
        var result=new HashSet<String>();
        for(var r:db.rows("SELECT r.role_key FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id WHERE ur.user_id=? AND r.status='0' AND r.del_flag='0'",actor))result.add(text(r.get("roleKey")));
        if(actor==1)result.add("admin");
        return result;
    }
    private void staff() { var r=roles();require(r.contains("admin")||r.contains("business_admin")||r.contains("education"),"仅教务或管理员可维护名单"); }
    private Map<String,Object> course(long schedule) { return db.one("SELECT * FROM edu_course_schedule WHERE schedule_id=? AND del_flag='0'",schedule); }
    public List<Map<String,Object>> courses(String keyword) {
        staff();String like="%"+text(keyword)+"%";
        return db.rows("SELECT c.schedule_id,c.course_class_name course_name,c.course_year year,c.term_name,c.grade_name,c.subject_name,COALESCE(NULLIF(TRIM(u.nick_name),''),u.user_name) teacher_name FROM edu_course_schedule c LEFT JOIN sys_user u ON u.user_id=c.teacher_id WHERE c.del_flag='0' AND COALESCE(c.class_mode,'1')<>'2' AND NOT EXISTS(SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.schedule_id=c.schedule_id) AND c.course_class_name LIKE ? ORDER BY c.course_year DESC,c.schedule_id DESC",like);
    }
    public List<Map<String,Object>> students(String keyword) {
        staff();
        String key=text(keyword).trim();require(key.length()<=100,"搜索内容过长");
        // A bounded, minimal picker: no account, credit or payment data.
        String like="%"+key+"%";
        return db.rows("SELECT st.student_id,st.student_name,st.parent_id,u.phonenumber contact_phone FROM edu_student st LEFT JOIN sys_user u ON u.user_id=st.parent_id WHERE st.del_flag='0' AND (st.parent_id IS NULL OR u.del_flag='0') AND (st.student_name LIKE ? OR u.phonenumber LIKE ?) ORDER BY st.student_id DESC LIMIT 50",like,like);
    }
    /** Called inside a transaction; locking the course serializes materialization and roster edits. */
    /** Called under the schedule lock so reports see a move/stop immediately, even before roll call opens. */
    public static void refreshExisting(ShopRepository db,long schedule) {
        if (!db.rows("SELECT lesson_id FROM edu_attendance_lesson WHERE schedule_id=? LIMIT 1",schedule).isEmpty())
            new AttendanceLessonRosterService(db).sync(schedule,false);
    }
    private List<Map<String,Object>> sync(long schedule) { return sync(schedule,true); }
    private List<Map<String,Object>> sync(long schedule,boolean adoptHistory) {
        var c=db.one("SELECT * FROM edu_course_schedule WHERE schedule_id=? AND del_flag='0' FOR UPDATE",schedule);
        if("2".equals(text(c.get("classMode"))))return List.of();
        if(!db.rows("SELECT schedule_id FROM edu_attendance_makeup_session WHERE schedule_id=?",schedule).isEmpty())return lessonRows(schedule);
        var originals=ScheduleCalendar.dates(c,List.of());
        var adjustments=courseAdjustments(c);
        var moved=new HashMap<LocalDate,LocalDate>();
        for(var a:adjustments){LocalDate original=ScheduleCalendar.date(a.get("originalDate"));require(original!=null&&!moved.containsKey(original),"调课日期冲突，请先完善排课");moved.put(original,ScheduleCalendar.date(a.get("adjustedDate")));}
        var existing=db.rows("SELECT * FROM edu_attendance_lesson WHERE schedule_id=? ORDER BY lesson_no",schedule);
        int next=existing.stream().mapToInt(r->((Number)r.get("lessonNo")).intValue()).max().orElse(0);
        var byDate=new HashMap<LocalDate,Map<String,Object>>();for(var row:existing)byDate.put(ScheduleCalendar.date(row.get("originalDate")),row);
        // Validate the entire resulting calendar before mutating or adopting any attendance sheet.
        var occupied=new HashSet<LocalDate>();
        for(LocalDate original:originals) {
            var old=byDate.get(original);boolean frozen=old!=null&&(yes(old.get("locked"))||old.get("rosterSnapshot")!=null||hasSubmission(schedule,text(old.get("classDate"))));
            LocalDate actual=frozen?ScheduleCalendar.date(old.get("classDate")):moved.containsKey(original)?moved.get(original):original;
            if(actual!=null&&!(frozen&&yes(old.get("cancelled"))))require(occupied.add(actual),"调课后多个讲次在同一日期，请先修正排课");
        }
        for(var old:existing)if(!originals.contains(ScheduleCalendar.date(old.get("originalDate")))&&(yes(old.get("locked"))||old.get("rosterSnapshot")!=null||hasSubmission(schedule,text(old.get("classDate"))))&&!yes(old.get("cancelled"))) {
            LocalDate actual=ScheduleCalendar.date(old.get("classDate"));if(actual!=null)require(occupied.add(actual),"调课日期与已提交讲次冲突，请先修正排课");
        }
        for(LocalDate original:originals) {
            LocalDate actual=moved.containsKey(original)?moved.get(original):original;
            var row=byDate.get(original);
            if(row==null) {
                var values=new LinkedHashMap<String,Object>();values.put("schedule_id",schedule);values.put("lesson_no",++next);values.put("original_date",original);values.put("class_date",actual);values.put("course_year",c.get("courseYear"));values.put("term_name",c.get("termName"));values.put("teacher_id",c.get("teacherId"));values.put("course_name",c.get("courseClassName"));values.put("start_time",c.get("startTime"));values.put("end_time",c.get("endTime"));values.put("cancelled",actual==null?1:0);db.insert("edu_attendance_lesson",values);
            } else if(!yes(row.get("locked")) && row.get("rosterSnapshot")==null && !hasSubmission(schedule,text(row.get("classDate")))) {
                db.jdbc().update("UPDATE edu_attendance_lesson SET class_date=?,cancelled=?,teacher_id=?,start_time=?,end_time=? WHERE lesson_id=? AND locked=0",actual,actual==null?1:0,c.get("teacherId"),c.get("startTime"),c.get("endTime"),row.get("lessonId"));
            }
        }
        for(var row:existing)if(!originals.contains(ScheduleCalendar.date(row.get("originalDate")))&&!yes(row.get("locked"))&&row.get("rosterSnapshot")==null&&!hasSubmission(schedule,text(row.get("classDate"))))db.jdbc().update("UPDATE edu_attendance_lesson SET cancelled=1 WHERE lesson_id=?",row.get("lessonId"));
        if (!adoptHistory) return List.of();
        // Adopt old submitted sheets before membership edits can affect their reconstructed roster.
        for(var legacy:db.rows("SELECT lesson_id,class_date FROM edu_attendance_lesson WHERE schedule_id=? AND locked=0",schedule)) {
            if(!hasSubmission(schedule,text(legacy.get("classDate"))))continue;
            var snapshot=db.rows("SELECT r.enrollment_id,COALESCE(r.student_id,e.student_id) student_id,r.student_name,e.contact_phone,1 start_lesson,NULL end_lesson,CASE r.source_type WHEN '2' THEN 'TRIAL' WHEN '3' THEN 'TRANSFER' ELSE 'ENROLLED' END source,CASE WHEN r.enrollment_id IS NULL THEN 'HISTORICAL' ELSE 'ENROLLMENT' END payment_status,NULL membership_id FROM edu_class_sign_in r LEFT JOIN edu_enrollment e ON e.enrollment_id=r.enrollment_id WHERE r.schedule_id=? AND r.class_date=? AND r.del_flag='0' ORDER BY r.sign_in_id",schedule,legacy.get("classDate"));
            db.jdbc().update("UPDATE edu_attendance_lesson SET locked=1,roster_snapshot=? WHERE lesson_id=? AND locked=0",JSON.toJSONString(snapshot),legacy.get("lessonId"));
        }
        return lessonRows(schedule);
    }
    private List<Map<String,Object>> courseAdjustments(Map<String,Object> course) {
        Object schedule = course.get("scheduleId");
        return db.rows("SELECT a.original_date,a.adjusted_date FROM edu_schedule_adjustment a WHERE a.schedule_id=? "
                + "OR (a.schedule_id=0 AND a.term_name=? AND a.period_name=? AND NOT EXISTS(SELECT 1 FROM edu_schedule_adjustment x "
                + "WHERE x.schedule_id=? AND x.original_date=a.original_date)) ORDER BY a.original_date",
                schedule,course.get("termName"),course.get("periodName"),schedule);
    }
    /** Display numbering excludes cancellations; stable lesson_no remains the key for membership ranges and history. */
    private static String displayLessonNoSql(String alias) {
        return LessonOrder.sql(alias)+" display_lesson_no";
    }
    private List<Map<String,Object>> lessonRows(long schedule) {
        var ordered=db.rows("SELECT lesson_id,schedule_id,lesson_no,DATE_FORMAT(original_date,'%Y-%m-%d') original_date,DATE_FORMAT(class_date,'%Y-%m-%d') class_date,course_year year,term_name,teacher_id,course_name,TIME_FORMAT(start_time,'%H:%i') start_time,TIME_FORMAT(end_time,'%H:%i') end_time,cancelled,locked FROM edu_attendance_lesson l WHERE schedule_id=? ORDER BY class_date,start_time,lesson_id",schedule);
        LessonOrder.number(ordered);
        return ordered;
    }
    private int membershipSlot(Map<String,Object> lesson) {
        if (lesson.get("membershipNo")!=null) return ((Number)lesson.get("membershipNo")).intValue();
        for (var entry:lessonRows(id(lesson.get("scheduleId")))) {
            if (text(entry.get("lessonId")).equals(text(lesson.get("lessonId"))) && entry.get("membershipNo")!=null)
                return ((Number)entry.get("membershipNo")).intValue();
        }
        throw new ServiceException("该讲已停课，请重新选择");
    }
    private boolean hasSubmission(long schedule,String date) { if(date==null||date.isBlank())return false;return !db.rows("SELECT sign_in_id FROM edu_class_sign_in WHERE schedule_id=? AND class_date=? AND del_flag='0' LIMIT 1",schedule,date).isEmpty(); }
    @Transactional public List<Map<String,Object>> lessons(long schedule) { staff();var rows=sync(schedule);for(var row:rows)row.put("expectedCount",yes(row.get("cancelled"))?0:listedRoster(row).size());return rows; }
    private Map<String,Object> lesson(long schedule,long lessonId) { sync(schedule);return db.one("SELECT l.*,"+displayLessonNoSql("l")+" FROM edu_attendance_lesson l WHERE schedule_id=? AND lesson_id=?",schedule,lessonId); }
    private Map<String,Object> forDate(long schedule,String date) {
        sync(schedule);var rows=db.rows("SELECT * FROM edu_attendance_lesson WHERE schedule_id=? AND class_date=? AND cancelled=0",schedule,date);
        require(rows.size()==1,"课次日期不明确，请先完善排课");return rows.get(0);
    }
    @Transactional public List<Map<String,Object>> roster(long schedule,long lessonId) { staff();
        var lesson=lesson(schedule,lessonId);
        if (!LessonOrder.active(lesson)) return List.of();
        var rows=rosterFor(lesson);
        var ordered=lessonRows(schedule);
        for (var row:rows) {
            if(row.get("guestId")!=null) {
                row.put("displayStartLesson",lesson.get("displayLessonNo"));
                row.put("displayEndLesson",lesson.get("displayLessonNo"));
            } else LessonOrder.projectRange(row,ordered);
        }
        return rows; }
    List<Map<String,Object>> syncedRoster(Map<String,Object> lesson) { staff();return rosterFor(lesson); }
    // Package-only trusted calls; the makeup service validates source ownership before use.
    List<Map<String,Object>> makeupLessons(long schedule) { return sync(schedule); }
    List<Map<String,Object>> makeupRoster(Map<String,Object> lesson) { return rosterFor(lesson); }
    private List<Map<String,Object>> listedRoster(Map<String,Object> row) {
        var lesson=db.one("SELECT * FROM edu_attendance_lesson WHERE lesson_id=?",row.get("lessonId"));
        lesson.put("membershipNo",row.get("membershipNo"));
        return rosterFor(lesson);
    }
    private List<Map<String,Object>> rosterFor(Map<String,Object> lesson) {
        if(lesson.get("rosterSnapshot")!=null) {
            var rows = frozenRoster(lesson);
            // Older sheets can contain a student transferred before the sheet was frozen.
            // Keep actual historical sign-ins and leave records used for makeup.
            var moved = new HashSet<String>();
            for (var row : db.rows("""
                    SELECT g.student_id FROM edu_attendance_lesson_guest g
                    WHERE g.source_lesson_id=? AND g.source='TRANSFER'
                      AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup p WHERE p.guest_id=g.guest_id)
                      AND NOT EXISTS (
                          SELECT 1 FROM edu_class_sign_in r
                          WHERE r.schedule_id=? AND r.class_date=? AND r.del_flag='0'
                            AND r.student_id=g.student_id
                      )
                    """, lesson.get("lessonId"), lesson.get("scheduleId"), lesson.get("classDate"))) {
                moved.add(text(row.get("studentId")));
            }
            return admitted(lesson, rows.stream()
                    .filter(row -> !moved.contains(text(row.get("studentId")))).toList(), false);
        }
        long schedule=id(lesson.get("scheduleId"));int no=membershipSlot(lesson);
        // Legacy registrations without an explicit range retain their original eligibility.
        var legacy=db.rows("SELECT e.enrollment_id,e.student_id,e.student_name,e.contact_phone,1 start_lesson,NULL end_lesson,'ENROLLED' source,'ENROLLMENT' payment_status,NULL membership_id FROM edu_enrollment e WHERE e.schedule_id=? AND e.del_flag='0' AND e.enrollment_status IN ('0','1','待确认','已确认','报名成功') AND (e.class_date IS NULL OR e.class_date=?) AND NOT EXISTS(SELECT 1 FROM edu_attendance_membership m WHERE m.schedule_id=e.schedule_id AND (m.enrollment_id=e.enrollment_id OR (e.student_id IS NOT NULL AND m.student_id=e.student_id))) ORDER BY e.enrollment_id",schedule,lesson.get("classDate"));
        var result=new ArrayList<Map<String,Object>>(legacy);
        result.addAll(db.rows("SELECT m.membership_id,m.student_id,m.enrollment_id,st.student_name,st.parent_id,u.phonenumber contact_phone,m.start_lesson,m.end_lesson,CASE WHEN m.source='LINKED_OFFLINE' THEN 'OFFLINE' ELSE m.source END AS source,m.payment_status FROM edu_attendance_membership m JOIN edu_student st ON st.student_id=m.student_id LEFT JOIN sys_user u ON u.user_id=st.parent_id WHERE m.schedule_id=? AND m.start_lesson<=? AND (m.end_lesson IS NULL OR m.end_lesson>=?) ORDER BY m.membership_id",schedule,no,no));
        var outgoing=db.rows("SELECT student_id FROM edu_attendance_lesson_guest WHERE source_lesson_id=?",lesson.get("lessonId"));
        var moved=new HashSet<String>();for(var row:outgoing)moved.add(text(row.get("studentId")));
        result.removeIf(row->moved.contains(text(row.get("studentId"))));
        result.addAll(db.rows("SELECT g.guest_id,g.student_id,st.student_name,st.parent_id,NULL enrollment_id,g.source,'UNKNOWN' payment_status,"
                +"l.lesson_no start_lesson,l.lesson_no end_lesson,CONCAT(c.course_class_name,' · 第',"+LessonOrder.sql("origin")+",'讲') origin_text "
                +"FROM edu_attendance_lesson_guest g JOIN edu_student st ON st.student_id=g.student_id "
                +"JOIN edu_attendance_lesson l ON l.lesson_id=g.lesson_id LEFT JOIN edu_attendance_lesson origin ON origin.lesson_id=g.source_lesson_id "
                +"LEFT JOIN edu_course_schedule c ON c.schedule_id=origin.schedule_id WHERE g.lesson_id=?",lesson.get("lessonId")));
        return admitted(lesson,result,false);
    }
    private List<Map<String,Object>> frozenRoster(Map<String,Object> lesson) {
        return JSON.parseObject(text(lesson.get("rosterSnapshot")),new com.alibaba.fastjson2.TypeReference<List<Map<String,Object>>>(){});
    }

    private List<Map<String,Object>> admitted(Map<String,Object> lesson,List<Map<String,Object>> rows,boolean lock) {
        var scoped=new ArrayList<Map<String,Object>>();
        for(var row:rows){var copy=new LinkedHashMap<String,Object>(row);copy.put("scheduleId",lesson.get("scheduleId"));scoped.add(copy);}
        return PaidClassAdmission.roster(db,id(lesson.get("scheduleId")),scoped,lock);
    }
    @Transactional public List<Map<String,Object>> teacherRoster(Long schedule,String date) {
        var r=roles();var lesson=forDate(schedule,date);require(r.contains("admin")||(r.contains("teacher")&&Objects.equals(text(lesson.get("teacherId")),text(SecurityUtils.getUserId()))),"只能查看自己课程名单");
        return rosterFor(lesson);
    }
    public Map<String,Object> correctionLesson(long schedule, String date) {
        var course = course(schedule);
        if ("2".equals(text(course.get("classMode")))) {
            var existing = db.rows("SELECT * FROM edu_attendance_lesson WHERE schedule_id=? AND class_date=? AND cancelled=0 FOR UPDATE",schedule,date);
            if (!existing.isEmpty()) return existing.get(0);
            // One-to-one's dated booking is authoritative; materialize only this corrected occurrence.
            require(!singleCorrectionRoster(schedule,date).isEmpty(),"该讲没有已确认的一对一报名");
            var fields = new LinkedHashMap<String,Object>();
            fields.put("schedule_id",schedule);
            fields.put("original_date",date);
            fields.put("class_date",date);
            fields.put("lesson_no",db.jdbc().queryForObject("SELECT COALESCE(MAX(lesson_no),0)+1 FROM edu_attendance_lesson WHERE schedule_id=?",Integer.class,schedule));
            fields.put("teacher_id",course.get("teacherId"));
            fields.put("course_year",course.get("courseYear"));
            fields.put("term_name",course.get("termName"));
            fields.put("course_name",course.get("courseClassName"));
            fields.put("start_time",course.get("startTime"));
            fields.put("end_time",course.get("endTime"));
            fields.put("locked",1);
            fields.put("roster_snapshot",JSON.toJSONString(singleCorrectionRoster(schedule,date)));
            return db.one("SELECT * FROM edu_attendance_lesson WHERE lesson_id=?",db.insert("edu_attendance_lesson",fields));
        }
        var lesson = forDate(schedule,date);
        requireOrdinaryRoster(schedule);
        return lesson;
    }

    private List<Map<String,Object>> singleCorrectionRoster(long schedule,String date) {
        return db.rows("SELECT enrollment_id,student_id,student_name,'ENROLLED' source FROM edu_enrollment "
                + "WHERE schedule_id=? AND class_date=? AND enrollment_status IN "+SINGLE_CONFIRMED_SQL+" AND del_flag='0' ORDER BY enrollment_id",schedule,date);
    }

    @Transactional
    public Map<String,Object> correctionStudents(long schedule, String date) {
        require(roles().contains("education"),"只有教务可以更正课次");
        boolean single = "2".equals(text(course(schedule).get("classMode")));
        var roster = single ? singleCorrectionRoster(schedule,date) : rosterFor(correctionLesson(schedule,date));
        return Map.of("editableRoster",!single,"students",roster.stream().map(row ->
                Map.<String,Object>of("key",correctionKey(row),"studentName",text(row.get("studentName")))).toList());
    }

    /** Only the review workflow may replace a single frozen roster. */
    public List<Map<String,Object>> correctedRoster(Map<String,Object> lesson, List<String> removals, List<Long> additions, boolean single) {
        if (single) return frozenRoster(lesson);
        var original = rosterFor(lesson);
        var remove = new HashSet<>(removals == null ? List.<String>of() : removals);
        var result = new ArrayList<Map<String,Object>>();
        for (var row : original) {
            if (!remove.remove(correctionKey(row))) result.add(row);
        }
        require(remove.isEmpty(), "名单已变化，请重新加载");
        var seen = new HashSet<String>();
        for (var row : result) seen.add(correctionKey(row));
        for (Long student : additions == null ? List.<Long>of() : additions) {
            require(student != null && student > 0 && seen.add("S:"+student), "请选择未在本讲名单中的学员");
            var row = db.one("SELECT student_id,student_name,parent_id FROM edu_student WHERE student_id=? AND del_flag='0' FOR UPDATE",student);
            long schedule = id(lesson.get("scheduleId"));
            var enrollments = PaidClassAdmission.enrollmentsForStudent(db,schedule,student);
            require(enrollments.size()<=1,"该学员有多条有效报名，请先核对");
            if (enrollments.isEmpty()) {
                var offline = db.rows("SELECT payment_status FROM edu_attendance_membership WHERE schedule_id=? AND student_id=? "
                        + "AND source IN ('OFFLINE','LINKED_OFFLINE') AND enrollment_id IS NULL AND start_lesson<=? AND (end_lesson IS NULL OR end_lesson>=?) FOR UPDATE",
                        schedule,student,membershipSlot(lesson),membershipSlot(lesson));
                require(!offline.isEmpty(),"该学员尚无本课的确认缴费或本讲有效线下名单");
                row.put("source","OFFLINE");
                row.put("paymentStatus",offline.get(0).get("paymentStatus"));
            } else {
                row.put("enrollmentId",enrollments.get(0).get("enrollmentId"));
                row.put("source","ENROLLED");
                row.put("paymentStatus","ENROLLMENT");
            }
            result.add(row);
        }
        require(!result.isEmpty(), "更正后的名单至少保留一名学员");
        return result;
    }

    public static String correctionKey(Map<String,Object> row) {
        if (row.get("studentId") != null) return "S:"+row.get("studentId");
        if (row.get("enrollmentId") != null) return "E:"+row.get("enrollmentId");
        return "N:"+row.get("studentName");
    }

    public record GuestRequest(Long scheduleId,String classDate,Long studentId,String studentName,String source,Long sourceLessonId) {}

    private Map<String,Object> guestLesson(long schedule,String date,boolean editable) {
        var lesson=forDate(schedule,date);var r=roles();
        require(r.contains("admin")||(r.contains("teacher")&&text(lesson.get("teacherId")).equals(text(SecurityUtils.getUserId()))),"只能维护自己任课的课次");
        if(editable){require("0".equals(text(course(schedule).get("status"))),"课程已停用");guestMutable(lesson);}
        return lesson;
    }
    private void requireOrdinaryRoster(long schedule) {
        require(db.rows("SELECT schedule_id FROM edu_attendance_makeup_session WHERE schedule_id=?",schedule).isEmpty(),"自定义补课名单只能由原任课教师通过请假补课安排维护");
    }
    private void guestMutable(Map<String,Object> lesson) {
        requireOrdinaryRoster(id(lesson.get("scheduleId")));
        require(!yes(lesson.get("cancelled"))&&!yes(lesson.get("locked"))&&!hasSubmission(id(lesson.get("scheduleId")),text(lesson.get("classDate"))),
                "课次已提交或锁定，请联系教务处理临时名单");
    }
    @Transactional public List<Map<String,Object>> guestStudents(long schedule,String date,String keyword) {
        guestLesson(schedule,date,false);String key=text(keyword).trim();
        require(!key.isEmpty()&&key.length()<=30,"请输入30字以内的姓名搜索");
        return db.rows("SELECT st.student_id,st.student_name,st.parent_id IS NULL pending_parent,"
                +"(SELECT GROUP_CONCAT(DISTINCT c.course_class_name SEPARATOR '、') FROM edu_course_schedule c WHERE c.del_flag='0' AND "
                +"(EXISTS(SELECT 1 FROM edu_enrollment e WHERE e.schedule_id=c.schedule_id AND e.student_id=st.student_id AND e.del_flag='0') "
                +"OR EXISTS(SELECT 1 FROM edu_attendance_membership m WHERE m.schedule_id=c.schedule_id AND m.student_id=st.student_id))) course_summary "
                +"FROM edu_student st WHERE st.del_flag='0' AND st.student_name LIKE ? ORDER BY st.student_id DESC LIMIT 50","%"+key+"%");
    }
    @Transactional public List<Map<String,Object>> guestSources(long schedule,String date,long student) {
        guestLesson(schedule,date,false);
        var courses=db.rows("SELECT DISTINCT c.schedule_id FROM edu_course_schedule c WHERE c.del_flag='0' AND COALESCE(c.class_mode,'1')<>'2' "
                +"AND (EXISTS(SELECT 1 FROM edu_enrollment e WHERE e.schedule_id=c.schedule_id AND e.student_id=? AND e.del_flag='0' "
                +"AND e.enrollment_status IN ('0','1','待确认','已确认','报名成功')) OR EXISTS(SELECT 1 FROM edu_attendance_membership m "
                +"WHERE m.schedule_id=c.schedule_id AND m.student_id=? AND m.source IN ('ENROLLED','OFFLINE','LINKED_OFFLINE'))) ORDER BY c.schedule_id",student,student);
        var result=new ArrayList<Map<String,Object>>();
        for(var c:courses)for(var l:sync(id(c.get("scheduleId")))) {
            if(yes(l.get("cancelled"))||yes(l.get("locked"))||hasSubmission(id(c.get("scheduleId")),text(l.get("classDate")))||
                    (id(c.get("scheduleId"))==schedule&&date.equals(text(l.get("classDate")))))continue;
            var rows=listedRoster(l);
            if(rows.stream().anyMatch(row->text(row.get("studentId")).equals(String.valueOf(student))&&Set.of("ENROLLED","OFFLINE").contains(text(row.get("source"))))) {
                var choice=new LinkedHashMap<String,Object>(l);choice.put("courseName",course(id(c.get("scheduleId"))).get("courseClassName"));result.add(choice);
            }
        }
        return result;
    }
    @Transactional public Map<String,Object> addGuest(GuestRequest input) {
        require(input!=null&&input.scheduleId()!=null,"请选择当前课次");
        var target=guestLesson(input.scheduleId(),input.classDate(),true);
        require(Set.of("TRIAL","TRANSFER").contains(text(input.source())),"请选择试听或临时调课");
        Long student=input.studentId();
        if(student==null){
            require("TRIAL".equals(input.source()),"临时调课须选择已有学生及原讲次");String name=text(input.studentName()).trim();
            require(!name.isEmpty()&&name.length()<=30,"请输入30字以内的学生姓名");
            // Serialize name-only creation; do not create a second unbound profile for the same name.
            db.one("SELECT role_id FROM sys_role WHERE role_key='teacher' FOR UPDATE");
            require(db.rows("SELECT student_id FROM edu_student WHERE student_name=? AND del_flag='0'",name).isEmpty(),"已有同名档案，请先搜索并核对学员");
            student=db.insert("edu_student",Map.of("student_name",name,"create_by",SecurityUtils.getUsername()));
        }
        db.one("SELECT student_id,student_name FROM edu_student WHERE student_id=? AND del_flag='0' FOR UPDATE",student);
        String studentKey=String.valueOf(student);
        require(db.rows("SELECT guest_id FROM edu_attendance_lesson_guest WHERE source_lesson_id=? AND student_id=?",target.get("lessonId"),student).isEmpty(),"该学生已从本讲调出，请先取消原临时调课");
        require(rosterFor(target).stream().noneMatch(row->studentKey.equals(text(row.get("studentId")))),"该学生已在本讲名单中");
        Long origin=input.sourceLessonId();
        if("TRANSFER".equals(input.source())){
            require(origin!=null&&!origin.equals(id(target.get("lessonId"))),"请选择有效的原课程讲次");
            var source=db.one("SELECT * FROM edu_attendance_lesson WHERE lesson_id=?",origin);
            sync(id(source.get("scheduleId")));source=db.one("SELECT * FROM edu_attendance_lesson WHERE lesson_id=? FOR UPDATE",origin);guestMutable(source);
            require(rosterFor(source).stream().anyMatch(row->studentKey.equals(text(row.get("studentId")))&&Set.of("ENROLLED","OFFLINE").contains(text(row.get("source")))),"学生不在原讲次正式名单内，或已经调出");
            require(db.rows("SELECT guest_id FROM edu_attendance_lesson_guest WHERE source_lesson_id=? AND student_id=?",origin,student).isEmpty(),"原讲次已安排临时调课");
        }else require(origin==null,"试听无需关联原讲次");
        var values=new LinkedHashMap<String,Object>();values.put("lesson_id",target.get("lessonId"));values.put("student_id",student);values.put("source",input.source());values.put("source_lesson_id",origin);values.put("operator_id",SecurityUtils.getUserId());
        long guest=db.insert("edu_attendance_lesson_guest",values);
        return rosterFor(target).stream().filter(row->String.valueOf(guest).equals(text(row.get("guestId")))).findFirst().orElseThrow();
    }
    @Transactional public void removeGuest(long schedule,String date,long guest) {
        var target=guestLesson(schedule,date,true);
        var row=db.one("SELECT * FROM edu_attendance_lesson_guest WHERE guest_id=? AND lesson_id=? FOR UPDATE",guest,target.get("lessonId"));
        if(row.get("sourceLessonId")!=null){var origin=db.one("SELECT * FROM edu_attendance_lesson WHERE lesson_id=?",row.get("sourceLessonId"));sync(id(origin.get("scheduleId")));guestMutable(db.one("SELECT * FROM edu_attendance_lesson WHERE lesson_id=? FOR UPDATE",row.get("sourceLessonId")));}
        db.jdbc().update("DELETE FROM edu_attendance_lesson_guest WHERE guest_id=?",guest);
    }
    @Transactional public void removeTrialGuest(long schedule,long lessonId,long guestId) {
        staff();
        var target=lesson(schedule,lessonId);
        guestMutable(target);
        require(db.jdbc().update("DELETE FROM edu_attendance_lesson_guest WHERE guest_id=? AND lesson_id=? AND source='TRIAL'",
            guestId,lessonId)==1,"该试听学员已移出或不属于本讲");
    }
    @Transactional public List<Map<String,Object>> guestOutgoing(long schedule,String date) {
        var lesson=guestLesson(schedule,date,false);
        return db.rows("SELECT st.student_name,c.course_class_name course_name,"+LessonOrder.sql("l")+" lesson_no,l.class_date FROM edu_attendance_lesson_guest g "
                +"JOIN edu_student st ON st.student_id=g.student_id JOIN edu_attendance_lesson l ON l.lesson_id=g.lesson_id "
                +"JOIN edu_course_schedule c ON c.schedule_id=l.schedule_id WHERE g.source_lesson_id=? AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup mp WHERE mp.guest_id=g.guest_id AND mp.cancelled=0)",lesson.get("lessonId"));
    }
    public record MembershipRequest(Long scheduleId,Long studentId,Long enrollmentId,Integer startLesson,Integer endLesson,String source,String paymentStatus,String reason) {}
    public List<Map<String,Object>> pendingParentBindings() {
        staff();
        var rows = db.rows("SELECT st.student_id,st.student_name,m.schedule_id,m.course_year,m.term_name,"
                + "m.start_lesson,m.end_lesson,m.guest_lesson_id,c.course_class_name course_name,c.period_name,"
                + "TIME_FORMAT(c.start_time,'%H:%i') start_time,TIME_FORMAT(c.end_time,'%H:%i') end_time,"
                + "COALESCE(NULLIF(TRIM(u.nick_name),''),u.user_name) teacher_name "
                + "FROM edu_student st JOIN (SELECT membership_id,student_id,schedule_id,course_year,term_name,start_lesson,end_lesson,source,NULL guest_lesson_id FROM edu_attendance_membership UNION ALL SELECT -g.guest_id,g.student_id,l.schedule_id,l.course_year,l.term_name,l.lesson_no,l.lesson_no,g.source,l.lesson_id FROM edu_attendance_lesson_guest g JOIN edu_attendance_lesson l ON l.lesson_id=g.lesson_id) m ON m.student_id=st.student_id "
                + "JOIN edu_course_schedule c ON c.schedule_id=m.schedule_id "
                + "LEFT JOIN sys_user u ON u.user_id=c.teacher_id "
                + "WHERE st.parent_id IS NULL AND st.del_flag='0' AND m.source IN ('OFFLINE','TRIAL') "
                + "AND (m.end_lesson IS NULL OR m.end_lesson>=m.start_lesson) "
                + "ORDER BY st.student_id DESC,m.membership_id");
        var students = new LinkedHashMap<Object,Map<String,Object>>();
        var courses = new LinkedHashMap<Object,List<Map<String,Object>>>();
        var calendars = new HashMap<Long,List<Map<String,Object>>>();
        for (var row : rows) {
            var calendar=calendars.computeIfAbsent(id(row.get("scheduleId")),this::lessonRows);
            var guestLesson=row.remove("guestLessonId");
            if(guestLesson==null) LessonOrder.projectRange(row,calendar);
            else for(var l:calendar) if(text(guestLesson).equals(text(l.get("lessonId")))) {
                row.put("displayStartLesson",l.get("displayLessonNo"));
                row.put("displayEndLesson",l.get("displayLessonNo"));
                break;
            }
            Object studentId = row.get("studentId");
            var studentCourses = courses.computeIfAbsent(studentId, key -> new ArrayList<>());
            students.putIfAbsent(studentId, Map.of("studentId",studentId,
                    "studentName",row.get("studentName"),"courses",studentCourses));
            row.remove("studentId");
            row.remove("studentName");
            studentCourses.add(row);
        }
        return new ArrayList<>(students.values());
    }

    public record OfflineStudentRequest(Long scheduleId, String studentName, Integer startLesson) {}
    public record ParentBindingRequest(String phone) {}

    @Transactional
    public Map<String, Long> addOfflineStudent(OfflineStudentRequest input) {
        staff();
        require(input != null && input.scheduleId() != null && input.startLesson() != null,
                "请选择课程及起始讲次");
        String name = text(input.studentName()).strip();
        require(!name.isEmpty() && name.length() <= 30, "请输入30字以内的学生姓名");
        long schedule = input.scheduleId();
        requireOrdinaryRoster(schedule);
        db.one("SELECT schedule_id FROM edu_course_schedule WHERE schedule_id=? AND del_flag='0' AND COALESCE(class_mode,'1')<>'2' FOR UPDATE", schedule);
        require(db.rows("SELECT m.membership_id FROM edu_attendance_membership m JOIN edu_student st "
                + "ON st.student_id=m.student_id WHERE m.schedule_id=? AND st.student_name=?", schedule, name).isEmpty()
                && db.rows("SELECT enrollment_id FROM edu_enrollment WHERE schedule_id=? AND student_name=? "
                + "AND del_flag='0' AND enrollment_status IN ('0','1','待确认','已确认','报名成功')", schedule, name).isEmpty(),
                "本班已有同名学员，请先核对名单和学生档案");
        long student = db.insert("edu_student", Map.of("student_name", name, "create_by", SecurityUtils.getUsername()));
        long membership = add(new MembershipRequest(schedule, student, null, input.startLesson(), null,
                "OFFLINE", "UNKNOWN", "补录线下在读学员"));
        return Map.of("studentId", student, "membershipId", membership);
    }

    public List<Map<String,Object>> bindingCandidates(long studentId) {
        staff();
        return db.rows("SELECT st.student_id,st.student_name,u.phonenumber contact_phone,st.grade_code "
                + "FROM edu_student pending JOIN edu_student st ON st.student_name=pending.student_name "
                + "JOIN sys_user u ON u.user_id=st.parent_id WHERE pending.student_id=? "
                + "AND pending.parent_id IS NULL AND pending.del_flag='0' AND st.del_flag='0' "
                + "AND u.status='0' AND u.del_flag='0' ORDER BY st.student_id", studentId);
    }

    private List<Long> studentAttendanceSchedules(long studentId) {
        return db.rows("SELECT schedule_id FROM edu_attendance_membership WHERE student_id=? "
                + "UNION SELECT l.schedule_id FROM edu_attendance_lesson_guest g "
                + "JOIN edu_attendance_lesson l ON l.lesson_id IN (g.lesson_id,g.source_lesson_id) WHERE g.student_id=? "
                + "UNION SELECT schedule_id FROM edu_class_sign_in WHERE student_id=? AND del_flag='0' "
                + "ORDER BY schedule_id", studentId, studentId, studentId).stream().map(row -> id(row.get("scheduleId"))).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void linkExistingStudent(long studentId, long existingId) {
        staff();
        // Use the same course locks as roster edits and roll-call submission.
        var schedules = studentAttendanceSchedules(studentId);
        for (long schedule : schedules) {
            db.one("SELECT schedule_id FROM edu_course_schedule WHERE schedule_id=? FOR UPDATE", schedule);
        }
        db.rows("SELECT student_id FROM edu_student WHERE student_id IN (?,?) ORDER BY student_id FOR UPDATE", studentId, existingId);
        require(schedules.containsAll(studentAttendanceSchedules(studentId)), "学员名单刚刚更新，请刷新后重试");
        var pending = db.one("SELECT parent_id FROM edu_student WHERE student_id=? AND del_flag='0'", studentId);
        require(pending.get("parentId")==null, "该学员已关联");
        require(bindingCandidates(studentId).stream().anyMatch(row -> id(row.get("studentId"))==existingId),
                "请选择有效的同名学生档案");
        var memberships = db.rows("SELECT * FROM edu_attendance_membership WHERE student_id=? FOR UPDATE", studentId);
        var guests = db.rows("SELECT * FROM edu_attendance_lesson_guest WHERE student_id=? FOR UPDATE", studentId);
        require(!memberships.isEmpty() || !guests.isEmpty(), "没有可关联的补录名单");
        var conflicts = db.rows("SELECT DATE_FORMAT(src.class_date,'%Y-%m-%d') class_date "
                + "FROM edu_class_sign_in src JOIN edu_class_sign_in dst "
                + "ON dst.schedule_id=src.schedule_id AND dst.class_date=src.class_date AND dst.del_flag='0' "
                + "LEFT JOIN edu_enrollment e ON e.enrollment_id=dst.enrollment_id "
                + "WHERE src.student_id=? AND src.del_flag='0' AND COALESCE(dst.student_id,e.student_id)=? "
                + "ORDER BY src.class_date LIMIT 1", studentId, existingId);
        if (!conflicts.isEmpty()) {
            throw new ServiceException("两个档案在 " + conflicts.get(0).get("classDate") + " 的同一课次均有点名，请先核对该课次");
        }
        for (var guest : guests) {
            var lesson = db.one("SELECT * FROM edu_attendance_lesson WHERE lesson_id=?", guest.get("lessonId"));
            require(!hasStudent(rosterFor(lesson), existingId)
                    && db.rows("SELECT guest_id FROM edu_attendance_lesson_guest WHERE student_id=? "
                    + "AND (lesson_id=? OR source_lesson_id=?)", existingId, guest.get("lessonId"), guest.get("sourceLessonId")).isEmpty(),
                    "已有档案在该讲次存在临时名单或调课，请先核对");
        }
        for (var membership : memberships) {
            long schedule = id(membership.get("scheduleId"));
            require(db.rows("SELECT membership_id FROM edu_attendance_membership WHERE schedule_id=? AND student_id=?", schedule, existingId).isEmpty()
                    && db.rows("SELECT enrollment_id FROM edu_enrollment WHERE schedule_id=? AND student_id=? AND del_flag='0'", schedule, existingId).isEmpty()
                    && db.rows("SELECT g.guest_id FROM edu_attendance_lesson_guest g JOIN edu_attendance_lesson l ON l.lesson_id=g.lesson_id "
                            + "WHERE l.schedule_id=? AND g.student_id=? AND "+LessonOrder.slotSql("l")+" BETWEEN ? AND COALESCE(?,2147483647)",
                            schedule, existingId, membership.get("startLesson"), membership.get("endLesson")).isEmpty(),
                    "已有档案在同一班级存在名单或报名，请先核对");
            long memberId = id(membership.get("membershipId"));
            // Preserve the registered identity without turning attendance into paid enrollment.
            db.jdbc().update("""
                    UPDATE edu_attendance_membership
                    SET student_id=?, operator_id=?, update_time=NOW(),
                        source=CASE WHEN source='OFFLINE' AND enrollment_id IS NULL THEN 'LINKED_OFFLINE' ELSE source END
                    WHERE membership_id=?
                    """,
                    existingId, SecurityUtils.getUserId(), memberId);
            audit(memberId,"LINK",membership,db.one("SELECT * FROM edu_attendance_membership WHERE membership_id=?",memberId),"关联已有学生档案");
        }
        for (long schedule : schedules) {
            for (var lesson : db.rows("SELECT lesson_id,roster_snapshot FROM edu_attendance_lesson "
                    + "WHERE schedule_id=? AND roster_snapshot IS NOT NULL FOR UPDATE", schedule)) {
                var snapshot = frozenRoster(lesson);
                if (!hasStudent(snapshot, studentId)) continue;
                require(!hasStudent(snapshot, existingId), "同一课次的历史名单包含两个档案，请先核对");
                // Keep the frozen roster as submitted, changing only its student identity.
                for (var row : snapshot) {
                    if (String.valueOf(studentId).equals(text(row.get("studentId")))) row.put("studentId", String.valueOf(existingId));
                }
                db.jdbc().update("UPDATE edu_attendance_lesson SET roster_snapshot=? WHERE lesson_id=?",
                        JSON.toJSONString(snapshot), lesson.get("lessonId"));
            }
        }
        db.jdbc().update("UPDATE edu_class_sign_in SET student_id=? WHERE student_id=? AND del_flag='0'", existingId, studentId);
        db.jdbc().update("UPDATE edu_attendance_makeup SET student_id=? WHERE student_id=?", existingId, studentId);
        db.jdbc().update("UPDATE edu_attendance_lesson_guest SET student_id=? WHERE student_id=?", existingId, studentId);
        db.jdbc().update("UPDATE edu_student SET del_flag='2',update_by=? WHERE student_id=?", SecurityUtils.getUsername(), studentId);
    }

    private boolean hasStudent(List<Map<String,Object>> roster, long studentId) {
        return roster.stream().anyMatch(row -> String.valueOf(studentId).equals(text(row.get("studentId"))));
    }

    @Transactional
    public void bindOfflineStudent(long studentId, ParentBindingRequest input) {
        staff();
        String phone = input == null ? "" : text(input.phone()).strip();
        require(phone.matches("1[3-9][0-9]{9}"), "请输入家长已注册的11位手机号");
        var student = db.one("SELECT student_id,parent_id,student_name FROM edu_student WHERE student_id=? "
                + "AND del_flag='0' FOR UPDATE", studentId);
        require(student.get("parentId") == null, "该学员已有绑定账号");
        var parents = db.rows("SELECT u.user_id FROM sys_user u WHERE u.phonenumber=? AND u.status='0' "
                + "AND u.del_flag='0' AND EXISTS (SELECT 1 FROM sys_user_role ur JOIN sys_role r "
                + "ON r.role_id=ur.role_id WHERE ur.user_id=u.user_id AND r.role_key='parent' "
                + "AND r.status='0' AND r.del_flag='0') FOR UPDATE", phone);
        require(parents.size() == 1, "手机号须对应唯一可用的家长账号");
        Object parent = parents.get(0).get("userId");
        require(db.rows("SELECT student_id FROM edu_student WHERE parent_id=? AND student_name="
                + "(SELECT student_name FROM edu_student WHERE student_id=?) AND del_flag='0'",
                parent, studentId).isEmpty(), "该家长已有同名孩子档案，请先核对");
        var membership = db.one("SELECT c.grade_name FROM edu_course_schedule c WHERE EXISTS(SELECT 1 FROM edu_attendance_membership m WHERE m.schedule_id=c.schedule_id AND m.student_id=? AND m.source IN ('OFFLINE','TRIAL')) OR EXISTS(SELECT 1 FROM edu_attendance_lesson_guest g JOIN edu_attendance_lesson l ON l.lesson_id=g.lesson_id WHERE l.schedule_id=c.schedule_id AND g.student_id=?) ORDER BY c.schedule_id DESC LIMIT 1",studentId,studentId);
        String grade = text(membership.get("gradeName"));
        var grades = db.rows("SELECT dict_value FROM sys_dict_data WHERE dict_type='edu_grade' "
                + "AND dict_label=? AND status='0'", grade);
        require(grades.size() == 1, "请先完善补录班次的年级");
        String actor = SecurityUtils.getUsername();
        db.jdbc().update("UPDATE edu_student SET parent_id=?,grade_code=?,update_by=?,update_time=CURRENT_TIMESTAMP(3) "
                + "WHERE student_id=? AND parent_id IS NULL", parent, grades.get(0).get("dictValue"), actor, studentId);
        db.insert("edu_student_lesson_account", Map.of("parent_id", parent, "student_id", studentId,
                "student_name", student.get("studentName"), "grade_name", grade, "request_key", "OFFLINE:" + studentId,
                "create_by", actor, "create_time", LocalDateTime.now(ZoneId.of("Asia/Shanghai"))));
    }

    public record RemovalRequest(Long scheduleId,Integer effectiveLesson,String reason) {}
    private String reason(String value){require(value!=null&&!value.isBlank()&&value.length()<=255,"请填写255字以内的名单变更原因");return value.trim();}
    private Map<String,Object> numbered(long schedule,int no) {
        var ordered=lessonRows(schedule);
        var match=ordered.stream().filter(l->Objects.equals(no,l.get("membershipNo"))).findFirst()
                .orElseThrow(()->new ServiceException("请选择有效课次"));
        return db.one("SELECT * FROM edu_attendance_lesson WHERE lesson_id=?",match.get("lessonId"));
    }
    private void mutableFrom(long schedule,int no) {
        requireOrdinaryRoster(schedule);
        var l=numbered(schedule,no);require(!yes(l.get("cancelled")),"请选择有效课次");
        require(ScheduleCalendar.date(l.get("classDate"))!=null,"请选择有效课次");
        require(db.rows("SELECT lesson_id FROM edu_attendance_lesson l WHERE schedule_id=? AND cancelled=0 AND class_date>=? AND (locked=1 OR EXISTS(SELECT 1 FROM edu_class_sign_in r WHERE r.schedule_id=l.schedule_id AND r.class_date=l.class_date AND r.del_flag='0'))",schedule,l.get("classDate")).isEmpty(),"生效范围包含已提交课次，请选择更后的讲次");
    }
    @Transactional public long add(MembershipRequest input) {
        staff();require(input!=null&&input.scheduleId()!=null&&input.studentId()!=null&&input.startLesson()!=null,"请选择课程、学生及起始讲次");reason(input.reason());long schedule=input.scheduleId();sync(schedule);mutableFrom(schedule,input.startLesson());
        var quarter=numbered(schedule,input.startLesson());require(quarter.get("courseYear")!=null&&!text(quarter.get("termName")).isBlank(),"请先完善课程年份和季度");
        if(input.endLesson()!=null){require(input.endLesson()>=input.startLesson(),"结束讲次不能早于开始讲次");numbered(schedule,input.endLesson());}
        var student=db.one("SELECT student_id,parent_id FROM edu_student WHERE student_id=? AND del_flag='0' FOR UPDATE",input.studentId());
        require(Set.of("ENROLLED","OFFLINE","TRIAL","TRANSFER").contains(text(input.source())),"请选择明确的名单来源");
        Long enrollment=input.enrollmentId();
        if(enrollment==null&&"ENROLLED".equals(input.source())) {
            var found=db.rows("SELECT enrollment_id FROM edu_enrollment WHERE schedule_id=? AND student_id=? AND parent_id=? AND del_flag='0' AND enrollment_status IN ('0','1','待确认','已确认','报名成功')",schedule,input.studentId(),student.get("parentId"));
            require(found.size()==1,"请选择唯一有效报名；线下或试听请选择相应来源");enrollment=id(found.get(0).get("enrollmentId"));
        }
        if(enrollment!=null)require(!db.rows("SELECT enrollment_id FROM edu_enrollment WHERE enrollment_id=? AND schedule_id=? AND student_id=? AND parent_id=? AND del_flag='0' AND enrollment_status IN ('0','1','待确认','已确认','报名成功')",enrollment,schedule,input.studentId(),student.get("parentId")).isEmpty(),"报名与课程或学生不匹配");
        if(enrollment!=null)require(!PaidClassAdmission.roster(db,schedule,List.of(Map.of("scheduleId",schedule,"enrollmentId",enrollment,"source",input.source())),true).isEmpty(),"报名尚未确认支付，不能加入班级名单");
        require(enrollment!=null?"ENROLLMENT".equals(input.paymentStatus()):Set.of("UNPAID","HISTORICAL","UNKNOWN").contains(text(input.paymentStatus())),"请明确收费状态；名单录入不会生成缴费记录");
        require(db.rows("SELECT membership_id FROM edu_attendance_membership WHERE schedule_id=? AND student_id=?",schedule,input.studentId()).isEmpty(),"该学生已有生效范围，请先核对名单");
        var c=course(schedule);var values=new LinkedHashMap<String,Object>();values.put("schedule_id",schedule);values.put("student_id",input.studentId());values.put("enrollment_id",enrollment);values.put("course_year",quarter.get("courseYear"));values.put("term_name",quarter.get("termName"));values.put("start_lesson",input.startLesson());values.put("end_lesson",input.endLesson());values.put("source",input.source());values.put("payment_status",input.paymentStatus());values.put("reason",input.reason());values.put("operator_id",SecurityUtils.getUserId());long membership=db.insert("edu_attendance_membership",values);audit(membership,"ADD",null,values,input.reason());return membership;
    }
    @Transactional public void remove(long membership,RemovalRequest input) {
        staff();require(input!=null&&input.effectiveLesson()!=null,"请选择移出生效讲次");reason(input.reason());long schedule=id(db.one("SELECT schedule_id FROM edu_attendance_membership WHERE membership_id=?",membership).get("scheduleId"));sync(schedule);var before=db.one("SELECT * FROM edu_attendance_membership WHERE membership_id=? FOR UPDATE",membership);mutableFrom(schedule,input.effectiveLesson());require(input.effectiveLesson()>=((Number)before.get("startLesson")).intValue(),"移出讲次不能早于加入讲次");
        require(before.get("endLesson")==null||input.effectiveLesson()<=((Number)before.get("endLesson")).intValue()+1,"该学生在此讲次前已移出");
        db.jdbc().update("UPDATE edu_attendance_membership SET end_lesson=?,reason=?,operator_id=?,update_time=NOW() WHERE membership_id=?",input.effectiveLesson()-1,input.reason(),SecurityUtils.getUserId(),membership);audit(membership,"REMOVE",before,db.one("SELECT * FROM edu_attendance_membership WHERE membership_id=?",membership),input.reason());
    }
    @Transactional public void removeEnrollment(long enrollment,RemovalRequest input) {
        staff();require(input!=null&&input.scheduleId()!=null&&input.effectiveLesson()!=null,"请选择课程及移出生效讲次");sync(input.scheduleId());var matches=db.rows("SELECT membership_id FROM edu_attendance_membership WHERE schedule_id=? AND enrollment_id=?",input.scheduleId(),enrollment);
        if(!matches.isEmpty()){remove(id(matches.get(0).get("membershipId")),input);return;}
        var e=db.one("SELECT student_id FROM edu_enrollment WHERE enrollment_id=? AND schedule_id=? AND del_flag='0'",enrollment,input.scheduleId());require(e.get("studentId")!=null,"历史报名缺少学生档案，请先补全关联");
        // Import its original open range, then close it; this never changes its financial registration.
        mutableFrom(input.scheduleId(),input.effectiveLesson());reason(input.reason());var c=course(input.scheduleId());var values=new LinkedHashMap<String,Object>();values.put("schedule_id",input.scheduleId());values.put("student_id",e.get("studentId"));values.put("enrollment_id",enrollment);values.put("course_year",c.get("courseYear"));values.put("term_name",c.get("termName"));values.put("start_lesson",1);values.put("end_lesson",input.effectiveLesson()-1);values.put("source","ENROLLED");values.put("payment_status","ENROLLMENT");values.put("reason",input.reason());values.put("operator_id",SecurityUtils.getUserId());long membership=db.insert("edu_attendance_membership",values);audit(membership,"REMOVE",null,values,input.reason());
    }
    private void audit(long membership,String action,Object before,Object after,String explanation) {
        var row=new LinkedHashMap<String,Object>();row.put("membership_id",membership);row.put("action",action);row.put("before_snapshot",before==null?null:JSON.toJSONString(before));row.put("after_snapshot",JSON.toJSONString(after));row.put("operator_id",SecurityUtils.getUserId());row.put("reason",explanation);db.insert("edu_attendance_membership_history",row);
    }
    public void validateSubmission(MiniAppSignSubmitBody body) {
        var accountRoles=roles();var schedule=course(body.getScheduleId());
        if("2".equals(text(schedule.get("classMode")))) {require(accountRoles.contains("admin")||(accountRoles.contains("teacher")&&text(schedule.get("teacherId")).equals(text(SecurityUtils.getUserId()))),"只能提交自己课程的点名");return;}
        var lesson=forDate(body.getScheduleId(),body.getClassDate());
        require(accountRoles.contains("admin")||(accountRoles.contains("teacher")&&text(lesson.get("teacherId")).equals(text(SecurityUtils.getUserId()))),"只能提交自己课程的点名");
        var roster=admitted(lesson,rosterFor(lesson),true);var enrollments=new HashMap<Long,Map<String,Object>>();var students=new HashMap<Long,Map<String,Object>>();
        for(var row:roster){if(row.get("enrollmentId")!=null)enrollments.put(id(row.get("enrollmentId")),row);if(row.get("studentId")!=null)students.put(id(row.get("studentId")),row);}
        var seen=new HashSet<String>();
        require(body.getDetails()!=null&&!body.getDetails().isEmpty(),"签到明细不能为空");
        for(var d:body.getDetails()) {
            require(d!=null,"签到明细不能为空");
            Map<String,Object> row;
            if(d.getEnrollmentId()!=null) {
                row=enrollments.get(d.getEnrollmentId());require(row!=null,"学生不在本讲已缴费有效名单内，请刷新名单并核对收款");
                if(d.getStudentId()!=null)require(row.get("studentId")!=null&&d.getStudentId()==id(row.get("studentId")),"学生档案与报名不匹配");
            } else {
                require(d.getStudentId()!=null,"试听或调课学生必须关联学生档案");row=students.get(d.getStudentId());
                require(row!=null&&row.get("enrollmentId")==null,"请使用本讲名单的正式报名或由教务加入临时学员");
            }
            String canonical=row.get("studentId")!=null?"S:"+row.get("studentId"):"E:"+row.get("enrollmentId");
            require(seen.add(canonical),"同一学生重复点名");
            d.setStudentId(row.get("studentId")==null?null:id(row.get("studentId")));
            d.setStudentName(text(row.get("studentName")));
            d.setSourceType("TRIAL".equals(row.get("source"))?"2":"TRANSFER".equals(row.get("source"))?"3":"1");
            if(d.getSignStatus()!=null)require(("2".equals(d.getSourceType())?Set.of("4","3","6"):"3".equals(d.getSourceType())?Set.of("5","3","6"):Set.of("1","2","3","6")).contains(d.getSignStatus()),"签到状态与学员来源不匹配");
            if(row.get("originText")!=null)d.setRemark("临时调课："+row.get("originText"));
        }
        for(var row:roster)require(seen.contains(row.get("studentId")!=null?"S:"+row.get("studentId"):"E:"+row.get("enrollmentId")),"请完成本讲全部有效学员的点名");
    }

    public void lockLesson(long schedule,String date,Long teacher) {
        if("2".equals(text(course(schedule).get("classMode"))))return;
        var candidates=db.rows("SELECT * FROM edu_attendance_lesson WHERE schedule_id=? AND class_date=? AND cancelled=0",schedule,date);require(candidates.size()==1,"课次日期不明确");var lesson=candidates.get(0);if(yes(lesson.get("locked")))return;var snapshot=rosterFor(lesson);
        db.jdbc().update("UPDATE edu_attendance_lesson SET locked=1,teacher_id=?,roster_snapshot=? WHERE lesson_id=? AND locked=0",teacher,JSON.toJSONString(snapshot),lesson.get("lessonId"));
    }
    private String reviewStage(long schedule,Object date) {
        var review=db.rows("SELECT COALESCE(review_stage,CASE WHEN review_status='1' THEN 'FINAL' WHEN review_status='2' THEN 'RETURNED' ELSE 'PENDING_FIRST' END) stage FROM edu_class_sign_in WHERE schedule_id=? AND class_date=? AND del_flag='0' LIMIT 1",schedule,date);
        return review.isEmpty()?"UNSUBMITTED":text(review.get(0).get("stage"));
    }
    /** All planned valid occurrences, including unsubmitted lessons, within the existing date scope. */
    @Transactional public boolean hasLessonInRange(long schedule,String from,String to) {
        staff();LocalDate first=from==null||from.isBlank()?null:ScheduleCalendar.date(from),last=to==null||to.isBlank()?null:ScheduleCalendar.date(to);
        require((from==null||from.isBlank()||first!=null)&&(to==null||to.isBlank()||last!=null)&&(first==null||last==null||!first.isAfter(last)),"日期范围无效");
        for(var row:sync(schedule)) {
            LocalDate day=ScheduleCalendar.date(row.get("classDate"));
            if(!yes(row.get("cancelled"))&&day!=null&&(first==null||!day.isBefore(first))&&(last==null||!day.isAfter(last)))return true;
        }
        return !db.rows("SELECT enrollment_id FROM edu_enrollment WHERE schedule_id=? AND del_flag='0' AND enrollment_status='1' AND class_date IS NOT NULL AND (? IS NULL OR class_date>=?) AND (? IS NULL OR class_date<=?) LIMIT 1",schedule,first,first,last,last).isEmpty();
    }
    @Transactional public List<Map<String,Object>> courseOverviewLessons(long schedule,String from,String to) {
        return courseOverviewLessons(schedule, from, to, student -> {});
    }
    @Transactional public List<Map<String,Object>> courseOverviewLessons(long schedule,String from,String to,
            java.util.function.Consumer<Map<String,Object>> membershipStudent) {
        staff();LocalDate first=from==null||from.isBlank()?null:ScheduleCalendar.date(from),last=to==null||to.isBlank()?null:ScheduleCalendar.date(to);
        require((from==null||from.isBlank()||first!=null)&&(to==null||to.isBlank()||last!=null)&&(first==null||last==null||!first.isAfter(last)),"日期范围无效");
        var result=new ArrayList<Map<String,Object>>();
        for(var row:sync(schedule)) {
            LocalDate day=ScheduleCalendar.date(row.get("classDate"));if(yes(row.get("cancelled"))||day==null||(first!=null&&day.isBefore(first))||(last!=null&&day.isAfter(last)))continue;
            var roster = listedRoster(row);
            for (var student : roster) {
                if (student.get("membershipId") != null) membershipStudent.accept(student);
            }
            row.put("expectedCount",roster.size());row.put("reviewStage",reviewStage(schedule,row.get("classDate")));result.add(row);
        }
        return result;
    }
    @Transactional public Map<String,Object> summary(long schedule,String from,String to) {
        var rows=courseOverviewLessons(schedule,from,to);long expected=rows.stream().mapToLong(r->((Number)r.get("expectedCount")).longValue()).sum();
        long formalExpected=rows.stream().filter(r->"FINAL".equals(r.get("reviewStage"))).mapToLong(r->((Number)r.get("expectedCount")).longValue()).sum();
        return Map.of("lessons",rows,"expectedPersonOccurrences",expected,"formalExpectedPersonOccurrences",formalExpected);
    }
    public Map<String,Object> pendingReviewCount(String role) {
        var assigned = roles();
        require(Set.of("education","admin","business_admin").contains(role)
                && (assigned.contains("admin") || assigned.contains(role)
                    || ("admin".equals(role) && assigned.contains("business_admin"))),
                "当前身份无权查看审核提醒");
        String stage = "education".equals(role) ? "PENDING_FIRST" : "PENDING_FINAL";
        long count = db.jdbc().queryForObject("SELECT COUNT(*) FROM (SELECT r.schedule_id,r.class_date "
                + "FROM edu_class_sign_in r JOIN edu_course_schedule c ON c.schedule_id=r.schedule_id "
                + "WHERE r.del_flag='0' AND c.del_flag='0' AND COALESCE(r.review_stage,"
                + "CASE WHEN r.review_status='1' THEN 'FINAL' WHEN r.review_status='2' THEN 'RETURNED' "
                + "ELSE 'PENDING_FIRST' END)=? GROUP BY r.schedule_id,r.class_date) pending", Long.class, stage);
        return Map.of("count",count);
    }

    /** Review queues come from submitted sheets, not the full school calendar. */
    private List<Map<String,Object>> pendingReviewSheets(String role) {
        var stages="education".equals(role)?List.of("PENDING_FIRST"):"business_admin".equals(role)?List.of("PENDING_FINAL"):List.of("PENDING_FIRST","PENDING_FINAL");
        return db.rows("SELECT sheet.schedule_id,DATE_FORMAT(sheet.class_date,'%Y-%m-%d') class_date,l.lesson_id,l.lesson_no,"+displayLessonNoSql("l")+",COALESCE(l.course_year,c.course_year) year,COALESCE(l.term_name,c.term_name) term_name,c.period_name,COALESCE(l.course_name,c.course_class_name) course_name,TIME_FORMAT(COALESCE(l.start_time,c.start_time),'%H:%i') start_time,TIME_FORMAT(COALESCE(l.end_time,c.end_time),'%H:%i') end_time,c.status schedule_status,COALESCE(l.teacher_id,c.teacher_id) teacher_id,c.grade_name,c.subject_name,COALESCE(NULLIF(TRIM(u.nick_name),''),u.user_name) teacher_name,COALESCE(r.review_stage,CASE WHEN r.review_status='1' THEN 'FINAL' WHEN r.review_status='2' THEN 'RETURNED' ELSE 'PENDING_FIRST' END) stage,l.locked,l.roster_snapshot,c.class_mode,c.del_flag course_deleted,sheet.record_count "
                +"FROM (SELECT schedule_id,class_date,MIN(sign_in_id) first_id,COUNT(*) record_count FROM edu_class_sign_in WHERE del_flag='0' GROUP BY schedule_id,class_date) sheet "
                +"JOIN edu_class_sign_in r ON r.sign_in_id=sheet.first_id JOIN edu_course_schedule c ON c.schedule_id=sheet.schedule_id AND c.del_flag='0' "
                +"LEFT JOIN edu_attendance_lesson l ON l.lesson_id=(SELECT MIN(z.lesson_id) FROM edu_attendance_lesson z WHERE z.schedule_id=sheet.schedule_id AND z.class_date=sheet.class_date) "
                +"LEFT JOIN sys_user u ON u.user_id=COALESCE(l.teacher_id,c.teacher_id) "
                +"WHERE COALESCE(r.review_stage,CASE WHEN r.review_status='1' THEN 'FINAL' WHEN r.review_status='2' THEN 'RETURNED' ELSE 'PENDING_FIRST' END) IN ("+String.join(",",Collections.nCopies(stages.size(),"?"))+") ORDER BY sheet.class_date,sheet.schedule_id",stages.toArray());
    }
    private Map<String,Object> reviewTodos(String role) {
        var rows=pendingReviewSheets(role);
        // Old imports may not yet have a stable occurrence/snapshot. Repair only queued courses that need it.
        var legacy=new LinkedHashSet<Long>();
        for(var row:rows)if("0".equals(text(row.get("courseDeleted")))&&!"2".equals(text(row.get("classMode")))&&(row.get("lessonId")==null||!yes(row.get("locked"))))legacy.add(id(row.get("scheduleId")));
        if(!legacy.isEmpty()){for(long schedule:legacy)sync(schedule);rows=pendingReviewSheets(role);}
        for(var row:rows) {
            Object snapshot=row.remove("rosterSnapshot"),count=row.remove("recordCount");
            row.put("expectedCount",snapshot==null?Integer.parseInt(text(count)):JSON.parseArray(text(snapshot)).size());
            row.remove("courseDeleted");row.remove("classMode");row.put("upcoming",false);row.put("overdue",false);
        }
        return Map.of("courses",List.of(),"count",rows.size(),"overdueCount",0L,"items",rows);
    }

    @Transactional public Map<String,Object> todos(String role) { return todos(role,false); }
    @Transactional public Map<String,Object> todos(String role, boolean allTeacherLessons) {
        var roles=roles();if("admin".equals(role)&&!roles.contains("admin")&&roles.contains("business_admin"))role="business_admin";require(Set.of("teacher","education","business_admin","admin").contains(role),"请选择有效身份");require(roles.contains("admin")||roles.contains(role),"当前身份无权查看待办");
        if(!"teacher".equals(role))return reviewTodos(role);
        var items=new ArrayList<Map<String,Object>>();var now=LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        var candidates=new ArrayList<Map<String,Object>>();
        var courses=db.rows("SELECT schedule_id,status,course_class_name course_name,course_year year,term_name,period_name,CONCAT(TIME_FORMAT(start_time,'%H:%i'),'–',TIME_FORMAT(end_time,'%H:%i')) time_slot,grade_name FROM edu_course_schedule WHERE del_flag='0' AND COALESCE(class_mode,'1')<>'2'"+("teacher".equals(role)?" AND (teacher_id=? OR EXISTS(SELECT 1 FROM edu_attendance_lesson owned WHERE owned.schedule_id=edu_course_schedule.schedule_id AND owned.locked=1 AND owned.teacher_id=?))":""),"teacher".equals(role)?new Object[]{SecurityUtils.getUserId(),SecurityUtils.getUserId()}:new Object[]{});
        for(var c:courses)for(var l:sync(id(c.get("scheduleId")))) { l.put("scheduleStatus",c.get("status"));candidates.add(l); }
        // Existing sheets, including pre-migration dates and single lessons, remain actionable.
        String teacherFilter="teacher".equals(role)?" AND COALESCE(l.teacher_id,c.teacher_id)=?":"";
        var historical=db.rows("SELECT DISTINCT c.schedule_id,DATE_FORMAT(r.class_date,'%Y-%m-%d') class_date,l.lesson_no,"+displayLessonNoSql("l")+",l.course_year year,l.term_name,c.period_name,COALESCE(l.course_name,c.course_class_name) course_name,TIME_FORMAT(COALESCE(l.start_time,c.start_time),'%H:%i') start_time,TIME_FORMAT(COALESCE(l.end_time,c.end_time),'%H:%i') end_time,c.status schedule_status,COALESCE(l.teacher_id,c.teacher_id) teacher_id FROM edu_class_sign_in r JOIN edu_course_schedule c ON c.schedule_id=r.schedule_id AND c.del_flag='0' LEFT JOIN edu_attendance_lesson l ON l.schedule_id=r.schedule_id AND l.class_date=r.class_date WHERE r.del_flag='0'"+teacherFilter,"teacher".equals(role)?new Object[]{SecurityUtils.getUserId()}:new Object[]{});
        var bookings = db.rows("SELECT c.schedule_id,DATE_FORMAT(e.class_date,'%Y-%m-%d') class_date,"
                + "c.course_class_name course_name,TIME_FORMAT(c.start_time,'%H:%i') start_time,"
                + "TIME_FORMAT(c.end_time,'%H:%i') end_time,c.status schedule_status,c.teacher_id,"
                + "COUNT(CASE WHEN e.enrollment_status IN "+SINGLE_CONFIRMED_SQL+" THEN 1 END) expected_count "
                + "FROM edu_enrollment e JOIN edu_course_schedule c ON c.schedule_id=e.schedule_id "
                + "WHERE c.del_flag='0' AND c.status='0' AND c.class_mode='2' AND c.teacher_id=? "
                + "AND e.del_flag='0' AND e.enrollment_status IN ('0','1','待确认','已确认','报名成功') AND e.class_date IS NOT NULL "
                + "GROUP BY c.schedule_id,e.class_date,c.course_class_name,c.start_time,c.end_time,c.status,c.teacher_id",SecurityUtils.getUserId());
        var bookingByDate = new HashMap<String,Map<String,Object>>();
        for (var booking : bookings) bookingByDate.put(attendanceKey(booking),booking);
        var keys = new HashSet<String>();
        for (var lesson : candidates) keys.add(attendanceKey(lesson));
        for (var lesson : historical) if (keys.add(attendanceKey(lesson))) candidates.add(lesson);
        for (var booking : bookings) if (keys.add(attendanceKey(booking))) candidates.add(booking);
        if (allTeacherLessons) {
            for (var single : db.rows("SELECT c.schedule_id,c.teacher_id,c.start_date,c.end_date,c.class_pattern,c.custom_dates,c.period_name,c.term_name,"
                    + "c.course_class_name course_name,TIME_FORMAT(c.start_time,'%H:%i') start_time,"
                    + "TIME_FORMAT(c.end_time,'%H:%i') end_time,c.status schedule_status "
                    + "FROM edu_course_schedule c WHERE c.del_flag='0' AND c.status='0' AND c.class_mode='2' AND c.teacher_id=?",
                    SecurityUtils.getUserId())) {
                for (LocalDate date : ScheduleCalendar.dates(single,courseAdjustments(single))) {
                    var lesson = new LinkedHashMap<String,Object>();
                    for (String field : List.of("scheduleId","courseName","startTime","endTime","scheduleStatus","teacherId"))
                        lesson.put(field,single.get(field));
                    lesson.put("classDate",date.toString());
                    if (keys.add(attendanceKey(lesson))) candidates.add(lesson);
                }
            }
        }
        // Metadata supports filters without sending unrelated rosters or user records to the client.
        var courseMetadata=new HashMap<String,Map<String,Object>>();
        for(var c:db.rows("SELECT schedule_id,grade_name,subject_name,teacher_id,course_year,term_name,period_name,class_mode FROM edu_course_schedule WHERE del_flag='0'"))courseMetadata.put(text(c.get("scheduleId")),c);
        var teacherNames=new HashMap<String,String>();
        for(var t:db.rows("SELECT user_id,COALESCE(NULLIF(TRIM(nick_name),''),user_name) teacher_name FROM sys_user"))teacherNames.put(text(t.get("userId")),text(t.get("teacherName")));
        for(var l:candidates) {
            if(yes(l.get("cancelled"))||l.get("classDate")==null)continue;
            var review=db.rows("SELECT COALESCE(review_stage,CASE WHEN review_status='1' THEN 'FINAL' WHEN review_status='2' THEN 'RETURNED' ELSE 'PENDING_FIRST' END) stage FROM edu_class_sign_in WHERE schedule_id=? AND class_date=? AND del_flag='0' LIMIT 1",l.get("scheduleId"),l.get("classDate"));
            var metadata=courseMetadata.getOrDefault(text(l.get("scheduleId")),Map.of());
            boolean single="2".equals(text(metadata.get("classMode")));
            var booking=bookingByDate.get(attendanceKey(l));
            long booked=booking==null?0:((Number)booking.get("expectedCount")).longValue();
            String stage=review.isEmpty()?"UNSUBMITTED":text(review.get(0).get("stage"));
            if (single && review.isEmpty() && booked==0) stage=booking==null?"NO_BOOKING":"BOOKING_PENDING";
            boolean overdue=false;
            boolean upcoming=false;
            if(!allTeacherLessons&&"UNSUBMITTED".equals(stage)&&!"0".equals(text(l.get("scheduleStatus"))))continue;
            if("teacher".equals(role)) {
                if(l.get("teacherId")!=null&&!text(l.get("teacherId")).equals(text(SecurityUtils.getUserId())))continue;
                if(!allTeacherLessons&&!Set.of("UNSUBMITTED","RETURNED").contains(stage))continue;
                LocalTime start=parseTime(l.get("startTime"));
                upcoming=start==null||now.isBefore(LocalDate.parse(text(l.get("classDate"))).atTime(start));
                if(upcoming&&!allTeacherLessons)continue;
                LocalTime end=parseTime(l.get("endTime"));overdue=end!=null&&now.isAfter(LocalDate.parse(text(l.get("classDate"))).atTime(end));
            } else if("education".equals(role)?!"PENDING_FIRST".equals(stage):"business_admin".equals(role)?!"PENDING_FINAL".equals(stage):!Set.of("PENDING_FIRST","PENDING_FINAL").contains(stage))continue;
            var item=new LinkedHashMap<String,Object>(l);
            if (single && review.isEmpty()) item.put("expectedCount",booked);
            else if (l.get("lessonId")!=null) item.put("expectedCount",listedRoster(l).size());
            else if ("UNSUBMITTED".equals(stage)) item.put("expectedCount",db.jdbc().queryForObject(
                    "SELECT COUNT(*) FROM edu_enrollment WHERE schedule_id=? AND class_date=? AND enrollment_status='1' AND del_flag='0'",
                    Long.class,l.get("scheduleId"),l.get("classDate")));
            else item.put("expectedCount",db.jdbc().queryForObject(
                    "SELECT COUNT(*) FROM edu_class_sign_in WHERE schedule_id=? AND class_date=? AND del_flag='0'",
                    Long.class,l.get("scheduleId"),l.get("classDate")));
            item.put("classMode",single?"2":"1");
            item.putIfAbsent("year", metadata.get("courseYear"));
            item.putIfAbsent("termName", metadata.get("termName"));
            item.putIfAbsent("periodName", metadata.get("periodName"));
            item.put("gradeName",metadata.get("gradeName"));item.put("subjectName",metadata.get("subjectName"));
            Object lessonTeacher=l.get("teacherId")!=null?l.get("teacherId"):metadata.get("teacherId");
            item.put("teacherName",teacherNames.getOrDefault(text(lessonTeacher),""));
            item.put("stage",stage);item.put("upcoming",upcoming);item.put("overdue",overdue&&Set.of("UNSUBMITTED","RETURNED").contains(stage));items.add(item);
        }
        items.sort(Comparator.comparing(r->text(r.get("classDate"))));return Map.of("courses","teacher".equals(role)&&allTeacherLessons?db.rows("SELECT schedule_id,course_class_name course_name,"
                +"course_year year,term_name,period_name,CONCAT(TIME_FORMAT(start_time,'%H:%i'),'–',TIME_FORMAT(end_time,'%H:%i')) time_slot,grade_name,class_mode FROM edu_course_schedule "
                +"WHERE del_flag='0' AND (teacher_id=? OR EXISTS(SELECT 1 FROM edu_attendance_lesson owned WHERE owned.schedule_id=edu_course_schedule.schedule_id AND owned.locked=1 AND owned.teacher_id=?)) ORDER BY course_year DESC,schedule_id DESC",SecurityUtils.getUserId(),SecurityUtils.getUserId()):List.of(),"count",items.size(),"overdueCount",items.stream().filter(r->Boolean.TRUE.equals(r.get("overdue"))).count(),"items",items);
    }
    private String attendanceKey(Map<String,Object> lesson) {
        return lesson.get("scheduleId")+":"+lesson.get("classDate");
    }

    public boolean singleSignUpcoming(com.ruoyi.system.domain.EduCourseSchedule schedule, String classDate) {
        LocalDate date=ScheduleCalendar.date(classDate);
        require(date!=null,"请选择有效的一对一课次日期");
        var occurrence=db.rows("SELECT start_time FROM edu_attendance_lesson WHERE schedule_id=? AND class_date=? "
                + "AND locked=1 AND cancelled=0 ORDER BY lesson_id LIMIT 1",schedule.getScheduleId(),date);
        LocalTime start=occurrence.isEmpty()?schedule.getStartTime():parseTime(occurrence.get(0).get("startTime"));
        if (start==null && schedule.getTimeSlot()!=null) start=parseTime(schedule.getTimeSlot().split("[-–—]",2)[0].strip());
        var now=LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        return date.isAfter(now.toLocalDate()) || (date.equals(now.toLocalDate()) && (start==null || now.toLocalTime().isBefore(start)));
    }

    @Transactional
    public Map<String,Object> teacherLesson(long schedule, long lessonId) {
        var assigned=roles();
        require(assigned.contains("teacher")||assigned.contains("admin"),"仅任课教师可查看课次");
        var row=lesson(schedule,lessonId);
        require(!yes(row.get("cancelled"))&&row.get("classDate")!=null,"该讲已停课，请刷新课次列表");
        require(assigned.contains("admin")||text(row.get("teacherId")).equals(text(SecurityUtils.getUserId())),
                "只能查看自己负责的课次");
        row.put("periodName", course(schedule).get("periodName"));
        row.put("upcoming",!started(row));
        return row;
    }

    public void requireStarted(long schedule, String date, Long lessonId) {
        var row=lessonId==null?forDate(schedule,date):lesson(schedule,lessonId);
        require(!yes(row.get("cancelled"))&&LocalDate.parse(date).equals(ScheduleCalendar.date(row.get("classDate"))),"课次时间已调整，请重新加载后提交");
        require(started(row),"尚未到实际开课时间，请开课后提交点名");
    }

    private boolean started(Map<String,Object> row) {
        LocalDate date=ScheduleCalendar.date(row.get("classDate"));
        LocalTime start=parseTime(row.get("startTime"));
        return date!=null&&start!=null&&!LocalDateTime.now(ZoneId.of("Asia/Shanghai")).isBefore(date.atTime(start));
    }

    private static LocalTime parseTime(Object value){try{return LocalTime.parse(text(value));}catch(RuntimeException ex){return null;}}
}
