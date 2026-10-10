# 成员 B 个人经历库与简历解析分工

项目：大学生智能求职助手  
版本：分工与框架文件归属 V1.1  
日期：2026年10月10日  
负责人：成员 B，真实姓名待团队填写

你负责把用户上传或手工填写的资料整理为经用户确认的真实经历库，向岗位匹配和简历生成提供稳定的数据。技术栈已确定为 Vue 3、TypeScript、Spring Boot 和 MySQL，以下目录已落地；具体文件清单见文末。

## 负责模块

| 工作项 | 具体范围 |
|---|---|
| PDF 上传与解析 | 文字型 PDF 上传、文本提取、结构化填充、解析状态、错误处理和原文件删除 |
| 经历表单 | 基本信息、联系方式、教育、意向、技能、项目、实习、科研、竞赛、校园、荣誉、证书、语言、自我评价 |
| 经历库管理 | 预置与自定义模块的新增、编辑、删除，用户确认状态与事实来源 |
| 完整性检查 | 定位缺失的必填类别，允许课程项目等真实经历满足经历要求 |
| 求职偏好 | 期望岗位、城市、实习或校招、到岗时间、实习时长 |
| 游客资料 | 游客草稿、登录迁移、与已有档案冲突处理；由 A 调用迁移能力 |

不负责账号系统、岗位技能要求、匹配算法、简历措辞、简历版本或照片处理。PDF 解析所需的 AI 提取逻辑由 B 管理，E 不接管所有 AI 调用。

## 代码与数据归属

- 业务代码：`frontend/src/modules/profile/`、`backend/src/main/java/com/jobassistant/modules/profile/`。
- 模块文档与测试：`docs/modules/profile/`、`backend/src/test/java/com/jobassistant/modules/profile/`。
- 数据所有权：个人档案、真实经历条目、求职偏好、游客资料草稿、原 PDF 元数据及存储生命周期。
- 模块内维护 PDF 上传、核对、表单、经历库和偏好页面；主路由由 A 接入。
- 经历条目应有稳定标识、模块类型、用户事实和确认状态；供其他模块引用的事实应支持版本或快照识别。
- 不直接写简历、岗位、AI 会话和账号表。对档案的任何修改必须经过 B 的接口和所有者校验。

## 与其他成员的接口交接

| 对接成员 | B 提供 | 对方提供 |
|---|---|---|
| A | 草稿读取、幂等迁移、迁移冲突和账号资料清理接口 | 可信用户／游客身份及登录后的迁移编排 |
| C | 经用户确认的经历、技能证据和求职偏好 | 岗位方向选项和匹配所需字段说明 |
| D | 经历 ID、事实内容、档案版本或快照、完整性结果 | 生成所需的字段约定 |
| E | 可核对的事实及来源、技能熟练度和确认状态 | AI 修改发现的待用户确认事实冲突 |

建议技能数据区分“用户确认掌握”“明确不会”“未提供证据”，不能把未填写当作不会。新增事实必须由用户在经历库确认；其他模块不能通过生成文本自动回写档案。游客合并建议先返回差异，由用户选择，不能覆盖已有资料。

## 验收标准

- [ ] B-01 两个入口均可用：已有简历上传解析，没有简历直接填表；解析成功后自动填充，不要求重复录入。
- [ ] B-02 基本信息、联系方式、教育、至少一个求职方向和至少一项展示经历缺失时可定位；不强制要求实习、科研或竞赛经历。
- [ ] B-03 用户能够新增、修改、删除预置和自定义经历；刷新后已保存内容可恢复，其他用户不可读取或修改。
- [ ] B-04 文字型 PDF 样本能产生可核对的结构化结果；缺失或无法确定字段留空，不推断技术栈、成果或任职经历。
- [ ] B-05 损坏、扫描、加密或超限文件有明确提示及手工填写路径；部分失败保留已提取内容，完整失败不污染已有档案。
- [ ] B-06 用户确认前不将解析候选当作已确认事实；字段完整时可跳过补充问卷，但保留核对确认环节。
- [ ] B-07 游客登录后资料保留；重复迁移不重复创建；账号已有资料冲突不会静默覆盖。
- [ ] B-08 更新求职偏好后，C 获取最新条件；可选空值不被转化为用户偏好。
- [ ] B-09 删除原 PDF 后，已确认经历与已保存简历仍可用；不同账号无法访问原文件地址。
- [ ] B-10 D 或 E 修改简历文本不改变经历库；经历库更新不自动改写已有简历版本，历史生成依据仍可识别。
- [ ] B-11 使用虚构资料提供正常、缺失、无实习、解析失败、跨用户访问、重复迁移及文件删除的验收记录。

## 必须遵守的协作原则

