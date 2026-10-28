# A 接续与删除编排交接

更新：2026年10月28日。A 的 P3/P4 编排和公开入口已经实现；本文件列出 B/C/D/E 需要实现和审核的接入义务，不代表它们的业务实现或联调已完成。按成员执行的清单见 [接入任务](./integration-tasks.md)。

## 1 依赖方向与安全默认

跨模块 Java 只引用 `com.jobassistant.modules.account.api` 或 `api.orchestration`，不能导入 A 的 service/repository/deletion/continuation 内部类，也不能直接操作 account_ 表。前端只从 `@/modules/account` 导入。

B/C 接续 SPI 各须恰有一个真实 Bean；不存在或重复时 A 返回 503 DEPENDENCY_NOT_READY。删除 participant 按 module 名匹配，四模块均须唯一、ready=true，并有 A 的 AccountContinuationCleanup；缺任何一项就不可首次受理删除。缺接口不表示没有数据，不将 ACTIVE/DISABLED 账号先锁成 DELETING。

测试中的 participant/fake 文件仅验证 A 的分支、事务、租约与 DTO。它们没有处理真实问卷、岗位文件、简历或照片，不能注册进正式配置或计为实际业务联调。

## 2 普通业务写入与资源所有者

`AccountApi.currentUser()` 返回可信登录用户，`currentActor()` 区分 USER/GUEST，`requireOwner(ownerKind,ownerId)` 比较业务模块自己查得的资源所有者，管理员没有私有材料例外。

`AccountWriteGuard.requireActiveUserForWrite(String persistedOwnerUserId)`：

1. 调用方必须已在业务写事务内，A 使用 MANDATORY，不替调用方开启新事务。
2. ID 来自已经授权的资源或持久异步任务，不从未验证的 HTTP userId 得到。
3. 先锁 A 账号行并确认 ACTIVE，再锁本模块资源/修改业务表；统一“账号 → 本模块”的顺序。
4. 它检查可写状态，不授予所有者或管理员权限。调用方仍需独立授权。
5. 普通保存、迁移/生成结果登记、文件结果发布和异步任务最终写入都接入。DELETING、DISABLED、DELETED 不可继续发布；临时产物应由本模块清理。

跨文件/AI 服务调用不持长数据库事务；落库或发布最终结果前重新检查 guard。准备删除时必须阻止迟到结果重新出现。

游客业务写入与异步结果发布使用 `AccountWriteGuard.requireActiveGuestForWrite(String persistedOwnerGuestId)`：在已有业务事务内锁定游客行，要求 ACTIVE、未绑定且未过期，提交前再次检查。游客绑定、退出撤销会等待此前已获锁的写入结束；绑定/撤销之后的写入被拒绝。ID 必须来自已授权资源或持久任务，方法本身不替代 `requireOwner`。涉及两种身份时统一按“USER 账号 → GUEST → 本模块资源”取锁，不能持有游客行锁后反向获取账号锁。过期、绑定、撤销为 403 `GUEST_NOT_WRITABLE`，不存在为 404。

认领后的迁移是独立的服务端编排操作：来源游客已经 BOUND，不能再使用普通 `requireActiveGuestForWrite`，也不能用当前 USER 的 `requireOwner` 去授权读取来源 GUEST。B/C 应依据 A 从已校验、已绑定任务生成的 transfer/target context 识别来源与目标，在目标 USER 的可写 guard 保护下处理本模块资源，并校验对应来源、修订和持久幂等结果。HTTP 接口不得接受客户端拼出的迁移 context、sourceGuestId 或 targetUserId 作为授权；这些 context 只经 A 的公开 Java 编排调用传入。该路径不使旧游客凭据重新有效。

## 3 B：ProfileContinuationParticipant

当前接口：

```java
DraftReference validateDraft(CurrentActor actor, DraftReference draft);
ProfileInspection inspect(ProfileTransferContext transfer);
ProfileApplyResult apply(ProfileApplyContext context);
```

类型均在 `ContinuationMetadata`：

- DraftReference(draftId, revision)、ProfileReference(profileId, revision)。
- ProfileTransferContext(transferId, sourceGuestId, targetUserId, source)。
- ProfileInspection(inspectionId, state, sourceRevision, targetRevision, expiresAt, conflictSummary)。state 为 READY/CONFLICT/STALE。
- ProfileApplyContext(transfer, inspectionId, sourceRevision, targetRevision, resolutionToken)。
- ProfileApplyResult(state, profile, errorCode)。state 为 COMPLETED/RUNNING/RETRY_REQUIRED；仅 COMPLETED 带有效 profile。

