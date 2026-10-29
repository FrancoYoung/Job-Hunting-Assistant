# P5 AI 候选、评分与照片验收记录

日期：2026-10-29。结论：**D 侧开发与模块验收完成；P5 的真实 E 对话、评分、照片联合验收仍待提供方接口就绪，阶段真实退出条件尚未满足。** 当前仓库没有兼容完整 v1 的 E provider，旧对话/评分组件也未挂载。不得将可控 provider 测试、合成照片或手工 PDF 回归记作真实 AI 业务通过。

结构化结果见 [verification.json](p5/verification.json)，接口、状态、调用示例与配置见 [integration.md](p5/integration.md)，E 的真实公开能力核查见 [dependencies.md](p5/dependencies.md)。本轮延续 P0—P4 未提交工作，只修改 D 归属文件，没有提交或推送。

## 1. 已实现行为

- 候选请求只提交操作 ID、已保存基准和优化要求。D 从数据库冻结完整正文、事实与目标，要求可信 provider 返回完整候选和绑定证据；浏览器不能提交 owner、候选正文或“已校验”标记。
- D 界面展示变化、冲突、候选正文和明确标为“未保存”的临时 PDF。正式保存仍由 P2 原子确认执行；重复确认返回原结果，放弃不创建版本。AI 候选必须保留基准照片，避免隐式替换或移除。
- 评分绑定 owner、简历、版本、修订、正文摘要及事实/目标快照摘要；手工输入、保存、恢复历史和迟到结果都不能让旧分冒充当前分。建议只进入优化要求输入框，仍需发起候选并确认。
- 候选拒绝未确认手工描述；有依据的手工正文允许质量评分，但评分不会赋予事实确认。完整字段的语义真实性仍需 E 验证，岗位要求不能用作个人事实证据。
- 正式确认与通知待办在同一 MySQL 事务写入。通知失败保留已保存内容，可查询、单独重试及后台恢复；稳定事件 ID 供 E 去重，通知重试不重复创建版本。
- 照片须用户选择并预览后显式应用，选择绑定 assetId 和 SHA-256。源服务同 ID 换图时返回 PHOTO_CHANGED，不能悄悄应用另一张图片。D 校验所有者、字节摘要、尺寸及 PNG 结构，并保存私有不可变字节。
- 照片应用与移除更新当前版本的 revision，并重新编译检查单页；历史、复制和恢复使用对应冻结照片，源图变更/删除不改变旧简历。不存在自动插照或浏览器外链注入。
- AI/照片调用使用有界线程池、超时、取消和实际退出跟踪。删除关闭该资源的后续调用；账号清理必须等待仍占有资源的调用退出，不能把中断请求当作已清理完成。

新增两条迁移、三张 D 表：`resume_ai_request`、`resume_ai_outbox`、`resume_photo_snapshot`；D 累计 10 表。没有回改已应用迁移，也没有读取 E 内部存储或修改 A/B/C/E、公共路由和依赖。

## 2. 数据、环境与证据

沿用 Java 21、Node 22、独立 MySQL 8.4.13（3307，`job_assistant_resume_p2`，SSL REQUIRED）和本机受控 XeLaTeX。测试始终启用 `RESUME_MYSQL_TEST=true` 与 `RESUME_PDF_TEST=true`。持久化测试使用真实 MySQL；A/B/E 输入与服务通过可控替身构造，以便检验竞争和拒绝边界。真实 HTTP/浏览器运行未注入 E 替身。

