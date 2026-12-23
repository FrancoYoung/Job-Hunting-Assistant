# 成员 A 账号权限与项目基础分工

项目：大学生智能求职助手  
版本：分工与框架文件归属 V1.1  
日期：2026年10月10日  
负责人：成员 A，真实姓名待团队填写

你负责统一项目运行方式、用户身份与权限，并协调模块集成。业务模块由对应负责人实现，集成负责人不因此取得修改所有代码的权限。技术栈已确定为 Vue 3、TypeScript、Spring Boot 和 MySQL，以下目录已落地；具体文件清单见文末。

## 负责模块

| 工作项 | 具体范围 |
|---|---|
| 项目初始化 | 前后端骨架、启动方式、环境变量示例、公共布局、主路由接入、公共错误格式 |
| 用户身份 | 用户名密码注册、登录、退出、身份查询、游客会话、账号禁用状态 |
| 权限控制 | 学生与管理员权限、接口鉴权基础、私有文件访问鉴权基础 |
| 游客迁移协调 | 登录后调用 B 的资料迁移能力，保留流程上下文，并在成功后回到原步骤 |
| 用户管理后台 | 查看账号、禁用账号、删除账号及删除确认 |
| 工程协作 | 维护公共依赖和配置、基础检查流程、汇总环境要求、协调跨模块联调 |

不负责 PDF 解析、经历业务、岗位计算、招聘采集、简历编辑、AI 优化或证件照。不要把这些逻辑放入账号模块。

## 代码与数据归属

- 业务代码：`frontend/src/modules/account/`、`backend/src/main/java/com/jobassistant/modules/account/`。
- 模块文档与测试：`docs/modules/account/`、`backend/src/test/java/com/jobassistant/modules/account/`。
- 数据所有权：账号、角色、会话与身份状态；不直接写入其他模块的数据表。
- 公共文件：根 README、依赖清单与锁文件、启动和构建配置、CI 配置、环境变量示例、公共布局和主路由。公共代码目录及数据库迁移注册入口由 A 维护。
- 各模块自己的依赖需求、路由定义、迁移文件由模块负责人提供；A 只负责必要的公共接入。
- 初始骨架可创建其他模块的空目录和占位入口。移交后，修改这些模块须交对应负责人实施或事先协调并由其审核。

## 与其他成员的接口交接

| 对接成员 | A 提供 | 对方提供 |
|---|---|---|
| B | 可信用户标识、游客身份凭据、登录成功事件 | 幂等的草稿读取与资料迁移能力、迁移冲突结果 |
| C | 身份鉴权、管理员权限基础、公共路由接入 | 岗位模块路由及权限需求 |
| D | 登录门槛、登录后返回路径及上下文恢复 | 生成入口的登录跳转信息、简历删除接口 |
| E | 登录态、文件访问鉴权基础 | AI 工具路由、账号数据清理能力 |
| 所有人 | 统一错误格式、配置约定、启动与检查说明 | 本模块迁移脚本、健康检查与私有资源归属校验 |

游客资料迁移由 A 编排、B 执行。账号已有资料不得静默覆盖；建议返回冲突供用户选择。账号删除由 A 编排，各数据负责人清理本模块数据；部分失败必须可追踪、可重试，未清理完成不得显示全部完成。清理时限由团队另行冻结。

## 验收标准

最新逐项状态与剩余依赖见 [A 验收清单](../modules/account/acceptance-checklist.md)。未勾选的跨模块项目不能由 A 的测试替身或代码上传代替验收。

- [ ] A-01 新成员按 README 能启动前后端；缺少配置时有清晰提示；环境示例不包含真实密钥。
- [x] A-02 用户名密码可注册登录；重复用户名、错误密码、退出和过期会话均有明确处理；密码不明文存储或返回。
- [ ] A-03 游客可进入资料填写与匹配；生成简历和 AI 对话必须登录，服务端不能被绕过。
- [ ] A-04 登录后，游客资料和目标上下文保留；重复迁移不产生重复经历；已有账号冲突不静默覆盖。
- [ ] A-05 普通学生不能调用后台接口；管理员能查看、禁用和删除账号；禁用后既有会话也不能继续访问受限接口。
- [ ] A-06 普通管理员不能借用户管理功能随意浏览或修改学生简历、经历和照片。
- [ ] A-07 账号删除包含影响提示；各模块清理成功后才返回完成；中途失败可重试且不误删其他账号。
- [ ] A-08 在约定浏览器下，五个模块入口能够接入公共布局；公共错误响应可被各模块正确处理。
- [ ] A-09 身份伪造、跨用户访问、角色越权、重复登录迁移等检查有记录；业务资源归属检查与模块负责人共同验证。

