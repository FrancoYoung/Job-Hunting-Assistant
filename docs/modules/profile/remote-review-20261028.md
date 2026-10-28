# B 对照远端与本轮集成记录

查看日期：2026-10-28。先通过 origin 实际 fetch 检查 main `ec6b1b04a84d888cd7f6dc540774d93ab80df5f9` 及 A/C/E 分支，再在独立工作区继续 B。本轮合入 A `05f703e` 后 HEAD 为 `a5cfd54`；这两个基线不要混为一谈。本记录不代表全部外部服务或整站验收。

## 已读取的其他模块

| 模块 | 远端代码现状 | B 的对接结论 |
|---|---|---|
| A | main 已有认证、游客身份、CSRF、持久接续及删除编排；A 分支 `05f703e` 补游客写入 guard 和接续恢复。 | 经用户授权合入该提交。B 事务使用可信 USER/GUEST guard，共享请求层处理 CSRF；接续与删除通过 A 公开 SPI。 |
| C | 岗位/JD/招聘/匹配已实现，使用 B 的四字段 `ProfileSnapshot.Fact`。 | 保留既有事实契约；完整生成接续尚缺 `TargetContinuationParticipant`。 |
| D | `ResumeService` 明确返回未实现。 | B 提供事实 ID 和历史修订，但不能宣称正式简历生成打通。 |
| E | main `ec6b1b0` 包含对话、评分、照片及 MySQL 持久化，事实核对只使用确认事实。 | 不让润色结果自动改写经历；外部 AI/照片服务仍有配置前提。 |

远端参考：[A 交接](https://github.com/FrancoYoung/Job-Hunting-Assistant/blob/ec6b1b04a84d888cd7f6dc540774d93ab80df5f9/docs/modules/account/orchestration-handoff.md)、[C 证据规范化](https://github.com/FrancoYoung/Job-Hunting-Assistant/blob/ec6b1b04a84d888cd7f6dc540774d93ab80df5f9/backend/src/main/java/com/jobassistant/modules/jobs/service/EvidenceNormalizer.java)、[D 生成服务](https://github.com/FrancoYoung/Job-Hunting-Assistant/blob/ec6b1b04a84d888cd7f6dc540774d93ab80df5f9/backend/src/main/java/com/jobassistant/modules/resume/service/ResumeService.java)。这些链接固定到读取时版本，不能代表未来 GitHub 状态。未取得可用的 PR 审批/CI 列表，不推断不存在 PR。

## 本轮 B 实现

工作区 `E:\软工实验\Job-Hunting-Assistant-B-integration`，分支 `feat/profile-integrate-main-20261028`。原目录和旧分支保留；本轮实现发布到此集成分支，先前本地 `ebd485c` 不能单独当作远端已发布的依据。

- 用户授权的共享变更为 POM 接入 PDFBox 3.0.8，以及合入 A 的既有 `05f703e`；没有增加前端 PDF.js。其他业务变更在 B 目录。
- 生产 PDFBox 提取真实文件，限制 10 MiB/20 页/30000 字符，拒绝损坏/加密/纯扫描，部分成功保留文字并明确 partial，所有候选须核对。
- 服务端 GUEST 草稿与历史、精确修订引用、登录 receipt、预检与 resolutionToken、PROFILE/ACCOUNT 两入口持久幂等均已实现。B 单独登录迁移不依赖尚缺的 C/D 生成能力。
- 原件按 USER/GUEST 命名空间隔离，迁移与档案/历史/完成结果同事务，认领后关闭旧 GUEST 访问。目标 generation 阻止删除重建后的旧预检复用。
- 签名删除参加者扩展到关联游客、接续元数据及原件；冲突来源中已绑定其他账号的游客被排除，保留防重开墓碑。本机备份不能远程抹除。
- 保留四字段事实快照、选择性候选、共用解析语料、Web Locks、离开提醒、保存期间新输入保护及 16 MiB 备份恢复。

## 验证与剩余对接

前端构建和 173 项测试通过（B 66），后端 339 项通过（B 77）。五份 B Flyway 迁移实际在隔离 MySQL 8.4.11 执行。真实页面完成 PDF→游客草稿→A 登录→明确合并→重复读取不增修订→原件归账号，详见 [acceptance.md](acceptance.md) 和 [demo.md](demo.md)。

C 的目标接续参加者、D 的正式生成、所有模块整账号删除和生产恢复仍需团队推进。B-01 至 B-11 不整体勾选。当前验收范围明确为 B Demo 及其已列自动/实库验证。
