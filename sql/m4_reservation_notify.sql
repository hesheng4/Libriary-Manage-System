-- M4 预约通知：统一为“已通知”，通知后 3 天过期
-- 在 library_db 上执行：mysql -uroot -p library_db < sql/m4_reservation_notify.sql

DROP TRIGGER IF EXISTS trg_notify_reservation;

DELIMITER $$

CREATE TRIGGER trg_notify_reservation
AFTER UPDATE ON books
FOR EACH ROW
BEGIN
    DECLARE first_reservation_id INT;

    IF OLD.available_copies = 0 AND NEW.available_copies > 0 THEN
        SELECT reservation_id INTO first_reservation_id
        FROM reservations
        WHERE book_id = NEW.book_id AND status = '等待中'
        ORDER BY reservation_date ASC, reservation_id ASC
        LIMIT 1;

        IF first_reservation_id IS NOT NULL THEN
            UPDATE reservations
            SET status = '已通知',
                notify_date = NOW(),
                expire_date = DATE_ADD(NOW(), INTERVAL 3 DAY)
            WHERE reservation_id = first_reservation_id;
        END IF;
    END IF;
END$$

DELIMITER ;

-- 兼容旧触发器产生的“可借阅”状态
UPDATE reservations
SET status = '已通知',
    notify_date = COALESCE(notify_date, NOW()),
    expire_date = DATE_ADD(NOW(), INTERVAL 3 DAY)
WHERE status = '可借阅';
