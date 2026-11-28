package api.v1;

import model.Category;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 分类对外视图，支持扁平列表与树形结构。
 */
public final class CategoryView {
    private CategoryView() {
    }

    public static Map<String, Object> of(Category category) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("categoryId", category.getCategoryId() == null ? null : String.valueOf(category.getCategoryId()));
        view.put("categoryName", category.getCategoryName());
        view.put("description", category.getDescription());
        view.put("parentId", category.getParentId() == null ? null : String.valueOf(category.getParentId()));
        view.put("level", category.getLevel());
        return view;
    }

    public static List<Map<String, Object>> treeOf(List<Category> categories) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Category category : categories) {
            Map<String, Object> view = of(category);
            view.put("children", treeOf(category.getChildren()));
            result.add(view);
        }
        return result;
    }
}
