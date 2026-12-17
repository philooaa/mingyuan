-- test-admin 排课数据迁移，第 1 步。只读生成迁移范围，执行本文件不会改写课程。
-- 第 2 步由同目录的 20261217_schedule_conversion.py 自动备份，调用本版 JAR 转换及校验。
-- 详见 docs/test-admin-schedule-maintenance.md。不要手工 UPDATE class_pattern 或 DELETE 调课。
-- 前置结构缺失时先按操作单备份并补齐 20261123_schedule_rules.sql。
SELECT DATABASE() AS target_database, @@server_uuid AS server_uuid, @@port AS mysql_port;
SELECT '请继续按操作单执行 database/migrations/20261217_schedule_conversion.py，单独运行 SQL 未完成迁移' AS next_step;

-- 与 ScheduleRuleCatalog.migrate 的范围一致。排除删除课程、一对一和独立补课。
SELECT s.schedule_id, s.course_year, s.term_name, s.class_pattern, s.start_date, s.end_date
FROM edu_course_schedule s
WHERE s.del_flag='0' AND COALESCE(s.class_mode,'1')='1'
  AND COALESCE(s.class_pattern,'')<>'CUSTOM_DATES'
  AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.schedule_id=s.schedule_id)
ORDER BY s.schedule_id;

-- archive 会处理这里的全部记录。新调课或状态不明时使用 convert 保留调课。
SELECT adjustment_id, schedule_id, term_name, period_name, original_date, adjusted_date, create_time
FROM edu_schedule_adjustment ORDER BY adjustment_id;
