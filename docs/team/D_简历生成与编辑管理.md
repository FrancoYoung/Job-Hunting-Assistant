# 成员 D 简历生成与编辑管理分工

项目：大学生智能求职助手  
版本：分工与框架文件归属 V1.1  
日期：2026年10月10日  
负责人：成员 D，真实姓名待团队填写

你负责把真实经历转为定向简历，并掌握简历的展示、编辑、保存、版本和导出。E 返回修改候选，只有 D 的保存接口可以创建或更新正式简历。技术栈已确定为 Vue 3、TypeScript、Spring Boot 和 MySQL，以下目录已落地；具体文件清单见文末。

## 负责模块

| 工作项 | 具体范围 |
|---|---|
| 定向生成 | 依据 B 的事实和 C 的目标筛选经历、调整顺序、生成中英文表达 |
| 简历工作台 | 模板渲染、预览、手动编辑、模块顺序及篇幅展示 |
| 简历管理 | 多份简历的查看、新建、复制、重命名、删除 |
| 版本管理 | 首次版本、AI 新版本、当前版本手动保存、历史查看和恢复 |
| 修改预览确认 | 接收 E 的修改候选，展示清单和结果，确认保存或放弃 |
| 导出与集成 | PDF 导出，嵌入 E 的对话和评分组件，按用户选择插入证件照 |

不负责对话内容管理、修改需求抽取、评分规则或证件照生成。首次简历生成的提示与编排属于 D；通用事实一致性校验由 E 提供，D 必须调用并正确处理结果。

## 代码与数据归属

- 业务代码：`frontend/src/modules/resume/`、`backend/src/main/java/com/jobassistant/modules/resume/`。
- 模块文档与测试：`docs/modules/resume/`、`backend/src/test/java/com/jobassistant/modules/resume/`。
- 数据所有权：简历、版本、内容修订标识、生成目标与事实快照、确认保存状态、导出任务及生成 PDF。
- E 的对话和评分组件保留在 E 目录，D 通过公开组件或接口接入，不复制其内部业务逻辑。
- 简历业务接口不能修改 B 的真实经历，也不能修改 C 的目标记录或 E 的会话和评分记录。

## 与其他成员的接口交接

| 对接成员 | D 提供 | 对方提供 |
|---|---|---|
| A | 登录后恢复生成所需上下文、模块路由、账号简历清理接口 | 用户身份、登录跳转、鉴权基础 |
| B | 生成需要的事实字段说明 | 确认后的经历、稳定 ID 和事实快照 |
| C | 所需目标字段说明 | 目标岗位或 JD 的结构与快照 |
| E | 简历结构、当前内容、基准版本及内容修订标识、事实与目标上下文 | 校验结果、修改候选、修改说明、评分组件、照片引用 |

由 D 提出统一简历结构，与 E 共同确认；正式内容由 D 校验和保存。手动编辑虽不新增历史版本，也应更新内容修订标识，以便检测对话期间的改动及旧评分失效。预览确认必须检查基准版本和修订标识，防止覆盖新内容；重复确认使用幂等标识避免重复版本。

## 验收标准

