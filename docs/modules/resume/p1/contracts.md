# P1 数据与候选契约草案

日期：2026-10-28。状态：D 模块可执行结构校验及虚构样例；**尚未经 B/C/E 提供方确认，未形成新的正式 HTTP 接口**。已有 `ResumeApi`、`ResumeSnapshot`、E 的 `ChangeProposal` 和原有 TypeScript 类型保持不变。

实现入口：`backend/src/main/java/com/jobassistant/modules/resume/api/v1/`；前端对应 `frontend/src/modules/resume/api/contracts-v1.ts`。Java record 对集合做防御性复制，构造时检查结构；TypeScript 的 `readonly` 用于编译期约束，不代替服务端校验。

## 1. 内容、正式修订与候选分离

| 类型 | 责任 | 不代表什么 |
|---|---|---|
| `ResumeDocument` | 结构化正文、模块和条目顺序、事实引用、排版参数、可选照片的内容标识 | 不含可相信的用户身份，不证明已保存或已通过事实校验 |
| `InputBasis` | 完整复制当前 B/C 公开快照的所有字段，保留正文事实和目标要求 | 不是仅指向“最新档案”的 ID；复制本身不执行授权 |
| `SavedResumeRevision` | 绑定 `ownerUserId/resumeId/versionId/revision/document/basis` 的正式内容形状；手工简历允许 `basis=null` | 创建 record 不会写数据库，不产生保存成功 |
| `CandidateEnvelope` | 绑定任务、所有者、目标简历、基准、候选内容、依据、校验结果和到期时间 | 候选可以排版预览，但不会自动成为正式版本或正式导出 |
| `ConfirmRequest` | 浏览器只提交 `taskId` | 不接收 owner、候选正文或 `validated=true` 等审批标记 |
| `SaveReceipt` | 记录同一任务第一次成功保存的版本、修订、内容摘要和时间 | P1 尚无事务/幂等存储；JSON 样例不是实际保存结果 |

`resumeId` 是一份简历的稳定身份，`versionId` 标识一个历史版本，`revision` 标识该版本内容的修订。三者作为不透明字符串传递，不由前端推算先后。模块和条目数组的顺序就是用户选择的显示顺序；改变排序也是正文变更。

**手工未定向简历不依赖 B/C。** `SavedResumeRevision.basis` 必须显式出现，但可以为 null，表示还没有冻结的事实/岗位生成依据；此时全部 bullet 必须为 `MANUAL_UNVERIFIED` 且 `factIds=[]`。有依据时仍完整校验事实引用。这样 P2/P3 可以独立新建、手工编辑和排版，不能因为 B 未就绪而被迫伪造事实快照。AI `CandidateEnvelope` 仍必须包含非空的完整依据和校验绑定；手工保存不构成事实确认，后续 AI 使用前必须补充经过确认的真实依据。

本轮 D 的后续实现默认采用结构化表单、一套模板、显式保存与“保存并更新预览”；手动保存推进当前修订，首次生成/AI 确认产生新版本；恢复旧版本复制内容成新当前版本；复制简历只建立新简历首版；删除为整份简历及其历史/任务/产物，不提供单独删历史版本。这些是 D 的实现基线，涉及 E 的版本通知、A 的删除编排及历史照片保留仍须协商，P1 未执行这些业务操作。

## 2. `resume.v1` 字段与限制

所有普通字符串都按 Unicode 码点计数，不静默截断、trim 或改写。仅由空白构成的字符串无效，包含 NBSP、不换行窄空格等 Unicode 空白；普通文字中间的合法空格保持原样。禁止 ISO 控制字符（允许 LF 换行和 TAB）、全部 Unicode Cf 格式字符（包括双向格式控制和零宽字符）及未配对 surrogate。文本中的 `% & _ # { } \\` 保留原值，交给渲染器逐字符转义，不能解释成 TeX。

