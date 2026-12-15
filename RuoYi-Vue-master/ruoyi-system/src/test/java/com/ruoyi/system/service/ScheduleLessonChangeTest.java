package com.ruoyi.system.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.EduCourseSchedule;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

class ScheduleLessonChangeTest {
    private final List<String> writes=new ArrayList<>();
    private final ScheduleCrudTest.FakeDb db=new ScheduleCrudTest.FakeDb() {
        @Override public List<Map<String,Object>> rows(String sql,Object...args) {
            if(sql.contains("FROM edu_attendance_lesson l WHERE")) return List.of(
                Map.of("lessonId",100,"originalDate","2026-09-05","classDate","2026-09-05","locked",1),
                Map.of("lessonId",101,"originalDate","2026-09-12","cancelled",1),
                Map.of("lessonId",102,"originalDate","2026-09-19","classDate","2026-09-19"));
            if(sql.contains("FROM edu_class_sign_in")) return List.of(Map.of("classDate","2026-09-05"));
            return super.rows(sql,args);
        }
        @Override public JdbcTemplate jdbc() {return new JdbcTemplate(){
            @Override public int update(String sql,Object...args) {writes.add(Arrays.toString(args));return 1;}
        };}
    };
    private EduCourseSchedule course(String...dates) {
        var s=ScheduleCrudTest.course();s.setScheduleId(10L);s.setClassMode("1");
        var sorted=new TreeSet<LocalDate>();for(String d:dates)sorted.add(LocalDate.parse("2026-09-"+d));
        ScheduleRuleCatalog.snapshot(s,sorted);
        return s;
    }
    private final List<Map<String,Object>> changes=List.of(Map.of("originalDate","2026-09-12"));
    @Test void stopIsSkippedAndOnlySecondVisibleLessonMoves() {
        var next=course("05","21");
        ScheduleLessonChange.reconcile(db,course("05","12","19"),next,changes);
        assertEquals(List.of("2026-09-05","2026-09-21"),ScheduleCalendar.dates(next,changes).stream().map(Object::toString).toList());
        assertTrue(writes.stream().allMatch(s->s.endsWith("102]")));
        assertTrue(writes.contains("[2026-09-21, 2026-09-21, 102]"));
    }
    @Test void cannotMoveRemoveOrRenumberAttendedLesson() {
        for(var target:List.of(course("06","19"),course("04","05","19"),course()))
            assertThrows(ServiceException.class,()->ScheduleLessonChange.reconcile(db,course("05","12","19"),target,changes));
        assertTrue(writes.isEmpty());
    }
    @Test void convertedRuleRetainsMoveAndCancellationWithoutReplay() {
        var next=course("05","20");
        List<Map<String,Object>> moved=List.of(changes.get(0),Map.of("originalDate","2026-09-19","adjustedDate","2026-09-20"));
        ScheduleLessonChange.reconcile(db,course("05","12","19"),next,moved);
        assertEquals(List.of("2026-09-05","2026-09-12","2026-09-19"),next.getCustomDates());
        assertTrue(writes.isEmpty());
    }
    @Test void addingAnEarlierDateCannotShiftASignedLessonWhenNoRosterHasBeenBuilt() {
        var legacy = new ScheduleCrudTest.FakeDb() {
            @Override public List<Map<String,Object>> rows(String sql,Object...args) {
                if(sql.contains("FROM edu_class_sign_in"))return List.of(Map.of("classDate","2026-09-19"));
                return super.rows(sql,args);
            }
        };
        assertThrows(ServiceException.class,()->ScheduleLessonChange.reconcile(legacy,course("05","12","19"),course("05","14","19"),changes));
        ScheduleLessonChange.reconcile(legacy,course("05","12","19"),course("06","19"),changes);
    }
    @Test void explicitEmptySnapshotHasNoOccurrences() {
        assertTrue(ScheduleCalendar.dates(course(),List.of()).isEmpty());
    }
}
