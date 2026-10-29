# P4 外部依赖核查与接入条件

核查日期：2026-10-29。依据为本工作区实际 Java 公开接口及实现；没有修改 A/B/C/E 文件、读取私有配置值、发起真实模型请求或把源码可编译写成联调通过。旧架构文档中的“全部为骨架”已不适用于 A/C/E，以下按当前代码逐项区分。

## 1. B 的确认事实：真实实现未就绪

公开入口为 `ProfileApi.getConfirmedSnapshot(String userId)`；当前 `ProfileService` 无条件抛出 `ModuleNotReadyException("profile")`。

现有 DTO 完整形状为：

```text
ProfileSnapshot(profileId, revision, facts)
Fact(factId, module, originalText, confirmed)
```

B 没有提供姓名、学校、专业、单位、角色、起止日期等独立结构化字段，也没有历史 revision 读取入口。D 可以接收经可信身份授权的该快照并复制其全部字段；需要拒绝空快照、重复事实 ID、未确认事实、缺失修订及必要字段。不能从账号用户名、目标岗位或模型常识补出未提供的姓名、学历、技术或成果。

D 的 `InputBasis.copyOf` 已定义严格的全字段复制，并拒绝 `confirmed=false`。其注释要求先完成 B/C 授权；复制数据本身不能替代所有者校验。首次生成时由 D 从 `AccountApi.currentUser()` 取得 userId，不接受浏览器声称的 owner。

接入仍需要 B 提供真实实现，明确本人读取授权、稳定事实 ID、不可变修订语义、事实确认来源，以及正文所需的身份/联系信息如何作为可信事实表达。B 未就绪时，正式生成必须明确失败；D 模块测试可以注入虚构快照，但不形成真实 B 验收结果。

证据：[ProfileApi](../../../../backend/src/main/java/com/jobassistant/modules/profile/api/ProfileApi.java)、[ProfileSnapshot](../../../../backend/src/main/java/com/jobassistant/modules/profile/api/ProfileSnapshot.java)、[ProfileService](../../../../backend/src/main/java/com/jobassistant/modules/profile/service/ProfileService.java)、[InputBasis](../../../../backend/src/main/java/com/jobassistant/modules/resume/api/v1/InputBasis.java)。

## 2. C 的目标快照：公开读取已有真实实现

公开入口为 `JobsApi.getTarget(String targetId)`，返回：

```text
JobTarget(targetId, revision, title, sourceType, coreRequirements, bonusRequirements)
```

`JobsService.getTarget` 读取的是 C 已选择的 `SNAPSHOT` 记录，不是浏览器传入的临时 JD 文本。`snapshot()` 调用 `JobsAccess.own`，以 A 当前用户检查所有者，其他用户和管理员都不自动取得他人的私有目标。选择目标时检查源修订；JD 需先人工确认，过期招聘不能新选择；选中时将来源及内容保存为独立快照。

D 可直接依赖该公开 API，核对所选 targetId 与预期 revision，并复制当前公开字段。快照存在且授权通过不代表 B 已可用，也不代表模型已经做过岗位定向生成。完整招聘原文、行业、地点、原始 sourceId/sourceRevision 和明细 requirement ID 不在当前 `JobTarget` 中，不能经 C 的内部 `domain`/`repository` 越界补取。

D 保存完整 `InputBasis.Target` 后，后续 C 更新或删除不得静默修改历史正文及依据；重新生成是新操作，重新固定新的目标依据。

证据：[JobsApi](../../../../backend/src/main/java/com/jobassistant/modules/jobs/api/JobsApi.java)、[JobTarget](../../../../backend/src/main/java/com/jobassistant/modules/jobs/api/JobTarget.java)、[JobsService](../../../../backend/src/main/java/com/jobassistant/modules/jobs/service/JobsService.java)、[JobsAccess](../../../../backend/src/main/java/com/jobassistant/modules/jobs/service/JobsAccess.java)。

## 3. E 的事实校验：内部能力存在，首次生成公开接口缺失

E 已实现 `FactCheckService.check(ProfileSnapshot, List<ResumeSnapshot.Section>)`：确认事实引用、连续原文引文、英文术语/数字原子检查，加一次模型语义审查。它不把用户修改指令作为已确认事实，不将“负责前端”推断为 Vue/React，也不保证判断现实经历的真假。

但是 `FactCheckService` 位于 `aitools.service`，`AiToolsApi` 仅公开 `getProposal(taskId)`。后者查询的是已有账号范围会话的修改候选；不是首次生成校验请求，不接受任意新正文以返回通过结果。D 不能导入 E 内部服务、反射调用、读取 E 的数据表，或通过手动会话入口绕过公开契约。

