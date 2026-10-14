# A 账号权限接口草案

初稿日期：2026年10月10日。账号会话、游客身份、用户列表和禁用恢复已实现；游客资料接续、账号删除和未接入的跨模块能力仍供团队协商。设计依据见 [设计方案](./design.md)。当前真实接口以 [模块说明](./README.md) 为准，未接入的拟议路径不能视为可用接口。

## 1 通用规则

- 同源 `/api`，统一 `{ code, message, data }`，成功 code 使用 `OK`，错误使用对应非 2xx HTTP 状态。
- 注册、登录、退出、游客初始化及所有写请求携带 CSRF 头。会话和游客凭据只通过 HttpOnly Cookie，客户端不得提交可信身份或管理员角色。
- 业务任务受理返回 HTTP 202、`code=OK`、`data.state=PENDING`；这只表示任务已受理。
- 私有查询和任务每次验证所有者。非所有者查询统一返回 404；合法主体的角色不足返回 403。
- 账号用户名、密码、显示名称、任务错误摘要都有长度上限。拒绝未知写字段，尤其 role、userId、guestId 和状态注入。
- 所有例子使用虚构标识，不能直接作为生产请求或已实现接口测试。

## 2 账号与游客 HTTP

| 方法和路径 | 请求内容 | 成功返回 data | 身份要求 |
|---|---|---|---|
| `GET /api/account/csrf` | 无 | token、headerName | 匿名可获取，仅同源读取 |
| `GET /api/account/me` | 无 | kind、user 或 null、guestAvailable | 允许匿名，失效账号按规则报错 |
| `POST /api/account/guest-session` | 空对象 | guestAvailable、expiresAt | 匿名或有效游客；重复调用复用未过期空间 |
| `POST /api/account/register` | username、password | user、authenticated | 匿名；创建 STUDENT，建立会话 |
| `POST /api/account/login` | username、password | user、authenticated | 匿名；不把迁移捆绑进登录成功 |
| `POST /api/account/logout` | 空对象 | loggedOut | 当前会话；重复退出保持幂等 |

`me` 的匿名结果为 HTTP 200；前端不能因此推断网络失败也是匿名。受限业务接口没有用户会话时仍返回 401。`CurrentUser` 类型保持原样，匿名和游客使用外层 `kind` 表达。

成功登录示例，HTTP 200，响应通过 Set-Cookie 轮换会话：

```json
{
  "code": "OK",
  "message": "登录成功",
  "data": {
    "authenticated": true,
    "user": { "userId": "user_demo_1", "username": "student_demo", "role": "STUDENT" }
  }
}
```

没有登录时查询 me，HTTP 200：

```json
{
  "code": "OK",
  "message": "身份查询成功",
  "data": { "kind": "GUEST", "user": null, "guestAvailable": true }
}
```

注册返回 HTTP 201。若账号已创建但会话建立失败，保留注册结果，返回 `authenticated=false` 并提示登录，不能以通用失败诱导用户反复注册。后续登录成功仍需重新获取 CSRF 令牌。

## 3 登录接续 HTTP

| 方法和路径 | 请求内容 | 返回或行为 |
|---|---|---|
| `POST /api/account/flow-intents` | routeName、action、draftId、draftRevision、targetId、targetRevision | 校验当前主体对引用的访问权后创建 intentId 与 expiresAt |
| `GET /api/account/flow-intents/{intentId}` | 无 | 仅原主体或已绑定账号可读取的安全概要 |
| `POST /api/account/flow-intents/{intentId}/claim` | 空对象 | 登录后绑定游客来源或复用同账号既有绑定，返回稳定 transferId；USER intent 不走此接口 |
| `POST /api/account/transfers/{transferId}/inspect` | 空对象 | 调用 B 预检；inspectionState=READY 或 CONFLICT，有冲突时 409 |
| `POST /api/account/transfers/{transferId}/apply` | inspectionId、resolutionToken 或 null | 预检未过期且修订一致时受理；返回 202 与任务状态 |
| `GET /api/account/transfers/{transferId}` | 无 | 共享的 B 资料迁移 transferState、新引用、可执行操作 |
| `POST /api/account/transfers/{transferId}/retry` | 空对象 | 仅重试 B 迁移；若需要新选择则转入重新预检 |
| `POST /api/account/flow-intents/{intentId}/target-continuation` | expectedVersion | B 完成后幂等执行或重试该 intent 的 C 接续，返回 targetState/intentState；USER intent 可直接校验 |
| `PATCH /api/account/flow-intents/{intentId}/target` | targetId、targetRevision、expectedVersion | C 校验当前用户有权选择新目标后更新引用，增加 contextVersion；只重置当前 intent 的目标接续 |

