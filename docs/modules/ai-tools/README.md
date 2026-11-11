# E AI 优化与工具模块接口

2026-11-11 后续：已接入真实 DeepSeek SSE、版本化协作 Prompt、针对性问题卡、自动候选校验，以及会话内确认保存和 PDF 下载。配置、接口、真实连接证据与 Review 见 [简历协作助手](resume-agent-20261111.md)。

2026-11-11：新增按简历组织会话的独立 AI 工作区，证件照与中英互译统一到工具栏。布局、接口、实施范围和代码 Review 见 [工作区方案与 Review](workspace-plan-20261111.md)。

负责人：E。主线：对话修改、事实校验、评分与证件照。

## 2026-11-04 证件照分步编辑

证件照入口移至“简历工作台”的“工具栏”。当前页面采用“上传自动分割 → 点选／笔刷修正 → 拖拽缩放旋转正装 → 领口衔接 → 最后裁切预览与保存”，复用现有本地模型与素材；面部锁定，不调用DeepSeek或生成五官。完整操作、接口、限制和验收见 [分步编辑说明](photo-editor-20261104.md)。下文固定尺寸先生成再微调的界面描述属于旧流程，原接口继续兼容。

## 2026-11-02 公司岗位定向补充

AI 页面支持选择正式简历、C 的目标公司岗位及核对后的 JD；开启时冻结目标详情。新增 `POST /api/ai-tools/copilot/conversations/{id}/analysis`，返回岗位要求对应的 COVERED/AVAILABLE/MISSING 和补充问题。分析只提供建议，正式 ADD/UPDATE 候选仍经独立事实校验；单位、日期和分类从 B 的确认经历取得。没有事实依据时引导补充经历库，不自动回写。正式候选可跳转 D 勾选采纳并保存新版本，详见 [工作台协议](../resume/workbench-20261102.md)。

## 2026-10-28 GitHub 接口同步

已整合 A `930661e` 与 C `cd8992d`，以 GitHub 的可信身份、CSRF 和权限规则为准。E 的对话、评分和照片现要求真实登录账号，已移除匿名安全链；写入和结果发布接入 A 的账号可写 guard。旧匿名体验数据不会自动归属到账号。下文早期 local/浏览器匿名会话说明仅代表原型历史；当前启动登录需配置 A 的 MySQL 持久化。完整影响及备份见 [同步记录](github-sync-20261028.md)。

## 简历对话基础闭环

已实现本地“当前简历 → 多轮讨论 → 结束提取需求 → 事实校验 → 修改候选”。页面位于 `/ai-tools`，使用服务端 DeepSeek，API 密钥默认留空；空密钥明确报错，不生成假回复。支持手动核对资料联调和按简历 ID 调用公开接口，两种来源明确区分。接口、配置、候选协议、限制和验证见 [copilot.md](copilot.md)。

安全规则统一使用 A 的登录与 CSRF。MySQL 模式的会话、评分和候选已持久化，默认保留 30 天，支持历史记录与重启恢复，详见 [持久化说明](persistence.md)。正式 B/D 资料接口仍待联调。

## 简历评分与建议带入

已接入同一 DeepSeek 客户端，实现冻结简历的四维质量分、综合分、可选核心岗位要求覆盖、原文证据、可执行建议及“一项建议 → 独立对话 → 事实校验 → 修改候选”。密钥默认留空，缺少密钥时不返回假评分；无目标不生成岗位匹配分。权重、版本绑定、接口和限制见 [scoring.md](scoring.md)。本轮按用户授权调整 D 的工作台组件接入，未修改其数据保存逻辑。

## 基础证件照（local 模式）

独立页面：`http://127.0.0.1:5173/ai-tools/photo`。已实现 JPG/PNG 上传、拍摄方向校正、去除元数据、单人检测、AI 抠图和人脸对齐、一寸/二寸裁剪、白/蓝/红背景、0–3 级轻度肤色提亮、保留原脸的正装模板合成、预览、手动保存、PNG 下载、原图独立删除及整组删除。照片不自动写入简历。磨皮、发型调整尚未实现；基础美颜使用上游 `whitening_strength`，不修改五官。

