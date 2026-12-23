# 成员 E AI 优化评分与证件照分工

项目：大学生智能求职助手  
版本：分工与框架文件归属 V1.1  
日期：2026年10月10日  
负责人：成员 E，真实姓名待团队填写

你负责围绕当前简历的 AI 对话、修改建议、事实校验、评分和独立证件照工具。输出修改候选，不直接保存或覆盖正式简历。技术栈已确定为 Vue 3、TypeScript、Spring Boot 和 MySQL，以下目录已落地；具体文件清单见文末。

## 负责模块

| 工作项 | 具体范围 |
|---|---|
| AI 对话 | 开启和结束会话、多轮消息、与当前简历相关的讨论、会话状态和失败恢复 |
| 批量修改 | 用户结束后提取本轮需求、识别冲突、生成修改候选和修改记录 |
| 事实一致性 | 对照 B 的事实核对新增技能、职责、单位、时间与成果；供首次生成和后续修改共用 |
| 简历评分 | 针对简历及目标给出多维和综合评分、问题建议，单项建议带入优化流程 |
| AI 证件照 | 独立上传、背景和裁剪、换正式服装、面部美化、发型调整、预览保存及删除原图 |
| 模块界面 | 对话与评分组件、证件照页面；D 负责在工作台中接入组件 |

不负责 PDF 经历解析、岗位 JD 解析、匹配规则和首次简历生成。这些 AI 业务分别由 B、C、D 管理；公共 AI 客户端若确有共用需要，由 A 协调抽取，不能把所有业务集中到 E。

## 代码与数据归属

- 业务代码：`frontend/src/modules/ai-tools/`、`backend/src/main/java/com/jobassistant/modules/aitools/`。
- 模块文档与测试：`docs/modules/ai-tools/`、`backend/src/test/java/com/jobassistant/modules/aitools/`。
- 数据所有权：会话与消息、提取的修改清单、候选结果、校验记录、评分、照片原件和生成结果、AI 任务状态。
- E 可以保存候选任务结果，但不得直接写 D 的简历和版本表，也不得把新事实自动回写 B 的经历库。
- 对话 UI 在 E 目录维护；工作台的布局、预览和确认按钮行为由 D 维护，避免共同编辑同一个页面文件。

## 与其他成员的接口交接

| 对接成员 | E 提供 | 对方提供 |
|---|---|---|
| A | 工具路由、服务配置需求、本模块账号数据清理能力 | 可信身份、文件权限基础、公共配置 |
| B | 待用户核对的事实冲突 | 已确认事实、来源标识和技能熟练度 |
| C | 评分所需岗位字段与规则复用需求 | 目标要求及可复用匹配计算能力 |
| D | 校验接口、修改候选与清单、评分组件、照片引用 | 当前简历、目标、事实、版本及修订标识、正式保存结果 |

修改候选应包含任务标识、基准版本与修订标识、修改后内容、修改清单、事实依据和未解决冲突。内容结构与 D 共同冻结。结束会话触发生成候选；用户确认后由 D 保存并通知 E 结果，E 不把“候选生成成功”显示为“简历已保存”。

## 验收标准

2026-10-27 本地基础版进展：对话、结束提取需求、独立事实审查、候选预览和导出已在 E 实现，详见 [对话闭环说明](../modules/ai-tools/copilot.md)。DeepSeek 密钥默认留空，测试夹具不等同于真实 AI 效果验收；手动事实来源和真实模块来源严格区分。下列全量验收项仍需真实账号与 A/B/D 联调、持久化及样例验收，未因基础版完成而全部勾选。

同日本地评分进展：已实现固定等级/权重的四维质量分、综合分、可选核心岗位证据覆盖、版本与目标绑定，以及单项建议带入独立对话并继续事实校验。规则与跨模块影响见 [评分说明](../modules/ai-tools/scoring.md)。真实账号、正式数据接口及实网 DeepSeek 效果仍待联调，因此 E-08/E-09 不在此直接宣称全量验收完成。

