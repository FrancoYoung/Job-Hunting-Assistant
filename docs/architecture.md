# 项目框架与五人协作边界

## 技术和运行方式

采用 Vue 3 与 TypeScript 前端、Spring Boot 4.0.8 模块化单体后端、Java 21 编译目标、MySQL 8.4 和 Flyway。当前不拆微服务，不要求每位成员单独启动一个后端。一个后端扫描五个独立业务包，前端只在公共路由中组合模块公开入口。

版本及工具要求参考 [Spring Boot 官方要求](https://docs.spring.io/spring-boot/system-requirements.html) 和 [Vite 官方指南](https://vite.dev/guide/)，实际依赖以已提交的构建文件和锁文件为准。Maven Wrapper 来自 Spring Initializr 官方生成项目。

`local` 模式不连接数据库，用于页面和状态接口联调；`mysql` 模式读取环境变量并启用数据库与 Flyway。不要把 local 模式视为完成了数据库功能。A 分支已实现认证、游客、管理及接续/删除编排；其他业务的实际接入以对应模块及 [A 交接说明](modules/account/orchestration-handoff.md) 为准，不能由框架状态推断业务已完成。

## 目录和成员

| 层次 | A | B | C | D | E |
|---|---|---|---|---|---|
| 前端模块 | account | profile | jobs | resume | ai-tools |
| Java 业务包 | account | profile | jobs | resume | aitools |
| 数据表前缀 | account_ | profile_ | jobs_ | resume_ | aitools_ |
| 迁移子目录 | account | profile | jobs | resume | aitools |

前端模块位于 `frontend/src/modules/`。Java 包位于 `backend/src/main/java/com/jobassistant/modules/`，测试位于对应 `backend/src/test/java/com/jobassistant/modules/`。模块说明位于 `docs/modules/`。目录实际名称替代早期草案中的 `backend/modules/`、`ai_tools` 与根 `tests/`。

前端模块内 `pages/` 负责业务页面，`routes.ts` 定义内部路由，`api/client.ts` 管 HTTP 调用，`api/types.ts` 定义契约，`index.ts` 是唯一跨模块入口。后端 `web/` 接收 HTTP，`service/` 管业务，`api/` 是跨模块接口和 DTO；未来实体和数据访问文件应放本模块自己的 `domain/` 与 `repository/` 中。

## 公开接口和依赖方向

```mermaid
flowchart LR
  A[账号与权限 A] --> B[个人事实 B]
  B --> C[岗位与匹配 C]
  B --> D[简历工作台 D]
  C --> D
  B --> E[AI 优化 E]
  C --> E
  D -->|简历快照| E
  E -->|修改候选与校验结果| D
```

图中箭头表示数据交接，不要求互相注入所有服务。D 与 E 的双向交接应由请求及结果或编排层完成，避免 Spring 构造器循环依赖。

| 提供方 | 当前契约文件 | 消费目的 |
|---|---|---|
| A | CurrentUser.java、CurrentActor.java、AccountApi.java 与 api/orchestration | 从服务端认证上下文取得身份、资源归属检查、写入保护及流程编排 |
| B | ProfileSnapshot.java 与 ProfileApi.java | 确认事实、事实 ID 与档案修订 |
| C | JobTarget.java 与 JobsApi.java | 岗位要求和目标修订 |
| D | ResumeSnapshot.java 与 ResumeApi.java | 简历版本、内容修订、事实及目标依据 |
| E | ChangeProposal.java 与 AiToolsApi.java | 候选内容、基准修订、修改清单及冲突 |

除 A 已实现的契约外，初始编译契约不代表完整业务 API。未实现服务抛出 `ModuleNotReadyException`，不返回假档案或虚假评分。实现业务时补充参数校验、资源所有者校验、完整字段和测试。用户 ID 不得仅信任前端传值。

后端统一响应为 `{ code, message, data }`，成功使用 `OK`；未实现业务使用 HTTP 501 与 `NOT_IMPLEMENTED`，编排缺少参加者为 503 `DEPENDENCY_NOT_READY`。匿名访问受限路径返回 401，禁止操作返回 403。A 已接入服务端会话、CSRF 和角色边界；业务模块仍须检查资源所有者和事务内可写状态。未登记路径默认拒绝。

## 避免交叉修改的具体约定

- A 维护主路由、应用布局、依赖与锁文件、构建和安全配置。各成员在已有模块 `routes.ts` 加页面，不改公共路由。
- B 维护真实事实和 PDF。A 编排登录迁移，B 执行迁移；C、D、E 只读已确认事实。
- C 同时维护岗位管理和招聘管理页面，不能修改 A 的用户管理页面。
- D 独占正式简历及版本保存。E 的对话与评分组件在 E 目录，D 通过 E 的 `index.ts` 使用，不复制其内部逻辑。
- E 返回候选，D 预览并等待确认。D 检查 `baseVersionId`、`baseRevision` 和幂等任务标识；手动保存也应增加修订标识，使旧候选与评分失效。
- 跨模块 Java 导入只允许目标模块 `api`；前端只允许目标模块根入口。模块内部相对导入不受此限制。
- 任何模块不得直接写另一个模块的数据表；未来需要联合读取时也先通过公开接口协商。
- 新增共享契约优先放提供者模块的公开 API；不要让五个人共同维护一个不断增长的大型类型文件。

## 数据迁移和文件保存

五个 Flyway 目录均已注册。迁移文件按 `VYYYYMMDDHHmmssN__description.sql` 命名，N 为 A 到 E 对应的 1 到 5，保证成员间版本不重号；同一成员仍须避免同秒重号。全局时间顺序合并后再运行迁移，不开启乱序迁移来掩盖问题。

表名前缀按模块固定，已应用迁移不得回改。A 分支已有账号、游客、接续和删除任务表，其他成员仍按各自目录新增迁移。上传文件不得进入 Git，原件与派生结果的删除应分别管理。删除账号由 A 编排各模块清理接口，不能由 A 直接执行其他模块表的 SQL。

## 文件所有权与检查

`config/ownership.json` 定义成员、目录归属和具体用途；五份分工文档包含生成的精确文件清单。`npm run docs:ownership` 只更新发生变化的清单，不自动更改公共配置。新增本模块文件无需修改配置；新增公共顶层文件须由 A 明确归属。

`npm run check` 检查文件是否均有负责人、清单是否过期、跨模块导入以及检查器自身的负向用例。`node scripts/ownership.mjs --member B --base main` 检查 B 的改动是否触碰其他成员文件。删除和重命名同样受检查。

检查器覆盖常规静态导入和字面量动态导入，不能作为对恶意绕过的隔离措施，也不会按 GitHub 登录账号识别提交者。远端强制审批需要真实账号、有效 CODEOWNERS 和分支保护。目前仅提供模板，未配置远端限制。

## 开始开发的顺序

先统一身份、事实和目标契约，B/C 提供样例供 D/E 开发；每人先在自己的目录完成一个最小用例并通过测试，再提交小型 PR。正式业务验收仍以五份分工文档为准，框架构建通过不等于这些业务验收已通过。
