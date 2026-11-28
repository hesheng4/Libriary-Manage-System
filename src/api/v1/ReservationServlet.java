package api.v1;

import dao.ReservationQueueDAO;
import model.Reservation;
import model.User;
import service.ReservationQueueService;
import util.JsonUtil;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;

/**
 * M4 预约接口：/api/v1/reservations/*
 */
@WebServlet(name = "V1ReservationServlet", urlPatterns = "/api/v1/reservations/*")
public class ReservationServlet extends HttpServlet {
    private static final ReservationQueueDAO DAO = new ReservationQueueDAO();
    private static final ReservationQueueService SERVICE = new ReservationQueueService();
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

    private void handleGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User user = ApiAuth.requireUser(request, response);
        if (user == null) return;
        long accountId = accountIdOf(user);
        if (accountId <= 0) {
            ApiAuth.fail(response, request, 401, "UNAUTHORIZED", "请先登录");
            return;
        }

        String[] parts = segments(request);
        if (parts.length == 0) {
            if (!user.isAdmin() && !user.isRoot()) {
                ApiAuth.fail(response, request, 403, "FORBIDDEN", "权限不足，需要管理员权限");
                return;
            }
            listAll(request, response, user);
            return;
        }
        if (parts.length == 1 && "mine".equals(parts[0])) {
            listMine(request, response, accountId);
            return;
        }
        if (parts.length == 1) {
            detail(request, response, user, accountId, parts[0]);
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void handlePost(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User user = ApiAuth.requireUser(request, response);
        if (user == null) return;
        long accountId = accountIdOf(user);
        if (accountId <= 0) {
            ApiAuth.fail(response, request, 401, "UNAUTHORIZED", "请先登录");
            return;
        }

        String[] parts = segments(request);
        if (parts.length == 0) {
            create(request, response, accountId);
            return;
        }
        if (parts.length == 2 && "cancel".equals(parts[1])) {
            Integer reservationId = parseId(parts[0]);
            if (reservationId == null) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "预约 ID 不合法");
                return;
            }
            cancel(request, response, accountId, reservationId);
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void create(HttpServletRequest request, HttpServletResponse response, long accountId)
            throws IOException {
        Map<String, Object> body = JsonUtil.parseRequest(request);
        Integer bookId = JsonUtil.getInteger(body, "bookId");
        if (bookId == null || bookId <= 0) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "bookId 不合法");
            return;
        }
        try {
            Reservation reservation = SERVICE.create(accountId, bookId);
            ApiResponse.send(response, HttpServletResponse.SC_CREATED,
                    ApiResponse.success("预约成功", ReservationView.of(reservation),
                            ApiResponse.traceId(request)));
        } catch (ReservationQueueService.ReservationException e) {
            ApiAuth.fail(response, request, e.getStatus(), e.getCode(), e.getMessage());
        }
    }

    private void cancel(HttpServletRequest request, HttpServletResponse response, long accountId,
                        int reservationId) throws IOException {
        try {
            Reservation reservation = SERVICE.cancel(reservationId, accountId);
            ApiResponse.sendSuccess(response, "取消预约成功", ReservationView.of(reservation),
                    ApiResponse.traceId(request));
        } catch (ReservationQueueService.ReservationException e) {
            ApiAuth.fail(response, request, e.getStatus(), e.getCode(), e.getMessage());
        }
    }

    private void listMine(HttpServletRequest request, HttpServletResponse response, long accountId)
            throws IOException {
        String apiStatus = parseStatus(request.getParameter("status"));
        if ("?".equals(apiStatus)) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR",
                    "status 只能是 WAITING、NOTIFIED、ACTIVE、CANCELLED、COMPLETED 或 ALL");
            return;
        }
        Integer bookId = optionalId(request.getParameter("bookId"));
        if (bookId != null && bookId <= 0) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "bookId 不合法");
            return;
        }
        int page = page(request);
        int size = size(request);
        try {
            ReservationQueueDAO.PageData result = SERVICE.listMine(accountId, apiStatus, bookId, page, size);
            ApiResponse.sendSuccess(response, "我的预约",
                    ReservationView.page(result.getItems(), page, size, result.getTotal()),
                    ApiResponse.traceId(request));
        } catch (ReservationQueueService.ReservationException e) {
            ApiAuth.fail(response, request, e.getStatus(), e.getCode(), e.getMessage());
        }
    }

    private void listAll(HttpServletRequest request, HttpServletResponse response, User user)
            throws IOException {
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
        String apiStatus = parseStatus(request.getParameter("status"));
        if ("?".equals(apiStatus)) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR",
                    "status 只能是 WAITING、NOTIFIED、ACTIVE、CANCELLED、COMPLETED 或 ALL");
            return;
        }
        int page = page(request);
        int size = size(request);
        try {
            ReservationQueueDAO.PageData result = SERVICE.listAll(accountId, apiStatus, page, size);
            ApiResponse.sendSuccess(response, "预约记录",
                    ReservationView.page(result.getItems(), page, size, result.getTotal()),
                    ApiResponse.traceId(request));
        } catch (ReservationQueueService.ReservationException e) {
            ApiAuth.fail(response, request, e.getStatus(), e.getCode(), e.getMessage());
        }
    }

    private void detail(HttpServletRequest request, HttpServletResponse response, User user,
                        long accountId, String rawId) throws IOException {
        Integer reservationId = parseId(rawId);
        if (reservationId == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "预约 ID 不合法");
            return;
        }
        try {
            Reservation reservation = SERVICE.detail(reservationId, accountId,
                    user.isAdmin() || user.isRoot());
            ApiResponse.sendSuccess(response, "预约详情", ReservationView.of(reservation),
                    ApiResponse.traceId(request));
        } catch (ReservationQueueService.ReservationException e) {
            ApiAuth.fail(response, request, e.getStatus(), e.getCode(), e.getMessage());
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

    private static Integer optionalId(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static long accountIdOf(User user) {
        return user.getAccountId() == null ? -1L : user.getAccountId();
    }

    private static int page(HttpServletRequest request) {
        return Math.min(positiveInt(request.getParameter("page"), 1), 1_000_000);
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
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if ("WAITING".equals(value) || "NOTIFIED".equals(value) || "ACTIVE".equals(value)
                || "CANCELLED".equals(value) || "COMPLETED".equals(value)) {
            return value;
        }
        return "?";
    }

    private static String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
