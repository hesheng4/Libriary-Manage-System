package dao;

import database.DatabaseConnection;
import model.BorrowRecord;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * M3 借阅数据访问：事务内加锁读取与借阅记录查询。
 *
 * 注意：借阅/归还的库存变化由数据库触发器负责，本类绝不能手动更新
 * books.available_copies，否则会与触发器重复扣减/增加。
 */
public class CirculationDAO {
    public static final String STATUS_BORROWED = "借阅中";
    public static final String STATUS_RETURNED = "已归还";

    public static class PageData {
        private final List<BorrowRecord> items;
        private final long total;

        public PageData(List<BorrowRecord> items, long total) {
            this.items = items;
            this.total = total;
        }

        public List<BorrowRecord> getItems() {
            return items;
        }

        public long getTotal() {
            return total;
        }
    }

    public static class UserState {
        public final long accountId;
        public final String username;
        public final boolean enabled;
        public final boolean blacklisted;
        public final String blacklistReason;
        public final int borrowLimit;

        UserState(long accountId, String username, boolean enabled, boolean blacklisted,
                  String blacklistReason, int borrowLimit) {
            this.accountId = accountId;
            this.username = username;
            this.enabled = enabled;
            this.blacklisted = blacklisted;
            this.blacklistReason = blacklistReason;
            this.borrowLimit = borrowLimit;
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

    public static class RecordState {
        public final int recordId;
        public final long accountId;
        public final int bookId;
        public final String status;
        public final int renewCount;
        public final Date dueDate;

        RecordState(int recordId, long accountId, int bookId, String status,
                    int renewCount, Date dueDate) {
            this.recordId = recordId;
            this.accountId = accountId;
            this.bookId = bookId;
            this.status = status;
            this.renewCount = renewCount;
            this.dueDate = dueDate;
        }
    }

    /** 事务内锁定用户行，用于借阅上限/黑名单/罚款校验串行化。 */
    public UserState lockUser(Connection conn, long accountId) throws SQLException {
        String sql = "SELECT account_id, username, is_enabled, is_blacklisted, " +
                "blacklist_reason, borrow_limit FROM users WHERE account_id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                int limit = rs.getInt("borrow_limit");
                if (rs.wasNull()) limit = 5;
                return new UserState(accountId, rs.getString("username"),
                        rs.getBoolean("is_enabled"), rs.getBoolean("is_blacklisted"),
                        rs.getString("blacklist_reason"), limit);
            }
        }
    }

