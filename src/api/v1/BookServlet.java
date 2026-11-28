package api.v1;

import dao.CatalogDAO;
import model.Book;
import util.JsonUtil;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M2 图书接口：/api/v1/books/*
 */
@WebServlet(name = "V1BookServlet", urlPatterns = "/api/v1/books/*")
public class BookServlet extends HttpServlet {
    private static final CatalogDAO CATALOG_DAO = new CatalogDAO();
    private static final int MAX_SIZE = 100;

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        String method = request.getMethod();
        if ("GET".equals(method)) {
            handleGet(request, response);
        } else if ("POST".equals(method)) {
            create(request, response);
        } else if ("PATCH".equals(method)) {
            update(request, response);
        } else if ("DELETE".equals(method)) {
            delete(request, response);
        } else if ("OPTIONS".equals(method)) {
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
        } else {
            ApiAuth.fail(response, request, 405, "METHOD_NOT_ALLOWED", "不支持的请求方法");
        }
    }

    private void handleGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String[] parts = segments(request);
        if (parts.length == 0) {
            list(request, response, false);
            return;
        }
        if (parts.length == 1 && "search".equals(parts[0])) {
            list(request, response, true);
            return;
        }
        if (parts.length == 1) {
            Integer bookId = parseId(parts[0]);
            if (bookId == null) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "图书 ID 不合法");
                return;
            }
            Book book = CATALOG_DAO.findById(bookId);
            if (book == null) {
                ApiAuth.fail(response, request, 404, "NOT_FOUND", "图书不存在");
                return;
            }
            Map<String, Object> data = BookView.detail(book,
                    CATALOG_DAO.borrowRecordCount(bookId), CATALOG_DAO.currentBorrowedCount(bookId));
            ApiResponse.sendSuccess(response, "图书详情", data, ApiResponse.traceId(request));
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void list(HttpServletRequest request, HttpServletResponse response, boolean advanced)
            throws IOException {
        int page = positiveInt(request.getParameter("page"), 1);
        int size = Math.min(MAX_SIZE, positiveInt(request.getParameter("size"), 12));
        Integer categoryId = optionalInt(request.getParameter("categoryId"));
        if (request.getParameter("categoryId") != null && categoryId == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类 ID 不合法");
            return;
        }
        String keyword = advanced ? null : request.getParameter("keyword");
        String title = advanced ? request.getParameter("title") : null;
        String author = advanced ? request.getParameter("author") : null;
        String publisher = advanced ? request.getParameter("publisher") : null;
        String isbn = advanced ? request.getParameter("isbn") : null;

        CatalogDAO.PageData result = CATALOG_DAO.findBooks(keyword, title, author, publisher,
                isbn, categoryId, page, size, request.getParameter("sort"));
        List<Map<String, Object>> items = new ArrayList<>();
        for (Book book : result.getItems()) items.add(BookView.of(book));
        long total = result.getTotal();
        int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("page", page);
        data.put("size", size);
        data.put("total", total);
        data.put("totalPages", totalPages);
        ApiResponse.sendSuccess(response, advanced ? "图书高级检索" : "图书列表", data, ApiResponse.traceId(request));
    }

    private void create(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (ApiAuth.requireAdmin(request, response) == null) return;
        Map<String, Object> body = JsonUtil.parseRequest(request);

        String title = clean(text(body, "title"));
        if (title == null || title.length() > 200) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "书名不能为空且不能超过200个字符");
            return;
        }
        String author = clean(text(body, "author"));
        if (author != null && author.length() > 100) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "作者不能超过100个字符");
            return;
        }
        String isbn = clean(text(body, "isbn"));
        if (isbn != null && isbn.length() > 50) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "ISBN 不能超过50个字符");
            return;
        }
        if (CATALOG_DAO.isbnExists(isbn, null)) {
            ApiAuth.fail(response, request, 409, "ISBN_EXISTS", "ISBN 已存在");
            return;
        }
        Integer categoryId = optionalIntValue(body.get("categoryId"));
        if (body.containsKey("categoryId") && body.get("categoryId") != null && categoryId == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类 ID 不合法");
            return;
        }
        if (categoryId != null && new dao.CategoryDAO().getCategoryById(categoryId) == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类不存在");
            return;
        }
        Integer totalCopies = optionalIntValue(body.get("totalCopies"));
        if (totalCopies == null) totalCopies = 1;
        if (totalCopies < 0 || totalCopies > 100000) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "总册数必须在0到100000之间");
            return;
        }
        String publisher = clean(text(body, "publisher"));
        if (publisher != null && publisher.length() > 100) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "出版社不能超过100个字符");
            return;
        }
        String publishDate = clean(text(body, "publishDate"));
        if (publishDate != null && publishDate.length() > 20) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "出版日期不能超过20个字符");
            return;
        }

        Book book = new Book();
        book.setTitle(title);
        book.setAuthor(author);
        book.setIsbn(isbn);
        book.setCategoryId(categoryId);
        book.setTotalCopies(totalCopies);
        book.setAvailableCopies(totalCopies);
        book.setPublisher(publisher);
        book.setPublishDate(publishDate);
        book.setAddDate(LocalDate.now().toString());

        Integer bookId = CATALOG_DAO.insert(book);
        if (bookId == null) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "新增图书失败");
            return;
        }
        Book fresh = CATALOG_DAO.findById(bookId);
        Map<String, Object> data = BookView.detail(fresh, 0, 0);
        ApiResponse.send(response, HttpServletResponse.SC_CREATED,
                ApiResponse.success("图书已新增", data, ApiResponse.traceId(request)));
    }

    private void update(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (ApiAuth.requireAdmin(request, response) == null) return;
        String[] parts = segments(request);
        if (parts.length != 1) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
            return;
        }
        Integer bookId = parseId(parts[0]);
        if (bookId == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "图书 ID 不合法");
            return;
        }
        Book book = CATALOG_DAO.findById(bookId);
        if (book == null) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "图书不存在");
            return;
        }
        Map<String, Object> body = JsonUtil.parseRequest(request);
        if (body.isEmpty()) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "没有可更新的字段");
            return;
        }

        if (body.containsKey("title")) {
            String title = clean(text(body, "title"));
            if (title == null || title.length() > 200) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "书名不能为空且不能超过200个字符");
                return;
            }
            book.setTitle(title);
        }
        if (body.containsKey("author")) {
            String author = clean(text(body, "author"));
            if (author != null && author.length() > 100) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "作者不能超过100个字符");
                return;
            }
            book.setAuthor(author);
        }
        if (body.containsKey("isbn")) {
            String isbn = clean(text(body, "isbn"));
            if (isbn != null && isbn.length() > 50) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "ISBN 不能超过50个字符");
                return;
            }
            if (CATALOG_DAO.isbnExists(isbn, bookId)) {
                ApiAuth.fail(response, request, 409, "ISBN_EXISTS", "ISBN 已存在");
                return;
            }
            book.setIsbn(isbn);
        }
        if (body.containsKey("categoryId")) {
            Integer categoryId = optionalIntValue(body.get("categoryId"));
            if (body.get("categoryId") != null && categoryId == null) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类 ID 不合法");
                return;
            }
            if (categoryId != null && new dao.CategoryDAO().getCategoryById(categoryId) == null) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类不存在");
                return;
            }
            book.setCategoryId(categoryId);
        }
        if (body.containsKey("totalCopies")) {
            Integer totalCopies = optionalIntValue(body.get("totalCopies"));
            if (totalCopies == null || totalCopies < 0 || totalCopies > 100000) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "总册数必须在0到100000之间");
                return;
            }
            int oldTotal = book.getTotalCopies() == null ? 0 : book.getTotalCopies();
            int oldAvailable = book.getAvailableCopies() == null ? 0 : book.getAvailableCopies();
            int newAvailable = oldAvailable + (totalCopies - oldTotal);
            if (newAvailable < 0) {
                ApiAuth.fail(response, request, 409, "COPIES_CONFLICT", "已借出册数超过新的总册数，请先处理借阅记录");
                return;
            }
            book.setTotalCopies(totalCopies);
            book.setAvailableCopies(newAvailable);
        }
        if (body.containsKey("publisher")) {
            String publisher = clean(text(body, "publisher"));
            if (publisher != null && publisher.length() > 100) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "出版社不能超过100个字符");
                return;
            }
            book.setPublisher(publisher);
        }
        if (body.containsKey("publishDate")) {
            String publishDate = clean(text(body, "publishDate"));
            if (publishDate != null && publishDate.length() > 20) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "出版日期不能超过20个字符");
                return;
            }
            book.setPublishDate(publishDate);
        }

        if (!CATALOG_DAO.update(book)) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "更新图书失败");
            return;
        }
        Book fresh = CATALOG_DAO.findById(bookId);
        Map<String, Object> data = BookView.detail(fresh,
                CATALOG_DAO.borrowRecordCount(bookId), CATALOG_DAO.currentBorrowedCount(bookId));
        ApiResponse.sendSuccess(response, "图书已更新", data, ApiResponse.traceId(request));
    }

    private void delete(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (ApiAuth.requireAdmin(request, response) == null) return;
        String[] parts = segments(request);
        if (parts.length != 1) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
            return;
        }
        Integer bookId = parseId(parts[0]);
        if (bookId == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "图书 ID 不合法");
            return;
        }
        if (CATALOG_DAO.findById(bookId) == null) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "图书不存在");
            return;
        }
        int records = CATALOG_DAO.borrowRecordCount(bookId);
        if (records > 0) {
            ApiAuth.fail(response, request, 409, "BOOK_IN_USE",
                    records == CATALOG_DAO.currentBorrowedCount(bookId)
                            ? "图书正在借阅中，不能删除；请先归还或下架"
                            : "图书存在借阅记录，不能物理删除；建议下架保留历史");
            return;
        }
        if (!CATALOG_DAO.delete(bookId)) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "删除图书失败");
            return;
        }
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }

    private static String[] segments(HttpServletRequest request) {
        String path = request.getPathInfo();
        if (path == null || "/".equals(path)) return new String[0];
        String clean = path.startsWith("/") ? path.substring(1) : path;
        if (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        return clean.isEmpty() ? new String[0] : clean.split("/");
    }

    private static Integer parseId(String value) {
        try {
            int id = Integer.parseInt(value);
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer optionalInt(String value) {
        if (value == null || value.isBlank()) return null;
        return optionalIntValue(value);
    }

    private static Integer optionalIntValue(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).intValue();
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) return null;
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int positiveInt(String value, int fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return Math.max(1, Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String text(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
