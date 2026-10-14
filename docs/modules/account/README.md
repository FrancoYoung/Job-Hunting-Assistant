# A 账号与权限模块接口

负责人：A。主线：注册登录、用户管理与身份权限。

## 设计草案

- [A 账号权限与项目基础设计](./design.md)：用户流程、页面、会话与权限、数据模型、实施阶段和验收。
- [接口与交接草案](./interface-draft.md)：拟议 HTTP 接口、错误码、响应示例及与 B/C/D/E 的能力交接。

P1/P2 的账号基础已实现；资料迁移、账号删除及未接入的跨模块契约仍为草案。下方描述当前真实代码状态。

## 当前可运行接口

注册、登录、退出、会话、游客身份、角色权限、用户列表和禁用/恢复已实现。账号与游客凭据由 `mysql` 模式持久化；`local` 模式不会伪造演示身份，注册/登录/游客创建返回 HTTP 501 `NOT_IMPLEMENTED`。游客资料迁移、账号删除和各业务模块的数据所有权接入仍待后续完成。

| 接口 | 输入或结果 | 访问要求 |
|---|---|---|
| `GET /api/account/status` | 框架诊断状态 SCAFFOLD，不能代替完整 A 模块验收 | 公开 |
| `GET /api/account/csrf` | data.token、data.headerName，令牌只保存在前端内存 | 公开、同源读取 |
| `GET /api/account/me` | kind=ANONYMOUS/GUEST/USER、user、guestAvailable | 公开，已有会话和游客凭据先验证 |
| `POST /api/account/guest-session` | 空对象；guestAvailable=true、expiresAt | 有效 CSRF；已有合法游客复用原期限 |
| `POST /api/account/register` | username、password；HTTP 201、user、authenticated | 有效 CSRF；仅创建 STUDENT |
| `POST /api/account/login` | username、password；HTTP 200、user、authenticated | 有效 CSRF |
| `POST /api/account/logout` | 空对象；loggedOut=true | 有效 CSRF，撤销游客凭据并清理登录会话 |
| `GET /api/admin/users` | query、status、page=1、size=20 | ADMIN；用户名、角色、状态、注册时间与版本 |
| `PATCH /api/admin/users/{id}/status` | status=ACTIVE/DISABLED、expectedVersion | ADMIN；仅管理学生，变更与审计同事务 |

统一响应仍为 `{ code, message, data }`，成功 code 为 `OK`。未知账号与错误密码同为 401 `INVALID_CREDENTIALS`，重名为 409 `USERNAME_TAKEN`，未知写字段或注册格式错误为 400 `VALIDATION_FAILED`，缺失/无效 CSRF 为 403 `CSRF_INVALID`。数据库暂时不可用返回 503，不返回 SQL 或密码。账号请求正文限制 4096 字节；默认每来源每分钟 60 次、每来源与用户名组合每分钟 10 次注册/登录尝试，超限返回 429 和 data.retryAfterSeconds。

用户名为 4–32 位 ASCII 字母、数字、下划线，去除首尾空白后按小写匹配；密码为 12–128 个 Unicode 码点，空格保留。注册输入不接受 role、userId、guestId；数据库唯一约束决定并发重名结果。所有测试账号均为虚构资料。

## 会话行为

