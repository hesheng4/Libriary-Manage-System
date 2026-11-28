# 数据库 E-R 图说明

## 文件

| 文件 | 内容 |
|---|---|
| ER-1-借阅核心.drawio / .png | 借阅核心域：用户、分类、图书、借阅记录、预约、书评 |
| ER-2-罚款与审计.drawio / .png | 罚款与审计域：用户、借阅记录、罚款、操作日志、授权日志 |

用 draw.io / diagrams.net 打开 .drawio 可继续编辑；PNG 用于文档和答辩展示。两张图均为黑白配色（表头黑底白字、表体白底黑框、黑色关系线），适合黑白打印与论文插图。

## 为什么分成两张图

系统共 9 张表。如果把 9 张表画在一张 800×600 的图里，用户、图书、借阅、罚款、日志之间的连线会大量交叉，难以阅读。按业务域拆成两张，既保持每张图清晰，又通过 users 和 borrow_records 两个共享实体把两张图关联起来。

- ER-1 覆盖 6 张表：users、categories、books、borrow_records、reservations、book_reviews。
- ER-2 覆盖 5 张表：users、borrow_records、fine_records、operation_logs、authorization_logs。
- 合并去重后正好是全部 9 张表；users、borrow_records 是两张图的连接点。

## 关系清单

### ER-1 借阅核心域

| 关系 | 外键 | 基数 |
|---|---|---|
| users → borrow_records | borrow_records.account_id | 1:N |
| users → reservations | reservations.account_id | 1:N |
| users → book_reviews | book_reviews.account_id | 1:N |
| categories → books | books.category_id | 1:N |
| books → borrow_records | borrow_records.book_id | 1:N |
| books → reservations | reservations.book_id | 1:N |
| books → book_reviews | book_reviews.book_id | 1:N |
| categories → categories | categories.parent_id | 1:N（自关联，图中以文字标注） |

### ER-2 罚款与审计域

| 关系 | 外键 | 基数 |
|---|---|---|
| users → borrow_records | borrow_records.account_id | 1:N |
| users → fine_records | fine_records.account_id | 1:N |
| borrow_records → fine_records | fine_records.record_id | 1:N |
| users → operation_logs | operation_logs.account_id | 1:N |
| users → authorization_logs | authorization_logs.operator_id | 1:N（操作人） |
| users → authorization_logs | authorization_logs.target_id | 1:N（被授权人） |

## 图例与约定

- PK：主键；FK：外键；1:N：一对多，crow's foot 端为多端。
- 图中只列主键、外键和核心属性；完整字段、类型、默认值见 docs/需求分析表.xlsx 的“05-数据库表”和 docs/需求分析报告.md。
- categories.parent_id 是分类自关联，为避免自环影响布局，图中在属性行标注“自关联”，没有画回环线。
- 所有业务表使用 InnoDB、utf8mb4；金额 DECIMAL(10,2)；日期 DATE/DATETIME；状态用固定枚举值。

## 与实现的一致性

- 9 张表与现有 SQL 脚本、DAO 查询、需求分析表一致。
- 借阅记录与罚款记录是一对多：一条借阅记录可能对应一条罚款记录；罚款通过 record_id 关联借阅记录。
- authorization_logs 对 users 有两条边：operator_id（谁执行授权）和 target_id（被授权/被撤销的人）。
- operation_logs.account_id 允许为空，用于保留已删除账号的历史日志；图中仍按 1:N 表示。
