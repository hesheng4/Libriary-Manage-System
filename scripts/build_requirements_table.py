# -*- coding: utf-8 -*-
"""生成《图书借阅管理系统 需求分析表》 xlsx + markdown。"""
import math
from pathlib import Path
from collections import Counter
import xlsxwriter

ROLE_ROWS = [
    ("R1", "读者（借阅者）", "登录后 session.user 存在且 is_admin=0（设计上 is_enabled=1）",
     "检索图书、借阅/归还/续借、预约、书评、缴纳罚款、维护个人资料", 8, "U1–U8", "系统主要用户群，自助完成流通闭环"),
    ("R2", "图书管理员", "is_admin=1 且 is_root=0",
     "馆藏与分类维护、读者管理（黑名单/管理员）、借阅/罚款监管、统计报表、操作日志", 8, "A1–A8", "由 root 任命；当前授权页面也对其可见（实现偏差）"),
    ("R3", "超级管理员 root", "is_root=1（通常同时 is_admin=1）",
     "账号准入授权/回收、管理员任命/撤销、授权审计、全局运营查看", 3, "S1–S3", "授权链起点；部署时初始化（当前缺失）"),
]

SCREEN_ROWS = [
    ("U1", "读者", "登录/注册/找回密码", "webapp/login.jsp", "未登录默认页", "登录、注册、忘记密码三要素校验、验证码刷新", "/api/user/login、/register、/verify、/api/captcha"),
    ("U2", "读者", "书库检索", "webapp/books.jsp", "书库 → 图书查询", "关键词搜索、高级搜索（书名/作者/出版社/ISBN/分类）、分页、借阅/预约入口", "/api/book、/api/book/search、/api/category"),
    ("U3", "读者", "图书详情", "webapp/book-detail.jsp", "列表点书名", "书目与库存、平均评分、借阅/预约、评分评论、本人评论删除", "/api/book/{id}、/api/review/book/{id}、/api/review"),
    ("U4", "读者", "图书推荐", "webapp/recommend.jsp", "书库 → 图书推荐", "为你推荐、高评分图书、新书上架、分类热门", "/api/recommend/personal、/highRated、/new、/category/{id}"),
    ("U5", "读者", "我的借阅", "webapp/borrow.jsp", "个人 → 我的借阅", "当前借阅、借阅历史、续借、归还、罚款查询与缴纳", "/api/borrow/records、/active、/renew、/return、/api/fine/*"),
    ("U6", "读者", "我的预约", "webapp/reservation.jsp", "个人 → 我的预约", "预约列表、状态徽章、已通知提示、取消预约", "/api/reservation/list、/cancel"),
    ("U7", "读者", "我的评论", "webapp/my-reviews.jsp", "个人 → 我的评论", "本人评论列表、删除评论", "/api/review/user、DELETE /api/review/{id}"),
    ("U8", "读者", "个人中心", "webapp/profile.jsp", "个人 → 个人中心", "邮箱/地址/手机号编辑、修改密码", "/api/user/updateInfo、/updatePassword、/current"),
    ("A1", "图书管理员", "图书管理", "webapp/book-manage.jsp", "管理 → 图书管理", "图书列表、新增、编辑、删除（二次确认）、Toast 反馈", "/api/book（GET/POST/PUT/DELETE）"),
    ("A2", "图书管理员", "分类管理", "webapp/category-manage.jsp", "管理 → 分类管理", "分类列表、新增、删除（提示关联图书失分类）", "/api/category"),
    ("A3", "图书管理员", "用户管理", "webapp/user-manage.jsp", "管理 → 用户管理", "用户列表、设为/取消管理员、加入/移出黑名单、删除用户", "/api/user、/setAdmin、/addBlacklist、/removeBlacklist、DELETE /{id}"),
    ("A4", "图书管理员", "全部借阅记录", "webapp/borrow.jsp（管理员 Tab）", "个人 → 我的借阅", "全量借阅记录、全部罚款记录、查看缴纳情况", "/api/borrow/all、/api/fine/all、/allFines"),
    ("A5", "图书管理员", "全部预约记录", "webapp/reservation.jsp（管理员 Tab）", "个人 → 我的预约", "全量预约与状态、有效期查看", "/api/reservation/all"),
    ("A6", "图书管理员", "数据统计", "webapp/statistics.jsp", "管理 → 数据统计", "概览卡、分类借阅统计、热门图书 Top10、借阅达人 Top10、月度/年度趋势", "/api/statistics/overview、/popularBooks、/topBorrowers、/categoryStats、/monthlyTrend、/yearlyTrend"),
    ("A7", "图书管理员", "操作日志", "webapp/log-manage.jsp", "管理 → 操作日志", "日志表格（操作人/类型/详情/时间）、本地搜索", "/api/logs"),
    ("A8", "图书管理员", "授权管理", "webapp/admin-manage.jsp", "管理 → 授权管理", "统计卡、待授权/已授权/管理员/授权记录四个 Tab（当前管理员可见，设计应对 root 隐藏）", "/api/authorization/pending、/authorized、/admins、/logs、/stats、/authorize、/revoke、/grantAdmin、/revokeAdmin"),
    ("S1", "root", "授权管理", "webapp/admin-manage.jsp", "管理 → 授权管理", "账号授权/回收、管理员任命/撤销、授权记录审计", "/api/authorization/*"),
    ("S2", "root", "操作日志", "webapp/log-manage.jsp", "管理 → 操作日志", "全量操作审计（人/时间/IP/详情）", "/api/logs"),
    ("S3", "root", "数据统计", "webapp/statistics.jsp", "管理 → 数据统计", "全量馆藏、流通、读者、罚款运营数据", "/api/statistics/*"),
]

