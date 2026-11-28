package api.v1;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * v1 统一响应信封。
 *
 * 成功：{ success: true, message, data, traceId }
 * 失败：{ success: false, message, error: { code }, traceId }
 */
public final class ApiResponse {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private ApiResponse() {
    }

    public static String traceId(HttpServletRequest request) {
        Object fromFilter = request.getAttribute("traceId");
        if (fromFilter instanceof String && !((String) fromFilter).isBlank()) {
            return (String) fromFilter;
        }
        return newTraceId();
    }

    public static String newTraceId() {
        return "req-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    public static Map<String, Object> success(String message, Object data, String traceId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("message", message);
        body.put("data", data);
        body.put("traceId", traceId == null || traceId.isBlank() ? newTraceId() : traceId);
        return body;
    }

    public static Map<String, Object> error(String code, String message, String traceId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);

        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        body.put("error", error);
        body.put("traceId", traceId == null || traceId.isBlank() ? newTraceId() : traceId);
        return body;
    }

    public static void send(HttpServletResponse response, int status, Map<String, Object> body)
            throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        MAPPER.writeValue(response.getWriter(), body);
        response.getWriter().flush();
    }

    public static void sendSuccess(HttpServletResponse response, String message, Object data, String traceId)
            throws IOException {
        send(response, HttpServletResponse.SC_OK, success(message, data, traceId));
    }

    public static void sendError(HttpServletResponse response, int status, String code, String message,
                                 String traceId) throws IOException {
        send(response, status, error(code, message, traceId));
    }
}
