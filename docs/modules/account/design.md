# A 账号权限与项目基础设计及实施边界

初稿：2026年10月10日，参考当时主分支 8cb12f2；更新：2026年10月14日。负责人：A。本文件区分当前 A 实现和需团队接入/冻结的业务范围，不替代分工验收或真实跨模块联调记录。

P1 账号会话、P2 游客/权限/列表/禁用恢复已落地；P3 的 A 接续编排、P4 的 A 删除编排与前端入口已实现。真实 B/C 接续参加者、四模块删除参加者及其写入 guard 接入尚未完成。缺参加者时返回未就绪，不制造资料迁移或清理成功。

配套：[模块说明](./README.md)、[当前接口](./interface-draft.md)、[SPI 交接义务](./orchestration-handoff.md)、[A 分工](../../team/A_账号权限与项目基础.md)、[架构](../../architecture.md)。

## 1 产品流程与 A 的边界

目标主线为：问卷填写经历，或解析 PDF 自动填问卷后由用户自检必填项 → 匹配岗位 → 对应简历 → 问答进一步优化 → 导出新简历。B 管事实/PDF，C 管岗位，D 管正式简历/版本，E 管候选/问答/照片。A 负责可信身份、访问边界和接续/删除编排，不复制业务正文。

```mermaid
flowchart TD
  A[填写问卷或核对 PDF 导入] --> B[用户确认必填项和事实]
  B --> C[匹配并选择岗位]
  C --> D[保存合法资料与岗位引用]
  D --> E{已登录}
  E -->|否| F[注册或登录]
  F --> G[认领来源并预检资料]
  G --> H[由 B 处理冲突选择]
  H --> I[共享资料迁移和当前目标接续]
  E -->|是| I
  I --> J[用户点击继续生成]
  J --> K[问答候选与修改确认]
  K --> L[导出新简历]
```

这是跨模块目标流程，不能把上述图视为各业务模块已实现。A 创建 intent 前需要 B/C 验证引用、所有者与修订；缺真实接口即 503。登录本身不捆绑迁移，接续失败保留登录态；回跳不自动重放生成、导出或删除。

短信、邮箱找回、第三方登录、多组织权限、批量删除、管理员浏览学生材料不在本版范围。

## 2 身份和权限

HTTP me 用 ANONYMOUS/GUEST/USER 表达身份；USER 才拥有 STUDENT/ADMIN。CurrentUser(userId,username,role) 保持兼容，CurrentActor 将 USER/GUEST 分开，不能给游客伪造空 userId。HTTP 不返回 guestId 或凭据。

| 操作 | 游客 | 学生 | 管理员 |
|---|---|---|---|
| 经历填写和岗位匹配 | 本游客空间 | 自己资料 | 自己资料 |
| 生成、保存、导出和 AI 问答 | 要求登录 | 自己资源 | 自己资源 |
| 账号列表/状态/删除编排 | 不允许 | 不允许 | 学生账号管理元数据 |
| 他人的经历、PDF、简历、照片 | 不允许 | 不允许 | 无管理员访问例外 |
| 照片操作 | 政策待冻结，API 默认拒绝 | 同左 | 同左 |

路由角色只是粗边界。业务模块查询自己资源的 ownerKind/ownerId 后调用 AccountApi.requireOwner，不能仅信任 HTTP 身份字段。游客进入用户操作为 401，学生进入后台为 403；私有资源越权为 404。普通管理员不能禁用/删除自身或其他管理员，首个管理员走非网页初始化，无公共提权 API。

## 3 会话与工程参数

已采用 Spring Security、同源 Servlet HttpSession 和 CSRF。登录经 AuthenticationManager，轮换会话 ID，调用会话策略并显式保存安全上下文；退出清理会话和游客凭据。只设置 SecurityContextHolder 不代表会话建立。