- [ ] E-01 未登录不能进入 AI 对话；各用户会话、任务、评分和照片相互隔离，无法通过替换 ID 越权访问。
- [ ] E-02 对话期间仅讨论，正式简历保持不变；用户结束后只分析本轮记录，不把其他会话内容混入。
- [ ] E-03 多项需求可提取成清单并生成候选；相互矛盾或无法执行的要求明确标记，不能擅自选择改变事实的解释。
- [ ] E-04 返回候选包含 D 所需的基准、修订和任务标识；重复结束操作避免重复任务；不会直接创建正式简历版本。
- [ ] E-05 请求虚构实习、未掌握技能、未提供的性能提升数字时，校验返回冲突并阻止这些内容作为通过候选；提示补充真实资料。
- [ ] E-06 原事实仅为“负责前端”时，不自行加 Vue 或 React；事实校验说明具体冲突位置和依据，不能只返回无法解释的总分。
- [ ] E-07 对话中的事实纠正不会自动覆盖经历库；未确认新增事实提示去经历库补充，并在更新后重新生成候选。
- [ ] E-08 评分绑定正确的简历版本、修订内容和目标，包含维度、综合分及可执行建议；无目标时不伪造岗位匹配评分。
- [ ] E-09 点击单项优化建议进入对话或候选流程，仍经过事实校验和 D 的预览确认；不为提高量化分捏造数字。
- [ ] E-10 照片工具独立于简历上传；所选背景、裁剪、正式换装、美化和发型调整能按约定样例验收，保留本人可辨识特征。
- [ ] E-11 生成照片由用户预览保存并选择是否使用；删除原照片后已保存结果仍可用；不能自动替换简历照片。
- [ ] E-12 AI 超时、无效结构、图像失败可提示和重试，保留原简历与原照片；提供状态，不把失败任务显示为成功。
- [ ] E-13 提供对话正常与冲突样例、虚构事实拦截记录、评分样例、获准使用的照片效果样例及跨用户权限验收记录。

## 必须遵守的协作原则

1. **不得擅自修改、删除、移动或批量格式化其他成员负责的代码、测试、迁移文件和文档。** 工作台改动交 D 处理；代改须事先取得负责人同意，并由其审核独立 PR。
2. 从最新 `main` 创建功能分支，例如 `feat/ai-tools-resume-chat`。禁止直接推送 `main`、强推共享分支或覆盖他人提交；通过 PR 合并。
3. 新增模型、图像服务 SDK 和环境配置需求提交 A，由 A 修改公共依赖、锁文件和配置；密钥只能保留在服务端。
4. 只维护本模块表和迁移，不跨模块写表；禁止直接更新简历或事实。已共享或已应用的迁移使用新增文件变更。
5. 与 D 共同确定候选协议，与 C 约定匹配维度规则；接口、评分字段或候选内容结构变化必须先协调。
6. 发生其他成员代码冲突时由负责人共同处理，不整文件覆盖；对话与评分组件样式不得污染全局。
7. 不提交真实照片、简历、完整聊天日志、令牌或密钥；外部请求仅传任务所需信息，验收资料必须虚构或有权使用。
8. PR 写明变更、接口影响、模型和配置需求、验证结果；至少一人审核，跨模块内容由对应负责人审核。
9. AI 可以重写表达，不能编造事实。校验只能证明与已确认资料的一致性，不宣称已验证用户经历在现实中真实发生。
10. 所有自动修改都止于候选输出，正式简历由 D 在用户确认后保存；评分建议和照片选择也不能绕过用户操作。

仓库已提供文件归属、跨模块静态导入检查及 CI。GitHub 分支保护和 CODEOWNERS 尚需填入真实账号后另行配置，当前没有远端强制审批限制。

## 开发顺序与交付物

