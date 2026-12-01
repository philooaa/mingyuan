package com.ruoyi.system.service;
import java.nio.file.*;
import java.sql.*;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
class CourseLessonHoursMysqlTest {
 @Test void migrationBackfillsOnlyValidClassCoursesAndKeepsManualHoursAndSavedMoney() throws Exception {
  Assumptions.assumeTrue(Boolean.getBoolean("course.hours.mysql"));
  String schema="codex_course_hours_test_"+UUID.randomUUID().toString().replace("-","");
  String password=System.getenv().getOrDefault("MYSQL_PWD","");
  try(var admin=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/?serverTimezone=Asia/Shanghai","root",password)){
   admin.createStatement().execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");
   try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai","root",password);var st=c.createStatement()){
    st.execute("CREATE TABLE edu_course_schedule(schedule_id BIGINT PRIMARY KEY,class_mode CHAR(1),start_time TIME,end_time TIME,del_flag CHAR(1) DEFAULT '0')");
    st.execute("INSERT INTO edu_course_schedule VALUES(1,'1','08:30','10:00','0'),(2,'1','10:15','12:15','0'),(3,'1',NULL,NULL,'0'),(4,'2','08:00','10:00','0'),(5,'1','10:00','08:00','0')");
    st.execute("CREATE TABLE edu_teacher_salary_record(record_id BIGINT PRIMARY KEY,total_hours DECIMAL(8,1),total_amount DECIMAL(10,2))");st.execute("INSERT INTO edu_teacher_salary_record VALUES(1,1.5,1234.56)");
    Path root=Path.of("").toAbsolutePath();while(root!=null&&!Files.exists(root.resolve("database/migrations/20261130_course_lesson_hours.sql")))root=root.getParent();assertNotNull(root);
    String migration=Files.readString(root.resolve("database/migrations/20261130_course_lesson_hours.sql")).replaceAll("(?m)^\\s*--.*$","");
    for(String sql:migration.split(";"))if(!sql.isBlank())st.execute(sql);
    try(var rs=st.executeQuery("SELECT schedule_id,lesson_hours,lesson_hours_manual FROM edu_course_schedule ORDER BY schedule_id")){
     assertTrue(rs.next());assertEquals(new BigDecimal("1.50"),rs.getBigDecimal(2));assertEquals(0,rs.getInt(3));assertTrue(rs.next());assertEquals(new BigDecimal("2.00"),rs.getBigDecimal(2));
     for(int i=0;i<3;i++){assertTrue(rs.next());assertNull(rs.getBigDecimal(2));}
    }
    st.execute("UPDATE edu_course_schedule SET lesson_hours=1.75,lesson_hours_manual=1 WHERE schedule_id=1");
    for(String sql:migration.split(";"))if(!sql.isBlank())st.execute(sql);
    try(var rs=st.executeQuery("SELECT lesson_hours FROM edu_course_schedule WHERE schedule_id=1")){assertTrue(rs.next());assertEquals(new BigDecimal("1.75"),rs.getBigDecimal(1));}
    String single=Files.readString(root.resolve("database/migrations/20261130_single_lesson_hours.sql")).replaceAll("(?m)^\\s*--.*$","");
    for(String sql:single.split(";"))if(!sql.isBlank())st.execute(sql);
    try(var rs=st.executeQuery("SELECT lesson_hours FROM edu_course_schedule WHERE schedule_id=4")){assertTrue(rs.next());assertEquals(new BigDecimal("2.00"),rs.getBigDecimal(1));}
    st.execute("UPDATE edu_course_schedule SET lesson_hours=1.50,lesson_hours_manual=1 WHERE schedule_id=4");
    for(String sql:single.split(";"))if(!sql.isBlank())st.execute(sql);
    try(var rs=st.executeQuery("SELECT lesson_hours FROM edu_course_schedule WHERE schedule_id=4")){assertTrue(rs.next());assertEquals(new BigDecimal("1.50"),rs.getBigDecimal(1));}
    try(var rs=st.executeQuery("SELECT total_hours,total_amount FROM edu_teacher_salary_record")){assertTrue(rs.next());assertEquals(new BigDecimal("1.50"),rs.getBigDecimal(1));assertEquals(new BigDecimal("1234.56"),rs.getBigDecimal(2));}
   }finally{admin.createStatement().execute("DROP DATABASE "+schema);}
  }
 }
}
