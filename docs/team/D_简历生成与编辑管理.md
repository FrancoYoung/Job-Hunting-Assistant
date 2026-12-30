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

- [ ] D-01 未登录不能生成或管理简历；各项读取、编辑、导出都验证所有者，不能通过替换 ID 访问他人简历。
- [ ] D-02 同一经历库针对不同目标能选择不同重点；用户事实未写某技术栈或量化成果时不擅自添加。
- [ ] D-03 中英文共享事实，英文按英文表达组织；日期、职责与成果含义一致，两种语言的简历互不覆盖。
- [ ] D-04 手动编辑和保存当前版本可用；新建、复制、重命名、删除不同简历互不影响，编辑不回写经历库。
- [ ] D-05 对话期间原简历不自动改变；E 返回结果后可预览，确认仅生成一个新版本，放弃保留原版本。
- [ ] D-06 新旧版本均可查看，恢复旧版可验证；建议以旧内容创建新当前版本保留历史，最终行为与团队约定一致。
- [ ] D-07 修改候选生成期间若发生手动保存，确认时提示基准已变化，不能覆盖新编辑；重复点击确认不重复创建。
- [ ] D-08 首次生成和 AI 修改均经过 E 的事实校验；校验失败或服务超时保留现有内容，不能绕过校验保存未通过的 AI 候选。
- [ ] D-09 评分对应正确目标、版本和修订内容；手动保存后旧评分标为过期或重新请求，不能显示为当前评分。
- [ ] D-10 PDF 对应用户选择的已保存版本；中文、英文、长文本、多页和可选照片无缺字、重叠或裁切。
- [ ] D-11 生成或导出失败可重试且不损坏旧版本；历史目标或经历变化不会静默改写已保存简历。
- [ ] D-12 对新建、复制、预览放弃、确认、恢复、并发变化、重复提交及导出提供验收记录和样例 PDF。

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

当前已提供页面入口、模块状态接口、类型契约、服务实现位置、测试入口和迁移目录。原有业务验收项仍保留为未完成，不代表框架生成后就已经实现。

开发前从本模块的公开 API 和页面开始；前端跨模块只从 `@/modules/resume` 对应的公开入口被引用，后端只从 `com.jobassistant.modules.resume.api` 被引用。业务实现放入自己 service 文件，不直接引用其他模块内部类。

新增文件后运行 `npm run docs:ownership`，提交前运行 `npm run check`。个人范围可用 `node scripts/ownership.mjs --member D --base main` 检查；全仓首次初始化提交涉及五人，不能按单一成员检查。

<!-- ownership:start -->
## 当前精确文件清单

此清单由 `npm run docs:ownership` 生成；新增文件仍由对应模块负责人拥有。修改本模块的新文件后重新生成即可，不必修改公共归属配置。

| 文件 | 职责 |
|---|---|
| `backend/src/main/java/com/jobassistant/modules/resume/api/ResumeApi.java` | 本模块公开 Java 接口，业务实现尚未完成 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/ResumeModels.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/ResumePublicationApi.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/api/ResumeSnapshot.java` | 跨模块数据契约，字段变更需通知调用方 |
| `backend/src/main/java/com/jobassistant/modules/resume/repository/MemoryResumeStore.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/repository/MysqlResumeStore.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/repository/ResumeStore.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/PdfExportService.java` | 所选已保存版本的 PDF 渲染与导出，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeAccess.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeAccountDeletionParticipant.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeException.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeGenerationService.java` | 基于 B 与 C 数据生成中英文简历，并调用 E 校验，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumePhotoRules.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeRules.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeService.java` | 正式简历内容的读取与保存，当前调用明确返回未实现错误 |
| `backend/src/main/java/com/jobassistant/modules/resume/service/ResumeVersionService.java` | 幂等确认、修订冲突检查与版本恢复，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/ResumeCacheFilter.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/ResumeController.java` | 简历工作台 HTTP 控制器，当前仅公开开发状态 |
| `backend/src/main/java/com/jobassistant/modules/resume/web/ResumeExceptionHandler.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/resume/README.md` | 本模块 SQL 迁移位置及命名规则 |
| `backend/src/main/resources/db/migration/resume/V202611021900004__resume_documents.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/main/resources/db/migration/resume/V202611251130004__resume_confirmation_lease.sql` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/MysqlResumeStoreTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/PdfExportTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeHttpContractTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeModuleTest.java` | 本模块测试入口，保证骨架不会返回虚假业务成功 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumePhotoTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `backend/src/test/java/com/jobassistant/modules/resume/ResumeWorkflowTest.java` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `docs/modules/resume/README.md` | 本模块接口、示例及开发说明 |
| `docs/modules/resume/library-layout.cjs` | 项目文档 |
| `docs/modules/resume/photo-templates-20261104.md` | 项目文档 |
| `docs/modules/resume/workbench-20261102.md` | 项目文档 |
| `docs/team/D_简历生成与编辑管理.md` | 本成员分工、验收与文件清单 |
| `frontend/src/modules/resume/api/client.ts` | 本模块 HTTP 调用入口，业务接口由负责人补充 |
| `frontend/src/modules/resume/api/types.ts` | 与后端公开契约对应的类型，修改需协调调用方 |
| `frontend/src/modules/resume/components/ResumeCreation.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumeFileList.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumeLayout.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumeLibrary.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumePhotoEditor.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumePreview.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/ResumeSubNavigation.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/SaveResumeDialog.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/components/TemplateGallery.vue` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/index.ts` | 本模块唯一跨模块公开入口 |
| `frontend/src/modules/resume/model/blankDraft.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/blankDraft.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/copilotReview.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/copilotReview.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/creationNavigation.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/creationNavigation.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/materials.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/materials.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/pdf.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/pdf.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/photo.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/photo.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/resumeSearch.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/resumeSearch.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/saveRecovery.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/saveRecovery.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/templateCatalog.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/templateCatalog.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/templates.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/templates.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/useResumeMaterials.test.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/model/useResumeMaterials.ts` | 按文件名承担对应工程职责；变更由所属成员审核 |
| `frontend/src/modules/resume/pages/ResumeEditorPage.vue` | 编辑、AI 候选预览及确认保存页面 |
| `frontend/src/modules/resume/pages/ResumeListPage.vue` | 新建、复制、重命名与删除页面 |
| `frontend/src/modules/resume/pages/ResumeVersionsPage.vue` | 查看历史、恢复与 PDF 导出页面 |
| `frontend/src/modules/resume/routes.ts` | 本模块路由，可独立增加页面 |
| `frontend/src/modules/resume/workspace.css` | 按文件名承担对应工程职责；变更由所属成员审核 |

<!-- ownership:end -->
