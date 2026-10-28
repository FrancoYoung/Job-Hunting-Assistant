# A 账号权限 HTTP 契约与接入状态

初稿：2026年10月10日；更新：2026年10月14日。文件名沿用初稿，但下列 A HTTP 路径、DTO 与状态已实现。B/C 接续业务及四模块删除参加者尚未接入；其业务处理、备份和照片政策仍需负责人冻结。实现入口见 [模块说明](./README.md)，SPI 义务见 [编排交接](./orchestration-handoff.md)。

## 1 通用规则

- 同源 `/api`，响应 `{code,message,data}`；成功 code 为 `OK`，错误为对应非 2xx HTTP 状态。
- 所有写请求携带 CSRF。身份来自服务端 Cookie/安全上下文；请求不能指定可信 userId、guestId、role、状态或租约。
- 201 表示创建。202 不保证 `data.state=PENDING`，也不等于业务完成：P3 会在请求内调用参加者并返回其当前状态；P4 由 worker 异步推进。
- 私有接续资源验证当前主体，越权统一 404；登录学生无管理员权限时 403，匿名/游客进入要求用户的路径时 401。
- 下列 ID、修订是非空、不超过 128 字符的业务引用，不能包含控制字符；A 产生的 intent/transfer/job ID 为 UUID。resolutionToken 不超过 512 字符，不写 URL 或响应。
- 写 DTO 拒绝未知字段。示例均为虚构元数据，不代表真实用户、已接入的 B/C 或已删除的数据。

## 2 账号和游客

| 方法/路径 | 请求 | 成功 data / HTTP |
|---|---|---|
| GET `/api/account/csrf` | 无 | `{token,headerName}` / 200 |
| GET `/api/account/me` | 无 | `{kind,user,guestAvailable}` / 200；kind 为 ANONYMOUS/GUEST/USER |
| POST `/api/account/guest-session` | `{}` | `{guestAvailable:true,expiresAt}` / 200 |
| POST `/api/account/register` | `{username,password}` | `{user,authenticated}` / 201 |
| POST `/api/account/login` | `{username,password}` | `{user,authenticated}` / 200 |
| POST `/api/account/logout` | `{}` | `{loggedOut:true}` / 200；撤销游客凭据并清登录会话 |

`user` 为 null 或 `{userId,username,role}`。USER 优先于 GUEST，仍可能 `guestAvailable=true`；me 不返回 guestId 或凭据。匿名 me 的 200 不意味着网络故障也可当作匿名。注册只创建 STUDENT；账号已持久化但会话失败仍为 201、authenticated=false，用户改为登录。

## 3 P3 登录接续

能力路径公开；创建/读取 intent 要求有效 GUEST 或 USER，其余接续写入及 transfer 查询要求 USER。

| 方法/路径 | 请求 | 成功 data / 行为 |
|---|---|---|
| GET `/api/account/continuation/capabilities` | 无 | `{profileReady,targetReady,ready}` / 200 |
| POST `/api/account/flow-intents` | routeName、action、draftId、draftRevision、targetId、targetRevision | IntentView / 201；B/C 验证引用后才保存 |
| GET `/api/account/flow-intents/{id}` | 无 | IntentView / 200；过期入口的 intentState=EXPIRED |
| POST `/api/account/flow-intents/{id}/claim` | `{}` | IntentView / 200；绑定游客并复用稳定 transferId；已有 USER intent 幂等返回 |
| POST `/api/account/transfers/{id}/inspect` | `{}` | TransferView / 200；CONFLICT 为 409 TRANSFER_CONFLICT，STALE 为 409 REVISION_CONFLICT |
| POST `/api/account/transfers/{id}/apply` | inspectionId、可空 resolutionToken | TransferView / 202；没有默认覆盖 |
| GET `/api/account/transfers/{id}` | 无 | TransferView / 200 |
| POST `/api/account/transfers/{id}/retry` | `{}` | TransferView / 202；按当前状态重新预检或用同 transferId 查询/推进 |
| POST `/api/account/flow-intents/{id}/target-continuation` | expectedVersion | IntentView / 202；访客来源须先完成共享资料迁移 |
| PATCH `/api/account/flow-intents/{id}/target` | targetId、targetRevision、expectedVersion | IntentView / 200；验证新目标后增加 contextVersion |