- 服务端保存身份，Cookie 不携带角色和密码；登录轮换会话 ID，认证后重新获取 CSRF。
- 游客 Cookie 名为 JHA_GUEST，32 字节随机凭据，数据库仅保存 SHA-256；默认 7 天固定有效期、不滑动。USER 优先于 GUEST，游客不保存为登录 HttpSession。
- 默认 30 分钟闲置期限、12 小时绝对期限。配置键为 `account.auth.idle-timeout` 和 `account.auth.absolute-timeout`。
- 每次认证业务请求核对账号状态、角色及 auth_version。禁用返回 403 `ACCOUNT_DISABLED`；会话版本变化或过期返回 401 `SESSION_EXPIRED`，并清除旧会话。
- 退出前客户端获取新的 CSRF，随后只发送一次退出请求。退出撤销游客凭据并清除登录上下文；过期/禁用的登录会话也可以执行受 CSRF 保护的退出。数据库撤销失败不声称全部退出，用户会话仍清除，游客凭据保留供重试。
- 服务重启保留数据库账号和有效游客身份，登录会话需重新建立；退出撤销的游客凭据即使被复制也不能再次使用。
- 注册持久化成功但会话建立失败时仍返回 201、authenticated=false，页面提示登录，避免重复注册。
- 前端 `useAccountSession()` 暴露只读身份、状态、操作和 epoch；多个 401 只失效一次，旧响应不登出新账号，跨标签页消息仅触发重新查询身份。
- 未知身份或网络故障不会被当成游客；写请求失败不自动重放。其他模块监听 epoch 清理私有缓存的接入属于后续联调。

启动方式与管理员初始化见 [根 README](../../../README.md)。P1 证据见 [认证验收记录](./auth-verification.md)，P2 证据见 [游客权限与管理验收](./access-verification.md)。

## 权限和管理约定

前端统一守卫由 A 维护，不修改其他成员的 routes.ts：profile/jobs 需要游客或用户；resumes 与 AI 问答需要用户；admin 需要管理员。未知路由保持 404，身份查询失败不放行私有页面，退出或身份失效立即隐藏私有视图。照片仍为占位，登录政策待 A/E 冻结；照片 API 继续默认拒绝。

后端采用对应的角色边界，游客请求用户操作返回 401，学生请求后台返回 403。账号角色和主体取自服务端；任何客户端 userId/guestId/role 都不能成为授权来源。`AccountApi.requireOwner(ownerKind,ownerId)` 无管理员例外，业务模块必须传入自己查得的资源所有者；粗粒度路由权限不能替代这一步。

用户查询按用户名关键词、状态和分页，返回的每行只有 userId、username、role、status、createdAt、rowVersion。size 上限 100，查询字符串最多 32 位英文字母/数字/下划线，下划线为普通字符，不是 SQL 通配符。

禁用/恢复必须带当前 rowVersion。实际变化增加 authVersion 和 rowVersion；同状态且版本一致的重复请求为幂等，旧版本返回 409 REVISION_CONFLICT。修改目标状态和最小审计记录在同一事务中完成，审计失败不会留下未经记录的状态变化。禁止操作管理员、自身及 DELETING/DELETED；恢复不使旧会话复活。

第一个管理员仅能通过 `mysql,account-admin-bootstrap` 非网页进程创建，数据库单例锁防重复初始化。没有默认密码，不能提权已有学生；具体操作需由开发库维护者批准并输入凭据。

## 对外契约

前端从 `@/modules/account` 引用公开类型。后端从 `com.jobassistant.modules.account.api` 引用 `AccountApi` 与 `CurrentUser`。禁止其他模块引用 service、web 或未来的 repository。

`CurrentUser` 保持兼容；`currentUser()` 仅返回登录用户，游客不能冒充用户。新增 `currentActor()` 返回可信 USER/GUEST，`CurrentActor(kind,user,guest)` 的 guest 仅含内部 guestId 与 expiresAt，不含凭据；匿名调用明确失败。HTTP me 不返回 guestId。`requireOwner()` 核对主体类型与 ID，跨用户或跨游客统一返回 404。资料迁移和清理能力仍与数据负责人交接。

## 开发入口

- `AccountService.java`：可信身份查询。
- `AuthenticationService.java`：用户名、密码验证及账号注册。
- `security/AccountSessionService.java`：会话轮换、认证上下文保存和退出。
- `GuestIdentityService.java`：可信游客签发、读取、固定期限、限速和退出撤销。
- `GuestTransferService.java`：后续调用 B 的迁移接口，当前未实现。
- `UserAdminService.java`：账号列表、禁用/恢复、版本检查与审计；删除仍未实现。

页面、测试、迁移和接口文件的完整归属清单见本成员分工文件。业务接口及验收样例在此文档持续补充；未接入的功能不要返回伪造成功。
