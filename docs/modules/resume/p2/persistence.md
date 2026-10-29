# P2 持久化与接口约定

状态：D 的 MySQL 持久化、正式版本/修订、候选确认底座及账号清理参加者。真实 B/C/E 事实校验与候选生产、页面编辑器、PDF 下载分别在 P4/P5、P3 接入。本模块没有把测试候选发布入口暴露给浏览器。

## 存储与版本语义

新增迁移 `V202610281945004__resume_persistence.sql`，只创建 `resume_` 前缀的五张 InnoDB 表；五模块 Flyway 目录原已注册，公共配置不变。ID 使用 `ascii_bin`，区分大小写；正文使用 UTF-8，时间精度为微秒。

| 表 | 保存内容 |
|---|---|
| `resume_document` | 所有者、标题、当前版本/修订、创建更新时间及 ACTIVE/DELETED 状态 |
| `resume_version` | 版本来源 MANUAL/COPY/RESTORE/AI_CONFIRMED、来源版本、该版本最新修订 |
| `resume_revision` | 每次内容修订的完整正文、完整事实/岗位依据与正文摘要；只有 INSERT，没有原地更新正文 |
| `resume_operation` | 所有者命名空间内唯一 operationId、命令/参数摘要、首次成功回执；不保存正文 |
| `resume_task` | 所有者、目标简历、固定基准、类型、状态、可信候选及其校验依据 |

新建先形成空草稿，`currentVersionId/currentRevision/content` 为 null，没有虚构空正文或首版。首次手工保存完整正文才创建首版。后续手工保存保留 versionId、创建新 revision；旧 revision 始终可以精确读取。内容无变化时返回已有修订，不制造无意义修订。恢复复制指定旧修订及依据为新版本；复制新建独立简历与首版，不复制原历史或任务。

浏览器的手工保存不接收 InputBasis，也不能创造确认事实。只有原模块/条目上下文及 bullet 完全相同，才保留服务器既有的事实状态；新增、改写描述，或改动条目标题、日期、说明等上下文后，该描述变为 `MANUAL_UNVERIFIED`，清空事实引用。原依据作为历史输入保留，不回写 B。照片所有者协议尚未接入；P2 拒绝保存新的照片引用，明确返回 `PHOTO_DEPENDENCY_NOT_READY`，不相信浏览器提供的 assetId/hash 即代表所有权。

## HTTP

根路径 `/api/resume/v1/resumes`。所有成功响应使用 `{code:"OK", message, data}`，错误 `data=null`。创建 HTTP 201，其余成功 HTTP 200。可信身份取自 A 的会话；STUDENT/ADMIN 可进入粗粒度路由，但管理员没有私人资源访问例外。每个写请求仍需要 A 的 CSRF 令牌。

| 方法/路径 | 正文或查询 | data |
|---|---|---|
| GET 根路径 | 无 | 当前用户简历列表 |
| POST 根路径 | `{operationId,title}` | MutationReceipt |
| GET `/{id}` | 无 | `{resume:ResumeSummary,content:SavedResumeRevision或null}` |
| POST `/{id}/rename` | `{operationId,title}` | MutationReceipt |
| POST `/{id}/save` | `{operationId,expectedVersionId,expectedRevision,document}` | MutationReceipt |
| POST `/{id}/copy` | `{operationId,title,sourceVersionId,sourceRevision}` | 新简历的 MutationReceipt |
| POST `/{id}/restore` | `{operationId,sourceVersionId,sourceRevision,expectedVersionId,expectedRevision}` | 新版本的 MutationReceipt |
| POST `/{id}/delete` | `{operationId,expectedVersionId,expectedRevision}` | 无正文/版本的删除回执 |
| GET `/{id}/versions` | 无 | VersionSummary 列表 |
| GET `/{id}/versions/{versionId}` | 可选 `revision`，省略则读取该版本最新修订 | SavedResumeRevision |
| GET `/{id}/tasks/{taskId}` | 无 | TaskView 元数据，不返回候选/校验私有正文 |
| POST `/{id}/candidates/confirm` | `{taskId}` | MutationReceipt |
| POST `/{id}/candidates/abandon` | `{taskId}` | TaskView |

所有命令键必须显式存在，允许 null 的基准字段也不能省略；未知键、重复键、类型自动转换及尾随 JSON 均拒绝。原始请求流与解码后的 UTF-8 均限制为 512 KiB。完整正文使用 [P1 数据契约](../p1/contracts.md)。创建空草稿后第一次保存的两个基准均为 null。复制空草稿的来源二元组也均为 null；非空简历必须明确指定版本/修订。重命名仅修改元数据，独立采用最后完成的改名结果，不推进正文修订。

MutationReceipt 字段：`operationId/kind/resumeId/versionId/revision/taskId/appliedAt`。未产生版本/任务的字段显式 null；回执用于确认一次操作的结果，正文通过读取接口取得。确认候选使用服务端从 taskId 派生的幂等键，浏览器不能上传 owner、候选正文、校验标记或生成结果。

## 并发与幂等

所有写入先开启短事务，再调用 A 的 `AccountWriteGuard` 锁账号并检查 ACTIVE，之后锁 D 简历及任务行。事务内比较 `(expectedVersionId,expectedRevision)`；两个标签页以同一基准保存不同正文时，一个提交、另一个收到 `409 REVISION_CONFLICT`，不静默覆盖。