当前 routeName 仅 `ResumeEditorPage`，action 仅 `GENERATE_RESUME`。客户端不传任意 returnTo。readyRoute 仅为 `{name:"ResumeEditorPage",query:{intentId}}`，且仅 READY 时返回；恢复不生成简历或重放写请求。

更新目标要求 intent 已属于当前 USER。尚未认领的游客入口先返回 409 `INTENT_NOT_CLAIMED`，不调用 C 或修改来源；必须先完成 claim。C 校验完成后，A 在锁定 intent 的事务中再次核对所有者，不能使用旧的请求授权修改已归他人的入口。

Capabilities 的 profileReady/targetReady 表示各自恰有一个 SPI Bean，ready 还要求 A 持久化和事务可用；它不证明真实业务正确。缺 B/C 时创建返回 503 DEPENDENCY_NOT_READY，不保存未经验证的 intent；认领前缺参加者不消耗游客凭据。已有 transfer/target 后遇参加者缺失可以记录 BLOCKED_DEPENDENCY 并返回 503，不登出用户。

P3 为同步有界调用：默认每次参加者等待 15000 ms，4 个线程、32 个排队位置，超时/拥塞为 503。HTTP 操作可能包含多个依次进行的验证调用。A 的执行租约为 60 秒，不在远端调用期间持有数据库事务；超时重试使用原操作 ID，B/C 必须实现持久幂等。A 没有 P3 定时迁移 worker。B 返回 RUNNING 表示 B 自己仍在处理，不能显示资料已完成。

### DTO

IntentView 字段：

`intentId, intentState, transferId, transferState, targetState, contextVersion, expiresAt, routeName, action, draftId, draftRevision, targetId, targetRevision, targetDisplayName, profileId, profileRevision, readyRoute`。

transferId/transferState 在 USER 来源可为 null；USER 来源即使整体 READY，profileId/profileRevision 也可以为 null，因为没有执行游客资料迁移。D 应通过 B 的公开能力按已验证的 draftId/draftRevision 读取并确认事实，不把 draftId 当作 profileId。只有整体 intentState=READY 时，HTTP targetId/revision/displayName 才使用 C 已验证的最终结果；不能仅凭 targetState=READY 进入生成。readyRoute 未整体就绪时为 null。响应不含 sourceGuestId、目标账号 ID、resolutionToken 或租约 token。

TransferView 字段：

`transferId, transferState, inspectionState, inspectionId, inspectionExpiresAt, conflictSummary, allowedActions, profileId, profileRevision, retryAllowed, attemptCount, errorCode`。

conflictSummary 为 null 或 `{affectedSections:string[],itemCount:number}`，不包含经历正文。CONFLICT 的 allowedActions 为 OPEN_PROFILE_RESOLUTION、DEFER；其他预检状态为 REINSPECT。这些值描述可执行方向，不是另一个 HTTP API。冲突选择页由 B 实现，A 不制造 resolutionToken。retryAllowed 不允许绕过尚未处理的冲突。

| 字段 | 实际状态 |
|---|---|
| intentState | WAITING_LOGIN、WAITING_PROFILE、WAITING_TARGET、READY、EXPIRED |
| transferState | PENDING、CHECKING、NEEDS_RESOLUTION、READY、RUNNING、COMPLETED、RETRY_REQUIRED、BLOCKED_DEPENDENCY、CANCELLED |
| inspectionState | null、READY、CONFLICT、STALE |
| targetState | PENDING、RUNNING、READY、NEEDS_TARGET_SELECTION、RETRY_REQUIRED、BLOCKED_DEPENDENCY、CANCELLED |

所有 intent 的有效期为创建后 30 分钟；读取过期入口返回 EXPIRED，需要有效期的认领/目标变更/续接操作返回 410。已绑定 transfer 可由同用户独立查询，intent 过期不删除业务资料。target RUNNING 的租约过期在视图中为 RETRY_REQUIRED；transfer 的旧 RUNNING/CHECKING 状态可保留，并以 retryAllowed 和 LEASE_EXPIRED 指明可恢复。

同一游客共享一次 B transfer；同源多 intent 各有 C 目标状态。已绑定同账号可认领其他同源 intent，不依赖已撤销的 Cookie；另一个账号不可领取。已有共享 transfer 与当前 intent 的 draftId/revision 不一致时 409，不能静默迁移另一份资料。B 已完成而 C 目标失效时，保留 B 结果，重新选择目标后只推进该 intent 的 C 续接。