创建 intent 时 routeName/action 只允许登记值，例如 `ResumeEditorPage` 与 `GENERATE_RESUME`。引用的所有权由 B/C 的公开接口验证，无法验证时返回依赖未就绪，不能照单保存为可信上下文。

登录前的 intent 不能作为 bearer token：首次认领需有效游客 Cookie；后续同源 intent 可由服务端 guest.bound_user_id 匹配的同一账号认领，无须再次出示已撤销 Cookie。绑定其他账号则拒绝，不能用复制的 intentId 领取资料。多个 intent 复用 B 的同一游客迁移任务，C 的目标状态和执行键按 intentId/contextVersion 独立保存。

GET intent 返回 intentState、transferState（USER intent 可为 null）、targetState 和 contextVersion。只有当前用户已登录、B 迁移已完成或不适用、当前目标已就绪时 intentState 才为 READY。C 的旧结果回写必须匹配 contextVersion，不能把旧目标覆盖到刚更新的目标上。

USER intent 只允许原 userId 重新登录后恢复，无须 claim 或资料迁移。会话过期且没有 intent 时，前端先在当前标签页暂存允许的路由及必要 ID；同一账号重新登录后再创建并校验 USER intent，身份不一致时清除暂存。登录恢复不重放上一次写请求。

`inspectionId`、`resolutionToken` 由 B 生成和验证，绑定来源、目标、修订及用户选择。无冲突可省略 resolutionToken；有冲突时不能由前端自行传 `force=true` 越过确认。A 不解释经历字段的合并规则。

冲突示例，HTTP 409。用户仍保持登录：

```json
{
  "code": "TRANSFER_CONFLICT",
  "message": "账号已有资料，请选择如何处理",
  "data": {
    "transferId": "transfer_demo_1",
    "transferState": "NEEDS_RESOLUTION",
    "inspectionState": "CONFLICT",
    "inspectionId": "inspection_demo_1",
    "conflictSummary": { "affectedSections": ["education", "projects"], "itemCount": 2 },
    "allowedActions": ["OPEN_PROFILE_RESOLUTION", "DEFER"]
  }
}
```

冲突明细与选择页面由 B 通过公开能力提供，A 展示接续状态并接收其 resolutionToken。用户保留账号原资料时，也必须由 B 明确返回保留结果与可用修订，不能由 A 伪造一次迁移成功。

如果 B 成功而 C 的目标已失效，该 intent 的 targetState 进入 `NEEDS_TARGET_SELECTION`，共享 transferState 仍是 COMPLETED。用户通过目标更新接口选择合法的新目标，再调用 target-continuation；不回滚 B，也不阻塞其他 intent。同一个私有目标被多个 intent 引用时，C 复用来源目标到当前用户的归属映射，避免重复复制。

未绑定 intent 的 30 分钟到期检查在确认访问主体之后进行。已绑定迁移任务独立持久化；若接续入口过期，同一用户可以新建 intent 复用已完成资料结果，并重新校验目标，不再次迁移经历。

## 4 用户管理 HTTP

普通管理员只管理学生；所有接口在服务端校验 ADMIN，不接受 UI 的角色判断作为授权。

| 方法和路径 | 请求内容 | 返回或行为 |
|---|---|---|
| `GET /api/admin/users` | query、status、page、size | 最小字段列表和分页信息；size 建议最大 100，排序采用允许值 |
| `PATCH /api/admin/users/{userId}/status` | status=ACTIVE 或 DISABLED、expectedVersion | 校验版本与目标角色，返回新状态和版本；禁止写 DELETING |
| `GET /api/admin/users/{userId}/deletion-preview` | 无 | 影响类别、可确认状态、expectedVersion；不返回私有正文 |
| `POST /api/admin/users/{userId}/deletion-jobs` | confirmationUsername、expectedVersion | 验证确认内容后创建任务，HTTP 202；重复受理复用任务 |
| `GET /api/admin/deletion-jobs/{jobId}` | 无 | 管理操作所需的任务和步骤概要 |
| `POST /api/admin/deletion-jobs/{jobId}/retry` | 空对象 | 仅重试失败或已接入的阻塞步骤，不重复完成步骤 |

