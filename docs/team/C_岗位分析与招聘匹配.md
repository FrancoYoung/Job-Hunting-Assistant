# 成员 C 岗位分析与招聘匹配分工

项目：大学生智能求职助手  
版本：分工与框架文件归属 V1.1  
日期：2026年10月10日  
负责人：成员 C，真实姓名待团队填写

你负责岗位能力画像、真实招聘职位和人岗匹配，为简历生成提供明确目标。岗位方向与具体招聘职位分别建模，匹配数值由规则计算。技术栈已确定为 Vue 3、TypeScript、Spring Boot 和 MySQL，以下目录已落地；具体文件清单见文末。

## 负责模块

| 工作项 | 具体范围 |
|---|---|
| 岗位库 | 分类、具体方向、核心技能、加分技能、职责、相关能力和学习建议 |
| JD 解析 | 粘贴 JD、结构化提取、原文保留、核心与加分要求区分、无效输入处理 |
| 人岗匹配 | AI 提取规范化、规则算分、事实证据、原因、能力差距和学习建议 |
| 招聘职位 | 网站采集、标准化、去重、有效状态、管理员手工录入保底 |
| 筛选推荐 | 岗位方向、技能、城市、学历／年级等条件，职位列表与详情 |
| 管理后台 | 岗位分类与画像管理、招聘职位管理，不包括用户账号管理 |

不负责修改用户技能、生成简历或评价整份简历。C 的匹配结果与 E 的简历评分是两个输出，不能互相冒充。JD 解析和岗位侧 AI 提取由 C 维护。

## 代码与数据归属

- 业务代码：`frontend/src/modules/jobs/`、`backend/src/main/java/com/jobassistant/modules/jobs/`。
- 模块文档与测试：`docs/modules/jobs/`、`backend/src/test/java/com/jobassistant/modules/jobs/`。
- 数据所有权：岗位分类、画像、招聘职位、JD 原文与解析结果、匹配结果、采集状态和本模块规则配置。
- 岗位及招聘后台页面放在本模块，不修改 A 的用户后台页面；导航接入交 A 完成。
- 不修改 B 的档案，不写 D 的简历或 E 的评分数据。匹配结果应记录输入依据和规则版本。

## 与其他成员的接口交接

| 对接成员 | C 提供 | 对方提供 |
|---|---|---|
| A | 模块路由、管理员权限需求、本模块账号数据清理接口 | 登录身份、管理员权限与公共配置 |
| B | 期望岗位可选项、匹配字段需求 | 经确认事实、技能证据及求职偏好 |
| D | 统一目标结构、JD 原文、要求清单与目标快照标识 | 简历生成目标的字段需求 |
| E | 目标要求、匹配规则说明及可复用的规则计算能力 | 简历评分中岗位匹配维度的调用需求 |

目标结构至少表达名称、来源类型、职责、核心要求、加分要求、明确约束和未知字段。匹配输出至少包含分值、规则版本、匹配证据、缺口和学习建议。结构化输入与配置完全相同时应得到相同分值；AI 提取阶段的不确定性不能混同于规则计算。

## 验收标准

- [ ] C-01 管理员可新增、修改和删除岗位分类与完整画像；普通学生无法调用管理接口。
- [ ] C-02 岗位方向与具体公司职位分别展示；用户能选择推荐、自选方向或粘贴 JD，不强制经过推荐。
- [ ] C-03 JD 中“Java 必需、Redis 优先”能区分核心与加分项；未写学历不擅自补成硬要求，无有效要求不输出虚构分值。
- [ ] C-04 固定结构化输入及规则版本可复算匹配分；边界含无要求、无技能证据和部分匹配；分母为空时返回不可计算。
- [ ] C-05 每项已匹配能力能关联用户事实；未提供证据与明确不会分开表示；学习建议不写入经历库或简历。
- [ ] C-06 推荐考虑方向、技能、城市、学历／年级；硬筛选与排序规则有说明；未知要求不得显示为已满足。
- [ ] C-07 无符合职位时有空状态；职位详情显示来源和更新信息；过期状态不会被当作有效招聘。
- [ ] C-08 约定来源的真实采集路径通过验证，重复数据得到处理；不能只用硬编码样例宣称已完成采集。
- [ ] C-09 自动采集失败时管理员仍可手工增改删职位，前台可查看并作为简历目标；错误状态可追踪。
- [ ] C-10 公共岗位更新或删除不破坏历史简历的目标说明；对 D、E 提供可保存的目标快照。
- [ ] C-11 提供可重复的匹配样例、筛选样例、采集成功与失败记录、后台越权检查记录。

## 必须遵守的协作原则

