# 自定义排课规则

生产发布前先阅读 [数据库兼容与发布步骤](custom-schedule-rules-deployment.md)。必须先完成增量迁移并升级网页、小程序，再开启 `CUSTOM_SCHEDULE_RULES_ENABLED`；生产默认关闭自定义规则写入，本地 `local` 配置开启。

## 班课统一使用自定义规则

网页「教务工具 → 排课规则」可维护模板。点击「使用课程」中的门数，查看班级、教师、季度、期次、时段、校区和保存时使用的版本。停用和停招的班课仍显示，已删除的课程不显示。修改模板不联动改课。请在排课管理或可视化课表编辑班课，选择规则或点击「应用最新规则」，核对后保存。

- 网页、小程序班课使用自定义日期。首次选择时，计费次数未填才建议使用日期数。计费次数可独立设置。
- 课表导入按季度和期次选择规则。未选的分组自动使用「暂无排课」，不生成上课日期。已保存自定义规则的课程仍受覆盖导入保护。旧客户端的递推日期在写入时转换为规则。
- 一对一预约、出勤专用补课沿用原有流程。
- 更换规则时，已签到、已锁定、有名单快照、有效请假、预约和关联试听调课或补课的讲次受到保护。更换日期不可导致有记录的讲次前移或后移。未签到的普通讲次可以改期。无法定位讲次的旧版已上课记录需人工核对。

## 班课讲次

- 每门班课先应用调课、顺延和停课，再按实际开课时间从早到晚连续编号。停课不占讲次，恢复后按实际日期重新排序。先给整门课编号，再按月份、教师、学生或讲次筛选。
- 例如原第 5 讲在 1 月 1 日停课，原第 6 讲在 1 月 2 日正常上课，1 月 2 日显示为第 5 讲。若该课调到更晚的日期，也按新日期确定讲次。
- 点名、复核、补录、请假补课、消课统计与工资明细共用上述口径。历史签到仍按原课次 ID 和实际日期关联。计费次数独立维护。
- 数据库中的 `lesson_no` 保留原值。有 `displayLessonNo` 的接口用它显示讲次，名单起止和移出操作由页面将显示讲次转换为 `membershipNo` 后提交。只有讲次的报表接口直接返回换算后的 `lessonNo`。

## 旧班课一次性转换

启用自定义规则开关并升级客户端和后端后，在维护窗口备份目标库。以最新打包的 ruoyi-admin.jar 所在目录为例，使用 Java 17，数据库连接限运行机器的 127.0.0.1:3306。通过进程环境变量 MYSQL_DATABASE、MYSQL_USER 和 MYSQL_PASSWORD 提供目标库名、用户及密码。先确认预览输出的库名与计划转换数量，再执行 apply。

```powershell
java "-Dloader.main=com.ruoyi.system.service.ScheduleConversionCommand" -cp ruoyi-admin.jar org.springframework.boot.loader.launch.PropertiesLauncher preview
java "-Dloader.main=com.ruoyi.system.service.ScheduleConversionCommand" -cp ruoyi-admin.jar org.springframework.boot.loader.launch.PropertiesLauncher apply
```

preview 不写数据。apply 按排课 ID 顺序锁定未删除且尚未使用自定义规则的普通班课，按单课优先于整期的规则展开调课，剔除停课，按有效日期全集匹配启用模板。若完全相同的模板有多条，使用 ID 最小的那条。无匹配时创建一个，同批相同日期只建一次。没有日期的班课共用空模板「暂无排课」。首次转换保留调整前的日期快照，继续应用调课记录。要将旧调课归档并退出计算，再执行下述最终日期固化。转换事务会逐门读回并验证调整后的日期，一旦不一致则回滚。已使用自定义规则的班课再次运行会跳过。

转换完成后再运行 preview，预期 converted=0。核对课表、出勤、报名和收费记录。回退时必须使用支持日期快照的版本。

## 最终日期固化和旧调课归档

先完成班课统一转换并备份目标数据库。维护期间暂停写入，使用 `ScheduleAdjustmentArchiveCommand` 显式执行 `preview`，核对结果后执行 `apply`。调用方式见 [部署说明](custom-schedule-rules-deployment.md)。

