-- 先执行 20261130_course_lesson_hours.sql；补齐现有一对一课程，保留手动课时、时间及历史工资。
UPDATE edu_course_schedule
SET lesson_hours=ROUND(TIME_TO_SEC(TIMEDIFF(end_time,start_time))/3600,2)
WHERE del_flag='0' AND class_mode='2' AND lesson_hours IS NULL
  AND COALESCE(lesson_hours_manual,0)=0 AND start_time IS NOT NULL AND end_time>start_time
  AND ROUND(TIME_TO_SEC(TIMEDIFF(end_time,start_time))/3600,2)>0;