处理引擎是 [HivisionIDPhotos](https://github.com/Zeyi-Lin/HivisionIDPhotos)，源码固定到 `5c191e2577f14755a69d9df6db415fab23aca484`，采用 MODNet + MTCNN、ONNX Runtime CPU 推理。上游源码、模型及 Python 环境放在忽略的 `.tools/`；不复制第三方源码进本项目业务目录。代码许可证为 Apache-2.0，保留上游仓库 LICENSE；模型下载来自上游官方 release，SHA-256 固定于安装脚本。调用文档见 [上游 API](https://github.com/Zeyi-Lin/HivisionIDPhotos/blob/master/docs/api_CN.md)。

`photo-runtime/photo_engine.py` 是 E 维护的兼容入口：只处理 mtcnn-runtime 1.0.0 在无候选人脸时的 `np.vstack([])` 特定异常，转换为空检测，由上游正常返回人脸错误；不会把其他推理异常伪装为成功，也不修改上游源码。

### 换正装与原脸保护

页面可选择“原服装”“深色领带西装”“灰色领带西装”，也可在“调整领口与大小”中改变服装大小（80–120%）、左右位置及领口高低（各 ±8% 画幅）。调整后点击重新生成；确认前只替换预览，已保存结果不会变化。

换装复用 [yakhyo/face-parsing](https://github.com/yakhyo/face-parsing) 的 MIT 项目 BiSeNet ONNX 推理与 [Goohaitools-comfyui](https://github.com/goohai/Goohaitools-comfyui) 的 GPL-3.0 正装素材。无需 GPU、外部 API 或新增公共依赖。固定版本、权重校验及许可见 [SOURCES.md](photo-runtime/SOURCES.md)。本次改动全部位于 E 的模块及文档目录，没有进一步修改 A 的配置。

流程先生成与“原服装”相同参数的裁剪照，再分离原脸、头发、颈部与衣物。素材原背景、头部开口和颈部皮肤被移除，服装按原面部尺寸定位。下巴上方全部像素和头发主体被锁定，衣服不会覆盖这些区域；下巴以下发丝边缘按原片发色筛除误识别的旧衣领，复杂发丝仍可能有边缘瑕疵。换装完成后逐像素检查保护区与合成前一致，再返回成功。这个检查保证同次裁剪/美颜参数下的保护区不变，不代表整个输出等同于未裁剪的上传照片，也不是身份认证。

这是模板合成，不是生成式虚拟试衣。素材服装存在左右镜像，默认版型不保证适配所有肩宽、姿态及遮挡；可用微调改善领口。无法可靠识别脸部或颈部时明确返回失败，保留原图和已有结果，建议使用包含头顶、颈部和双肩的正面照。美颜关闭时不额外调整面部肤色；美颜开启时沿用用户所选的基础提亮。

### 安装、启动、停止

在仓库根目录执行。安装脚本要求已有 Git、Python（用于安装 uv）和 curl；使用独立 Python 3.10.22 环境，不修改项目公共 npm/Maven 依赖或全局 Python 包。

```powershell
# 首次安装 / 按已锁定版本检查依赖
powershell -NoProfile -ExecutionPolicy Bypass -File .\docs\modules\ai-tools\photo-runtime\setup-photo.ps1
# 后台启动本地 CPU 图像服务，端口 8081
powershell -NoProfile -ExecutionPolicy Bypass -File .\docs\modules\ai-tools\photo-runtime\start-photo.ps1
# 按仓库说明启动前后端（需要 JDK 21）
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-dev.ps1
# 分别停止
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\stop-dev.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\docs\modules\ai-tools\photo-runtime\stop-photo.ps1
```

此电脑也提供忽略的 `.tools/start-local.ps1` 与 `.tools/stop-local.ps1`：使用项目内 JDK 并管理三个服务。图像服务日志在 `.cache/photo-runtime/engine.out.log` 和 `engine.err.log`；启动和停止脚本检查 PID、创建时间、可执行文件、命令行和仓库身份，不按端口强杀其他程序。运行期间不修改进程记录。

### 照片接口和权限

统一 JSON 为 `{code,message,data}`，图片端点返回二进制。所有业务接口只在 `local` profile 注册；A 的 `SecurityConfig.java` 在用户明确授权后增加了本地照片路径规则，CSRF 防护保留，其他业务路径仍默认拒绝。

| 方法及路径（前缀 `/api/ai-tools/photos`） | 行为 |
|---|---|
| `GET /session` | 建立本地会话，返回 CSRF 请求头名称、令牌、图像服务可达状态及 `outfitAvailable` 换装模型/素材就绪状态 |
| `GET` | 当前会话的照片列表 |
| `POST` | 上传图片原始字节，Content-Type 为 `image/jpeg` 或 `image/png`，最大 8 MB |
| `POST /{id}/generate` | 参数 `{size: "one-inch"或"two-inch", background: "FFFFFF"或"438EDB"或"D93025", beauty: 0到3, outfit: "none"或"dark-suit"或"gray-suit", outfitScale: 80到120, outfitX: -8到8, outfitY: -8到8}`；换装字段可省略，默认原服装与 `100,0,0` |
| `POST /{id}/save` | 用户确认后把预览复制为独立的已保存结果 |
| `GET /{id}/images/{original或preview或saved}` | 当前会话访问图片；`download=true` 返回附件 |
| `DELETE /{id}/original` | 只删除原图，预览及保存结果保留 |
| `DELETE /{id}` | 删除整组原图、预览、保存结果及元数据 |

所有修改请求必须携带 `/session` 返回的 CSRF 头和同一浏览器的 HttpOnly `JSESSIONID` Cookie。服务端生成并在会话内保存独立所有者标识，不信任前端传入用户 ID。别的会话替换照片 ID 时，查询、下载、生成、保存和删除均返回 404。客户端只在 CSRF 403 时刷新令牌重试一次，不重复提交推理失败的请求。

本地体验版尚未接入 A 的真实账号：照片属于当前浏览器会话，会话过期、退出浏览器会话或后端重启后无法继续访问。不要把这个方案用于生产账号授权。A 实现身份系统后需改为可信账号所有者，并接入账号清理；未开放 MySQL/生产模式的照片 API。

### 输出与数据生命周期

- 一寸：295×413 px（约 25×35 mm）；二寸：413×579 px（约 35×49 mm）；生成输出 PNG，保留上游 300 DPI 元数据。尺寸为本项目的固定规格，不承诺满足所有机构要求。
- 原图、预览、保存结果独立存储。重新生成只替换预览，只有用户再次保存才替换已保存结果；删除原图后不能重新生成，但已有预览与保存结果仍能下载。
- 换装样式和微调参数分别记录在预览/已保存结果中。旧记录缺少换装字段时按“原服装”读取，兼容已有本地文件。素材缺失、领口不适合、保护检查不通过均不产生假成功。
- 本地文件位于忽略的 `storage/ai-tools/photos/<随机UUID>/`。文件按创建时间保留 24 小时，启动后或下一次上传时清理到期文件，不是常驻定时清理。每个会话最多 20 组照片。需要长期保留时应下载到自己的设备。
- 原图输入仅接受有效 JPG/PNG、至少 100×100、单边最多 6000、最多 1200 万像素。浏览器和后端均会缩小至最长边 2000 并去除元数据；存储中的“原图”指经过规范化的上传图。
- 当前生成是同步请求，页面显示处理状态，不提供持久任务队列。推理超时、无单人面孔、服务不可达和无效图片有明确错误；失败不会替换上一次预览或保存结果，原图保留。
- `photo.hivision-url` 默认 `http://127.0.0.1:8081`，适配器仅允许回环地址；`photo.storage-directory` 默认 `storage/ai-tools/photos`。配置键只在 E 类中声明，无公共配置文件改动。图像服务未使用外部照片 API 或付费密钥。

### 验证

前端覆盖会话 CSRF、令牌过期重试和模型失败不重试；后端覆盖跨会话隔离、CSRF、非 local 拒绝、无效输入及路径、预览与保存隔离、删除原图、失败保留数据、上游 data URL 解码。真实联调用上游随仓库附带的 `demo/images/test0.jpg`，样例和生成照片只保留在忽略目录，禁止提交私人照片。

三个服务启动后，可在仓库根目录执行 `& .\.tools\photo-venv\Scripts\python.exe .\docs\modules\ai-tools\photo-runtime\verify-photo.py`。该脚本用独立会话验证六组尺寸/背景、300 DPI、保存/删除原图、跨会话与 CSRF、无脸图片失败；最后仅删除它自己的测试记录。报告在忽略的 `.cache/photo-live-verification.json`。

换装单元测试：`& .\.tools\photo-venv\Scripts\python.exe .\docs\modules\ai-tools\photo-runtime\test_outfit.py`。覆盖两款正装、极端位移与缩放下原脸/长发像素不变、无效样式及遮挡颈部失败。真实全链路测试：`& .\.tools\photo-venv\Scripts\python.exe .\docs\modules\ai-tools\photo-runtime\verify-outfit.py`，验证两款正装和两种尺寸、面部像素与同参数原服装照一致、已保存样式隔离、原图删除后仍可下载；仅创建和清理自己的示例测试记录。

## 其余 AI 能力的当前状态

`GET /api/ai-tools/status` 保留公共框架约定的 `SCAFFOLD` 状态；具体本地对话/评分和照片能力分别查询 `/copilot/session` 和 `/photos/session`。公开候选查询已接入可信账号作用域，当前依赖 A 未完成时明确失败；不能仅凭公共状态值判断所有 E 业务均未实现。

## 对外契约

前端从 `@/modules/ai-tools` 引用公开类型。后端从 `com.jobassistant.modules.aitools.api` 引用 `AiToolsApi` 与 `ChangeProposal`。禁止其他模块引用 service、web 或未来的 repository。

数据字段已形成初始骨架，业务开发前与调用方确认必填、空值、权限和错误码。当前契约不能当成完整业务需求。

## 开发入口

- `AiToolsService.java`：修改候选的公开查询接口。
- `ChatService.java`：本轮会话与结束后的修改需求提取。
- `FactCheckService.java`：生成文本与确认事实的一致性校验。
- `ScoringService.java`：绑定简历修订与岗位目标的评分。
- `PhotoService.java`：本地照片原图、预览及保存结果管理；`HivisionPhotoClient.java`：真实图像服务适配。

页面、测试、迁移和接口文件的完整归属清单见本成员分工文件。业务接口及验收样例在此文档持续补充；未接入的功能不要返回伪造成功。