| 位置 | 字段及约束 |
|---|---|
| 根对象 | `schemaVersion="resume.v1"`，`language="zh-CN"`，`header`、`sections`、`layout` 必填；`photo` 为对象或 null |
| `header` | `name` 非空，最多 80；`headline` 非空，最多 160；`contacts` 数组必填，0–6 项 |
| contact | `label` 非空，最多 40；`value` 非空，最多 320；`url` 为 null 或受控 URL |
| section | `sectionId`、`title`、`entries`；title 非空且最多 80；sections 1–12 项，sectionId 不重复 |
| entry | `entryId`、`title`、`subtitle`、`period`、`bullets`；每模块 1–30 个条目；entryId 在整份简历内唯一；title 非空且最多 160；subtitle 为 null 或非空文本，最多 160；period 为 null 或非空文本，最多 80 |
| bullet | `text` 非空，最多 1200；`factIds` 必填数组，0–32 项且不重复；`verification` 必须显式为 `CONFIRMED` 或 `MANUAL_UNVERIFIED`；每条目 1–20 个 bullet |
| IDs | sectionId、entryId、factId、资源 ID、用户/任务/版本/修订 ID 都匹配 `[A-Za-z0-9][A-Za-z0-9._:-]{0,127}`；禁止路径和空白 |
| layout | `templateId="classic-cn-a4-v1"`；字号 10.5–11.5 pt，页边距 16–20 mm，行高倍数 1.12–1.22，模块间距 6–10 pt；均为有限数值；默认依次为 10.5/16/1.15/6 |
| photo | `assetId`、`sha256`、`mediaType`、`widthPx`、`heightPx` 全部必填；SHA-256 为 64 位小写十六进制；仅 `image/png`；宽高整数且各为 32–2048 px |

数组不可为 null，不允许 null 元素。只有 `url/subtitle/period/photo` 可以为 null，**这些键仍须显式出现**。v1 的 JSON 输入边界必须使用 D 的 `ContractJson.read`，拒绝缺失字段、未知字段、重复键、尾随 JSON 值、数字枚举和标量自动转换；旧系统 mapper 不变。Java 内部直接构造 record 时显式传入 null 与此一致。其它必填字段缺失或空白即拒绝。数据结构上限用于限制输入规模，**不是一页可容纳的字数保证**；超页输入可以通过结构检查，必须在真实编译后被单页检查拒绝。

URL 只允许小写 `https` 或 `mailto` scheme：必须为 ASCII 可见字符，最多 2048，拒绝空格、控制字符、反斜杠和花括号。HTTPS 必须有合法 host、不得携带 userinfo，显式端口不得超过 65535；mailto 只接受单一邮箱地址，不接收 query/fragment，任何位置的问号均拒绝（包括末尾空 query）。显示文字 `value` 与目标 URL 分别验证和转义，不下载远程资源。照片字段不接收路径或网络 URL；后续服务按经过授权的 assetId 取得实际 PNG，核对内容摘要和尺寸，复制到任务目录内固定文件名。

`CONFIRMED` 必须至少引用一个 factId；`SavedResumeRevision` 和 `CandidateEnvelope` 会检查所有引用在冻结的已确认事实中存在。`MANUAL_UNVERIFIED` 可以没有 factId；即使手工文本引用了旧事实 ID，也不因此自动成为确认事实。结构校验不能判断一句新表述是否与原文语义一致，最终 AI 内容仍需 E 的真实校验。

## 3. B/C 依据快照

`InputBasis.profile` 包含 `profileId/revision/facts`；每个 fact 完整保存 `factId/module/originalText/confirmed`。facts 1–1000 项，factId 唯一，module 最多 80，originalText 最多 12000；只允许 `confirmed=true` 的事实进入该依据。

`InputBasis.target` 包含 `targetId/revision/title/sourceType/coreRequirements/bonusRequirements`。sourceType 为当前 C 的 `JD/CATALOG/RECRUITMENT`；title 最多 160，coreRequirements 1–100 项，bonusRequirements 0–100 项，每项非空、最多 1200。用户身份由 A 获得，B/C 各自授权后 D 才能复制；不能把浏览器提供的 owner 当作依据。

`InputBasis.copyOf(ProfileSnapshot, JobTarget)` 只依赖 B/C 的公开 `api` 包。它保留当前公开字段的全部值并复制集合；没有读取或修改他人表。将来 B 增加结构化日期/角色字段、C 增加来源 URL/稳定需求 ID 时，应提升契约并同步快照策略，不能假设当前快照已包含尚未公开的信息。

当前草案选择在 D 保存完整事实/目标快照，以免 B/C 后续更新或删除使历史失去依据；历史重验可以显式使用新依据生成新版本，不静默改写旧正文。是否允许 E 直接校验历史快照而非强制读取 B 当前修订，仍待 B/E 确认。

