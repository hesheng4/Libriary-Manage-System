package dao;

import database.DatabaseConnection;
import model.Book;
import util.AppLogger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * M2 图书目录查询与写入。分页、组合检索、ISBN 查重和删除守卫都集中在这里，
 * 原有 BookDAO 保留给旧 JSP 使用。
 */
public class CatalogDAO {
    private static final Logger LOGGER = AppLogger.getLogger(CatalogDAO.class);

    public static class PageData {
        private final List<Book> items;
        private final long total;

        public PageData(List<Book> items, long total) {
            this.items = items;
            this.total = total;
        }

        public List<Book> getItems() { return items; }
        public long getTotal() { return total; }
    }

    public PageData findBooks(String keyword, String title, String author, String publisher,
                              String isbn, Integer categoryId, int page, int size, String sort) {
        Where where = buildWhere(keyword, title, author, publisher, isbn, categoryId);
        long total = count(where);
        List<Book> items = new ArrayList<>();
        if (total == 0) return new PageData(items, 0);

        String sql = "SELECT b.*, c.category_name FROM books b " +
                "LEFT JOIN categories c ON b.category_id = c.category_id" + where.sql +
                " ORDER BY " + orderBy(sort) + " LIMIT ? OFFSET ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            int index = bind(pstmt, where.params, 1);
            pstmt.setInt(index++, size);
            pstmt.setInt(index, (page - 1) * size);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) items.add(mapBook(rs));
            }
        } catch (SQLException e) {
            LOGGER.warning("分页查询图书失败: " + e.getMessage());
        }
        return new PageData(items, total);
    }

    public Book findById(int bookId) {
        String sql = "SELECT b.*, c.category_name FROM books b " +
                "LEFT JOIN categories c ON b.category_id = c.category_id WHERE b.book_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, bookId);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) return mapBook(rs);
            }
        } catch (SQLException e) {
            LOGGER.warning("查询图书详情失败: " + e.getMessage());
        }
        return null;
    }

    public boolean isbnExists(String isbn, Integer excludeBookId) {
        if (isbn == null || isbn.isBlank()) return false;
        String sql = "SELECT COUNT(*) FROM books WHERE isbn = ?" +
                (excludeBookId == null ? "" : " AND book_id <> ?");
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, isbn);
            if (excludeBookId != null) pstmt.setInt(2, excludeBookId);
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        } catch (SQLException e) {
            LOGGER.warning("ISBN 查重失败: " + e.getMessage());
            return true;
        }
    }

    public Integer insert(Book book) {
        String sql = "INSERT INTO books (title, author, isbn, category_id, total_copies, " +
                "available_copies, publisher, publish_date, add_date) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            pstmt.setString(1, book.getTitle());
            pstmt.setString(2, book.getAuthor());
            pstmt.setString(3, book.getIsbn());
            setNullableInt(pstmt, 4, book.getCategoryId());
            pstmt.setInt(5, book.getTotalCopies());
            pstmt.setInt(6, book.getAvailableCopies());
            pstmt.setString(7, book.getPublisher());
            pstmt.setString(8, book.getPublishDate());
            pstmt.setString(9, book.getAddDate());
            if (pstmt.executeUpdate() == 0) return null;
            try (ResultSet keys = pstmt.getGeneratedKeys()) {
                if (keys.next()) return keys.getInt(1);
            }
        } catch (SQLException e) {
            LOGGER.warning("新增图书失败: " + e.getMessage());
        }
        return null;
    }

    public boolean update(Book book) {
        String sql = "UPDATE books SET title = ?, author = ?, isbn = ?, category_id = ?, " +
                "total_copies = ?, available_copies = ?, publisher = ?, publish_date = ? WHERE book_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, book.getTitle());
            pstmt.setString(2, book.getAuthor());
            pstmt.setString(3, book.getIsbn());
            setNullableInt(pstmt, 4, book.getCategoryId());
            pstmt.setInt(5, book.getTotalCopies());
            pstmt.setInt(6, book.getAvailableCopies());
            pstmt.setString(7, book.getPublisher());
            pstmt.setString(8, book.getPublishDate());
            pstmt.setInt(9, book.getBookId());
            return pstmt.executeUpdate() > 0;
        } catch (SQLException e) {
            LOGGER.warning("更新图书失败: " + e.getMessage());
            return false;
        }
    }

    public boolean delete(int bookId) {
        String sql = "DELETE FROM books WHERE book_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, bookId);
            return pstmt.executeUpdate() > 0;
        } catch (SQLException e) {
            LOGGER.warning("删除图书失败: " + e.getMessage());
            return false;
        }
    }

    public int borrowRecordCount(int bookId) {
        return countByBook("SELECT COUNT(*) FROM borrow_records WHERE book_id = ?", bookId);
    }

    public int currentBorrowedCount(int bookId) {
        return countByBook("SELECT COUNT(*) FROM borrow_records WHERE book_id = ? AND status = N'借阅中'", bookId);
    }

    private int countByBook(String sql, int bookId) {
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, bookId);
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            LOGGER.warning("统计图书借阅失败: " + e.getMessage());
            return 0;
        }
    }

    private long count(Where where) {
        String sql = "SELECT COUNT(*) FROM books b" + where.sql;
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            bind(pstmt, where.params, 1);
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            LOGGER.warning("统计图书失败: " + e.getMessage());
            return 0;
        }
    }

    private Where buildWhere(String keyword, String title, String author, String publisher,
                             String isbn, Integer categoryId) {
        StringBuilder sql = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        String cleanKeyword = trimToNull(keyword);
        if (cleanKeyword != null) {
            String pattern = "%" + cleanKeyword + "%";
            sql.append(" AND (b.title LIKE ? OR b.author LIKE ? OR b.isbn LIKE ? OR b.publisher LIKE ?)");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        appendLike(sql, params, "b.title", title);
        appendLike(sql, params, "b.author", author);
        appendLike(sql, params, "b.publisher", publisher);
        appendLike(sql, params, "b.isbn", isbn);
        if (categoryId != null && categoryId > 0) {
            sql.append(" AND b.category_id = ?");
            params.add(categoryId);
        }
        return new Where(sql.toString(), params);
    }

    private void appendLike(StringBuilder sql, List<Object> params, String column, String value) {
        String clean = trimToNull(value);
        if (clean != null) {
            sql.append(" AND ").append(column).append(" LIKE ?");
            params.add("%" + clean + "%");
        }
    }

    private int bind(PreparedStatement pstmt, List<Object> params, int start) throws SQLException {
        int index = start;
        for (Object param : params) {
            if (param instanceof Integer) pstmt.setInt(index++, (Integer) param);
            else pstmt.setString(index++, String.valueOf(param));
        }
        return index;
    }

    private String orderBy(String sort) {
        if ("title".equalsIgnoreCase(sort)) return "b.title ASC, b.book_id ASC";
        if ("available".equalsIgnoreCase(sort)) return "b.available_copies DESC, b.book_id ASC";
        return "b.add_date DESC, b.book_id DESC";
    }

    private void setNullableInt(PreparedStatement pstmt, int index, Integer value) throws SQLException {
        if (value == null) pstmt.setNull(index, Types.INTEGER);
        else pstmt.setInt(index, value);
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private Book mapBook(ResultSet rs) throws SQLException {
        Book book = new Book();
        book.setBookId(rs.getInt("book_id"));
        book.setTitle(rs.getString("title"));
        book.setAuthor(rs.getString("author"));
        book.setIsbn(rs.getString("isbn"));
        int categoryId = rs.getInt("category_id");
        if (!rs.wasNull()) book.setCategoryId(categoryId);
        book.setCategoryName(rs.getString("category_name"));
        book.setTotalCopies(rs.getInt("total_copies"));
        book.setAvailableCopies(rs.getInt("available_copies"));
        book.setPublisher(rs.getString("publisher"));
        book.setPublishDate(rs.getString("publish_date"));
        book.setAddDate(rs.getString("add_date"));
        return book;
    }

    private static class Where {
        private final String sql;
        private final List<Object> params;

        private Where(String sql, List<Object> params) {
            this.sql = sql;
            this.params = params;
        }
    }
}
