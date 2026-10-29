# P5 集成接口与运行约束

本说明对应当前 D 模块的生产源码。D 已实现完整 v1 候选、评分、保存通知和照片快照的接收与管理流程；**仓库当前没有接入兼容这些端口的真实 E provider**。测试替身返回的候选、评分和非真人 PNG 只用于验证 D 的边界，不是 E 真实对话、模型质量或照片服务验收结果。E 现状与差异见 [dependencies.md](dependencies.md)。

## 1. 集成端口与当前界面

后端通过 D 公开的 [ResumeAiProvider](../../../../backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumeAiProvider.java) 和 [ResumePhotoProvider](../../../../backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumePhotoProvider.java) 接收可信服务端结果。适配器应使用双方约定的公开 API，不能调用 E 内部 service、读取 E 存储目录，或把浏览器传入的 owner、候选正文、校验结论当作可信证据。

| 端口 | 当前协议 | E 适配要求 |
|---|---|---|
| AI 能力 | `candidatesReady()/scoresReady()/notificationsReady()` | 分别报告真实可用性；没有实现时保持不可用 |
| 候选 | `candidate(taskId, Context, instruction)` | 同一 D taskId 启动或查询同一个 E 任务，返回完整 `CandidateEnvelope`；不能把旧段落快照拼接成已校验的完整正文 |
| 评分 | `score(taskId, Context)` | 返回与整个冻结 Context 精确绑定的报告；同 taskId 重试不得生成无关报告 |
| 保存通知 | `saved(eventId, ownerUserId, SaveReceipt)` | 按稳定 eventId 幂等接收；成功返回代表已接收，同事件不同负载应拒绝 |
| 照片 | `ready()/list(ownerUserId)/read(ownerUserId, assetId)` | 只列出并读取该账号有权使用的已保存输出，返回可信所有者、摘要、尺寸和 PNG 字节 |

`Context` 包含完整 `SavedResumeRevision` 和 `Binding`，由 D 从数据库取得并冻结。provider 调用运行在有界工作线程；E 适配器应使用明确传入的可信 owner/context，不能依赖请求线程的浏览器身份 `ThreadLocal`。候选事实校验依据是 `saved.basis.profile` 中的确认事实，岗位要求只用于相关性判断。

[编辑页](../../../../frontend/src/modules/resume/pages/ResumeEditorPage.vue) 实际挂载的是 D 的 [ResumeAiPanel](../../../../frontend/src/modules/resume/components/ResumeAiPanel.vue) 和 [ResumePhotoPanel](../../../../frontend/src/modules/resume/components/ResumePhotoPanel.vue)。前者提供优化要求输入、候选检查、评分、建议带入和确认反馈；**E 的旧 `ResumeCopilotPanel`、`ResumeScorePanel` 没有挂载**。旧组件不能完整绑定当前 revision、目标与内容摘要，也缺少正式保存回执协议，不能仅通过传入 resumeId/versionId 宣称集成完成。

候选和评分 taskId 分别写入编辑页 URL 的 `candidate`、`score` 查询参数，用于刷新后查询原任务。当前 D 的单次优化要求输入不等同于 E 多轮对话体验；真实对话恢复、评分建议发起真实 E 对话及端到端模型调用仍待联调。点击评分建议只把文字放入 D 的优化要求输入框，用户仍需显式发起候选、审阅并确认。

## 2. HTTP 接口与状态

以下路径基于 `/api/resume/v1`。JSON 响应沿用 `{code, message, data}`；PNG/PDF 文件接口直接返回二进制。所有访问使用 A 当前账号与所有权检查，写操作使用 A 会话及 CSRF 机制；浏览器不传 owner。请求字段由严格 DTO 解析，不能增加候选正文、客户端校验结论等字段。

