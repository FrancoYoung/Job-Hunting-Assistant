# D 简历工作台模块接口

负责人：D。主线：定向生成、编辑、预览确认、版本与导出。

## 当前可运行接口

`GET /api/resume/status` 返回统一响应与 `SCAFFOLD` 状态，仅验证接入，不代表业务完成。所有业务方法尚待实现；未完成的公开 Java API 抛出 ModuleNotReadyException。

## 对外契约

2026-10-27 按用户授权调整工作台的 E 组件接入：`ResumeCopilotPanel` 内已组合评分与对话，不再额外渲染独立评分占位。单项评分建议可开启独立优化会话并返回候选，使用说明见 [E 评分接口](../ai-tools/scoring.md)。未传正式简历版本时显示本地手动联调入口；此接入不代表 D 的正式读取、编辑、保存和版本管理已完成。

前端从 `@/modules/resume` 引用公开类型。后端从 `com.jobassistant.modules.resume.api` 引用 `ResumeApi` 与 `ResumeSnapshot`。禁止其他模块引用 service、web 或未来的 repository。

数据字段已形成初始骨架，业务开发前与调用方确认必填、空值、权限和错误码。当前契约不能当成完整业务需求。

## 开发入口

- `ResumeService.java`：正式简历内容的读取与保存。
- `ResumeGenerationService.java`：基于 B 与 C 数据生成中英文简历，并调用 E 校验。
- `ResumeVersionService.java`：幂等确认、修订冲突检查与版本恢复。
- `PdfExportService.java`：所选已保存版本的 PDF 渲染与导出。

页面、测试、迁移和接口文件的完整归属清单见本成员分工文件。业务接口及验收样例在此文档持续补充；未接入的功能不要返回伪造成功。
