# P5 外部依赖与公开协议审计

日期：2026-10-29。范围：当前工作区可读源码、公开 DTO、前端入口及模块约束；未修改 E/B/C/A 代码，未读取密钥，未调用真实模型或照片引擎。本记录证明接口形状和代码路径，不代表真实联调通过。

已核对 [架构](../../../architecture.md)、[文件归属](../../../../config/ownership.json)、[D 分工](../../../team/D_简历生成与编辑管理.md)和[阶段指南](../开发阶段说明指南.md)。后端跨模块只能使用提供方的 `api`；前端跨模块只能从模块根 `index.ts` 引用。以下 E 内部实现仅作为只读审计证据，D 不得导入其 service、web、store 或访问其文件目录/数据表。

## 1. 当前可接入程度

| 能力 | 当前真实存在的公开入口 | D 可安全使用的范围 | P5 尚缺的条件 |
|---|---|---|---|
| 对话组件 | E 根入口导出 `ResumeCopilotPanel`，接收 `resumeId/versionId`，发出 `proposal` 事件 | 嵌入 E 自己的对话界面；将事件视为“有结果可查询”的提示 | 当前修订/目标绑定、工作台上下文隔离、完整 v1 候选可信读取 |
| 候选查询 | `AiToolsApi.getProposal(taskId)` | 服务端按当前 A 账号查询 E 的模块来源候选，展示 legacy 修改清单/冲突 | 完整 v1 文档、绑定三份摘要的校验证据、可传递的到期时间与状态协议 |
| 评分 | E 根入口导出 `ResumeScorePanel` 与报告类型；E 自有 HTTP 端点可创建/读取/带入建议 | E 会话内部的旧结构评分；显示为该冻结会话的结果 | 完整 v1 正文摘要协议、D 当前基准输入/报告事件、公开 Java 查询入口 |
| 照片工具 | E 根入口导出路由；E 自有账号隔离 HTTP 图片接口 | 导航至 E 独立照片页面，由用户生成、预览和保存 | 照片选择组件/事件、不可变已保存资源、可信元数据与字节公开接口、历史资源保留协议 |
| 正式保存/放弃通知 | 未发现公开 Java 方法、HTTP 端点或组件事件/props | D 可先实现本模块持久通知待办与失败重试协议 | E 幂等接收/查询处理结果的公开实现；不能声称已同步 |

“存在 HTTP 端点”和“存在可用于跨模块集成的公开 Java/前端入口”是两件事。D 不应通过复制 E 客户端实现、绕过根入口、模拟浏览器身份请求自己的后端或直接读取 E 存储来填补协议缺口。

## 2. 候选及正式保存协议

E 的 Java [AiToolsApi](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/AiToolsApi.java) 目前只有 `ChangeProposal getProposal(String taskId)`。[ChangeProposal](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/ChangeProposal.java) 字段为：

`taskId, baseVersionId, baseRevision, candidate: ResumeSnapshot, changes[], conflicts[]`。

查询并非无权限检查：当前实现经 [AiToolsService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/AiToolsService.java) 委托 `ChatService.accountProposal`，读取 A 当前账号，用 `USER:<userId>` 定位任务，要求会话属于该账号、具有 `accountId`、已经 `ENDED` 且有结果；过期会话由 `owned()` 拒绝。因此手动输入的 `LOCAL_USER_SUPPLIED` 会话候选不能经这个 Java 接口冒充正式模块候选。E 浏览器 HTTP `/proposals/{taskId}` 使用另一条会话所有者查询路径，可以返回本地手动来源候选；浏览器事件或响应不能替代 Java 可信读取。

与 D 的 [CandidateEnvelope v1](../../../../backend/src/main/java/com/jobassistant/modules/resume/api/v1/CandidateEnvelope.java) 的差异：

