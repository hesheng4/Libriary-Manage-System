package api.v1;

import model.User;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.IOException;

/**
 * v1 接口的会话鉴权与统一错误输出。
 */
public final class ApiAuth {
    public static final String SESSION_USER = "user";

    private ApiAuth() {
    }

    public static User current(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) return null;
        Object value = session.getAttribute(SESSION_USER);
        return value instanceof User ? (User) value : null;
    }

    public static User requireUser(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User user = current(request);
        if (user == null) {
            fail(response, request, 401, "UNAUTHORIZED", "请先登录");
        }
        return user;
    }

    public static User requireAdmin(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User user = requireUser(request, response);
        if (user == null) return null;
        if (!user.isAdmin() && !user.isRoot()) {
            fail(response, request, 403, "FORBIDDEN", "权限不足，需要管理员权限");
            return null;
        }
        return user;
    }

    public static User requireRoot(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User user = requireUser(request, response);
        if (user == null) return null;
        if (!user.isRoot()) {
            fail(response, request, 403, "FORBIDDEN", "权限不足，需要超级管理员权限");
            return null;
        }
        return user;
    }

    public static void fail(HttpServletResponse response, HttpServletRequest request, int status,
                            String code, String message) throws IOException {
        ApiResponse.sendError(response, status, code, message, ApiResponse.traceId(request));
    }
}