| 方法与路径 | 请求/作用 |
|---|---|
| `GET /ai-capabilities` | 返回三个 provider 就绪标志、`legacyComponentsReady` 和 blockers；当前旧组件兼容标志为 false |
| `POST /resumes/{r}/candidates` | `{operationId, expectedVersionId, expectedRevision, message}`，创建或重放候选任务 |
| `GET /resumes/{r}/candidates/{t}` | 候选详情；PENDING 且基准仍当前时可以继续调用 provider 查询进度 |
| `POST /resumes/{r}/exports/candidates/{t}` | 无请求体；生成与候选任务绑定的临时 PDF |
| `GET /resumes/{r}/exports/{e}` | 查询 PDF 编译状态 |
| `GET /resumes/{r}/exports/{e}/file?download=false` | 读取候选临时 PDF；候选不允许 `download=true`，返回 `CANDIDATE_NOT_SAVED` |
| `POST /resumes/{r}/candidates/confirm` | **仅 `{taskId}`**；确认持久候选，返回正式保存回执 |
| `POST /resumes/{r}/candidates/abandon` | **仅 `{taskId}`**；放弃候选，不创建正式版本 |
| `POST /resumes/{r}/scores` | `{operationId, expectedVersionId, expectedRevision}`，创建或重放评分任务 |
| `GET /resumes/{r}/scores/{t}` | 评分详情；PENDING 可继续查询 provider |
| `GET /resumes/{r}/candidates/{t}/notification` | 查看正式保存通知的状态与尝试次数 |
| `POST /resumes/{r}/candidates/{t}/notification/retry` | 无请求体；只重试通知，不重做正式保存 |
| `GET /resumes/{r}/photo-options` | `{ready, items:[{assetId,label,sha256,widthPx,heightPx}]}` |
| `GET /resumes/{r}/photo-options/{a}/file?sha256={hash}` | 按明确选中的摘要预览 PNG，不写照片快照或正文 |
| `POST /resumes/{r}/photo` | `{operationId,expectedVersionId,expectedRevision,assetId,expectedSha256}`，显式应用照片 |

控制器依据：[AI](../../../../backend/src/main/java/com/jobassistant/modules/resume/web/ResumeAiController.java)、[确认/放弃](../../../../backend/src/main/java/com/jobassistant/modules/resume/web/ResumeWorkspaceController.java)、[导出](../../../../backend/src/main/java/com/jobassistant/modules/resume/web/ResumeExportController.java)、[照片](../../../../backend/src/main/java/com/jobassistant/modules/resume/web/ResumePhotoController.java)。

候选状态包括 `PENDING → READY/BLOCKED/FAILED`，以及确认后的 `CONFIRMED`、放弃后的 `ABANDONED`；查询还会将不再匹配当前基准的结果标为 `STALE`、到期结果标为 `EXPIRED`。只有仍当前、未到期、校验通过且无冲突的 READY 候选可确认。临时 PDF 和变化摘要供审阅，不构成保存行为。放弃会使候选失去确认资格并清理临时导出；当前 provider 没有放弃通知方法，不声称已通知 E。

新候选和评分都要求已保存的 `basis`，否则返回 `INPUT_BASIS_REQUIRED`；候选还拒绝包含 `MANUAL_UNVERIFIED` bullet 的基准，返回 `UNVERIFIED_MANUAL_CONTENT`。评分可以评价具有 basis 的手工内容，但分数不是事实已确认的证明。新请求先验证 provider 就绪；缺失时不会创建模拟成功任务。

`operationId` 是一次业务请求的幂等键：网络结果不明时保留原 ID 和完全相同的请求重试，返回原 taskId；同 ID 改变负载返回 `IDEMPOTENCY_CONFLICT`。已明确 FAILED 的任务不会因重放原请求变为新的尝试；用户发起新尝试应使用新 ID。确认/放弃直接用已持久 taskId 定位，不接收浏览器重新提交的候选或新的基准。

## 3. 评分绑定与过期

[AiCollaborationModels.Binding](../../../../backend/src/main/java/com/jobassistant/modules/resume/api/v1/AiCollaborationModels.java) 的完整字段为：

```text
ownerUserId, resumeId, versionId, revision, contentSha256,
profileRevision, profileSha256, targetId, targetRevision, targetSha256
```

