# P6 外部依赖复核与交接清单

复核日期：2026-10-29。依据当前工作区公开 Java API、前端根入口及对应实现，与 [P4 依赖核查](../p4/dependencies.md)、[P5 依赖核查](../p5/dependencies.md) 对照。本次只读源码，没有读取私密配置或调用外部模型；配置字段存在不代表凭据有效、服务可达或质量已验收。实际执行结果统一见 [P6 验收记录](../P6-真实联调与交付验收记录.md)与 [verification.json](verification.json)。

## 1. 当前结论

| 提供方/能力 | live 源码结论 | 与 P4/P5 相比 | D 的实际边界 |
|---|---|---|---|
| A 身份、会话、所有权、写保护 | 有真实实现，身份取服务端 SecurityContext，写事务锁定账号状态 | 可继续复用，不是阻塞项 | 可验证真实登录、禁用后拒绝写入及私人资源权限；管理员没有私人简历访问特权 |
| A 账号删除编排 | 签名上下文、阶段、租约与状态校验已有实现；仍要求各模块参加者齐备 | 完整跨模块注销仍受其他参加者缺失阻塞 | D 清理参加者可独立验证；不能把 D 清理通过写成整个账号注销通过 |
| B 确认事实 | `ProfileService.getConfirmedSnapshot` 仍直接抛 `ModuleNotReadyException("profile")` | 核心阻塞未解除 | 不能获得真实确认事实，首次生成与 E 模块来源对话不能完成 |
| C 岗位目标快照 | 真实 MySQL 存储、账号归属、来源修订与冻结快照均有实现 | 已具备独立实际联调条件，不能列为“整个 C 未就绪” | 无需模型或 B 即可创建、读取目标快照；匹配/推荐的 B 依赖另算 |
| E 完整事实校验与候选 | 公开 API 仍只有旧 `getProposal(taskId)`；内部有旧段落校验 | 完整 v1 缺口未解除 | 没有真实 `GenerationFactValidator` 或 `ResumeAiProvider` 实现，不能确认真实完整候选 |
| E 评分与对话组件 | 已有旧评分报告及公开组件，但字段/受控状态不足以绑定 D 完整 v1 | 不能直接挂载替代新协议 | D 的候选与评分界面按能力开放，旧 E 组件仍未挂载 |
| E 已保存照片 | 有账号约束的 HTTP 图片功能；没有可信字节的跨模块 Java 接口 | 精确选择与稳定历史交付仍待适配 | D 私有快照与合成 PNG 渲染已实现，真实 E 照片没有接通 |
| 模型/照片引擎运行 | 适配器源码与配置项存在；本次未验证凭据或外部服务 | 不据旧记录推断当前配置值 | 即使配置标志为 true，也必须另做授权调用、失败路径与业务质量验收 |

“源码已实现”“公开协议可用”“真实运行已验证”是三个不同结论。C 快照可以直接进入本轮真实身份/MySQL 联调；B 与 E 的缺口不能用 D 测试替身补成真实成功。

## 2. A：真实身份与写保护可用，完整注销仍有模块缺口

公开 [AccountApi](../../../../backend/src/main/java/com/jobassistant/modules/account/api/AccountApi.java) 提供 `currentUser()`、`currentActor()`、`requireOwner(ownerKind, ownerId)`。[AccountService](../../../../backend/src/main/java/com/jobassistant/modules/account/service/AccountService.java) 从服务端认证 principal 获取身份，所有权比较没有 ADMIN 例外；owner 必须来自持久资源。D 使用当前账号与保存的资源 owner，浏览器不传用户 ID。

[AccountWriteGuard](../../../../backend/src/main/java/com/jobassistant/modules/account/api/orchestration/AccountWriteGuard.java) 的[实现](../../../../backend/src/main/java/com/jobassistant/modules/account/service/AccountWriteGuardService.java) 要求已经存在事务，锁定账号行并只允许 ACTIVE。D 的正式保存、候选确认、照片应用及后台发布沿用这个入口。前端从 [account/index.ts](../../../../frontend/src/modules/account/index.ts) 导入 `useAccountSession`，身份 epoch 改变后清空本地上下文；后端安全规则仍负责最终授权。

