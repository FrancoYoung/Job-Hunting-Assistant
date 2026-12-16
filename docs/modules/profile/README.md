# B 个人经历库与简历解析

2026-11-03：经历库更新为可检索卡片与逐条编辑，增加双起步入口、资料准备度和账号资料读取核对；已选目标可跨导入/偏好页保留。界面、跨模块影响及验证见 [经历库流程优化](library-ux-20261103.md)。

更新日期：2026-10-28。负责人：B。集成分支 `feat/profile-integrate-main-20261028`，集成基线 `a5cfd54`。用户已明确授权合入 A 的 `05f703e` 及在 `backend/pom.xml` 接入 PDFBox 3.0.8，其余实现位于 B 目录。

## 当前可演示范围

2026-12-02 简历导入增加多经历核对：按类别及项目、学校、任职标题/日期边界拆分候选，同一条经历中的职责列表保持完整。上传不会自动写入经历库；用户可编辑分类、标题、单位、月份及正文，并手动拆分/合并候选、勾选确认入库。候选保留独立的原文摘录，无法归类的文字列入“待处理内容”，可转为自定义候选或明确忽略。完全重复内容按规范化空白去重，疑似重复默认不勾选；已有基本信息保持不覆盖。保存失败/冲突时留在核对页，不显示入库成功。

`GET /api/profile/import-capabilities` 增加 `aiParsing`；`POST /imports/text/preview` 可传 `useAi`，PDF 上传可传 `X-Import-Ai: true`。开启智能拆分时将提取文字交给 DeepSeek，仅接收分类、原文行范围及有原文依据的标题/单位；正文由服务器按行范围截取，拒绝重叠、越界、虚构字段及包含联系方式的经历。模型不可用或返回无效结果时回退规则候选，保留原文供手工处理。关闭智能拆分时，粘贴文字在浏览器内处理。PDF 原件继续保存在当前 USER/GUEST 空间，身份切换关闭此前解析预览。

智能拆分沿用本地 `DEEPSEEK_API_KEY`、`DEEPSEEK_MODEL`，也可用 Spring 属性 `profile.import.ai-key`、`profile.import.ai-model` 单独配置；无密钥时仍可使用规则拆分。B 模块自行维护提取适配器，不跨模块调用 E 内部服务。此版不含扫描件 OCR；复杂双栏/图片排版仍需对照原文核对，模型无法保证所有边界都准确。验证使用共享虚构简历语料与回环模型服务，不上传真实用户资料。

2026-11-02 保存入口修复：登录后，经历库和求职偏好页以“保存到账号”为主操作。先备份当前浏览器草稿，再按账号当前修订写入 `/api/profile`；账号已有资料时先展示核对，用户确认替换或仅合并新增经历。普通替换使用 `PUT`，不会消耗迁移幂等记录。游客继续使用“保存本机草稿”。账号切换、预览期间编辑、跨页草稿变化或服务端修订冲突会阻止旧内容提交，不显示虚假账号保存成功。

已具备 B 单模块 Demo：真实文字型 PDF 上传提取、选择性候选核对、经历与偏好编辑、本机保存恢复、服务器游客草稿、登录后明确认领与差异核对、合并或替换、持久幂等及原件转移。真实页面演示使用前端 `http://127.0.0.1:5174`、后端 8080 和隔离 MySQL 13307，步骤见 [demo.md](demo.md)，证据见 [acceptance.md](acceptance.md)。

服务器资料与原件能力要求 `mysql` profile、数据库及 A 的可信 USER/GUEST 会话；`local` 模式没有持久仓储，不能据此验收持久化。浏览器本机草稿可独立使用。`GET /api/profile/status` 仍保留框架 `SCAFFOLD`，导入页实际用 `/import-capabilities` 判断 PDF 上传能力。

B 已提供 A 的 `ProfileContinuationParticipant` 和签名删除参加者。B 独立登录迁移已实际走通；A 的完整岗位选择与生成接续仍缺 C 的 `TargetContinuationParticipant`，D 的正式简历生成仍是骨架，不宣称整站生成或整账号删除已完成。

## 字段与确认规则

完整虚构样例见 [fictional-profile.json](fictional-profile.json)，文字型 PDF 见 [fixtures/fictional-course-project.pdf](fixtures/fictional-course-project.pdf)。原文只写“负责前端页面”时，不推断技术栈、实习或量化成果。

