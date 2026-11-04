# A 账号与权限模块

2026-11-03 账号头像：顶部登录入口改为圆形头像，未上传时显示用户名首个字符，点击仍进入账号设置。在设置页上传 PNG/JPG（不超过 2 MB、单边不超过 4096 像素），服务端检查实际格式与尺寸，居中裁剪并重编码为 256×256 PNG 后保存至 MySQL；也可恢复默认头像。原图和原始图片元数据不保存。`GET /api/account/avatar` 返回 `{image:null|"data:image/png;base64,..."}`，`PUT` 接收图片二进制，`DELETE` 清除当前头像；均限定当前已登录账号，写入要求 CSRF，响应禁止缓存。前端头像缓存按身份清空，账号最终删除同步清空头像。新增迁移 `V202611030030001__add_account_avatar.sql`，未改动已应用迁移。

2026-11-03 首页入口：顶部导航首位新增“首页”，`/` 为公开空白页面，登录与未登录均可访问；不再从根地址自动跳转到经历库或岗位页。从首页进入登录时保留返回首页的地址。

2026-11-02 游客入口调整：经历库、简历工作台、AI 工具及其子页统一要求登录。未登录从当前可访问页面点击这些入口时，保留原页面并弹出“登录后享用更多功能~”，可取消或前往登录；登录地址保留选中的目标路径，认证成功后使用既有受控站内跳转返回。直接访问受限链接时，以岗位页为背景显示同一提示。此调整限定前端路由与交互，不改变后端游客资料接续接口及管理权限。

2026-11-02 账号入口与导航调整：经历库、岗位、简历及 AI 工具使用顶部横向导航，当前功能高亮，页面主体不再预留侧边栏；窄屏时账号区域与业务导航分行显示。右上角登录入口保留当前业务页面的路径、查询参数及片段，认证成功后通过既有站内路由白名单返回；登录后点击用户名进入“账号设置”。管理中心导航仅对已认证 ADMIN 显示在顶部管理区域，原有前后端管理权限校验保留。

新增 `POST /api/account/password`，请求仅接受 `{currentPassword,newPassword}`，要求已登录及 CSRF，并沿用凭据请求大小和频率限制。服务端验证当前密码、12–128 个 Unicode 码点及新旧密码不同，以行锁和修订检查更新 Argon2id 散列，同时增加 `auth_version`、`row_version`；当前会话退出，其余旧会话在下次请求时失效。返回 `{changed:true,reauthenticationRequired:true}`，前端清除账号私有状态和 CSRF，并提示重新登录。不会变更角色，不接受浏览器指定账号 ID，无需数据库迁移。

负责人：A。更新日期：2026年10月28日。本文件说明当前代码，不将测试参加者等同于已接入的业务模块。

## 当前范围

P1 注册、登录、退出、会话，P2 游客身份、公共权限、账号列表与禁用恢复已实现。P3 已实现 A 的持久接续编排、HTTP 接口和前端入口；P4 已实现删除预览、持久任务、准备/清理顺序、租约恢复、重试、签名校验与后台界面。

真实 B/C 接续参加者及 profile/jobs/resume/aitools 删除参加者尚未接入。A 不迁移问卷正文，不删除其他模块数据，不以缺接口表示无数据。P3 无法验证业务引用时返回 503 `DEPENDENCY_NOT_READY`；P4 缺任一参加者时预览显示 `canDelete=false`，首次受理返回 503，目标账号保持原状态。

- [设计与实施边界](./design.md)
- [当前 HTTP 契约与状态](./interface-draft.md)
- [P3/P4 SPI 交接义务](./orchestration-handoff.md)
- [P1 验证记录](./auth-verification.md)、[P2 验证记录](./access-verification.md)
- [P3/P4 编排验收记录](./orchestration-verification.md)
- [A-01～A-09 逐项状态和剩余依赖](./acceptance-checklist.md)
- [按 B/C/D/E 分工的接入任务与验收顺序](./integration-tasks.md)

测试替身、H2 事务测试、MockMvc 测试和前端模拟响应验证 A 的逻辑；它们不证明 B/C 迁移或四模块真实清理已完成。实际联调需由各负责人另行记录参与模块、存储、文件/任务范围与成功、失败案例。

## 运行与响应

`mysql` 启用数据库与 Flyway。`local` 无持久化，不生成演示身份；格式合法的注册、登录、游客创建调用明确返回 501 `NOT_IMPLEMENTED`。接续若先发现 B/C 缺失，会返回 503；不能把所有 local 业务都假定为同一错误。

