# E 简历对话闭环

> 2026-10-28 同步 A/C 后，API 已统一使用 A 的登录/CSRF 与账号所有者。原型匿名会话策略已撤销；真实账号写入需 MySQL；对话、评分与候选现已持久化，见 [持久化说明](persistence.md)。接口边界见 [同步记录](github-sync-20261028.md)。

页面：`http://127.0.0.1:5173/ai-tools`。本轮只修改 E 的目录，不增加公共依赖，不修改 A 的安全配置或 D 的正式简历。

## 已实现与边界

1. 开启会话时冻结简历版本、修订、事实修订及段落；后续讨论不修改基准。
2. DeepSeek 多轮讨论仅保留当前会话消息。发送失败不追加虚假回复；请求 ID 用于成功消息防重。
3. 用户结束后，提取需求、冲突和段落修改，另发一次独立事实审查请求。
4. 服务端检查事实 ID 必须存在且已确认、引用必须是对应事实原文片段；修改中的英文技能/名称和数字必须出现在关联事实中。其余语义由独立 AI 审查。
5. 任意需求冲突、无修改、证据不足或审查失败均不能成为 READY 候选。BLOCKED 结果的 `candidate` 为 null，仍返回需求、原因和校验记录；结构错误/网络错误返回明确失败并可重试。
6. READY 结果保留 `taskId/baseVersionId/baseRevision`，可预览对比、下载 JSON，或由父组件接收 `proposal` 事件。不会自动调用 D 保存。

这是基础事实一致性校验，不保证模型完全识别所有幻觉，也不能验证现实经历真伪。英文/数字检查较保守，未在事实中出现的合法翻译或表达也可能被拦截；可补充确认资料后新开会话，不能通过修改提示绕过事实库。

2026-11-02 扩展：正式简历读取/保存已由 D 实现；B 已提供结构化确认经历。会话新增冻结 `target`、`analysis` 与结构化经历。结束生成可 UPDATE 原段落或 ADD 一条已确认经历，不能删除条目；新增条目的标题、单位、时间、分类由 B 冻结资料取得。生成前后检查简历/事实/目标是否变化，拒绝陈旧结果。`analysis` 接口只使用已有核心要求及确认事实 ID，未掌握技能不能推荐为已有能力。

### 两种资料来源

- `LOCAL_USER_SUPPLIED`：本地页面手动输入一个简历段落和逐行事实，用户自行核对。页面和导出明确标注来源，不代表 B 已确认，不自动写入经历库。接口支持多个段落。
- `MODULE_SNAPSHOT`：只接受简历 ID 与版本 ID；服务端依次调用 A 的 `AccountApi.currentUser()`、D 的 `ResumeApi.getSnapshot()`、B 的 `ProfileApi.getConfirmedSnapshot()`。不接受浏览器提交的用户 ID。结束前重新读取版本与事实，变化则报 `STALE_CONTEXT`。A 账号已接入 MySQL；B/D 的事实与正式简历接口尚未就绪时，该入口仍明确返回 501，不能宣称正式工作台已完成联调。

D 的公开接口应在实现时检查简历归属；D 接收候选后仍需检查当前内容修订、事实修订、目标修订和任务幂等标识，再等待用户确认正式保存。本地手动候选不能直接视为正式工作台候选。现有 `AiToolsApi.getProposal(taskId)` 已接入可信账号作用域，只查询 MODULE_SNAPSHOT 结果，不向其他模块暴露手动会话候选；依赖模块未就绪时明确失败。

## DeepSeek 配置（密钥默认留空）