先与 D 固定候选和校验协议，提供模拟接口供工作台联调；再打通真实会话与结束触发、事实校验、评分；证件照服务可行性在早期验证，随后完善独立页面和结果管理。

交付前后端代码、组件使用说明、接口与候选样例、校验及评分口径、迁移、服务配置说明、异常与照片效果验收记录和 PR。

真实姓名、模型与图像服务、评分维度权重、会话保留期、超时重试策略、证件照登录门槛、尺寸和文件格式由团队审核后冻结。

## 框架交付与业务实现边界

当前已提供页面入口、模块状态接口、类型契约、服务实现位置、测试入口和迁移目录。原有业务验收项仍保留为未完成，不代表框架生成后就已经实现。

开发前从本模块的公开 API 和页面开始；前端跨模块只从 `@/modules/ai-tools` 对应的公开入口被引用，后端只从 `com.jobassistant.modules.aitools.api` 被引用。业务实现放入自己 service 文件，不直接引用其他模块内部类。

新增文件后运行 `npm run docs:ownership`，提交前运行 `npm run check`。个人范围可用 `node scripts/ownership.mjs --member E --base main` 检查；全仓首次初始化提交涉及五人，不能按单一成员检查。

<!-- ownership:start -->
## 当前精确文件清单

此清单由 `npm run docs:ownership` 生成；新增文件仍由对应模块负责人拥有。修改本模块的新文件后重新生成即可，不必修改公共归属配置。

