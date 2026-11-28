package api.v1;

import dao.UserDAO;
import model.User;
import service.UserService;
import util.JsonUtil;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M1 用户管理接口：/api/v1/users/*
 */
@WebServlet(name = "V1UserServlet", urlPatterns = "/api/v1/users/*")
public class UserServlet extends HttpServlet {
    private static final UserDAO USER_DAO = new UserDAO();
    private static final UserService USER_SERVICE = new UserService();
    private static final SecureRandom RANDOM = new SecureRandom();

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        String method = request.getMethod();
        if ("GET".equals(method)) {
            handleGet(request, response);
        } else if ("PATCH".equals(method)) {
            handlePatch(request, response);
        } else if ("PUT".equals(method)) {
            handlePut(request, response);
        } else if ("POST".equals(method)) {
            handlePost(request, response);
        } else if ("DELETE".equals(method)) {
            handleDelete(request, response);
        } else if ("OPTIONS".equals(method)) {
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
        } else {
            ApiAuth.fail(response, request, 405, "METHOD_NOT_ALLOWED", "不支持的请求方法");
        }
    }

    private void handleGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String[] parts = segments(request);
        if (parts.length == 0) {
            if (ApiAuth.requireAdmin(request, response) == null) return;
            handleList(request, response);
            return;
        }
        if (parts.length == 1 && "me".equals(parts[0])) {
            User current = ApiAuth.requireUser(request, response);
            if (current == null) return;
            ApiResponse.sendSuccess(response, "当前用户", UserView.of(current), ApiResponse.traceId(request));
            return;
        }
        if (parts.length == 1 && "blacklist".equals(parts[0])) {
            if (ApiAuth.requireAdmin(request, response) == null) return;
            handleBlacklist(request, response);
            return;
        }
        if (parts.length == 1) {
            if (ApiAuth.requireAdmin(request, response) == null) return;
            Long accountId = parseId(parts[0]);
            if (accountId == null) {
                badId(response, request);
                return;
            }
            User user = USER_DAO.getUserById(accountId);
            if (user == null) {
                ApiAuth.fail(response, request, 404, "NOT_FOUND", "用户不存在");
                return;
            }
            ApiResponse.sendSuccess(response, "用户详情", UserView.of(user), ApiResponse.traceId(request));
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void handlePatch(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String[] parts = segments(request);
        if (parts.length == 1 && "me".equals(parts[0])) {
            updateMe(request, response);
            return;
        }
        if (parts.length == 2 && "role".equals(parts[1])) {
            changeRole(request, response, parts[0]);
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void handlePut(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String[] parts = segments(request);
        if (parts.length == 2 && "me".equals(parts[0]) && "password".equals(parts[1])) {
            changeMyPassword(request, response);
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void handlePost(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String[] parts = segments(request);
        if (parts.length == 2 && "blacklist".equals(parts[1])) {
            addBlacklist(request, response, parts[0]);
            return;
        }
        if (parts.length == 2 && "reset-password".equals(parts[1])) {
            resetPassword(request, response, parts[0]);
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void handleDelete(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String[] parts = segments(request);
        if (parts.length == 2 && "blacklist".equals(parts[1])) {
            removeBlacklist(request, response, parts[0]);
            return;
        }
        if (parts.length == 1) {
            disableUser(request, response, parts[0]);
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void handleList(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String keyword = trimToNull(request.getParameter("keyword"));
        String role = upper(request.getParameter("role"));
        String status = upper(request.getParameter("status"));
        int page = positiveInt(request.getParameter("page"), 1);
        int size = Math.min(100, positiveInt(request.getParameter("size"), 20));

        List<User> filtered = new ArrayList<>();
        for (User user : USER_SERVICE.getAllUsers()) {
            if (!matchesKeyword(user, keyword)) continue;
            if (role != null && !role.equals(UserView.roleOf(user))) continue;
            if (status != null && !status.equals(UserView.statusOf(user))) continue;
            filtered.add(user);
        }
        sendPage(response, request, filtered, page, size, "用户列表");
    }

    private void handleBlacklist(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String keyword = trimToNull(request.getParameter("keyword"));
        int page = positiveInt(request.getParameter("page"), 1);
        int size = Math.min(100, positiveInt(request.getParameter("size"), 20));
        List<User> filtered = new ArrayList<>();
        for (User user : USER_SERVICE.getBlacklistedUsers()) {
            if (matchesKeyword(user, keyword)) filtered.add(user);
        }
        sendPage(response, request, filtered, page, size, "黑名单用户");
    }

    private void sendPage(HttpServletResponse response, HttpServletRequest request, List<User> all,
                          int page, int size, String message) throws IOException {
        int total = all.size();
        int totalPages = total == 0 ? 0 : (total + size - 1) / size;
        int from = Math.min((page - 1) * size, total);
        int to = Math.min(from + size, total);
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = from; i < to; i++) items.add(UserView.of(all.get(i)));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("page", page);
        data.put("size", size);
        data.put("total", total);
        data.put("totalPages", totalPages);
        ApiResponse.sendSuccess(response, message, data, ApiResponse.traceId(request));
    }

    private void updateMe(HttpServletRequest request, HttpServletResponse response) throws IOException {
        User current = ApiAuth.requireUser(request, response);
        if (current == null) return;
        Map<String, Object> body = JsonUtil.parseRequest(request);

        String email = valueOr(body, "email", current.getEmail());
        String address = valueOr(body, "address", current.getAddress());
        String phone = valueOr(body, "phone", current.getPhone());
        if (email != null && (email.length() > 100 || !email.contains("@"))) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "邮箱格式不正确");
            return;
        }
        if (phone != null && !phone.isEmpty() && !phone.matches("\\d{11}")) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "手机号必须是11位数字");
            return;
        }
        if (address != null && address.length() > 255) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "地址不能超过255个字符");
            return;
        }

        String error = USER_SERVICE.updateUserInfo(current.getAccountId(), email, address, phone);
        if (error != null) {
            int status = error.contains("手机号") ? 409 : 400;
            String code = status == 409 ? "CONFLICT" : "VALIDATION_ERROR";
            ApiAuth.fail(response, request, status, code, error);
            return;
        }
        User fresh = USER_DAO.getUserById(current.getAccountId());
        if (fresh == null) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "用户不存在");
            return;
        }
        request.getSession().setAttribute(ApiAuth.SESSION_USER, fresh);
        ApiResponse.sendSuccess(response, "资料已更新", UserView.of(fresh), ApiResponse.traceId(request));
    }

    private void changeMyPassword(HttpServletRequest request, HttpServletResponse response) throws IOException {
        User current = ApiAuth.requireUser(request, response);
        if (current == null) return;
        Map<String, Object> body = JsonUtil.parseRequest(request);
        String oldPassword = raw(body, "oldPassword");
        String newPassword = raw(body, "newPassword");
        if (oldPassword == null || newPassword == null || newPassword.length() < 8) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "原密码不能为空，新密码至少8位");
            return;
        }
        if (!USER_SERVICE.updatePassword(current.getAccountId(), oldPassword, newPassword)) {
            ApiAuth.fail(response, request, 400, "INVALID_PASSWORD", "原密码错误");
            return;
        }
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }

    private void changeRole(HttpServletRequest request, HttpServletResponse response, String idText)
            throws IOException {
        User operator = ApiAuth.requireRoot(request, response);
        if (operator == null) return;
        Long accountId = parseId(idText);
        if (accountId == null) {
            badId(response, request);
            return;
        }
        User target = USER_DAO.getUserById(accountId);
        if (target == null) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "用户不存在");
            return;
        }
        if (target.isRoot() || target.getAccountId().equals(operator.getAccountId())) {
            ApiAuth.fail(response, request, 403, "FORBIDDEN", "不能修改 ROOT 或自己的角色");
            return;
        }
        Map<String, Object> body = JsonUtil.parseRequest(request);
        String role = upper(text(body, "role"));
        if (!"ADMIN".equals(role) && !"READER".equals(role)) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "角色只能是 ADMIN 或 READER");
            return;
        }
        if (!USER_SERVICE.setAdmin(accountId, "ADMIN".equals(role))) {
            ApiAuth.fail(response, request, 400, "ROLE_UPDATE_FAILED", "角色更新失败");
            return;
        }
        User fresh = USER_DAO.getUserById(accountId);
        ApiResponse.sendSuccess(response, "角色已更新", UserView.of(fresh), ApiResponse.traceId(request));
    }

    private void addBlacklist(HttpServletRequest request, HttpServletResponse response, String idText)
            throws IOException {
        User operator = ApiAuth.requireAdmin(request, response);
        if (operator == null) return;
        Long accountId = parseId(idText);
        if (accountId == null) {
            badId(response, request);
            return;
        }
        User target = USER_DAO.getUserById(accountId);
        if (target == null) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "用户不存在");
            return;
        }
        if (target.isRoot() || target.getAccountId().equals(operator.getAccountId())) {
            ApiAuth.fail(response, request, 403, "FORBIDDEN", "不能将 ROOT 或自己加入黑名单");
            return;
        }
        Map<String, Object> body = JsonUtil.parseRequest(request);
        String reason = text(body, "reason");
        if (reason == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "加入黑名单必须填写原因");
            return;
        }
        if (!USER_SERVICE.addToBlacklist(accountId, reason)) {
            ApiAuth.fail(response, request, 400, "BLACKLIST_FAILED", "加入黑名单失败（管理员账号不可加入）");
            return;
        }
        ApiResponse.sendSuccess(response, "已加入黑名单", UserView.of(USER_DAO.getUserById(accountId)),
                ApiResponse.traceId(request));
    }

    private void removeBlacklist(HttpServletRequest request, HttpServletResponse response, String idText)
            throws IOException {
        if (ApiAuth.requireAdmin(request, response) == null) return;
        Long accountId = parseId(idText);
        if (accountId == null) {
            badId(response, request);
            return;
        }
        if (!USER_SERVICE.removeFromBlacklist(accountId)) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "用户不存在或不在黑名单");
            return;
        }
        ApiResponse.sendSuccess(response, "已移出黑名单", UserView.of(USER_DAO.getUserById(accountId)),
                ApiResponse.traceId(request));
    }

    private void resetPassword(HttpServletRequest request, HttpServletResponse response, String idText)
            throws IOException {
        User operator = ApiAuth.requireAdmin(request, response);
        if (operator == null) return;
        Long accountId = parseId(idText);
        if (accountId == null) {
            badId(response, request);
            return;
        }
        User target = USER_DAO.getUserById(accountId);
        if (target == null) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "用户不存在");
            return;
        }
        if (target.isRoot() || target.getAccountId().equals(operator.getAccountId())) {
            ApiAuth.fail(response, request, 403, "FORBIDDEN", "不能重置 ROOT 或自己的密码");
            return;
        }
        String temporary = temporaryPassword();
        if (!USER_SERVICE.resetPassword(accountId, temporary)) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "重置密码失败");
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("temporaryPassword", temporary);
        ApiResponse.sendSuccess(response, "密码已重置，请通知用户尽快修改", data, ApiResponse.traceId(request));
    }

    private void disableUser(HttpServletRequest request, HttpServletResponse response, String idText)
            throws IOException {
        User operator = ApiAuth.requireAdmin(request, response);
        if (operator == null) return;
        Long accountId = parseId(idText);
        if (accountId == null) {
            badId(response, request);
            return;
        }
        User target = USER_DAO.getUserById(accountId);
        if (target == null) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "用户不存在");
            return;
        }
        if (target.isRoot() || target.getAccountId().equals(operator.getAccountId())) {
            ApiAuth.fail(response, request, 403, "FORBIDDEN", "不能停用 ROOT 或自己");
            return;
        }
        if (target.isAdmin() && !operator.isRoot()) {
            ApiAuth.fail(response, request, 403, "FORBIDDEN", "只有 ROOT 可以停用管理员");
            return;
        }
        if (!USER_SERVICE.disableUser(accountId)) {
            ApiAuth.fail(response, request, 400, "DISABLE_FAILED", "停用失败");
            return;
        }
        HttpSession targetSession = null; // session 由容器按用户隔离，无法跨会话精确失效，登录时已校验 is_enabled。
        if (targetSession != null) targetSession.invalidate();
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }

    private boolean matchesKeyword(User user, String keyword) {
        if (keyword == null) return true;
        String lower = keyword.toLowerCase();
        return String.valueOf(user.getAccountId()).contains(lower)
                || (user.getUsername() != null && user.getUsername().toLowerCase().contains(lower))
                || (user.getPhone() != null && user.getPhone().contains(lower));
    }

    private String[] segments(HttpServletRequest request) {
        String path = request.getPathInfo();
        if (path == null) return new String[0];
        String trimmed = path.replaceAll("^/+", "").replaceAll("/+$", "");
        return trimmed.isEmpty() ? new String[0] : trimmed.split("/");
    }

    private Long parseId(String value) {
        if (value == null || !value.matches("\\d{1,19}")) return null;
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void badId(HttpServletResponse response, HttpServletRequest request) throws IOException {
        ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "账号格式不正确");
    }

    private int positiveInt(String value, int fallback) {
        if (value == null) return fallback;
        try {
            int number = Integer.parseInt(value);
            return number > 0 ? number : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private String valueOr(Map<String, Object> body, String key, String fallback) {
        if (!body.containsKey(key)) return fallback;
        Object value = body.get(key);
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String text(Map<String, Object> body, String key) {
        Object value = body.get(key);
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String raw(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String text = value.trim();
        return text.isEmpty() ? null : text;
    }

    private String upper(String value) {
        String text = trimToNull(value);
        return text == null ? null : text.toUpperCase();
    }

    private String temporaryPassword() {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder("Temp");
        for (int i = 0; i < 8; i++) sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        return sb.toString();
    }
}
