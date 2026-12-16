# D 简历工作台模块接口

负责人：D。主线：定向生成、编辑、预览确认、版本与导出。

## 当前可运行接口

2026-11-02 已实现从已确认经历创建简历、编辑当前修订、复制/删除、模板切换、AI 候选逐项确认、历史恢复和文字 PDF 导出。完整协议、配置与限制见 [工作台说明](workbench-20261102.md)。`GET /api/resume/status` 暂保留旧骨架诊断契约供原有集成使用，实际能力查询 `/api/resume/capabilities`。

2026-11-04 新增五款证件照模板，支持一寸/二寸/自定义尺寸、等比例裁剪、随版本保存和带照片 PDF 导出。共十一款模板；旧版本兼容，无新增依赖或迁移。规格、协议与验收见 [证件照模板说明](photo-templates-20261104.md)。

## 定向选材与导出（2026-12-16）

- 新建页复用岗位模块的本地证据。优先保留首条教育经历，随后按新增的核心、加分要求权重选材，同等条件优先项目和实践。没有直接依据时由学生手选。改选、排序和恢复建议都在提交前完成，不会改写经历库。
- `GET /api/resume/facts` 保留已确认档案字段。新增的 `bodyOffsets` 按经历编号标记导入正文起点，采用 UTF-16 偏移。仅移除与标题和日期字段一致的重复行，保留原文及证据引用。首次创建和编辑器补入遵循同一规则。
- `POST /api/resume` 可传 `expectedProfileRevision` 和 `expectedTargetRevision`。来源变化时返回 HTTP 409 和 `RESUME_SOURCE_CHANGED`，允许重读后再次提交。已成功请求的回执优先返回。网络异常仍按原请求号与原内容重试。
- `GET /api/resume/{id}/versions/{versionId}/pdf` 可传 `expectedRevision` 和 `currentOnly`。生成前后校验修订，过期返回 HTTP 409 和 `RESUME_PDF_STALE`。成功时响应头 `X-Resume-Revision`、`X-Resume-Current`、`X-Resume-Pages`、`X-Resume-Last-Page-Lines` 分别指明内容修订、是否当前版本、页数和末页非空行数。行数按栏累计，含标题，不含页脚。多页稿的末页至多五行时会提示复查排版。

## 对外契约

2026-11-02 新增只读 `ResumeApi.getProposalAdoption(resumeId, taskId)`：在当前可信账号归属校验后，查询 D 随正式版本一同持久化的幂等采纳回执。返回 `ADOPTED`（正式版本 ID、序号、标签、保存时间、是否当前版本）或 `NOT_ADOPTED`；资源不存在或不属于本人均返回 404。恢复旧版本不删除回执，复制简历不会继承原任务的采纳记录。E 通过此接口恢复采纳状态，无需跨模块写表或额外数据库迁移。

`ResumeCopilotPanel` 通过 E 的公开入口嵌入；工作台传入正式简历及版本，接收候选事件后由 D 重新读取服务端任务、校验用户选中项并保存。E 独立页面也可选已保存简历，在结束后跳转工作台审核。评分建议继续使用 [E 评分接口](../ai-tools/scoring.md)。

前端从 `@/modules/resume` 引用公开类型。后端从 `com.jobassistant.modules.resume.api` 引用 `ResumeApi` 与 `ResumeSnapshot`。禁止其他模块引用 service、web 或未来的 repository。

`ResumeSnapshot.Section` 兼容原四字段构造，新增 `kind/organization/startDate/endDate`。旧记录默认 CUSTOM 和空元数据；事实引用和正文保留。模板及联系资料保存在 D 的版本中，AI 不得覆盖这些字段。

## 开发入口

- `ResumeService.java`：正式简历内容的读取与保存。
- `ResumeGenerationService.java`：基于 B 与 C 数据生成中英文简历，并调用 E 校验。
- `ResumeVersionService.java`：幂等确认、修订冲突检查与版本恢复。
- `PdfExportService.java`：所选已保存版本的 PDF 渲染与导出。

页面、测试、迁移和接口文件的完整归属清单见本成员分工文件。业务接口及验收样例在此文档持续补充；未接入的功能不要返回伪造成功。