状态修改使用版本检查，避免两个管理员先后启用/禁用时相互覆盖。重复删除的去重依据是服务端目标用户和任务唯一约束，不依赖按钮禁用。删除任务 ID 不赋予读取学生材料的权限。

部分清理失败示例，查询任务仍是 HTTP 200、`code=OK`；是否完成由 state 表达：

```json
{
  "code": "OK",
  "message": "删除任务尚未完成",
  "data": {
    "jobId": "delete_demo_1",
    "state": "RETRY_REQUIRED",
    "accountStatus": "DELETING",
    "steps": [
      { "module": "profile", "phase": "CLEANUP", "state": "COMPLETED" },
      { "module": "jobs", "phase": "CLEANUP", "state": "COMPLETED" },
      { "module": "resume", "phase": "CLEANUP", "state": "COMPLETED" },
      { "module": "aitools", "phase": "CLEANUP", "state": "RETRY_REQUIRED", "errorCode": "FILE_DELETE_FAILED" }
    ],
    "retryAllowed": true
  }
}
```

该示例省略已成功的准备步骤；后台真实响应应能查询完整阶段记录。错误摘要只说明失败类别，不包含文件私有路径、密钥或原始第三方响应。

## 5 错误码与前端动作

| HTTP | code | 前端动作 |
|---|---|---|
| 400 | `VALIDATION_FAILED` | 显示 data.fieldErrors；不回显密码输入值 |
| 401 | `INVALID_CREDENTIALS` | 登录表单提示用户名或密码错误 |
| 401 | `UNAUTHENTICATED` | 在受限流程保留合法上下文，再要求登录 |
| 403 | `FORBIDDEN` | 显示权限不足，不重复跳登录 |
| 403 | `ACCOUNT_DISABLED` | 清理身份和私有缓存，提示账号被禁用 |
| 403 | `ACCOUNT_DELETING` | 清理身份，说明账号处于删除流程 |
| 403 | `CSRF_INVALID` | 重新获取令牌，提示用户重试；不自动重放写操作 |
| 404 | `RESOURCE_NOT_FOUND` | 资源不存在或不属于当前主体 |
| 409 | `USERNAME_TAKEN` | 注册用户名字段报错 |
| 409 | `REVISION_CONFLICT` | 重新读取版本/预检，不覆盖新数据 |
| 409 | `TRANSFER_CONFLICT` | 保持登录，进入资料冲突处理 |
| 409 | `GUEST_ALREADY_BOUND` | 不允许绑定另一账号；不披露目标账号信息 |
| 410 | `FLOW_INTENT_EXPIRED` | 重新选择接续入口，已保存资料不删除 |
| 429 | `RATE_LIMITED` | 显示 data.retryAfterSeconds，与 Retry-After 响应头保持一致；不密集自动请求 |
| 501 | `NOT_IMPLEMENTED` | 当前 local/骨架未提供业务能力 |
| 503 | `DEPENDENCY_NOT_READY` | 保留任务，说明依赖模块未接入 |

未登录调用生成类受限接口，HTTP 401：

```json
{ "code": "UNAUTHENTICATED", "message": "请登录后继续", "data": null }
```

学生调用后台，HTTP 403：

```json
{ "code": "FORBIDDEN", "message": "当前账号无权执行此操作", "data": null }
```

已确认身份的账号被禁用，HTTP 403：

```json
{ "code": "ACCOUNT_DISABLED", "message": "账号已被禁用，请联系管理员", "data": null }
```

CSRF 过滤器可能先于业务鉴权拒绝请求；鉴权验收必须同时覆盖“携带有效 CSRF 的未登录请求”和“缺失/无效 CSRF”两种情况，不能将所有 403 归类为角色不足。

## 6 公开 Java 能力与交接

以下是能力名称草案，不是已存在的方法签名。DTO 放提供方的 `api` 包；调用方不得引用 service、repository 或内部实体。