[AccountDeletionAuthority](../../../../backend/src/main/java/com/jobassistant/modules/account/api/orchestration/AccountDeletionAuthority.java) 的[实现](../../../../backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionContextAuthority.java) 校验签发者、模块、阶段、账号 DELETING 状态、任务状态和租约，并在提交前再次验证。D 的 `ResumeDeletionParticipant` 会隔离数据、取消后台任务，等待仍持有私有资源的处理真正结束后才报告完成。

但 [DeletionRegistry](../../../../backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionRegistry.java) 要求 profile/jobs/resume/aitools 四个参加者及 A 续接引用清理均就绪。当前生产源码只发现 D 实现 `AccountDeletionParticipant`，B/C/E 尚未接入这套签名编排。C 的旧生命周期接口也不等同于已经注册参加者。

**提供方可执行项：**A 与 B/C/E 对齐 `AccountDeletionParticipant`、签名上下文及重试语义；完成真实全模块 PREPARE/CLEANUP/FINALIZE 演练。部署侧另需确认 macOS 之外的编译隔离、内存硬限制、配置注入及模型费用配额；D 当前本机验证不能证明这些生产条件成立。

## 3. B：确认事实源仍为明确阻塞

公开 [ProfileApi](../../../../backend/src/main/java/com/jobassistant/modules/profile/api/ProfileApi.java) 与 [ProfileSnapshot](../../../../backend/src/main/java/com/jobassistant/modules/profile/api/ProfileSnapshot.java) 已定义 `getConfirmedSnapshot(userId)` 及 `profileId/revision/facts[]`，每条事实包含 `factId/module/originalText/confirmed`。但 [ProfileService](../../../../backend/src/main/java/com/jobassistant/modules/profile/service/ProfileService.java) 没有查询实际事实，始终返回未实现错误。

**提供方可执行项：**

1. 实现可信账号范围内的确认事实读取；拒绝越权，区分没有事实、事实未确认和服务不可用。
2. 保持事实 ID 与档案 revision 稳定，确认、修改、撤销后更新 revision；返回时冻结列表，不能把浏览器自报 `confirmed=true` 作为来源。
3. 通过公开 API 提供至少两个可追溯的确认事实样例，覆盖姓名/教育/项目/技能/联系方式等实际需要字段。事实是用户确认的记录，不代表外部认证真实性。
4. 与 A 完成确认资料迁移和删除编排，再联调 D 首次生成、手工内容重新确认及 E 真实校验。

D 已能冻结 B 返回的完整事实快照；缺失时拒绝生成，不将手工简历或岗位要求自动变成确认事实。无需为“先看效果”在生产代码添加假档案。

## 4. C：目标快照可实际联调，清理范围要如实记录

[JobsApi.getTarget(targetId)](../../../../backend/src/main/java/com/jobassistant/modules/jobs/api/JobsApi.java) 返回 [JobTarget](../../../../backend/src/main/java/com/jobassistant/modules/jobs/api/JobTarget.java)：`targetId/revision/title/sourceType/coreRequirements/bonusRequirements`。[JobsService](../../../../backend/src/main/java/com/jobassistant/modules/jobs/service/JobsService.java) 通过 `snapshot()` 与 [JobsAccess](../../../../backend/src/main/java/com/jobassistant/modules/jobs/service/JobsAccess.java) 校验当前账号归属，mysql profile 使用 [MysqlJobsStore](../../../../backend/src/main/java/com/jobassistant/modules/jobs/repository/MysqlJobsStore.java)。

`targetId` 必须用 C 返回的**快照 ID**，不是目录岗位/JD 的来源 ID；`JobTarget.revision` 是快照修订，不是来源修订。来源修改后旧快照保留原内容，D 再冻结完整 `InputBasis.target`，不能以后读取最新来源替换历史依据。重复选择同一账号、来源及来源修订返回同一快照标识。