| D 需要的语义 | E 当前状态 | 适配边界 |
|---|---|---|
| 当前账号、目标简历、基准版本/修订 | Java 查询验证账号；候选非空时其旧结构含 `resumeId`；顶层没有 owner/resume | D 仍核对请求简历与已持久任务归属，不能信任浏览器透传 owner |
| 完整 `ResumeDocument` | 只有旧 `ResumeSnapshot.sections[].content/factIds` | 不得把字符串拆行“恢复”为可靠的 entry、bullet、日期、联系方式、照片与版式 |
| `InputBasis` 完整事实/目标冻结副本 | 旧候选仅携带修订及目标 ID，没有事实和完整目标 | 必须通过可信公开协议提供确切校验依据，不能另读“最新”资料冒充当时依据 |
| `contentSha256/profileSha256/targetSha256`、`validatorVersion/checkedAt/result` | `ChangeProposal` 全部缺失；`CopilotResult.checks` 只有段落级检查/引用 | `READY` 或空 conflicts 不能等价于完整 v1 校验通过 |
| `expiresAt` 与可确认/已确认/已放弃状态 | 到期时间在会话里，候选 DTO 不携带；E 结果是 `READY/BLOCKED` | D 需自己的任务截止时间及状态检查，并等待双方公开协议对齐 |
| BLOCKED 的候选 | E `candidate` 可为 null | 不能直接构造要求非空完整候选的 D envelope；作为阻塞结果显示 |
| 保存回执和放弃通知 | 无公开接收/查询能力 | D 正式保存必须先原子完成；通知失败只保留待重试状态，不能再创建版本或假报 E 已确认 |

D 当前 [getSnapshot](../../../../backend/src/main/java/com/jobassistant/modules/resume/service/MysqlResumeService.java) 会把 entries 的标题、副标题、时间和 bullets 拼成段落，事实 ID 合并到 section 级；不输出 header/contacts/layout/photo，也不输出逐 bullet 的 `MANUAL_UNVERIFIED`。该兼容投影适合旧界面阅读，不能无损逆转为 v1，也不能证明手动新增内容已经通过事实校验。没有 `basis` 的手工简历明确返回 `INPUT_BASIS_REQUIRED`。E 还要求 B 当前事实修订等于旧快照的 `profileRevision`；B 仍未提供真实已确认事实时，不能完成模块来源的真实对话。

建议双方交接的通知最小语义是：稳定事件 ID、E 任务 ID、D 简历/版本/修订、内容摘要、结果类型与保存时间；E 对同一事件重复接收返回同一确认，对同 ID 不同负载拒绝，并提供按事件/任务查询结果的入口。D 应把待通知事件和正式保存效果放在同一个事务内；重复确认返回已保存回执，即使 E 通知暂时失败。此段是待对齐协议要求，不代表 E 已实现。

## 3. 对话组件 props、事件和恢复行为

E 的 [前端根入口](../../../../frontend/src/modules/ai-tools/index.ts) 当前导出：

- `aitoolsRoutes`、`getModuleStatus`、`ChangeProposal` 类型。
- `CopilotStart/CopilotConversation/CopilotResult` 类型。
- `ScoreReport/ScoreDimension/ScoreSuggestion` 类型。
- `ResumeCopilotPanel`、`ResumeScorePanel`。

它没有导出 `startCopilot/getProposal/createScore/listScores/getScore/optimizeScore` 等 API 函数，也没有导出 photo 类型、函数或照片选择组件。

[ResumeCopilotPanel](../../../../frontend/src/modules/ai-tools/components/ResumeCopilotPanel.vue) 目前：

