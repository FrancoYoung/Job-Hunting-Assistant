# 仓库协作规则

本项目由五人按业务模块负责前后端。先阅读 docs/architecture.md、config/ownership.json 和对应 docs/team 文件。

- 任务未明确授权跨模块修改时，只改负责人的文件；其他模块通过公开接口协作。用户明确要求全仓初始化或跨模块调整时可按授权范围执行，并报告影响。
- 前端跨模块只从 @/modules/<name> 的 index.ts 导入；后端跨模块只依赖 modules.<name>.api。不要跨模块操作数据表。
- 主路由、公共布局、依赖、锁文件和构建配置由 A 维护。模块内部 routes.ts 由各负责人维护。
- 不修改已应用数据库迁移；新增迁移需全局唯一。
- 不提交真实简历、照片、密钥和本地数据；不要返回虚假业务成功。
- 修改后运行 npm run check；前端运行 npm --prefix frontend run build 和 test；后端运行 Maven Wrapper verify。
- 新文件按归属目录创建，运行 npm run docs:ownership 更新具体文件清单。未覆盖文件必须先明确归属。
- 不自行提交或推送；不要覆盖用户未提交修改。
