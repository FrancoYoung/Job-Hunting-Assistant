# D 简历工作台数据库迁移

只在此目录添加本模块迁移；不要修改已应用迁移或其他模块表。

表名前缀：`resume_`。迁移命名采用 `VYYYYMMDDHHmmss4__description.sql`，末位为成员编号，例 `V202610101800004__create_tables.sql`。同一成员同秒内需调整时间以保持全局唯一。

P2 新增 `V202610281945004__resume_persistence.sql`，由 MySQL 模式的 Flyway 扫描应用：

- `resume_document` 保存所有者、标题、当前版本/修订指针及删除墓碑；空草稿的两个指针均为 null。
- `resume_version` 保存版本来源和当前修订指针；`resume_revision` 仅插入不可变正文/依据快照，手动保存不覆盖旧修订。
- `resume_operation` 以 `(owner_user_id, operation_id)` 唯一保存请求摘要和最小回执；与正式写入在同一事务提交。
- `resume_task` 固定任务所有者、目标及基准；正文删除时取消并清空候选负载，禁止迟到结果恢复已删除简历。

IDs 使用 `ascii_bin`，区分大小写；正文使用 utf8mb4，JSON 字节由 LONGTEXT 保留。版本、修订和任务外键仅引用 D 的表。所有写入先在业务事务内通过 A 的公开 `AccountWriteGuard`，随后锁定 D 行；repository 不访问 A/B/C/E 的表。

P3 新增 `V202610282100004__resume_pdf_exports.sql`，增加第六张 D 表 `resume_export`。导出行固定正文、依据、资源身份与输入摘要；只有验收成功才存入私有 PDF BLOB，状态查询不读取 PDF 字节。文件没有公共静态 URL，读取须再次验证所有者和资源归属。详见 `docs/modules/resume/p3/exports.md`。

删除简历保留最小墓碑与操作回执，清除正文、依据、任务负载和导出行/PDF；提交后取消运行任务，防止迟到发布。账号清理通过 A 的授权编排彻底清理所有 D 行；本模块仍有编译任务等待清理时返回 `IN_PROGRESS`，待私有任务目录清理完才报告完成。完整账号注销仍取决于其他参加者。

不要回改已经应用的迁移。后续结构变更添加新的全局唯一迁移；不得通过开启 Flyway 乱序或关闭校验掩盖冲突。

P4 新增 `V202610290900004__resume_generation.sql`，增加第七张 D 表 `resume_generation`，持久化首次生成的完整依据、独立校验证据、内容/PDF 阶段、正式修订与导出引用。生成与 `resume_operation` 原子登记，正式保存另以短事务整体提交。删除正文及账号清理时同时移除该表中的输入与证据；后台超时和取消不能迟到发布。运行说明见 `docs/modules/resume/p4/generation.md`。

P5 新增 `V202610291000004__resume_ai_collaboration.sql` 与 `V202610291001004__resume_photo_snapshots.sql`，增加 `resume_ai_request`、`resume_ai_outbox`、`resume_photo_snapshot`，D 累计十张表。前两张保存冻结协作上下文、准确绑定评分和可恢复通知；确认成功与稳定事件原子提交，通知重试不重复建版。照片以简历、assetId、SHA-256 保存私有 PNG，避免 E 源图变更或到期破坏历史；复制时在新简历范围冻结字节。删除清理三张新表，运行中的 AI/照片调用取消后仍等待真正退出。接口、资源限额与真实 E 待接入条件见 `docs/modules/resume/p5/integration.md`。