## 必须遵守的协作原则

1. **不得擅自修改、删除、移动或批量格式化其他成员负责的代码、测试、迁移文件和文档。** 需要跨模块改动时，优先提交接口需求，由负责人修改；确需代改，事先取得负责人同意，并由其审核独立 PR。
2. 每个功能从最新 `main` 创建分支，例如 `feat/account-login`。禁止直接推送 `main`、强推共享分支、覆盖他人提交；通过 PR 合并。
3. A 只维护归属于 A 的公共文件。公共配置变化应说明对其他模块的影响，不能以集成为由直接重构其他模块。
4. 数据表和迁移文件按模块归属管理。不要修改已共享或已应用的迁移；变更新增迁移。账号删除、游客迁移必须通过模块接口，不跨模块写表。
5. 接口变更先与调用方约定字段、错误码和兼容方式。禁止单方面更名字段或改变返回含义。
6. 发生他人代码冲突时停止自行取舍，请负责人共同处理；禁止直接使用整文件覆盖消除冲突。
7. 不提交真实简历、照片、密码、令牌、服务密钥和本地数据库。测试使用虚构资料，日志不输出完整敏感内容。
8. PR 保持单一目的，写明变更、接口影响、迁移与配置要求、验证结果。原则上至少一名其他成员审核，涉及某模块必须由其负责人审核。
9. 个人目录可自由组织，但不得将模块业务塞入公共目录绕开所有权。公共基础能力新增前与使用方讨论。

仓库已提供文件归属、跨模块静态导入检查及 CI。GitHub 分支保护和 CODEOWNERS 尚需填入真实账号后另行配置，当前没有远端强制审批限制。

## 开发顺序与交付物

先交付可启动骨架、身份接口与错误约定，再完成登录和权限，随后与 B 联调游客迁移，最后完成用户后台、账号删除编排和全链路集成。

交付本模块前后端、迁移文件、接口示例、环境与启动说明、验收记录及 PR。接口示例必须包含成功、未登录、权限不足、禁用账号、迁移冲突和清理部分失败。

真实姓名、迁移冲突策略、账号删除清理时限、分支保护方式和开发排期由团队审核后填写，不默认已确定。

## 框架交付与业务实现边界

当前 A 已实现身份、权限与接续/删除编排；真实业务接口接入和联合验收仍按上方逐项清单跟进。测试通过不代替其他模块的真实资料、文件和异步任务验收。

开发前从本模块的公开 API 和页面开始；前端跨模块只从 `@/modules/account` 对应的公开入口被引用，后端只从 `com.jobassistant.modules.account.api` 被引用。业务实现放入自己 service 文件，不直接引用其他模块内部类。

新增文件后运行 `npm run docs:ownership`，提交前运行 `npm run check`。个人范围可用 `node scripts/ownership.mjs --member A --base main` 检查；全仓首次初始化提交涉及五人，不能按单一成员检查。

<!-- ownership:start -->
## 当前精确文件清单

此清单由 `npm run docs:ownership` 生成；新增文件仍由对应模块负责人拥有。修改本模块的新文件后重新生成即可，不必修改公共归属配置。

