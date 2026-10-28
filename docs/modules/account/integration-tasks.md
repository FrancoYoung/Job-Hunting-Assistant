# A 模块交接执行清单

交接日期：2026年10月28日。代码基线：`codex/a-account-access` 的 `05f703e`。本轮 A 代码已完成后端 179 项、前端 83 项测试及构建；[验收记录](./orchestration-verification.md)保留验证范围。用户已确认保持五人分工，其他模块由对应同学接入。

本文是仓库内交接材料，没有自动通知、指派或代替其他成员提交代码。字段、签名和状态以 [HTTP 契约](./interface-draft.md) 与 [Java SPI 交接](./orchestration-handoff.md) 为准。

## 所有成员先接的公共能力

- 前端从 `@/modules/account` 导入公开能力；业务 HTTP 使用公共 `request`，写操作保留 CSRF。监听账号 epoch，清理旧身份的私有缓存并丢弃迟到响应。
- 后端只从 `modules.account.api` 及其 `orchestration` 引用。主体来自 `currentActor/currentUser`；先查本模块持久资源的 owner，再调用 `requireOwner`，管理员也没有私有数据例外。
- USER 写事务先调用 `requireActiveUserForWrite`；GUEST 写事务先调用 `requireActiveGuestForWrite`。锁序为 USER → GUEST → 本模块；只有游客时从 GUEST 开始。异步发布同样检查，不能只在请求开始检查一次。
- 删除参加者只接受 A 签发的 `DeletionTaskContext`，校验模块/阶段/租约；通过 `sourceGuestIds` 获取目标账号全部历史绑定游客范围。普通 ACTIVE 写入授权不能代替删除授权，管理员身份也不能代替签名授权。
- 没有真实实现或依赖未就绪时保持明确失败；不得注册默认返回成功的参加者。每个 SPI/模块只能有一个正式实现。

## 按成员交付

| 负责人 | 需要提交的实现 | 最低验收证据 |
|---|---|---|
| B：经历与 PDF | 实现 `ProfileContinuationParticipant`：验证草稿归属/修订、提供真实预检和冲突摘要、持久幂等迁移；提供用户冲突选择界面及受验证的 resolutionToken；实现 `module=profile` 删除参加者 | 同游客多个 intent 只迁移一次；保留事实确认状态；已有资料不静默覆盖；过期预检/错误 token 拒绝；PDF 原件、草稿和未迁移成功的绑定游客资料都纳入准备/清理 |
| C：岗位与匹配 | 实现 `TargetContinuationParticipant`：验证目标、转换私有游客 JD 归属、按 operationId 幂等；实现 `module=jobs` 删除参加者；接 USER/GUEST 模型和事务写 guard；适配 CSRF 测试环境 | 公共岗位不被删除；同私有目标不重复复制；旧 contextVersion 结果不能覆盖新目标；B 成功而 C 失败只重试 C；旧游客不能在绑定后发布数据 |
| D：简历工作台 | 生成入口调用 `startContinuation`，按返回 location 导航；通过 `getContinuationContext` 读取并重新检查实际事实/目标；实现 `module=resume` 删除参加者 | 游客登录后保留资料与目标；登录过期后原账号能手动恢复入口；登录/回跳不自动生成；停掉或隔离生成/导出，清简历版本、导出文件及迟到产物 |
| E：AI 与照片 | 实现 `module=aitools` 删除参加者；对话、评分、照片及异步发布接 USER guard 和私有资源授权；与 A 明确照片访问政策后申请路由接入 | 清对话、候选、评分、照片原件/结果/临时文件；只发取消请求不能报告准备完成；旧异步结果不能在账号删除后重新出现；没有真实 AI/照片服务时不得返回假结果 |

B 的冲突选择通过 `applyContinuationResolution` 提交；C 换岗通过 `updateContinuationTarget` 提交最新 contextVersion，未认领入口先 claim。`resumePendingContinuation` 必须由用户显式确认调用；A 的账号页面已提供同账号恢复操作，D 不应另写自动重放逻辑。

普通 GUEST 写入和认领后的迁移使用不同入口：BOUND 来源只由 A 的可信迁移 context 传给 B/C，并在目标 USER 的可写保护下迁移，不能让旧游客继续写入。D 仅在整体 intentState=READY 时继续；USER 来源的 profileId 可以为空，此时通过 B 按 draftId/draftRevision 核实事实，不把草稿 ID 直接当作档案 ID。

### C 当前分支的具体适配点

已只读核对 `feat/c-jobs-module@cd8992d`。其 `JobsDataLifecycleApi.deleteUserData(userId)` 只提供管理员清理调用，缺少两阶段准备、签名授权、绑定游客范围及普通写入保护，不能直接替换为 A 的删除参加者。请由 C 在自己的模块完成适配，不由 A 跨表删除或给后台 worker 伪造 ADMIN。

临时 A+C 副本后端编译和 34 项 C 测试、前端构建通过；C 前端 11 项测试有 4 项写请求 fixture 因 `CSRF_NOT_READY` 失败。请在 `business.test.ts` 中设置公共 HTTP 测试安全配置，令牌只使用测试常量，测试结束恢复配置；保留生产 CSRF。完成后提交 C 自己的全量测试结果。

针对已经 mock fetch 的接口单元测试，可采用以下测试配置；它不应进入业务启动代码，也不替代实际 CSRF 集成测试：

```ts
import { beforeEach, afterEach } from 'vitest'
import { configureRequestSecurity } from '@/shared/api/http'

beforeEach(() => configureRequestSecurity({
  getCsrfToken: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'TEST_ONLY' }),
  getContext: () => 0,
  onError: () => {},
}))
afterEach(() => configureRequestSecurity(null))
```

## 联调顺序与交付证据

1. 各负责人接入身份、owner、写入 guard 和 epoch；用两个虚构学生及独立游客验证跨主体拒绝和迟到响应清理。
2. B/C 提交正式接续参加者后验证 capabilities 和来源引用，D 再接生成入口。覆盖游客首次登录、同源多标签认领、冲突、超时、旧版本、目标失效、会话过期和账号切换。
3. 四模块均完成删除参加者及异步隔离后，预览才能允许受理。用明确批准的可销毁测试账号验证准备/清理、部分失败、重启恢复、重试幂等和 A 最终清理。
4. 最后在约定 MySQL/浏览器环境运行完整主链路：经历自检 → 岗位 → 简历 → 问答修改 → 导出。每次记录分支/提交、环境、实际参加者、用例结果及未完成项。

每位成员提交时附：公开接口实现位置、配置需求、新增迁移、测试命令与结果、正常/失败/并发用例、真实文件与任务清理范围。迁移不得回改已应用文件，合并前核对全局版本顺序。

## A 后续承担的验收

A 继续维护公开身份/编排契约、路由与公共配置、CI 和联合验收；遇到 A 缺陷由 A 修复。以下仍是明确的待验收项，不能记作其他模块代做或已通过：目标 MySQL 8.4、Windows 启停、真实管理员浏览器流程、远端 CI/PR 状态，以及参加者接入后的完整流程。

目前 GitHub 连接器无法读取本仓库，SSH 分支推送可用；尚未据此创建 PR 或确认远端 CI。管理员实测需要已批准的测试环境和账号；不提供默认管理员，也不为了演示将学生提权。文件/备份/日志保留范围及照片政策由相关成员共同确认。