现有 `ChangeProposal` 只有 taskId、baseVersionId/baseRevision、旧 `ResumeSnapshot` 形状的 candidate、changes、conflicts。它不携带 D v1 所需的完整正文/依据摘要、validatorVersion、检查时间、有效期和显式校验结果。E 的 `CopilotModels.Check` 虽在公开 API 包，但没有提供首次生成调用入口；类型存在不等于能力已发布。

P4 可完成 D 自有生成/校验端口、编排、超时和拒绝策略，并用专用测试替身验证协议。默认真实校验适配必须明确返回未就绪，不能把没有冲突、段落内有 factId 或模型自己声称通过当作 E 审核成功。

与 E 对齐的最小协议必须覆盖：

- 当前用户、准确的事实/目标快照、完整结构化正文，及三者摘要；响应绑定同一次输入，防止旧结果串入新任务。
- 所有事实陈述，包括 header 姓名/定位/联系信息、模块与条目标题、subtitle、period 和 bullets。只审 bullets 不能证明整份简历没有新增学历、日期或技能。
- 通过/拒绝/不可用的明确状态、可展示问题、validatorVersion、时间与有效性。无效、超时、缺字段和未知状态均拒绝保存。
- 改写或精简后重新校验。校验通过与 D 正式保存分开，最终提交仍检查账号、简历状态和版本/修订基准。

证据：[AiToolsApi](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/AiToolsApi.java)、[AiToolsService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/AiToolsService.java)、[FactCheckService](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/FactCheckService.java)、[ChangeProposal](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/ChangeProposal.java)、[CopilotModels](../../../../backend/src/main/java/com/jobassistant/modules/aitools/api/CopilotModels.java)、[CandidateEnvelope](../../../../backend/src/main/java/com/jobassistant/modules/resume/api/v1/CandidateEnvelope.java)。

## 4. 模型配置：已有 E 私有适配器，不能作为 D 的共享服务

E 的 `DeepSeekClient` 使用 `aitools.deepseek.api-key` 或 `DEEPSEEK_API_KEY`、`aitools.deepseek.model` 或 `DEEPSEEK_MODEL`，默认模型字符串为 `deepseek-flash`。这是当前源码的配置默认值，本核查没有验证供应商当前型号、账号权限或真实模型响应。

该 client 仅位于 E 的 service 包，没有共享生成 API。`configured()` 仅检查 key 非空，不表示密钥有效或网络可用。示例 env 文件明确不会自动加载。`/api/ai-tools/copilot/session` 能报告 E 的配置状态，但不能据此断言 D 已具备首次生成通路。

本轮已新增 D 自有 `DeepSeekGenerationModel`，使用独立 `resume.generation.*` 配置及供应商公开协议，没有引用 E 内部 client。超时、输入/响应体上限、并发及密钥传输限制见 [生成接口与运行约定](generation.md)。这解决 D 调用适配器缺口，但不代表真实密钥、模型质量或 E 校验已经验收。

真实模型验收只应在明确选定服务、模型和已配置凭据的运行环境中执行。本轮仅检查启动 shell 的 `DEEPSEEK_API_KEY` 是否存在，结果为否；没有读取私有配置文件或密钥值，也未发起实际调用。不能据此推断其他服务环境是否已配置凭据。

证据：[DeepSeekClient](../../../../backend/src/main/java/com/jobassistant/modules/aitools/service/DeepSeekClient.java)、[CopilotController](../../../../backend/src/main/java/com/jobassistant/modules/aitools/web/CopilotController.java)、[配置样例](../../ai-tools/copilot.env.example)。

## 5. P4 退出条件如何记录

| 验收项 | D 当前可独立验证 | 真正端到端通过前还需要 |
|---|---|---|
| 同事实面向两岗位产生不同重点 | 虚构两目标、固定输入、提示/结构/排序约束及测试模型适配 | B 真实快照、选定模型真实输出、E 真实公开校验 |
| 不新增 Vue、数字或经历 | 拒绝失败校验、不信任浏览器通过标记、完整输入摘要绑定 | E 完整正文校验协议；模型与事实的真实联合验证 |
| 缺字段/校验异常不落正式版本 | D 数据库、状态机和故障注入测试 | 真实 B/E 异常联调 |
| 最终合格单页 PDF | P3 真实编译能力与 P4 测试输入贯通 | 真实生成及校验内容产生的 PDF |
| 外部更新不改历史 | 保存完整依据和不可变修订的 D 测试 | B/C 真实版本更新/删除联合演练 |

以上区分不能以测试替身“全通过”抹平。依赖缺口未补齐时，交付应写“P4 D 侧实现/模块验收完成，真实生成联调待依赖”，不能把整阶段真实验收勾选为通过。