可真实执行的[公开 HTTP](../../../../backend/src/main/java/com/jobassistant/modules/jobs/web/JobsBusinessController.java)路径：

1. 使用已发布 CATALOG/RECRUITMENT，或 `POST /api/jobs/jd-analyses` 创建虚构 JD；JD 可直接人工核对后调用 `POST /jd-analyses/{id}/confirm`，无需调用 `/parse` 或模型。
2. `POST /api/jobs/target-snapshots`，请求 `{sourceType,sourceId,sourceRevision}`；JD 必须 CONFIRMED，来源修订不符应拒绝。
3. `GET /api/jobs/target-snapshots/{id}` 读取冻结内容，另一个学生或管理员读取他人的私有快照应返回 404。
4. 后端在当前用户上下文通过 `JobsApi.getTarget(snapshotId)` 取得规范字段。D 的生成输入捕获在请求上下文执行，之后 worker 使用冻结依据；不要在无请求身份的 worker 中伪造 A principal 读取 C。

[JdParserService.confirm](../../../../backend/src/main/java/com/jobassistant/modules/jobs/service/JdParserService.java) 校验原文不被替换、要求有可定位的原文引句及至少一条有效要求。因此可以构造两份明确虚构的不同 JD，验证目标区别与修订/权限，而不触发外部 AI。`match/recommendations/profile-revision` 会调用 B，不能把它们的不可用误记为目标快照不可用。真实首次生成的完整链路仍被 B/E 阻塞。

当前没有公开 HTTP 删除单项 JD 或目标快照的入口。管理员目录 DELETE 是归档，保留历史快照。[JobsDataLifecycleApi.deleteUserData(userId)](../../../../backend/src/main/java/com/jobassistant/modules/jobs/api/JobsDataLifecycleApi.java) 已有[实现](../../../../backend/src/main/java/com/jobassistant/modules/jobs/service/JobsDataLifecycleService.java)：要求管理员身份，删除该账号所有 MATCH/SNAPSHOT/JD；其约定由 A 先禁用账号再调用，尚未接入 A 新删除参加者。

**提供方可执行项：**C 与 A 对齐生命周期适配或提供正式的单项清理入口。D 验收只能通过现有公开接口使用专用账号；若本轮因无合法公开清理路径保留少量虚构 JD/快照，须在验收记录列数量及范围，不能直写 C 表或称数据库已清空。D 删除自己的简历不会删除 C 的原始目标。

## 5. E：已有业务能力不能无损替代完整 v1

### 5.1 完整事实校验与候选

公开 [AiToolsApi](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/AiToolsApi.java) 当前仍只有 `ChangeProposal getProposal(taskId)`。[AiToolsService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/AiToolsService.java) 委托 `ChatService.accountProposal` 进行账号与任务校验，并排除本地手工来源候选；这部分不是无权限的占位 API。但 [ChangeProposal](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/ChangeProposal.java) 只有旧 `ResumeSnapshot`、基准、changes/conflicts，没有完整 v1 正文、冻结依据、三个摘要和有效期/校验证据。

[FactCheckService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/FactCheckService.java) 确实有事实引用、技术/数字检查及独立语义审查，不应描述为“E 没有校验代码”。它是 E 内部 service，输入是旧 section 列表，不能覆盖完整 header/contacts/entry title/subtitle/period 等全部可见字段；D 不允许跨模块调用此内部类。当前未发现生产 `GenerationFactValidator`、`ResumeAiProvider` 或 `ResumePhotoProvider` 实现。