REQ_ROWS = [
    # 编号, 一级模块, 二级功能, 需求描述, 使用角色, 对应界面, 优先级, 现状, 验收标准, 涉及表
    ("FR-001", "M1 认证与账号", "用户注册", "读者填写 12 位账号、用户名、密码、手机号完成注册", "读者", "U1 登录注册", "P0", "已实现", "12 位账号校验；账号/用户名唯一；手机号 11 位；密码哈希入库", "users"),
    ("FR-002", "M1 认证与账号", "登录认证", "账号 + 密码 + 算术验证码登录并建立 Session", "读者/管理员/root", "U1 登录注册", "P0", "已实现", "验证码错误拒绝；密码错误拒绝；会话 30 分钟；登录 5 次/分限流", "users"),
    ("FR-003", "M1 认证与账号", "退出登录", "销毁 Session 并返回登录页", "全部", "U1 登录注册", "P0", "已实现", "退出后访问任意受保护页面跳转登录页", "—"),
    ("FR-004", "M1 认证与账号", "找回密码身份校验", "账号 + 用户名 + 手机号三要素校验", "读者", "U1 登录注册", "P1", "部分实现", "三要素匹配才通过；不泄露账号是否存在", "users"),
    ("FR-005", "M1 认证与账号", "自助重置密码", "校验通过后由用户自行设置新密码", "读者", "U1 登录注册", "P1", "未实现", "新密码 ≥6 位；重置后旧密码立即失效", "users"),
    ("FR-006", "M1 认证与账号", "管理员重置密码", "管理员为忘记密码的读者重置密码", "管理员", "A3 用户管理", "P1", "已实现", "重置后用户可用新密码登录；操作写日志", "users"),
    ("FR-007", "M1 认证与账号", "修改密码", "校验原密码后修改新密码", "全部", "U8 个人中心", "P0", "已实现", "原密码错误拒绝；新密码 ≥6 位", "users"),
    ("FR-008", "M1 认证与账号", "个人资料维护", "修改邮箱、地址、手机号", "全部", "U8 个人中心", "P0", "已实现", "手机号唯一；邮箱格式校验；保存后详情同步", "users"),
    ("FR-009", "M1 认证与账号", "账号授权启用", "root 将待授权账号置为启用", "root", "S1 授权管理", "P0", "部分实现", "授权前不可登录；记录授权人与授权时间", "users、authorization_logs"),
    ("FR-010", "M1 认证与账号", "账号回收", "root 回收已授权账号", "root", "S1 授权管理", "P0", "部分实现", "回收后立即失去访问权限；记录日志", "users、authorization_logs"),
    ("FR-011", "M1 认证与账号", "待授权/已授权查询", "分 Tab 查看待授权、已授权、管理员列表", "root", "S1 授权管理", "P0", "已实现", "三类列表与用户状态一致；空态提示", "users"),
    ("FR-012", "M1 认证与账号", "授权记录审计", "查看授权/回收/任命/撤销历史", "root", "S1 授权管理", "P0", "已实现", "记录操作人、目标、类型、详情、时间", "authorization_logs"),

    ("FR-013", "M2 馆藏检索与发现", "关键词检索", "按书名/作者模糊搜索，分页展示", "读者/管理员", "U2 书库检索", "P0", "已实现", "命中书名或作者；默认 20 条/页；空结果提示", "books、categories"),
    ("FR-014", "M2 馆藏检索与发现", "高级检索", "书名/作者/出版社/ISBN/分类组合查询", "读者", "U2 书库检索", "P0", "已实现", "多条件 AND 生效；结果准确", "books、categories"),
    ("FR-015", "M2 馆藏检索与发现", "分类浏览", "按分类筛选图书", "读者", "U2 书库检索", "P0", "部分实现", "分类列表可用；层级分类 UI 缺失", "categories、books"),
    ("FR-016", "M2 馆藏检索与发现", "图书详情", "展示书目、库存、出版社、ISBN、评分与评论", "读者/管理员", "U3 图书详情", "P0", "已实现", "总册数/可借册数/分类/出版社/ISBN 正确", "books、book_reviews"),
    ("FR-017", "M2 馆藏检索与发现", "个性化推荐", "基于借阅历史推荐 10 本", "读者", "U4 图书推荐", "P1", "部分实现", "有历史时推荐同类/同作者；无历史有兜底", "borrow_records、books"),
    ("FR-018", "M2 馆藏检索与发现", "高分/新书推荐", "高分 Top10 与新书上架", "读者", "U4 图书推荐", "P1", "已实现", "按平均分/入库时间排序", "book_reviews、books"),

    ("FR-019", "M3 借阅服务", "借阅图书", "校验黑名单/欠费/额度/库存后生成借阅记录，借期 31 天", "读者", "U2/U3", "P0", "已实现", "任一校验失败给中文原因；应还日=今日+31；库存-1", "borrow_records、books、users、reservations"),
    ("FR-020", "M3 借阅服务", "归还图书", "归还并回补库存，触发预约通知", "读者", "U5 我的借阅", "P0", "已实现", "状态改已归还；库存+1；队首预约置已通知", "borrow_records、books、reservations"),
    ("FR-021", "M3 借阅服务", "续借", "每本仅一次，到期日再延 31 天", "读者", "U5 我的借阅", "P0", "已实现", "已续借过拒绝；非借阅中拒绝", "borrow_records"),
    ("FR-022", "M3 借阅服务", "我的借阅与历史", "查看当前借阅与历史记录", "读者", "U5 我的借阅", "P0", "已实现", "含书名/借出/应还/归还/状态/续借次数/罚款", "borrow_records、books"),
    ("FR-023", "M3 借阅服务", "全部借阅记录", "管理员查看全量借阅", "管理员/root", "A4 全部借阅", "P0", "已实现", "可在借/历史完整展示", "borrow_records"),
    ("FR-024", "M3 借阅服务", "逾期识别与筛选", "标记并筛选逾期记录", "管理员", "A4 全部借阅", "P1", "部分实现", "列表可识别逾期；后端暂未提供筛选参数", "borrow_records"),
    ("FR-025", "M3 借阅服务", "管理员代借", "管理员为读者代办借阅", "管理员", "A4 全部借阅", "P1", "未实现", "指定读者与图书生成借阅记录", "borrow_records"),
    ("FR-026", "M3 借阅服务", "管理员代还", "管理员为读者代办归还", "管理员", "A4 全部借阅", "P1", "未实现", "归还并回补库存，记录操作人", "borrow_records"),

    ("FR-027", "M4 预约服务", "预约图书", "无库存时预约并进入等待队列", "读者", "U2/U3", "P0", "已实现", "有库存不可预约；同书同人仅 1 条等待中", "reservations"),
    ("FR-028", "M4 预约服务", "取消预约", "取消等待中/已通知预约", "读者", "U6 我的预约", "P0", "已实现", "取消后释放队列；已完成不可取消", "reservations"),
    ("FR-029", "M4 预约服务", "我的预约", "查看预约状态与有效期", "读者", "U6 我的预约", "P0", "已实现", "状态徽章正确；已通知显示 3 天期限", "reservations"),
    ("FR-030", "M4 预约服务", "全部预约记录", "管理员查看全量预约", "管理员/root", "A5 全部预约", "P1", "已实现", "按用户/图书/状态查看", "reservations"),
    ("FR-031", "M4 预约服务", "还书联动通知", "归还时通知队列最前预约", "系统", "U6 我的预约", "P0", "已实现", "队首等待中→已通知；notify_date/expire_date 正确", "reservations、borrow_records"),
    ("FR-032", "M4 预约服务", "预约到期失效", "超过 3 天未借阅自动取消或释放", "系统", "U6 我的预约", "P1", "未实现", "到期自动置已取消；队列前进", "reservations"),

    ("FR-033", "M5 书评互动", "发表/更新评论", "评分 1–5 + 文字，每人每书一条", "读者", "U3 图书详情", "P1", "已实现", "重复提交为更新；评分范围校验", "book_reviews"),
    ("FR-034", "M5 书评互动", "评论列表与平均分", "展示评论与平均评分", "读者/管理员", "U3 图书详情", "P1", "已实现", "平均分保留 1 位；空态提示", "book_reviews"),
    ("FR-035", "M5 书评互动", "删除本人评论", "删除自己的评论", "读者", "U7/U3", "P1", "已实现", "仅本人可删；删除后平均分更新", "book_reviews"),
    ("FR-036", "M5 书评互动", "我的评论", "集中查看本人评论", "读者", "U7 我的评论", "P1", "已实现", "列表与图书信息关联", "book_reviews"),
    ("FR-037", "M5 书评互动", "评论资格校验", "仅借阅过该书的用户可评论", "读者", "U3 图书详情", "P1", "未实现", "未借阅用户提交被拒", "borrow_records、book_reviews"),
    ("FR-038", "M5 书评互动", "评论审核", "管理员隐藏/恢复不当评论", "管理员", "U3 图书详情", "P2", "未实现", "隐藏后不展示但仍留存", "book_reviews"),

    ("FR-039", "M6 罚款与信用", "罚款自动计算", "逾期归还按费率自动生成罚款", "系统", "U5 我的借阅", "P0", "未实现", "逾期天数 × 费率；上限规则；写入 fine_amount", "borrow_records、fine_records"),
    ("FR-040", "M6 罚款与信用", "我的罚款查询", "查看未缴/已缴罚款", "读者", "U5 我的借阅", "P0", "已实现", "金额、原因、时间、状态齐全", "fine_records"),
    ("FR-041", "M6 罚款与信用", "单笔缴纳罚款", "缴纳指定罚款", "读者", "U5 我的借阅", "P0", "已实现", "状态改已缴纳；写缴纳时间", "fine_records"),
    ("FR-042", "M6 罚款与信用", "全部缴纳罚款", "一次性缴清未缴罚款", "读者", "U5 我的借阅", "P0", "已实现", "批量更新；汇总金额正确", "fine_records"),
    ("FR-043", "M6 罚款与信用", "历史欠费补缴", "按借阅记录补建并缴纳历史罚款", "读者", "U5 我的借阅", "P1", "已实现", "无未缴记录时读 fine_amount 补建；重复补缴拒绝", "fine_records、borrow_records"),
    ("FR-044", "M6 罚款与信用", "全部罚款查询", "管理员查看罚款与缴纳情况", "管理员/root", "A4 全部借阅", "P0", "已实现", "未缴/已缴分离；可登记缴纳", "fine_records"),
    ("FR-045", "M6 罚款与信用", "未缴罚款借阅拦截", "有未缴罚款禁止借阅", "系统", "U2 书库检索", "P0", "已实现", "借阅前校验；提示先缴罚款", "fine_records、users"),
    ("FR-046", "M6 罚款与信用", "黑名单手动管理", "管理员加入/移出黑名单", "管理员", "A3 用户管理", "P0", "已实现", "加入需原因；移出后恢复借阅", "users"),
    ("FR-047", "M6 罚款与信用", "逾期自动拉黑", "逾期超 30 天归还自动拉黑", "系统", "A3 用户管理", "P1", "部分实现", "触发器部署时写入原因与时间", "users、borrow_records"),
    ("FR-048", "M6 罚款与信用", "黑名单借阅拦截", "黑名单用户禁止借阅", "系统", "U2 书库检索", "P0", "已实现", "借阅被拒并提示原因", "users"),

    ("FR-049", "M7 馆藏管理", "图书新增", "录入新书与册数", "管理员", "A1 图书管理", "P0", "已实现", "必填校验；总册数 ≥1；列表即时刷新", "books"),
    ("FR-050", "M7 馆藏管理", "图书编辑", "修改书目与库存", "管理员", "A1 图书管理", "P0", "已实现", "修改后列表与详情同步", "books"),
    ("FR-051", "M7 馆藏管理", "图书删除", "删除图书", "管理员", "A1 图书管理", "P0", "已实现", "二次确认；关联数据处理合理", "books"),
    ("FR-052", "M7 馆藏管理", "分类新增", "新增图书分类", "管理员", "A2 分类管理", "P0", "已实现", "名称唯一；描述可空", "categories"),
    ("FR-053", "M7 馆藏管理", "分类删除", "删除分类", "管理员", "A2 分类管理", "P0", "已实现", "提示关联图书失分类；category_id 置空", "categories、books"),
    ("FR-054", "M7 馆藏管理", "库存一致性校验", "可借册数不超过总册数", "管理员", "A1 图书管理", "P1", "未实现", "保存时校验并提示", "books"),
    ("FR-055", "M7 馆藏管理", "层级分类", "支持父子分类", "管理员", "A2 分类管理", "P2", "未实现", "两级树展示与选择", "categories"),
    ("FR-056", "M7 馆藏管理", "封面/条码", "图书封面与条码管理", "管理员", "A1 图书管理", "P2", "未实现", "上传封面；扫码检索", "books（待扩展）"),

    ("FR-057", "M8 用户与权限", "用户列表", "查看全部用户与状态", "管理员/root", "A3 用户管理", "P0", "已实现", "角色/黑名单徽章正确", "users"),
    ("FR-058", "M8 用户与权限", "黑名单用户列表", "单列黑名单用户", "管理员", "A3 用户管理", "P1", "已实现", "含原因与拉黑时间", "users"),
    ("FR-059", "M8 用户与权限", "任命管理员", "将已授权用户设为管理员", "root", "S1 授权管理", "P0", "部分实现", "仅已授权且非 root 用户可任命；记录日志", "users、authorization_logs"),
    ("FR-060", "M8 用户与权限", "撤销管理员", "取消管理员身份", "root", "S1 授权管理", "P0", "部分实现", "撤销后管理菜单与接口权限消失", "users、authorization_logs"),
    ("FR-061", "M8 用户与权限", "删除用户", "删除账号", "管理员/root", "A3 用户管理", "P1", "已实现", "二次确认；关联数据处理（建议软删除）", "users"),
    ("FR-062", "M8 用户与权限", "root 账号初始化", "部署时创建唯一 root 账号", "系统", "—", "P0", "未实现", "初始化写入 is_root=1；root 不可被删除", "users"),
    ("FR-063", "M8 用户与权限", "授权接口限 root", "授权/任命接口仅 root 可调用", "系统", "S1 授权管理", "P0", "部分实现", "管理员调用返回 403", "authorization_logs"),
    ("FR-064", "M8 用户与权限", "双层权限校验", "过滤器 + Servlet 双重鉴权", "系统", "全部", "P0", "已实现", "未登录 401；越权 403", "—"),
    ("FR-065", "M8 用户与权限", "CSRF 防护", "写操作校验令牌", "系统", "全部", "P1", "未实现", "跨站伪造请求被拒", "—"),

    ("FR-066", "M9 统计与审计", "概览统计", "8 项核心指标", "管理员/root", "S3 数据统计", "P1", "已实现", "数值与库一致", "books、users、borrow_records、fine_records"),
    ("FR-067", "M9 统计与审计", "热门图书与借阅达人", "Top10 排行", "管理员/root", "S3 数据统计", "P1", "已实现", "按借阅次数排序", "borrow_records"),
    ("FR-068", "M9 统计与审计", "分类借阅统计", "各分类借阅量", "管理员/root", "S3 数据统计", "P1", "已实现", "分类维度汇总", "borrow_records、categories"),
    ("FR-069", "M9 统计与审计", "月度/年度趋势", "按月/年统计借阅量", "管理员/root", "S3 数据统计", "P1", "已实现", "年份可选；空数据为 0", "borrow_records"),
    ("FR-070", "M9 统计与审计", "统计导出", "导出 Excel/PDF", "管理员/root", "S3 数据统计", "P2", "未实现", "导出内容与页面一致", "—"),
    ("FR-071", "M9 统计与审计", "操作日志记录", "关键写操作留痕", "系统", "全部", "P0", "已实现", "操作人/类型/详情/时间/IP", "operation_logs"),
    ("FR-072", "M9 统计与审计", "操作日志查询", "按用户/类型/时间筛选", "管理员/root", "A7/S2 操作日志", "P1", "部分实现", "服务端筛选与分页", "operation_logs"),
    ("FR-073", "M9 统计与审计", "授权日志", "授权操作审计", "root", "S1 授权管理", "P0", "已实现", "与授权记录一致", "authorization_logs"),

    ("FR-074", "M10 平台支撑", "数据库自动初始化", "启动建库建表与种子数据", "系统", "—", "P0", "部分实现", "空库启动可用；触发器一并创建", "users、books、categories、borrow_records、operation_logs"),
    ("FR-075", "M10 平台支撑", "连接池", "DBCP2 连接池", "系统", "—", "P0", "已实现", "最大 20、空闲回收、校验 SQL", "—"),
    ("FR-076", "M10 平台支撑", "图形验证码", "算术验证码", "系统", "U1 登录注册", "P0", "已实现", "刷新有效；一次性校验", "—"),
    ("FR-077", "M10 平台支撑", "接口限流", "API 60/分、登录 5/分", "系统", "—", "P0", "已实现", "超限 429；按 IP 滑窗", "—"),
    ("FR-078", "M10 平台支撑", "统一异常响应", "JSON 错误结构", "系统", "—", "P0", "已实现", "不泄漏堆栈；中文提示", "—"),
    ("FR-079", "M10 平台支撑", "编码/CORS/响应头", "过滤器统一处理", "系统", "—", "P0", "已实现", "UTF-8；跨域按配置", "—"),
    ("FR-080", "M10 平台支撑", "配置外置", "数据库口令等从外部配置读取", "系统", "—", "P0", "未实现", "代码与仓库无明文口令", "—"),
    ("FR-081", "M10 平台支撑", "自动化测试", "核心流程单测/集成测试", "系统", "—", "P1", "未实现", "借还续约罚款用例通过", "—"),
    ("FR-082", "M10 平台支撑", "部署文档与 README", "环境、启动、初始化说明", "系统", "—", "P1", "未实现", "新机器按文档可启动", "—"),
    ("FR-083", "M10 平台支撑", "前端资源去重", "清理重复 webapp 树与旧 index.html", "系统", "—", "P1", "未实现", "单一资源目录", "—"),
    ("FR-084", "M10 平台支撑", "教学演示组件", "B+ 树/哈希表演示", "系统", "—", "P2", "未实现", "演示页可操作", "—"),
]