    public BigDecimal unpaidFineTotal(Connection conn, long accountId) throws SQLException {
        String sql = "SELECT COALESCE(SUM(fine_amount), 0) AS total FROM fine_records " +
                "WHERE account_id = ? AND pay_status = '未缴纳'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getBigDecimal("total") : BigDecimal.ZERO;
            }
        }
    }

    public int activeBorrowCount(Connection conn, long accountId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM borrow_records WHERE account_id = ? AND status = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.setString(2, STATUS_BORROWED);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** 借阅成功后，把该用户这本书的已通知预约标记为已完成。 */
    public boolean completeNotifiedReservation(Connection conn, long accountId, int bookId)
            throws SQLException {
        String sql = "UPDATE reservations SET status = '已完成' " +
                "WHERE account_id = ? AND book_id = ? AND status IN ('已通知', '可借阅')";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.setInt(2, bookId);
            return ps.executeUpdate() > 0;
        }
    }

    public boolean hasActiveBorrow(Connection conn, long accountId, int bookId) throws SQLException {
        String sql = "SELECT 1 FROM borrow_records WHERE account_id = ? AND book_id = ? " +
                "AND status = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.setInt(2, bookId);
            ps.setString(3, STATUS_BORROWED);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** 事务内锁定图书行，防止并发超卖。 */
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

    /** 插入借阅记录，库存 -1 由 trg_decrease_available 触发器完成。 */
    public int insertBorrow(Connection conn, long accountId, int bookId) throws SQLException {
        String sql = "INSERT INTO borrow_records " +
                "(account_id, book_id, borrow_date, due_date, status, renew_count, fine_amount) " +
                "VALUES (?, ?, CURDATE(), DATE_ADD(CURDATE(), INTERVAL 31 DAY), ?, 0, 0.00)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, accountId);
            ps.setInt(2, bookId);
            ps.setString(3, STATUS_BORROWED);
            if (ps.executeUpdate() == 0) {
                throw new SQLException("插入借阅记录失败");
            }
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) return keys.getInt(1);
            }
            throw new SQLException("未获得借阅记录 ID");
        }
    }

    /** 事务内锁定借阅记录。 */
    public RecordState lockRecord(Connection conn, int recordId) throws SQLException {
        String sql = "SELECT record_id, account_id, book_id, status, renew_count, due_date " +
                "FROM borrow_records WHERE record_id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, recordId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new RecordState(rs.getInt("record_id"), rs.getLong("account_id"),
                        rs.getInt("book_id"), rs.getString("status"), rs.getInt("renew_count"),
                        rs.getDate("due_date"));
            }
        }
    }

    /** 归还，库存 +1、罚款计算与罚款记录由数据库触发器完成。 */
    public boolean markReturned(Connection conn, int recordId) throws SQLException {
        String sql = "UPDATE borrow_records SET return_date = CURDATE(), status = ? " +
                "WHERE record_id = ? AND status = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, STATUS_RETURNED);
            ps.setInt(2, recordId);
            ps.setString(3, STATUS_BORROWED);
            return ps.executeUpdate() > 0;
        }
    }

    public boolean renew(Connection conn, int recordId) throws SQLException {
        String sql = "UPDATE borrow_records SET due_date = DATE_ADD(due_date, INTERVAL 31 DAY), " +
                "renew_count = renew_count + 1 " +
                "WHERE record_id = ? AND status = ? AND renew_count < 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, recordId);
            ps.setString(2, STATUS_BORROWED);
            return ps.executeUpdate() > 0;
        }
    }

    public BorrowRecord findById(int recordId) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            return findById(conn, recordId);
        }
    }

    public BorrowRecord findById(Connection conn, int recordId) throws SQLException {
        String sql = "SELECT br.*, b.title AS book_title, u.username AS account_name " +
                "FROM borrow_records br " +
                "LEFT JOIN books b ON br.book_id = b.book_id " +
                "LEFT JOIN users u ON br.account_id = u.account_id " +
                "WHERE br.record_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, recordId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapRecord(rs) : null;
            }
        }
    }

    public PageData findMine(long accountId, String dbStatus, int page, int size) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE br.account_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(accountId);
        if (dbStatus != null) {
            where.append(" AND br.status = ?");
            params.add(dbStatus);
        }
        return findPage(where.toString(), params, page, size);
    }

    public PageData findAll(Long accountId, String dbStatus, boolean overdue,
                            int page, int size) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> params = new ArrayList<>();
        if (accountId != null) {
            where.append(" AND br.account_id = ?");
            params.add(accountId);
        }
        if (dbStatus != null) {
            where.append(" AND br.status = ?");
            params.add(dbStatus);
        }
        if (overdue) {
            where.append(" AND br.status = ? AND br.due_date < CURDATE()");
            params.add(STATUS_BORROWED);
        }
        return findPage(where.toString(), params, page, size);
    }

    private PageData findPage(String where, List<Object> params, int page, int size)
            throws SQLException {
        int safePage = Math.max(1, Math.min(page, 1_000_000));
        int safeSize = Math.max(1, Math.min(size, 100));
        long offsetLong = (long) (safePage - 1) * safeSize;
        int offset = offsetLong > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) offsetLong;

        try (Connection conn = DatabaseConnection.getConnection()) {
            long total;
            String countSql = "SELECT COUNT(*) FROM borrow_records br" + where;
            try (PreparedStatement ps = conn.prepareStatement(countSql)) {
                bind(ps, params, 1);
                try (ResultSet rs = ps.executeQuery()) {
                    total = rs.next() ? rs.getLong(1) : 0L;
                }
            }

            List<BorrowRecord> items = new ArrayList<>();
            String sql = "SELECT br.*, b.title AS book_title, u.username AS account_name " +
                    "FROM borrow_records br " +
                    "LEFT JOIN books b ON br.book_id = b.book_id " +
                    "LEFT JOIN users u ON br.account_id = u.account_id " + where +
                    " ORDER BY br.record_id DESC LIMIT ? OFFSET ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                int index = bind(ps, params, 1);
                ps.setInt(index++, safeSize);
                ps.setInt(index, offset);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) items.add(mapRecord(rs));
                }
            }
            return new PageData(items, total);
        }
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

    private static BorrowRecord mapRecord(ResultSet rs) throws SQLException {
        BorrowRecord record = new BorrowRecord();
        record.setRecordId(rs.getInt("record_id"));
        record.setAccountId(rs.getLong("account_id"));
        record.setBookId(rs.getInt("book_id"));
        record.setBookTitle(rs.getString("book_title"));
        record.setBorrowDate(rs.getDate("borrow_date"));
        record.setDueDate(rs.getDate("due_date"));
        record.setReturnDate(rs.getDate("return_date"));
        record.setStatus(rs.getString("status"));
        record.setRenewCount(rs.getInt("renew_count"));
        record.setFineAmount(rs.getDouble("fine_amount"));
        try {
            record.setAccountName(rs.getString("account_name"));
        } catch (SQLException ignored) {
            // 某些查询没有用户名字段
        }
        return record;
    }
}
