# P4 首次岗位定向生成接口与运行约定

日期：2026-10-29。D 侧实现；真实 B/E 联调仍待依赖。公开 HTTP 不接受事实、正文或校验通过标记。完整依据由服务端读取并冻结，模型输出通过独立校验后才可保存。

## HTTP 与页面

沿用 A 的登录会话、CSRF 和 `{code,message,data}` 响应封装。以下业务接口在 `mysql` 模式可用。

| 方法/地址 | 输入 | 输出与约束 |
|---|---|---|
| `GET /api/resume/v1/generation-capabilities` | 无 | `sourceReady/modelReady/validatorReady/ready/blockers`；source 仅探查当前 B 确认事实，C 目标在提交时授权 |
| `POST /api/resume/v1/resumes/{id}/generations` | `{"operationId":"…","targetId":"…"}` | 当前所有者的空草稿才可生成；成功受理返回任务，依赖不可用返回 503 |
| `GET /api/resume/v1/resumes/{id}/generations/{taskId}` | 无 | 重新检查归属，返回最新状态；跨用户、错配简历、删除后均 404 |

任务返回 `taskId,resumeId,targetId,status,contentStatus,pdfStatus,errorCode,versionId,revision,exportId,createdAt,updatedAt`。

| status | 正文 | PDF | 含义 |
|---|---|---|---|
| QUEUED / GENERATING / VALIDATING | NOT_SAVED | NOT_REQUESTED | 排队、生成、独立事实校验；尚无正式 AI 内容 |
| FAILED | NOT_SAVED | NOT_REQUESTED | 生成/校验/保存失败；可显式新建尝试 |
| PDF_PENDING | SAVED | QUEUED / RUNNING | 正文已原子保存，正在编译 |
| SAVED_PDF_FAILED | SAVED | FAILED / CANCELLED | 正文保留；载入后重试 PDF 或手动精简 |
| SUCCEEDED | SAVED | SUCCEEDED | 本次修订的单页 PDF 已通过 P3 编译检查 |

只有最后一行表示本次任务全部成功。PDF 的终态由任务查询同步；未查询时数据库生成行可能仍为 PDF_PENDING，PDF 行已保存实际终态。新的手动修订不会改变该任务固定的版本/修订；任务成功不表示它仍是当前版本。

前端入口在空草稿编辑页，用户输入 C 已创建的目标 ID。未保存手动输入时禁用首次生成。生成与输入相互独立，用户显式“载入已保存内容”才重新读取正文，未保存离开确认继续有效。URL 的 `generation` 参数保留任务定位供刷新恢复，不保存事实或模型正文。已保存简历的 AI 修改留给 P5 候选确认。

相同用户、同 operationId、同请求返回原任务；同 operationId 换目标或简历返回 `IDEMPOTENCY_CONFLICT`。同草稿已有活动任务时新 operationId 返回 `GENERATION_IN_PROGRESS`。网络结果未知时前端沿用原 operationId；明确失败后的新尝试使用新 operationId。没有自动重复收费的模型重试。

## 可信输入和校验

1. A 提供当前账号，D 检查简历归属与空草稿。B `ProfileApi.getConfirmedSnapshot(owner)` 和 C `JobsApi.getTarget(targetId)` 在请求线程授权读取。
2. `InputBasis` 复制公开 DTO 的所有字段，不保留对“最新记录”的动态引用。拒绝缺失字段、空事实、未确认事实、重复事实 ID、无要求目标和超过 96 KiB 的依据。
3. D 提示模型按目标筛选/排序事实、使用中文并控制单页容量。目标要求只能决定相关性，不能证明个人技能、成果或日期。缺少姓名等必要事实不得从账号名猜测。
4. 模型只可返回严格 `resume.v1` JSON；禁止未知字段、重复键、类型强转、尾随对象、无依据引用、手工未验证段落和照片。每条描述的英文技术词/数字须出现于它引用的事实；标题、日期、联系信息的英文/数字也须来自确认事实。该保守检查不代替语义事实校验。
5. 姓名以外的定位和模块标题须含汉字；每条描述的汉字数量必须非零且不少于英文词数量。技术名按词计以减少词长误伤。这是语言适配启发式，不是中文质量或事实正确性的证明。
6. 可信 `GenerationFactValidator` 对完整可见正文和准确的冻结依据独立检查，返回 `CandidateEnvelope.ValidationEvidence`。正文、profile、target 的三个 SHA-256 均须匹配，结果必须 PASSED，检查时间不得过期（5 分钟）或明显超前。没有实现、未就绪、异常、超时、拒绝或摘要不一致一律不能保存。
7. 短事务再次取得账号写保护、文档行锁和任务行锁，确认草稿仍为空，原子创建 `AI_GENERATED` 版本、不可变修订、当前指针、依据和校验证据。然后以固定 owner/version/revision 进入 P3 私有导出。