RULE_ROWS = [
    ("BR-01", "借期", "应还日 = 借出日 + 31 天", "BorrowDAO.borrowBook（Calendar +31 DAY）", "已实现"),
    ("BR-02", "续借", "每本仅 1 次，到期日再 +31 天", "BorrowDAO.renewBook（renew_count）", "已实现"),
    ("BR-03", "借阅额度", "默认 5 本，users.borrow_limit 可调", "BorrowService.canBorrow + SQL 触发器", "已实现"),
    ("BR-04", "预约条件", "仅当可借册数 = 0；同人同书仅 1 条等待中", "ReservationDAO.reserve", "已实现"),
    ("BR-05", "预约有效期", "通知后 3 天内未借阅失效", "notify_date/expire_date 字段 + 触发器", "部分实现（无失效执行）"),
    ("BR-06", "还书联动", "归还 → 队首等待中 → 已通知", "BorrowDAO.notifyFirstReservation + 触发器 after_book_return", "已实现"),
    ("BR-07", "借阅前置校验", "黑名单、未缴罚款、超额度、无库存四道拦截", "BorrowService + 触发器 before_borrow_check", "已实现"),
    ("BR-08", "罚款生成", "逾期归还生成罚款记录", "fine_records + 触发器 after_return_create_fine", "部分实现（金额不计算）"),
    ("BR-09", "罚款缴纳", "未缴纳 → 已缴纳并写缴纳时间", "FineDAO.payFine / payAllFines", "已实现"),
    ("BR-10", "黑名单", "手动加入需原因；逾期 >30 天自动拉黑", "users + 触发器 check_overdue_blacklist", "部分实现（自动规则未随应用部署）"),
    ("BR-11", "账号准入", "注册待授权，root 授权后启用", "users.is_enabled（设计意图）", "未实现（登录不校验）"),
    ("BR-12", "root 保护", "root 不可被授权/回收/降权/删除", "AuthorizationDAO SQL 的 is_root = 0 条件", "已实现"),
    ("BR-13", "评论唯一", "每用户每书 1 条，重复即更新", "UNIQUE(account_id, book_id)", "已实现"),
    ("BR-14", "登录限流", "登录 5 次/分、普通 API 60 次/分", "RateLimitFilter（IP 滑窗）", "已实现"),
]

