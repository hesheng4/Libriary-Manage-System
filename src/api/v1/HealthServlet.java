package api.v1;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * M0 健康检查：GET /api/v1/health。
 */
@WebServlet(name = "V1HealthServlet", urlPatterns = "/api/v1/health")
public class HealthServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "UP");
        data.put("service", "library-management");
        data.put("version", "0.1.0");
        data.put("timestamp", Instant.now().toString());

        ApiResponse.sendSuccess(response, "服务正常", data, ApiResponse.traceId(request));
    }
}
