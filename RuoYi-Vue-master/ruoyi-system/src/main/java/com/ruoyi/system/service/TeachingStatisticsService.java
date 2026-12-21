package com.ruoyi.system.service;

import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.shop.ShopRepository;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 管理员教学统计：课程报名人次与实际消课人次共用同一筛选范围，只读、不生成考勤。 */
@Service
public class TeachingStatisticsService {
    private final ShopRepository db;
    public TeachingStatisticsService(ShopRepository db){this.db=db;}
    public record Filter(Integer courseYear,String termName,String stage,String subjectName,Long teacherId,Integer lessonNo,Long scheduleId,LocalDate weekStart) {
        public Filter(Integer courseYear,String termName,String stage,String subjectName,Long teacherId,Integer lessonNo){this(courseYear,termName,stage,subjectName,teacherId,lessonNo,null);}
        public Filter(Integer courseYear,String termName,String stage,String subjectName,Long teacherId,Integer lessonNo,Long scheduleId) {
            this(courseYear,termName,stage,subjectName,teacherId,lessonNo,scheduleId,null);
        }
        public Filter {
            termName=termName==null?"":termName.trim();stage=stage==null?"":stage.trim();subjectName=subjectName==null?"":subjectName.trim();
            if(courseYear!=null&&(courseYear<2000||courseYear>2100)||!Set.of("","primary","junior","senior").contains(stage)||termName.length()>64||subjectName.length()>64||teacherId!=null&&teacherId<=0||scheduleId!=null&&scheduleId<=0||lessonNo!=null&&(lessonNo<1||lessonNo>3661))throw new ServiceException("统计筛选条件无效");
            if (weekStart!=null && (courseYear==null || weekStart.getDayOfWeek()!=DayOfWeek.MONDAY
                    || courseYear<weekStart.getYear() || courseYear>weekStart.plusDays(6).getYear()))
                throw new ServiceException("请选择属于该年份的统计周");
        }
    }
    private static String text(Object o){return o==null?"":o.toString();}
    private static int number(Object o){return o==null?0:Integer.parseInt(o.toString());}
    private static boolean yes(Object o){return Boolean.TRUE.equals(o)||"1".equals(text(o));}
    public static String stage(Object grade){String g=text(grade).trim();if(g.startsWith("初")||Set.of("七年级","八年级","九年级").contains(g))return "junior";if(g.startsWith("高"))return "senior";if(g.startsWith("小")||Set.of("一年级","二年级","三年级","四年级","五年级","六年级").contains(g))return "primary";return "";}
    private static String term(Object value){String s=text(value);if(s.startsWith("寒假"))return "寒假";if(s.startsWith("暑假"))return "暑假";if(s.startsWith("一对一"))return "一对一";return s;}
    // Deleted courses leave every statistics scope; disabled/closed-for-enrollment courses retain history.
    private List<Map<String,Object>> courses(){return db.rows("SELECT c.schedule_id,c.course_year,c.term_name,c.period_name,c.class_pattern,c.custom_dates,c.start_date,c.end_date,c.start_time,c.end_time,c.grade_name,c.subject_name,c.class_mode,c.course_class_name,c.teacher_id,COALESCE(NULLIF(TRIM(u.user_name),''),NULLIF(TRIM(u.nick_name),''),c.teacher_name,'教师待配置') teacher_name FROM edu_course_schedule c LEFT JOIN sys_user u ON u.user_id=c.teacher_id WHERE c.del_flag='0' ORDER BY c.course_year DESC,c.schedule_id");}
    private boolean courseMatches(Map<String,Object> c,Filter f){return (f.scheduleId()==null||text(f.scheduleId()).equals(text(c.get("scheduleId"))))&&(f.weekStart()!=null||f.courseYear()==null||f.courseYear()==number(c.get("courseYear")))&&(f.termName().isEmpty()||f.termName().equals(term(c.get("termName"))))&&(f.stage().isEmpty()||f.stage().equals(stage(c.get("gradeName"))))&&(f.subjectName().isEmpty()||f.subjectName().equals(text(c.get("subjectName"))));}
    private String ids(List<Map<String,Object>> courses){return courses.stream().map(c->"?").collect(Collectors.joining(","));}
    private Object[] args(List<Map<String,Object>> courses){return courses.stream().map(c->c.get("scheduleId")).toArray();}
    private List<Map<String,Object>> lessons(List<Map<String,Object>> courses){if(courses.isEmpty())return List.of();return db.rows("SELECT l.*,COALESCE(NULLIF(TRIM(u.user_name),''),NULLIF(TRIM(u.nick_name),''),'教师待配置') teacher_name FROM edu_attendance_lesson l LEFT JOIN sys_user u ON u.user_id=l.teacher_id WHERE l.schedule_id IN ("+ids(courses)+") ORDER BY l.schedule_id,l.lesson_no",args(courses));}
    private List<Map<String,Object>> adjustments(List<Map<String,Object>> courses){if(courses.isEmpty())return List.of();return db.rows("SELECT s.schedule_id,a.original_date,a.adjusted_date FROM edu_course_schedule s JOIN edu_schedule_adjustment a ON a.schedule_id=s.schedule_id OR (a.schedule_id=0 AND a.term_name=s.term_name AND a.period_name=s.period_name AND NOT EXISTS(SELECT 1 FROM edu_schedule_adjustment x WHERE x.schedule_id=s.schedule_id AND x.original_date=a.original_date)) WHERE s.schedule_id IN ("+ids(courses)+") ORDER BY s.schedule_id,a.original_date",args(courses));}
    private static Map<String,List<Map<String,Object>>> grouped(List<Map<String,Object>> rows){var m=new HashMap<String,List<Map<String,Object>>>();for(var r:rows)m.computeIfAbsent(text(r.get("scheduleId")),k->new ArrayList<>()).add(r);return m;}
    private Map<String,List<Map<String,Object>>> calendar(List<Map<String,Object>> courses,List<Map<String,Object>> snapshots,List<Map<String,Object>> adjustments){
        var existing=grouped(snapshots);var changed=grouped(adjustments);var result=new HashMap<String,List<Map<String,Object>>>();
        for(var c:courses){String id=text(c.get("scheduleId"));var old=existing.getOrDefault(id,List.of());var byOriginal=new HashMap<LocalDate,Map<String,Object>>();int next=0;for(var l:old){byOriginal.put(ScheduleCalendar.date(l.get("originalDate")),l);next=Math.max(next,number(l.get("lessonNo")));}
            var moved=new HashMap<LocalDate,LocalDate>();for(var a:changed.getOrDefault(id,List.of())){LocalDate date=ScheduleCalendar.date(a.get("originalDate"));if(date==null||moved.containsKey(date))throw new ServiceException("课程 "+id+" 调课日期异常，请核对");moved.put(date,ScheduleCalendar.date(a.get("adjustedDate")));}
            SortedSet<LocalDate> originals;try{originals=ScheduleCalendar.dates(c,List.of());}catch(RuntimeException e){throw new ServiceException("课程 "+id+" 的讲次日期异常，请核对");}
            var rows=new ArrayList<Map<String,Object>>();var added=new HashSet<String>();
            for(LocalDate original:originals){var snapshot=byOriginal.get(original);var l=new LinkedHashMap<String,Object>();if(snapshot!=null)l.putAll(snapshot);else{l.put("lessonNo",++next);l.put("originalDate",original);}
                boolean frozen=snapshot!=null&&(yes(snapshot.get("locked"))||snapshot.get("rosterSnapshot")!=null);
                if(!frozen){LocalDate actual=moved.containsKey(original)?moved.get(original):original;l.put("classDate",actual);l.put("cancelled",actual==null);l.put("teacherId",c.get("teacherId"));l.put("teacherName",c.get("teacherName"));l.put("startTime",c.get("startTime"));l.put("endTime",c.get("endTime"));}
                l.put("scheduleId",c.get("scheduleId"));rows.add(l);added.add(text(l.get("lessonNo")));
            }
            for(var l:old)if(added.add(text(l.get("lessonNo"))) && (originals.isEmpty() || yes(l.get("locked")) || l.get("rosterSnapshot")!=null))rows.add(new LinkedHashMap<>(l));
            rows.removeIf(l->!LessonOrder.active(l));
            LessonOrder.number(rows);
            for(var l:rows) l.put("lessonNo",l.get("displayLessonNo"));
            result.put(id,rows);
        }return result;
    }
    private List<Map<String,Object>> registrations(List<Map<String,Object>> courses){if(courses.isEmpty())return List.of();String in=ids(courses);
        var rows=new ArrayList<Map<String,Object>>(db.rows("SELECT e.schedule_id,e.enrollment_id,COALESCE(e.student_id,a.student_id) student_id,e.lesson_account_id,e.student_name,e.class_date,1 start_lesson,NULL end_lesson,'ENROLLED' source FROM edu_enrollment e LEFT JOIN edu_student_lesson_account a ON a.account_id=e.lesson_account_id AND a.parent_id=e.parent_id WHERE e.schedule_id IN ("+in+") AND e.del_flag='0' AND COALESCE(e.bill_type,'')<>'CART_ORDER' AND COALESCE(e.enrollment_status,'') NOT IN ('2','3','已取消','已拒绝','老师已拒绝') AND NOT EXISTS(SELECT 1 FROM edu_attendance_membership m WHERE m.schedule_id=e.schedule_id AND (m.enrollment_id=e.enrollment_id OR (m.source NOT IN ('OFFLINE','LINKED_OFFLINE') AND m.student_id=COALESCE(e.student_id,a.student_id))))",args(courses)));
        rows.addAll(db.rows("SELECT m.schedule_id,m.enrollment_id,m.student_id,st.student_name,NULL class_date,m.start_lesson,m.end_lesson,m.source,m.payment_status FROM edu_attendance_membership m JOIN edu_student st ON st.student_id=m.student_id LEFT JOIN edu_enrollment e ON e.enrollment_id=m.enrollment_id WHERE m.schedule_id IN ("+in+") AND st.del_flag='0' AND (m.source='ENROLLED' OR (m.source IN ('OFFLINE','LINKED_OFFLINE') AND m.enrollment_id IS NOT NULL)) AND (m.end_lesson IS NULL OR m.end_lesson>=m.start_lesson) AND (m.enrollment_id IS NULL OR (e.del_flag='0' AND COALESCE(e.bill_type,'')<>'CART_ORDER' AND COALESCE(e.enrollment_status,'') NOT IN ('2','3','已取消','已拒绝','老师已拒绝')))",args(courses)));return PaidClassAdmission.registrations(db,rows);
    }
    public static LocalDate mondayOf(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static boolean inWeek(LocalDate date, Filter f) {
        return f.weekStart()==null || date!=null && !date.isBefore(f.weekStart()) && date.isBefore(f.weekStart().plusWeeks(1));
    }

    private List<Map<String,Object>> completedAttendance(List<Map<String,Object>> courses, LocalDate start, LocalDate end) {
        if(courses!=null&&courses.isEmpty())return List.of();
        var values=new ArrayList<Object>();
        values.add(LocalDateTime.now(ZoneId.of("Asia/Shanghai")));
        var scope=new StringBuilder();
        if(courses!=null) {
            scope.append(" AND r.schedule_id IN (").append(ids(courses)).append(")");
            values.addAll(Arrays.asList(args(courses)));
        }
        if(start!=null) {
            scope.append(" AND r.class_date>=? AND r.class_date<?");
            values.add(start);
            values.add(end);
        }
        var rows=db.rows("""
            SELECT r.sign_in_id,r.schedule_id,r.enrollment_id,COALESCE(r.student_id,e.student_id,a.student_id) student_id,
                   e.lesson_account_id,r.student_name,r.class_date,c.class_mode,c.course_year,c.term_name,c.course_class_name,
                   COALESCE(l.teacher_id,c.teacher_id) teacher_id,
                   COALESCE(NULLIF(TRIM(u.user_name),''),NULLIF(TRIM(u.nick_name),''),c.teacher_name,'教师待配置') teacher_name,
                   COALESCE(l.start_time,c.start_time) start_time,COALESCE(l.end_time,c.end_time) end_time,
                   CONCAT(TIME_FORMAT(COALESCE(l.start_time,c.start_time),'%H:%i'),'-',TIME_FORMAT(COALESCE(l.end_time,c.end_time),'%H:%i')) time_slot
            FROM edu_class_sign_in r JOIN edu_course_schedule c ON c.schedule_id=r.schedule_id AND c.del_flag='0'
            LEFT JOIN edu_enrollment e ON e.enrollment_id=r.enrollment_id
            LEFT JOIN edu_student_lesson_account a ON a.account_id=e.lesson_account_id AND a.parent_id=e.parent_id
            LEFT JOIN edu_attendance_lesson l ON l.lesson_id=(SELECT MIN(z.lesson_id) FROM edu_attendance_lesson z WHERE z.schedule_id=r.schedule_id AND z.class_date=r.class_date)
            LEFT JOIN sys_user u ON u.user_id=COALESCE(l.teacher_id,c.teacher_id)
            WHERE r.del_flag='0' AND r.sign_status IN ('1','4','5')
              AND COALESCE(NULLIF(TRIM(r.review_stage),''),CASE WHEN r.review_status='1' THEN 'FINAL' ELSE '' END)='FINAL'
              AND TIMESTAMP(r.class_date,COALESCE(l.end_time,c.end_time))<=?
            """+scope+" ORDER BY r.class_date DESC,r.schedule_id,r.sign_in_id",values.toArray());

        var result=new LinkedHashMap<String,Map<String,Object>>();
        for(var source:rows) {
            var row=new LinkedHashMap<>(source);
            String date=ScheduleCalendar.date(row.get("classDate")).toString();
            String key=text(row.get("scheduleId"))+"@"+date+"@"+identity(row);
            row.put("classDate",date);
            row.put("recordKey",key);
            row.put("personCount","2".equals(text(row.get("classMode")))?new BigDecimal("1.5"):BigDecimal.ONE);
            result.putIfAbsent(key,row);
        }
        return new ArrayList<>(result.values());
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> weeklyLessons(LocalDate start) {
        var groups=completedAttendance(null,start,start.plusWeeks(1)).stream().collect(Collectors.groupingBy(
            r->r.get("scheduleId")+"@"+r.get("classDate"),LinkedHashMap::new,Collectors.toList()));
        return groups.values().stream().map(rows->{
            var first=rows.get(0);
            Map<String,Object> lesson=new LinkedHashMap<>();
            for(String key:List.of("scheduleId","classDate","courseClassName","teacherName","timeSlot","courseYear","termName"))
                lesson.put(key,first.get(key));
            lesson.put("actualCount",rows.size());
            lesson.put("consumptionCount",personCount(rows));
            return lesson;
        }).toList();
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> weeklyHistory(LocalDate start, LocalDate end) {
        var groups=completedAttendance(null,start,end).stream().collect(Collectors.groupingBy(
            r->mondayOf(ScheduleCalendar.date(r.get("classDate"))),LinkedHashMap::new,Collectors.toList()));
        return groups.entrySet().stream().map(entry->Map.<String,Object>of("weekStart",entry.getKey().toString(),
            "actualCount",entry.getValue().size(),"consumptionCount",personCount(entry.getValue()))).toList();
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> lessonDetails(long scheduleId, LocalDate day) {
        return completedAttendance(List.of(Map.of("scheduleId",scheduleId)),day,day.plusDays(1)).stream()
            .sorted(Comparator.comparing(r->text(r.get("studentName"))))
            .map(row->{
                Map<String,Object> detail=new LinkedHashMap<>();
                for(String key:List.of("recordKey","studentName","courseClassName","classDate","timeSlot"))
                    detail.put(key,row.get(key));
                detail.put("consumptionCount",row.get("personCount"));
                return detail;
            }).toList();
    }

    private static String identity(Map<String,Object> row){for(String key:List.of("studentId","lessonAccountId","enrollmentId","signInId"))if(row.get(key)!=null)return key+":"+row.get(key);return "name:"+text(row.get("studentName"));}
    private static Map<String,Object> decorated(Map<String,Object> course,Map<String,Object> row){var d=new LinkedHashMap<String,Object>(row);for(String key:List.of("courseClassName","courseYear","termName","subjectName","gradeName","classMode"))d.put(key,course.get(key));if(d.get("classDate")!=null)d.put("classDate",text(ScheduleCalendar.date(d.get("classDate"))));d.put("stage",stage(course.get("gradeName")));d.putIfAbsent("teacherId",course.get("teacherId"));d.putIfAbsent("teacherName",course.get("teacherName"));return d;}
    private static boolean teacherMatches(Map<String,Object> row,Filter f){return f.teacherId()==null||text(f.teacherId()).equals(text(row.get("teacherId")));}
    private boolean inSnapshot(Map<String,Object> candidate,Map<String,Object> lesson){Object value=lesson.get("rosterSnapshot");if(value==null)return true;try{for(var row:JSON.parseObject(value.toString(),new com.alibaba.fastjson2.TypeReference<List<Map<String,Object>>>(){}))if(Set.of("ENROLLED","OFFLINE").contains(text(row.get("source")))&&(identity(row).equals(identity(candidate))||row.get("enrollmentId")!=null&&text(row.get("enrollmentId")).equals(text(candidate.get("enrollmentId")))))return true;return false;}catch(RuntimeException e){throw new ServiceException("第"+lesson.get("lessonNo")+"讲名单快照异常，请核对");}}
    public record Report(List<Map<String,Object>> registered,List<Map<String,Object>> consumed,BigDecimal consumptionCount) {}
    public Report report(Filter f){
        var selected=courses().stream().filter(c->courseMatches(c,f)).toList();var courseMap=new HashMap<String,Map<String,Object>>();selected.forEach(c->courseMap.put(text(c.get("scheduleId")),c));
        var calendar=calendar(selected,lessons(selected),adjustments(selected));var registered=new LinkedHashMap<String,Map<String,Object>>();
        for(var candidate:registrations(selected)){
            var course=courseMap.get(text(candidate.get("scheduleId")));
            var row=decorated(course,candidate);
            if(f.weekStart()!=null||f.lessonNo()!=null){
                var lecture=calendar.getOrDefault(text(course.get("scheduleId")),List.of()).stream()
                    .filter(l->matchesPeriod(l,f)&&!yes(l.get("cancelled"))&&l.get("classDate")!=null)
                    .filter(l->activeRegistration(candidate,l)&&teacherMatches(l,f)).findFirst().orElse(null);
                if(lecture==null)continue;
                if(f.lessonNo()!=null){
                    row.put("lessonNo",f.lessonNo());
                    row.put("classDate",text(ScheduleCalendar.date(lecture.get("classDate"))));
                }
                row.put("teacherId",lecture.get("teacherId"));row.put("teacherName",lecture.get("teacherName"));
            }else if(!teacherMatches(row,f))continue;
            row.put("recordKey",course.get("scheduleId")+"@"+identity(candidate));
            row.put("personCount",1);
            registered.putIfAbsent(text(row.get("recordKey")),row);
        }
        var consumed=new ArrayList<Map<String,Object>>();
        LocalDate weekStart=f.weekStart();
        for(var raw:completedAttendance(selected,weekStart,weekStart==null?null:weekStart.plusWeeks(1))){
            var course=courseMap.get(text(raw.get("scheduleId")));
            LocalDate day=ScheduleCalendar.date(raw.get("classDate"));
            int no=calendar.getOrDefault(text(course.get("scheduleId")),List.of()).stream()
                .filter(l->Objects.equals(ScheduleCalendar.date(l.get("classDate")),day))
                .mapToInt(l->number(l.get("lessonNo"))).findFirst().orElse(0);
            if(f.lessonNo()!=null&&f.lessonNo()!=no||!teacherMatches(raw,f))continue;
            var row=decorated(course,raw);row.put("lessonNo",no);
            consumed.add(row);
        }
        return new Report(new ArrayList<>(registered.values()),consumed,personCount(consumed));
    }

    private boolean matchesPeriod(Map<String,Object> lesson, Filter f) {
        return (f.lessonNo()==null||f.lessonNo()==number(lesson.get("lessonNo")))
            && inWeek(ScheduleCalendar.date(lesson.get("classDate")),f);
    }

    private boolean activeRegistration(Map<String,Object> candidate, Map<String,Object> lesson) {
        int slot=number(lesson.get("membershipNo"));
        return number(candidate.get("startLesson"))<=slot
            && (candidate.get("endLesson")==null||number(candidate.get("endLesson"))>=slot)
            && (candidate.get("classDate")==null||Objects.equals(ScheduleCalendar.date(candidate.get("classDate")),ScheduleCalendar.date(lesson.get("classDate"))))
            && inSnapshot(candidate,lesson);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> summary(Filter f){var r=report(f);return Map.of("registeredCount",r.registered().size(),"consumedCount",r.consumptionCount(),"consumedActualCount",r.consumed().size());}
    @Transactional(readOnly=true)
    public Map<String,Object> details(Filter f,String metric,int page,int pageSize){if(!Set.of("registered","consumed").contains(metric)||page<1||pageSize<1||pageSize>100)throw new ServiceException("统计分页条件无效");var r=report(f);var rows="registered".equals(metric)?r.registered():r.consumed();long offset=(long)(page-1)*pageSize;int from=(int)Math.min(rows.size(),offset),to=Math.min(rows.size(),from+pageSize);return Map.of("rows",rows.subList(from,to),"total",rows.size(),"personCount","registered".equals(metric)?BigDecimal.valueOf(rows.size()):r.consumptionCount(),"page",page,"hasMore",to<rows.size());}

    private static void checkPage(String metric,int page,int pageSize) {
        if(!Set.of("registered","consumed").contains(metric)||page<1||pageSize<1||pageSize>100)
            throw new ServiceException("统计分页条件无效");
    }
    private static BigDecimal personCount(List<Map<String,Object>> rows) {
        return rows.stream().map(r->new BigDecimal(text(r.get("personCount")))).reduce(BigDecimal.ZERO,BigDecimal::add);
    }
    private static Map<String,Object> page(List<Map<String,Object>> rows,BigDecimal count,int page,int pageSize) {
        int from=(int)Math.min(rows.size(),(long)(page-1)*pageSize),to=Math.min(rows.size(),from+pageSize);
        return Map.of("rows",rows.subList(from,to),"total",rows.size(),"personCount",count,"page",page,"hasMore",to<rows.size());
    }
    /** Group the entire filtered result before pagination, so a child never reappears on another page. */
    @Transactional(readOnly=true)
    public Map<String,Object> students(Filter f,String metric,int page,int pageSize) {
        checkPage(metric,page,pageSize);
        var report=report(f);var records="registered".equals(metric)?report.registered():report.consumed();
        var grouped=new LinkedHashMap<String,List<Map<String,Object>>>();
        for(var row:records)grouped.computeIfAbsent(identity(row),key->new ArrayList<>()).add(row);
        var students=new ArrayList<Map<String,Object>>();
        for(var entry:grouped.entrySet()) {
            var rows=entry.getValue();var first=rows.get(0);var student=new LinkedHashMap<String,Object>();
            student.put("studentKey",entry.getKey());student.put("recordKey",entry.getKey());
            student.put("studentId",first.get("studentId"));student.put("studentName",first.get("studentName"));
            student.put("recordCount",rows.size());student.put("courseCount",rows.stream().map(r->text(r.get("scheduleId"))).distinct().count());
            student.put("personCount",personCount(rows));students.add(student);
        }
        students.sort(Comparator.<Map<String,Object>,String>comparing(r->text(r.get("studentName"))).thenComparing(r->text(r.get("studentKey"))));
        var result=new LinkedHashMap<String,Object>(page(students,personCount(records),page,pageSize));
        result.put("recordTotal",records.size());return result;
    }
    /** A student's popup keeps exactly the same filter and metric as the parent list. */
    @Transactional(readOnly=true)
    public Map<String,Object> studentDetails(Filter f,String metric,String studentKey,int page,int pageSize) {
        checkPage(metric,page,pageSize);
        if(studentKey==null||studentKey.isBlank()||studentKey.length()>200)throw new ServiceException("请选择学员");
        var report=report(f);var records="registered".equals(metric)?report.registered():report.consumed();
        var rows=records.stream().filter(r->studentKey.equals(identity(r))).toList();
        return page(rows,personCount(rows),page,pageSize);
    }
    /** Course -> student -> lecture navigation always keeps the same filter and course ID. */
    @Transactional(readOnly=true)
    public Map<String,Object> courseStatistics(Filter f,int page,int pageSize) {
        checkPage("registered",page,pageSize);var report=report(f);
        var selected=courses().stream().filter(c->courseMatches(c,f)).toList();
        var calendar=calendar(selected,lessons(selected),adjustments(selected));
        var registered=grouped(report.registered());var consumed=grouped(report.consumed());
        var rows=new ArrayList<Map<String,Object>>();
        for(var course:selected) {
            String id=text(course.get("scheduleId"));var regs=registered.getOrDefault(id,List.of());var signs=consumed.getOrDefault(id,List.of());
            if(f.weekStart()!=null){
                boolean hasLecture=calendar.getOrDefault(id,List.of()).stream()
                    .anyMatch(l->!yes(l.get("cancelled"))&&matchesPeriod(l,f)&&teacherMatches(l,f));
                if(!hasLecture&&regs.isEmpty()&&signs.isEmpty())continue;
            } else if(f.lessonNo()!=null) {
                var lecture=calendar.getOrDefault(id,List.of()).stream().filter(l->number(l.get("lessonNo"))==f.lessonNo()).findFirst().orElse(null);
                if(lecture==null&&regs.isEmpty()&&signs.isEmpty())continue;
                if(f.teacherId()!=null&&regs.isEmpty()&&signs.isEmpty()&&(lecture==null||!teacherMatches(lecture,f)))continue;
            } else if(!teacherMatches(course,f)&&regs.isEmpty()&&signs.isEmpty())continue;
            var row=new LinkedHashMap<String,Object>();
            for(String key:List.of("scheduleId","courseClassName","courseYear","termName","gradeName","subjectName","teacherId","teacherName","classMode"))row.put(key,course.get(key));
            row.put("registeredCount",regs.size());row.put("consumedCount",personCount(signs));row.put("consumedActualCount",signs.size());
            rows.add(row);
        }
        rows.sort(Comparator.comparingInt(r->number(r.get("registeredCount"))>0||number(r.get("consumedActualCount"))>0?0:1));
        var result=new LinkedHashMap<String,Object>(page(rows,report.consumptionCount(),page,pageSize));
        result.put("registeredCount",report.registered().size());result.put("consumedCount",report.consumptionCount());return result;
    }
    @Transactional(readOnly=true)
    public Map<String,Object> courseStudents(Filter f,int page,int pageSize) {
        checkPage("registered",page,pageSize);if(f.scheduleId()==null)throw new ServiceException("请选择课程");
        var report=report(f);var students=new LinkedHashMap<String,Map<String,Object>>();
        for(var records:List.of(report.registered(),report.consumed()))for(var row:records) {
            String key=identity(row);students.computeIfAbsent(key,k->{var student=new LinkedHashMap<String,Object>();student.put("studentKey",k);student.put("studentName",row.get("studentName"));student.put("registeredCount",0);student.put("consumedCount",BigDecimal.ZERO);student.put("consumedActualCount",0);return student;});
        }
        for(var row:report.registered()){var student=students.get(identity(row));student.put("registeredCount",number(student.get("registeredCount"))+1);}
        for(var row:report.consumed()){var student=students.get(identity(row));student.put("consumedCount",((BigDecimal)student.get("consumedCount")).add(new BigDecimal(text(row.get("personCount")))));student.put("consumedActualCount",number(student.get("consumedActualCount"))+1);}
        var rows=new ArrayList<>(students.values());rows.sort(Comparator.<Map<String,Object>,String>comparing(r->text(r.get("studentName"))).thenComparing(r->text(r.get("studentKey"))));
        var result=new LinkedHashMap<String,Object>(page(rows,report.consumptionCount(),page,pageSize));result.put("registeredCount",report.registered().size());result.put("consumedCount",report.consumptionCount());return result;
    }
    @Transactional(readOnly=true)
    public Map<String,Object> courseStudentLessons(Filter f,String studentKey,int page,int pageSize) {
        checkPage("consumed",page,pageSize);if(f.scheduleId()==null||studentKey==null||studentKey.isBlank()||studentKey.length()>200)throw new ServiceException("请选择课程和学员");
        var report=report(f);var registrations=report.registered().stream().filter(r->studentKey.equals(identity(r))).toList();var signs=report.consumed().stream().filter(r->studentKey.equals(identity(r))).toList();
        var courses=courses().stream().filter(c->courseMatches(c,f)).toList();var rows=new ArrayList<Map<String,Object>>();var included=new HashSet<String>();
        var calendar=calendar(courses,lessons(courses),adjustments(courses));
        for(var course:courses)for(var lecture:calendar.getOrDefault(text(course.get("scheduleId")),List.of())) {
            int no=number(lecture.get("lessonNo"));LocalDate date=ScheduleCalendar.date(lecture.get("classDate"));
            if(!matchesPeriod(lecture,f)||!teacherMatches(lecture,f))continue;
            var consumed=signs.stream().filter(r->Objects.equals(date,ScheduleCalendar.date(r.get("classDate")))&&no==number(r.get("lessonNo"))).toList();
            boolean eligible=registrations.stream().anyMatch(r->activeRegistration(r,lecture));
            if(!eligible&&consumed.isEmpty())continue;
            var row=decorated(course,lecture);row.remove("rosterSnapshot");row.put("originalDate",text(ScheduleCalendar.date(lecture.get("originalDate"))));row.put("classDate",date==null?"":date.toString());row.put("recordKey",course.get("scheduleId")+"@lecture:"+no);row.put("personCount",personCount(consumed));row.put("consumed",!consumed.isEmpty());row.put("consumptionStatus",!consumed.isEmpty()?"已消课":yes(lecture.get("cancelled"))?"停课":"未消课");rows.add(row);
            for(var sign:consumed)included.add(text(sign.get("recordKey")));
        }
        // Legacy or additional attendance without a matching calendar occurrence must remain visible.
        for(var sign:signs)if(included.add(text(sign.get("recordKey")))){var row=new LinkedHashMap<String,Object>(sign);row.put("consumed",true);row.put("consumptionStatus","已消课");rows.add(row);}
        rows.sort(Comparator.<Map<String,Object>>comparingInt(r->number(r.get("lessonNo"))).thenComparing(r->text(r.get("classDate"))));
        var result=new LinkedHashMap<String,Object>(page(rows,personCount(signs),page,pageSize));result.put("consumedActualCount",signs.size());return result;
    }
    private static Map<String,Object> option(Object value,Object label){return Map.of("value",text(value),"label",text(label));}
    @Transactional(readOnly=true)
    public Map<String,Object> options(){var courses=courses();var snapshots=lessons(courses);var calendar=calendar(courses,snapshots,adjustments(courses));var years=new TreeSet<Integer>(Comparator.reverseOrder());var terms=new TreeSet<String>();var subjects=new TreeSet<String>();var teachers=new LinkedHashMap<String,String>();var lectures=new TreeSet<Integer>();for(var c:courses){int y=number(c.get("courseYear"));if(y>=2000&&y<=2100)years.add(y);if(!text(c.get("termName")).isBlank())terms.add(term(c.get("termName")));if(!text(c.get("subjectName")).isBlank())subjects.add(text(c.get("subjectName")));if(c.get("teacherId")!=null)teachers.put(text(c.get("teacherId")),text(c.get("teacherName")));}for(var l:snapshots)if(l.get("teacherId")!=null)teachers.putIfAbsent(text(l.get("teacherId")),text(l.get("teacherName")));calendar.values().forEach(rows->rows.forEach(l->{if(number(l.get("lessonNo"))>0)lectures.add(number(l.get("lessonNo")));}));
        return Map.of("years",years.stream().map(y->option(y,y+"年")).toList(),"terms",terms.stream().map(t->option(t,t)).toList(),"subjects",subjects.stream().map(t->option(t,t)).toList(),"teachers",teachers.entrySet().stream().sorted(Map.Entry.comparingByValue()).map(e->option(e.getKey(),e.getValue())).toList(),"lessons",lectures.stream().map(n->option(n,"第"+n+"讲")).toList(),"stages",List.of(option("primary","小学"),option("junior","初中"),option("senior","高中")));
    }
}