TABLE_ROWS = [
    ("T1", "users", "用户账号", "读者/管理员/root 账号与授权、黑名单、额度", "account_id", "username、password、phone、is_admin、borrow_limit、is_blacklisted、is_root、is_enabled、authorized_by/date", "1:N borrow_records / reservations / book_reviews / fine_records", "500+"),
    ("T2", "books", "图书", "馆藏图书与库存", "book_id", "title、author、isbn、category_id、total_copies、available_copies、publisher、publish_date、add_date", "N:1 categories；1:N borrow_records / reservations / book_reviews", "1000+"),
    ("T3", "categories", "图书分类", "分类字典（支持层级）", "category_id", "category_name、description、parent_id、level", "自关联父子分类", "20"),
    ("T4", "borrow_records", "借阅流水", "借出、应还、归还、续借、罚款", "record_id", "account_id、book_id、borrow_date、due_date、return_date、status、renew_count、fine_amount", "N:1 users/books；1:N fine_records", "10000+"),
    ("T5", "reservations", "预约队列", "预约与到书通知、有效期", "reservation_id", "account_id、book_id、reservation_date、status、notify_date、expire_date", "N:1 users/books", "1000"),
    ("T6", "book_reviews", "书评", "评分与评论", "review_id", "account_id、book_id、rating、review_content、review_date、is_visible", "N:1 users/books；UNIQUE(account_id, book_id)", "500"),
    ("T7", "fine_records", "罚款明细", "罚款金额、原因、缴纳状态", "fine_id", "account_id、record_id、fine_amount、fine_reason、create_date、pay_status、pay_date", "N:1 users/borrow_records", "500"),
    ("T8", "operation_logs", "操作日志", "全量写操作审计", "log_id", "account_id、username、operation_type、operation_detail、operation_time、ip_address", "弱关联 users（不设外键，保留历史）", "50000+"),
    ("T9", "authorization_logs", "授权日志", "授权/回收/任命/撤销审计", "log_id", "operator_id、target_id、action_type、action_detail、action_time", "N:1 users（操作人/目标）", "500"),
]

NFR_ROWS = [
    ("NF-01", "安全", "密码加盐哈希、验证码、登录限流、Session 超时", "密码不可逆；暴力破解 5 次/分被 429", "P0"),
    ("NF-02", "安全", "敏感配置外置，数据库口令不明文入库", "代码与仓库无明文口令", "P0"),
    ("NF-03", "安全", "输出转义防 XSS；写操作防 CSRF", "评论脚本不执行；跨站伪造请求被拒", "P0"),
    ("NF-04", "性能", "查询 P95 < 2s；列表分页；连接池 20", "1000 图书 / 5000 借阅下压测达标", "P1"),
    ("NF-05", "可用性", "空库启动自动建表；异常统一 JSON；中文提示", "本地 MySQL 空库启动即可登录", "P0"),
    ("NF-06", "兼容性", "Chrome/Edge 最新两个大版本；≥1366×768", "主要页面无横向滚动", "P1"),
    ("NF-07", "可维护性", "三层架构；统一 ApiResponse；结构化日志", "新增 CRUD 模块 ≤0.5 人日", "P1"),
    ("NF-08", "可审计", "登录/借还/罚款/授权/用户管理留痕", "关键操作可按人/时间/IP/详情追溯", "P0"),
    ("NF-09", "隐私", "手机号/地址仅本人与管理员可见", "接口不越权返回他人敏感信息", "P1"),
    ("NF-10", "备份", "每日全量备份，保留 7 天", "可恢复到任意备份点", "P1"),
]