## 4 账号管理和 P4 删除

下列路径要求 ADMIN。普通管理员仅管理 STUDENT，不能禁用/删除自身或其他管理员；管理员没有浏览学生私有材料的权限。

| 方法/路径 | 请求 | 成功 data / HTTP |
|---|---|---|
| GET `/api/admin/users` | query、status、page=1、size=20 | `{items:AdminUserSummary[],page,size,total}` / 200 |
| PATCH `/api/admin/users/{id}/status` | status=ACTIVE/DISABLED、expectedVersion | AdminUserSummary / 200 |
| GET `/api/admin/users/{id}/deletion-preview` | 无 | DeletionPreview / 200；依赖缺失也以 canDelete=false 表达 |
| POST `/api/admin/users/{id}/deletion-jobs` | confirmationUsername、expectedVersion | DeletionJobView / 202 |
| GET `/api/admin/deletion-jobs` | page=1、size=20 | `{items:DeletionJobView[],page,size,total}` / 200 |
| GET `/api/admin/deletion-jobs/{id}` | 无 | DeletionJobView / 200 |
| POST `/api/admin/deletion-jobs/{id}/retry` | `{}` | DeletionJobView / 202 |

分页 page 从 1 开始，size 1–100。用户列表 query 最多 32 个用户名允许字符，下划线为普通字符；status 可空或 ACTIVE/DISABLED/DELETING/DELETED。任务列表仅支持 page/size。

AdminUserSummary 恰为 `{userId,username,role,status,createdAt,rowVersion}`；DELETED 的 username 为 `""`。状态写入同状态且当前版本一致时幂等，实际变化递增会话和行版本；DELETING/DELETED 状态不可恢复，旧版本 409 REVISION_CONFLICT。

DeletionPreview：`user, expectedVersion, dependencies, canDelete, blockReason, impactCategories, existingJobId`。dependencies 固定四业务模块 profile/jobs/resume/aitools，加 account 引用清理能力，条目 `{module,ready}`。existingJobId 可空；blockReason 可空、DEPENDENCY_NOT_READY 或 ACCOUNT_STATE_CONFLICT。

影响类别为固定代码：ACCOUNT_CREDENTIALS、GUEST_AND_FLOW_REFERENCES、PROFILE_DATA_AND_UPLOADS、PRIVATE_JOB_TARGETS、RESUMES_VERSIONS_EXPORTS、AI_CHATS_AND_PHOTOS。预览不返回私有内容、文件地址或虚假的数据数量。

首次受理精确匹配当前用户名和 rowVersion。任一参加者缺失或未 ready 时返回 503 DEPENDENCY_NOT_READY，不修改目标状态、不创建任务；通过后短事务置 DELETING、递增 authVersion/rowVersion，并与唯一任务、8 步和审计一起保存。同一目标重复受理复用已有任务，不再创建第二次删除；该幂等返回可用于已清空旧用户名的墓碑。

DeletionJobView：`jobId, targetUserId, state, accountStatus, steps, retryAllowed, createdAt, completedAt, errorCode`。不保存或返回 targetUsername，目标以不透明用户 ID 区分，旧用户名重用不会让旧任务影响新账号。

StepView：`module, phase, state, attemptCount, errorCode, retryAllowed, nextRetryAt`。每个任务恰有四模块 × PREPARE/CLEANUP 八步；公开步骤中没有 account/FINALIZE 行，A 的最后清理以顶层 FINALIZING 表示。

| 层次 | 实际状态 |
|---|---|
| job.state | PENDING、PREPARING、CLEANING、FINALIZING、RETRY_REQUIRED、BLOCKED_DEPENDENCY、COMPLETED |
| step.state | PENDING、RUNNING、IN_PROGRESS、COMPLETED、RETRY_REQUIRED、BLOCKED_DEPENDENCY |
| step.phase | PREPARE、CLEANUP |

四个 PREPARE 全部完成后才调用 CLEANUP。准备完成要求异步工作已停止或被可靠隔离；只发取消请求不是完成。失败、超时、IN_PROGRESS、缺依赖都不算清理成功。自动重试次数有上限，手动重试只重新安排可重试失败/阻塞步骤；已完成步骤不重放，A 最终清理失败只重试最终清理。