| 项目 | 当前实现 |
|---|---|
| 用户名 | strip 后 4–32 位 ASCII 字母/数字/下划线，小写规范化、数据库唯一 |
| 密码 | 12–128 个 Unicode 码点，保留空格，不裁剪/正规化；拒绝坏代理项 |
| 密码存储 | 带算法标记的 Argon2id，19 MiB、2 次迭代、并行度 1，BouncyCastle 依赖已加入 |
| 会话 | 30 分钟闲置、12 小时绝对期限；单实例内存会话，重启需重新登录 |
| 游客 | 32 字节随机凭据 JHA_GUEST，只存散列，固定 7 天、非滑动；期限可配置 |
| 注册/登录限制 | 正文 4096 字节，每来源/来源+用户名每分钟默认 60/10 次 |
| 接续 intent | 创建后 30 分钟；读取可见 EXPIRED，进一步操作按规则拒绝 |

Cookie 当前 HttpOnly、SameSite=Lax、Path=/；本机 HTTP 的 Secure 默认 false，正式 HTTPS 部署须启用 SESSION_COOKIE_SECURE。CSRF 仅存前端内存，认证/退出后刷新；写请求必须携带头，失败不自动重放。

认证业务请求核对状态、角色与 authVersion；禁用/删除受理/版本变化使旧会话失效。未知账号与错误密码相同错误；禁用详情只对已验证凭据或会话显示。网络故障是 ERROR，不伪装游客；旧响应通过 epoch 不能覆盖新账号状态，跨标签页广播后重新查询服务端。

注册已提交但会话失败仍返回 201、authenticated=false。退出数据库撤销失败不宣称全部退出，用户会话仍清理，游客凭据可重试。账号和任务持久化保留，不等于登录会话持久化；7 天游客凭据期限不自动决定 B/C 文件留存。

## 4 P3 接续编排

1. 调用方提供 B 已保存 draftId/revision、C targetId/revision。A 仅接受 ResumeEditorPage / GENERATE_RESUME，B/C 验证后保存 intent，不接受任意 returnTo。
2. 初次认领需合法游客 Cookie；短事务先锁 ACTIVE 账号、再锁游客，绑定一个账号。缺 B/C 不消耗凭据。
3. 同源多个 intent 共用一个 transfer，但各有目标状态。绑定后凭据不再匿名可用，同账号可按绑定关系认领其他同源 intent。
4. B 预检返回精确源/目标修订和 READY/CONFLICT/STALE；冲突 UI/token 属 B。A 没有默认覆盖、force 参数或合并事实规则。
5. B 按稳定 transferId 幂等迁移，保留确认状态。另一 intent 的 draft/revision 与既有共享来源不符时拒绝复用。
6. C 按 intentId/contextVersion 独立续接，operationId 固定为二者组合；公共目标重验，私有 JD 合法转归属并复用映射。
7. B 成功、某 C 失败时保留 B 结果，只重新处理该目标。READY 才提供受控 readyRoute；D 仍需用户点击和再次校验资源。

P3 HTTP 是同步有界调用，默认每次参加者等待 15 秒，4 个线程、32 个排队位置；A 租约固定 60 秒，状态更新短事务，外部调用不持事务。202 可以包含 RUNNING 或已完成状态，并非 A 的后台迁移队列。取消等待不能证明外部操作已停，B/C 必须持久幂等并在写入/发布前接入 AccountWriteGuard。

| 字段 | 当前状态 |
|---|---|
| intentState | WAITING_LOGIN、WAITING_PROFILE、WAITING_TARGET、READY、EXPIRED |
| transferState | PENDING、CHECKING、NEEDS_RESOLUTION、READY、RUNNING、COMPLETED、RETRY_REQUIRED、BLOCKED_DEPENDENCY、CANCELLED |
| inspectionState | READY、CONFLICT、STALE 或尚无预检 |
| targetState | PENDING、RUNNING、READY、NEEDS_TARGET_SELECTION、RETRY_REQUIRED、BLOCKED_DEPENDENCY、CANCELLED |