MODULES = ["M1 认证与账号", "M2 馆藏检索与发现", "M3 借阅服务", "M4 预约服务", "M5 书评互动",
           "M6 罚款与信用", "M7 馆藏管理", "M8 用户与权限", "M9 统计与审计", "M10 平台支撑"]
PRIORITIES = ["P0", "P1", "P2"]
STATUSES = ["已实现", "部分实现", "未实现"]
PRIO_LABEL = {"P0": "P0 核心（必须有）", "P1": "P1 重要（应该做）", "P2": "P2 可选（锦上添花）"}

total = len(REQ_ROWS)
prio_cnt = Counter(r[6] for r in REQ_ROWS)
status_cnt = Counter(r[7] for r in REQ_ROWS)
module_cnt = Counter(r[1] for r in REQ_ROWS)

# 校验数据完整性
assert total == len(set(r[0] for r in REQ_ROWS)), "需求编号重复"
assert total == 84, f"需求数量异常: {total}"
for r in REQ_ROWS:
    assert r[6] in PRIORITIES and r[7] in STATUSES, r

OUT_XLSX = Path("docs/需求分析表.xlsx")
OUT_MD = Path("docs/需求分析表.md")

wb = xlsxwriter.Workbook(str(OUT_XLSX))
wb.set_properties({"title": "图书借阅管理系统 需求分析表", "subject": "需求分析", "author": "需求分析", "company": "Libriary-Manage-System"})

FONT = "微软雅黑"
c_title = wb.add_format({"font_name": FONT, "font_size": 16, "bold": True, "font_color": "#1F4E79", "align": "center", "valign": "vcenter"})
c_sub = wb.add_format({"font_name": FONT, "font_size": 9, "font_color": "#808080", "align": "left", "valign": "vcenter"})
c_head = wb.add_format({"font_name": FONT, "font_size": 10.5, "bold": True, "font_color": "#FFFFFF", "bg_color": "#1F4E79", "border": 1, "border_color": "#BFBFBF", "text_wrap": True, "align": "center", "valign": "vcenter"})
c_cell = wb.add_format({"font_name": FONT, "font_size": 10, "border": 1, "border_color": "#D9D9D9", "text_wrap": True, "valign": "top", "align": "left"})
c_cell_alt = wb.add_format({"font_name": FONT, "font_size": 10, "border": 1, "border_color": "#D9D9D9", "text_wrap": True, "valign": "top", "align": "left", "bg_color": "#F7FAFC"})
c_id = wb.add_format({"font_name": FONT, "font_size": 9.5, "bold": True, "border": 1, "border_color": "#D9D9D9", "text_wrap": True, "valign": "top", "align": "center", "font_color": "#1F4E79"})
c_id_alt = wb.add_format({"font_name": FONT, "font_size": 9.5, "bold": True, "border": 1, "border_color": "#D9D9D9", "text_wrap": True, "valign": "top", "align": "center", "font_color": "#1F4E79", "bg_color": "#F7FAFC"})
c_num = wb.add_format({"font_name": FONT, "font_size": 10, "border": 1, "border_color": "#D9D9D9", "align": "center", "valign": "vcenter"})
c_section = wb.add_format({"font_name": FONT, "font_size": 11, "bold": True, "font_color": "#1F4E79", "bottom": 2, "bottom_color": "#1F4E79", "valign": "vcenter"})
c_label = wb.add_format({"font_name": FONT, "font_size": 10, "bold": True, "font_color": "#333333", "align": "right", "valign": "vcenter"})
c_value = wb.add_format({"font_name": FONT, "font_size": 10, "font_color": "#333333", "align": "left", "valign": "vcenter", "text_wrap": True})
c_note = wb.add_format({"font_name": FONT, "font_size": 9.5, "font_color": "#595959", "text_wrap": True, "valign": "top"})
c_bullet = wb.add_format({"font_name": FONT, "font_size": 9.5, "font_color": "#333333", "text_wrap": True, "valign": "vcenter"})
c_total = wb.add_format({"font_name": FONT, "font_size": 10, "bold": True, "border": 1, "border_color": "#BFBFBF", "bg_color": "#DDEBF7", "align": "center", "valign": "vcenter"})
c_kpi_label = wb.add_format({"font_name": FONT, "font_size": 9, "font_color": "#595959", "align": "center", "valign": "vcenter", "border": 1, "border_color": "#D9D9D9", "bg_color": "#F2F2F2", "text_wrap": True})
c_kpi_value = wb.add_format({"font_name": FONT, "font_size": 16, "bold": True, "font_color": "#1F4E79", "align": "center", "valign": "vcenter", "border": 1, "border_color": "#D9D9D9"})
c_pct = wb.add_format({"font_name": FONT, "font_size": 10, "border": 1, "border_color": "#D9D9D9", "align": "center", "valign": "vcenter", "num_format": "0.0%"})
fills = {
    "P0": wb.add_format({"font_name": FONT, "font_size": 9.5, "bold": True, "bg_color": "#FCE4E4", "font_color": "#9C0006", "border": 1, "border_color": "#D9D9D9", "align": "center", "valign": "vcenter"}),
    "P1": wb.add_format({"font_name": FONT, "font_size": 9.5, "bold": True, "bg_color": "#FFF2CC", "font_color": "#9C6500", "border": 1, "border_color": "#D9D9D9", "align": "center", "valign": "vcenter"}),
    "P2": wb.add_format({"font_name": FONT, "font_size": 9.5, "bold": True, "bg_color": "#E2EFDA", "font_color": "#375623", "border": 1, "border_color": "#D9D9D9", "align": "center", "valign": "vcenter"}),
}
st_fills = {
    "已实现": wb.add_format({"font_name": FONT, "font_size": 9.5, "bg_color": "#E2EFDA", "font_color": "#375623", "border": 1, "border_color": "#D9D9D9", "align": "center", "valign": "vcenter"}),
    "部分实现": wb.add_format({"font_name": FONT, "font_size": 9.5, "bg_color": "#FFF2CC", "font_color": "#9C6500", "border": 1, "border_color": "#D9D9D9", "align": "center", "valign": "vcenter"}),
    "未实现": wb.add_format({"font_name": FONT, "font_size": 9.5, "bg_color": "#FCE4E4", "font_color": "#9C0006", "border": 1, "border_color": "#D9D9D9", "align": "center", "valign": "vcenter"}),
}


def units(text):
    return sum(2 if ord(ch) > 127 else 1 for ch in str(text))


def fit_height(values, widths):
    lines = 1
    for v, w in zip(values, widths):
        if v is None:
            continue
        lines = max(lines, math.ceil(units(v) / max(4.0, w - 1.2)))
    return max(20, min(96, 14.5 * lines + 6))


