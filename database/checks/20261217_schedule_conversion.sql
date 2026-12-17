-- test-admin 排课迁移前后均可只读执行，先确认 20261123_schedule_rules.sql 对应结构完整。
-- 前两项正式迁移后必须为 0。第三项 convert 应保持原值，archive 应为 0。
SELECT 'pending_conversion' AS metric, COUNT(*) AS total
FROM edu_course_schedule s
WHERE s.del_flag='0' AND COALESCE(s.class_mode,'1')='1'
  AND COALESCE(s.class_pattern,'')<>'CUSTOM_DATES'
  AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.schedule_id=s.schedule_id)
UNION ALL
SELECT 'custom_missing_rule', COUNT(*)
FROM edu_course_schedule s
LEFT JOIN edu_schedule_rule r ON r.rule_id=s.schedule_rule_id AND r.del_flag='0'
WHERE s.del_flag='0' AND COALESCE(s.class_mode,'1')='1' AND s.class_pattern='CUSTOM_DATES'
  AND NOT EXISTS (SELECT 1 FROM edu_attendance_makeup_session ms WHERE ms.schedule_id=s.schedule_id)
  AND (r.rule_id IS NULL OR s.schedule_rule_version IS NULL OR s.custom_dates IS NULL
       OR NOT JSON_VALID(s.custom_dates))
UNION ALL
SELECT 'remaining_adjustments', COUNT(*) FROM edu_schedule_adjustment;
