# E AI 优化与工具模块接口

负责人：E。主线：对话修改、事实校验、评分与证件照。

## 当前可运行接口

`GET /api/ai-tools/status` 返回统一响应与 `SCAFFOLD` 状态，仅验证接入，不代表业务完成。所有业务方法尚待实现；未完成的公开 Java API 抛出 ModuleNotReadyException。

## 对外契约

前端从 `@/modules/ai-tools` 引用公开类型。后端从 `com.jobassistant.modules.aitools.api` 引用 `AiToolsApi` 与 `ChangeProposal`。禁止其他模块引用 service、web 或未来的 repository。

数据字段已形成初始骨架，业务开发前与调用方确认必填、空值、权限和错误码。当前契约不能当成完整业务需求。

## 开发入口

- `AiToolsService.java`：修改候选的公开查询接口。
- `ChatService.java`：本轮会话与结束后的修改需求提取。
- `FactCheckService.java`：生成文本与确认事实的一致性校验。
- `ScoringService.java`：绑定简历修订与岗位目标的评分。
- `PhotoService.java`：照片处理任务、原件与生成结果管理。

页面、测试、迁移和接口文件的完整归属清单见本成员分工文件。业务接口及验收样例在此文档持续补充；未接入的功能不要返回伪造成功。
