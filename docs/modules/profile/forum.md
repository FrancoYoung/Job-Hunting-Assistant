# 求职社区

从顶部导航或首页进入「求职社区」。前端地址为 `/community`，旧地址 `/profile/forum` 会保留查询参数并跳转，详情链接使用 `?post=<UUID>`。后端使用 `mysql` 配置，首次启动由 Flyway 在 B 模块创建帖子、评论及互动表。`local` 模式不提供论坛服务。

帖子和评论向所有已登录用户展示发布时的用户名和手工输入的文本。论坛不读取或填入个人经历、简历、联系方式。发帖前请移除个人隐私信息。作者可删除自己的内容，管理员可删除任意内容。删除帖子会同时删除全部评论，删除单条评论会保留其他人的回复并隐藏原作者。账号注销清理遵循同样的规则。

首页展示排名前三的讨论，游客仅见话题入口。热门分数为评论数 × 2 加点赞数，同分按发布时间倒序。收藏仅本人可见。每人对每帖只能点一次赞或收藏一次，取消后可以重新添加。删除帖子或注销账号会清理关联互动。

## 接口

所有路径均以 `/api/profile/forum` 为前缀，写操作使用公共客户端的 CSRF 凭据。页码从 0 开始。

| 方法 | 相对路径 | 用途 |
| --- | --- | --- |
| GET | 根路径 | 按 category、q、page 查询，view 支持 latest、hot、unanswered、mine 和 saved。每页显示 10 条，第 11 条用于判断是否还有下一页 |
| POST | 根路径 | 提交 category、title、body，返回帖子 ID。标题最多 100 字符，正文最多 4000 字符 |
| GET | /{id} | 帖子及评论，每页 10 组，按最近互动倒序，每组预览最新两条回复。传入 focus 评论 ID 查看独立讨论，每页 10 条回复 |
| POST | /{id}/comments | 提交 body 和可选的同帖评论 ID replyTo，最多 1000 字符 |
| PUT | /{id}/reactions/{kind}?enabled=true | kind 取 like 或 save，enabled=false 取消 |
| GET | /saved-comments | 当前用户的评论收藏，按收藏时间倒序，返回 10 条和一条翻页提示 |
| PUT | /{id}/comments/{commentId}/reactions/{kind}?enabled=true | 点赞 like 或收藏 save，传 false 取消 |
| DELETE | /{id} | 删除帖子及评论 |
| DELETE | /{id}/comments/{commentId} | 删除单条评论 |

## 可选的本地演示数据

用 `mysql` 配置启动后端并完成迁移后，可在仓库根目录执行以下命令。请先确认连接的是本机空白开发库。命令使用项目默认端口 3307，密码在提示时输入。

```sh
mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3307 -u job_assistant -p job_assistant < docs/modules/profile/fixtures/fictional-forum.sql
```

[示例脚本](fixtures/fictional-forum.sql) 仅在 `job_assistant` 库的社区没有帖子时写入，已有帖子时会跳过。它使用虚构昵称，不创建登录账号，也不会随应用启动自动执行。

登录后打开 `/community`，四个板块各有 10 篇帖子，共 108 条评论和 547 个赞。「等你来答」应有 8 篇帖子。搜索「抢座流程」可以查看多层回复。

## 双账号演示

1. 甲在「求职问答」发帖，复制详情链接。
2. 乙用另一个浏览器会话登录，按标题搜索帖子，点赞、收藏并发表评论。进入「我的收藏」确认帖子可见。
3. 甲打开详情链接或点「刷新」，回复乙。乙刷新后可看到回复，普通账号乙无法删除甲的帖子。
4. 乙删除自己的评论，甲的回复仍保留。甲删除帖子后，旧链接显示帖子不存在。


## 个人主页、互动消息与举报

- 我的社区主页通过 GET `/api/profile/forum/activity` 读取本人帖子数、评论数、他人点赞总数和最近 10 条评论。统计仅包含仍存在的内容。
- GET `/api/profile/forum/inbox` 读取最近 30 条评论和回复。PUT 同一路径提交当前显示的消息 ID 数组，服务端仅标记属于当前用户的消息。旧版浏览器本地已读记录不会自动上传。
- 普通用户通过 POST `/api/profile/forum/{id}/reports` 提交原因，举报评论时附带 commentId。同一用户对同一内容只能有一条待处理举报。
- 管理员通过 GET `/api/profile/forum/reports` 查看最早的 30 条待处理记录。DELETE `/api/profile/forum/reports/{id}` 驳回举报。删除违规内容沿用原删除接口，同时清理关联举报。

## 经历版本

账号资料同步后，从「我的经历」的「经历版本历史」输入历史版本号。GET `/api/profile/history/{revision}` 按当前账号读取历史版本。恢复前可对比经历变化，确认后通过原有保存流程写入新版本，不覆盖联系方式和求职偏好。