三个摘要分别由 D `ContractDigests.sha256` 对完整 document、冻结 profile、冻结 target 计算。E 旧报告的 `contextHash` 不是这些摘要的替代品。服务端接收 READY 报告时要求整个 binding 等于请求冻结值，报告不得来自未来、不得已过期；报告包含 overall、维度、建议、rubricVersion、createdAt、expiresAt。不能用同版本不同修订、另一岗位或只有旧段落内容的评分覆盖当前结果。

D 后端以当前 version/revision 判断报告当前性；工作台另以 dirty/saving 状态阻止新操作和旧结果作为当前评分。手工输入一旦产生未保存修改，已有评分标旧；切换修订、恢复历史或异步请求晚到也不能覆盖新上下文。前端核对身份、版本修订、事实修订和目标标识并要求摘要存在；**摘要的精确一致性由服务端校验，前端没有重新计算正文摘要**。详见 [评分控制器](../../../../frontend/src/modules/resume/editor/ai.ts)。

此处绑定的是保存时冻结的事实与目标，不等于重新检查 B/C 最新状态。若 E 要检查最新事实或岗位变化，需要公开协议继续对齐，不能把旧 E `ensureFresh` 与 D 的冻结 binding 混为同一保证。

## 4. 正式保存与通知分离

[MysqlResumeService](../../../../backend/src/main/java/com/jobassistant/modules/resume/service/MysqlResumeService.java) 在同一数据库事务中完成：锁定简历与候选、核对账号/基准/有效期、创建 AI_CONFIRMED 新版本、标记候选 CONFIRMED、保存幂等回执、插入 outbox。事务失败时这些效果共同回滚。相同 taskId 再次确认返回第一次保存回执，不再创建版本；之后手工保存不会把这个回执改成另一个结果。

[ResumeAiRepository](../../../../backend/src/main/java/com/jobassistant/modules/resume/repository/ResumeAiRepository.java) 的通知事件 ID 为 `saved:` 加 taskId 的 D 摘要，且 taskId 唯一。通知负载为 `SaveReceipt(taskId,resumeId,versionId,revision,contentSha256,savedAt)`，owner 作为可信独立参数传入。状态只有 `PENDING/SENT`；通知失败保留 PENDING 与错误、尝试次数，正文成功不会被撤销。

投递采用 **at-least-once（至少一次）**：例如 E 已接收、D 尚未记录 SENT 时进程退出，恢复后会再次投递同一 eventId。因此 E 必须按 eventId 去重；这不代表通知只执行一次。D 的正式版本依靠独立保存回执幂等，通知重试不会重复创建版本。后台在启动 10 秒后扫描待办，此后每轮结束再等 10 秒，每批最多 20 条；用户也可以单独重试通知。provider 未就绪不会假报 SENT。

界面明确分别显示“正文已保存”和“通知尚未完成”；确认后提供载入已保存结果按钮，不自动覆盖用户正在输入的文本。

## 5. 照片精确选择与历史快照

照片列表不自动选中或写入。用户明确选中 `Choice.assetId + sha256` 后，预览必须带该 sha256，应用必须带相同 `expectedSha256`。E 即使保留同一个 assetId、替换了对应图片，D 也返回 `409 PHOTO_CHANGED`，要求重新选择并预览；不能静默应用用户没有看到的新图。

[ResumePhotoService](../../../../backend/src/main/java/com/jobassistant/modules/resume/service/ResumePhotoService.java) 核对 provider 返回的可信 owner 和 assetId，并用 [PhotoBytes](../../../../backend/src/main/java/com/jobassistant/modules/resume/service/render/PhotoBytes.java) 验证真实字节：SHA-256、声明尺寸、PNG 块 CRC 与解压结构、32–2048 像素范围、文件不超过 2 MiB。接受标准非交错 8-bit RGB/RGBA PNG，元数据或不支持结构不会被盲目转存；格式不合格返回 `422 INVALID_PHOTO`。仅浏览器声明摘要、外链 URL 或任意文件路径都不能代替可信字节接口。

应用在事务中再次锁定当前简历并检查 expectedVersionId/expectedRevision，冻结私有字节后在**同一 version 下增加 revision**。并发手工保存使基准变化时返回 `REVISION_CONFLICT`，不会留下孤立快照或覆盖新正文。已成功的相同 operationId 重试先读取旧回执，即使 E 此时不可用，也不重新读取源图。

