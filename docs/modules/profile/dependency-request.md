# B PDF 依赖与 A 接入记录

更新日期：2026-10-28。本文件记录接入决策与当前前提，已完成项不再列为待授权请求。

## 本轮已完成

用户此前要求“只做 B 文件，依赖交给 A”。本轮补齐关键 Demo 能力时，用户已明确授权以下两项跨模块接入，集成基线 `a5cfd54` 包含 A 提交的合入结果：

| 接入 | 当前状态与用途 |
|---|---|
| `backend/pom.xml` 增加 `org.apache.pdfbox:pdfbox:3.0.8` | 已接入，生产提取器直接使用 PDFBox API，真实样本及异常测试已通过。 |
| 合入 A 的 `05f703e` | 已合入；使用 A 原有游客写入 guard 与接续恢复修复。未在 B 私自重写账号安全实现。 |

`AccountWriteGuard.requireActiveGuestForWrite` 在 B 写事务中保护 ACTIVE、未过期、未绑定的游客，用户写入使用 A 的 ACTIVE USER guard。B 的游客草稿、原件命名空间、持久接续 SPI、签名删除参加者由 B 自己实现，不跨模块直接操作 A 表。

本轮前后端统一采用服务端解析 USER/GUEST PDF，**没有新增前端 PDF.js，也没有为此修改 frontend/package.json 或 package-lock.json**。2026-10-10 曾提出浏览器 PDF.js 6.4.299 加服务端 PDFBox 的方案；该方案已由当前服务端统一方案取代，不是当前运行要求。

## 实际运行前提

- JDK 21、Maven Wrapper、PDFBox 3.0.8；依赖按正常 Maven 构建解析。
- Node.js >=22.12.0；本轮实际使用 Node 24.14.0、npm 11.9.0。
- Spring `mysql` profile、已配置的 MySQL 连接与全部 Flyway 迁移；本轮实库为 MySQL 8.4.11。
- A 的可信 USER/GUEST 会话与共享 CSRF 请求层；B 不接收客户端用户 ID 作为所有者。
- 浏览器通过 localhost 或 HTTPS 使用 Web Locks；登录接续准备、登录、认领在同一标签页内进行。

生产限制为 10 MiB / 20 页 / 30000 字符；加密、损坏、纯扫描或超限文件明确提示手工路径，不提供 OCR。部分页失败保留文字但标记 partial，所有候选必须由用户核对。提取器和测试均位于 B 目录，没有把测试替身作为生产提取器。

## 尚需团队对接

B 单独的登录迁移与 PDF 原件转移已通过真实 UI 演示。A 的完整岗位选择/生成接续仍需要 C 注册 `TargetContinuationParticipant`；D 正式生成尚未实现。整账号删除还需所有相关模块共同验收。展示已完成的 B 流程无需再接入 PDF.js，也不能据 B 流程通过宣称整站生成通过。

接口见 [README.md](README.md)，演示见 [demo.md](demo.md)，实测边界见 [acceptance.md](acceptance.md)。