- [x] D-01 未登录不能生成或管理简历；各项读取、编辑、导出都验证所有者，不能通过替换 ID 访问他人简历。
- [ ] D-02 同一经历库针对不同目标能选择不同重点；用户事实未写某技术栈或量化成果时不擅自添加。
- [ ] D-03 中英文共享事实，英文按英文表达组织；日期、职责与成果含义一致，两种语言的简历互不覆盖。
- [x] D-04 手动编辑和保存当前版本可用；新建、复制、重命名、删除不同简历互不影响，编辑不回写经历库。
- [ ] D-05 对话期间原简历不自动改变；E 返回结果后可预览，确认仅生成一个新版本，放弃保留原版本。
- [x] D-06 新旧版本均可查看，恢复旧版可验证；建议以旧内容创建新当前版本保留历史，最终行为与团队约定一致。
- [ ] D-07 修改候选生成期间若发生手动保存，确认时提示基准已变化，不能覆盖新编辑；重复点击确认不重复创建。
- [ ] D-08 首次生成和 AI 修改均经过 E 的事实校验；校验失败或服务超时保留现有内容，不能绕过校验保存未通过的 AI 候选。
- [ ] D-09 评分对应正确目标、版本和修订内容；手动保存后旧评分标为过期或重新请求，不能显示为当前评分。
- [ ] D-10 PDF 对应用户选择的已保存版本；中文、英文、长文本、多页和可选照片无缺字、重叠或裁切。
- [ ] D-11 生成或导出失败可重试且不损坏旧版本；历史目标或经历变化不会静默改写已保存简历。
- [ ] D-12 对新建、复制、预览放弃、确认、恢复、并发变化、重复提交及导出提供验收记录和样例 PDF。

2026-10-29 P5 进度：D 完整 v1 候选/评分/保存通知/显式照片与私有快照已通过模块验收，真实 MySQL、合成照片 XeLaTeX 及依赖不可用 HTTP/浏览器路径有记录。E 真实 v1 provider 和多轮组件未接通，D-05/07/08/09/10/12 等涉及完整真实联调的复选框不提前勾选。见 [P5 记录](../modules/resume/P5-AI候选评分与照片验收记录.md)。

2026-10-29 P6 进度：修复保存未知结果恢复、通知批次阻塞和候选放弃误改评分任务。当前真实 A/C/D、MySQL 重启/故障恢复、管理员隔离、浏览器和单页排版回归已执行；后端 469、前端 161、HTTP 713、浏览器 16 项通过。D-01 当前权限范围可勾选，未来 provider 新入口继续回归。B/E/模型、全模块注销及目标部署未完成，完整 P6 仍待依赖。详见 [P6 记录](../modules/resume/P6-真实联调与交付验收记录.md)及[逐项矩阵](../modules/resume/p6/matrix.md)。

## 必须遵守的协作原则

1. **不得擅自修改、删除、移动或批量格式化其他成员负责的代码、测试、迁移文件和文档。** 需要 E 调整组件或接口时由 E 修改；代改须事先取得负责人同意，并由其审核独立 PR。
2. 从最新 `main` 创建功能分支，例如 `feat/resume-editor`。禁止直接推送 `main`、强推共享分支或覆盖他人提交；通过 PR 合并。
3. 主路由、公共布局、依赖和锁文件归 A。渲染或导出新增依赖先交 A 接入，不修改全局样式影响其他模块。
4. 只维护简历表及本模块迁移。不能直接写 B 的事实、C 的目标、E 的评分和会话表；已共享或已应用迁移采用新增文件变更。
5. 简历结构和确认协议是 D、E 的共同边界，字段变更先协商，保留兼容方式；不能各自定义不一致格式。
6. 冲突涉及他人代码时请负责人共同处理，不整文件覆盖；模板和样式限制在本模块范围。
7. 不提交真实简历、照片、密钥或私人导出文件。验收 PDF 使用虚构事实，不记录完整敏感正文。
8. PR 写明行为变化、接口影响、迁移与配置、验证结果；至少由一人审核，跨模块内容由对应负责人审核。
9. 不因 AI 生成或修改覆盖原始事实；正式版本保存由 D 负责，禁止让 E 通过直接写表绕过确认。

仓库已提供文件归属、跨模块静态导入检查及 CI。GitHub 分支保护和 CODEOWNERS 尚需填入真实账号后另行配置，当前没有远端强制审批限制。

## 开发顺序与交付物

先与 E 确定简历内容和修改候选协议，使用样例实现渲染、保存与 PDF 导出；再接入 B、C 生成中英文简历，随后实现预览确认、版本恢复和评分对话集成。PDF 排版应早期验证。

