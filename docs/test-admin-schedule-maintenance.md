# test-admin 班课迁移操作单

部署同事在维护窗口执行。合并 PR、上传 JAR、重启服务都不会自动改变数据库。只针对 test-admin 对应的 `mingyuan_test`。如宝塔当前数据源指向其他实例、其他库或远程地址，请先停下核实。不要改库名来绕过保护。

## 本次文件和执行顺序

| 顺序 | 仓库文件 | 用途 |
| --- | --- | --- |
| 1 | [20261123_schedule_rules.sql](../database/migrations/20261123_schedule_rules.sql) | 旧有结构迁移，仅在缺表、字段、菜单或权限时通过 schema 步骤补齐 |
| 2 | [20261217_schedule_conversion.sql](../database/migrations/20261217_schedule_conversion.sql) | 只读列出目标库、待转课程和全部调课。单独运行它不会完成转换 |
| 3 | [20261217_schedule_conversion.py](../database/migrations/20261217_schedule_conversion.py) | 统一入口，自动调用范围 SQL、备份及新版 JAR，预演与正式执行分开 |
| 4 | [20261217_schedule_conversion.sql（校验）](../database/checks/20261217_schedule_conversion.sql) | 转换前后使用同一份校验 SQL，提交后自动检查，也可手动运行 |

**不要批量重跑 migrations 下的其他历史 SQL。** 下面从仓库根目录运行命令即可，脚本会读取对应 SQL。Java 复用现有排课引擎处理跨月、停课、调课与日期快照，直接改模式字段会遗漏这些逻辑。

## 1. 确认环境

在测试服务器上准备同一提交的仓库和完整 ruoyi-admin.jar。需要 Java 17、Python 3.9+、MySQL 8 的 mysql 和 mysqldump，均在 PATH。连接仅走服务器本机 TCP。使用可导出全部表、视图、例程、事件和触发器的维护账号。备份目录必须在仓库及网页目录外，仅维护人员可访问。预留多份全库备份的空间。禁止将输出目录上传到 GitHub。

在仓库根目录的 Bash 中执行，按部署实际路径设置 JAR 和账号。每次命令会安全提示输入密码，也可由服务器的密钥管理工具注入 MYSQL_PASSWORD。

```bash
export MYSQL_DATABASE=mingyuan_test MYSQL_PORT=3306
read -rp 'MySQL user: ' MYSQL_USER
export MYSQL_USER
read -rp 'Absolute path of new ruoyi-admin.jar: ' JAR
test -f "$JAR" || exit 1
umask 077
maint() {
  python3 database/migrations/20261217_schedule_conversion.py --backup-root /www/backup/mingyuan-schedules --jar "$JAR" "$@"
}
maint check
```

核对输出的服务器 UUID、端口、库名和应用实际配置。check 只读。检查缺失表列、菜单、授权、待转换数 pending_conversion、未匹配规则数 custom_missing_rule 和剩余调课数 remaining_adjustments。若缺表列，先检查缺项再进入下一步。若结构完整且菜单和角色权限正常，跳过 schema 命令，停写后直接执行第 3 步。自定义规则写入开关 CUSTOM_SCHEDULE_RULES_ENABLED 独立设置，等支持快照的前端、小程序和所有后端都升级后再开启。

## 2. 停写和备份

停止所有写入该库的后端实例、定时任务及导入程序，直到第 4 步通过。每次预演和正式执行分别创建一个全新私有目录，路径见 Private output。脚本先完整导出 full.sql，核对建表清单、完成标记和所有表的行数，在 backup.json 保存 SHA-256。任何一步失败都不能继续。正式操作前将预演备份复制到受控位置，在隔离实例验证可恢复。不要导入当前业务库。

仅在排课规则结构、菜单或角色授权缺失时运行以下步骤。只执行仓库的 20261123_schedule_rules.sql，其他迁移不在范围内。schema 预演只盘点和备份，不模拟执行 DDL。DDL 可能逐条提交。失败时检查实际表结构和 schema-applied.json，按需补齐缺项，不能依赖事务回滚 DDL。

```bash
maint schema --maintenance-window
# 核对备份及 SQL 后，输入上一步 Private output 的目录
read -rp 'Schema preview directory: ' PREVIEW
maint schema --maintenance-window --apply "$PREVIEW"
maint check
```

## 3. 选择一种数据操作

- `convert` 只转换未删除的旧普通班课，保留现有调课参与计算。独立补课和一对一不转换。默认选此方式。
- `archive` 在同一事务中先转换，再固化实际日期并归档**当前库全部调课**。只有逐条核对 adjustments.json、确认全部属于待归档范围后才可正式执行。包含新调课或归属不明时，改用 convert 重新预演。不要依据截图条数判断，也不要设置定时归档。

```bash
MODE=convert
# 若本次维护明确包含整批旧调课归档，在预演前改为 MODE=archive
maint "$MODE" --maintenance-window
```

预演实际走完数据写入和校验后回滚，MySQL 自增序列可能前进。先检查 scope.json 中的目标库、课程和调课清单，再核对 preview.json 的转换数、空排课数 pending、调课数、总课程数和总有效课次，归档模式另查 before.json。预演目录缺少 plan.json 时不能用于正式执行。无待转换课程且不需归档时结束维护即可。

```bash
read -rp 'Reviewed data preview directory: ' PREVIEW
maint "$MODE" --maintenance-window --apply "$PREVIEW"
maint check
```

正式执行会复核备份哈希、目标库、JAR、操作类型以及课程、课次、调课和规则等数据指纹。发生变化请重新预演。请勿直接调用内部 Java 类。

## 4. 验收和恢复

- 在本次正式目录核对 committed.json、verified.json。检查 pending_conversion 和 custom_missing_rule 均为 0，后者同时检查规则、版本和日期快照。convert 应保留全部调课，archive 应为 0。规则列表中个别未使用的模板仍可为 0 门。
- 数据事务提交前逐课比较实际上课日期，对名单、签到、补课、报名和收退款等表逐行计算摘要并比对。归档允许重定位课次原日期键，保留课次 ID、实际日期、讲次内部编号和名单快照。
- 更新服务后抽查寒假及秋季课程的规则、实际日期、停课、历史点名和工资明细。核实后恢复写入。同步部署步骤见 [排课规则发布说明](custom-schedule-rules-deployment.md)。
- 校验失败时保持停写，核对 maintenance.log 和实际数据库。checked.json 只表示事务内检查通过。若提交后写文件、断线或复查失败，即使没有 committed.json 也不要盲目重跑。先执行 check，比较备份和库内实际状态。
- 必须回退时先把正式执行前的 full.sql 恢复到隔离实例核验。仍停写且明确无新增数据才可按运维流程切换到已验证的恢复库。已恢复业务写入时，按归档和备份逐项核对差异并向前修复，禁止直接覆盖全库或单独重放旧调课。

仅将成功状态和脱敏汇总回填到 PR。备份、清单和日志留在服务器私有目录。