| 提供方 | 当前已有 | 拟新增能力 | 关键语义 |
|---|---|---|---|
| A | `AccountApi.currentUser()` | 当前主体、校验账号可写、创建受控任务执行上下文 | 当前用户来自认证上下文；游客不是空 userId；未登录 currentUser 抛鉴权异常 |
| B | `ProfileApi.getConfirmedSnapshot(userId)` | 草稿访问校验、迁移预检、冲突选择、幂等迁移、准备删除、账号清理 | 保留确认状态；结果含事实和档案引用映射；不重复产生经历 |
| C | `JobsApi.getTarget(targetId)` | 目标归属与修订校验、游客目标接续、准备删除、账号清理 | 公共目标与私有目标分别处理；不清理公共岗位库 |
| D | `ResumeApi.getSnapshot(resumeId, versionId)` | 准备删除、账号清理 | 覆盖简历、版本、导出文件和进行中导出；接续后重新校验事实与目标 |
| E | `AiToolsApi.getProposal(taskId)` | 停止/隔离任务、准备删除、账号清理 | 覆盖对话、候选、评分、原照片、结果与迟到产物 |

迁移输入至少包括稳定 transferId、可信 sourceGuestId/targetUserId、预检标识及修订；目标用户 ID 由 A 生成的服务端上下文取得。结果至少包括状态、新档案引用、修订与可继续的动作。

删除分为 `PREPARE` 与 `CLEANUP` 两阶段。提供方收到稳定 deletionId 和目标用户的受控执行上下文，返回 `COMPLETED/IN_PROGRESS/RETRY_REQUIRED/BLOCKED_DEPENDENCY`、可重试信息和安全错误码。即使本模块没有该用户数据，也必须由实现进行检查后返回完成，不能用“接口缺失”当作无数据。

后台清理上下文由 A 通过已持久化且授权的删除任务生成，不能复用普通管理员身份去读取学生快照，也不能允许 HTTP 请求直接构造。各模块核对 deletionId 对应的目标与状态；即使原发起管理员退出，任务仍能在授权范围内继续。

服务调用顺序不等于绕过授权。已有以 userId 或资源 ID 查询的快照接口也需要检查当前主体和资源归属；不能因为参数来自另一个模块就允许任意用户读取。

## 7 前端公开能力与路由接入

| 能力 | 提供方 | 约定 |
|---|---|---|
| `useAccountSession()` | A | 暴露只读身份、初始化状态、登录/注册/退出；私有状态不由调用方赋值 |
| `ensureAuthenticated(intent)` | A | 已登录继续；游客保存可验证上下文后登录；原用户过期走同账号重新认证；失败显式返回原因 |
| 路由 meta `requiresAuth`、`roles` | A 定义，各模块填写 | 主路由统一守卫；未完成认证初始化前不渲染私有内容 |
| 草稿保存、事实冲突界面 | B | 返回已保存修订与 resolutionToken，A 不渲染或改写整个问卷模型 |
| 目标选择与校验 | C | 返回 targetId/revision 和合法显示名；更新失效目标 |
| 生成入口与上下文恢复 | D | 登录恢复后需用户点击继续；再次检查资源有效性 |
| AI/照片登录边界 | E 与 A | 对话必须登录，照片门槛单独冻结 |

现有公开类型保持兼容；新增会话状态可取 `LOADING/ANONYMOUS/GUEST/AUTHENTICATED/EXPIRED/DISABLED/ERROR`。迁移状态另行保存，避免“已登录但迁移失败”被显示为退出登录。

账号切换和退出时 A 发布前端状态变化，各模块清除上一账号的敏感缓存并停止旧请求。旧响应返回时需要比较会话代次，不能覆盖新账号的页面。跨标签页可广播失效事件，但广播不是可信登录凭据，收到后仍重新查询服务端身份。

## 8 接口落地顺序

先由 A 完成 me、CSRF、注册登录退出和可信主体，并提供虚构示例。随后与 B/C 确定迁移预检、事实修订、目标归属和冲突结果，再与 D 验证恢复入口；最后由全体冻结删除准备与清理接口。

未确认的接口不直接写入其他成员代码。新增契约采用向后兼容方式，必要的调用方调整由各负责人提交。真实联调记录应注明参与模块、数据库模式、成功和失败用例，不能用文档样例或测试替身冒充业务完成。
