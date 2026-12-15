package com.ruoyi.system.service;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class LessonOrderTest {
    private static Map<String,Object> lesson(int raw, String day) {
        var row=new HashMap<String,Object>();
        row.put("lessonId",100+raw);
        row.put("lessonNo",raw);
        row.put("classDate",day);
        row.put("cancelled",day==null?1:0);
        return row;
    }
    @Test void stoppedFifthAndRescheduledSixthUseActualDatesAndPreserveIds() {
        var rows=new ArrayList<>(List.of(lesson(2,"2026-12-16"),lesson(1,"2026-12-09"),
            lesson(3,"2026-12-23"),lesson(4,"2026-12-30"),lesson(5,null),
            lesson(6,"2027-01-02"),lesson(7,"2027-01-06")));
        LessonOrder.number(rows);
        assertEquals(106,rows.get(4).get("lessonId"));
        assertEquals(5,rows.get(4).get("displayLessonNo"));
        assertNull(rows.get(6).get("displayLessonNo"));
        rows.get(4).put("classDate","2027-01-09");
        LessonOrder.number(rows);
        assertEquals(107,rows.get(4).get("lessonId"));
        assertEquals(5,rows.get(4).get("displayLessonNo"));
        assertEquals(6,rows.get(4).get("membershipNo"));
        assertEquals(6,rows.get(5).get("displayLessonNo"));
        var membership=new HashMap<String,Object>(Map.of("startLesson",6,"endLesson",7));
        LessonOrder.projectRange(membership,rows);
        assertEquals(5,membership.get("displayStartLesson"));
        assertEquals(6,membership.get("displayEndLesson"));
    }
}
