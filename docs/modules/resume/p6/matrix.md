# P6 验收矩阵

日期：2026-10-29。原标准保留，按[阶段指南](../开发阶段说明指南.md)限定为中文为主的 A4 单页。状态区分“真实通过”“D 模块通过、待真实提供方”“部分通过”和“暂缓”，不把数据库真实等同于模型或 E 真实。

本轮执行汇总见 [verification.json](verification.json)。HTTP 共有 713 项成功检查，浏览器 16 项；这些是不同层级的断言和流程数量，不是 729 个独立业务需求。所有身份、JD、简历及图片均为虚构验收资料。

## 1. D-01—D-12 逐项对应

| 编号 | 前提、操作及预期 | 本轮结果与证据 | 判定 / 剩余项 |
|---|---|---|---|
| D-01 | 匿名、本人、另一学生、真实管理员分别读取/写入私人简历与 PDF；替换资源 ID 必须拒绝 | [P2 HTTP](http/p2-run.json)、[P3 导出](http/p3-exports.json)、[P6 准备](http/p6-prepare.json)及[重启](http/p6-restarted.json)：真实 A 登录/CSRF、资源 owner、管理员隔离均通过；C 私人 JD/快照同样拒绝跨账号 | **本轮权限范围真实通过**；未来新 provider 仍须回归自己的私有入口 |
| D-02 | 相同已确认经历针对两个真实岗位调整重点，不能新增无依据事实 | 创建两个 C 私有 JD 并确认/选择目标，岗位快照可重复读取；D 生成能力按 B/E/模型缺失拒绝请求。[P6 准备](http/p6-prepare.json)；后端 GenerationPipelineTest/ResumeGenerationPersistenceTest 验证虚构输入和可控提供方 | **D 编排通过，真实生成待依赖**；缺 B 已确认事实、E 完整校验和模型 |
| D-03 | 独立中英文版本共享事实且互不覆盖 | 本轮不实现独立英文简历；英文技术名、链接及特殊符号由 PDF 样例检查 | **按约定暂缓**，不能用英文字符显示替代双语一致性 |
| D-04 | 新建、编辑、保存、复制、改名和删除；复制后独立，D 不回写 B | [P2 HTTP](http/p2-run.json)、[浏览器](browser-verification.json)通过；无跨模块表写入、B 仅公开读取接口 | **当前手工工作流真实通过**；真实 B 内容变化回归随 B 接通补齐 |
| D-05 | 候选/对话不自动保存；预览后确认只建一版、放弃不保存 | ResumeAiCollaborationPersistenceTest、ResumePersistenceTest 及前端 ai-controller/candidate 测试通过；[P5 HTTP 重跑](http/p5-unavailable.json)与浏览器验证真实不可用提示 | **D 协议和状态机通过，真实 E 对话/候选待接入** |
| D-06 | 查看历史不改变当前版；恢复旧内容为新当前版，保留原历史 | [P2 HTTP](http/p2-run.json)、[P3 HTTP](http/p3-exports.json)、[历史预览截图](artifacts/03-history-preview-detail.png)；复制、恢复与后端重启后读取通过 | **真实通过** |
| D-07 | 手工保存与候选确认竞争；重复确认只产生一个版本；错误类型的任务不得被候选接口修改 | 真实 MySQL 并发/幂等测试通过；新增 candidateAbandonCannotCorruptAnUnrelatedScoreTask；浏览器真实响应丢失后恢复同 operation 且保留后续输入 | **D 并发通过，真实 E 候选并发待接入**；内存/测试 provider 不是生产 E |
| D-08 | 生成和 AI 修改必须经过完整事实校验；拒绝/超时不写未验证内容 | GenerationPipelineTest、DeepSeekGenerationModelTest 与 AI persistence 测试覆盖失败、错误摘要/基准及迟到结果；真实缺 provider 时 503，正文不变 | **D 校验边界通过，真实 E 语义校验待接入** |
| D-09 | 评分绑定正文、版本/修订、事实和岗位摘要；保存后旧分过期 | 前后端绑定与迟到结果测试通过；[浏览器不可用截图](artifacts/08-ai-unavailable.png)不展示伪评分 | **D 绑定通过，真实 E 评分待接入** |
| D-10 | 已保存或明确选中的历史修订生成真实 PDF；中文/英文、长内容和可选照片不裁切 | [PDF 检查](pdf-verification.json)、[容量边界](layout-verification.json)、[浏览器下载](browser-verification.json)通过；照片样例采用合成 PNG + 真实 XeLaTeX | **当前单页排版通过**；真实 E 照片未接通，多页与独立英文版暂缓，原始宽范围不全勾选 |
| D-11 | 失败重试、重启和资料更新不损坏旧内容/历史依据 | [重启](http/p6-restarted.json)、[数据库停机](http/p6-storage-down.json)、[恢复](http/p6-recovered.json)、浏览器响应丢失、真实超页/缺字编译、C JD 更新后原快照不变；新增通知扫描公平性测试 | **当前路径真实通过**；B 真实修订/删除、E 超时与全账号清理仍需联合验收 |
| D-12 | CRUD、候选预览/放弃/确认、恢复、竞争、重复提交和导出均留记录 | 本矩阵、[主记录](../P6-真实联调与交付验收记录.md)、HTTP JSON、浏览器截图、单页 PDF 与模块测试汇总齐备 | **当前证据已交付**；完整候选/评分/照片成功链路仍是模块证据，整体未完成 |