- props 只有可选 `resumeId/versionId`；emit 只有 `proposal(CopilotResult)`，没有 revision、目标、事实摘要、保存回执、放弃状态、conversation 变更或 score 报告事件。
- 将传入 ID 复制到本地 ref 时只读取一次；没有监听这两个 props 的变化。D 切换版本/修订时至少需要按完整上下文改变组件 key，但这不能单独解决下面的恢复问题。
- 挂载会读取固定 `sessionStorage` 键 `ai-tools.copilot.conversation` 并恢复对应会话；历史列表是账号级，未按 D 当前简历过滤。因此重新挂载仍可能展示另一份简历或旧修订的会话。D 不应将其中评分标为“当前工作台评分”，也不得按事件直接保存。
- `proposal` 仅在点击结束并得到响应时触发；恢复历史会话不重新发出该事件。可靠恢复应使用服务端任务查询协议，不能假定所有候选都一定出现一次且只出现一次事件。
- 发送消息使用稳定 `requestId`，失败重试保留 ID；结束操作在 E 后端沿用 taskId，已成功结束返回原结果。这是 E 自身对话幂等，不是 D 正式保存通知幂等。
- E 自己处理请求错误、用户外部处理同意、账号 epoch 清理。公开组件可保留这些交互；D 不应伪造会话、同意状态或把 `LOCAL_USER_SUPPLIED` 升格为 B 确认事实。

正式接入宜由 E 扩展受控模式：绑定 `resumeId/versionId/revision` 和目标/内容摘要，限定当前上下文的会话恢复，支持上下文变化后的旧结果标记，提供所需事件与保存通知反馈。D 外层仍必须进行服务端归属/基准检查。

## 4. 评分绑定、失效与建议回流

[ScoreModels.Report](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/ScoreModels.java) / [ScoreReport](../../../../frontend/src/modules/ai-tools/api/score.ts) 已包含：`id/conversationId/requestId/createdAt/expiresAt/source/resumeId/baseVersionId/baseRevision/profileRevision/target/targetStatus/contextHash/rubricVersion/model`，以及综合分、维度、岗位要求证据和建议。完整 `JobTarget` 包含 targetId/revision/title/sourceType/coreRequirements/bonusRequirements。这比只有 versionId 的评分更完整，不能误报为“E 没有修订或岗位绑定”。

当前 [ScoringService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/ScoringService.java) 的实际行为：

- `contextHash = SHA-256(UTF-8(payload))`。payload 由 E 的 `ObjectMapper` 序列化，包含旧 `resume`、`source`、规则版本、事实修订、完整已确认事实、完整 target；有 target 时还包含按顺序生成的 `r1/r2/...` 核心要求列表。
- 它不是 D `ContractDigests.sha256(ResumeDocument)`，也不是已公开冻结的跨语言 canonical 哈希协议。D 不能把两个 hash 直接相等比较，更不能省去 header/layout/photo 后宣称完整正文一致。
- 模块来源禁止浏览器传 `localTarget`，目标经 C `JobsApi` 读取并核对目标修订；保存、读取、列表及建议带入都会通过 `ensureFresh` 检查上下文和目标变化。E 的 `ChatService.scoringContext` 重新读取指定旧版本的 head，以及 B 当前事实，变化会返回 `STALE_CONTEXT/STALE_SCORE`。
- 对相同评分请求 ID 校验上下文 hash；成功重复请求返回已有报告。建议带入由 requestId 防重，创建独立会话并保存原评分/建议/目标来源，仍需之后生成候选与 D 确认，不能直接改正式简历。

仍需补齐：

1. Java `AiToolsApi` 没有评分查询/创建/当前性验证方法；DTO 存在不等于服务端公开能力存在。
2. 完整 v1 正文的 `contentSha256`，事实和目标摘要，以及明确的 hash 算法/version 尚未交接。D 应维护完整 `(resumeId, versionId, revision, targetId, targetRevision, contentHash, targetHash)` 基准，依据实际协议补事实 hash；失配、过期或未知绑定不能显示为当前评分。
3. D 恢复历史生成新版本或切换到别的版本时，旧版本本身可能没有变化。E 对旧版本的检查可以继续通过，但它只代表旧基准有效，不代表当前工作台基准有效。D 需要立即标旧评分过期，晚到响应只能归入其原基准。
4. [ResumeScorePanel](../../../../frontend/src/modules/ai-tools/components/ResumeScorePanel.vue) 仅 props `conversation/disabled/configured`，emit `optimize/busy`；监听 `conversation.id`，异步返回只比较这个 ID。没有当前 D revision/hash 输入、report 事件或 stale 状态；同一个 conversation 下 D 手动保存后，现有屏幕报告不会自动清除。需要 E 扩展或 D 侧新的公开协议包装，不能仅靠 mounted 组件宣称完成当前评分管理。
5. E 评分只接收 legacy 段落，完整 v1 的 header、联系方式、照片/版式不在质量评分输入。未确认手动内容的逐 bullet 标记也在兼容投影中丢失；后续 AI 仍必须对所有候选内容独立校验，不能从旧分数推导“事实已确认”。