`GenerationFactValidator` 是 D 提议的进程内集成端口，当前没有生产 PASSED bean。需 E 通过公开边界实现或由双方确认公开适配协议，覆盖 header、contacts、section/entry title、subtitle、period、bullets。D 的可信调用方已完成归属检查；不能由浏览器提供实现或通过标记。现 E 的内部旧格式 `FactCheckService` 不满足此入口，D 没有跨包引用它。

重新生成必经完整结构检查和 E 校验；没有自动在校验后改写内容、裁切文本或缩放到不可读字号。超页时沿用 P3 的 OVERFLOW，保留已保存内容供用户精简。没有将多页 PDF 计作成功。

## 调用配置与资源上限

D 使用独立 `DeepSeekGenerationModel`，不改共享依赖或借用 E 私有 client。实现依据供应商的 [Chat Completion API](https://api-docs.deepseek.com/api/create-chat-completion/) 和 [JSON Output](https://api-docs.deepseek.com/guides/json_mode/) 文档：使用 JSON 输出格式，提示包含 JSON 结构示例；结构和事实仍由服务端检查。

| 配置 | 默认/作用 |
|---|---|
| `resume.generation.api-key` | 回退 `DEEPSEEK_API_KEY`，默认空；仅服务端配置 |
| `resume.generation.model` | 回退 `DEEPSEEK_MODEL`，默认 `deepseek-flash`；配置非空不表示供应商授权或质量已验证 |
| `resume.generation.base-url` | `https://api.deepseek.com`；只接受官方 HTTPS，不跟随重定向 |
| `resume.generation.timeout-seconds` | 模型请求整体 60 秒；限制 1–60 秒 |
| `resume.generation.total-timeout-seconds` | 生成任务含等待/模型/校验/保存及发起导出的 90 秒；限制 1–120 秒；PDF 编译有独立 P3 时限 |

只有显式虚构密钥 `resume-test-key` 可以连接 `http://127.0.0.1:<port>` 测试供应商；真实密钥不能通过此分支发送。不要把密钥放入前端、源码、命令行参数或验收报告。配置示例文件不会自动加载。运行环境应通过安全的环境变量或服务配置注入。

单次最多请求 6000 输出 tokens；供应商响应流达到 512 KiB 即取消，正文上限 128 KiB；浏览器请求体上限 512 KiB。两个运行任务、四个等待任务；同库 MySQL 排他连接锁防止多实例重复派发。任务从提交入队起计时，忽略中断的外部实现仍占运行名额至退出，禁止迟到落库。恢复或授权查询可将孤立任务标为 WORKER_INTERRUPTED，不自动重调收费模型。

该实现是有界进程内队列与 MySQL 状态存储，不承诺跨进程自动续跑或长期公平排队。实例宕机后用户显式重试。当前只有并发、输入/输出和时间限额；每账号付费预算及全站配额需与 A/E 运维策略另行对齐，未声明具备每日计费限额。

错误码包括 `GENERATION_DEPENDENCY_NOT_READY`、`GENERATION_REQUIRES_EMPTY_RESUME`、`GENERATION_IN_PROGRESS`、`AI_TIMEOUT`、`GENERATION_TIMEOUT`、`AI_INVALID_RESPONSE`、`AI_INVALID_CONTENT`、`FACT_VALIDATION_FAILED`、`VALIDATOR_UNAVAILABLE`、`BUSY`；错误不包含密钥、供应商响应体或个人输入。

## 持久化与删除

新迁移 `V202610290900004__resume_generation.sql` 增加第七张 D 表 `resume_generation`，记录固定输入、证据、各阶段状态、正式修订和导出任务 ID。原有已应用迁移不改。

用户删除简历清除生成输入/证据，提交后取消后台任务；迟到生成不能复活内容。账号 PREPARE 冻结文档并取消任务，CLEANUP 等待真实 worker 退出再清理 D 数据；忽略中断的外部实现不会被假报为已清理。每次发布仍取得 A 写保护。旧保存内容的依据独立于 B/C 最新记录，更新或删除外部记录不改变 D 已保存 JSON。

真实依赖状态与交接要求见 [dependencies.md](dependencies.md)，验收区分见 [P4 验收记录](../P4-岗位定向生成验收记录.md)。