交付前后端代码、简历结构说明、接口样例、模板、迁移、虚构导出样例、版本及并发验收记录和 PR。

真实姓名、模板数量、默认篇幅、恢复策略、简历与版本删除粒度、导出限制由团队审核后冻结。

## 框架交付与业务实现边界

2026-10-28 已完成 P0—P3：真实 MySQL 版本/权限底座、结构化编辑、列表与历史操作、XeLaTeX 单页 PDF 私有预览下载。D-04、D-06 的对应范围已验收，其余涉及 AI、真实 E 照片、全系统联调及原始暂缓范围的项目继续保持未完成。详见 [开发阶段指南](../modules/resume/开发阶段说明指南.md)和 [P3 验收记录](../modules/resume/P3-编辑预览与导出验收记录.md)。

2026-10-29 已完成 P4 D 侧首次生成编排、模型/校验端口、持久任务与页面的模块验收；B 确认事实、E 完整正文公开校验和模型运行配置未就绪，P4 真实联调仍待依赖，不将 D-02/D-08 标为真实完成。详见 [P4 验收记录](../modules/resume/P4-岗位定向生成验收记录.md)。

开发前从本模块的公开 API 和页面开始；前端跨模块只从 `@/modules/resume` 对应的公开入口被引用，后端只从 `com.jobassistant.modules.resume.api` 被引用。业务实现放入自己 service 文件，不直接引用其他模块内部类。

新增文件后运行 `npm run docs:ownership`，提交前运行 `npm run check`。个人范围可用 `node scripts/ownership.mjs --member D --base main` 检查；全仓首次初始化提交涉及五人，不能按单一成员检查。

<!-- ownership:start -->
## 当前精确文件清单

此清单由 `npm run docs:ownership` 生成；新增文件仍由对应模块负责人拥有。修改本模块的新文件后重新生成即可，不必修改公共归属配置。