validateDraft 检查传入的可信 actor 能读取指定草稿及精确 revision。A 认领前可能在已登录线程里传入经游客 Cookie 验证的 GUEST actor，不能擅自换成线程中的 USER 身份或管理员权限；这是只读引用验证，不在验证回调里迁移/覆盖数据。inspect 提供真实差异；CONFLICT 需要 metadata conflictSummary，不能把经历正文交给 A。预检期限须在当前时间之后、不超过 30 分钟，非 STALE 的 sourceRevision 要与草稿一致。

B 的冲突界面负责解释保留/合并选择、生成和验证 resolutionToken。Token 绑定来源、目标、修订及选择；A 不解释其内部内容。apply 最终验证这些条件并保留事实的确认状态。

B 持久保存按 transferId 的幂等记录：超时可能已经产生操作，重试必须返回同一操作/结果；RUNNING 表示尚未完成，不能新建第二次迁移。每次写入及最终发布调用 AccountWriteGuard。同一游客空间共享一个 transfer；A 发现另一 intent 的 draft/revision 与既有 transfer 不一致会拒绝复用，请 B/C 协调重新核对来源。

## 4 C：TargetContinuationParticipant

```java
TargetReference validateTarget(CurrentActor actor, TargetReference target);
TargetContinuationResult continueTarget(TargetContinuationContext context);
```

TargetReference(targetId, revision, displayName) 必须是实际可访问的目标、精确修订及合法显示名称。A 限定显示名非空、不含控制字符、最多 160 个字符，不复制 JD 内容。

TargetContinuationContext(operationId, intentId, contextVersion, sourceGuestId, targetUserId, target)。operationId 为 `intentId:contextVersion`，同一版本重试固定不变。结果 state 为 READY/NEEDS_TARGET_SELECTION/RETRY_REQUIRED；仅 READY 返回有效 target。

C 区分公共岗位与游客私有 JD：公共数据重新验证，私有目标合法转换归属并持久复用映射。多个 intent 引用同一私有目标时不能重复复制；不同 intent 的目标状态独立，B 已完成不因某个 C 目标失败而回滚。按 operationId/contextVersion 幂等，旧目标结果不覆盖新选择；每次写入/发布接入 AccountWriteGuard。

## 5 P3 时序和容量

A 的 intent 创建/认领、预检、apply、target 调用为请求内同步有界执行；不是 A 后台迁移队列。配置 `account.continuation.participant-timeout-ms=15000`，允许 1–60000 ms。执行器 4 个 daemon 线程、32 个排队位置，超时取消等待并丢弃迟到返回；取消不能保证外部业务已停，因此参加者幂等和写入 guard 仍必需。

执行租约固定 60 秒，token 匹配后才能发布 A 结果；源/目标精确修订、intent contextVersion 也会检查。数据库事务仅保护短状态更新，不包住参加者调用。超时/拥塞/失败返回安全 503；客户端用户手动重试，不自动重放简历生成。

所有 intent 创建后 30 分钟过期，GET 可读 EXPIRED；进一步操作按接口规则拒绝。已绑定 transfer 独立保留，同账号可查询。P3 缺参加者时不制造已验证的入口或迁移结果，首次 claim 不消耗原游客凭据。

## 6 B/C/D/E：AccountDeletionParticipant

```java
String module(); // profile | jobs | resume | aitools
boolean ready();
DeletionParticipantResult prepare(DeletionTaskContext context);
DeletionParticipantResult cleanup(DeletionTaskContext context);
```

每个 module 恰一个正式 Bean，ready 表示它确实具备所需实现和依赖。不能以 ready=true 的空方法、501、超时或默认 COMPLETED 代替真实清理。A 固定为四模块 × PREPARE/CLEANUP 八步；没有某用户数据，也须检查实际存储/任务后再返回完成。

DeletionParticipantResult(state, errorCode, retryAllowed)：state 为 COMPLETED/IN_PROGRESS/RETRY_REQUIRED/BLOCKED_DEPENDENCY。errorCode 为安全大写代码，最多 64 字符；非法文本被 A 替换，不返回文件路径、原始第三方响应或正文。只有确已完成该阶段才能 COMPLETED。

| module | PREPARE 与 CLEANUP 的责任 |
|---|---|
| profile | 隔离 PDF 解析/经历写入；清本模块档案、草稿、事实、上传原件及派生物 |
| jobs | 隔离私有目标任务；清用户私有 JD/目标/匹配结果，不删除公共岗位库 |
| resume | 隔离生成/导出与迟到发布；清简历、版本、导出记录与文件 |
| aitools | 停止或可靠隔离对话/评分/照片任务；清候选、记录、原件、结果和临时产物 |