1. **不得擅自修改、删除、移动或批量格式化其他成员负责的代码、测试、迁移文件和文档。** 跨模块需要通过需求和接口协商；代改须事先取得负责人同意，并由其审核独立 PR。
2. 从最新 `main` 建功能分支，例如 `feat/jobs-matching`。禁止直接推送 `main`、强推共享分支或覆盖他人提交；通过 PR 合并。
3. 公共依赖、锁文件、主路由、构建和环境配置交 A 维护。采集或 AI 服务新增依赖时先提交需求，不能自行改公共文件。
4. 只维护岗位模块的表和迁移，不跨模块写表；已共享或已应用的迁移不得回改，使用新增迁移。
5. 目标结构、匹配接口及枚举值变更需提前通知 B、D、E 并约定兼容方式；未经协商不重命名公共字段。
6. 冲突涉及他人代码时请对应负责人处理，不选择整文件覆盖；不将岗位业务放入公共组件绕过归属。
7. 不提交招聘网站账号、Cookie、密钥或真实学生资料；采集失败使用手工保底，不以绕过登录或验证码作为实现前提。
8. PR 说明规则变化、接口影响、迁移与配置、验证结果；至少一人审核，跨模块改动由对应负责人审核。
9. 不用大模型随意生成匹配百分比，不把能力缺口包装成用户已掌握技能，不将匹配度解释为录用概率。

仓库已提供文件归属、跨模块静态导入检查及 CI。GitHub 分支保护和 CODEOWNERS 尚需填入真实账号后另行配置，当前没有远端强制审批限制。

## 开发顺序与交付物

先交付岗位目标结构及种子画像，打通手工职位和确定性匹配，再完成 JD 解析、采集及后台。采集可行性应在早期验证；手工录入是降级方案，不默认免除采集验收。

交付前后端代码、画像种子数据、规则说明、接口样例、迁移、采集运行说明、匹配与筛选验收记录和 PR。

真实姓名、首批岗位数量、权重、学历与城市筛选规则、采集来源及频率、过期判定和匹配结果保留策略由团队审核后冻结。

## 框架交付与业务实现边界

2026年10月28日多企业采集补充：仅在 C 内新增腾讯音乐、网易国内实习、联想国内应届生三个官方适配器；后台可选择来源，一键启动异步更新、查看分来源结果，保留人工修订与归档。实际采集使用同一服务入库 MySQL；权限和按钮流程由自动化测试验证，未创建网站管理员或绕过 A 登录，详见 [一键采集运行说明](../modules/jobs/public-collection.md)。

2026年10月28日数据接入补充：从腾讯音乐官方公开校招接口实际采集并导入3分类、12参考画像、30国内实习／校招职位，前端已展示并核验筛选和来源详情。复核周期与企业截止日期分开表达；脚本支持幂等导入并保护人工修改，详见 [公开数据接入](../modules/jobs/public-data.md)。当前没有启用定时采集，真实档案匹配仍等待 B 与 AI 服务。

2026年10月28日补充：仅在 C 范围修复推荐筛选条件丢失、游客私有请求误触发登录过期、JD 匹配入口和三页导航，新增前置服务状态与人工路径说明。具体页面顺序、测试结果及 A/B/D 待配合事项见 [流程与协作清单](../modules/jobs/integration-handoff.md)。这些修复不代表真实档案、AI、游客迁移和简历生成已全部验收。

2026年10月14日已实现 C 的岗位维护、JD 核对、匹配、快照、推荐、采集适配器、存储适配器和四个业务页面，具体范围及接口见 docs/modules/jobs/README.md。用户确认由 A 接通身份和访问规则，外部 AI 与采集来源先提供配置接口和手工保底。A/B 联调、真实 MySQL、真实 AI、指定来源采集和游客流程尚未验收，所以正式验收项仍保留未勾选。下方自动清单的用途描述来自公共骨架配置，当前实现状态以模块 README 为准。

开发前从本模块的公开 API 和页面开始；前端跨模块只从 `@/modules/jobs` 对应的公开入口被引用，后端只从 `com.jobassistant.modules.jobs.api` 被引用。业务实现放入自己 service 文件，不直接引用其他模块内部类。

新增文件后运行 `npm run docs:ownership`，提交前运行 `npm run check`。个人范围可用 `node scripts/ownership.mjs --member C --base main` 检查；全仓首次初始化提交涉及五人，不能按单一成员检查。

<!-- ownership:start -->
## 当前精确文件清单

此清单由 `npm run docs:ownership` 生成；新增文件仍由对应模块负责人拥有。修改本模块的新文件后重新生成即可，不必修改公共归属配置。