| 文件 | 职责 |
|---|---|
| `backend/src/main/java/com/jobassistant/modules/aitools/api/AiToolsApi.java` | 本模块公开 Java 接口，业务实现尚未完成 |
| `backend/src/main/java/com/jobassistant/modules/aitools/api/ChangeProposal.java` | 跨模块数据契约，字段变更需通知调用方 |
| `backend/src/main/java/com/jobassistant/modules/aitools/api/CopilotModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/api/PhotoAsset.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/api/PhotoEdit.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/api/ScoreModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/domain/CopilotState.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/repository/CopilotStore.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/repository/MemoryCopilotStore.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/repository/MysqlCopilotStore.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/repository/ResumeAdoptionQueue.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/AiToolsAccountAccess.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/AiToolsAccountDeletionParticipant.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/AiToolsService.java` | 修改候选的公开查询接口，当前调用明确返回未实现错误 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/ChatService.java` | 本轮会话与结束后的修改需求提取，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/CopilotException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/DeepSeekClient.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/FactCheckService.java` | 生成文本与确认事实的一致性校验，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/HivisionPhotoClient.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/ModelEvidence.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/PendingCandidate.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/PhotoException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/PhotoService.java` | 照片处理任务、原件与生成结果管理，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/ReplyJsonStream.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/ResumeAdoptionWorker.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/ResumeAgentPrompt.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/ResumeFactClaims.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/ScoreEvidence.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/ScoringService.java` | 绑定简历修订与岗位目标的评分，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/aitools/service/TranslationService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/web/AiToolsController.java` | AI 优化与工具 HTTP 控制器，当前仅公开开发状态 |
| `backend/src/main/java/com/jobassistant/modules/aitools/web/CopilotCacheFilter.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/web/CopilotController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/web/CopilotExceptionHandler.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/web/PhotoController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/web/PhotoExceptionHandler.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/aitools/web/TranslationController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/aitools/README.md` | 本模块 SQL 迁移位置及命名规则 |
| `backend/src/main/resources/db/migration/aitools/V202610281430005__persist_copilot_documents.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/aitools/V202611251130005__resume_adoption_queue.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/aitools/V202611251131005__align_legacy_adoption_time.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/AccountTestLogin.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/AgentContentLimitsTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/AgentStreamHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/AgentStreamWorkflowTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/AiToolsAccountAccessTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/AiToolsHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/AiToolsModuleTest.java` | 本模块测试入口，保证骨架不会返回虚假业务成功 |
| `backend/src/test/java/com/jobassistant/modules/aitools/AnswerSyncMysqlIT.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/CompanyExperienceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/CopilotHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/CopilotPersistenceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/CopilotRestrictedProfileTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/CopilotStateTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/CopilotWorkflowTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/DeepSeekClientTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/DeepSeekStreamTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/HivisionPhotoClientTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/PhotoHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/PhotoRestrictedProfileTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/PhotoServiceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/ReplyJsonStreamTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/ResumeAdoptionMysqlIT.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/ScoringHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/ScoringServiceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/TranslationHttpTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/TranslationServiceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/aitools/service/ResumeFactClaimsTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `docs/modules/ai-tools/README.md` | 本模块接口、示例及开发说明 |
| `docs/modules/ai-tools/copilot.env.example` | 项目文档 |
| `docs/modules/ai-tools/copilot.md` | 项目文档 |
| `docs/modules/ai-tools/github-sync-20261028.md` | 项目文档 |
| `docs/modules/ai-tools/mysql-local-verification.md` | 项目文档 |
| `docs/modules/ai-tools/persistence.md` | 项目文档 |
| `docs/modules/ai-tools/photo-editor-20261104.md` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/.gitignore` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/SOURCES.md` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/outfit.py` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/photo_editor.py` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/photo_engine.py` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/requirements.lock.txt` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/setup-outfit.ps1` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/setup-photo.ps1` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/start-photo.ps1` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/stop-photo.ps1` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/test_outfit.py` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/test_photo_editor.py` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/verify-outfit.py` | 项目文档 |
| `docs/modules/ai-tools/photo-runtime/verify-photo.py` | 项目文档 |
| `docs/modules/ai-tools/resume-agent-20261111.md` | 项目文档 |
| `docs/modules/ai-tools/scoring.md` | 项目文档 |
| `docs/modules/ai-tools/verify-mysql.py` | 项目文档 |
| `docs/modules/ai-tools/workspace-plan-20261111.md` | 项目文档 |
| `docs/team/E_AI优化评分与证件照.md` | 本成员分工、验收与文件清单 |
| `frontend/src/modules/ai-tools/api/accountRequest.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/client.ts` | 本模块 HTTP 调用入口，业务接口由负责人补充 |
| `frontend/src/modules/ai-tools/api/copilot.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/copilot.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/photo.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/photo.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/score.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/score.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/stream.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/stream.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/translation.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/api/types.ts` | 与后端公开契约对应的类型，修改需协调调用方 |
| `frontend/src/modules/ai-tools/components/ConversationReview.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/components/ConversationReview.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/components/PhotoEditor.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/components/ResumeCopilotPanel.vue` | E 维护的对话面板公开组件，D 仅接入 |
| `frontend/src/modules/ai-tools/components/ResumeScorePanel.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/components/ResumeScorePanel.vue` | E 维护的评分面板公开组件，D 仅接入 |
| `frontend/src/modules/ai-tools/components/vueTestEnvironment.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/components/vueTestRenderer.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/composables/useResumeChat.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/composables/useResumeChat.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/composables/useWorkspace.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/conversation.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/index.ts` | 本模块唯一跨模块公开入口 |
| `frontend/src/modules/ai-tools/model/markdown.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/model/markdown.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/model/photoEditor.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/model/photoEditor.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/model/reviewText.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/model/textDiff.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/model/workspace.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/model/workspace.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/pages/AiToolsPage.vue` | 会话管理、修改清单、事实校验与评分页面 |
| `frontend/src/modules/ai-tools/pages/AiWorkspaceLayout.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/pages/PhotoPage.vue` | 独立上传、生成预览、原图删除与结果管理页面 |
| `frontend/src/modules/ai-tools/pages/TranslationPage.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/routes.ts` | 本模块路由，可独立增加页面 |
| `frontend/src/modules/ai-tools/utility-panels.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/ai-tools/workspace.css` | 按文件名承担对应工程职责；变更由所属成员审核 |

<!-- ownership:end -->