**提供方可执行项：**E 通过公开协议实现 D 提议的 [GenerationFactValidator](../../../../backend/src/main/java/com/jobassistant/modules/resume/api/v1/GenerationFactValidator.java) / [ResumeAiProvider](../../../../backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumeAiProvider.java)，或先共同冻结兼容协议；校验完整 `ResumeDocument` 和确切 `InputBasis`，返回匹配 content/profile/target 摘要、校验版本、时间及结果。候选必须包含 owner、resumeId、taskId、基准、完整正文、冻结依据、到期时间；同 taskId 启动/查询同一任务。验证失败、超时或未知字段不能降级为通过。

### 5.2 评分、通知与组件

E [ScoreModels.Report](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/ScoreModels.java) 已含 baseRevision、profileRevision、完整 target、contextHash、规则版本和有效期；[ScoringService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/ScoringService.java) 也有 `ensureFresh`。缺口是没有公开 Java 评分入口，旧 contextHash 针对旧快照，不等于 D 完整 document/profile/target 三个摘要。

E [前端根入口](../../../../frontend/src/modules/ai-tools/index.ts) 导出旧对话/评分组件；[ResumeCopilotPanel](../../../../frontend/src/modules/ai-tools/components/ResumeCopilotPanel.vue) 只接受 resumeId/versionId、发出 proposal，[ResumeScorePanel](../../../../frontend/src/modules/ai-tools/components/ResumeScorePanel.vue) 只接受 conversation/disabled/configured、发出 optimize/busy。没有完整 D revision/target/hash 输入、受当前上下文约束的恢复、当前报告事件或保存通知反馈。因此 D 当前只挂自己的面板，没有挂载旧 E 组件。

**提供方可执行项：**

- 将评分绑定到 D `Binding` 的全部字段：owner、resume/version/revision、contentSha256、profileRevision/profileSha256、targetId/targetRevision/targetSha256；未知、错配或到期不作当前评分。
- 实现稳定 eventId 的保存通知接收及去重。同一回执可能至少投递一次，E 应返回同一接收结果；通知失败不能要求 D 再建正式版本。
- 扩展受控组件 props/events，按当前完整上下文恢复会话，处理 dirty/stale/迟到响应，并反馈正式保存回执。评分建议进入真实对话仍要经过独立候选确认。
- 保留 E 已有外部处理同意要求。[ChatService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/ChatService.java) 要求用户明确同意向模型发送本轮材料；D 的请求不能替代尚未达成的同意或伪造同意状态。

### 5.3 照片字节与历史稳定性

E [PhotoController](../../../../backend/src/main/java/com/jobassistant/modules/aitools/web/PhotoController.java) 已在 local/mysql/account-test 注册账号范围内的图片接口，不应误写成匿名照片功能。当前 [PhotoAsset](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/PhotoAsset.java) 缺 owner、SHA-256、不可变输出标识与可信字节公开入口；[PhotoService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/PhotoService.java) 的同 ID `saved.png` 可以被覆盖，资源组还会按创建时间清理。URL 上的缓存参数不是不可变修订。

**提供方可执行项：**提供明确 owner 的已保存照片选择/读取 API，列表含 `assetId/sha256/widthPx/heightPx`，读取返回可信 owner、PNG 描述与真实字节；允许 D 保存所选字节的私有快照。D 会再次检查账号、assetId、所选摘要、尺寸与 PNG 结构，源变化报 `PHOTO_CHANGED`。历史由 D 快照维持，无需 E 永久保留可变 saved.png；但 E 仍需负责其原图、生成与保存流程的正确性及实际引擎可用性。

## 6. 接通后的联合验收顺序

先复验 A/C 真实账号与快照权限，再接 B 事实源和 E 完整校验；通过真实首次生成后，依次执行候选临时 PDF、确认/放弃与重试、评分旧基准失效、通知重复投递、照片明确选择/改图冲突/历史稳定和全账号删除。所有生成都必须保留已确认事实边界和中文 A4 单页约束。

模型配置仅在服务端注入，日志和验收资料不保存密钥、真实简历或真人照片。真实调用、可控 provider、合成图片、HTTP 未就绪路径分别记录；当前没有真实 E 成功结果，不能在 P6 矩阵中合并标绿。
