# E AI 优化与工具数据库迁移

只在此目录添加本模块迁移；不要修改已应用迁移或其他模块表。

表名前缀：`aitools_`。迁移命名采用 `VYYYYMMDDHHmmss5__description.sql`，末位为成员编号，例 `V202610101800005__create_tables.sql`。同一成员同秒内需调整时间以保持全局唯一。

当前没有业务表；MySQL 模式由 Flyway 扫描五个目录。跨模块保存通过公开 API，不使用跨模块写表。