服务端使用 JDK HttpClient，无 SDK 和依赖变更。默认地址 `https://api.deepseek.com/chat/completions`，默认模型 `deepseek-flash`，禁用 thinking，使用 `response_format: json_object` 和 6000 输出 token 上限。对照 [官方 Chat Completions API](https://api-docs.deepseek.com/api/create-chat-completion/) 和 [JSON Output](https://api-docs.deepseek.com/guides/json_mode/) 实现。模型可通过环境变量覆盖；接口结构仍在服务端严格校验，JSON 模式不等于业务校验成功。

在启动后端的同一个 PowerShell 中配置：

```powershell
# 按当前要求留空：页面明确提示未配置，AI 请求返回 503 / AI_NOT_CONFIGURED
$env:DEEPSEEK_API_KEY = ''
$env:DEEPSEEK_MODEL = 'deepseek-flash'
# 此电脑的一键启动脚本；服务若已启动，需先停止再启动才会读取新的环境变量
& .\.tools\start-mysql-app.ps1
```

后续需要真实调用时在自己的终端设置非空密钥并重启后端，不写入前端、不提交到 Git。当前本机一键脚本按要求强制清空密钥；届时需调整该忽略的本地脚本，或向 A 的标准启动脚本传入数据库与模型环境变量。也可用 Spring 属性 `aitools.deepseek.api-key` / `aitools.deepseek.model` / `aitools.deepseek.timeout-seconds`（默认每次请求 60 秒，允许 1–120 秒）；结束阶段包含生成与审查两次请求。参考 `copilot.env.example`，该文件是示例，应用不会自动加载它。

浏览器只调用 E 的同源接口，不接触密钥。只有开启会话并明确勾选允许外部处理后才可发送本轮资料；当前实现发送冻结简历、已确认事实和本轮消息，不读取其他经历、照片或会话。默认不自动重试可能已被供应商执行的 AI 请求，避免重复计费；超时后手动重试可能产生额外供应商调用。

## 接口与状态

2026-11-02 D/E 采纳状态同步：读取正式简历会话 `GET /conversations/{id}` 时，通过 D 的公开 `ResumeApi.getProposalAdoption` 查询持久化回执，附加 `adoption`。`ADOPTED` 展示“已采纳所选修改”、正式版本号及历史版本入口；`NOT_ADOPTED` 才展示尚未保存与审核入口。简历删除或 D 接口不可用显示 `UNAVAILABLE`，不会误称尚未采纳。页面刷新、历史会话恢复、重新激活页面和“刷新采纳状态”均重新查询服务端；部分采纳不表示整个候选全部采纳。状态来源是 D 已提交的版本，不由浏览器伪造，也不重新调用 DeepSeek。

所有端点前缀 `/api/ai-tools/copilot`，在 `local`、`mysql` 与隔离测试模式注册，统一服从 A 的真实登录与 CSRF 策略，没有 E 匿名放行链。MySQL 模式按账号持久化，local 只作内存联调且不具备真实账号写入。

| 方法与路径 | 含义 |
|---|---|
| `GET /session` | 返回模型、是否配置、CSRF、storageMode、retentionDays（不返回密钥） |
| `GET /conversations` | 当前账号未过期的历史摘要；按创建时间倒序，不接受浏览器提供所有者 |
| `POST /conversations` | 开启并冻结上下文，必须 `externalProcessingConsent:true`；本地资料另需 `localConfirmed:true` |
| `GET /conversations/{id}` | 当前状态、基准、消息及结果，供刷新恢复 |
| `POST /conversations/{id}/messages` | `{requestId,content}`，最多 2000 字；成功的同一 ID/内容不重复追加 |
| `POST /conversations/{id}/end` | 结束本轮并生成、审查；重试沿用同一 taskId，成功重复结束返回同一结果 |
| `GET /proposals/{taskId}` | 当前账号的候选；其他账号统一 404 |
| `DELETE /conversations/{id}` | 删除本轮消息、资料与候选，并级联删除本轮评分与带入映射；处理中不允许删除 |

请求示例（使用虚构资料）：

```json
{
  "localConfirmed": true,
  "externalProcessingConsent": true,
  "localResume": {
    "resumeId": "local-r1", "versionId": "local-v1", "revision": "r1", "language": "zh-CN",
    "targetId": "", "targetRevision": "", "profileRevision": "p1",
    "sections": [{"sectionId":"s1","title":"课程项目","content":"负责前端页面开发。","factIds":["f1"]}]
  },
  "localFacts": {"profileId":"local-p1","revision":"p1","facts":[
    {"factId":"f1","module":"project","originalText":"负责前端页面开发。","confirmed":true}
  ]}
}
```

状态为 `OPEN → CHATTING → OPEN`；结束为 `ENDING → ENDED`，结果 `READY/BLOCKED`。失败 `END_FAILED` 可重试结束；已经结束后不能继续发送。处理中其他修改返回 409；`GET` 仍可查看处理状态。需求变更或事实补充请新开会话。浏览器 sessionStorage 只保存会话 ID，不持久保存简历或完整对话。

MySQL 模式将上下文、消息、成功请求标识、任务 ID、需求、事实校验、修改候选与评分写入 E 自有表，默认保留 30 天，每账号最多 50 个会话。重启/重新登录后可从页面历史继续查看；过期记录在下次创建会话时清理。local/默认测试存储仍为 2 小时内存模式、每账号最多 10 个会话。本轮消息与总字数限制不变；尚无后台任务队列和账号删除编排。详见 [持久化说明](persistence.md)。

## 组件接入

D 已通过 E 的公开入口引用 `ResumeCopilotPanel`。可提供 `resumeId`、`versionId`，监听 `proposal` 事件获得包含来源、检查与 ChangeProposal 的结果；组件不会代替 D 保存。当前工作台未传真实版本参数时，显示明确的本地手动入口。跨模块类型只从公开 `index.ts` 导入。

## 验证与待办

- 服务测试使用明确的 DeepSeek 响应夹具，验证正常候选、Vue/成果数字拦截、语义冲突、伪造引用、来源隔离、重复操作、失败恢复及版本失效。
- HTTP 测试验证真实空密钥不会返回假回复、会话隔离、CSRF、非 local 拒绝与未完成接口失败。
- 客户端测试通过本地回环测试服务核对 DeepSeek 请求格式、认证错误、429、供应商异常、空 JSON/截断及超时。
- 前端 API 测试验证消息 ID、CSRF、无密钥失败和 BLOCKED 空候选。
- 未调用真实 DeepSeek：密钥按要求留空，真实模型效果、用量和实网延迟仍待配置后验收。
- 评分已接入，并支持单项建议带入独立对话，详见 [scoring.md](scoring.md)。持久化和账号隔离现已完成；正式 B/D 资料接口与真实模型效果仍需后续联调。
# 2026-11-03 界面更新

优化工具作为独立页面，由工作台顶部入口携带 `resumeId` 与 `versionId`，预选已保存的简历版本。历史会话恢复仅接受匹配当前指定简历/版本的记录；结束后的建议仍交 D 审核保存。E 根入口公开 `loadCopilotReview` 供 D 读取会话，不跨模块导入内部 HTTP 文件。记录存储说明收进次级详情，主要操作按“选择简历与岗位 → 讨论并生成建议 → 审核保存”展示。模型配置、授权同意与事实校验仍有效。