统一响应 `{ code, message, data }`，成功 code 为 `OK`。201 表示创建；202 表示接口受理，是否业务完成仍看返回状态。P3 接续调用在请求内有界等待参加者；P4 删除由数据库队列和后台 worker 执行。`GET /api/account/status` 仍返回 `SCAFFOLD` 诊断，不能代替整个 A 模块验收。

| 接口类别 | 当前路径 | 约束 |
|---|---|---|
| 身份和防护 | `GET /api/account/csrf`、`GET /api/account/me` | me 返回 ANONYMOUS/GUEST/USER；HTTP 不返回游客内部 ID |
| 账号 | `POST /api/account/register`、`login`、`logout` | 写请求带 CSRF；注册仅创建 STUDENT |
| 游客 | `POST /api/account/guest-session` | 空对象；复用有效凭据原期限 |
| 接续能力 | `GET /api/account/continuation/capabilities` | 公开查询 profileReady、targetReady、ready |
| 接续入口 | `/api/account/flow-intents` 与其 read/claim/target 路径 | 使用受控路由、已验证引用、修订及所有者 |
| 资料接续 | `/api/account/transfers/{id}` 与 inspect/apply/retry | 仅登录账号自己的任务 |
| 账号管理 | `GET /api/admin/users`、`PATCH /api/admin/users/{id}/status` | ADMIN；只管理学生状态 |
| 删除 | 用户 deletion-preview/deletion-jobs、任务分页/详情/retry | ADMIN；先预览、精确用户名确认；任务全部完成才显示已删除 |

完整方法、请求和 DTO 见接口文档。写入字段不接受可信身份、角色或任务租约；未知字段拒绝。注册/登录正文最多 4096 字节，默认每来源每分钟 60 次、每来源与用户名组合每分钟 10 次尝试；429 的 `Retry-After` 与 `data.retryAfterSeconds` 一致。

## 会话与权限

用户名去除首尾空白后按小写匹配，4–32 位 ASCII 字母/数字/下划线；密码为 12–128 个 Unicode 码点，空格保留。密码使用带算法标记的 Argon2id；不会返回密码或散列。

服务端保存登录身份。登录轮换 HttpSession ID、刷新 CSRF；默认 30 分钟闲置、12 小时绝对期限。认证业务请求核对状态、角色与 authVersion；禁用、进入删除流程或版本变化使旧会话失效。单实例内存会话在重启后重新登录；账号及任务持久化不随重启丢失。

游客 Cookie `JHA_GUEST` 为 32 字节随机凭据，数据库仅保存散列，默认 7 天固定期限。USER 优先于 GUEST，游客不作为登录 HttpSession 保存。绑定账号后旧凭据不能再匿名访问该空间；同账号可以按服务端绑定关系认领其他仍有效的同源 intent。7 天是凭据期限，不代表 B/C 文件或草稿的留存政策。

退出需要有效 CSRF，撤销游客凭据并清理登录会话；数据库撤销失败不声称全部退出，仍清理用户会话并保留可重试的游客凭据。注册已持久化但会话建立失败返回 201、`authenticated=false`，提示登录。前端身份查询网络失败为 ERROR，不伪装为游客；写请求失败不自动重放。

粗粒度边界：profile/jobs 允许游客或用户，resume/AI 问答要求用户，管理路径要求 ADMIN。游客访问要求用户的操作返回 401，学生访问管理接口返回 403。照片政策未冻结，照片 API 继续默认拒绝。资源所有者仍由各业务模块查询并调用 `AccountApi.requireOwner`；管理员没有浏览其他学生私有材料的例外。

## 管理与删除

账号列表每行只有 userId、username、role、status、createdAt、rowVersion；页码从 1 开始，size 1–100，用户名搜索最多 32 个允许字符，下划线按普通字符匹配。删除墓碑在管理视图中的 username 是空字符串。

禁用/恢复需要当前版本。实际变化递增 authVersion 与 rowVersion，并与最小审计同事务；同状态、同版本重复请求幂等，旧版本 409。管理员、自身、DELETING/DELETED 不能通过状态接口修改。恢复不使旧会话复活。

删除首次受理前检查四模块实际参加者及 A 引用清理能力。通过后短事务将学生置 DELETING、递增会话版本、创建唯一任务和固定 8 步。四个 PREPARE 全部完成后才调用 CLEANUP；A 最后清自己的接续引用、绑定游客、用户名与密码散列，保留不透明账号 ID、状态和任务/审计元数据。只在任务 COMPLETED、账号 DELETED、8 步均完成后展示删除完成。接口不承诺已清除备份或所有介质。

