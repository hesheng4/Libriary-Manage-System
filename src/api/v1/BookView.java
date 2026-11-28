package api.v1;

import model.Book;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 图书对外视图：ID 统一为字符串，未设置的可空字段返回 null。
 */
public final class BookView {
    private BookView() {
    }

    public static Map<String, Object> of(Book book) {
        return base(book);
    }

    public static Map<String, Object> detail(Book book, int borrowCount, int currentBorrowed) {
        Map<String, Object> view = base(book);
        view.put("borrowCount", borrowCount);
        view.put("currentBorrowed", currentBorrowed);
        return view;
    }

    private static Map<String, Object> base(Book book) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("bookId", book.getBookId() == null ? null : String.valueOf(book.getBookId()));
        view.put("title", book.getTitle());
        view.put("author", book.getAuthor());
        view.put("isbn", book.getIsbn());
        view.put("categoryId", book.getCategoryId() == null ? null : String.valueOf(book.getCategoryId()));
        view.put("categoryName", book.getCategoryName());
        view.put("totalCopies", book.getTotalCopies());
        view.put("availableCopies", book.getAvailableCopies());
        view.put("publisher", book.getPublisher());
        view.put("publishDate", book.getPublishDate());
        view.put("addDate", book.getAddDate());
        return view;
    }
}
