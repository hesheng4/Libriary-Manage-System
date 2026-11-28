package service;

import dao.CirculationDAO;
import dao.ReservationQueueDAO;
import database.DatabaseConnection;
import model.Reservation;
import util.AppLogger;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.logging.Logger;

/**
 * M4 预约业务：创建、取消、分页查询与过期清理。
 */
public class ReservationQueueService {
    private static final Logger LOGGER = AppLogger.getLogger(ReservationQueueService.class);
    private final ReservationQueueDAO dao = new ReservationQueueDAO();
    private final CirculationDAO circulationDao = new CirculationDAO();

    public static class ReservationException extends Exception {
        private final int status;
        private final String code;

        public ReservationException(int status, String code, String message) {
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

    public Reservation create(long accountId, int bookId) throws ReservationException {
        Connection conn = null;
        try {
            conn = DatabaseConnection.getConnection();
            conn.setAutoCommit(false);
            dao.expireOverdue(conn);

            ReservationQueueDAO.BookState book = dao.lockBook(conn, bookId);
            if (book == null) {
                throw new ReservationException(404, "NOT_FOUND", "图书不存在");
            }
            if (circulationDao.hasActiveBorrow(conn, accountId, bookId)) {
                throw new ReservationException(409, "ALREADY_BORROWED", "你正在借阅这本书，无需预约");
            }
            if (book.availableCopies > 0) {
                throw new ReservationException(409, "BOOK_AVAILABLE", "图书有可借副本，请直接借阅");
            }
            if (dao.hasActiveReservation(conn, accountId, bookId)) {
                throw new ReservationException(409, "ALREADY_RESERVED", "你已预约过这本书");
            }

            int reservationId = dao.insert(conn, accountId, bookId);
            Reservation fresh = dao.findById(conn, reservationId);
            if (fresh == null) {
                throw new ReservationException(500, "INTERNAL_ERROR", "预约创建后查询失败");
            }
            conn.commit();
            return fresh;
        } catch (ReservationException e) {
            rollback(conn);
            throw e;
        } catch (SQLException e) {
            rollback(conn);
            LOGGER.warning("创建预约事务失败: " + e.getMessage());
            throw new ReservationException(500, "INTERNAL_ERROR", "预约失败，请稍后重试");
        } finally {
            close(conn);
        }
    }

    public Reservation cancel(int reservationId, long accountId) throws ReservationException {
        Connection conn = null;
        try {
            conn = DatabaseConnection.getConnection();
            conn.setAutoCommit(false);
            dao.expireOverdue(conn);

            Reservation current = dao.lockById(conn, reservationId);
            if (current == null) {
                throw new ReservationException(404, "NOT_FOUND", "预约记录不存在");
            }
            if (current.getAccountId() == null || current.getAccountId() != accountId) {
                throw new ReservationException(403, "FORBIDDEN", "只能取消本人的预约");
            }
            String status = current.getStatus();
            boolean active = ReservationQueueDAO.STATUS_WAITING.equals(status)
                    || ReservationQueueDAO.STATUS_NOTIFIED.equals(status)
                    || ReservationQueueDAO.STATUS_LEGACY_NOTIFIED.equals(status);
            if (!active) {
                throw new ReservationException(409, "INVALID_STATUS", "当前预约状态不可取消");
            }
            if (!dao.cancel(conn, reservationId, accountId)) {
                throw new ReservationException(409, "INVALID_STATUS", "当前预约状态不可取消");
            }
            Reservation fresh = dao.findById(conn, reservationId);
            if (fresh == null) {
                throw new ReservationException(500, "INTERNAL_ERROR", "取消后查询预约失败");
            }
            conn.commit();
            return fresh;
        } catch (ReservationException e) {
            rollback(conn);
            throw e;
        } catch (SQLException e) {
            rollback(conn);
            LOGGER.warning("取消预约事务失败: " + e.getMessage());
            throw new ReservationException(500, "INTERNAL_ERROR", "取消预约失败，请稍后重试");
        } finally {
            close(conn);
        }
    }

    public ReservationQueueDAO.PageData listMine(long accountId, String apiStatus,
                                                  Integer bookId, int page, int size)
            throws ReservationException {
        expireQuietly();
        try {
            return dao.findMine(accountId, apiStatus, bookId, page, size);
        } catch (SQLException e) {
            LOGGER.warning("查询我的预约失败: " + e.getMessage());
            throw new ReservationException(500, "INTERNAL_ERROR", "查询预约失败");
        }
    }

    public ReservationQueueDAO.PageData listAll(Long accountId, String apiStatus,
                                                 int page, int size)
            throws ReservationException {
        expireQuietly();
        try {
            return dao.findAll(accountId, apiStatus, page, size);
        } catch (SQLException e) {
            LOGGER.warning("查询预约列表失败: " + e.getMessage());
            throw new ReservationException(500, "INTERNAL_ERROR", "查询预约失败");
        }
    }

    public Reservation detail(int reservationId, long accountId, boolean admin)
            throws ReservationException {
        expireQuietly();
        try {
            Reservation reservation = dao.findById(reservationId);
            if (reservation == null) {
                throw new ReservationException(404, "NOT_FOUND", "预约记录不存在");
            }
            boolean owner = reservation.getAccountId() != null
                    && reservation.getAccountId() == accountId;
            if (!owner && !admin) {
                throw new ReservationException(403, "FORBIDDEN", "无权查看他人的预约");
            }
            return reservation;
        } catch (SQLException e) {
            LOGGER.warning("查询预约详情失败: " + e.getMessage());
            throw new ReservationException(500, "INTERNAL_ERROR", "查询预约失败");
        }
    }

    private void expireQuietly() {
        try {
            dao.expireOverdue();
        } catch (SQLException e) {
            LOGGER.warning("清理过期预约失败: " + e.getMessage());
        }
    }

    private static void rollback(Connection conn) {
        if (conn == null) return;
        try {
            conn.rollback();
        } catch (SQLException e) {
            LOGGER.warning("回滚预约事务失败: " + e.getMessage());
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
            LOGGER.warning("关闭预约连接失败: " + e.getMessage());
        }
    }
}