1. **不得擅自修改、删除、移动或批量格式化其他成员负责的代码、测试、迁移文件和文档。** 需要改其他模块时先提出请求；确需代改，事先取得负责人同意，并由其审核独立 PR。
2. 从最新 `main` 创建功能分支，例如 `feat/profile-pdf-import`。禁止直接推送 `main`、强推共享分支或覆盖他人提交；通过 PR 合并。
3. 根依赖清单、锁文件、环境配置、公共布局和主路由由 A 修改。新增 PDF 或 AI 依赖时，向 A 提交名称、用途和配置需求，不自行更改公共文件。
4. 只维护本模块的数据和迁移。不要直接写其他模块数据表；不要改已共享或已应用的迁移，使用新的迁移文件。
5. 经历字段被 C、D、E 共同使用，字段删除、更名或语义改变必须提前约定；先提供示例数据，避免下游猜字段。
6. 发生其他成员代码冲突时，请对应负责人共同处理；禁止整文件覆盖或批量重排全仓库格式。
7. 测试使用虚构简历；不得提交真实 PDF、联系方式、证件号码、密码或 AI 密钥，日志不记录完整简历正文。
8. PR 说明变更、接口影响、配置及迁移、验证结果。至少由一名其他成员审核；涉及跨模块内容必须由该负责人审核。
9. 不把解析猜测写成事实，不用 AI 改写替换原始信息，不擅自提高用户技能熟练度。

仓库已提供文件归属、跨模块静态导入检查及 CI。GitHub 分支保护和 CODEOWNERS 尚需填入真实账号后另行配置，当前没有远端强制审批限制。

## 开发顺序与交付物

先确定事实结构并交付虚构示例，完成手动表单与经历库，再增加 PDF 核对导入，随后与 A 联调游客迁移，并验证 C、D、E 都能使用同一事实接口。

交付前后端代码、字段说明、接口样例、模块迁移、虚构 PDF 样本、异常及验收记录和 PR。样例应覆盖“只有课程项目”和“原文只写负责前端而未写技术栈”。

真实姓名、PDF 大小页数限制、游客草稿有效期、必填类别的具体字段和迁移冲突策略由团队审核后冻结。

## 框架交付与业务实现边界

当前已提供页面入口、模块状态接口、类型契约、服务实现位置、测试入口和迁移目录。原有业务验收项仍保留为未完成，不代表框架生成后就已经实现。

开发前从本模块的公开 API 和页面开始；前端跨模块只从 `@/modules/profile` 对应的公开入口被引用，后端只从 `com.jobassistant.modules.profile.api` 被引用。业务实现放入自己 service 文件，不直接引用其他模块内部类。

新增文件后运行 `npm run docs:ownership`，提交前运行 `npm run check`。个人范围可用 `node scripts/ownership.mjs --member B --base main` 检查；全仓首次初始化提交涉及五人，不能按单一成员检查。

<!-- ownership:start -->
## 当前精确文件清单

此清单由 `npm run docs:ownership` 生成；新增文件仍由对应模块负责人拥有。修改本模块的新文件后重新生成即可，不必修改公共归属配置。

| 文件 | 职责 |
|---|---|
| `backend/src/main/java/com/jobassistant/modules/profile/api/ProfileApi.java` | 本模块公开 Java 接口，业务实现尚未完成 |
| `backend/src/main/java/com/jobassistant/modules/profile/api/ProfileSnapshot.java` | 跨模块数据契约，字段变更需通知调用方 |
| `backend/src/main/java/com/jobassistant/modules/profile/service/GuestMigrationService.java` | 幂等迁移与已有资料冲突处理，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/profile/service/PdfImportService.java` | 文字型 PDF 解析与用户核对，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/profile/service/PreferenceService.java` | 求职偏好维护，预留业务实现位置 |
| `backend/src/main/java/com/jobassistant/modules/profile/service/ProfileService.java` | 已确认事实及档案快照，当前调用明确返回未实现错误 |
| `backend/src/main/java/com/jobassistant/modules/profile/web/ProfileController.java` | 个人经历库 HTTP 控制器，当前仅公开开发状态 |
| `backend/src/main/resources/db/migration/profile/README.md` | 本模块 SQL 迁移位置及命名规则 |
| `backend/src/test/java/com/jobassistant/modules/profile/ProfileModuleTest.java` | 本模块测试入口，保证骨架不会返回虚假业务成功 |
| `docs/modules/profile/README.md` | 本模块接口、示例及开发说明 |
| `docs/team/B_个人经历库与简历解析.md` | 本成员分工、验收与文件清单 |
| `frontend/src/modules/profile/api/client.ts` | 本模块 HTTP 调用入口，业务接口由负责人补充 |
| `frontend/src/modules/profile/api/types.ts` | 与后端公开契约对应的类型，修改需协调调用方 |
| `frontend/src/modules/profile/index.ts` | 本模块唯一跨模块公开入口 |
| `frontend/src/modules/profile/pages/PdfImportPage.vue` | 解析候选、人工检查、确认与原件删除页面 |
| `frontend/src/modules/profile/pages/PreferencesPage.vue` | 岗位、城市、到岗时间和实习时长页面 |
| `frontend/src/modules/profile/pages/ProfilePage.vue` | 经历录入、完整性检查与自定义模块页面 |
| `frontend/src/modules/profile/routes.ts` | 本模块路由，可独立增加页面 |

<!-- ownership:end -->
