# A 账号与权限模块接口

负责人：A。主线：注册登录、用户管理与身份权限。

## 当前可运行接口

`GET /api/account/status` 返回统一响应与 `SCAFFOLD` 状态，仅验证接入，不代表业务完成。所有业务方法尚待实现；未完成的公开 Java API 抛出 ModuleNotReadyException。

## 对外契约

前端从 `@/modules/account` 引用公开类型。后端从 `com.jobassistant.modules.account.api` 引用 `AccountApi` 与 `CurrentUser`。禁止其他模块引用 service、web 或未来的 repository。

数据字段已形成初始骨架，业务开发前与调用方确认必填、空值、权限和错误码。当前契约不能当成完整业务需求。

## 开发入口

- `AccountService.java`：身份查询与登录业务。
- `GuestTransferService.java`：调用 B 的迁移接口，协调登录后资料接续。
- `UserAdminService.java`：账号禁用及跨模块删除编排。

页面、测试、迁移和接口文件的完整归属清单见本成员分工文件。业务接口及验收样例在此文档持续补充；未接入的功能不要返回伪造成功。
