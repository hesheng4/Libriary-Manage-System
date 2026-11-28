package api.v1;

import dao.CategoryDAO;
import model.Category;
import util.JsonUtil;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * M2 分类接口：/api/v1/categories/*
 */
@WebServlet(name = "V1CategoryServlet", urlPatterns = "/api/v1/categories/*")
public class CategoryServlet extends HttpServlet {
    private static final CategoryDAO CATEGORY_DAO = new CategoryDAO();

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        String method = request.getMethod();
        if ("GET".equals(method)) {
            handleGet(request, response);
        } else if ("POST".equals(method)) {
            create(request, response);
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
            boolean tree = "true".equalsIgnoreCase(request.getParameter("tree"))
                    || "1".equals(request.getParameter("tree"));
            if (tree) {
                ApiResponse.sendSuccess(response, "分类树", CategoryView.treeOf(CATEGORY_DAO.getCategoryTree()),
                        ApiResponse.traceId(request));
                return;
            }
            List<Map<String, Object>> items = new ArrayList<>();
            for (Category category : CATEGORY_DAO.getAllCategories()) items.add(CategoryView.of(category));
            ApiResponse.sendSuccess(response, "分类列表", items, ApiResponse.traceId(request));
            return;
        }
        if (parts.length == 1) {
            Integer categoryId = parseId(parts[0]);
            if (categoryId == null) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类 ID 不合法");
                return;
            }
            Category category = CATEGORY_DAO.getCategoryById(categoryId);
            if (category == null) {
                ApiAuth.fail(response, request, 404, "NOT_FOUND", "分类不存在");
                return;
            }
            ApiResponse.sendSuccess(response, "分类详情", CategoryView.of(category), ApiResponse.traceId(request));
            return;
        }
        ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
    }

    private void create(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (ApiAuth.requireAdmin(request, response) == null) return;
        Map<String, Object> body = JsonUtil.parseRequest(request);
        String name = clean(text(body, "categoryName"));
        if (name == null || name.length() > 50) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类名称不能为空且不能超过50个字符");
            return;
        }
        String description = clean(text(body, "description"));
        if (description != null && description.length() > 500) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类描述不能超过500个字符");
            return;
        }
        if (CATEGORY_DAO.categoryNameExists(name, null)) {
            ApiAuth.fail(response, request, 409, "CATEGORY_EXISTS", "分类名称已存在");
            return;
        }

        Integer parentId = optionalIntValue(body.get("parentId"));
        if (body.containsKey("parentId") && body.get("parentId") != null && parentId == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "父分类 ID 不合法");
            return;
        }
        int level = 1;
        if (parentId != null) {
            Category parent = CATEGORY_DAO.getCategoryById(parentId);
            if (parent == null) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "父分类不存在");
                return;
            }
            level = (parent.getLevel() == null ? 1 : parent.getLevel()) + 1;
            if (level > 2) {
                ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类最多支持两级");
                return;
            }
        }

        Category category = new Category();
        category.setCategoryName(name);
        category.setDescription(description);
        category.setParentId(parentId);
        category.setLevel(level);
        Integer categoryId = CATEGORY_DAO.addCategoryWithId(category);
        if (categoryId == null) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "新增分类失败");
            return;
        }
        Category fresh = CATEGORY_DAO.getCategoryById(categoryId);
        ApiResponse.send(response, HttpServletResponse.SC_CREATED,
                ApiResponse.success("分类已新增", CategoryView.of(fresh), ApiResponse.traceId(request)));
    }

    private void delete(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (ApiAuth.requireAdmin(request, response) == null) return;
        String[] parts = segments(request);
        if (parts.length != 1) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "接口不存在");
            return;
        }
        Integer categoryId = parseId(parts[0]);
        if (categoryId == null) {
            ApiAuth.fail(response, request, 400, "VALIDATION_ERROR", "分类 ID 不合法");
            return;
        }
        if (CATEGORY_DAO.getCategoryById(categoryId) == null) {
            ApiAuth.fail(response, request, 404, "NOT_FOUND", "分类不存在");
            return;
        }
        if (CATEGORY_DAO.hasChildren(categoryId)) {
            ApiAuth.fail(response, request, 409, "CATEGORY_IN_USE", "存在子分类，不能删除");
            return;
        }
        if (CATEGORY_DAO.hasBooks(categoryId)) {
            ApiAuth.fail(response, request, 409, "CATEGORY_IN_USE", "分类下仍有图书，不能删除");
            return;
        }
        if (!CATEGORY_DAO.deleteCategory(categoryId)) {
            ApiAuth.fail(response, request, 500, "INTERNAL_ERROR", "删除分类失败");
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
