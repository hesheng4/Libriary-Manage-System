package api.v1;

import model.User;

import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 用户对外视图：绝不返回 password。
 */
public final class UserView {
    private UserView() {
    }

    public static Map<String, Object> of(User user) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("accountId", user.getAccountId() == null ? null : String.valueOf(user.getAccountId()));
        view.put("username", user.getUsername());
        view.put("phone", user.getPhone());
        view.put("email", user.getEmail());
        view.put("address", user.getAddress());
        view.put("borrowLimit", user.getBorrowLimit());
        view.put("role", roleOf(user));
        view.put("status", statusOf(user));
        view.put("isAdmin", user.isAdmin());
        view.put("isRoot", user.isRoot());
        view.put("isEnabled", user.isEnabled());
        view.put("isBlacklisted", user.isBlacklisted());
        view.put("blacklistReason", user.getBlacklistReason());
        view.put("blacklistDate", format(user.getBlacklistDate()));
        view.put("authorizedBy", user.getAuthorizedBy() == null ? null : String.valueOf(user.getAuthorizedBy()));
        view.put("authorizedDate", format(user.getAuthorizedDate()));
        return view;
    }

    public static String roleOf(User user) {
        if (user.isRoot()) return "ROOT";
        if (user.isAdmin()) return "ADMIN";
        return "READER";
    }

    public static String statusOf(User user) {
        if (user.isBlacklisted()) return "BLACKLISTED";
        if (!user.isRoot() && !user.isAdmin() && !user.isEnabled()) return "PENDING";
        return "ACTIVE";
    }

    private static String format(Timestamp timestamp) {
        if (timestamp == null) return null;
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(timestamp);
    }
}
