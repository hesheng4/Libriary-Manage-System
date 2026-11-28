package service;

import dao.CirculationDAO;
import database.DatabaseConnection;
import model.BorrowRecord;
import util.AppLogger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Date;
import java.time.LocalDate;
import java.util.logging.Logger;

/**
 * M3 借阅业务：事务内完成校验与状态变更。
 *
 * 库存增减完全交给数据库触发器（trg_decrease_available /
 * trg_increase_available），此处不得再 UPDATE available_copies。
 */
public class CirculationService {
    private static final Logger LOGGER = AppLogger.getLogger(CirculationService.class);
    private final CirculationDAO dao = new CirculationDAO();

    public static class BorrowException extends Exception {
        private final int status;
        private final String code;

        public BorrowException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public int getStatus() {
            return status;
        }

        public String getCode() {
            return code;
        }
    }

    public BorrowRecord borrow(long accountId, int bookId) throws BorrowException {
        Connection conn = null;
        try {
            conn = DatabaseConnection.getConnection();
            conn.setAutoCommit(false);

            CirculationDAO.UserState user = dao.lockUser(conn, accountId);
            if (user == null) {
                throw new BorrowException(404, "NOT_FOUND", "用户不存在");
            }
            if (!user.enabled) {
                throw new BorrowException(403, "FORBIDDEN", "账号未启用，不能借阅");
            }
            if (user.blacklisted) {
                String reason = user.blacklistReason == null || user.blacklistReason.isBlank()
                        ? "" : "：" + user.blacklistReason;
                throw new BorrowException(409, "BLACKLISTED", "用户在黑名单中" + reason);
            }

            BigDecimal unpaid = dao.unpaidFineTotal(conn, accountId);
            if (unpaid != null && unpaid.compareTo(BigDecimal.ZERO) > 0) {
                throw new BorrowException(409, "OUTSTANDING_FINE",
                        "存在未缴纳罚款（" + unpaid.setScale(2, RoundingMode.HALF_UP) + " 元），请先缴清");
            }

            int active = dao.activeBorrowCount(conn, accountId);
            if (active >= user.borrowLimit) {
                throw new BorrowException(409, "BORROW_LIMIT",
                        "已达到借阅上限（" + user.borrowLimit + " 本）");
            }

            CirculationDAO.BookState book = dao.lockBook(conn, bookId);
            if (book == null) {
                throw new BorrowException(404, "NOT_FOUND", "图书不存在");
            }
            if (book.availableCopies <= 0) {
                throw new BorrowException(409, "BOOK_UNAVAILABLE", "图书暂无可借库存");
            }
            if (dao.hasActiveBorrow(conn, accountId, bookId)) {
                throw new BorrowException(409, "ALREADY_BORROWED", "同一本书不能重复借阅");
            }

            int recordId = dao.insertBorrow(conn, accountId, bookId);
            // 如果借阅者之前已被通知预约到书，借阅成功即完成预约。
            dao.completeNotifiedReservation(conn, accountId, bookId);
            BorrowRecord fresh = dao.findById(conn, recordId);
            if (fresh == null) {
                throw new BorrowException(500, "INTERNAL_ERROR", "借阅记录创建后查询失败");
            }
            conn.commit();
            return fresh;
        } catch (BorrowException e) {
            rollback(conn);
            throw e;
        } catch (SQLException e) {
            rollback(conn);
            LOGGER.warning("借阅事务失败: " + e.getMessage());
            throw new BorrowException(500, "INTERNAL_ERROR", "借阅失败，请稍后重试");
        } finally {
            close(conn);
        }
    }

    public BorrowRecord returnBook(int recordId, long actorAccountId, boolean admin)
            throws BorrowException {
        Connection conn = null;
        try {
            conn = DatabaseConnection.getConnection();
            conn.setAutoCommit(false);

            CirculationDAO.RecordState record = dao.lockRecord(conn, recordId);
            if (record == null) {
                throw new BorrowException(404, "NOT_FOUND", "借阅记录不存在");
            }
            if (!admin && record.accountId != actorAccountId) {
                throw new BorrowException(403, "FORBIDDEN", "只能归还本人的借阅记录");
            }
            if (!CirculationDAO.STATUS_BORROWED.equals(record.status)) {
                throw new BorrowException(409, "INVALID_STATUS", "该借阅记录已归还，不能重复归还");
            }
            if (!dao.markReturned(conn, recordId)) {
                throw new BorrowException(409, "INVALID_STATUS", "当前状态不可归还");
            }
            BorrowRecord fresh = dao.findById(conn, recordId);
            if (fresh == null) {
                throw new BorrowException(500, "INTERNAL_ERROR", "归还后查询借阅记录失败");
            }
            conn.commit();
            return fresh;
        } catch (BorrowException e) {
            rollback(conn);
            throw e;
        } catch (SQLException e) {
            rollback(conn);
            LOGGER.warning("归还事务失败: " + e.getMessage());
            throw new BorrowException(500, "INTERNAL_ERROR", "归还失败，请稍后重试");
        } finally {
            close(conn);
        }
    }

    public BorrowRecord renewBook(int recordId, long actorAccountId) throws BorrowException {
        Connection conn = null;
        try {
            conn = DatabaseConnection.getConnection();
            conn.setAutoCommit(false);

            CirculationDAO.RecordState record = dao.lockRecord(conn, recordId);
            if (record == null) {
                throw new BorrowException(404, "NOT_FOUND", "借阅记录不存在");
            }
            if (record.accountId != actorAccountId) {
                throw new BorrowException(403, "FORBIDDEN", "只能续借本人的借阅记录");
            }
            if (!CirculationDAO.STATUS_BORROWED.equals(record.status)) {
                throw new BorrowException(409, "INVALID_STATUS", "该借阅记录已归还，不能续借");
            }
            if (isOverdue(record.dueDate)) {
                throw new BorrowException(409, "OVERDUE", "图书已逾期，不能续借，请先归还");
            }
            if (record.renewCount >= 1) {
                throw new BorrowException(409, "RENEW_LIMIT", "每本书只能续借一次");
            }
            if (!dao.renew(conn, recordId)) {
                throw new BorrowException(409, "INVALID_STATUS", "当前状态不可续借");
            }
            BorrowRecord fresh = dao.findById(conn, recordId);
            if (fresh == null) {
                throw new BorrowException(500, "INTERNAL_ERROR", "续借后查询借阅记录失败");
            }
            conn.commit();
            return fresh;
        } catch (BorrowException e) {
            rollback(conn);
            throw e;
        } catch (SQLException e) {
            rollback(conn);
            LOGGER.warning("续借事务失败: " + e.getMessage());
            throw new BorrowException(500, "INTERNAL_ERROR", "续借失败，请稍后重试");
        } finally {
            close(conn);
        }
    }

    private static boolean isOverdue(Date dueDate) {
        return dueDate != null && dueDate.toLocalDate().isBefore(LocalDate.now());
    }

    private static void rollback(Connection conn) {
        if (conn == null) return;
        try {
            conn.rollback();
        } catch (SQLException e) {
            LOGGER.warning("回滚失败: " + e.getMessage());
        }
    }

    private static void close(Connection conn) {
        if (conn == null) return;
        try {
            conn.setAutoCommit(true);
        } catch (SQLException ignored) {
        }
        try {
            conn.close();
        } catch (SQLException e) {
            LOGGER.warning("关闭连接失败: " + e.getMessage());
        }
    }
}
