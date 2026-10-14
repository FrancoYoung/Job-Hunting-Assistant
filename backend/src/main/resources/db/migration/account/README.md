# A 账号与权限数据库迁移

只新增本模块迁移；不修改已应用迁移，不操作其他模块表。表名前缀固定为 `account_`。

迁移版本采用 UTC 创建时间 `VYYYYMMDDHHmmss1__description.sql`，末位 1 为 A。全仓 Flyway 版本共享，同一成员同秒新增时仍须保持唯一；不通过开启乱序掩盖合并顺序问题。

## 当前迁移

| 文件 | A 拥有的表或变更 |
|---|---|
| `V202610101148531__create_account_user.sql` | account_user；用户名规范化唯一、角色/状态/版本约束 |
| `V202610101602321__add_account_management.sql` | account_audit_event、account_admin_bootstrap_lock；状态管理审计与一次性初始化锁 |
| `V202610101606171__create_account_guest.sql` | account_guest；仅保存凭据散列、期限、绑定状态 |
| `V202610141117481__account_continuation.sql` | account_flow_intent、account_transfer_job、account_target_continuation；引用、修订、幂等任务与租约 |
| `V202610141120501__add_account_deletion.sql` | account_deletion_job、account_deletion_step、account_deletion_audit；允许 DELETED 账号清空身份字段 |

MySQL 模式由 Flyway 扫描五个成员目录；local 不连接数据库。测试使用隔离 H2 MySQL 模式，不把迁移测试或测试参加者计为真实跨模块清理。

## 存储与清理边界

- A 不保存问卷正文、正式简历、照片或 B/C 的业务内容，只保存必要引用和安全状态。
- P3 transfer 按 source_guest_id 唯一；C 的目标续接按 intent_id/context_version 管理，不用重新生成的操作 ID 掩盖重复调用。
- P4 job 按 target_user_id 唯一，固定四模块的 PREPARE/CLEANUP 八步；租约 token、截止时间与版本防止迟到结果覆盖新执行者。
- 删除审计使用独立 account_deletion_audit；不修改旧 account_audit_event 的 action 约束。
- 后续迁移将 username、username_normalized、password_hash 改为可空，并增加活跃身份完整性约束；非 DELETED 账号仍须具备三项身份资料。完成时保留不透明账号 ID、角色/状态/版本及任务/审计元数据，不另存旧用户名。
- A 的最终清理在同一短事务中先经公开 AccountContinuationCleanup 删除自己的 intent/transfer/target 引用，再清绑定游客及账号身份字段。每个业务参加者自行清本模块数据与文件；A 不建立跨模块级联删除。
- 时间保存 UTC，接口为 ISO 8601。任务/审计墓碑、备份、日志及到期游客资料的清理期限仍待团队冻结；业务库完成不表示所有存储介质已擦除。

检查和对接义务见 [A 编排交接](../../../../../../../docs/modules/account/orchestration-handoff.md)。