私有快照按 `(resumeId, assetId, sha256)` 保存，PDF 从 D 快照读取字节。外部同 ID 被改图或删除不改变历史简历；复制简历会把引用照片的私有字节复制到新简历范围。手工保存 `document.photo = null` 可移除当前照片并新增修订，历史修订仍能渲染原图；普通手工保存不允许新增未经照片流程验证的引用。删除简历或账号时清理对应快照、AI 请求和通知待办。PNG/PDF 响应使用 private/no-store，照片另带 nosniff。

[PhotoCallGate](../../../../backend/src/main/java/com/jobassistant/modules/resume/service/PhotoCallGate.java) 按 owner/resume 跟踪完整照片调用：既等待 provider 真正退出，也等待服务调用方结束对返回字节的处理。简历删除提交后取消该简历的照片调用；账号删除 PREPARE/CLEANUP 会取消该账号调用，仍有处理未结束时返回 `IN_PROGRESS`。取消同时封住新的注册入口，已通过早先所有权读取但尚未注册的请求也不能穿过删除。provider 忽略线程中断时，不提前释放容量或宣告账号清理完成；完成后的 gate 不继续保存图片结果。

## 6. 可复现调用顺序

在已登录的同源开发页面控制台执行下面的辅助函数；不输出或复制认证令牌。服务须运行 mysql profile，`rid` 替换为当前账号已保存的真实简历 ID。成功路径还要求部署兼容 provider；当前仓库默认应看到能力未就绪，不能将以下示例当成真实 E 成功回执。

```js
const csrf = (await (await fetch('/api/account/csrf', {
  credentials: 'same-origin'
})).json()).data;
async function api(path, method = 'GET', body) {
  const response = await fetch('/api/resume/v1' + path, {
    method, credentials: 'same-origin',
    headers: method === 'GET' ? {} : {
      'Content-Type': 'application/json', [csrf.headerName]: csrf.token
    },
    ...(body === undefined ? {} : { body: JSON.stringify(body) })
  });
  const result = await response.json();
  if (!response.ok) throw new Error(`${response.status} ${result.code}`);
  return result.data;
}
const rid = '替换为当前账号的简历ID';
const basePath = '/resumes/' + encodeURIComponent(rid);
const capabilities = await api('/ai-capabilities');
const saved = (await api(basePath)).content;
if (!saved) throw new Error('先保存正文');
const baseline = {
  expectedVersionId: saved.versionId, expectedRevision: saved.revision
};
```

候选创建与查询（仅在 candidatesReady 且 basis/确认事实合格时执行）：

```js
const candidateRequest = {
  operationId: crypto.randomUUID(), ...baseline,
  message: '精简已有项目描述，保留已确认事实，不新增技术或指标。'
};
const candidate = await api(basePath + '/candidates', 'POST', candidateRequest);
// 网络结果不明时重发同一个 candidateRequest；不要重新生成 operationId。
const taskPath = basePath + '/candidates/' + encodeURIComponent(candidate.taskId);
const detail = await api(taskPath);
// PENDING 时稍后继续查询；READY/BLOCKED 可审阅，只有 READY 可确认。
const temporaryPdf = await api(basePath + '/exports/candidates/' +
  encodeURIComponent(candidate.taskId), 'POST');
const pdfStatus = await api(basePath + '/exports/' + temporaryPdf.exportId);
// 编译成功后以同一会话访问：
const previewUrl = '/api/resume/v1' + basePath + '/exports/' +
  encodeURIComponent(temporaryPdf.exportId) + '/file?download=false';
```

审阅后在以下两个操作中选择一个；不要先确认再放弃同一任务：

```js
const receipt = await api(basePath + '/candidates/confirm', 'POST', {
  taskId: candidate.taskId
});
const notification = await api(taskPath + '/notification');
// 仅在通知仍待完成时重试，不重新创建候选或版本：
await api(taskPath + '/notification/retry', 'POST');

// 或者放弃尚未确认的候选：
// await api(basePath + '/candidates/abandon', 'POST', { taskId: candidate.taskId });
```