首个管理员由部署/开发库维护者执行 `mysql,account-admin-bootstrap` 非网页初始化；没有默认密码，不提权已有学生，单例数据库锁防重复创建。运行方式见根 README。

## 跨模块接入

后端只从 `com.jobassistant.modules.account.api` 及其 `orchestration` 子包引用公开能力；前端只从 `@/modules/account` 根入口引用。

`AccountApi` 提供 currentUser、currentActor、requireOwner。`AccountWriteGuard.requireActiveUserForWrite` 必须在业务写事务内先锁账号，并检查 ACTIVE；游客写入使用 `requireActiveGuestForWrite`，锁游客行并检查 ACTIVE、未绑定、未过期，提交前再次检查。两者都不代替所有者授权。异步结果发布、文件结果登记和业务保存均须接入，避免绑定、撤销或删除后的迟到写入。

P3 由 B 实现 `ProfileContinuationParticipant`，C 实现 `TargetContinuationParticipant`；必须验证所有者/精确修订，持久保存稳定 transferId 或 operationId 的幂等结果，不静默覆盖资料。P4 各模块实现 `AccountDeletionParticipant`，验证 A 签名与当前租约，并在事务内用 `AccountDeletionAuthority.sourceGuestIds(ctx,expectedModule)` 获取目标账号全部历史绑定游客 ID；先真正停止或隔离异步工作，再清 USER/GUEST 归属闭包内自己的数据。该 port 不返回凭据/正文，只允许 PREPARE/CLEANUP，不能作为普通读取或写入许可。完整签名、状态与义务见交接文档。

前端公开 `useAccountSession`、`startContinuation`、`resumePendingContinuation`、`getContinuationContext`、`applyContinuationResolution`、`updateContinuationTarget`。`resumePendingContinuation` 仅在用户明确确认后恢复同标签页中原账号的待核对引用，不能自动重放生成。当前没有公开 `ensureAuthenticated` 函数。生成入口须由用户点击继续，并重新校验资源；账号 epoch 变化时各模块清理旧私有缓存。

## 代码入口

- `service/AccountService`、`AuthenticationService`、`security/AccountSessionService`：可信身份与会话。
- `GuestIdentityService`、`UserAdminService`：游客和状态管理。
- `continuation/`：P3 HTTP、持久元数据、同步有界调用、A 引用清理。
- `deletion/`：P4 HTTP、持久任务、worker、租约及签名授权。
- `api/orchestration/`：SPI、元数据 DTO、普通写入保护和删除授权。

`GuestTransferService` 当前是 ContinuationService 的 inspect/apply/retry 薄代理，不是额外 HTTP controller，也不直接实施 B 的资料迁移。各数据模块的真实参加者、文件隔离、备份/日志/墓碑保留期、照片政策及部署代理取址仍需团队落实。

## 首页求职向导原型（2026-11-03）

首页 `/` 提供“整理经历 → 选择目标岗位 → 生成简历 → AI 定向优化”四步引导。保留原有业务导航，向导通过公开模块入口读取状态，业务页面增加“返回向导继续”入口。点击步骤可以自由回看，不会直接改变完成状态。

- 经历：读取 B 的账号档案，复用 `usableExperience` 判定，至少一条已确认、可用且保存到账号的经历才完成。
- 目标：C 成功保存 `target-snapshots` 后记录引用；回到首页通过 `getTargetDetails` 核实。
- 简历：D 保存后记录简历/版本引用；首页读取当前保存版本，要求有内容且关联本轮目标。可先选择模板打开空白草稿，首次补入内容再命名保存。
- 优化与导出：E 的对话引用带回向导；审核链接仅用于与当前简历/版本/目标一致的候选。AI 状态只读取会话能力接口，不自动开始付费调用。AI 未配置时可手动编辑并导出。
- PDF：D 生成 PDF 并触发下载后，记录对应简历/版本/目标；只启动 AI 或生成建议不算完成。更换目标或保存新版本后需重新导出。向导不确认操作系统最终是否保存了下载文件。
- 进度仅在当前浏览器的 `jobassistant.journey.v1.user-<encoded-user-id>` 中按账号保存步骤及不透明引用，不保存经历正文、简历正文、照片、密钥或凭据；不跨设备同步。退出引导不删除业务数据，开始另一轮只清空向导选择。账号失效/切换时清除当前页面的私人状态，异步响应由身份代次及请求序号保护。

跨模块影响：A 首页、公共布局与向导；B 公开复用经历可用性规则；C 保存目标后的引用通知；D 保存简历与 PDF 下载后的引用通知；E 公开只读能力查询及对话引用通知。无后端/数据表/迁移/依赖改动。
