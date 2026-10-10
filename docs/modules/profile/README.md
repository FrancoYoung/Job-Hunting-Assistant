# B 个人经历库模块接口

负责人：B。主线：PDF 导入、真实经历与求职偏好。

## 当前可运行接口

`GET /api/profile/status` 返回统一响应与 `SCAFFOLD` 状态，仅验证接入，不代表业务完成。所有业务方法尚待实现；未完成的公开 Java API 抛出 ModuleNotReadyException。

## 对外契约

前端从 `@/modules/profile` 引用公开类型。后端从 `com.jobassistant.modules.profile.api` 引用 `ProfileApi` 与 `ProfileSnapshot`。禁止其他模块引用 service、web 或未来的 repository。

数据字段已形成初始骨架，业务开发前与调用方确认必填、空值、权限和错误码。当前契约不能当成完整业务需求。

## 开发入口

- `ProfileService.java`：已确认事实及档案快照。
- `PdfImportService.java`：文字型 PDF 解析与用户核对。
- `GuestMigrationService.java`：幂等迁移与已有资料冲突处理。
- `PreferenceService.java`：求职偏好维护。

页面、测试、迁移和接口文件的完整归属清单见本成员分工文件。业务接口及验收样例在此文档持续补充；未接入的功能不要返回伪造成功。