固化后，课程的日期快照直接保存调课和停课后的最终日期，并匹配同日期的模板。已有有效课次的原始日期键调整为最终日期，课次 ID、内部编号、实际日期、签到、名单快照、请假、补课和财务记录均保留。停课占位记录保留，不计入有效讲次。归档文件保留转换前的课程、课次和全部旧调课记录。归档成功才在事务中清理旧调课记录，不新增数据库表，不自动在启动时运行。

旧调课从调课管理列表退出。后续新增的调课、停课、恢复照常处理，以已固化日期为基础。归档前的旧停课如需恢复，在排课管理选择包含该日期的规则，并遵守已有考勤讲次保护。不能将归档文件中的旧调课直接重新导入已固化课程，避免重复应用。

## 数据与部署

- 增量迁移：`database/migrations/20261123_schedule_rules.sql`，可重复执行。创建规则模板和模板日期表，给课程添加可空的来源与日期快照字段，并按菜单名称／组件和角色标识增加菜单授权。没有历史课程回填或金额重算。
- 接口：`GET /system/schedule-rules`、`GET /system/schedule-rules/{id}`、`POST /system/schedule-rules`、`PUT /system/schedule-rules/{id}`。查询支持 `enabledOnly=true`。启用／停用在编辑规则中完成，不提供物理删除。
- 保存课程使用 `applyScheduleRule=true`、`scheduleRuleId`、`scheduleRuleVersion` 显式应用规则；班课不再允许切回递推模式。普通编辑不会重新应用模板。日期由后端读取模板生成，不采用客户端上传的日期快照。
- 规则更新和应用均校验版本。模板修改和课程快照存储在各自事务中；失败会回滚。已有订单、收据、支付、退款和计费覆盖值不追溯改写。
- 先备份目标库，再执行增量迁移，然后更新后端、网页与小程序。**先发布支持自定义日期的小程序，再让教务创建自定义课程**，避免旧版小程序无法显示该模式。业务启用前可以先完成代码发布与规则维护，暂不创建自定义排课。
- 已产生自定义课程后，回滚时必须保留对该模式的读取能力；不能直接回滚到不识别该模式的旧程序。
- 转换命令只在明确执行时运行，应用启动不会自动迁移。

## 验证

后端回归覆盖日期展开、规则快照保存、普通编辑不重新应用、规则停用／空日期／版本冲突、与旧课程的实际日期冲突、计费课次数独立、考勤保护和真实 MyBatis SQL。MySQL 测试在随机临时库重复执行迁移，验证菜单不重复、规则创建／修改／停用、过期版本拒绝以及原课程所有原字段不变。

小程序测试覆盖首页、家长课表、自定义日期及调课、停课和日期范围外调课，并覆盖选择启用规则、自动起止日期、独立计费值、已有快照保留、班课禁止切回递推模式、失败阻止保存、异步请求过期及切换账号保护。后端排课测试同时通过小程序接口验证应用规则及历史保护。浏览器测试用本机 Edge 和真实 Vue／Element UI 组件验证规则维护、选择、自动起止日期、独立计费值和修改规则不改变课程预览；该浏览器测试使用内存接口，数据库持久化由独立 MySQL 测试验证。

可重复执行：

```powershell
# 项目根目录：后端隔离构建，不覆盖运行中服务的 JAR
.\scripts\build_backend_local.ps1 -JavaHome 'C:\Program Files\Java\jdk-25.0.3' -TestFilter 'ScheduleDateRuleTest,ScheduleCrudTest,CourseLessonCountTest,TimetableTeacherMatchingTest,AttendanceSalaryApprovalTest'

# MySQL 验证：通过环境变量 MYSQL_PWD 提供本机凭据，增加 JVM 参数 -Dschedule.mysql=true
# 运行测试类 ScheduleRuleMysqlTest；仅创建和删除 codex_schedule_rule_test_* 随机临时库

# 小程序回归
$tests = (Get-ChildItem WeChatMiniApp\tests -Filter '*.cjs' -File).FullName
node --test @tests

# 网页组件交互（需安装 Playwright 与本机 Edge；可设置 PLAYWRIGHT_MODULE）
node scripts/tests/schedule_rule_ui.cjs

# 网页生产构建，在 RuoYi-Vue-master/ruoyi-ui 中执行
npm run build:prod
```

没有执行线上部署、数据库覆盖、提交或推送。