## 5. 照片所有权、字节与历史稳定性

源码优先于旧 README 的历史描述：[PhotoController](../../../../backend/src/main/java/com/jobassistant/modules/aitools/web/PhotoController.java) 当前注册在 `local | mysql | account-test`，调用 A 的可信 `CurrentActor`，所有者为 `USER:<userId>`；不是仅匿名 local 会话。图片 HTTP 入口 `/api/ai-tools/photos/{id}/images/{original|preview|saved}` 在当前账号下调用所有权检查，原图是 JPEG，preview/saved 返回 PNG，使用 no-store。此处只审计源码，未运行照片服务验证。

[PhotoAsset](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/PhotoAsset.java) 只有 `id/createdAt/originalAvailable/preview/saved`；Variant 是宽高、背景、美颜和服装参数。缺少不可变输出 revision、SHA-256、明确 mediaType、可验证的资源所有者和字节长度。公开 Java API 没有“按可信账号读取已保存照片元数据/字节”的入口；D 不得调用 E 的内部 `PhotoService` 或读其存储路径。

[PhotoService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/PhotoService.java) 当前照片 ID 对应一组可变资源：再次 save 会 `REPLACE_EXISTING` 覆盖 `saved.png`，再次 generate 只替换预览；删除原图保留派生图，删除整组会删除全部。创建时与上传时清理超过创建时间 24 小时的组。前端 `photoImageUrl(..., revision)` 的 `v` 只是 URL 查询参数，后端没有解析为不可变修订；它不能用作历史内容标识。

因此保存 E 当前 assetId 或 URL 不能保证历史简历上的照片不被替换/过期删除。完整接入至少需要：

- E 公开仅访问用户已保存输出的选择/读取入口，可信 owner 校验不能由浏览器提供的 owner/hash 替代。
- 已保存输出的不可变 ID/revision、PNG mediaType、真实尺寸、字节上限、SHA-256；读取相同 revision/hash 得到同一字节，缺失时明确失败。
- 用户明确选择后 D 才应用；读取后再次验证字节摘要和图片格式/尺寸，保存完整引用并重新编译单页。移除照片也更新修订和导出快照。
- 历史资源策略二选一并共同冻结：E 长期保留被引用的不可变输出；或 E 通过可信接口向 D 交付可保存的标准 PNG 副本，由 D 按摘要保存并负责简历/账号删除清理。当前两者均未形成公开协议。

在这些条件到位前，可以链接 E 独立工具并显示照片插入依赖未就绪；不能用浏览器上传的任意 assetId、URL 或声明的 hash 绕过所有权，也不能创建默认可信照片提供者。

## 6. 本轮实现与验收边界

D 可以在自有目录实现完整候选预览/确认/放弃、服务器可信适配端口、通知待办、评分当前性管理与照片选择后的校验/快照/清理逻辑，并用明确标注的测试替身覆盖正反路径。真实 provider 缺失时要返回依赖不可用，保留查看、手动编辑和已保存导出能力。

真实 P5 验收仍依赖 E 提供以上公开协议并完成对齐，以及 B 真实确认事实和模型运行配置。不能把 E 页面本身存在、旧 DTO 能编译、测试替身 PASSED 或 D 单测通过写成“真实对话、完整候选事实校验、当前评分和照片集成已验收”。