| 检查 | 范围与实际结果 | 证据 |
|---|---|---|
| 后端全量 verify | 467 项通过（P5 新增 73），失败/错误/跳过均为 0；覆盖候选/评分/通知、照片、HTTP DTO 与真实编译 | [汇总](p5/verification.json)、本地 `.cache/resume-p5/maven-final.log` |
| 候选/评分/通知持久化 | 真实 MySQL；确认竞争、过期、归属、正文/目标绑定、手工保存、通知失败/恢复、删除、超时 | `ResumeAiCollaborationPersistenceTest`、既有 `ResumePersistenceTest` |
| 照片与清理 | 真实 MySQL；显式应用、选择后换图、字节不可变、源失效、复制恢复、越权、篡改、删除竞争及实际任务退出 | `ResumePhotoPersistenceTest`、`PhotoBytesTest`、`ResumeDeletionParticipantTest` |
| 前端 | 构建/类型检查通过；23 文件、159 项测试通过（P5 新增 34），含候选、评分、临时预览、照片、迟到响应和幂等 | `.cache/resume-p5/frontend-build.log`、`frontend-tests.log` |
| 真实 HTTP | 92 项检查通过（78 个 HTTP 请求）；A 登录/CSRF/owner、严格字段、请求上限、未就绪拒绝、正文版本不变、手动保存与删除清理 | [HTTP 报告](p5/http-verification.json) |
| 真实 Chrome | 8 项场景通过，无请求 mock；AI/照片不可用提示、手工事实提示、dirty 保护、保存后新修订 PDF、刷新与删除 | [浏览器报告](p5/browser-verification.json) |
| 合成照片 PDF | 三份真实编译结果均为 A4 单页；图片对象数分别为 1/0/1；可提取中文并已检查页面布局 | [PDF 检查](p5/pdf-verification.json)、[应用照片](p5/artifacts/applied-photo.pdf)、[移除照片](p5/artifacts/removed-photo.pdf)、[完整合成头像样例](p5/artifacts/synthetic-portrait.pdf) |

应用/移除照片两份样例使用纯色 PNG，完整简历使用 P1 非真人合成人像；它们验证字节快照与版面，不证明 E 照片生成质量。真实浏览器 PDF 来自虚构手工输入，共 20948 字节；预览与下载复用同一合格产物，摘要核对记录在浏览器报告中。页面无运行错误，唯一控制台 404 为既有共享入口 `favicon.ico`，未修改 A 文件。截图：[AI 未就绪](p5/artifacts/04-ai-unavailable.png)、[照片未就绪](p5/artifacts/05-photo-unavailable.png)、[保存后完整页面](p5/artifacts/03-manual-pdf-ready.png)；[手工 PDF](p5/artifacts/manual-regression.pdf)与[渲染图](p5/artifacts/manual-regression.png)。

复核补齐了候选不得隐式移除照片、确认成功后立即使旧评分过期，以及删除与尚未登记外部调用之间的竞态。真实浏览器复核还修复了再次保存后照片面板状态被两个 watcher 清空的问题，最终重跑验证提示持续可见。新增照片候选用例曾因 Mockito 重设替身触发旧 Answer 出错，修正测试设置后全量 467 项通过。

构建输出沿用隔离目录，避免同步产生重复 class 文件；未修改共享 POM。原输出保存在忽略目录，最终产物恢复到正常 `backend/target`。清理后活动简历、版本、修订、导出、生成、AI 请求、通知和照片快照均为 0，3307/18083/5175 已关闭，两处编译临时目录均为空。归属清单 576 文件，包含 P0—P5 的 228 个变更全部归 D；相对 P4 基线本轮新增/变更 76 文件，范围外变更为 0，P1 文件及既有迁移摘要未变。`npm run check`、模块边界和 4 项工程工具测试均通过；产物摘要记录在汇总中。

## 3. 对照指南的验收结果

下表每项的正式验收状态为“模块测试通过；待真实联调”。真实拒绝路径和真实渲染通过，并不能代替真实 E 对话、语义校验、评分和照片服务。