同一个 owner/operationId 的命令种类、目标及规范请求摘要必须一致。业务写入与回执一起提交；请求重试返回原回执（包括首次 appliedAt），不会创建重复版本。同一键换参数返回 `409 IDEMPOTENCY_CONFLICT`。首次成功之后即便基准推进或候选过期，仍先查已完成回执；资源已经删除则除原删除回执之外均返回 404，不伪装成仍可访问的成功结果。

写事务中的操作回执、版本与修订使用锁定读取，避免加入调用方已有的 MySQL REPEATABLE READ 快照后看不到刚提交的结果。复制/恢复保留完整依据，跨简历拼接 versionId/revision/taskId 一律拒绝。任何数据库异常回滚全部写入；HTTP 返回安全的 `503 STORAGE_UNAVAILABLE`，客户端可用同 operationId 查询/重试，不能看到部分成功。

## 候选与迟到任务

`ResumeWorkspaceApi.startTask` 是内部编排方法，固定可信当前用户和基准，创建 PENDING 的 GENERATION/CANDIDATE/EXPORT 任务。GENERATION 可以基于空草稿；CANDIDATE/EXPORT 需要已保存正文。P2 没有执行模型或导出，也不因任务登记而返回生成完成。

`ResumeTaskPublisher.publishCandidate` 仅供可信进程内生产者；重新取得持久任务所有者、账号写锁、目标简历和任务行，校验归属、基准、状态、到期时间、完整 P1 内容/事实/目标绑定后，将 PENDING 转为 READY 或 BLOCKED。没有接入真实 E 时，不会自动产生 READY 候选；测试使用显式虚构校验包。

确认仅接受 READY，并在同一事务中新建正式版本、推进当前指针、把任务置为 CONFIRMED、写回执。原可信候选包留在私有任务记录中，保留校验依据，删除时清除。放弃 PENDING/READY/BLOCKED 变为 ABANDONED、移除候选正文；重复放弃返回原状态，已确认任务不可再放弃。确认、放弃和删除通过相同锁顺序竞争。通知 E 的 outbox/重试与真实状态同步属于 P5，P2 未假报通知成功。

`requireActiveTask` 只检查此刻的存续状态，不是授权租约。未来生成/导出完成时，最终入库方法仍必须在自己的短事务中取得账号写锁并重新检查，不能先检查再无保护地发布外部产物。

## 删除与 A 编排

整份删除清除正文、依据和版本，取消全部任务并清空候选，保留标题为空的文档墓碑及仅含 ID/摘要的操作回执。旧 revision 不能再读；重复删除回原回执；旧保存/确认/发布不能让资源重新出现。墓碑保留期暂为账号存续期间，具体期限待 A/E 确认；不把正文留在幂等日志。

`ResumeDeletionParticipant` 只在 mysql 模式注册：PREPARE 在事务内验证 A 的签名/租约并锁账号，隔离所有 D 资源和任务；CLEANUP 幂等删除该 owner 的五表数据，实际计数为 0 后才返回 COMPLETED。只接受 A 的 `DeletionTaskContext`，没有接收用户 ID 的公开清理接口。P2 不拥有游客简历、实体照片或正式导出文件；P3/P5 引入文件后必须扩展清理实现与 ready 条件，不能继续只检查数据库。

A 的全账号删除还依赖其他模块的签名参加者，不能将 D 单模块清理通过表述为全系统注销已完成。当前没有文件下载业务接口；不存在的文件路由不能暴露 PDF。真实文件登记、授权下载、清理与迟到导出落盘验收仍归 P3/P6。

## 失败映射

| HTTP / code | 含义 |
|---|---|
| 400 `INVALID_CONTENT` | 结构、字段、类型、ID 或基准二元组不合法 |
| 401 `UNAUTHENTICATED` / 403 `CSRF_INVALID` | A 的身份/CSRF 检查失败 |
| 404 `RESOURCE_NOT_FOUND` | 不存在、已删除、非本人或资源间归属不匹配 |
| 409 `REVISION_CONFLICT` | 当前内容基准已变化 |
| 409 `IDEMPOTENCY_CONFLICT` | 同一 operationId 被用于不同命令/参数 |
| 409 `TASK_STATE_CONFLICT` / `CANDIDATE_EXPIRED` | 状态或有效期不允许确认/发布 |
| 409 `CONTENT_NOT_READY` / `INPUT_BASIS_REQUIRED` | 尚无完整正文，或旧 E 快照 API 所需依据缺失 |
| 413 `REQUEST_TOO_LARGE` | 请求超过上限 |
| 503 `STORAGE_UNAVAILABLE` / `PHOTO_DEPENDENCY_NOT_READY` | 持久化不可用，或照片所有权协议尚未接入 |

`local` 模式仍明确抛出 ModuleNotReadyException，不用内存模拟持久化成功。旧 `ResumeApi.getSnapshot` 在 mysql 模式对本人有依据的版本提供只读展平视图，保留原三元标识与事实引用；没有依据时明确拒绝。旧形状不能还原布局/照片/条目，不能把旧 E 候选直接当作新版完整正文保存。