| 文件 | 职责 |
|---|---|
| `backend/src/main/java/com/jobassistant/modules/jobs/api/JobTarget.java` | 跨模块数据契约，字段变更需通知调用方 |
| `backend/src/main/java/com/jobassistant/modules/jobs/api/JobTargetDetails.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/api/JobsApi.java` | 本模块公开 Java 接口，业务实现尚未完成 |
| `backend/src/main/java/com/jobassistant/modules/jobs/api/JobsDataLifecycleApi.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/domain/CampusCollectionModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/domain/EvidenceBatch.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/domain/JobModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/domain/MatchResult.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/domain/MatchingRule.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/domain/Requirement.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/domain/TargetRequirements.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/integration/CampusHttpClient.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/integration/CampusJobsSource.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/integration/JobsAiClient.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/integration/JsonRecruitmentSource.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/integration/OfficialCampusJobsSource.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/integration/RecruitmentSource.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/repository/JobsStore.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/repository/LocalJobsStore.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/repository/MysqlJobsStore.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/CampusCollectionService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/CampusJobImporter.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/CampusJobNormalizer.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/CatalogSeedService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/CatalogService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/EvidenceNormalizer.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/JdParserService.java` | JD 结构化提取，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/JobRecords.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/JobsAccess.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/JobsAccountDeletionParticipant.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/JobsDataLifecycleService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/JobsException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/JobsService.java` | 目标岗位快照，当前调用明确返回未实现错误 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/JobsTargetContinuationParticipant.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/MarketHome.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/MatchingService.java` | 基于证据和版本化规则计算匹配度，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/RecommendationEvidence.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/RecommendationService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/service/RecruitmentService.java` | 职位采集、标准化、去重与手工维护，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/jobs/web/CampusCollectionController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/web/JobsBusinessController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/jobs/web/JobsController.java` | 岗位与匹配 HTTP 控制器，当前仅公开开发状态 |
| `backend/src/main/java/com/jobassistant/modules/jobs/web/JobsErrorHandler.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/jobs/README.md` | 本模块 SQL 迁移位置及命名规则 |
| `backend/src/main/resources/db/migration/jobs/V202610141940003__create_jobs_document.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/jobs/V202611152005001__set_public_recruitment_deadline.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/jobs/CampusCollectionTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/jobs/JobsIntegrationConfigurationTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/jobs/JobsModuleTest.java` | 本模块测试入口，保证骨架不会返回虚假业务成功 |
| `backend/src/test/java/com/jobassistant/modules/jobs/JobsStoreTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/jobs/JobsWorkflowTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/jobs/MatchingServiceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/jobs/integration/OfficialCampusJobsSourceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `docs/modules/jobs/.gitignore` | 项目文档 |
| `docs/modules/jobs/README.md` | 本模块接口、示例及开发说明 |
| `docs/modules/jobs/collect_public_jobs.py` | 项目文档 |
| `docs/modules/jobs/data/collection-verification.json` | 项目文档 |
| `docs/modules/jobs/data/public-jobs.json` | 项目文档 |
| `docs/modules/jobs/design.md` | 项目文档 |
| `docs/modules/jobs/integration-handoff.md` | 项目文档 |
| `docs/modules/jobs/public-collection.md` | 项目文档 |
| `docs/modules/jobs/public-data.md` | 项目文档 |
| `docs/modules/jobs/tests/test_public_jobs.py` | 项目文档 |
| `docs/team/C_岗位分析与招聘匹配.md` | 本成员分工、验收与文件清单 |
| `frontend/src/modules/jobs/api/business.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/api/business.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/api/client.ts` | 本模块 HTTP 调用入口，业务接口由负责人补充 |
| `frontend/src/modules/jobs/api/marketHome.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/api/types.ts` | 与后端公开契约对应的类型，修改需协调调用方 |
| `frontend/src/modules/jobs/assets/lenovo-brand.jpg` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/assets/netease-brand.png` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/CampusCollectionPanel.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/CompanyDetailsDialog.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/CompanyLogo.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/JobBrowser.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/JobsAvailabilityNotice.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/JobsNavigation.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/JobsTargetPicker.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/MatchFeedback.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/MatchResultPanel.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/MatchResultPanel.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/PositionIndex.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/PostingEditor.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/RecommendationEvidence.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/RecruitmentCard.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/RequirementEvidenceList.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/components/TargetSavedNotice.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/index.ts` | 本模块唯一跨模块公开入口 |
| `frontend/src/modules/jobs/jobsWorkspace.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/availability.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/availability.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/companyCatalog.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/companyCatalog.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/matching.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/positionPreview.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/recruitmentCatalog.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/recruitmentCatalog.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/useCampusCollection.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/useCampusCollection.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/model/useJobsAvailability.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/pages/JdAnalysisPage.vue` | 原文提取、核心与加分要求页面 |
| `frontend/src/modules/jobs/pages/JobAdminPage.vue` | 岗位画像与招聘职位维护页面 |
| `frontend/src/modules/jobs/pages/JobDetailPage.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/pages/JobMatchFlow.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/pages/JobsFlow.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/pages/JobsPage.vue` | 画像、匹配证据、能力缺口和学习建议页面 |
| `frontend/src/modules/jobs/pages/RecruitmentPage.vue` | 采集与手工职位的筛选及详情页面 |
| `frontend/src/modules/jobs/pages/jobsIndex.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/recruitment.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/jobs/routes.ts` | 本模块路由，可独立增加页面 |

<!-- ownership:end -->
