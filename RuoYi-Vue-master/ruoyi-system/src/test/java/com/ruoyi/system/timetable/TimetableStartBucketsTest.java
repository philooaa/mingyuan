package com.ruoyi.system.timetable;

import java.time.LocalTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.ruoyi.system.domain.*;
import static org.junit.jupiter.api.Assertions.*;

class TimetableStartBucketsTest {
    EduCourseSchedule course(Long room,String start,String end,String name) {
        var s=new EduCourseSchedule();s.setClassroomId(room);s.setStartTime(start==null?null:LocalTime.parse(start));
        s.setEndTime(end==null?null:LocalTime.parse(end));s.setCourseClassName(name);s.setGradeName(name);s.setSubjectName("数学");s.setTeacherName("测试教师");
        s.setTimeSlot(start==null?null:start+"-"+end);return s;
    }
    @Test void bucketBoundariesMatchTheScreen() {
        for(var item:Map.ofEntries(Map.entry("08:00","8:00"),Map.entry("08:30:59","8:00"),Map.entry("10:15","10:15"),Map.entry("10:30","10:15"),Map.entry("13:15","13:15"),Map.entry("13:30","13:15"),Map.entry("15:00","15:30"),Map.entry("15:30","15:30"),Map.entry("17:30","17:30"),Map.entry("17:30:59","17:30"),Map.entry("18:30","18:30"),Map.entry("23:59","18:30")).entrySet())
            assertEquals(item.getValue(),TimetableStartBuckets.bucket(course(1L,item.getKey(),"23:59","")));
        for(String start:List.of("07:59","08:31","10:14","10:31","13:14","13:31","14:59","15:31","17:29","17:31","18:29"))
            assertEquals(TimetableStartBuckets.OTHER,TimetableStartBuckets.bucket(course(1L,start,"23:59","")));
    }
    @Test void actualStartOverridesLegacyLabelAndMissingStartsRemainVisible() {
        var s=course(1L,"20:40","22:40","x");s.setTimeSlot("8:00-10:00");assertEquals("18:30",TimetableStartBuckets.bucket(s));
        s.setStartTime(null);s.setTimeSlot("周六 8:30:00-10:00");assertEquals("8:00",TimetableStartBuckets.bucket(s));
        s.setTimeSlot("未识别时段");assertEquals(TimetableStartBuckets.MISSING,TimetableStartBuckets.bucket(s));
    }
    @Test void exportRotatesMatrixAndKeepsAllCoursesAndOriginalTimes() throws Exception {
        var room=new EduClassroom();room.setClassroomId(1L);room.setCampusName("测试校区");room.setClassroomName("教室A");
        var first=course(1L,"08:30","10:00","早课");
        var late=course(1L,"20:40","22:40","晚课");late.setTimeSlot("20:30-22:00");
        var other=course(null,"17:31","19:30","其他课");
        var missing=course(null,null,null,"待补课");
        var orphan=course(99L,"15:00","17:00","其他教室课");
        var newBucket=course(1L,"17:30","18:00","十七点半课");
        try(var wb=new TimetableExportService().buildWorkbook("标题","筛选",List.of(room),List.of(first,late,other,missing,orphan,newBucket))) {
            var sheet=wb.getSheet("课表");var header=sheet.getRow(2);
            assertEquals(List.of("校区","教室","8:00","10:15","13:15","15:30","17:30","18:30","其他时间","未指定时段"),java.util.stream.IntStream.range(0,10).mapToObj(i->header.getCell(i).getStringCellValue()).toList());
            assertTrue(sheet.getRow(3).getCell(2).getStringCellValue().contains("08:30–10:00"));
            assertTrue(sheet.getRow(3).getCell(7).getStringCellValue().contains("20:40–22:40"));
            assertTrue(sheet.getRow(3).getCell(6).getStringCellValue().contains("17:30–18:00"));
            StringBuilder content=new StringBuilder();sheet.forEach(r->r.forEach(c->content.append(c.toString())));
            for(String name:List.of("早课","晚课","其他课","待补课","其他教室课","十七点半课"))assertTrue(content.toString().contains(name),name);
            var detail=wb.getSheet("排课明细");assertEquals(6,detail.getLastRowNum());assertEquals("20:30-22:00",detail.getRow(2).getCell(2).getStringCellValue());
            assertEquals("20:40",detail.getRow(2).getCell(3).getStringCellValue());
            assertEquals("20:30-22:00",late.getTimeSlot());assertEquals(LocalTime.of(20,40),late.getStartTime());
            assertEquals(2,sheet.getPaneInformation().getVerticalSplitPosition());assertEquals(3,sheet.getPaneInformation().getHorizontalSplitPosition());
        }
    }
    @Test void emptyExportStillHasSixFixedColumns() throws Exception {
        try(var wb=new TimetableExportService().buildWorkbook("标题","筛选",List.of(),List.of())) {
            assertEquals(8,wb.getSheet("课表").getRow(2).getLastCellNum());assertEquals(0,wb.getSheet("排课明细").getLastRowNum());
        }
    }
    @Test void matrixSortsRoomsByFloorAndNumberRatherThanInsertionOrMismatchedCode() throws Exception {
        var names=List.of("万达21楼教室1","万达7楼教室10","万达7楼教室8","万达7楼教室2");
        var rooms=new ArrayList<EduClassroom>();
        for(int i=0;i<names.size();i++) {
            var room=new EduClassroom();room.setClassroomId((long)i+1);room.setCampusName("万达");room.setClassroomName(names.get(i));
            room.setSheetCode(i==2?"7-1":null);rooms.add(room);
        }
        try(var wb=new TimetableExportService().buildWorkbook("标题","筛选",rooms,List.of())) {
            var expected=List.of("万达7楼教室2","万达7楼教室8","万达7楼教室10","万达21楼教室1");
            for(int i=0;i<expected.size();i++)assertEquals(expected.get(i),wb.getSheet("课表").getRow(i+3).getCell(1).getStringCellValue().split("\n")[0]);
        }
        assertEquals(names,rooms.stream().map(EduClassroom::getClassroomName).toList());
    }
}
