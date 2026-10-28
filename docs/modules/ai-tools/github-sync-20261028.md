# 2026-10-28 GitHub A/C 同步与 E 接口适配

用户确认同步 A、C 两个功能分支，保留本地 E；E 与其他模块的接口以 GitHub 为准。

## 同步来源

| 来源 | 提交 | 本地处理 |
|---|---|---|
| origin/main | 8cb12f2d1cc57fc08300d5beeae2255006116a42 | main 没有新提交 |
| origin/codex/a-account-access | 930661e | 当前功能分支快进到此已有 GitHub 提交；包括 d1118c0 与 930661e 的账号、权限、接续与删除编排 |
| origin/feat/c-jobs-module | cd8992d | 相对共同基线 8cb12f2 的 C 更新应用到工作区，保持未提交 |

未新建业务提交，未推送、未把尚未合入 main 的功能分支推到远端。C 与本地 E 仍显示为工作区修改，这是“不自行提交”要求下的预期状态。

同步前备份 61 个本地修改/新增文件，ZIP 逐文件 SHA-256 校验通过；位置 `.cache/github-sync/20261028-133917/`。恢复用 Git stash 保留，标识记在 `.cache/github-sync/local-stash.txt`。未备份到 Git 或提交任何照片、简历原件、真实密钥或业务数据；忽略的 `.tools`、`.env`、`storage` 没有被 Git 同步覆盖。

## 冲突与接口优先级

唯一 Git 文本冲突为 `backend/.../config/SecurityConfig.java`，采用 A 的 GitHub 版本，未加回旧的匿名照片例外。A 的 AccountApi、公共 SecurityConfig、前端公共 http.ts、账号 session 和路由权限策略保留 GitHub 定义；C 的 JobsApi/JobTarget 保留 GitHub 定义。

E 适配变化：

- 删除 E 私有 `permitAll` 安全过滤链，统一进入 A 的登录、会话撤销、角色与 CSRF 规则。游客或匿名不能绕过 AI 对话/评分/照片 API 登录门槛。
- HTTP 所有者从 A 的 `currentActor()` 解析为 `USER:<userId>`，不再根据浏览器匿名 UUID 分配照片和会话。其他账号与管理员没有私有资料例外；同一真实账号在新登录会话可以访问尚未过期的 E 资料。
- E 上传/生成/保存和对话/候选/评分结果发布使用 A 的 `AccountWriteGuard`，在短事务中锁账号并确认可写；DeepSeek 和图像推理不包在数据库事务内。禁用或删除中的账号不能发布迟到结果。
- E 前端统一使用 A 的共享 HTTP/CSRF，不把所有 403 当令牌过期，不自动重放业务写请求。A 的 CSRF_INVALID 由 A 刷新令牌后提示用户重新点击。
- E 监听 A 的身份 epoch，身份切换清空私有界面；旧身份的异步响应不能重新填充当前界面。旧匿名照片不会自动分配给某个账号。
- C 的前端测试补充 A 共享 HTTP 的 CSRF 测试配置，不改其线上业务接口。

E 控制器与照片服务可在 local/mysql/account-test 下加载；local 无账号持久化，匿名访问按 A 返回 401，不能再用原来的匿名体验绕过登录。实际登录、注册与写入须按 A 文档配置 MySQL；本次验证使用隔离 H2，不修改真实业务数据库。DeepSeek 密钥仍为空。

## 保留的边界

E 的对话/评分仍是有期限的单进程内存数据，照片仍按既有本地文件策略保留；未把它们伪装成完整生产持久化。

A 新增的真实 AccountDeletionParticipant、B/C 接续参加者协议已同步到本地，但 E 的完整账号删除参加者（含任务隔离、游客归属闭包、文件与临时产物清理）仍待实现。不能注册 ready=true 空参加者或假完成；A 缺少真实参加者时继续明确阻止删除/接续受理。B/D 的真实简历与事实接口未因本次同步自动完成。

## 验证

前端构建、模块边界与归属检查、后端 Maven verify 验证合并状态。E HTTP 测试改为 A 的真实注册/登录/CSRF 与 H2 仓库，覆盖跨账号隔离、同账号跨会话、空密钥失败和评分建议候选闭环；不使用生产身份绕过。写入 guard 测试确认发布前处于事务内，拒绝迟到结果。

本次结果：前端 89 项测试、后端 236 项测试全部通过；构建、Maven Wrapper verify、347 文件归属与边界检查通过。A/C 公共接口、A SecurityConfig 及公共 http.ts 已逐字核对对应 GitHub 提交，无冲突标记。未运行真实 MySQL 迁移，DeepSeek 密钥仍为空。