| 文件 | 职责 |
|---|---|
| `backend/src/main/java/com/jobassistant/modules/resume/api/ResumeApi.java` | 本模块公开 Java 接口，业务实现尚未完成 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/ResumeSnapshot.java` | 跨模块数据契约，字段变更需通知调用方 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/AiCollaborationModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/CandidateEnvelope.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ContractChecks.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ContractDigests.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ContractJson.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ExportModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/GenerationFactValidator.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/GenerationModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/InputBasis.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/PhotoModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumeAiProvider.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumeContractError.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumeDocument.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumeExportApi.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumePhotoProvider.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumeTaskPublisher.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/ResumeWorkspaceApi.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/SavedResumeRevision.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/v1/WorkspaceModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/domain/ResumeRows.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/repository/GenerationRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/repository/ResumeAiRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/repository/ResumeExportRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/repository/ResumePhotoRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/repository/ResumeRepository.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/MysqlResumeService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/PdfExportService.java` | 所选已保存版本的 PDF 渲染与导出，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/PhotoCallGate.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeDeletionParticipant.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeGenerationService.java` | 基于 B 与 C 数据生成中英文简历，并调用 E 校验，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumePhotoService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeService.java` | 正式简历内容的读取与保存，当前调用明确返回未实现错误 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeVersionService.java` | 幂等确认、修订冲突检查与版本恢复，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/UnavailableResumeWorkspace.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ai/AiCallGate.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ai/ResumeAiCollaborationService.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/generation/DeepSeekGenerationModel.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/generation/GenerationModel.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/generation/GenerationPipeline.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/render/PhotoBytes.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/render/PythonResumePdfRenderer.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/render/RenderException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/render/ResumePdfRenderer.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/GenerationController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/ResumeAiController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/ResumeController.java` | 简历工作台 HTTP 控制器，当前仅公开开发状态 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/ResumeExportController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/ResumePhotoController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/ResumeWorkspaceController.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/ResumeWorkspaceExceptionHandler.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/resume/README.md` | 本模块 SQL 迁移位置及命名规则 |
| `backend/src/main/resources/db/migration/resume/V202610281945004__resume_persistence.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/resume/V202610282100004__resume_pdf_exports.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/resume/V202610290900004__resume_generation.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/resume/V202610291000004__resume_ai_collaboration.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/resume/V202610291001004__resume_photo_snapshots.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/DeepSeekGenerationModelTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/GenerationControllerTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/GenerationPipelineTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/PhotoBytesTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/PythonResumePdfRendererTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeAiCollaborationPersistenceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeAiControllerTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeDeletionParticipantTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeExportPersistenceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeGenerationPersistenceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeModuleTest.java` | 本模块测试入口，保证骨架不会返回虚假业务成功 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumePersistenceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumePhotoControllerTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumePhotoPersistenceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumePhotoServiceTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeRealPdfRendererTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeV1ContractTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeWorkspaceControllerTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/service/PhotoCallGateTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/service/ai/AiCallGateTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `docs/modules/resume/P0-协作依赖清单.md` | 项目文档 |
| `docs/modules/resume/P0-环境与工程基线验收记录.md` | 项目文档 |
| `docs/modules/resume/P1-契约与单页排版验收记录.md` | 项目文档 |
| `docs/modules/resume/P2-持久化权限与版本验收记录.md` | 项目文档 |
| `docs/modules/resume/P3-编辑预览与导出验收记录.md` | 项目文档 |
| `docs/modules/resume/P4-岗位定向生成验收记录.md` | 项目文档 |
| `docs/modules/resume/P5-AI候选评分与照片验收记录.md` | 项目文档 |
| `docs/modules/resume/P6-真实联调与交付验收记录.md` | 项目文档 |
| `docs/modules/resume/README.md` | 本模块接口、示例及开发说明 |
| `docs/modules/resume/p0/verify-baseline.mjs` | 项目文档 |
| `docs/modules/resume/p0/verify-baseline.test.mjs` | 项目文档 |
| `docs/modules/resume/p1/.gitignore` | 项目文档 |
| `docs/modules/resume/p1/artifacts/mixed-long-links.pdf` | 项目文档 |
| `docs/modules/resume/p1/artifacts/mixed-long-links.png` | 项目文档 |
| `docs/modules/resume/p1/artifacts/near-capacity.pdf` | 项目文档 |
| `docs/modules/resume/p1/artifacts/near-capacity.png` | 项目文档 |
| `docs/modules/resume/p1/artifacts/special-characters.pdf` | 项目文档 |
| `docs/modules/resume/p1/artifacts/special-characters.png` | 项目文档 |
| `docs/modules/resume/p1/artifacts/standard.pdf` | 项目文档 |
| `docs/modules/resume/p1/artifacts/standard.png` | 项目文档 |
| `docs/modules/resume/p1/artifacts/with-photo.pdf` | 项目文档 |
| `docs/modules/resume/p1/artifacts/with-photo.png` | 项目文档 |
| `docs/modules/resume/p1/compiler.py` | 项目文档 |
| `docs/modules/resume/p1/contracts.md` | 项目文档 |
| `docs/modules/resume/p1/examples/b-confirmed-profile.json` | 项目文档 |
| `docs/modules/resume/p1/examples/c-job-target.json` | 项目文档 |
| `docs/modules/resume/p1/examples/d-confirm-request.json` | 项目文档 |
| `docs/modules/resume/p1/examples/d-manual-saved-revision.json` | 项目文档 |
| `docs/modules/resume/p1/examples/d-save-receipt.json` | 项目文档 |
| `docs/modules/resume/p1/examples/d-saved-revision.json` | 项目文档 |
| `docs/modules/resume/p1/examples/e-candidate-blocked.json` | 项目文档 |
| `docs/modules/resume/p1/examples/e-candidate-ready.json` | 项目文档 |
| `docs/modules/resume/p1/examples/e-validation-timeout.json` | 项目文档 |
| `docs/modules/resume/p1/examples/missing-glyph.json` | 项目文档 |
| `docs/modules/resume/p1/examples/mixed-long-links.json` | 项目文档 |
| `docs/modules/resume/p1/examples/near-capacity.json` | 项目文档 |
| `docs/modules/resume/p1/examples/near-overflow.json` | 项目文档 |
| `docs/modules/resume/p1/examples/overflow.json` | 项目文档 |
| `docs/modules/resume/p1/examples/renderer-digests.json` | 项目文档 |
| `docs/modules/resume/p1/examples/special-characters.json` | 项目文档 |
| `docs/modules/resume/p1/examples/standard.json` | 项目文档 |
| `docs/modules/resume/p1/examples/synthetic-photo.png` | 项目文档 |
| `docs/modules/resume/p1/examples/with-photo.json` | 项目文档 |
| `docs/modules/resume/p1/font-sources.json` | 项目文档 |
| `docs/modules/resume/p1/inspect_pdf.py` | 项目文档 |
| `docs/modules/resume/p1/prepare_fonts.py` | 项目文档 |
| `docs/modules/resume/p1/render.py` | 项目文档 |
| `docs/modules/resume/p1/runtime.md` | 项目文档 |
| `docs/modules/resume/p1/secondary-parser.json` | 项目文档 |
| `docs/modules/resume/p1/template.tex` | 项目文档 |
| `docs/modules/resume/p1/test_compiler.py` | 项目文档 |
| `docs/modules/resume/p1/test_render.py` | 项目文档 |
| `docs/modules/resume/p1/verification.json` | 项目文档 |
| `docs/modules/resume/p1/verify.py` | 项目文档 |
| `docs/modules/resume/p2/.gitignore` | 项目文档 |
| `docs/modules/resume/p2/persistence.md` | 项目文档 |
| `docs/modules/resume/p2/test_verify_http.py` | 项目文档 |
| `docs/modules/resume/p2/verification.json` | 项目文档 |
| `docs/modules/resume/p2/verify-http.py` | 项目文档 |
| `docs/modules/resume/p3/artifacts/adjusted.pdf` | 项目文档 |
| `docs/modules/resume/p3/artifacts/adjusted.png` | 项目文档 |
| `docs/modules/resume/p3/artifacts/changed-content.pdf` | 项目文档 |
| `docs/modules/resume/p3/artifacts/changed-content.png` | 项目文档 |
| `docs/modules/resume/p3/artifacts/changed-layout.pdf` | 项目文档 |
| `docs/modules/resume/p3/artifacts/changed-layout.png` | 项目文档 |
| `docs/modules/resume/p3/artifacts/standard.pdf` | 项目文档 |
| `docs/modules/resume/p3/artifacts/standard.png` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/01-editor-preview.png` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/01-first-download.pdf` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/02-recovered-download.pdf` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/02-recovered-download.png` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/02-stale-preview.png` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/03-history-preview-detail.png` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/03-history-preview.png` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/04-overflow-preserved.png` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/05-recovered-preview.png` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/06-unsaved-navigation.png` | 项目文档 |
| `docs/modules/resume/p3/browser-artifacts/07-list-copy-renamed.png` | 项目文档 |
| `docs/modules/resume/p3/browser-verification.json` | 项目文档 |
| `docs/modules/resume/p3/compile_bridge.py` | 项目文档 |
| `docs/modules/resume/p3/exports.md` | 项目文档 |
| `docs/modules/resume/p3/http-verification.json` | 项目文档 |
| `docs/modules/resume/p3/runtime-bridge.md` | 项目文档 |
| `docs/modules/resume/p3/test_verify_http.py` | 项目文档 |
| `docs/modules/resume/p3/verification.json` | 项目文档 |
| `docs/modules/resume/p3/verify-browser.mjs` | 项目文档 |
| `docs/modules/resume/p3/verify-http.py` | 项目文档 |
| `docs/modules/resume/p4/artifacts/01-generation-unavailable.png` | 项目文档 |
| `docs/modules/resume/p4/artifacts/02-manual-input-retained.png` | 项目文档 |
| `docs/modules/resume/p4/artifacts/03-manual-pdf-ready.png` | 项目文档 |
| `docs/modules/resume/p4/artifacts/manual-regression.pdf` | 项目文档 |
| `docs/modules/resume/p4/artifacts/manual-regression.png` | 项目文档 |
| `docs/modules/resume/p4/browser-verification.json` | 项目文档 |
| `docs/modules/resume/p4/dependencies.md` | 项目文档 |
| `docs/modules/resume/p4/generation.md` | 项目文档 |
| `docs/modules/resume/p4/http-verification.json` | 项目文档 |
| `docs/modules/resume/p4/verification.json` | 项目文档 |
| `docs/modules/resume/p4/verify-browser.mjs` | 项目文档 |
| `docs/modules/resume/p4/verify-http.py` | 项目文档 |
| `docs/modules/resume/p5/.gitignore` | 项目文档 |
| `docs/modules/resume/p5/artifacts/01-generation-unavailable.png` | 项目文档 |
| `docs/modules/resume/p5/artifacts/02-manual-input-retained.png` | 项目文档 |
| `docs/modules/resume/p5/artifacts/03-manual-pdf-ready.png` | 项目文档 |
| `docs/modules/resume/p5/artifacts/04-ai-unavailable.png` | 项目文档 |
| `docs/modules/resume/p5/artifacts/05-photo-unavailable.png` | 项目文档 |
| `docs/modules/resume/p5/artifacts/applied-photo.pdf` | 项目文档 |
| `docs/modules/resume/p5/artifacts/applied-photo.png` | 项目文档 |
| `docs/modules/resume/p5/artifacts/manual-regression.pdf` | 项目文档 |
| `docs/modules/resume/p5/artifacts/manual-regression.png` | 项目文档 |
| `docs/modules/resume/p5/artifacts/removed-photo.pdf` | 项目文档 |
| `docs/modules/resume/p5/artifacts/removed-photo.png` | 项目文档 |
| `docs/modules/resume/p5/artifacts/synthetic-portrait.pdf` | 项目文档 |
| `docs/modules/resume/p5/artifacts/synthetic-portrait.png` | 项目文档 |
| `docs/modules/resume/p5/browser-verification.json` | 项目文档 |
| `docs/modules/resume/p5/dependencies.md` | 项目文档 |
| `docs/modules/resume/p5/http-verification.json` | 项目文档 |
| `docs/modules/resume/p5/integration.md` | 项目文档 |
| `docs/modules/resume/p5/pdf-verification.json` | 项目文档 |
| `docs/modules/resume/p5/verification.json` | 项目文档 |
| `docs/modules/resume/p5/verify-browser.mjs` | 项目文档 |
| `docs/modules/resume/p5/verify-http.py` | 项目文档 |
| `docs/modules/resume/p6/.gitignore` | 项目文档 |
| `docs/modules/resume/p6/artifacts/01-editor-preview.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/01-first-download.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/01-first-download.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/02-recovered-download.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/02-recovered-download.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/02-stale-preview.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/03-history-preview-detail.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/03-history-preview.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/04-overflow-preserved.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/05-recovered-preview.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/06-unsaved-navigation.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/07-list-copy-renamed.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/08-ai-unavailable.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/09-photo-unavailable.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/10-recovered-save-response.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/applied-photo.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/applied-photo.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/database-recovered.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/database-recovered.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/near-capacity.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/near-capacity.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/p3-adjusted.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/p3-adjusted.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/p3-changed-content.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/p3-changed-content.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/p3-changed-layout.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/p3-changed-layout.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/p3-standard.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/p3-standard.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/removed-photo.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/removed-photo.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/restart-stable.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/restart-stable.png` | 项目文档 |
| `docs/modules/resume/p6/artifacts/synthetic-portrait.pdf` | 项目文档 |
| `docs/modules/resume/p6/artifacts/synthetic-portrait.png` | 项目文档 |
| `docs/modules/resume/p6/browser-verification.json` | 项目文档 |
| `docs/modules/resume/p6/build-verification.json` | 项目文档 |
| `docs/modules/resume/p6/dependencies.md` | 项目文档 |
| `docs/modules/resume/p6/handoff-verification.json` | 项目文档 |
| `docs/modules/resume/p6/http-verification.json` | 项目文档 |
| `docs/modules/resume/p6/http/p2-restart.json` | 项目文档 |
| `docs/modules/resume/p6/http/p2-run.json` | 项目文档 |
| `docs/modules/resume/p6/http/p3-exports.json` | 项目文档 |
| `docs/modules/resume/p6/http/p4-unavailable.json` | 项目文档 |
| `docs/modules/resume/p6/http/p5-unavailable.json` | 项目文档 |
| `docs/modules/resume/p6/http/p6-prepare.json` | 项目文档 |
| `docs/modules/resume/p6/http/p6-recovered.json` | 项目文档 |
| `docs/modules/resume/p6/http/p6-recovery-initial-transient.json` | 项目文档 |
| `docs/modules/resume/p6/http/p6-restarted.json` | 项目文档 |
| `docs/modules/resume/p6/http/p6-storage-down.json` | 项目文档 |
| `docs/modules/resume/p6/layout-verification.json` | 项目文档 |
| `docs/modules/resume/p6/matrix.md` | 项目文档 |
| `docs/modules/resume/p6/merge-notes.md` | 项目文档 |
| `docs/modules/resume/p6/pdf-verification.json` | 项目文档 |
| `docs/modules/resume/p6/runbook.md` | 项目文档 |
| `docs/modules/resume/p6/start-vite.mjs` | 项目文档 |
| `docs/modules/resume/p6/verification.json` | 项目文档 |
| `docs/modules/resume/p6/verify-browser.mjs` | 项目文档 |
| `docs/modules/resume/p6/verify-layout.py` | 项目文档 |
| `docs/modules/resume/p6/verify-release.py` | 项目文档 |
| `docs/modules/resume/开发阶段说明指南.md` | 项目文档 |
| `docs/team/D_简历生成与编辑管理.md` | 本成员分工、验收与文件清单 |
| `frontend/src/modules/resume/api/ai.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/api/ai.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/api/client.ts` | 本模块 HTTP 调用入口，业务接口由负责人补充 |
| `frontend/src/modules/resume/api/contracts-v1.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/api/generation.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/api/generation.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/api/photos.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/api/types.ts` | 与后端公开契约对应的类型，修改需协调调用方 |
| `frontend/src/modules/resume/api/workspace.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/api/workspace.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumeAiPanel.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumeDocumentForm.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumeGenerationPanel.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumePdfPanel.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumePhotoPanel.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/ai.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/ai.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/candidatePreview.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/candidatePreview.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/controller.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/controller.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/document.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/document.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/fixtures.test-support.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/generation.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/generation.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/photos.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/photos.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/preview.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/editor/preview.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/index.ts` | 本模块唯一跨模块公开入口 |
| `frontend/src/modules/resume/pages/ResumeEditorPage.vue` | 编辑、AI 候选预览及确认保存页面 |
| `frontend/src/modules/resume/pages/ResumeListPage.vue` | 新建、复制、重命名与删除页面 |
| `frontend/src/modules/resume/pages/ResumeVersionsPage.vue` | 查看历史、恢复与 PDF 导出页面 |
| `frontend/src/modules/resume/resume.css` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/routes.ts` | 本模块路由，可独立增加页面 |

<!-- ownership:end -->
