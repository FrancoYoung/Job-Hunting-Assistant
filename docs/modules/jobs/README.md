# C 岗位与匹配模块接口

负责人：C。主线：岗位画像、JD 分析、匹配与真实职位。

## 当前可运行接口

`GET /api/jobs/status` 返回统一响应与 `SCAFFOLD` 状态，仅验证接入，不代表业务完成。所有业务方法尚待实现；未完成的公开 Java API 抛出 ModuleNotReadyException。

## 对外契约

前端从 `@/modules/jobs` 引用公开类型。后端从 `com.jobassistant.modules.jobs.api` 引用 `JobsApi` 与 `JobTarget`。禁止其他模块引用 service、web 或未来的 repository。

数据字段已形成初始骨架，业务开发前与调用方确认必填、空值、权限和错误码。当前契约不能当成完整业务需求。

## 开发入口

- `JobsService.java`：目标岗位快照。
- `JdParserService.java`：JD 结构化提取。
- `MatchingService.java`：基于证据和版本化规则计算匹配度。
- `RecruitmentService.java`：职位采集、标准化、去重与手工维护。

页面、测试、迁移和接口文件的完整归属清单见本成员分工文件。业务接口及验收样例在此文档持续补充；未接入的功能不要返回伪造成功。
