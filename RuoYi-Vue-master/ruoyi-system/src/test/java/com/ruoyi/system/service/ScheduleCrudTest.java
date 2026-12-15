package com.ruoyi.system.service;

import java.lang.reflect.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import com.ruoyi.common.core.domain.entity.*;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.EduCourseSchedule;
import com.ruoyi.system.mapper.*;
import com.ruoyi.system.service.impl.EduCourseScheduleServiceImpl;
import com.ruoyi.system.shop.ShopRepository;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;

/** 不写业务数据库；验证共享服务的归属、历史保护及真实 MyBatis 动态 SQL。 */
public class ScheduleCrudTest {
    EduCourseScheduleServiceImpl service;
    FakeDb db;
    EduCourseSchedule current, captured;
    Long[] deleted;
    @BeforeEach void setup() throws Exception {
        principal(21, "admin", "teacher"); db = new FakeDb(); current = course(); current.setScheduleId(10L);
        service = new EduCourseScheduleServiceImpl();
        inject(service, "customRulesEnabled", true);
        inject(service, "db", db);
        inject(service, "coursePrices", new CoursePriceService(db) { @Override public void syncSchedulePricing(long id) {} });
        var availability = new ScheduleAvailabilityService(); inject(availability,"db",db); inject(service,"availability",availability);
        inject(service, "singleService", new OneToOneEnrollmentService() { @Override public String subject(Long id) { return "数学"; } });
        inject(service, "parentMapper", proxy(MiniAppParentMapper.class, (p,m,a) -> List.of()));
        inject(service, "eduCourseScheduleMapper", proxy(EduCourseScheduleMapper.class, (p,m,a) -> {
            switch(m.getName()) {
                case "selectEduCourseScheduleByScheduleId": case "lockSchedule":
                    if (m.getName().equals("lockSchedule") && db.enrollmentArrivesOnLock) db.activeEnrollments = 1;
                    if (Long.valueOf(10).equals(a[0])) return current;
                    EduCourseSchedule foreign = course(); foreign.setScheduleId(20L); foreign.setTeacherId(22L); return foreign;
                case "insertEduCourseSchedule": case "updateEduCourseSchedule": captured = (EduCourseSchedule)a[0]; if(m.getName().equals("insertEduCourseSchedule")) captured.setScheduleId(30L); return 1;
                case "deleteEduCourseScheduleByScheduleIds": deleted = (Long[])a[0]; return deleted.length;
                case "selectEduCourseScheduleList": case "selectTimetableGrid": captured = (EduCourseSchedule)a[0]; return List.of();
                default: throw new AssertionError(m.getName());
            }
        }));
    }
    @Test void courseHoursAreSavedForCreatesAndPartialUpdatesWithoutChangingTimeOrLessonCount(){
        current.setClassMode("1");var s=course();s.setClassMode("1");s.setScheduleId(null);s.setStartTime(LocalTime.of(8,30));s.setEndTime(LocalTime.of(10,0));service.insertEduCourseSchedule(s);
        assertEquals(new java.math.BigDecimal("1.50"),captured.getLessonHours());assertFalse(captured.getLessonHoursManual());
        current.setLessonHours(new java.math.BigDecimal("2.00"));current.setLessonHoursManual(false);
        var patch=new EduCourseSchedule();patch.setScheduleId(10L);patch.setLessonHours(new java.math.BigDecimal("1.75"));service.updateEduCourseSchedule(patch,true);
        assertEquals(new java.math.BigDecimal("1.75"),captured.getLessonHours());assertTrue(captured.getLessonHoursManual());assertNull(captured.getStartTime());
        current.setLessonHours(new java.math.BigDecimal("1.75"));current.setLessonHoursManual(true);
        patch=new EduCourseSchedule();patch.setScheduleId(10L);patch.setCourseClassName("仅修改名称");service.updateEduCourseSchedule(patch,true);assertEquals(new java.math.BigDecimal("1.75"),captured.getLessonHours());
        patch=new EduCourseSchedule();patch.setScheduleId(10L);patch.setLessonHoursManual(false);service.updateEduCourseSchedule(patch,true);assertEquals(CourseLessonHours.duration(current.getStartTime(),current.getEndTime()),captured.getLessonHours());
    }
    @Test void singleHoursCanBeEditedWithoutChangingTheReservedSlot(){
        current.setClassMode("2");current.setLessonHours(new java.math.BigDecimal("2.00"));current.setLessonHoursManual(false);
        var patch=new EduCourseSchedule();patch.setScheduleId(10L);patch.setLessonHours(new java.math.BigDecimal("1.50"));service.updateEduCourseSchedule(patch,true);
        assertEquals(new java.math.BigDecimal("1.50"),captured.getLessonHours());assertTrue(captured.getLessonHoursManual());assertNull(captured.getStartTime());assertNull(captured.getEndTime());
        var draft=new com.ruoyi.system.domain.TeacherOneToOneDraft();draft.classroomId=1L;draft.startDate=java.time.LocalDate.of(2028,1,1);draft.lessonHours=new java.math.BigDecimal("1.50");draft.lessonHoursManual=true;
        var course=draft.toSchedule("数学",new ScheduleAvailabilityService.Slot("8:00-10:00",LocalTime.of(8,0),LocalTime.of(10,0)));assertEquals(draft.lessonHours,course.getLessonHours());assertTrue(course.getLessonHoursManual());
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void enrolledSingleCannotBypassProtectionUsingImportTestSwitch() throws Exception {
        principal(1,"admin"); current.setClassMode("2"); db.activeEnrollments=1;
        inject(service,"configService",proxy(ISysConfigService.class,(p,m,a)->"true"));
        var patch=new EduCourseSchedule();patch.setScheduleId(10L);patch.setCourseClassName("不允许覆盖");
        assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(patch));assertNull(captured);
    }
    @Test void attendanceOnlyMakeupCannotBeChangedThroughOrdinaryScheduleCrud() {
        principal(1,"admin");db.makeupSession=true;
        var patch=new EduCourseSchedule();patch.setScheduleId(10L);patch.setStatus("1");
        assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(patch,true));
        assertThrows(ServiceException.class,()->service.deleteEduCourseScheduleByScheduleIds(new Long[]{10L}));
        assertThrows(ServiceException.class,()->service.removeConfirmedSchedule(10L));assertNull(captured);assertNull(deleted);
    }
    @Test void teacherReadAndWriteIsolation() {
        principal(21,"teacher");
        EduCourseSchedule query = new EduCourseSchedule(); query.getParams().put("teacherUserId", 22L);
        service.selectEduCourseScheduleList(query); assertEquals(21L, captured.getParams().get("teacherUserId"));
        assertThrows(ServiceException.class, () -> service.selectEduCourseScheduleByScheduleId(20L));
        EduCourseSchedule foreign = course(); foreign.setTeacherId(22L);
        assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(foreign));
        assertThrows(ServiceException.class, () -> service.deleteEduCourseScheduleByScheduleIds(new Long[]{10L,20L}));
        assertNull(deleted);
    }
    @Test void simpleDraftUsesOneDateFixedSlotAndRealClassroom() {
        var draft = new com.ruoyi.system.domain.TeacherOneToOneDraft();
        draft.unitPrice=new java.math.BigDecimal("100.00");
        draft.classroomId=1L; draft.gradeName = "一年级"; draft.courseClassName = " 一对一数学 ";
        draft.startDate = LocalDate.parse("2026-12-28"); draft.timeSlot="8:00-10:00";
        var slot=new ScheduleAvailabilityService.Slot("8:00-10:00",LocalTime.of(8,0),LocalTime.of(10,0));
        EduCourseSchedule schedule = draft.toSchedule("数学",slot);
        schedule.setTeacherId(21L);
        assertEquals(1L,schedule.getClassroomId()); assertEquals("",schedule.getLessonLocation());
        assertEquals("周一", schedule.getPeriodName()); assertEquals(LocalTime.of(10,0), schedule.getEndTime());
        assertEquals(draft.startDate,ScheduleCalendar.date(schedule.getEndDate()));
        assertEquals(1, ScheduleCalendar.dates(draft.startDate, ScheduleCalendar.date(schedule.getEndDate()), schedule.getClassPattern(), schedule.getPeriodName(), List.of()).size());
        assertEquals(1, service.insertEduCourseSchedule(schedule));
        draft.classroomId=null; assertThrows(ServiceException.class, () -> draft.toSchedule("数学",slot));
        draft.classroomId=1L; assertThrows(ServiceException.class, () -> draft.toSchedule("数学",null));
    }
    @Test void teacherCannotCreateButAdminCanCreateClass() {
        principal(21,"teacher");
        EduCourseSchedule input = course(); input.setClassMode("1");
        assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(input));
        input.setClassMode(null);
        assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(input));
        principal(21, "admin", "teacher"); input.setClassMode("1");
        assertEquals(1, service.insertEduCourseSchedule(input));
    }
    @Test void ninetyMinuteSlotsAreAcceptedForClassesOnly() throws Exception {
        var input=course();input.setClassMode("1");input.setTimeSlot("8:30-10:00");input.setStartTime(LocalTime.of(8,30));
        assertEquals(1,service.insertEduCourseSchedule(input));
        input=course();input.setTimeSlot("8:30-10:00");input.setStartTime(LocalTime.of(8,30));
        final var single=input;
        assertThrows(ServiceException.class,()->service.insertEduCourseSchedule(single));
        var availability=new ScheduleAvailabilityService();inject(availability,"db",db);
        assertTrue(availability.slots().stream().noneMatch(slot->slot.value().equals("8:30-10:00")));
        assertEquals(2,availability.slots().size());
    }
    @Test void newCourseBindsIdAndProtectsCounters() {
        EduCourseSchedule input = course(); input.setTeacherName("forged"); input.setCreateBy("forged"); input.setEnrolledCount(99L);
        assertEquals(1, service.insertEduCourseSchedule(input));
        // main已统一姓名来源：user_name为真名，nick_name只作后备，不信任客户端伪造姓名。
        assertEquals(21L, captured.getTeacherId()); assertEquals("teacher21", captured.getTeacherName());
        assertEquals("teacher21", captured.getCreateBy()); assertEquals(0L, captured.getEnrolledCount()); assertEquals("0", captured.getDelFlag());
        assertEquals(List.of("room:1", "teacher:21"), db.locks);
    }
    @Test void timeDateAndOneToOneValidation() {
        EduCourseSchedule bad = course(); bad.setEndTime(LocalTime.of(7,0));
        assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(bad));
        EduCourseSchedule duration = course(); duration.setClassMode("2"); duration.setEndTime(LocalTime.of(9,59)); assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(duration));
        EduCourseSchedule half = course(); half.setEndDate(null);
        assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(half));
        EduCourseSchedule unknown = course(); unknown.setPeriodName("一期");
        assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(unknown));
        EduCourseSchedule draft = course(); draft.setStartDate(null); draft.setEndDate(null); draft.setClassPattern(null);
        assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(draft));
    }
    @Test void updateDoesNotOverwriteSeatsOrIdentity() {
        EduCourseSchedule input = new EduCourseSchedule(); input.setScheduleId(10L); input.setRemark("updated"); input.setEnrolledCount(42L); input.setDelFlag("2"); input.setCreateBy("forged");
        assertEquals(1, service.updateEduCourseSchedule(input));
        assertNull(captured.getEnrolledCount()); assertNull(captured.getDelFlag()); assertNull(captured.getCreateBy()); assertNull(captured.getScheduleCode());
        EduCourseSchedule other = new EduCourseSchedule(); other.setScheduleId(10L); other.setTeacherId(22L);
        assertEquals(1, service.updateEduCourseSchedule(other));
    }
    @Test void attendanceHistoryAllowsStoppingButBlocksTimeRewrites() {
        db.attendance = 1;
        EduCourseSchedule changed = new EduCourseSchedule(); changed.setScheduleId(10L); changed.setEndTime(LocalTime.of(11,0));
        assertThrows(ServiceException.class, () -> service.updateEduCourseSchedule(changed));
        EduCourseSchedule stop = new EduCourseSchedule(); stop.setScheduleId(10L); stop.setStatus("1");
        assertEquals(1, service.updateEduCourseSchedule(stop));
    }
    @Test void withdrawalRetainsCanceledEnrollmentHistoryButRejectsActiveBookings() {
        db.canceledEnrollment = true;
        EduCourseSchedule stop = new EduCourseSchedule(); stop.setScheduleId(10L); stop.setStatus("1");
        assertEquals(1, service.updateEduCourseSchedule(stop));
        assertEquals("1", captured.getStatus()); assertNull(deleted);
        assertNull(captured.getStartDate()); assertNull(captured.getEndDate());
        assertNull(captured.getStartTime()); assertNull(captured.getEndTime()); assertNull(captured.getEnrolledCount());
        assertEquals(List.of("room:1", "teacher:21"), db.locks);
        captured = null; db.activeEnrollment = true;
        assertThrows(ServiceException.class, () -> service.updateEduCourseSchedule(stop));
        assertNull(captured); assertNull(deleted);
    }
    @Test void activeEnrollmentBlocksAdminUpdateEvenWithForgedEmptyCounter() {
        principal(1, "admin"); db.activeEnrollments = 1; current.setEnrolledCount(0L);
        EduCourseSchedule input = new EduCourseSchedule(); input.setScheduleId(10L); input.setRemark("changed"); input.setEnrolledCount(0L);
        ServiceException error = assertThrows(ServiceException.class, () -> service.updateEduCourseSchedule(input));
        assertTrue(error.getMessage().contains("报名")); assertNull(captured);
    }
    @Test void confirmedEditAllowsEnrolledCourseWithAttendanceForPlanningStaff() {
        for (String role : List.of("education", "admin", "business_admin")) {
            principal(23,role);
            com.ruoyi.common.utils.SecurityUtils.getLoginUser().getUser().getRoles().forEach(r -> { r.setStatus("0"); r.setDelFlag("0"); });
            current.setClassMode("1"); db.activeEnrollments=1; db.attendance=1; captured=null;
            var changed=new EduCourseSchedule();changed.setScheduleId(10L);
            changed.setCourseClassName("确认修改");changed.setEndTime(LocalTime.of(11,0));
            assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(changed));
            assertNull(captured);
            assertEquals(1,service.updateEduCourseSchedule(changed,true));
            assertEquals("确认修改",captured.getCourseClassName());
            assertEquals(LocalTime.of(11,0),captured.getEndTime());
            assertNull(captured.getEnrolledCount());assertNull(deleted);
        }
    }
    @Test void confirmedDeletionRetainsEnrolledCourseAndHistoricalReferences() {
        principal(23,"education");db.activeEnrollments=1;db.references=1;db.attendance=1;
        assertEquals(1,service.removeConfirmedSchedule(10L));
        assertEquals(10L,captured.getScheduleId());assertEquals("1",captured.getDelFlag());
        assertEquals("1",captured.getStatus());assertEquals("1",captured.getRecruitStatus());
        assertNull(deleted);assertNull(captured.getEnrolledCount());
    }
    @Test void retiredTeacherCourseCanBeStoppedButCannotBeReactivatedOrNewlyAssigned() {
        principal(23,"education");db.teacherEnabled=false;db.activeEnrollments=1;
        current.setClassMode("1");current.setTeacherName("离职教师");
        var stop=new EduCourseSchedule();stop.setScheduleId(10L);stop.setStatus("1");
        assertEquals(1,service.updateEduCourseSchedule(stop,true));
        assertEquals("离职教师",captured.getTeacherName());assertEquals(current.getTeacherId(),captured.getTeacherId());
        current.setStatus("1");captured=null;stop.setStatus("0");
        assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(stop,true));assertNull(captured);
        var fresh=course();fresh.setStatus("1");assertThrows(ServiceException.class,()->service.insertEduCourseSchedule(fresh));
        stop.setStatus("1");stop.setTeacherId(22L);assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(stop,true));
    }
    @Test void confirmedRemovalDoesNotRequireAnEnabledTeacherAndChecksWholeBatchBeforeWriting() {
        principal(23,"education");db.teacherEnabled=false;db.activeEnrollments=1;db.attendance=1;db.references=1;
        db.makeupScheduleId=20L;
        assertThrows(ServiceException.class,()->service.removeConfirmedSchedules(new Long[]{10L,20L}));assertNull(captured);
        db.makeupScheduleId=null;
        assertEquals(2,service.removeConfirmedSchedules(new Long[]{20L,10L,10L}));
        assertEquals("1",captured.getDelFlag());assertEquals("1",captured.getStatus());assertEquals("1",captured.getRecruitStatus());assertNull(deleted);
    }
    @Test void webDeletionExplicitConfirmationUsesArchivalPathWithoutWeakeningLegacyDelete() throws Exception {
        principal(23,"education");db.teacherEnabled=false;db.activeEnrollments=1;
        var web=new com.ruoyi.system.controller.EduCourseScheduleController();inject(web,"eduCourseScheduleService",service);
        assertThrows(ServiceException.class,()->web.remove(new Long[]{10L},false));
        assertEquals(200,web.remove(new Long[]{10L},true).get("code"));assertNull(deleted);
        var grid=new com.ruoyi.system.controller.EduTimetableController();inject(grid,"scheduleService",service);
        assertThrows(ServiceException.class,()->grid.remove(new Long[]{10L},false));
        assertEquals(200,grid.remove(new Long[]{10L},true).get("code"));assertNull(deleted);
    }
    @Test void teacherCannotUseConfirmedOperations() {
        principal(21,"teacher");
        var input=new EduCourseSchedule();input.setScheduleId(10L);
        assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(input,true));
        assertThrows(ServiceException.class,()->service.removeConfirmedSchedule(10L));
        assertNull(captured);assertNull(deleted);
    }
    @Test void activeEnrollmentBlocksAdminDeletionBeforeOtherHistoryChecks() {
        principal(1, "admin"); db.activeEnrollments = 1;
        ServiceException error = assertThrows(ServiceException.class, () -> service.deleteEduCourseScheduleByScheduleIds(new Long[]{10L}));
        assertTrue(error.getMessage().contains("报名")); assertNull(deleted);
    }
    @Test void enrollmentArrivingBeforeScheduleLockAlsoBlocksUpdate() {
        principal(1, "admin"); db.enrollmentArrivesOnLock = true;
        EduCourseSchedule input = new EduCourseSchedule(); input.setScheduleId(10L); input.setStatus("1");
        assertThrows(ServiceException.class, () -> service.updateEduCourseSchedule(input)); assertNull(captured);
    }
    @Test void deletionChecksAllReferencesAndDeduplicatesIds() {
        db.references = 1;
        assertThrows(ServiceException.class, () -> service.deleteEduCourseScheduleByScheduleIds(new Long[]{10L})); assertNull(deleted);
        db.references = 0;
        assertEquals(1, service.deleteEduCourseScheduleByScheduleIds(new Long[]{10L,10L})); assertArrayEquals(new Long[]{10L}, deleted);
    }
    @Test void conflictAndBoundaryChecksUseActualDates() {
        db.conflicts = List.of(Map.of("scheduleId","30","startTime","09:00:00","endTime","10:15:00","startDate","2026-12-01","endDate","2026-12-31","classPattern","WEEKLY","periodName","周六","courseClassName","other"));
        assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(course()));
        EduCourseSchedule adjacent = course(); adjacent.setStartTime(LocalTime.of(10,15)); adjacent.setEndTime(LocalTime.of(12,15)); adjacent.setTimeSlot("10:15-12:15");
        assertEquals(1, service.insertEduCourseSchedule(adjacent));
    }
    @Test void calendarRespectsMovesCancellationsAndMissingRules() {
        var dates = ScheduleCalendar.dates(LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-31"), "WEEKLY", "周六", List.of(Map.of("originalDate","2026-10-10","adjustedDate","2026-10-11"), new HashMap<>(Map.of("originalDate","2026-10-17"))));
        assertTrue(dates.contains(LocalDate.parse("2026-10-11"))); assertFalse(dates.contains(LocalDate.parse("2026-10-10"))); assertFalse(dates.contains(LocalDate.parse("2026-10-17")));
        assertTrue(ScheduleCalendar.dates(null, LocalDate.now(), "WEEKLY", "周六", List.of()).isEmpty());
        assertTrue(ScheduleCalendar.dates(LocalDate.parse("2026-10-01"),LocalDate.parse("2026-10-31"),"WEEKLY","一期",List.of()).isEmpty());
    }
    @Test void mapperInsertValuesMatchAndTimeUsesLocalTime() throws Exception {
        Configuration cfg = new Configuration(); cfg.getTypeAliasRegistry().registerAlias("EduCourseSchedule", EduCourseSchedule.class);
        String path = "mapper/system/EduCourseScheduleMapper.xml";
        try(var in = EduCourseScheduleMapper.class.getClassLoader().getResourceAsStream(path)) { new XMLMapperBuilder(in,cfg,path,cfg.getSqlFragments()).parse(); }
        EduCourseSchedule input = course(); input.setClassMode("2");
        var sql = cfg.getMappedStatement("com.ruoyi.system.mapper.EduCourseScheduleMapper.insertEduCourseSchedule").getBoundSql(input);
        String statement = sql.getSql().replaceAll("\\s+", " ");
        int columns = statement.substring(statement.indexOf('(')+1, statement.indexOf(')')).split(",").length;
        assertEquals(columns, sql.getParameterMappings().size());
        assertTrue(statement.contains("class_mode")); assertTrue(statement.contains("teacher_id"));
        assertTrue(sql.getParameterMappings().stream().anyMatch(p -> p.getProperty().equals("classMode")));
        assertTrue(sql.getParameterMappings().stream().filter(p -> p.getProperty().equals("startTime")).allMatch(p -> p.getTypeHandler() instanceof org.apache.ibatis.type.LocalTimeTypeHandler));
        input.setScheduleId(10L); input.setEnrolledCount(null);
        assertFalse(cfg.getMappedStatement("com.ruoyi.system.mapper.EduCourseScheduleMapper.updateEduCourseSchedule").getBoundSql(input).getSql().contains("enrolled_count"));
    }
    @Test void teacherCannotPublishEvenOwnOneToOneCourse() {
        principal(21,"teacher");
        assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(course()));
        var change=new EduCourseSchedule();change.setScheduleId(10L);change.setStatus("0");
        assertThrows(ServiceException.class, () -> service.updateEduCourseSchedule(change));
        assertNull(captured);
    }
    @Test void educationCanPlanAtCampusWithoutAssigningAClassroom() {
        principal(23,"education","teacher");
        var s=course();s.setClassMode("1");s.setClassroomId(null);s.setCampusName("万达");
        assertEquals(1,service.insertEduCourseSchedule(s));
        assertNull(captured.getClassroomId());assertEquals("万达",captured.getCampusName());
        assertEquals(List.of("teacher:21"),db.locks);
    }
    private EduCourseSchedule customCourse() {
        var s=course(); s.setClassMode("1");s.setApplyScheduleRule(true);s.setScheduleRuleId(7L);s.setScheduleRuleVersion(1L);return s;
    }
    private com.ruoyi.system.controller.MiniAppStaffScheduleController miniapp() throws Exception {
        var controller=new com.ruoyi.system.controller.MiniAppStaffScheduleController();
        inject(controller,"schedules",service);
        return controller;
    }
    @Test void miniappCanApplyWebRuleWithoutAssigningClassroomOrChangingBillingCount() throws Exception {
        principal(23,"education");
        var input=customCourse();input.setClassroomId(null);input.setRequestedLessonCount(12);
        assertEquals(30L,miniapp().create(input).get("data"));
        assertEquals("CUSTOM_DATES",captured.getClassPattern());assertNull(captured.getClassroomId());
        assertEquals(List.of("2026-12-26","2027-01-02"),captured.getCustomDates());
        assertEquals(12,captured.getRequestedLessonCount());
    }
    @Test void miniappCanReplaceButCannotRevertClassToRecurrence() throws Exception {
        current.setClassMode("1");
        var input=new EduCourseSchedule();input.setScheduleId(10L);input.setApplyScheduleRule(true);input.setScheduleRuleId(7L);input.setScheduleRuleVersion(1L);
        assertEquals(200,miniapp().edit(input,true).get("code"));
        assertEquals("CUSTOM_DATES",captured.getClassPattern());
        assertEquals("2027-01-02",ScheduleCalendar.date(captured.getEndDate()).toString());
        current.setClassPattern("CUSTOM_DATES");current.setCustomDatesJson("[\"2026-12-26\"]");
        var clear=new EduCourseSchedule();clear.setScheduleId(10L);clear.setClearScheduleRule(true);clear.setClassPattern("WEEKLY");
        assertThrows(ServiceException.class,()->miniapp().edit(clear,true));
    }
    @Test void miniappRuleWritesRejectStaleDisabledEmptyOrConflictingRules() throws Exception {
        var controller=miniapp();var input=customCourse();input.setClassroomId(null);input.setRequestedLessonCount(3);
        input.setScheduleRuleVersion(2L);assertThrows(ServiceException.class,()->controller.create(input));
        input.setScheduleRuleVersion(1L);db.ruleEnabled=false;assertThrows(ServiceException.class,()->controller.create(input));
        db.ruleEnabled=true;db.ruleDates=List.of();assertThrows(ServiceException.class,()->controller.create(input));
        db.ruleDates=List.of("2026-12-26");
        db.conflicts=List.of(Map.of("scheduleId","40","startTime","09:00:00","endTime","10:00:00","startDate","2026-12-26","endDate","2026-12-26","classPattern","DAILY","periodName","一期"));
        assertThrows(ServiceException.class,()->controller.create(input));assertNull(captured);
    }
    @Test void miniappOrdinaryEditKeepsSnapshotButExplicitReplacementHonorsHistory() throws Exception {
        current.setClassMode("1");current.setClassPattern("CUSTOM_DATES");current.setCustomDatesJson("[\"2026-12-26\"]");
        var controller=miniapp();var patch=new EduCourseSchedule();patch.setScheduleId(10L);patch.setCourseClassName("只改课程名");patch.setClassPattern("WEEKLY");patch.setStartDate(java.sql.Date.valueOf("2099-01-01"));
        assertEquals(200,controller.edit(patch,true).get("code"));
        assertEquals("CUSTOM_DATES",captured.getClassPattern());assertEquals("2026-12-26",ScheduleCalendar.date(captured.getStartDate()).toString());
        assertEquals("[\"2026-12-26\"]",current.getCustomDatesJson());
        patch.setApplyScheduleRule(true);patch.setScheduleRuleId(7L);patch.setScheduleRuleVersion(1L);captured=null;
        db.attendance=1;assertThrows(ServiceException.class,()->controller.edit(patch,true));assertNull(captured);
        db.attendance=0;db.materializedLesson=true;assertThrows(ServiceException.class,()->controller.edit(patch,true));assertNull(captured);
    }
    @Test void rolloutGateRejectsCustomWritesUntilClientsAreUpgraded() throws Exception {
        inject(service, "customRulesEnabled", false);
        var error = assertThrows(ServiceException.class, () -> service.insertEduCourseSchedule(customCourse()));
        assertTrue(error.getMessage().contains("尚未开放"));
        assertNull(captured);
    }
    @Test void customRuleBuildsImmutableSnapshotAndKeepsBillingCount() {
        var input=customCourse();input.setRequestedLessonCount(10);
        assertEquals(1,service.insertEduCourseSchedule(input));
        assertEquals("CUSTOM_DATES",captured.getClassPattern());
        assertEquals("2026-12-26",ScheduleCalendar.date(captured.getStartDate()).toString());
        assertEquals("2027-01-02",ScheduleCalendar.date(captured.getEndDate()).toString());
        assertEquals(2,captured.getCustomDates().size());assertEquals(10,captured.getRequestedLessonCount());
        String snapshot=captured.getCustomDatesJson();db.ruleDates=List.of("2027-02-01");
        assertEquals(snapshot,captured.getCustomDatesJson());
    }
    @Test void staleDisabledAndEmptyRulesCannotBeApplied() {
        var input=customCourse();input.setScheduleRuleVersion(2L);
        assertThrows(ServiceException.class,()->service.insertEduCourseSchedule(input));
        input.setScheduleRuleVersion(1L);db.ruleEnabled=false;
        assertThrows(ServiceException.class,()->service.insertEduCourseSchedule(input));
        db.ruleEnabled=true;db.ruleDates=List.of();
        assertThrows(ServiceException.class,()->service.insertEduCourseSchedule(input));
    }
    @Test void customDatesConflictWithLegacyAndNotWithUnselectedDates() {
        db.conflicts=List.of(Map.of("scheduleId","30","startTime","09:00:00","endTime","10:00:00","startDate","2026-12-27","endDate","2026-12-27","classPattern","DAILY","periodName","一期"));
        assertEquals(1,service.insertEduCourseSchedule(customCourse()));
        db.ruleDates=List.of("2026-12-27");
        assertThrows(ServiceException.class,()->service.insertEduCourseSchedule(customCourse()));
    }
    @Test void customDatesSurviveOrdinaryEditsAndRejectOldClientOverwrite() {
        current.setClassMode("1");current.setClassPattern("CUSTOM_DATES");current.setCustomDatesJson("[\"2026-12-26\"]");
        var patch=new EduCourseSchedule();patch.setScheduleId(10L);patch.setCourseClassName("新课程名称");
        assertEquals(1,service.updateEduCourseSchedule(patch,true));assertEquals("[\"2026-12-26\"]",current.getCustomDatesJson());
        patch.setClassPattern("WEEKLY");assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(patch,true));
        patch.setApplyScheduleRule(true);patch.setScheduleRuleId(7L);patch.setScheduleRuleVersion(1L);db.attendance=1;
        assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(patch,true));
    }
    @Test void replacingSnapshotCannotInvalidateMaterializedLectureNumbers() {
        current.setClassMode("1");current.setClassPattern("CUSTOM_DATES");current.setCustomDatesJson("[\"2026-12-26\"]");
        db.materializedLesson=true;
        var patch=new EduCourseSchedule();patch.setScheduleId(10L);patch.setApplyScheduleRule(true);patch.setScheduleRuleId(7L);patch.setScheduleRuleVersion(1L);
        var error=assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(patch,true));
        assertTrue(error.getMessage().contains("讲次"));assertNull(captured);
        patch.setApplyScheduleRule(false);patch.setClearScheduleRule(true);patch.setClassPattern("WEEKLY");
        assertThrows(ServiceException.class,()->service.updateEduCourseSchedule(patch,true));assertNull(captured);
    }
    static EduCourseSchedule course() {
        var s = new EduCourseSchedule(); s.setUnitPrice(new java.math.BigDecimal("100.00")); s.setTeacherId(21L); s.setClassroomId(1L); s.setCampusName("万达"); s.setScheduleCode("TEST"); s.setCourseYear(2026L);
        s.setTermName("秋季"); s.setPeriodName("周六"); s.setTimeSlot("8:00-10:00"); s.setGradeName("一年级"); s.setSubjectName("数学"); s.setCourseClassName("班次");
        s.setClassMode("2"); s.setStatus("0"); s.setRecruitStatus("0"); s.setDelFlag("0");
        s.setStartTime(LocalTime.of(8,0)); s.setEndTime(LocalTime.of(10,0));
        s.setStartDate(java.sql.Date.valueOf("2026-12-26")); s.setEndDate(java.sql.Date.valueOf("2026-12-26")); s.setClassPattern("WEEKLY");
        return s;
    }
    static void principal(long id, String... keys) {
        var user = new SysUser(); user.setUserId(id); user.setUserName("teacher"+id); user.setNickName("Teacher A");
        user.setRoles(Arrays.stream(keys).map(key -> { var r = new SysRole(); r.setRoleKey(key); return r; }).toList());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new LoginUser(id,null,user,Set.of()),null,List.of()));
    }
    static void inject(Object target, String field, Object value) throws Exception { var f = target.getClass().getDeclaredField(field); f.setAccessible(true); f.set(target,value); }
    @SuppressWarnings("unchecked") static <T> T proxy(Class<T> type, InvocationHandler handler) { return (T) Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},handler); }
    static class FakeDb extends ShopRepository {
        boolean materializedLesson; boolean ruleEnabled=true; boolean teacherEnabled=true; Long makeupScheduleId; List<String> ruleDates=List.of("2026-12-26","2027-01-02");
        long attendance, references, activeEnrollments; boolean makeupSession, canceledEnrollment, activeEnrollment, enrollmentArrivesOnLock;
        List<Map<String,Object>> conflicts = List.of(); List<String> locks = new ArrayList<>();
        FakeDb() { super(new DriverManagerDataSource()); }
        @Override public List<Map<String,Object>> rows(String sql,Object... args) {
            if (sql.contains("FROM edu_attendance_lesson l WHERE schedule_id=")) return materializedLesson ? List.of(Map.of("lessonId",1,"originalDate","2026-12-25","classDate","2026-12-25","locked",1)) : List.of();
            if (sql.contains("FROM edu_class_leave_request")) return List.of();
            if (sql.contains("FROM edu_attendance_makeup_session")) return makeupSession || Objects.equals(makeupScheduleId,args[0]) ? List.of(Map.of("scheduleId",10)) : List.of();
            if (sql.contains("SELECT lesson_id FROM edu_attendance_lesson")) return materializedLesson && !sql.contains("locked=1") ? List.of(Map.of("lessonId",1)) : List.of();
            if (sql.contains("FROM edu_schedule_rule WHERE")) return ruleEnabled?List.of(Map.of("ruleId","7","ruleName","测试规则","version",1L)):List.of();
            if (sql.contains("FROM edu_schedule_rule_date")) return ruleDates.stream().map(d->Map.<String,Object>of("classDate",d)).toList();
            if (sql.contains("SELECT DISTINCT campus_name")) return "万达".equals(args[0]) ? List.of(Map.of("campusName","万达")) : List.of();
            if (sql.contains("SELECT u.nick_name")) return teacherEnabled?List.of(Map.of("nickName","Teacher A","userName","teacher21")):List.of();
            if (sql.contains("information_schema")) return List.of(Map.of("tableName","edu_homework"));
            if (sql.contains("FROM edu_course_schedule") && sql.contains("start_time")) return conflicts;
            if (sql.contains("FROM edu_schedule_adjustment")) return List.of();
            if (sql.contains("FROM sys_dict_data")) return List.of(Map.of("dictValue","8:00-10:00"),Map.of("dictValue","10:15-12:15"),Map.of("dictValue","8:30-10:00"));
            if (sql.contains("SELECT enrollment_id")) {
                if (sql.contains("enrollment_status IN") || sql.contains("COALESCE(enrollment_status")) return activeEnrollment || activeEnrollments>0 ? List.of(Map.of("enrollmentId", 1)) : List.of();
                if (sql.contains("class_date IS NOT NULL")) return canceledEnrollment || activeEnrollment ? List.of(Map.of("enrollmentId", 1)) : List.of();
                return List.of();
            }
            if (sql.contains("SELECT sign_in_id")) return attendance > 0 ? List.of(Map.of("signInId",1)) : List.of();
            if (sql.contains("SELECT attendance_id")) return List.of();
            if (sql.contains("`edu_homework`")) return references > 0 ? List.of(Map.of("scheduleId",10)) : List.of();
            throw new AssertionError(sql);
        }
        @Override public Map<String,Object> one(String sql,Object... args) {
            if(sql.contains("FROM edu_classroom")) { if(sql.contains("FOR UPDATE")) locks.add("room:"+args[0]); return Map.of("status","0","campusName","万达"); }
            if(sql.contains("FOR UPDATE")) { locks.add("teacher:"+args[0]); return Map.of("userId",args[0]); }
            throw new AssertionError(sql);
        }
        @Override public long insert(String table,Map<String,Object> values){assertEquals("edu_schedule_rule",table);return 8;}
        @Override public JdbcTemplate jdbc() { return new JdbcTemplate() {
            @Override public <T> int[][] batchUpdate(String sql,Collection<T> rows,int batchSize,org.springframework.jdbc.core.ParameterizedPreparedStatementSetter<T> setter) {return new int[0][];}
            @Override public int update(String sql,Object... args) { return 1; }
            @Override @SuppressWarnings("unchecked") public <T> T queryForObject(String sql,Class<T> type,Object... args) {
                long value = sql.startsWith("SELECT (SELECT COUNT") ? attendance : sql.contains("`edu_homework`") ? references : 0;
                return (T) Long.valueOf(value);
            }
        }; }
    }
    /** 离线执行与 JUnit 相同的场景，不需要启动业务数据库。 */
    public static void main(String[] args) throws Exception {
        int count = 0;
        for(Method method : ScheduleCrudTest.class.getDeclaredMethods()) if(method.isAnnotationPresent(Test.class)) {
            var test = new ScheduleCrudTest(); test.setup();
            try { method.invoke(test); count++; }
            catch(InvocationTargetException e) { throw new AssertionError(method.getName(),e.getCause()); }
            finally { test.cleanup(); }
        }
        System.out.println("PASS: " + count + " schedule CRUD/calendar/MyBatis scenarios (no business DB writes)");
    }
}
