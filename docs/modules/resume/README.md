# D 简历工作台模块接口

负责人：D。主线：定向生成、编辑、预览确认、版本与导出。

## 开发阶段与本轮范围

开发顺序、阶段交付物、验收标准和协作依赖见[开发阶段说明指南](开发阶段说明指南.md)。本轮采用 XeLaTeX 生成中文为主、允许英文内容的 A4 单页简历；独立英文简历与多页支持暂缓。先完成 D 的独立开发与契约测试，再进行真实联调。

P0 环境与工程基线已完成，见 [验收与复现记录](P0-环境与工程基线验收记录.md) 和 [协作依赖清单](P0-协作依赖清单.md)。[P0 验证器](p0/verify-baseline.mjs) 提供工程检查与真实 HTTP 探测；报告保存在 Git 忽略目录。

P1 契约与本机单页排版验收已完成，见 [P1 验收记录](P1-契约与单页排版验收记录.md)、[数据/候选契约](p1/contracts.md)和[编译运行说明](p1/runtime.md)。新增 Java/TypeScript v1 数据模型、受控模板与真实隔离编译参考实现，提供五份虚构 PDF 和可复跑测试；[标准样例](p1/artifacts/standard.pdf)可直接查看。

P2 持久化、权限与版本底座已完成，见 [P2 验收记录](P2-持久化权限与版本验收记录.md)与[持久化/API 约定](p2/persistence.md)。真实 MySQL、登录 HTTP、并发、原子幂等和实际进程重启验证通过。B/C/E 新契约仍待提供方确认。P3 在此基础上接入编辑器和正式 HTTP 导出；真实 AI 集成属于 P4—P6。

P3 新增列表、结构化编辑器、版本历史和私有 PDF 编译/预览/下载，见 [P3 验收记录](P3-编辑预览与导出验收记录.md)、[导出 API 与任务生命周期](p3/exports.md)和[编译桥](p3/runtime-bridge.md)。正文保存与 PDF 成功分别显示；旧结果和超量失败不会覆盖新修订。

P4 D 侧首次岗位定向生成开发与模块验收已完成，见 [P4 验收记录](P4-岗位定向生成验收记录.md)、[生成接口与配置](p4/generation.md)和[真实依赖核查](p4/dependencies.md)。前端提供空草稿生成入口和能力提示；没有真实完整事实校验时拒绝保存 AI 内容。B/E/模型依赖仍阻塞真实生成退出条件，六项真实验收未勾选。

P5 D 侧候选预览/确认、评分绑定、保存通知和显式照片流程已实现并通过模块验收，见 [P5 验收记录](P5-AI候选评分与照片验收记录.md)、[集成接口与配置](p5/integration.md)及 [E 依赖核查](p5/dependencies.md)。当前没有兼容 v1 的真实 E provider，旧 E 组件未挂载；界面显示真实不可用状态。合成照片已通过真实单页 PDF 检查，真实 E 对话、评分和照片仍待联调。

P6 已完成当前可执行的真实 A/C/D 联调、MySQL 重启与故障恢复、浏览器保存响应丢失恢复、管理员隔离及单页回归，并修复通知扫描阻塞和候选放弃任务类型检查。见 [P6 验收记录](P6-真实联调与交付验收记录.md)、[验收矩阵](p6/matrix.md)、[运行手册](p6/runbook.md)和[待合并说明](p6/merge-notes.md)。后端 469、前端 161、HTTP 713、浏览器 16 项通过；B/E/模型、全账号清理与目标部署仍阻塞完整 P6 退出条件。

## 当前可运行接口

`GET /api/resume/status` 保留原有 `SCAFFOLD` 诊断响应，以兼容工程基线探测；它不表达全部业务开发进度。真实业务入口为 `/api/resume/v1/resumes`，在 `mysql` 模式提供创建、列表、读取、保存、改名、复制、恢复、删除、版本/修订读取及候选确认底座。写接口严格校验 JSON、当前用户、CSRF、资源归属和并发基准；`local` 模式明确不可用。正式 PDF 接口位于 `/{resumeId}/exports`，指定已保存版本/修订；状态、缓存和文件访问均重新鉴权。前端入口为 `/resumes`、`/resumes/editor?id=…`、`/resumes/versions?id=…`。

## 对外契约

2026-10-27 按用户授权调整工作台的 E 组件接入：`ResumeCopilotPanel` 内已组合评分与对话，不再额外渲染独立评分占位。单项评分建议可开启独立优化会话并返回候选，使用说明见 [E 评分接口](../ai-tools/scoring.md)。此接入作为先前的 E 联调尝试保留说明。P5 正式编辑器采用 D 的完整 v1 候选/评分/照片界面，按真实 provider 能力启用；旧 E 对话/评分组件因缺少 revision、完整正文证据和保存回执协议未挂载，不能把先前联调尝试算作 P5 真实业务验收。

前端从 `@/modules/resume` 引用公开类型。后端从 `com.jobassistant.modules.resume.api` 引用 `ResumeApi` 与 `ResumeSnapshot`。禁止其他模块引用 service、web 或未来的 repository。

新增 `api.v1.ResumeWorkspaceApi` 保存与读取完整结构化内容；`ResumeTaskPublisher` 是可信进程内入口，没有浏览器发布接口。旧 `ResumeApi.getSnapshot` 在 MySQL 模式提供本人有依据版本的只读展平视图，缺少依据时明确拒绝；不能把旧形状的候选直接当成完整 v1 正文保存。跨成员字段和新候选生产协议仍须与提供方确认。

## 开发入口

- `MysqlResumeService.java`：真实 MySQL 的正文读写、版本、候选确认底座；旧 `ResumeService.java` 仅保留非 MySQL 占位兼容。
- `ResumeGenerationService.java`：基于 B 与 C 数据生成中文为主的单页简历，并调用 E 校验；独立英文版按本轮范围暂缓。
- `ResumeVersionService.java`：原骨架保留；当前幂等确认、修订冲突与恢复由 `MysqlResumeService.java` 实现。
- `PdfExportService.java`：所选已保存版本及未保存候选的私有 PDF，照片取 D 冻结字节。
- `ResumeAiCollaborationService.java`：完整 v1 候选/评分任务和保存通知恢复。
- `ResumePhotoService.java`：按用户选中的摘要读取可信照片，显式应用并与清理协调。

页面、测试、迁移和接口文件的完整归属清单见本成员分工文件。业务接口及验收样例在此文档持续补充；未接入的功能不要返回伪造成功。
