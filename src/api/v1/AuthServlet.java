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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * M1 认证接口：/api/v1/auth/*
 */
@WebServlet(name = "V1AuthServlet", urlPatterns = "/api/v1/auth/*")
public class AuthServlet extends HttpServlet {
    private static final UserDAO USER_DAO = new UserDAO();
    private static final UserService USER_SERVICE = new UserService();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String, Captcha> CAPTCHAS = new ConcurrentHashMap<>();
    private static final String RESET_TICKETS = "v1ResetTickets";

    private static final int SESSION_SECONDS = 1800;
    private static final long CAPTCHA_TTL_MS = 5 * 60 * 1000L;
    private static final long RESET_TTL_MS = 10 * 60 * 1000L;

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        String path = path(request);
        if ("/captcha".equals(path)) {
            handleCaptcha(request, response);
        } else if ("/me".equals(path)) {
            handleMe(request, response);
        } else {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
        }
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        String path = path(request);
        switch (path) {
            case "/register":
                handleRegister(request, response);
                break;
            case "/login":
                handleLogin(request, response);
                break;
            case "/logout":
                handleLogout(request, response);
                break;
            case "/password/verify":
                handlePasswordVerify(request, response);
                break;
            case "/password/reset":
                handlePasswordReset(request, response);
                break;
            default:
                ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
        }
    }

    private void handleCaptcha(HttpServletRequest request, HttpServletResponse response) throws IOException {
        int a = 1 + RANDOM.nextInt(9);
        int b = 1 + RANDOM.nextInt(9);
        int op = RANDOM.nextInt(3);
        String symbol = op == 0 ? "+" : op == 1 ? "-" : "×";
        int answer = op == 0 ? a + b : op == 1 ? a - b : a * b;
        String id = "cap-" + randomHex(8);
        CAPTCHAS.put(id, new Captcha(answer, System.currentTimeMillis() + CAPTCHA_TTL_MS));
        if (CAPTCHAS.size() > 500) {
            long now = System.currentTimeMillis();
            CAPTCHAS.entrySet().removeIf(entry -> entry.getValue().expiresAt < now);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("captchaId", id);
        data.put("question", a + " " + symbol + " " + b + " = ?");
        ApiResponse.sendSuccess(response, "获取验证码成功", data, ApiResponse.traceId(request));
    }

    private void handleRegister(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Map<String, Object> body = JsonUtil.parseRequest(request);
        String accountText = text(body, "accountId");
        Long accountId = parseAccount(accountText);
        String username = text(body, "username");
        String password = raw(body, "password");
        String phone = text(body, "phone");

        if (accountId == null) {
            fail(response, request, "账号必须是12位数字");
            return;
        }
        if (username == null || username.length() < 2 || username.length() > 50) {
            fail(response, request, "用户名长度需为2-50个字符");
            return;
        }
        if (password == null || password.length() < 8) {
            fail(response, request, "密码至少8位");
            return;
        }
        if (phone == null || !phone.matches("\\d{11}")) {
            fail(response, request, "手机号必须是11位数字");
            return;
        }
        if (USER_SERVICE.accountExists(accountId)) {
            ApiAuth.fail(response, request, 409, "ACCOUNT_EXISTS", "该账号已注册");
            return;
        }
        if (USER_SERVICE.usernameExists(username)) {
            ApiAuth.fail(response, request, 409, "USERNAME_EXISTS", "该用户名已被使用");
            return;
        }
        if (!USER_SERVICE.registerPending(accountId, username, password, phone)) {
            ApiAuth.fail(response, request, 409, "REGISTER_FAILED", "注册失败，请稍后重试");
            return;
        }

        User created = USER_DAO.getUserById(accountId);
        if (created == null) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "注册成功但读取用户失败");
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("user", UserView.of(created));
        ApiResponse.send(response, 201, ApiResponse.success("注册成功，请等待管理员授权", data,
                ApiResponse.traceId(request)));
    }

    private void handleLogin(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Map<String, Object> body = JsonUtil.parseRequest(request);
        Long accountId = parseAccount(text(body, "accountId"));
        String password = raw(body, "password");
        String captchaId = text(body, "captchaId");
        Integer captchaAnswer = integer(body, "captchaAnswer");

        if (accountId == null || password == null || password.isEmpty()) {
            fail(response, request, "请输入12位账号和密码");
            return;
        }
        if (!verifyCaptcha(captchaId, captchaAnswer)) {
            fail(response, request, "验证码错误或已过期，请刷新后重试");
            return;
        }

        User user = USER_DAO.login(accountId, password);
        if (user == null) {
            ApiAuth.fail(response, request, 401, "INVALID_CREDENTIALS", "账号或密码错误");
            return;
        }
        if (!user.isRoot() && !user.isAdmin() && !user.isEnabled()) {
            ApiAuth.fail(response, request, 403, "ACCOUNT_PENDING", "账号待管理员授权，暂不能登录");
            return;
        }

        HttpSession oldSession = request.getSession(false);
        if (oldSession != null) oldSession.invalidate();
        HttpSession session = request.getSession(true);
        session.setAttribute(ApiAuth.SESSION_USER, user);
        session.setMaxInactiveInterval(SESSION_SECONDS);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("user", UserView.of(user));
        data.put("expiresIn", SESSION_SECONDS);
        ApiResponse.sendSuccess(response, "登录成功", data, ApiResponse.traceId(request));
    }

    private void handleLogout(HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        if (session != null) session.invalidate();
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }

    private void handleMe(HttpServletRequest request, HttpServletResponse response) throws IOException {
        User current = ApiAuth.requireUser(request, response);
        if (current == null) return;
        User fresh = USER_DAO.getUserById(current.getAccountId());
        if (fresh == null) {
            ApiAuth.fail(response, request, 401, "UNAUTHORIZED", "会话已失效，请重新登录");
            return;
        }
        request.getSession().setAttribute(ApiAuth.SESSION_USER, fresh);
        ApiResponse.sendSuccess(response, "当前用户", UserView.of(fresh), ApiResponse.traceId(request));
    }

    private void handlePasswordVerify(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        Map<String, Object> body = JsonUtil.parseRequest(request);
        Long accountId = parseAccount(text(body, "accountId"));
        String username = text(body, "username");
        String phone = text(body, "phone");
        if (accountId == null || username == null || phone == null) {
            fail(response, request, "账号、用户名和手机号均不能为空");
            return;
        }
        if (!USER_SERVICE.verifyUser(accountId, username, phone)) {
            fail(response, request, "账号信息不匹配");
            return;
        }

        String ticket = "reset-" + randomHex(16);
        HttpSession session = request.getSession(true);
        Map<String, ResetTicket> tickets = tickets(session);
        tickets.put(ticket, new ResetTicket(accountId, System.currentTimeMillis() + RESET_TTL_MS));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("resetTicket", ticket);
        data.put("expiresIn", RESET_TTL_MS / 1000);
        ApiResponse.sendSuccess(response, "身份验证通过", data, ApiResponse.traceId(request));
    }

    private void handlePasswordReset(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        Map<String, Object> body = JsonUtil.parseRequest(request);
        String ticket = text(body, "resetTicket");
        String newPassword = raw(body, "newPassword");
        if (ticket == null || newPassword == null || newPassword.length() < 8) {
            fail(response, request, "重置凭证无效，或新密码少于8位");
            return;
        }

        HttpSession session = request.getSession(false);
        ResetTicket reset = session == null ? null : tickets(session).remove(ticket);
        if (reset == null || reset.expiresAt < System.currentTimeMillis()) {
            ApiAuth.fail(response, request, 400, "INVALID_RESET_TICKET", "重置凭证无效或已过期");
            return;
        }
        if (!USER_DAO.updatePassword(reset.accountId, newPassword)) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "重置密码失败");
            return;
        }
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }

    @SuppressWarnings("unchecked")
    private Map<String, ResetTicket> tickets(HttpSession session) {
        Object value = session.getAttribute(RESET_TICKETS);
        if (value instanceof Map) return (Map<String, ResetTicket>) value;
        Map<String, ResetTicket> tickets = new ConcurrentHashMap<>();
        session.setAttribute(RESET_TICKETS, tickets);
        return tickets;
    }

    private boolean verifyCaptcha(String id, Integer answer) {
        if (id == null || answer == null) return false;
        Captcha captcha = CAPTCHAS.remove(id);
        return captcha != null && captcha.expiresAt >= System.currentTimeMillis()
                && captcha.answer == answer;
    }

    private String path(HttpServletRequest request) {
        String path = request.getPathInfo();
        return path == null || path.isEmpty() ? "/" : path;
    }

    private Long parseAccount(String value) {
        if (value == null || !value.matches("\\d{12}")) return null;
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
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

    private Integer integer(Map<String, Object> body, String key) {
        Object value = body.get(key);
        if (value instanceof Number) return ((Number) value).intValue();
        if (value != null) {
            try { return Integer.valueOf(String.valueOf(value).trim()); } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private void fail(HttpServletResponse response, HttpServletRequest request, String message) throws IOException {
        ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", message);
    }

    private static String randomHex(int bytes) {
        byte[] buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        StringBuilder sb = new StringBuilder(bytes * 2);
        for (byte b : buffer) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static final class Captcha {
        private final int answer;
        private final long expiresAt;

        private Captcha(int answer, long expiresAt) {
            this.answer = answer;
            this.expiresAt = expiresAt;
        }
    }

    private static final class ResetTicket {
        private final long accountId;
        private final long expiresAt;

        private ResetTicket(long accountId, long expiresAt) {
            this.accountId = accountId;
            this.expiresAt = expiresAt;
        }
    }
}
