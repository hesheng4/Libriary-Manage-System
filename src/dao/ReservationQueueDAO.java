package dao;

import database.DatabaseConnection;
import model.Reservation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * M4 预约队列数据访问：加锁创建预约、状态筛选与分页查询。
 *
 * 预约通知由数据库触发器 trg_notify_reservation 在库存从 0 变为正数时完成，
 * M4 服务只在取消/列表时处理过期状态，不重复通知队首。
 */
public class ReservationQueueDAO {
    public static final String STATUS_WAITING = "等待中";
    public static final String STATUS_NOTIFIED = "已通知";
    public static final String STATUS_LEGACY_NOTIFIED = "可借阅";
    public static final String STATUS_CANCELLED = "已取消";
    public static final String STATUS_COMPLETED = "已完成";

    public static class PageData {
        private final List<Reservation> items;
        private final long total;

        public PageData(List<Reservation> items, long total) {
            this.items = items;
            this.total = total;
        }

        public List<Reservation> getItems() {
            return items;
        }

        public long getTotal() {
            return total;
        }
    }

    public static class BookState {
        public final int bookId;
        public final String title;
        public final int totalCopies;
        public final int availableCopies;

        BookState(int bookId, String title, int totalCopies, int availableCopies) {
            this.bookId = bookId;
            this.title = title;
            this.totalCopies = totalCopies;
            this.availableCopies = availableCopies;
        }
    }