## 2. P6 故障与生命周期补充

| 场景 | 实际操作与结果 | 证据边界 |
|---|---|---|
| 后端真实重启 | Java PID 从 60397 变为 80161；重新鉴权后正文、修订、幂等回执及已有 PDF 字节不变，管理员继续被拒绝 | [P6 重启](http/p6-restarted.json)、[P2 重启重跑](http/p2-restart.json) |
| MySQL 真实停止/恢复 | 停止同 UUID 的独立 MySQL，保存/读取返回 ACCOUNT_STORAGE_UNAVAILABLE；恢复后仍使用 PID 80161，旧内容不变，原 operation 重试仅保存一次，新 PDF 可生成 | [停机](http/p6-storage-down.json)、[恢复](http/p6-recovered.json)；首次连接池未恢复的 503 [单独留存](http/p6-recovery-initial-transient.json)，不算通过项 |
| 保存响应丢失 | 浏览器让真实请求提交，再中断该响应；继续输入后点击保存先核实旧提交，再显式保存后续修改 | [浏览器报告](browser-verification.json)；人工网络故障注入，不伪造业务响应 |
| 20 条冻结账号通知阻塞 | 在真实 MySQL 中排列待通知事件，冻结前一批所有者；后续有效账号仍获投递，服务对象重建后稳定 eventId 可重放 | ResumeAiCollaborationPersistenceTest，E 接收端是测试 provider；不同于真实 Java 重启或真实 E |
| 超页与接近容量 | 冻结样例一页且文字位于页边界内；多一条描述失败；旧 PDF SHA-256 不变。浏览器手工缩短后重新导出成功 | [布局报告](layout-verification.json)、[超页截图](artifacts/04-overflow-preserved.png) |
| 账号级清理 | A 的真实删除预检显示 profile/jobs/aitools 未就绪，resume/account 就绪；不能执行完整注销 | [P6 准备](http/p6-prepare.json)；D 测试简历/字节清除后，2 条 C JD 与 2 条快照保留于禁用虚构账号下 |
| 敏感数据与环境 | 公开文件仅虚构资料；凭据/cookies/private state 留忽略目录；验收服务关闭，D 数据清理及摘要清单归档 | [结构化结果](verification.json)；没有声称整个数据库或全部账号已删除 |

## 3. 退出条件

已完成 D 自有缺陷修复、当前可执行的真实 A/C/D 联调、模块回归、复现文档及证据归档。**P6 完整真实联调未通过**：B、E、模型、全模块注销和目标部署/负责人协议核对仍是必须补齐的条件。按[依赖清单](dependencies.md)接通后逐项追加真实成功与异常证据，不用测试替身替换原标准。
