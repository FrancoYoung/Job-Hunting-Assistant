# B 个人经历库数据库迁移

只在此目录添加本模块迁移；不要修改已应用迁移或其他模块表。

表名前缀：`profile_`。迁移命名采用 `VYYYYMMDDHHmmss2__description.sql`，末位为成员编号，例 `V202610101800002__create_tables.sql`。同一成员同秒内需调整时间以保持全局唯一。

第一阶段新增 `V202610102000002__profile_documents.sql`，创建 `profile_document` 与 `profile_document_history`，保存账号档案与不可变历史修订。MySQL 模式由 Flyway 扫描五个目录。跨模块保存通过公开 API，不使用跨模块写表。

第二份迁移 `V202610102100002__profile_pdf_originals.sql` 创建独立原件表，限制 10 MiB / 20 页；原件删除不级联经历。

第三份迁移 `V202610281600002__profile_continuation.sql` 保存服务器游客草稿、不可变历史、登录接续凭据摘要、迁移任务及预检。第四份 `V202610281610002__profile_original_owners.sql` 为原件增加 USER/GUEST 归属命名空间，迁移时在同一事务内转交原件。第五份 `V202610281620002__profile_target_generations.sql` 保存目标档案世代，防止创建、清除再重建后错误接受旧预检。世代表仅保留并发校验标记，不保存简历内容。

五份迁移均已在隔离 MySQL 8.4.11 测试库和本地 Demo 库执行。实库用例见 `ProfileMysqlIT`，需要显式配置 `PROFILE_TEST_DB_URL`（仅允许 `127.0.0.1` 上的 `profile_b_verify_*` 隔离库）、`PROFILE_TEST_DB_USER` 和 `PROFILE_TEST_DB_PASSWORD`，执行 `mvnw -Dtest=ProfileMysqlIT test`。用例会清空此测试库的 B 表，只能使用可丢弃的独立测试库；默认 `verify` 不运行该 IT。

账号删除由 A 编排，B 先冻结账号关联的游客来源，再在事务内清理档案、历史、原件和接续数据。只操作本模块表。`local` 模式不使用这些表，游客本机草稿仍可使用；PDF 原件和服务器登录迁移需要 `mysql` 模式。不得修改这五份已经过实库验证的迁移；后续使用新版本。
