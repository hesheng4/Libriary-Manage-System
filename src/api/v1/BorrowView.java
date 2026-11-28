package api.v1;

import dao.CirculationDAO;
import model.BorrowRecord;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * M3 借阅记录对外视图。
 */
public final class BorrowView {
    private BorrowView() {
    }

    public static Map<String, Object> of(BorrowRecord record) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("recordId", record.getRecordId() == null ? null : String.valueOf(record.getRecordId()));
        data.put("accountId", record.getAccountId() == null ? null : String.valueOf(record.getAccountId()));
        data.put("accountName", record.getAccountName());
        data.put("bookId", record.getBookId() == null ? null : String.valueOf(record.getBookId()));
        data.put("bookTitle", record.getBookTitle());
        data.put("borrowDate", date(record.getBorrowDate()));
        data.put("dueDate", date(record.getDueDate()));
        data.put("returnDate", date(record.getReturnDate()));

        boolean borrowed = CirculationDAO.STATUS_BORROWED.equals(record.getStatus());
        boolean overdue = borrowed && isOverdue(record.getDueDate());
        int renewCount = record.getRenewCount() == null ? 0 : record.getRenewCount();

        data.put("status", borrowed ? "BORROWED"
                : CirculationDAO.STATUS_RETURNED.equals(record.getStatus()) ? "RETURNED" : record.getStatus());
        data.put("renewCount", renewCount);
        data.put("fineAmount", money(record.getFineAmount()));
        data.put("isOverdue", overdue);
        data.put("canRenew", borrowed && renewCount < 1 && !overdue);
        data.put("canReturn", borrowed);
        return data;
    }

    public static Map<String, Object> page(List<BorrowRecord> records, int page, int size, long total) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (BorrowRecord record : records) items.add(of(record));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("page", page);
        data.put("size", size);
        data.put("total", total);
        data.put("totalPages", total == 0 ? 0 : (int) ((total + size - 1) / size));
        return data;
    }

    private static boolean isOverdue(java.sql.Date dueDate) {
        return dueDate != null && dueDate.toLocalDate().isBefore(LocalDate.now());
    }

    private static String date(java.sql.Date value) {
        return value == null ? null : value.toLocalDate().toString();
    }

    private static String money(Double value) {
        double amount = value == null ? 0.0 : value;
        return String.format(Locale.ROOT, "%.2f", amount);
    }
}