def write_table(ws, title, headers, rows, widths, tab_color, freeze=True, id_cols=(0,), center_cols=(), color_cols=None, filter_on=True):
    ncol = len(headers)
    ws.set_tab_color(tab_color)
    ws.merge_range(0, 0, 0, ncol - 1, title, c_title)
    ws.set_row(0, 34)
    for c, h in enumerate(headers):
        ws.write_string(1, c, h, c_head)
        ws.set_column(c, c, widths[c])
    ws.set_row(1, 30)
    for i, row in enumerate(rows):
        r = i + 2
        alt = (i % 2 == 1)
        for c, v in enumerate(row):
            text = "" if v is None else str(v)
            fmt = c_cell_alt if alt else c_cell
            if c in id_cols:
                fmt = c_id_alt if alt else c_id
            elif color_cols and c in color_cols:
                fmt = color_cols[c].get(text, fmt)
            elif c in center_cols:
                fmt = c_num
            ws.write_string(r, c, text, fmt)
        ws.set_row(r, fit_height(row, widths))
    last = len(rows) + 2
    ws.freeze_panes(2, 0)
    if filter_on:
        ws.autofilter(1, 0, last - 1, ncol - 1)
    ws.set_landscape()
    ws.set_paper(9)
    ws.fit_to_pages(1, 0)
    ws.repeat_rows(1)
    ws.set_margins(0.3, 0.3, 0.45, 0.45)
    return last


# ---------------- 00 说明 ----------------
ws0 = wb.add_worksheet("00-说明")
ws0.hide_gridlines(2)
ws0.set_tab_color("#1F4E79")
ws0.set_column("A:A", 16)
ws0.set_column("B:B", 26)
ws0.set_column("C:C", 26)
ws0.set_column("D:D", 46)
ws0.merge_range(0, 0, 0, 3, "图书借阅管理系统 需求分析表", c_title)
ws0.set_row(0, 40)
ws0.merge_range(1, 0, 1, 3, "版本 v1.0 ｜ 编制日期 2026-11-28 ｜ 分析对象：Libriary-Manage-System（Java 11 + Servlet/JSP + MySQL）", c_sub)
ws0.set_row(1, 22)

row = 3
ws0.merge_range(row, 0, row, 3, "一、文档信息", c_section)
ws0.set_row(row, 24)
info = [
    ("项目名称", "图书借阅管理系统（图书馆管理系统）"),
    ("系统定位", "面向学校/社区小型图书馆的在线借阅与馆藏管理系统"),
    ("分析依据", "pom.xml、src 分层代码、SQL 脚本、webapp JSP 页面、路由注解，共 126 个文件"),
    ("需求方法", "逆向还原（代码→需求）＋ 现状核验（已实现/部分实现/未实现）＋ 优先级排序（P0/P1/P2）"),
    ("配套文档", "docs/需求分析报告.md（13 章完整分析）"),
]
for label, value in info:
    row += 1
    ws0.write_string(row, 0, label, c_label)
    ws0.merge_range(row, 1, row, 3, value, c_value)
    ws0.set_row(row, 24 if len(value) < 46 else 34)

row += 2
ws0.merge_range(row, 0, row, 3, "二、优先级与现状口径", c_section)
ws0.set_row(row, 24)
defs = [
    ("P0 核心", "必须有：缺失则业务闭环断裂（如借还、授权、罚款拦截）"),
    ("P1 重要", "应该做：显著提升效率/体验，可延后一版（如推荐、评论、统计导出）"),
    ("P2 可选", "锦上添花：封面/条码、通知、层级分类、演示组件等"),
    ("已实现", "代码与界面均已具备并通过主要路径验证"),
    ("部分实现", "主流程可用，但存在规则缺失、入口缺失或实现偏差"),
    ("未实现", "需求已识别，代码/界面尚未提供"),
]
for k, v in defs:
    row += 1
    ws0.write_string(row, 0, k, c_label)
    ws0.merge_range(row, 1, row, 3, v, c_value)
    ws0.set_row(row, 22)

row += 2
ws0.merge_range(row, 0, row, 3, "三、使用说明", c_section)
ws0.set_row(row, 24)
tips = [
    "“01-角色与界面”给出 3 个业务角色的职责、判定条件与界面编号；游客不是业务角色，仅能访问登录/注册页。",
    "“02-界面清单”逐一列出 19 个界面（读者 8、管理员 8、root 3）的文件、菜单入口、核心操作与接口。",
    "“03-功能需求”是主表：84 条需求，含编号、模块、优先级、现状、验收标准与涉及数据表，可直接作为开发/验收清单。",
    "“07-统计汇总”使用 COUNTIF/COUNTIFS 公式动态统计；修改主表优先级或现状后会自动更新。",
    "状态颜色：绿色=已实现，黄色=部分实现，红色=未实现；优先级：红=P0，黄=P1，绿=P2。",
]
for t in tips:
    row += 1
    ws0.write_string(row, 0, "•", c_bullet)
    ws0.merge_range(row, 1, row, 3, t, c_bullet)
    ws0.set_row(row, fit_height([t], [98]))

row += 2
ws0.merge_range(row, 0, row, 3, "四、硬性约束核对", c_section)
ws0.set_row(row, 24)
row += 1
for c, h in enumerate(["约束项", "要求", "本系统", "结论"]):
    ws0.write_string(row, c, h, c_head)
ws0.set_row(row, 26)
constraints = [
    ("角色数量", "≥ 2", "3 个业务角色（读者 / 管理员 / root）", "满足"),
    ("每角色界面", "≥ 3", "读者 8、管理员 8、root 3", "满足"),
    ("数据库表", "≥ 5", "9 张（users/books/categories/borrow_records/reservations/book_reviews/fine_records/operation_logs/authorization_logs）", "满足"),
    ("核心闭环", "借→还→约→罚", "代码具备；罚款自动计算、准入校验待修复（见主表 P0 未实现项）", "部分满足"),
]
for i, (a, b, c, d) in enumerate(constraints):
    row += 1
    ws0.write_string(row, 0, a, c_id)
    ws0.write_string(row, 1, b, c_num)
    ws0.write_string(row, 2, c, c_cell)
    ws0.write_string(row, 3, d, c_num)
    ws0.set_row(row, fit_height([c], [26]))

row += 2
ws0.merge_range(row, 0, row, 3, "五、关键结论", c_section)
ws0.set_row(row, 24)
conclusions = [
    "系统要做的事：把“查书→借→续→还→约→评→缴罚款→统计审计”搬到线上，替代纸质台账与人工判断。",
    "用户与痛点：读者要少跑腿、管理员要少手工、root 要管住准入与授权。",
    "必须有的能力：借还续约闭环、馆藏与读者管理、罚款与黑名单、root 授权、操作日志。",
    "最大风险：需求意图（授权准入、罚款自动计算、自动拉黑）与实现存在系统性偏差，需优先修复 P0 缺口。",
]
for t in conclusions:
    row += 1
    ws0.write_string(row, 0, "•", c_bullet)
    ws0.merge_range(row, 1, row, 3, t, c_bullet)
    ws0.set_row(row, fit_height([t], [98]))

# ---------------- 01 角色 ----------------
ws1 = wb.add_worksheet("01-角色与界面")
ws1.merge_range(0, 0, 0, 6, "一、角色与界面总览", c_title)
ws1.set_row(0, 34)
headers1 = ["角色编号", "角色名称", "系统判定条件", "核心职责", "界面数量", "界面编号", "补充说明"]
widths1 = [9, 18, 40, 46, 9, 12, 36]
for c, h in enumerate(headers1):
    ws1.write_string(1, c, h, c_head)
    ws1.set_column(c, c, widths1[c])