评分使用调用时重新读取的已保存基准，避免沿用确认候选之前的 revision：

```js
const current = (await api(basePath)).content;
const scoreRequest = {
  operationId: crypto.randomUUID(),
  expectedVersionId: current.versionId, expectedRevision: current.revision
};
const score = await api(basePath + '/scores', 'POST', scoreRequest);
const scoreDetail = await api(basePath + '/scores/' + encodeURIComponent(score.taskId));
```

照片应用必须在真实选择与预览后执行。以下 `assetId` 应来自用户明确选中的列表项，不要默认应用第一张照片：

```js
const options = await api(basePath + '/photo-options');
const choice = options.items.find(x => x.assetId === '替换为用户明确选中的assetId');
if (!options.ready || !choice) throw new Error('照片未就绪或尚未选择');
const photoPreviewUrl = '/api/resume/v1' + basePath + '/photo-options/' +
  encodeURIComponent(choice.assetId) + '/file?sha256=' + encodeURIComponent(choice.sha256);
// 先用当前登录会话访问 photoPreviewUrl 并查看图片，再显式执行下列应用。
const photoBase = (await api(basePath)).content;
const photoRequest = {
  operationId: crypto.randomUUID(),
  expectedVersionId: photoBase.versionId, expectedRevision: photoBase.revision,
  assetId: choice.assetId, expectedSha256: choice.sha256
};
const photoReceipt = await api(basePath + '/photo', 'POST', photoRequest);
// 结果不明时重发完全相同的 photoRequest；PHOTO_CHANGED 则重新选图和预览。
```

## 7. 配置、迁移与剩余联调

`resume.ai.timeout-seconds` 默认为 **15**，允许 **1..60**，越界启动失败。候选、评分和通知共享 AI 调用池的 **2 个工作线程 + 4 个排队位置**；超时或繁忙明确失败，未完成调用不能提前释放占用而不断堆积任务。照片使用独立的 **2 个工作线程 + 4 个排队位置**，每次 provider 调用等待上限固定 **10 秒**，当前没有照片超时配置项。详情 GET 可能推进 PENDING 任务，因此也可能等待 provider 调用，不应当作无限频率的廉价轮询。

provider 缺失/未就绪、超时或响应无效时不制造候选、评分或图片成功结果。相关错误包括 `AI_DEPENDENCY_NOT_READY`、`AI_BUSY`、`AI_TIMEOUT`、`AI_INVALID_RESPONSE`、`PHOTO_DEPENDENCY_NOT_READY`、`PHOTO_TIMEOUT`；照片池满使用 `BUSY`。这些能力不要求手工编辑、历史查看和已保存 PDF 导出等待 E 恢复。前端 dirty/saving 时阻止候选确认、新评分和照片应用，晚到响应也不能覆盖本地输入。

P5 新增 Flyway 迁移：

- [V202610291000004__resume_ai_collaboration.sql](../../../../backend/src/main/resources/db/migration/resume/V202610291000004__resume_ai_collaboration.sql)：`resume_ai_request`、`resume_ai_outbox` 两张表。
- [V202610291001004__resume_photo_snapshots.sql](../../../../backend/src/main/resources/db/migration/resume/V202610291001004__resume_photo_snapshots.sql)：`resume_photo_snapshot` 一张表。

D 累计 **10 张表**：原 P2 的 document/version/revision/operation/task 五张，加 P3 export、P4 generation、P5 的三张。新迁移在 mysql profile 的既有 Flyway 流程中执行，不修改历史迁移或 E 表。

仍待 E 提供并联调：完整 v1 候选及全字段事实校验、完整 binding 的评分、稳定 eventId 保存通知去重、可信照片 owner/摘要/字节交付，以及兼容当前上下文的真实多轮对话组件。D 不会直接挂载旧组件后补猜字段；当前前端按真实能力开放入口。验收记录必须区分 D 协议/持久化/渲染测试、测试 provider 回路与真实 E 端到端运行，本文不声明后者已通过。
