package api.v1;

import dao.CirculationDAO;
import model.BorrowRecord;
import model.User;
import service.CirculationService;
import util.JsonUtil;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;

/**
 * M3 借阅接口：/api/v1/borrows/*
 */
@WebServlet(name = "V1BorrowServlet", urlPatterns = "/api/v1/borrows/*")
public class BorrowServlet extends HttpServlet {
    private static final CirculationDAO DAO = new CirculationDAO();
    private static final CirculationService SERVICE = new CirculationService();
    private static final int MAX_SIZE = 100;

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        String method = request.getMethod();
        if ("GET".equals(method)) {
            handleGet(request, response);
        } else if ("POST".equals(method)) {
            handlePost(request, response);
        } else if ("OPTIONS".equals(method)) {
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
        } else {
            ApiAuth.fail(response, request, 405, "METHOD_NOT_ALLOWED", "不支持的请求方法");
        }
    }

    private void handleGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        User user = ApiAuth.requireUser(request, response);
        if (user == null) return;
        String[] parts = segments(request);
        if (parts.length == 0) {
            listAll(request, response, user);
            return;
        }
        if (parts.length == 1 && "mine".equals(parts[0])) {
            listMine(request, response, user);
            return;
        }
        if (parts.length == 1) {
            detail(request, response, user, parts[0]);
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void handlePost(HttpServletRequest request, HttpServletResponse response) throws IOException {
        User user = ApiAuth.requireUser(request, response);
        if (user == null) return;
        long accountId = accountIdOf(user);
        if (accountId <= 0) {
            ApiAuth.fail(response, request, 401, "UNAUTHORIZED", "请先登录");
            return;
        }
        String[] parts = segments(request);
        if (parts.length == 0) {
            borrow(request, response, accountId);
            return;
        }
        if (parts.length == 2) {
            Integer recordId = parseId(parts[0]);
            if (recordId == null) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "借阅记录 ID 不合法");
                return;
            }
            if ("return".equals(parts[1])) {
                returnBook(request, response, user, accountId, recordId);
                return;
            }
            if ("renew".equals(parts[1])) {
                renew(request, response, accountId, recordId);
                return;
            }
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void borrow(HttpServletRequest request, HttpServletResponse response, long accountId)
            throws IOException {
        Map<String, Object> body = JsonUtil.parseRequest(request);
        Integer bookId = JsonUtil.getInteger(body, "bookId");
        if (bookId == null || bookId <= 0) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "bookId 不合法");
            return;
        }
        try {
            BorrowRecord record = SERVICE.borrow(accountId, bookId);
            ApiResponse.send(response, HttpServletResponse.SC_CREATED,
                    ApiResponse.success("借阅成功", BorrowView.of(record), ApiResponse.traceId(request)));
        } catch (CirculationService.BorrowException e) {
            ApiAuth.fail(response, request, e.getStatus(), e.getCode(), e.getMessage());
        }
    }

    private void returnBook(HttpServletRequest request, HttpServletResponse response, User user,
                            long accountId, int recordId) throws IOException {
        boolean admin = user.isAdmin() || user.isRoot();
        try {
            BorrowRecord record = SERVICE.returnBook(recordId, accountId, admin);
            ApiResponse.sendSuccess(response, "归还成功", BorrowView.of(record),
                    ApiResponse.traceId(request));
        } catch (CirculationService.BorrowException e) {
            ApiAuth.fail(response, request, e.getStatus(), e.getCode(), e.getMessage());
        }
    }

    private void renew(HttpServletRequest request, HttpServletResponse response, long accountId,
                       int recordId) throws IOException {
        try {
            BorrowRecord record = SERVICE.renewBook(recordId, accountId);
            ApiResponse.sendSuccess(response, "续借成功", BorrowView.of(record),
                    ApiResponse.traceId(request));
        } catch (CirculationService.BorrowException e) {
            ApiAuth.fail(response, request, e.getStatus(), e.getCode(), e.getMessage());
        }
    }

    private void listMine(HttpServletRequest request, HttpServletResponse response, User user)
            throws IOException {
        long accountId = accountIdOf(user);
        if (accountId <= 0) {
            ApiAuth.fail(response, request, 401, "UNAUTHORIZED", "请先登录");
            return;
        }
        String dbStatus = parseStatus(request.getParameter("status"));
        if ("?".equals(dbStatus)) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "status 只能是 ACTIVE、RETURNED 或 ALL");
            return;
        }
        int page = page(request);
        int size = size(request);
        try {
            CirculationDAO.PageData result = DAO.findMine(accountId, dbStatus, page, size);
            ApiResponse.sendSuccess(response, "我的借阅",
                    BorrowView.page(result.getItems(), page, size, result.getTotal()),
                    ApiResponse.traceId(request));
        } catch (SQLException e) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "查询借阅记录失败");
        }
    }

    private void listAll(HttpServletRequest request, HttpServletResponse response, User user)
            throws IOException {
        if (!user.isAdmin() && !user.isRoot()) {
            ApiAuth.fail(response, request, 403, "FORBIDDEN", "权限不足，需要管理员权限");
            return;
        }
        Long accountId = null;
        String rawAccountId = clean(request.getParameter("accountId"));
        if (rawAccountId != null) {
            try {
                accountId = Long.parseLong(rawAccountId);
                if (accountId <= 0) accountId = null;
            } catch (NumberFormatException e) {
                accountId = null;
            }
            if (accountId == null) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "accountId 不合法");
                return;
            }
        }
        String dbStatus = parseStatus(request.getParameter("status"));
        if ("?".equals(dbStatus)) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "status 只能是 ACTIVE、RETURNED 或 ALL");
            return;
        }
        boolean overdue = isTrue(request.getParameter("overdue"));
        int page = page(request);
        int size = size(request);
        try {
            CirculationDAO.PageData result = DAO.findAll(accountId, dbStatus, overdue, page, size);
            ApiResponse.sendSuccess(response, "借阅记录",
                    BorrowView.page(result.getItems(), page, size, result.getTotal()),
                    ApiResponse.traceId(request));
        } catch (SQLException e) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "查询借阅记录失败");
        }
    }

    private void detail(HttpServletRequest request, HttpServletResponse response, User user, String rawId)
            throws IOException {
        Integer recordId = parseId(rawId);
        if (recordId == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "借阅记录 ID 不合法");
            return;
        }
        try {
            BorrowRecord record = DAO.findById(recordId);
            if (record == null) {
                ApiAuth.fail(response, request, 404, "NOT_FOUND", "借阅记录不存在");
                return;
            }
            boolean owner = user.getAccountId() != null && user.getAccountId().equals(record.getAccountId());
            if (!owner && !user.isAdmin() && !user.isRoot()) {
                ApiAuth.fail(response, request, 403, "FORBIDDEN", "无权查看他人的借阅记录");
                return;
            }
            ApiResponse.sendSuccess(response, "借阅详情", BorrowView.of(record),
                    ApiResponse.traceId(request));
        } catch (SQLException e) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "查询借阅记录失败");
        }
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

    private static long accountIdOf(User user) {
        return user.getAccountId() == null ? -1L : user.getAccountId();
    }

    private static int page(HttpServletRequest request) {
        int page = positiveInt(request.getParameter("page"), 1);
        return Math.min(page, 1_000_000);
    }

    private static int size(HttpServletRequest request) {
        return Math.min(MAX_SIZE, positiveInt(request.getParameter("size"), 12));
    }

    private static int positiveInt(String value, int fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return Math.max(1, Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String parseStatus(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equalsIgnoreCase(raw.trim())) return null;
        if ("ACTIVE".equalsIgnoreCase(raw.trim())) return CirculationDAO.STATUS_BORROWED;
        if ("RETURNED".equalsIgnoreCase(raw.trim())) return CirculationDAO.STATUS_RETURNED;
        return "?";
    }

    private static boolean isTrue(String value) {
        return value != null && ("true".equalsIgnoreCase(value.trim()) || "1".equals(value.trim()));
    }

    private static String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
