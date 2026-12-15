# 旧调课归档操作

此操作只在确认备份和目标库后显式执行。不会在后端启动时运行，不新增数据库表。

1. 暂停目标环境的排课、调课、考勤和规则写入，备份完整数据库。
2. 先完成普通班课的自定义规则转换。确认使用本次构建的后端文件。
3. 将连接配置通过当前进程的 MYSQL_DATABASE、MYSQL_USER 和 MYSQL_PASSWORD 提供，密码不要放入命令参数、脚本或 Git。
4. 执行预演。预演也会写归档文件，但数据库事务全部回滚。每次运行使用一个不存在的归档子目录。
5. 检查 preview.json 中的课程和课次数量，然后执行正式操作。
6. 检查 committed.json，并核对课表、讲次、签到、请假、补课、报名和财务基线，再恢复服务。

在支持 Java 17 的环境中执行，替换后端文件路径和归档目录。

```powershell
java "-Dloader.main=com.ruoyi.system.service.ScheduleAdjustmentArchiveCommand" -cp "完整路径/ruoyi-admin.jar" org.springframework.boot.loader.launch.PropertiesLauncher preview "完整路径/归档目录/preview"
java "-Dloader.main=com.ruoyi.system.service.ScheduleAdjustmentArchiveCommand" -cp "完整路径/ruoyi-admin.jar" org.springframework.boot.loader.launch.PropertiesLauncher apply "完整路径/归档目录/archive"
```

before.json 保存全部旧调课、课程和课次原记录。committed.json 在事务成功提交后生成。只有 before.json 而没有 committed.json 时，先检查执行结果和当前数据，不能据此判断已经转换成功。重复执行且没有新调课时返回 archived=0。每次归档均会处理当时全部调课记录，不能把此工具设为周期任务。

事务内校验有效日期、课次身份及历史字段，失败则回滚。归档文件写入失败也会阻止转换。遇到仍依赖调课的一对一预约或独立补课会报错，需先核对这类课程。历史停课占位记录保留，有日期键冲突时仅为该占位记录分配旧日期集合中已释放的日期键，完整旧值保存在 before.json 中。

回退必须先停止写入。可以从本次完整备份恢复整个本地环境。生产如转换后已有新报名、支付或考勤，应依据归档逐项恢复受影响课程及课次日期键和旧调课，并校验新业务数据。不要直接覆盖整个生产数据库，也不要单独重放旧调课。

本地执行产生的完整备份、归档和校验文件位于 backup/final_schedule_dates_*，不提交到 Git。