| 编号 / 指南条件 | 前置条件、操作与预期 | 实际结果与证据 | 待处理事项 |
|---|---|---|---|
| P5-01 / 对话候选不提前保存，放弃不增版 | 可控 provider 返回 PENDING/READY/BLOCKED，查看正文和临时 PDF 后放弃 | 持久化与前端测试证明基准内容不变、放弃不增版、候选不可正式下载 | E 公开完整 v1 候选与真实多轮对话组件后执行真实场景 |
| P5-02 / 合法确认只产生一个新版本 | 已确认事实、有效完整证据、当前基准；并发确认同一任务 | 原子并发确认、旧版保留、放弃阻止迟到候选、删除清理及通知待办回滚通过 | 真实 E 证据与保存通知接收去重联调 |
| P5-03 / 手工保存使旧候选失效，重复确认可恢复 | 候选期间更改正文；成功确认后再次确认或改变当前修订 | 旧基准拒绝；成功回执重放不增版；通知失败不重复保存 | 真实 E 长任务与网络响应丢失演练 |
| P5-04 / 浏览器不能伪造校验 | 添加 owner、passed、validation、正文等字段，或伪造 taskId | DTO/真实 HTTP 拒绝，归属与绑定错误的可信返回也不能入库 | 真实 E 全字段语义核验，不以 D 结构检查替代 |
| P5-05 / 评分绑定准确，建议走候选 | 后端注入错正文摘要，前端注入错 owner/修订/目标修订及迟到响应；使用建议 | 错误绑定拒绝，手工内容变化或确认新版本后旧分失效，建议不自动修改正文；报告到期判断已作源码复核 | 真实评分规则、正确目标与多轮对话切换联合验收 |
| P5-06 / 照片主动选择，单页与权限保持 | 列表/预览不应用；显式应用，改图、越权、旧基准、源删除、复制恢复 | SHA 精确选择、原子私有快照、权限及真实单页编译通过 | E 已保存照片的真实 owner/字节协议及实际 UI 联调 |
| P5-07 / 手工新事实不自动变已确认 | 保存手工描述后尝试候选，或让 provider 返回无引用确认内容 | MANUAL_UNVERIFIED 保留；候选请求拒绝未确认描述；评分不升级事实身份 | B 确认事实回流与 E 完整正文校验共同验收 |

指南原七个真实验收复选框保持未勾选。尤其“通过 E 公开入口接入对话与评分组件”尚未完成真实集成：当前 D 提供单次优化要求与完整 v1 展示，不把旧组件恢复的无关会话或旧扁平 snapshot 当作新协议。

## 4. 复跑方法

先停止使用此测试库的应用，释放协调器锁。在仓库根目录运行：

```bash
source .tools/resume-p0/env.sh
python3 .tools/resume-mysql/manage.py start
source .cache/resume-p2/mysql/backend.env
export RESUME_MYSQL_TEST=true
export RESUME_PDF_TEST=true
(cd backend && bash mvnw -B verify)
npm --prefix frontend run build
npm --prefix frontend test
npm run docs:ownership
npm run check
```

再按 P3 启动方式运行 mysql 后端（18083）与 Vite（5175），执行：

```bash
python3 docs/modules/resume/p5/verify-http.py --base-url http://127.0.0.1:18083
node docs/modules/resume/p5/verify-browser.mjs
```

这两个脚本有意验证当前“无兼容 E provider”的真实状态。E 接通后应增加新的真实成功场景，不能伪造能力开关满足断言。账号/会话凭据仅存忽略目录，报告与截图不包含认证信息；测试简历通过正规删除流程清理，最小操作回执/墓碑保留。

## 5. 完成真实阶段验收的条件

E 需提供兼容完整 `resume.v1` 的候选、完整字段校验证据、精确 binding 评分、稳定事件 ID 的通知接收与可信照片字节，并更新公开对话/评分组件的 revision、目标、事件和恢复契约。E 适配器还须遵守其已有外部处理同意机制，不能以 D 请求代替所需同意。B 的确认事实源和 P4 真实生成依赖同样仍待接通。

这些条件就绪后，再完成真实多轮对话、评分建议、候选临时 PDF、确认/放弃及并发、通知失败恢复、照片选择和单页检查的联合演练。P6 与原暂缓范围没有计入本轮完成项。