ws1.set_row(1, 30)
for i, r in enumerate(ROLE_ROWS):
    rr = i + 2
    alt = (i % 2 == 1)
    for c, v in enumerate(r):
        if c == 0:
            ws1.write_string(rr, c, v, c_id_alt if alt else c_id)
        elif c == 4:
            ws1.write_number(rr, c, v, c_num)
        else:
            ws1.write_string(rr, c, str(v), c_cell_alt if alt else c_cell)
    ws1.set_row(rr, fit_height(r, [9, 18, 40, 46, 9, 12, 36]))
last1 = 2 + len(ROLE_ROWS)
ws1.merge_range(last1, 0, last1, 6, "注：游客（未登录）不是业务角色，仅可访问登录/注册页与验证码接口；/api/* 其余请求被 AuthFilter 拦截并返回 401。", c_note)
ws1.set_row(last1, 30)
ws1.freeze_panes(2, 0)
ws1.autofilter(1, 0, last1 - 1, 6)
ws1.set_landscape(); ws1.set_paper(9); ws1.fit_to_pages(1, 0); ws1.repeat_rows(1)
ws1.set_margins(0.3, 0.3, 0.45, 0.45)

# ---------------- 02 界面 ----------------
ws2 = wb.add_worksheet("02-界面清单")
write_table(ws2, "二、界面清单（读者 8 / 管理员 8 / root 3，共 19 个）",
            ["界面编号", "所属角色", "界面名称", "文件路径", "菜单入口", "核心操作", "主要接口"],
            SCREEN_ROWS, [9, 12, 18, 34, 22, 52, 52], "#2E75B6", id_cols=(0,))

# ---------------- 03 功能需求 ----------------
color_req = {6: fills, 7: st_fills}
ws3 = wb.add_worksheet("03-功能需求")
last3 = write_table(ws3, "三、功能需求表（%d 条）" % total,
                    ["需求编号", "一级模块", "二级功能", "需求描述", "使用角色", "对应界面", "优先级", "现状", "验收标准", "涉及数据表"],
                    REQ_ROWS, [10, 18, 16, 46, 13, 16, 8, 10, 46, 26], "#C00000",
                    id_cols=(0,), color_cols=color_req)

# ---------------- 04 业务规则 ----------------
ws4 = wb.add_worksheet("04-业务规则")
write_table(ws4, "四、业务规则（需求基线）",
            ["规则编号", "规则名称", "规则内容", "实现位置", "状态"],
            RULE_ROWS, [10, 16, 52, 46, 26], "#548235", id_cols=(0,))

# ---------------- 05 数据库表 ----------------
ws5 = wb.add_worksheet("05-数据库表")
write_table(ws5, "五、数据库表清单（9 张，满足 ≥5 张约束）",
            ["表编号", "表名", "中文名", "用途", "主键", "关键字段", "外键与关系", "预估数据量"],
            TABLE_ROWS, [8, 18, 14, 34, 14, 52, 34, 12], "#7030A0", id_cols=(0,), center_cols=(7,))

# ---------------- 06 非功能需求 ----------------
ws6 = wb.add_worksheet("06-非功能需求")
write_table(ws6, "六、非功能需求",
            ["编号", "类别", "需求描述", "验收指标", "优先级"],
            NFR_ROWS, [9, 12, 46, 46, 9], "#BF8F00", id_cols=(0,), color_cols={4: fills})

# ---------------- 07 统计汇总 ----------------
ws7 = wb.add_worksheet("07-统计汇总")
ws7.hide_gridlines(2)
ws7.set_tab_color("#1F4E79")
ws7.set_column("A:A", 22)
ws7.set_column("B:H", 15)
ws7.merge_range(0, 0, 0, 7, "七、统计汇总（公式动态统计）", c_title)
ws7.set_row(0, 34)
ws7.merge_range(1, 0, 1, 7, "说明：以下数值由 COUNTIF/COUNTIFS 引用“03-功能需求”计算；修改主表优先级或现状后自动更新（已写入缓存值，可直接查看）。", c_note)
ws7.set_row(1, 26)

kpis = ["总需求数", "P0 核心", "P1 重要", "P2 可选", "已实现", "部分实现", "未实现", "完成率"]
for c, k in enumerate(kpis):
    ws7.write_string(2, c, k, c_kpi_label)
ws7.set_row(2, 28)
rng = "'03-功能需求'!"
A = rng + "$A$3:$A$%d" % last3
G = rng + "$G$3:$G$%d" % last3
H = rng + "$H$3:$H$%d" % last3
kpi_vals = [total, prio_cnt["P0"], prio_cnt["P1"], prio_cnt["P2"], status_cnt["已实现"], status_cnt["部分实现"], status_cnt["未实现"], status_cnt["已实现"] / total]
kpi_formulas = [
    "=COUNTA(%s)" % A,
    '=COUNTIF(%s,"P0")' % G,
    '=COUNTIF(%s,"P1")' % G,
    '=COUNTIF(%s,"P2")' % G,
    '=COUNTIF(%s,"已实现")' % H,
    '=COUNTIF(%s,"部分实现")' % H,
    '=COUNTIF(%s,"未实现")' % H,
    "=IFERROR(E4/A4,0)",
]
for c, (f, v) in enumerate(zip(kpi_formulas, kpi_vals)):
    if c == 7:
        ws7.write_formula(3, c, f, c_pct, v)
    else:
        ws7.write_formula(3, c, f, c_kpi_value, v)
ws7.set_row(3, 36)

# 优先级分布
ws7.merge_range(5, 0, 5, 2, "1. 需求优先级分布", c_section)
ws7.set_row(5, 24)
for c, h in enumerate(["优先级", "数量", "占比"]):
    ws7.write_string(6, c, h, c_head)
for i, p in enumerate(PRIORITIES):
    rr = 7 + i
    ws7.write_string(rr, 0, PRIO_LABEL[p], c_cell)
    ws7.write_formula(rr, 1, '=COUNTIF(%s,"%s")' % (G, p), c_num, prio_cnt[p])
    ws7.write_formula(rr, 2, "=IFERROR(B%d/$B$11,0)" % (rr + 1), c_pct, prio_cnt[p] / total)
ws7.write_string(10, 0, "合计", c_total)
ws7.write_formula(10, 1, "=SUM(B8:B10)", c_total, total)
ws7.write_formula(10, 2, "=IFERROR(B11/$B$11,0)", c_pct, 1.0)

# 现状分布
ws7.merge_range(12, 0, 12, 2, "2. 实现现状分布", c_section)
ws7.set_row(12, 24)
for c, h in enumerate(["现状", "数量", "占比"]):
    ws7.write_string(13, c, h, c_head)
for i, s in enumerate(STATUSES):
    rr = 14 + i
    ws7.write_string(rr, 0, s, c_cell)
    ws7.write_formula(rr, 1, '=COUNTIF(%s,"%s")' % (H, s), c_num, status_cnt[s])
    ws7.write_formula(rr, 2, "=IFERROR(B%d/$B$18,0)" % (rr + 1), c_pct, status_cnt[s] / total)
ws7.write_string(17, 0, "合计", c_total)
ws7.write_formula(17, 1, "=SUM(B15:B17)", c_total, total)
ws7.write_formula(17, 2, "=IFERROR(B18/$B$18,0)", c_pct, 1.0)

# 模块 × 优先级
ws7.merge_range(19, 0, 19, 4, "3. 一级模块 × 优先级", c_section)
ws7.set_row(19, 24)
for c, h in enumerate(["一级模块", "P0", "P1", "P2", "合计"]):
    ws7.write_string(20, c, h, c_head)