稳定渲染资源也须与依据分开记录：`layout.templateId` 标识受控模板版本，`photo.sha256` 绑定不可变照片内容；P1 的编译运行清单冻结字体及编译器实际使用的外部资源，模板文件摘要单独记录在 `verification.json`。后续正式渲染快照还必须保存模板/字体/运行环境标识、照片内容标识和正文修订，不能仅按“当前字体”或可变照片 ID 重建历史。本契约没有增加资源数据库或正式渲染产物保存，实际历史保留策略由 P1 运行设计和后续 P3 接入实现。

## 4. 校验绑定与内容摘要

`contentSha256` 绑定候选 document；`ValidationEvidence` 必须包含 `result/contentSha256/profileSha256/targetSha256/validatorVersion/checkedAt`。结果枚举为 `PASSED/REJECTED/UNAVAILABLE`，不得以 conflicts 空数组推断通过。

摘要格式名为 **`resume-json-v1`**，由 `ContractDigests` 实现：对象键按字典序排序、数组保留顺序、UTF-8、紧凑 JSON、不转义普通中文；有限数值用去掉尾零和指数形式的普通十进制，负零归为 `0`。字符串保留原码点，不做 Unicode 归一化。该格式是本项目草案，不宣称实现 RFC 8785。其它语言需用一致规则，不直接依赖 serializer 的对象字段顺序。

READY/CONFIRMED 候选要求：校验显式 PASSED、conflicts 为空、三个摘要分别对应本候选和本次依据、所有 bullet 已确认且有合法引用。`expiresAt` 必须晚于 `checkedAt`。record 构造只检查静态区间和绑定，不自行读取当前时间，不代表候选当前尚未过期。

所有这些字段都可以被浏览器伪造。正式确认时必须从 E 的可信 API 或 D 受保护任务记录取得，而非反序列化浏览器传入的 CandidateEnvelope。P1 的构造校验与 hash 校验不能替代这条信任边界，也不能证明 E 确实运行过模型校验。

## 5. 确认、放弃及保存回执协议

后续确认的顺序约定如下，P2/P5 用真实数据库实现并发和原子性：

1. 从 A 取得可信用户，验证简历、任务、版本与资源间归属；越权与不存在统一对外返回 404。
2. 查询该用户/任务已经成功保存的幂等回执；若存在，返回原结果。**已完成任务的重试优先于候选过期或基准变化检查**。
3. 对尚未完成的任务，取得可信候选，校验 owner、resumeId、状态、有效期、明确校验结果及所有绑定。BLOCKED/ABANDONED/EXPIRED 不可确认。
4. 在短事务中按 A 的账号行 → D 的资源行顺序加锁/检查，调用 `AccountWriteGuard`，比较当前 `(versionId, revision)` 与候选基准。
5. 原子写入一个新正式版本、推进当前版本、保存幂等回执和待通知 E 的事件；提交后才报告成功。外部 AI、校验、编译和通知不包进长事务。
6. 保存后通知 E 任务已确认；通知失败按固定 taskId 重试或查询 D 回执，不能再创建正式版本。先放弃后确认、确认与删除竞争要由持久状态转换决定，迟到任务不得恢复已删简历。

`SaveReceipt` 含 `taskId/resumeId/versionId/revision/contentSha256/savedAt`，同一次成功操作的重试始终返回相同内容，不能重新生成 savedAt。幂等键至少在所有者命名空间内唯一，并将任务绑定到固定目标简历。删除后是否仅保留最小回执墓碑及保留期限须与 A/E 冻结，不保留完整正文作为幂等日志。

## 6. 权限、空值和失败映射草案