    public BookState lockBook(Connection conn, int bookId) throws SQLException {
        String sql = "SELECT book_id, title, total_copies, available_copies " +
                "FROM books WHERE book_id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, bookId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new BookState(rs.getInt("book_id"), rs.getString("title"),
                        rs.getInt("total_copies"), rs.getInt("available_copies"));
            }
        }
    }

    public boolean hasActiveReservation(Connection conn, long accountId, int bookId)
            throws SQLException {
        String sql = "SELECT 1 FROM reservations WHERE account_id = ? AND book_id = ? " +
                "AND status IN (?, ?, ?) LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.setInt(2, bookId);
            ps.setString(3, STATUS_WAITING);
            ps.setString(4, STATUS_NOTIFIED);
            ps.setString(5, STATUS_LEGACY_NOTIFIED);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public int insert(Connection conn, long accountId, int bookId) throws SQLException {
        String sql = "INSERT INTO reservations (account_id, book_id, reservation_date, status) " +
                "VALUES (?, ?, NOW(), ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, accountId);
            ps.setInt(2, bookId);
            ps.setString(3, STATUS_WAITING);
            if (ps.executeUpdate() == 0) throw new SQLException("创建预约失败");
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) return keys.getInt(1);
            }
            throw new SQLException("未获得预约 ID");
        }
    }

    public Reservation lockById(Connection conn, int reservationId) throws SQLException {
        String sql = "SELECT * FROM reservations WHERE reservation_id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, reservationId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapReservation(rs) : null;
            }
        }
    }

    public boolean cancel(Connection conn, int reservationId, long accountId)
            throws SQLException {
        String sql = "UPDATE reservations SET status = ? WHERE reservation_id = ? " +
                "AND account_id = ? AND status IN (?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, STATUS_CANCELLED);
            ps.setInt(2, reservationId);
            ps.setLong(3, accountId);
            ps.setString(4, STATUS_WAITING);
            ps.setString(5, STATUS_NOTIFIED);
            ps.setString(6, STATUS_LEGACY_NOTIFIED);
            return ps.executeUpdate() > 0;
        }
    }

    public int expireOverdue(Connection conn) throws SQLException {
        String sql = "UPDATE reservations SET status = ? WHERE status IN (?, ?) " +
                "AND expire_date IS NOT NULL AND expire_date < NOW()";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, STATUS_CANCELLED);
            ps.setString(2, STATUS_NOTIFIED);
            ps.setString(3, STATUS_LEGACY_NOTIFIED);
            return ps.executeUpdate();
        }
    }

    public int expireOverdue() throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            return expireOverdue(conn);
        }
    }

    public Reservation findById(int reservationId) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            return findById(conn, reservationId);
        }
    }

    public Reservation findById(Connection conn, int reservationId) throws SQLException {
        String sql = baseSelect() + " WHERE r.reservation_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, STATUS_WAITING);
            ps.setInt(2, reservationId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapReservation(rs) : null;
            }
        }
    }

    public PageData findMine(long accountId, String apiStatus, Integer bookId,
                             int page, int size) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE r.account_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(accountId);
        appendStatus(where, params, apiStatus);
        if (bookId != null) {
            where.append(" AND r.book_id = ?");
            params.add(bookId);
        }
        return findPage(where.toString(), params, page, size);
    }

    public PageData findAll(Long accountId, String apiStatus, int page, int size)
            throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> params = new ArrayList<>();
        if (accountId != null) {
            where.append(" AND r.account_id = ?");
            params.add(accountId);
        }
        appendStatus(where, params, apiStatus);
        return findPage(where.toString(), params, page, size);
    }

    private static void appendStatus(StringBuilder where, List<Object> params, String apiStatus) {
        if (apiStatus == null || "ALL".equals(apiStatus)) return;
        if ("WAITING".equals(apiStatus)) {
            where.append(" AND r.status = ?");
            params.add(STATUS_WAITING);
        } else if ("NOTIFIED".equals(apiStatus)) {
            where.append(" AND r.status IN (?, ?)");
            params.add(STATUS_NOTIFIED);
            params.add(STATUS_LEGACY_NOTIFIED);
        } else if ("ACTIVE".equals(apiStatus)) {
            where.append(" AND r.status IN (?, ?, ?)");
            params.add(STATUS_WAITING);
            params.add(STATUS_NOTIFIED);
            params.add(STATUS_LEGACY_NOTIFIED);
        } else if ("CANCELLED".equals(apiStatus)) {
            where.append(" AND r.status = ?");
            params.add(STATUS_CANCELLED);
        } else if ("COMPLETED".equals(apiStatus)) {
            where.append(" AND r.status = ?");
            params.add(STATUS_COMPLETED);
        }
    }

    private PageData findPage(String where, List<Object> params, int page, int size)
            throws SQLException {
        int safePage = Math.max(1, Math.min(page, 1_000_000));
        int safeSize = Math.max(1, Math.min(size, 100));
        long offsetLong = (long) (safePage - 1) * safeSize;
        int offset = offsetLong > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) offsetLong;

        try (Connection conn = DatabaseConnection.getConnection()) {
            long total;
            String countSql = "SELECT COUNT(*) FROM reservations r" + where;
            try (PreparedStatement ps = conn.prepareStatement(countSql)) {
                bind(ps, params, 1);
                try (ResultSet rs = ps.executeQuery()) {
                    total = rs.next() ? rs.getLong(1) : 0L;
                }
            }

            List<Reservation> items = new ArrayList<>();
            String sql = baseSelect() + where + " ORDER BY r.reservation_id DESC LIMIT ? OFFSET ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, STATUS_WAITING);
                int index = bind(ps, params, 2);
                ps.setInt(index++, safeSize);
                ps.setInt(index, offset);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) items.add(mapReservation(rs));
                }
            }
            return new PageData(items, total);
        }
    }

    private static String baseSelect() {
        return "SELECT r.*, b.title AS book_title, u.username AS username, " +
                "(SELECT COUNT(*) FROM reservations r2 WHERE r2.book_id = r.book_id " +
                " AND r2.status = ? AND (r2.reservation_date < r.reservation_date " +
                " OR (r2.reservation_date = r.reservation_date AND r2.reservation_id <= r.reservation_id))) " +
                "AS queue_position " +
                "FROM reservations r LEFT JOIN books b ON r.book_id = b.book_id " +
                "LEFT JOIN users u ON r.account_id = u.account_id";
    }

    private static int bind(PreparedStatement ps, List<Object> params, int start)
            throws SQLException {
        int index = start;
        for (Object value : params) {
            if (value instanceof Long) {
                ps.setLong(index, (Long) value);
            } else if (value instanceof Integer) {
                ps.setInt(index, (Integer) value);
            } else {
                ps.setString(index, String.valueOf(value));
            }
            index++;
        }
        return index;
    }

    private static Reservation mapReservation(ResultSet rs) throws SQLException {
        Reservation r = new Reservation();
        r.setReservationId(rs.getInt("reservation_id"));
        r.setAccountId(rs.getLong("account_id"));
        r.setBookId(rs.getInt("book_id"));
        r.setReservationDate(rs.getTimestamp("reservation_date"));
        r.setStatus(rs.getString("status"));
        r.setNotifyDate(rs.getTimestamp("notify_date"));
        r.setExpireDate(rs.getTimestamp("expire_date"));
        try {
            r.setBookTitle(rs.getString("book_title"));
        } catch (SQLException ignored) {
            // 加锁查询没有联表字段
        }
        try {
            r.setUsername(rs.getString("username"));
        } catch (SQLException ignored) {
            // 加锁查询没有联表字段
        }
        try {
            int position = rs.getInt("queue_position");
            if (!rs.wasNull()) r.setQueuePosition(position);
        } catch (SQLException ignored) {
            // count/加锁查询没有队列位置
        }
        return r;
    }
}