仅 COMPLETED 且 accountStatus=DELETED、completedAt 非空、8 步均完成时显示已删除；202、PREPARING、CLEANING、FINALIZING 都不表示完成。完成范围为已接入参加者确认的业务数据和 A 身份/引用；备份、日志、墓碑保留期仍待冻结。

## 5 错误与客户端动作

| HTTP | code | 客户端动作 |
|---|---|---|
| 400 | VALIDATION_FAILED | 显示安全字段提示，不回显密码；fieldErrors 可空 |
| 401 | INVALID_CREDENTIALS | 登录表单提示用户名或密码错误 |
| 401 | UNAUTHENTICATED / SESSION_EXPIRED | 重新认证；保留合法入口，不自动重放写操作 |
| 403 | FORBIDDEN / ACCOUNT_DISABLED / ACCOUNT_DELETING / ACCOUNT_NOT_WRITABLE | 明确显示角色或账号受限，不尝试绕过 |
| 403 | CSRF_INVALID | 刷新令牌，用户手动重试 |
| 403 | DELETION_CONTEXT_INVALID | 服务端参加者丢弃无效/过期执行 grant，不能提交写入 |
| 404 | RESOURCE_NOT_FOUND | 不存在或不属于当前主体 |
| 409 | USERNAME_TAKEN | 修改注册用户名 |
| 409 | REVISION_CONFLICT / TASK_STATE_CHANGED | 重新读取预检/版本/状态 |
| 409 | TRANSFER_CONFLICT / PROFILE_NOT_READY | 在 B 处理冲突或等待资料就绪 |
| 409 | INTENT_NOT_CLAIMED | 先认领当前游客接续入口，再更换岗位 |
| 403 | GUEST_NOT_WRITABLE | 游客已绑定、撤销或过期；停止旧游客任务写入，重新查询身份 |
| 409 | ACCOUNT_STATE_CONFLICT / DELETION_NOT_RETRYABLE | 不受理当前删除/重试，先查询状态 |
| 410 | FLOW_INTENT_EXPIRED | 重新从合法引用建立入口；已保存资料不删除 |
| 413 | REQUEST_TOO_LARGE | 缩小注册/登录请求 |
| 429 | RATE_LIMITED | 遵守 Retry-After 与 data.retryAfterSeconds |
| 501 | NOT_IMPLEMENTED | 当前持久化模式或业务能力未提供 |
| 503 | DEPENDENCY_NOT_READY | 保留登录态；不假定迁移/删除成功 |
| 503 | PARTICIPANT_TIMEOUT / PARTICIPANT_BUSY / PARTICIPANT_FAILED | P3 有界调用未完成，使用稳定操作 ID 与最新状态重试 |
| 503 | ACCOUNT_STORAGE_UNAVAILABLE | 不回显 SQL/私有数据，保留可重试状态 |

CSRF 过滤器可能先于角色鉴权拒绝写请求；不能把所有 403 都解释成角色不足。上述代码列的是当前 A 路径，草案中的 GUEST_ALREADY_BOUND 不是现有 claim 的独立返回码：不属于当前主体的空间统一 404。

## 6 前端与 Java 交接

前端当前公开入口：useAccountSession、startContinuation、getContinuationContext、applyContinuationResolution、updateContinuationTarget，以及公共路由守卫。startContinuation 接收已保存 draft/target 引用和修订，返回 `{intent,location}`；它不填写问卷或生成简历。当前没有 ensureAuthenticated 导出。B 的冲突界面提交 opaque resolutionToken；C 的新目标选择提交当前 contextVersion；D 用户点击继续后仍校验实际事实和目标。

新增 `resumePendingContinuation()`，仅由用户显式确认恢复操作调用。当 `startContinuation` 因原 USER 会话失效而未能创建 intent 时，同标签页只暂存必要引用 30 分钟。原账号登录不会自动发出创建请求；账号页提供明确按钮。换账号、主动退出或过期会清除暂存，恢复仍由服务端重验所有者/修订。浏览器禁止存储时不假称已保存，需重新选择经历与岗位。

Java 公开 SPI、元数据类型、AccountWriteGuard、签名删除上下文及事务内 sourceGuestIds 归属闭包查询按 [orchestration-handoff.md](./orchestration-handoff.md) 接入。未完成的真实参加者不得注册为 ready 来制造可用状态；不能用样例或 fixture 代替真实联调。