PREPARE 必须等任务结束或建立可靠隔离；只发送取消请求不能返回 COMPLETED。四个 PREPARE 全部完成，A 才进入 CLEANUP。清理按稳定 deletionId 幂等，重复调用返回同一阶段实际结果，不影响其他账号。管理员角色不能替代这个专用清理授权。

## 7 删除执行 grant 和事务租约

DeletionTaskContext 由 A 对已持久化授权任务签发，字段：deletionId、targetUserId、module、phase、claimToken、leaseVersion、expiresAt。构造受控，HMAC-SHA256 使用当前进程随机密钥；HTTP 不接受/返回该类型、签名或租约 token，不写日志/URL。

参加者注入 `AccountDeletionAuthority`：

- `requireValid(context, expectedModule, expectedPhase)` 在远端副作用前及最终发布前检查签名、模块/阶段、目标 DELETING、当前任务/步骤 token、版本和有效期。
- `lockForWrite(context, expectedModule, expectedPhase)` 要求已有事务，按账号 → job → step 锁序检查。PREPARE/CLEANUP 在事务 beforeCommit 再验证租约；超期事务必须回滚。
- `sourceGuestIds(context, expectedModule): List<String>` 同样 MANDATORY，只允许 PREPARE/CLEANUP、本模块、当前有效签名租约；返回所有 bound_user_id=targetUserId 的内部游客 ID，包括过期或历史状态。不返回凭据、散列、事实正文或其他账号绑定；FINALIZE 不能用此 port。

签名密钥不会持久化或写日志，重启后的旧 grant 必须失败。任务/步骤状态持久保存，worker 等旧 lease 过期后用新 token/version 领取。旧执行者不得覆盖新结果；各模块还须保证外部文件/AI 副作用可隔离、可清除和幂等，A 的元数据 fencing 不能代替这些义务。

参加者在 PREPARE/CLEANUP 事务内用 sourceGuestIds 获得完整归属闭包，将 targetUserId 的 USER-owned 资源和这些 GUEST-owned 的尚未迁移/失败资料一并准备和清理。DELETING 之后 P3 的 ACTIVE guard 不再允许新增归属；名单不得替代目的/所有者授权，也不得直接读取 A 表。

FINALIZE 仅给 A 的 AccountContinuationCleanup，不能作为普通业务写入许可。A 最终短事务清 intent/target/transfer 引用和绑定游客、清 username/normalized username/password hash，再标记 DELETED/COMPLETED。保留最小任务/审计墓碑，不保留旧用户名以支持合法用户名重用。普通业务继续使用 AccountWriteGuard，不能借 DELETING grant 绕过 ACTIVE 检查。

## 8 P4 worker 配置

| 配置 | 默认 | 含义 |
|---|---|---|
| account.deletion.worker-enabled | true | mysql/account-test 自动推进；测试置 false 后仍可显式 runNext |
| account.deletion.poll-delay | 1000 ms | scheduled fixedDelay，每轮最多 4 次领取/执行 |
| account.deletion.lease | PT2M | 必须正值、最多 1 小时 |
| account.deletion.call-timeout | PT15S | 正值且短于 lease |
| account.deletion.retry-backoff | PT5S | 正值；按本轮自动次数线性递增 |
| account.deletion.max-automatic-attempts | 5 | 每步/最终清理的自动轮次，范围 1–20 |

worker 仅 mysql/account-test 且非 account-admin-bootstrap 注册，local 和非网页管理员初始化不轮询。调用执行器 2 个 daemon 线程、2 个排队位置，有界超时。达到自动上限后需管理员手动重试；总 attemptCount 保留，手动只重置失败/阻塞步骤的自动计数，已完成步骤不重放。已完成全部模块但 A 最终清理失败时只重试最终清理。

缺参加者的首次 POST 为 503，目标状态不变；既有持久任务重启后缺参加者则记录阻塞/可重试状态，不假完成。仅 COMPLETED 代表全部已接入阶段及 A 清理完成。

## 9 尚待团队落实

- B/C 的正式参加者、所有者/修订规则、冲突 UI/token 与持久幂等；D 的生成入口接入。
- 四模块真实删除实现、异步任务隔离、文件及临时产物清理，和各写入/发布路径的 guard 接入；B/C/D/E 需实际使用签名 sourceGuestIds port 覆盖已绑定但尚未迁移完的游客资料，不能只清 USER-owned 数据。
- 原始/派生照片政策、游客草稿实际留存、备份/日志/墓碑的保留与清理范围；这些没有因 A 编排完成而冻结。
- 实际部署的代理取址、吞吐参数、多实例会话/签名方案与真实跨模块验收。当前为单实例，不声称已经覆盖所有介质或生产联调。