| 文件 | 职责 |
|---|---|
| `.editorconfig` | 统一编码和缩进 |
| `.env.example` | Compose 配置样例，Spring 启动另需环境变量 |
| `.gitattributes` | 跨平台换行与二进制文档属性 |
| `.github/CODEOWNERS.example` | 待真实 GitHub 账号填写的审批归属模板 |
| `.github/pull_request_template.md` | PR 负责人、接口影响和验证记录模板 |
| `.github/workflows/ci.yml` | 前端构建、后端测试及文件边界 CI |
| `.gitignore` | 忽略依赖、构建、私有资料和本地配置 |
| `AGENTS.md` | 后续开发与代码助手遵守的仓库规则 |
| `README.md` | 启动、验证及五人分工入口 |
| `backend/.mvn/wrapper/maven-wrapper.properties` | 官方 Maven Wrapper，固定构建工具 |
| `backend/mvnw` | 官方 Maven Wrapper，固定构建工具 |
| `backend/mvnw.cmd` | 官方 Maven Wrapper，固定构建工具 |
| `backend/pom.xml` | 后端依赖与 Java 21 编译目标 |
| `backend/src/main/java/com/jobassistant/JobAssistantApplication.java` | 后端启动入口，自动扫描业务模块 |
| `backend/src/main/java/com/jobassistant/config/SecurityConfig.java` | 公共访问边界，默认拒绝未配置业务接口 |
| `backend/src/main/java/com/jobassistant/modules/account/api/AccountApi.java` | 本模块公开 Java 接口，业务实现尚未完成 |
| `backend/src/main/java/com/jobassistant/modules/account/api/AdminUserPage.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/AdminUserSummary.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/CurrentActor.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/CurrentGuest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/CurrentUser.java` | 跨模块数据契约，字段变更需通知调用方 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/AccountContinuationCleanup.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/AccountDeletionAuthority.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/AccountDeletionParticipant.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/AccountWriteGuard.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/BackgroundResumeAdoption.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/ContinuationMetadata.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/DeletionParticipantResult.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/DeletionPhase.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/DeletionTaskContext.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/ProfileContinuationParticipant.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/api/orchestration/TargetContinuationParticipant.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/bootstrap/AdminBootstrapRunner.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/bootstrap/AdminBootstrapService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/domain/ContinuationRecords.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/repository/JdbcContinuationRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/service/ContinuationCleanupService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/service/ContinuationHttpException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/service/ContinuationParticipantInvoker.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/service/ContinuationService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/web/ContinuationController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/web/ContinuationExceptionHandler.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/web/ContinuationRequests.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/continuation/web/ContinuationViews.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionContextAuthority.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionExceptionHandler.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionProperties.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionRegistry.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/DeletionWorker.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/JdbcDeletionRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/deletion/UnavailableDeletionRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/domain/AccountGuest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/domain/AccountPrincipal.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/domain/AccountUser.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/domain/GuestPrincipal.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/domain/JobApplication.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/repository/AccountRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/repository/GuestRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/repository/JdbcAccountRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/repository/JdbcGuestRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/repository/JobApplicationRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/repository/UnavailableAccountRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/repository/UnavailableGuestRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/security/AccountAuthProperties.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/security/AccountGuestProperties.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/security/AccountRequestFilter.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/security/AccountSecurityResponses.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/security/AccountSessionFilter.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/security/AccountSessionService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/security/GuestIdentityFilter.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/service/AccountAvatarService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/service/AccountException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/service/AccountService.java` | 身份查询与登录业务，当前调用明确返回未实现错误 |
| `backend/src/main/java/com/jobassistant/modules/account/service/AccountWriteGuardService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/service/AuthenticationService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/service/BackgroundResumeAdoptionService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/service/GuestIdentityService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/service/GuestRateLimitException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/service/GuestTransferService.java` | 调用 B 的迁移接口，协调登录后资料接续，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/account/service/JobApplicationService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/service/UserAdminService.java` | 账号禁用及跨模块删除编排，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/account/web/AccountAvatarController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/web/AccountBusinessExceptionHandler.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/web/AccountController.java` | 账号与权限 HTTP 控制器，当前仅公开开发状态 |
| `backend/src/main/java/com/jobassistant/modules/account/web/AccountExceptionHandler.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/web/CredentialsRequest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/web/EmptyAccountRequest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/web/JobApplicationController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/web/PasswordChangeRequest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/web/UserAdminController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/account/web/UserStatusRequest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/shared/api/ApiResponse.java` | 统一 JSON 响应 |
| `backend/src/main/java/com/jobassistant/shared/api/ModuleStatus.java` | 无用户数据的模块状态响应 |
| `backend/src/main/java/com/jobassistant/shared/error/GlobalExceptionHandler.java` | 统一未实现错误，避免用成功响应伪装业务 |
| `backend/src/main/java/com/jobassistant/shared/error/ModuleApiException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/shared/error/ModuleNotReadyException.java` | 未完成业务的明确异常 |
| `backend/src/main/java/com/jobassistant/shared/web/HealthController.java` | 应用存活接口，不伪装成数据库健康检查 |
| `backend/src/main/resources/application-account-admin-bootstrap.yml` | 一次性管理员初始化配置，不启动网页服务 |
| `backend/src/main/resources/application-local.yml` | 不依赖数据库的骨架联调模式 |
| `backend/src/main/resources/application-mysql.yml` | 显式启用的 MySQL 与 Flyway 配置，无默认密码 |
| `backend/src/main/resources/application.yml` | 公共应用设置与本地默认模式 |
| `backend/src/main/resources/db/migration/account/README.md` | 本模块 SQL 迁移位置及命名规则 |
| `backend/src/main/resources/db/migration/account/V202610101148531__create_account_user.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/account/V202610101602321__add_account_management.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/account/V202610101606171__create_account_guest.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/account/V202610141117481__account_continuation.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/account/V202610141120501__add_account_deletion.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/account/V202611030030001__add_account_avatar.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/account/V202612161856451__create_job_applications.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/architecture/ScaffoldHttpTest.java` | 五模块 HTTP 联调与安全默认拒绝测试 |
| `backend/src/test/java/com/jobassistant/modules/account/AccountAccessHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/AccountAuthHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/AccountControllerTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/AccountDeletionTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/AccountModuleTest.java` | 本模块测试入口，保证骨架不会返回虚假业务成功 |
| `backend/src/test/java/com/jobassistant/modules/account/AccountServiceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/AccountWriteGuardTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/AdminBootstrapServiceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/AdminManagementHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/AuthenticationServiceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/ContinuationIntegrationTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/ContinuationMissingParticipantHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/GuestHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/GuestIdentityFilterTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/GuestIdentityServiceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/GuestLocalHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/GuestWriteGuardTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/JdbcAccountRepositoryTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/JdbcGuestRepositoryTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/account/JobApplicationHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `compose.yaml` | 独立 MySQL 8.4 开发容器，默认 3307 不占本机 3306 |
| `config/ownership.json` | 所有文件的归属规则、成员映射和用途 |
| `design-qa.md` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `docs/24050134-杨帆-需求分析实践报告.docx` | 项目文档 |
| `docs/24050134-杨帆-需求分析实践报告.pdf` | 项目文档 |
| `docs/architecture.md` | 技术、数据与模块协作边界说明 |
| `docs/build_requirements.py` | 项目文档 |
| `docs/modules/account/README.md` | 本模块接口、示例及开发说明 |
| `docs/modules/account/acceptance-checklist.md` | 项目文档 |
| `docs/modules/account/access-verification.md` | 项目文档 |
| `docs/modules/account/auth-verification.md` | 项目文档 |
| `docs/modules/account/design.md` | 项目文档 |
| `docs/modules/account/integration-tasks.md` | 项目文档 |
| `docs/modules/account/interface-draft.md` | 项目文档 |
| `docs/modules/account/main-integration-20261028.md` | 项目文档 |
| `docs/modules/account/new-user-workflows-20261111.md` | 项目文档 |
| `docs/modules/account/orchestration-handoff.md` | 项目文档 |
| `docs/modules/account/orchestration-verification.md` | 项目文档 |
| `docs/modules/account/startup-and-database-recovery-20261102.md` | 项目文档 |
| `docs/team/A_账号权限与项目基础.md` | 本成员分工、验收与文件清单 |
| `docs/verification.md` | 框架验证结果与未验证限制 |
| `docs/《软件工程实践》-需求分析.docx` | 项目文档 |
| `docs/大学生智能求职助手_需求分析文档_V1.0.docx` | 项目文档 |
| `frontend/index.html` | 网页入口 |
| `frontend/package-lock.json` | 锁定前端依赖，仅 A 更新 |
| `frontend/package.json` | 前端依赖、版本与启动命令 |
| `frontend/src/App.vue` | 公共布局与五模块导航 |
| `frontend/src/env.d.ts` | Vite 类型声明 |
| `frontend/src/main.ts` | Vue 应用启动 |
| `frontend/src/modules/account/adminUsers.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/adminUsers.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/api/client.ts` | 本模块 HTTP 调用入口，业务接口由负责人补充 |
| `frontend/src/modules/account/api/types.ts` | 与后端公开契约对应的类型，修改需协调调用方 |
| `frontend/src/modules/account/applications.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/applications.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/assets/journey-map.webp` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/avatar.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/avatar.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/AccountAvatar.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/AccountProfileSections.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/AccountWorkspace.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/AppNavigation.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/ApplicationCalendar.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/ApplicationEditor.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/AvatarSettings.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/DeletionJobPanel.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/FeatureLoginDialog.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/JobMatchAnimation.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/JourneyReturnBar.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/MarketCompanyCarousel.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/MarketFooter.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/components/PasswordChangeForm.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/continuation.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/continuation.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/continuationBridge.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/deletion.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/deletion.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/featureLoginPrompt.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/index.ts` | 本模块唯一跨模块公开入口 |
| `frontend/src/modules/account/journey.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/journey.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/AccountPage.vue` | 注册、登录、退出与游客登录续接页面 |
| `frontend/src/modules/account/pages/ApplicationsPage.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/ContinuationPage.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/DeletionJobPage.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/DeletionJobsPage.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/JourneyPage.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/MarketHomePage.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/UserAdminPage.vue` | 账号状态、禁用与删除编排页面 |
| `frontend/src/modules/account/pages/account-settings.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/applications.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/home.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pages/market-home.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pendingContinuation.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/pendingContinuation.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/routeAccessPolicy.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/routeAccessPolicy.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/routes.ts` | 本模块路由，可独立增加页面 |
| `frontend/src/modules/account/session.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/session.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/useAccountProfileOverview.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/useAccountProfileOverview.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/useJourneyResources.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/useJourneyResources.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/validation.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/validation.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/workflowLabels.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/account/workflowReferences.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/router/index.ts` | 仅组合模块公开路由，导航入口由 A 维护 |
| `frontend/src/shared/api/http.test.ts` | 请求成功、认证失败和代理错误测试 |
| `frontend/src/shared/api/http.ts` | 统一响应与错误处理，不包含业务身份推断 |
| `frontend/src/shared/assets/falcon.svg` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/shared/assets/jianji-logo.svg` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/shared/components/ModuleWorkspace.vue` | 通用开发占位视图及真实状态接口检查 |
| `frontend/src/shared/components/NotFound.vue` | 未知路由页面 |
| `frontend/src/shared/types/module.ts` | 模块联调状态契约 |
| `frontend/src/styles/admin.css` | 管理中心共用的页面布局、面板、表单、状态和表格样式 |
| `frontend/src/styles/base.css` | 全局基础样式，模块使用 scoped 样式 |
| `frontend/src/styles/hero-scenery.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/tsconfig.json` | TypeScript 严格检查和别名 |
| `frontend/vite.config.ts` | 前端别名、开发端口与后端代理 |
| `package.json` | 仓库级检查命令，不承载业务依赖 |
| `scripts/check-boundaries.mjs` | 前端与 Java 跨模块静态依赖检查 |
| `scripts/dev-backend.ps1` | Windows 后端启动与 Java 临时目录兼容处理 |
| `scripts/dev-processes.ps1` | 运行锁、进程记录、身份检查和就绪检测 |
| `scripts/ownership.mjs` | 归属覆盖、精确文件清单与个人越界检查 |
| `scripts/start-dev.ps1` | 一键检查依赖、构建并在后台启动前后端 |
| `scripts/stop-dev.ps1` | 仅停止身份验证匹配的本项目进程树 |
| `scripts/tests/collaboration.test.mjs` | 验证越界、重命名和内部导入被拒绝 |
| `scripts/tests/dev-environment.test.ps1` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `scripts/tests/dev-processes.test.ps1` | Windows 生命周期与防误杀保护测试 |

<!-- ownership:end -->