| 字段 | 语义 |
|---|---|
| `profileId` / `revision` | 服务端分配档案 ID，保存提交 `expectedRevision`；本机、游客、账号修订分别管理。 |
| `basics` | 姓名、电话、邮箱、城市及确认状态；至少一种联系方式满足完整性条件。 |
| `experiences[].factId` | 稳定经历 ID，编辑保留，单个档案内不可重复。 |
| `module` | `EDUCATION`、`SKILL`、`PROJECT`、`INTERNSHIP`、`RESEARCH`、`COMPETITION`、`CAMPUS`、`HONOR`、`CERTIFICATE`、`LANGUAGE`、`SELF_EVALUATION`、`CUSTOM`。 |
| `title` / `organization` / `customModule` | 标题、学校或组织、自定义类别；标题必填，CUSTOM 需有类别名。 |
| `startDate` / `endDate` | `YYYY-MM`；空字符串为未提供，结束月份不能早于开始月份。 |
| `originalText` / `source` | 用户事实原文；来源为 `MANUAL`、`TEXT_IMPORT`、`PDF_IMPORT`，保留摘录；PDF 可带关联原件的 `importId`。 |
| `confirmed` | 用户核对状态；未确认基本信息或经历不输出为确认事实，未确认偏好不提供给 C。 |
| `mastery` | `MASTERED`、`NOT_MASTERED`、`UNSPECIFIED`；未填写不能当作不会。 |
| `preferences` | 方向、城市、实习/校招或空值、到岗日期、1–36 月时长及确认状态。 |
| `migrationKeys` | 旧手工迁移的服务端幂等记录，普通保存不能由客户端覆写；新接续另用持久任务表。 |

完整性定位为 `basics`、`contact`、`education`、`preferences`、`experience`。不强制实习、科研或竞赛，已确认且有描述的课程项目或自定义经历可满足展示经历。

## 公开 Java API

跨模块只从 `com.jobassistant.modules.profile.api` 导入，前端只从模块 `index.ts` 访问。保留 C/E 使用的四字段 `ProfileSnapshot.Fact` 契约。

- `ProfileApi.getConfirmedSnapshot(userId)`、`getSnapshotAt(userId, revision)`：当前或历史确认事实；普通读取校验可信当前身份。
- `getConfirmedPreferences(userId)`：最新已确认偏好，空列表和可选空值保持原义。
- `getConfirmedDetails(userId)`、`getConfirmedDetailsAt(userId, revision)`：结构化来源、掌握状态、完整性及字符串修订。
- `ProfileTransferApi.preview/migrate`：保留的手工草稿同步，不能替代新持久登录接续。
- `ProfileContinuationParticipantAdapter`：mysql 模式为 A 注册一个真实 profile 参加者，校验精确草稿引用、预检及应用迁移。
- `ProfileAccountDeletionParticipant`：接受 A 的有效签名授权与租约，处理 B 的账号、关联游客和原件闭包。
- `ProfileCleanupApi.cleanupForAccountDeletion(userId)`：保留的本人清空入口，仅当前 ACTIVE 用户自己可用；管理员身份不能替代正式删除授权。

## HTTP 接口

成功响应为 `{code:"OK",message:"success",data:...}`。身份取自 A 的当前会话，公共请求层处理会话 CSRF；URL 不接受用来指定所有者的用户 ID。

| 方法与路径 | 用途 |
|---|---|
| `GET /api/profile/import-capabilities` | `{pdfUpload,maxBytes,maxPages}`；页面据实际依赖及模式启用上传。 |
| `GET` / `PUT /api/profile` | 账号档案；写入 `{expectedRevision,document}`。 |
| `GET /api/profile/completeness` | 缺失类别及定位信息。 |
| `GET /api/profile/snapshot` / `snapshots/{revision}` | 当前或历史确认快照。 |
| `GET /api/profile/confirmed` / `confirmed/{revision}` | 结构化确认事实。 |
| `GET` / `PUT /api/profile/preferences` | 当前偏好；写入 `{expectedRevision,preferences}`。 |
| `POST /api/profile/imports/text/preview` | `{text}` → 基本字段、经历候选和提示，不写档案。 |
| `POST /api/profile/imports/pdf` | 原始 `application/pdf` 请求体；`X-Pdf-Filename` 为 URI 编码显示文件名；返回 `{original,text,preview,partial,warnings}`。 |
| `GET /api/profile/originals` | 当前 USER/GUEST 命名空间的原件元数据。 |
| `GET /api/profile/originals/{importId}/content` | 校验所有者后下载。 |
| `DELETE /api/profile/originals/{importId}` | 单独删除原件，保留事实和历史。 |
| `DELETE /api/profile` | 本人清空账号 B 档案、历史及账号原件；整账号删除走 A 编排。 |
| `GET` / `PUT /api/profile/guest-draft` | 读取或比较修订保存当前服务器游客草稿。 |
| `POST /api/profile/guest-draft/login-receipt` | `{draftId,revision}` → `{receipt,expiresAt}`，引用只保存在当前标签页。 |
| `POST /api/profile/continuation/claim` | 已登录 USER 提交 `{receipt}`，明确绑定来源与目标。 |
| `GET /api/profile/continuations` | 当前账号已认领任务列表，支持刷新后恢复。 |
| `GET /api/profile/continuation/{id}` | 来源、目标、预检和已完成结果。 |
| `POST /api/profile/continuation/{id}/inspect` | 重新检查精确来源及目标版本。 |
| `POST /api/profile/continuation/{id}/resolution` | `{inspectionId,strategy:MERGE或REPLACE}` → `{resolutionToken}`。 |
| `POST /api/profile/continuation/{id}/apply` | `{inspectionId,resolutionToken}` → 原任务的迁移结果。 |
| `POST /api/profile/migration/preview` / `migration/confirm` | 保留的本机草稿手工同步流程。 |

