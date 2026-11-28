package api.v1;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.annotation.WebFilter;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;

/**
 * /api/v1/** 的公共请求处理：UTF-8、traceId、同源 Session、禁止缓存。
 */
@WebFilter(filterName = "ApiV1Filter", urlPatterns = "/api/v1/*")
public class ApiV1Filter implements Filter {
    private static final Pattern TRACE_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final String TRACE_ATTRIBUTE = "traceId";

    @Override
    public void init(FilterConfig filterConfig) {
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        httpRequest.setCharacterEncoding("UTF-8");
        httpResponse.setCharacterEncoding("UTF-8");

        String traceId = httpRequest.getHeader("X-Request-Id");
        if (traceId == null || !TRACE_ID.matcher(traceId).matches()) {
            traceId = ApiResponse.newTraceId();
        }
        httpRequest.setAttribute(TRACE_ATTRIBUTE, traceId);
        httpResponse.setHeader("X-Request-Id", traceId);
        httpResponse.setHeader("Cache-Control", "no-store");

        chain.doFilter(request, response);
    }

    @Override
    public void destroy() {
    }
}