所有 intent 都有 30 分钟期限，已绑定 transfer 独立保留。已有 USER intent 只能原账号读取/继续，过期后用合法引用重新建立入口；没有 intent 时不能把任意 URL 或失败的写请求当恢复凭据。A 不持久暂存问卷/简历正文。

若创建入口时会话过期，A 将请求前已确认的用户 ID 和白名单 draft/target 引用暂存到当前标签页 sessionStorage，期限为 30 分钟。原账号重新登录后显示恢复按钮，必须再次点击才由服务端验证引用并创建 USER intent。更换账号、主动退出、过期/损坏数据会清除暂存；迟到的 401 不能撤销新登录或重新创建已放弃的暂存。该数据不是身份凭据，不含正文、Cookie、密码或合并 token；不自动重放简历生成或保存。

## 5 普通写入保护

AccountWriteGuard.requireActiveUserForWrite(persistedOwnerUserId) 是已实现的公开 API：必须在业务写事务内调用（MANDATORY），先锁账号确认 ACTIVE，再操作本模块数据。ID 来自已授权资源或持久任务，不是任意 HTTP userId；guard 不替代资源所有者授权。

各模块所有保存、迁移结果、生成/导出/照片的最终登记和异步发布都须接入。外部文件/AI 调用不持长数据库事务，发布前再检查；目标 DELETING/DISABLED/DELETED 不得写回，临时产物归各模块清理。A 没有修改其他成员代码，guard 的真实覆盖仍需各负责人落实。

## 6 P4 删除编排

预览只返回安全账号行、版本、影响类别、依赖 readiness、已有任务 ID；不展示私有内容、文件地址或虚构数量。四业务参加者及 A 引用清理能力缺任何一项，canDelete=false；首次 POST 503，账号状态和版本不变。

通过管理员角色、STUDENT 目标、精确用户名、当前版本和依赖检查后，短事务将账号置 DELETING，递增 authVersion/rowVersion，创建按目标唯一的持久任务和四模块 × PREPARE/CLEANUP 八步及审计。重复请求返回已有任务，不重复受理。

四个 PREPARE 全部完成后才 CLEANUP。准备必须真正停止或可靠隔离异步工作；只发取消请求、超时、缺接口或 IN_PROGRESS 都不是完成。每个模块只清自己存储/文件，C 保留公共岗位库。

worker 默认启用，仅 mysql/account-test 且非 bootstrap，local 不轮询；每秒最多领取/执行 4 次，调用池 2 个线程/2 个排队位置、默认 15 秒超时。lease 默认 2 分钟，自动尝试默认最多 5 轮、线性退避。只重试可重试失败/阻塞步骤，保留总 attemptCount，已完成步骤不重放；A 最终清理失败只重新执行最终清理。

| 层次 | 当前状态 |
|---|---|
| job.state | PENDING、PREPARING、CLEANING、FINALIZING、RETRY_REQUIRED、BLOCKED_DEPENDENCY、COMPLETED |
| step.state | PENDING、RUNNING、IN_PROGRESS、COMPLETED、RETRY_REQUIRED、BLOCKED_DEPENDENCY |

任务/步骤持久 claimToken、leaseUntil、rowVersion。重启后旧进程 HMAC grant 失效，等待过期 lease 再领取；旧执行者不能覆盖新结果。参加者用 AccountDeletionAuthority 校验当前签名、目标、module/phase 和租约，写事务按“账号 → job/step → 本模块”锁序，并在 beforeCommit 再校验未过期。外部文件副作用仍须模块自己保证幂等/隔离。

AccountDeletionAuthority.sourceGuestIds(ctx,expectedModule) 在已有事务中提供所有已绑定目标账号的内部游客 ID，包括过期/历史状态，覆盖尚未迁移成功的草稿/原件。它仅允许 PREPARE/CLEANUP 的本模块有效 grant，不返回 token/hash/正文，不能绕过公开 API 去读 A 表。DELETING 后 P3 的 ACTIVE guard 不再允许新增归属；参加者须将 USER-owned 与这些 GUEST-owned 资源一起纳入准备/清理闭包。

