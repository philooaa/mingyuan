package com.ruoyi.system.service;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import com.ruoyi.system.domain.EduEnrollment;
import com.ruoyi.system.mapper.EduEnrollmentMapper;

class TeacherStudentFiltersTest {
    Configuration configuration() throws Exception {
        var c=new Configuration();c.getTypeAliasRegistry().registerAliases("com.ruoyi.system.domain");
        String path="mapper/system/EduEnrollmentMapper.xml";
        try(var in=EduEnrollmentMapper.class.getClassLoader().getResourceAsStream(path)) {new XMLMapperBuilder(in,c,path,c.getSqlFragments()).parse();}
        return c;
    }
    @Test void offlineListIsScopedToTeacherAndExcludesPaidDuplicates() throws Exception {
        var c=configuration();
        String path="mapper/system/MiniAppAdminEnrollmentMapper.xml";
        try(var in=EduEnrollmentMapper.class.getClassLoader().getResourceAsStream(path)){
            new XMLMapperBuilder(in,c,path,c.getSqlFragments()).parse();
        }
        var bound=c.getMappedStatement("com.ruoyi.system.mapper.MiniAppAdminEnrollmentMapper.selectTeacherOfflineStudents")
            .getBoundSql(Map.of("teacherId",10L,"scheduleId",5L,"gradeName","初一","campusName","万达",
                "termName","秋季","courseStatus","0","keyword","管","courseYear",2026));
        String sql=bound.getSql();
        assertTrue(sql.contains("s.teacher_id=?") && sql.contains("s.schedule_id=?") && sql.contains("m.source in ('OFFLINE','LINKED_OFFLINE')"));
        assertTrue(sql.contains("m.enrollment_id is null") && sql.contains("bill.pay_status") && sql.contains("s.grade_name=?"));
    }
    @Test void combinedSearchFiltersStayInsideTheTeachersCourses() throws Exception {
        var q=new EduEnrollment();q.getParams().put("teacherUserId",466L);
        q.getParams().put("adminYear",2027);q.getParams().put("adminTerm","寒假");q.getParams().put("adminGrade","初一");
        q.getParams().put("adminCampus","万达");q.getParams().put("adminCourseStatus","0");q.getParams().put("adminKeyword","学员");
        var bound=configuration().getMappedStatement("com.ruoyi.system.mapper.EduEnrollmentMapper.selectEduEnrollmentList").getBoundSql(q);
        String sql=bound.getSql().replaceAll("\\s+"," ");
        assertTrue(sql.contains("s.teacher_id = ?"));assertTrue(sql.contains("s.grade_name = ?"));assertTrue(sql.contains("s.course_year = ?"));
        assertTrue(sql.contains("s.term_name = ?"));assertTrue(sql.contains("s.status = ?"));assertTrue(sql.contains("edu_classroom"));
        var params=bound.getParameterMappings().stream().map(p->p.getProperty()).toList();
        assertTrue(params.contains("params.adminCampus"));assertTrue(params.contains("params.adminCourseStatus"));
    }
    @Test void openingAnOldCourseDoesNotImplicitlyHideItsStudents() throws Exception {
        var q=new EduEnrollment();q.setScheduleId(123L);q.getParams().put("teacherUserId",466L);
        String sql=configuration().getMappedStatement("com.ruoyi.system.mapper.EduEnrollmentMapper.selectEduEnrollmentList").getBoundSql(q).getSql().replaceAll("\\s+"," ");
        assertTrue(sql.contains("s.teacher_id = ?"));assertFalse(sql.contains("s.status = ?"));
    }
    @Test void excludesCancelledCourseItemsFromTeacherListsOnly() throws Exception {
        var select = configuration().getMappedStatement("com.ruoyi.system.mapper.EduEnrollmentMapper.selectEduEnrollmentList");
        var q = new EduEnrollment();
        q.getParams().put("teacherUserId",466L);
        String cancelledItem = "coalesce(e.enrollment_status, '') not in ('2', '已取消')";
        String cancelledOrder = "coalesce(bill.enrollment_status, '') not in ('2', '已取消')";
        String listSql = select.getBoundSql(q).getSql();
        assertTrue(listSql.contains(cancelledItem));
        assertTrue(listSql.contains(cancelledOrder));
        q.getParams().put("teacherEnrollmentId",123L);
        assertFalse(select.getBoundSql(q).getSql().contains(cancelledItem));
        q.getParams().clear();
        assertFalse(select.getBoundSql(q).getSql().contains(cancelledOrder));
    }
}