PDF 下载固定安全附件名并使用 `Cache-Control: no-store`，所有者无权与原件不存在统一 404；文件名不作为路径或响应头。`PROFILE_INVALID`/`PROFILE_IMPORT_INVALID` 为 400，`PROFILE_FORBIDDEN` 为 403，档案或接续不存在为 404，旧修订或失效预检为 409。日志不记录完整简历、receipt 或 resolutionToken。

## PDF 与资料边界

生产 `PdfBoxTextExtractor` 使用 PDFBox 3.0.8，10 MiB、20 页；提取文字最多 30000 个 UTF-16 字符。先验证身份，再有界读取，解析完成发布原件时重新执行 A 的写入 guard，文档资源始终关闭。

损坏、加密（包括空打开密码）、纯扫描、零页、超页数和超字节文件明确拒绝。没有 OCR；混合扫描/文字页、部分页失败、中断或文字截断返回保留内容，并标为 `partial` 且提示补充，不能当整篇成功。完整失败不存原件、不写经历；成功上传只保存原件并返回未确认候选，仍需用户选择加入、核对、保存。详细实现见 [pdf-extraction.md](pdf-extraction.md)。

## 游客迁移与数据生命周期

本机草稿、服务器 GUEST 草稿、USER 档案分开管理。登录前先保存本机，读取服务器草稿差异，明确确认上传，再为精确草稿修订准备 10 分钟有效的登录引用（不超过游客本身期限）。服务端只保存引用哈希，引用不放 URL。登录后还需确认认领及迁移方案。

`MERGE` 保留账号基本信息和偏好，合并新增经历、去重并重新分配冲突 ID；`REPLACE` 明确替换当前资料但保留历史。确认状态不因迁移提高。预检绑定来源、目标档案/修订、目标 generation、策略和期限；变化后需重新核对。任务结果持久化，重复提交或刷新返回同一完成结果。A 的 ACCOUNT 来源回调与 B 的 PROFILE 独立入口共用绑定和幂等核心。

原件以 `(owner_kind,owner_id,import_id)` 隔离 USER/GUEST；迁移档案、历史、原件转移及完成结果在同一事务内提交。B 一旦认领便关闭原 GUEST 访问，不能继续利用旧游客身份写入或下载。删除参加者在 A 授权下封闭关联游客写入，清理内容、历史、接续引用/预检/任务及原件，保留必要防重开墓碑；已被 B 绑定其他账号的游客不因冲突的来源列表被误删。浏览器草稿与用户导出备份不能由服务器远程清除。

## 数据库、运行与验证

五份 B Flyway 迁移已在隔离 MySQL 8.4.11 实际执行：

1. `V202610102000002__profile_documents.sql`：档案及不可变历史。
2. `V202610102100002__profile_pdf_originals.sql`：原件元数据与二进制。
3. `V202610281600002__profile_continuation.sql`：游客草稿/历史、receipt、transfer、inspection。
4. `V202610281610002__profile_original_owners.sql`：原件 USER/GUEST 命名空间。
5. `V202610281620002__profile_target_generations.sql`：目标代次，防止删除重建后旧预检复用。

前端最多 200 条经历、单条 10000 字、文字导入 30000 字、JSON 恢复 16 MiB。同源 Web Locks 串行保存/清除，旧页面不能覆盖新修订；等待保存期间的新输入保留，损坏数据可导出原始备份。需要 localhost 或 HTTPS 及 Web Locks 支持。本机草稿没有账号隔离或服务器自动过期，不能替代账号持久存储。

当前前端 173 项（B 66）、后端 339 项（B 77）通过；真实页面已走通 PDF→游客服务器草稿→A 登录→明确合并→幂等读取→同一原件归账号。运行步骤和未完成事项见 [demo.md](demo.md)、[acceptance.md](acceptance.md) 和 [remote-review-20261028.md](remote-review-20261028.md)。已授权跨模块范围见 [dependency-request.md](dependency-request.md)。