| 场景 | 建议 HTTP / code | 保存行为 |
|---|---|---|
| 缺必填、错误类型/ID/URL、超出结构上限 | 400 `INVALID_CONTENT` | 不保存；不截断用户输入 |
| 缺可信登录身份 | 401 `UNAUTHENTICATED` | 不调用生成和保存 |
| 简历/版本/任务不存在或不属于当前用户 | 404 `RESOURCE_NOT_FOUND` | 不暴露他人资源是否存在 |
| 基准版本或修订已推进 | 409 `REVISION_CONFLICT` | 保留当前内容，提示重新基于当前修订生成 |
| 候选已放弃、不可确认或已过期 | 409 `CANDIDATE_STATE_CONFLICT` / `CANDIDATE_EXPIRED` | 不新增版本；已成功确认的幂等重试除外 |
| 校验摘要与内容/事实/目标不一致 | 409 `VALIDATION_BINDING_MISMATCH` | 不信任旧校验，不保存 |
| 真实校验发现事实冲突 | 422 `FACT_VALIDATION_REJECTED` | 返回可处理冲突，保留原版本 |
| B/C/E 正式接口尚未就绪 | 503 `DEPENDENCY_NOT_READY` | 不使用自动通过替身 |
| 校验不可用/无效响应 | 503 `VALIDATION_UNAVAILABLE` | 不保存未经校验的 AI 内容 |
| 校验超时 | 504 `VALIDATION_TIMEOUT` | 可以重试，不将超时视为无冲突 |

此表和 `ResumeContractError` 是待接入映射，没有修改现有 A 的异常处理、安全配置或错误码。错误正文仅给用户可理解的信息，不返回 SQL、编译日志、私有目录、模型完整响应或其他用户正文。

## 7. 虚构样例与兼容方式

样例中的姓名、学校、岗位、事实、ID 和保存回执均为虚构；PASSED 由契约测试构造，不是真实 E 校验。固定日期只用于可复现测试，不能将这些任务在现在作为有效候选提交。

| 文件 | 用途 |
|---|---|
| [b-confirmed-profile.json](examples/b-confirmed-profile.json) | B 当前确认快照的完整字段样例 |
| [c-job-target.json](examples/c-job-target.json) | C 当前目标快照的完整字段样例 |
| [d-saved-revision.json](examples/d-saved-revision.json) | 正式修订形状及冻结依据；不表示真实写入 |
| [d-manual-saved-revision.json](examples/d-manual-saved-revision.json) | 手工未定向简历，显式 `basis=null`、无事实引用；不依赖 B/C |
| [e-candidate-ready.json](examples/e-candidate-ready.json) | 有效结构及完整校验绑定 |
| [e-candidate-blocked.json](examples/e-candidate-blocked.json) | 有内容但事实校验拒绝，不可保存 |
| [e-validation-timeout.json](examples/e-validation-timeout.json) | 超时错误，data 为 null |
| [d-confirm-request.json](examples/d-confirm-request.json) | 最小确认请求 |
| [d-save-receipt.json](examples/d-save-receipt.json) | 幂等保存回执形状 |
| [renderer-digests.json](examples/renderer-digests.json) | Python 渲染器对结构化排版样例计算的摘要；Java 测试独立解码、计算并核对 |

已有 E 仍消费 `ResumeSnapshot.sections[].content`。P1 没有把这些字符串偷偷替换为 JSON，也没有把新模型接到旧服务。后续协商后可提供有明确版本的新 API；若暂时适配旧快照，需显式展平条目文本并保留原三元标识、factIds 和依据修订，旧形状无法往返恢复条目/排版/照片时必须说明。不能把有损适配后的旧候选直接当成新的完整正文。

待确认：B 的完整结构/历史快照，C 的来源证据与删除语义，E 的公开事实校验、可信候选包及确认/放弃回执 API，照片的不可变内容引用和历史保留，A 的删除墓碑及运行资源目录。P1 没有发送消息给其他成员，也未把本草案记录为对方已同意。

## 8. 模块验证

`ResumeV1ContractTest` 覆盖不可变集合、重复 ID、缺失/未知字段、标量类型、事实引用、无依据手工简历、手工未确认内容、候选校验结果及绑定、受控链接/照片、特殊字符、Unicode 格式字符、数字规范化、旧接口兼容，以及 Java/Python 渲染样例的摘要一致性。原始记录为 `.cache/resume-p1/contracts-test.log`，最终测试数量以 P1 验收记录为准。这些测试证明 D 对结构和绑定的处理符合本草案，不证明真实 E 已完成事实校验，也不证明保存事务、所有者权限或幂等业务已经实现。

从仓库根目录复跑：

```bash
source .tools/resume-p0/env.sh
cd backend
bash mvnw -B -Dtest=ResumeV1ContractTest test
```