mod_start = 21
for i, m in enumerate(MODULES):
    rr = mod_start + i
    ws7.write_string(rr, 0, m, c_cell)
    for j, p in enumerate(PRIORITIES):
        ws7.write_formula(rr, 1 + j, '=COUNTIFS($B$3:$B$%d,$A%d,$G$3:$G$%d,"%s")' % (last3, rr + 1, last3, p),
                          c_num, sum(1 for r in REQ_ROWS if r[1] == m and r[6] == p))
    ws7.write_formula(rr, 4, "=SUM(B%d:D%d)" % (rr + 1, rr + 1), c_total, module_cnt[m])
mod_end = mod_start + len(MODULES) - 1
rr = mod_end + 1
ws7.write_string(rr, 0, "合计", c_total)
for j in range(1, 5):
    col = chr(ord("A") + j)
    ws7.write_formula(rr, j, "=SUM(%s%d:%s%d)" % (col, mod_start + 1, col, mod_end + 1), c_total,
                      total if j == 4 else prio_cnt[PRIORITIES[j - 1]])

# 优先级 × 现状
base = rr + 3
ws7.merge_range(base, 0, base, 4, "4. 优先级 × 实现现状", c_section)
ws7.set_row(base, 24)
for c, h in enumerate(["优先级", "已实现", "部分实现", "未实现", "合计"]):
    ws7.write_string(base + 1, c, h, c_head)
for i, p in enumerate(PRIORITIES):
    r0 = base + 2 + i
    ws7.write_string(r0, 0, p, fills[p])
    for j, s in enumerate(STATUSES):
        ws7.write_formula(r0, 1 + j, '=COUNTIFS(%s,"%s",%s,"%s")' % (G, p, H, s), c_num,
                          sum(1 for r in REQ_ROWS if r[6] == p and r[7] == s))
    ws7.write_formula(r0, 4, "=SUM(B%d:D%d)" % (r0 + 1, r0 + 1), c_total, prio_cnt[p])
rt = base + 5
ws7.write_string(rt, 0, "合计", c_total)
for j, s in enumerate(STATUSES):
    col = chr(ord("A") + j + 1)
    ws7.write_formula(rt, j + 1, "=SUM(%s%d:%s%d)" % (col, base + 3, col, base + 5), c_total, status_cnt[s])
ws7.write_formula(rt, 4, "=SUM(E%d:E%d)" % (base + 3, base + 5), c_total, total)

# 结论行
ws7.merge_range(rt + 2, 0, rt + 2, 7, "解读：P0 需求中仍存在未实现/部分实现项（罚款自动计算、root 初始化、准入校验等），是首个迭代必须收敛的缺口。", c_note)
ws7.set_row(rt + 2, 24)
ws7.set_landscape(); ws7.set_paper(9); ws7.fit_to_pages(1, 0)
ws7.set_margins(0.35, 0.35, 0.45, 0.45)

wb.close()

# ---------------- Markdown ----------------
def md_table(headers, rows):
    out = ["| " + " | ".join(headers) + " |", "|" + "|".join(["---"] * len(headers)) + "|"]
    for r in rows:
        out.append("| " + " | ".join(str(x).replace("|", "\\|") for x in r) + " |")
    return "\n".join(out)

md = []
md.append("# 图书借阅管理系统 需求分析表\n")
md.append("> 版本 v1.0 ｜ 编制日期 2026-11-28 ｜ 分析对象：Libriary-Manage-System  \n")
md.append("> 口径：P0 核心（必须有）/ P1 重要（应该做）/ P2 可选（锦上添花）；现状分已实现 / 部分实现 / 未实现。\n")
md.append("\n## 1. 角色与界面\n")
md.append(md_table(["角色编号", "角色名称", "系统判定条件", "核心职责", "界面数", "界面编号", "说明"],
                   [(r[0], r[1], r[2], r[3], r[4], r[5], r[6]) for r in ROLE_ROWS]))
md.append("\n\n## 2. 界面清单\n")
md.append(md_table(["编号", "角色", "界面", "文件", "菜单入口", "核心操作", "主要接口"],
                   [(r[0], r[1], r[2], r[3], r[4], r[5], r[6]) for r in SCREEN_ROWS]))
md.append("\n\n## 3. 功能需求\n")
md.append(md_table(["编号", "一级模块", "二级功能", "需求描述", "角色", "界面", "优先级", "现状", "验收标准", "涉及表"],
                   REQ_ROWS))
md.append("\n\n## 4. 业务规则\n")
md.append(md_table(["编号", "规则", "内容", "实现位置", "状态"], RULE_ROWS))
md.append("\n\n## 5. 数据库表\n")
md.append(md_table(["编号", "表名", "中文名", "用途", "主键", "关键字段", "外键关系", "预估量"], TABLE_ROWS))
md.append("\n\n## 6. 非功能需求\n")
md.append(md_table(["编号", "类别", "需求", "验收指标", "优先级"], NFR_ROWS))
md.append("\n\n## 7. 统计汇总\n")
md.append(md_table(["指标", "数值"], [
    ("总需求数", total), ("P0 核心", prio_cnt["P0"]), ("P1 重要", prio_cnt["P1"]), ("P2 可选", prio_cnt["P2"]),
    ("已实现", status_cnt["已实现"]), ("部分实现", status_cnt["部分实现"]), ("未实现", status_cnt["未实现"]),
    ("完成率", "%.1f%%" % (status_cnt["已实现"] / total * 100)),
]))
md.append("\n\n### 模块 × 优先级\n")
mrows = []
for m in MODULES:
    mrows.append((m, sum(1 for r in REQ_ROWS if r[1] == m and r[6] == "P0"),
                  sum(1 for r in REQ_ROWS if r[1] == m and r[6] == "P1"),
                  sum(1 for r in REQ_ROWS if r[1] == m and r[6] == "P2"), module_cnt[m]))
mrows.append(("合计", prio_cnt["P0"], prio_cnt["P1"], prio_cnt["P2"], total))
md.append(md_table(["一级模块", "P0", "P1", "P2", "合计"], mrows))
md.append("\n\n### 优先级 × 现状\n")
prows = []
for p in PRIORITIES:
    prows.append((p, sum(1 for r in REQ_ROWS if r[6] == p and r[7] == "已实现"),
                  sum(1 for r in REQ_ROWS if r[6] == p and r[7] == "部分实现"),
                  sum(1 for r in REQ_ROWS if r[6] == p and r[7] == "未实现"), prio_cnt[p]))
prows.append(("合计", status_cnt["已实现"], status_cnt["部分实现"], status_cnt["未实现"], total))
md.append(md_table(["优先级", "已实现", "部分实现", "未实现", "合计"], prows))
md.append("\n\n## 8. 硬性约束核对\n")
md.append(md_table(["约束", "要求", "本系统", "结论"], [
    ("角色数量", "≥2", "3 个业务角色", "满足"),
    ("每角色界面", "≥3", "8 / 8 / 3", "满足"),
    ("数据库表", "≥5", "9 张", "满足"),
]))
md.append("\n\n> 说明：完整分析见 docs/需求分析报告.md；本表可直接作为开发排期与验收清单。\n")

OUT_MD.write_text("\n".join(md), encoding="utf-8")

print("OK", OUT_XLSX, OUT_XLSX.stat().st_size, OUT_MD, OUT_MD.stat().st_size)
print("counts", total, dict(prio_cnt), dict(status_cnt))