模块全部完成后，A 持当前 FINALIZE grant 短事务清自己的 intent/target/transfer 引用、绑定游客、username/normalized username/password hash，再标记 DELETED/COMPLETED并记审计。此专用授权不能作为普通业务 ACTIVE 写许可。只在 COMPLETED、DELETED、completedAt 非空、8 步完整完成时显示已删除。

DELETED 账号保留不透明 UID、角色/状态/版本/时间和任务/步骤/审计元数据，不另存旧用户名；用户名重用产生新 UID，旧任务不影响新账号。备份、日志、墓碑保留与所有介质清除范围未冻结，不宣称已擦除所有存储。

## 7 当前数据模型与代码入口

仅 A 的 account_ 表；完整字段以新增 SQL 为准，不修改已应用迁移，不跨模块写表。时间 UTC、接口 ISO 8601，不透明 ID 本身不授予访问。

| 表 | 作用 |
|---|---|
| account_user / account_guest | 身份、状态/版本、凭据散列及绑定；非 DELETED 身份字段仍非空 |
| account_flow_intent | 来源主体、允许路由、draft/target 引用与修订、contextVersion、期限 |
| account_transfer_job | guest 唯一、B 预检/批准元数据、profile 引用、attempts/lease |
| account_target_continuation | intentId/contextVersion 复合唯一、C 结果引用、attempts/lease |
| account_deletion_job / account_deletion_step | 目标唯一任务、固定 8 步、claim/lease/版本/退避 |
| account_audit_event / account_deletion_audit | 最小状态/初始化审计与独立 SUBMITTED/COMPLETED 删除审计 |
| account_admin_bootstrap_lock | 首个新管理员初始化单例锁 |

公开接口在 api/orchestration；P3 在 continuation/，P4 在 deletion/。AccountService 只读可信主体；UserAdminService 管列表/禁用恢复；GuestTransferService 是 ContinuationService 的 inspect/apply/retry 薄代理，不是 HTTP controller。认证核心不注入 B/C/D/E，避免业务构造器循环。

前端根入口公开 useAccountSession、startContinuation、getContinuationContext、applyContinuationResolution、updateContinuationTarget及公共守卫；没有 ensureAuthenticated 导出。各模块监听 epoch 清旧缓存；不自行修改别人的 routes.ts。

## 8 验收与交付口径

P1/P2/P3/P4 的 A 代码、隔离数据库/MockMvc/前端 fixture 测试、服务启动、真实跨模块业务完成分别记录。测试参加者能验证短事务、幂等、错账号/版本、冲突、超时、租约恢复、前后阶段和署名授权，不能证明真实经历、文件或照片已迁移/删除。

后续真实联调必须覆盖：B/C 来源/所有者/修订、同源多 intent、冲突不覆盖、私有目标归属、异步迟到结果、各模块文件闭包、绑定但尚未迁移游客资料、模块清理部分失败、重启恢复及全部完成。

代码检查包括归属/跨模块边界、前端 build/test、后端 Maven Wrapper verify；证据和数量放各验证记录，不在设计中把 fixture 改写为真实业务。开发分支 codex/ 前缀，不推送 main；按授权统一提交上传，保护其他成员改动。

## 9 团队仍需冻结与落实

- B/C 正式 SPI、资料冲突 UI/token、私有目标映射和稳定幂等；D 的生成入口接入。
- 四模块真实删除参加者与 guard 覆盖，USER/GUEST 资源闭包、运行任务/文件/临时产物隔离及清理。
- 游客资料真实留存、照片登录与处理政策、备份/日志/墓碑保留与删除范围。
- 部署代理取址、吞吐参数、单实例之外的共享会话/签名方案与支持渠道。

当前代码默认值不自动冻结其他模块政策；接口接入需各负责人审核，不能因 A 提供 port 就认为其他成员业务已经完成。
