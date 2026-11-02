# 定向简历工作台与六种模板

日期：2026-11-02。用户已授权实施公司岗位定向补充和多模板方案；此次跨模块变更需由 A/B/C/D/E 对应负责人复核，不提交或推送。

## 使用流程

1. 在经历库确认真实资料。进入“我的简历”，新建并选择 1–20 条经历和模板。
2. 从公司招聘职位选择目标，或在 C 的 JD 页面粘贴原文、人工核对、保存目标，再点“创建定向简历”。公司名称本身不作为岗位要求。
3. 工作台调整内容、经历顺序、主题色、字号、行距和边距；保存当前版本。
4. 在工作台内或 AI 工具中开启定向优化，分析“已覆盖 / 已确认但遗漏 / 需要补充事实”。遗漏经历带入讨论；新事实先回经历库确认，再刷新依据并开启新会话。
5. 结束讨论获得 UPDATE/ADD 候选。勾选采纳项，D 从 E 公开 API 重读任务，对所选内容再次校验，创建新版本。放弃不改变原简历。
6. 检查 PDF 的实际分页，下载已保存的指定版本。历史恢复以旧内容创建新当前版本，保留原历史。

## 内容与版本

- 初始组装使用 B 的已确认原文，不经过模型，不声称完成了 AI 翻译。选择英文只决定语言标记与标题格式；英文正文在 E 中请求改写，并通过同样的事实校验。
- 正式简历只由 D 保存，E 不写 D/B 表。手动编辑不回写经历库，并更新内容修订。AI 确认及恢复新增版本。
- 每个版本保留正文、联系资料、事实/目标修订及 `Design(templateId, templateVersion, color, fontSize, lineHeight, margin)`。
- 六种模板：minimal 极简单栏、campus 校招标准、technical 技术项目、business 商务专业、sidebar 现代双栏、english 英文简洁。模板版本为 1；英文纯拉丁文本 PDF 使用 Times Roman，中文使用可嵌入中文字体。
- 内容预览按 A4 比例缩放，实际分页以服务端 PDF 为准。长文本自动换行分页，不静默删减内容；双栏分别分页。字号 9–14pt、行距 1.3–2、边距 12–28mm。
- 当前版模板围绕文字经历；证件照生成仍是 E 的独立工具，本次未接入照片到正式版本。没有宣称通用 ATS 通过率或录用概率。

## API（前缀 `/api/resume`）

统一 `{code,message,data}`，均要求真实账号，写入需要 CSRF。服务端从 A 取身份，不接受客户端 owner/userId。私有响应 `Cache-Control: no-store`。

| 方法 | 路径 | 行为 |
|---|---|---|
| GET | /capabilities | 存储实现及模板 ID |
| GET | /facts | 通过 B 公开 API 读取当前账号确认资料 |
| GET / POST | / | 列表 / 创建（name,targetId,factIds,language,design,requestId） |
| GET / PUT | /{id} | 读取 / 保存（baseRevision,name,snapshot,contact,design） |
| POST | /{id}/confirm | baseRevision,taskId,selectedSectionIds；只接收服务端生成的正式候选 |
| POST | /{id}/restore | baseRevision,versionId,requestId |
| POST | /{id}/copy | baseRevision,requestId |
| DELETE | /{id}?revision=… | 删除本人简历及版本 |
| GET | /{id}/versions/{versionId}/pdf | 指定保存版本的文字 PDF |

新建/复制/恢复用 requestId 幂等；候选用 taskId 和规范化采纳项指纹幂等，同任务改变采纳集合会冲突。正式候选需通过 B/C 修订和简历基准检查；模型校验在写事务之外，提交时再在 A 的账号可写锁内校验并 CAS 发布，防止模型调用期间的新编辑被覆盖。

错误：无权限 401/403；其他用户资源 404；修订/采纳集合冲突 409；事实校验或字形缺失 422；模型未配置/存储/字体不可用 503。跨模块业务异常通过公共 `ModuleApiException` 保留原错误码与 HTTP 状态，避免变成错误分派的权限提示。

## 存储和运行

- 新增迁移 `V202611021900004__resume_documents.sql`，仅创建 `resume_document`；未回改任何已应用迁移。
- MySQL 实现将内容、版本、当前指针及确认回执放在同一聚合中 CAS 发布。最多 100 份简历，每份最多 100 个版本，正文总长最多 30000 字。账号删除由 D 的 `AccountDeletionParticipant` 持签名执行授权清理 D 自有数据。
- local 使用内存简历存储，能力响应明确 `LOCAL_VOLATILE`，重启丢失。真实账号写入仍需 A 的数据库事务/guard，不能当作无需数据库的正式账号模式。
- PDF 复用已锁定的 PDFBox 3.0.8，不新增依赖。Windows 默认尝试 `C:/Windows/Fonts/simhei.ttf`；部署时可设 `RESUME_PDF_FONT` 为有权使用、可嵌入的中文 TTF 路径。未安装字体时明确失败，不生成缺字图片 PDF。
- 模型沿用 E 的 DeepSeek 配置；无密钥返回 `AI_NOT_CONFIGURED`，不产生假建议。英文/数字词元核对较保守，合法翻译也可能被拦截，需核对事实后重试。

## 验证范围

新增 D 工作流、CAS 存储、HTTP 错误契约、PDF 和 E 定向经历测试；覆盖逐项采纳、重复确认、并发编辑、事实变更、伪造事实引用及新增经历元数据。六种模板使用虚构中文长文本导出，检查文本可提取、分页和 PNG 排版。

本机 HTTP/浏览器联调使用独立 H2 内存数据库，运行真实 A/B/C/D/E 服务与账号/CSRF；仅为 H2 夹具将 C 的 JSON 列改为 LONGTEXT，并删除 MySQL 列排序语法。夹具和虚构资料均只保存在忽略的 `.cache/`，不修改真实数据库、不提交私有资料。该验证不等于真实 MySQL 升级或实网 DeepSeek 质量验收。

2026-11-02 验证结果：`npm run check`、前端生产构建及 189 项前端测试通过；Maven Wrapper `verify` 共 369 项，0 失败、0 错误、1 项跳过（原 C 官方采集条件测试）。Windows JDK 使用已有的 `-DargLine=-Djdk.net.unixdomain.tmpdir=…/.cache/java-sockets` 参数。浏览器验证了创建、模板切换不丢内容、保存、PDF 预览入口，以及 390px 窄屏下无横向溢出。测试服务在验收后关闭。
