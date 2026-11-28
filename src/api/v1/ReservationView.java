package api.v1;

import dao.ReservationQueueDAO;
import model.Reservation;

import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M4 预约对外视图。
 */
public final class ReservationView {
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private ReservationView() {
    }

    public static Map<String, Object> of(Reservation reservation) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("reservationId", reservation.getReservationId() == null
                ? null : String.valueOf(reservation.getReservationId()));
        data.put("bookId", reservation.getBookId() == null
                ? null : String.valueOf(reservation.getBookId()));
        data.put("bookTitle", reservation.getBookTitle());
        data.put("accountId", reservation.getAccountId() == null
                ? null : String.valueOf(reservation.getAccountId()));
        data.put("username", reservation.getUsername());
        data.put("reservationDate", dateTime(reservation.getReservationDate()));

        String status = apiStatus(reservation.getStatus());
        data.put("status", status);
        data.put("notifyDate", dateTime(reservation.getNotifyDate()));
        data.put("expireDate", dateTime(reservation.getExpireDate()));

        if ("WAITING".equals(status) && reservation.getQueuePosition() != null) {
            data.put("queuePosition", reservation.getQueuePosition());
        }
        boolean active = "WAITING".equals(status) || "NOTIFIED".equals(status);
        data.put("canCancel", active);
        data.put("isExpired", "NOTIFIED".equals(status)
                && reservation.getExpireDate() != null
                && reservation.getExpireDate().before(new Timestamp(System.currentTimeMillis())));
        return data;
    }

    public static Map<String, Object> page(List<Reservation> reservations, int page, int size,
                                           long total) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Reservation reservation : reservations) items.add(of(reservation));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("page", page);
        data.put("size", size);
        data.put("total", total);
        data.put("totalPages", total == 0 ? 0 : (int) ((total + size - 1) / size));
        return data;
    }

    public static String apiStatus(String dbStatus) {
        if (ReservationQueueDAO.STATUS_WAITING.equals(dbStatus)) return "WAITING";
        if (ReservationQueueDAO.STATUS_NOTIFIED.equals(dbStatus)
                || ReservationQueueDAO.STATUS_LEGACY_NOTIFIED.equals(dbStatus)) return "NOTIFIED";
        if (ReservationQueueDAO.STATUS_CANCELLED.equals(dbStatus)) return "CANCELLED";
        if (ReservationQueueDAO.STATUS_COMPLETED.equals(dbStatus)) return "COMPLETED";
        return dbStatus;
    }

    private static String dateTime(Timestamp value) {
        return value == null ? null : value.toLocalDateTime().format(DATE_TIME);
    }
}
