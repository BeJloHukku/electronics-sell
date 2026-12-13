-- Статусы и итог в копейках. Не выдаём частичную сумму за итог.
SELECT r.request_id, r.status AS request_status, o.order_id, o.status AS order_status,
       count(oi.order_item_id) AS items,
       CASE WHEN count(oi.price) = count(oi.order_item_id)
            THEN sum(oi.price::numeric * i.quantity) END AS total_kopecks
FROM requests r LEFT JOIN orders o USING (request_id)
LEFT JOIN order_items oi USING (order_id)
LEFT JOIN request_items i USING (request_item_id)
GROUP BY r.request_id, o.order_id ORDER BY r.request_id;

-- Состав заявки, зафиксированная цена и резерв каждой позиции.
SELECT i.request_id, i.request_item_id, p.name, i.quantity, oi.price,
       oi.price::numeric * i.quantity AS line_kopecks,
       v.reservation_id, v.reserved_quantity, v.reserved_at
FROM request_items i LEFT JOIN products p USING (product_id)
LEFT JOIN order_items oi USING (request_item_id)
LEFT JOIN reservations v USING (order_item_id)
ORDER BY i.request_id, i.request_item_id;

-- Доступное количество уже уменьшено на резервы.
SELECT p.product_id, p.name, s.available_quantity,
       coalesce(sum(v.reserved_quantity), 0) AS reserved, s.updated_at
FROM products p LEFT JOIN stocks s USING (product_id)
LEFT JOIN request_items i USING (product_id)
LEFT JOIN order_items oi USING (request_item_id)
LEFT JOIN reservations v USING (order_item_id)
GROUP BY p.product_id, s.product_id ORDER BY p.product_id;

-- Обе цели проверки приводим к номеру заявки.
SELECT coalesce(c.request_id, o.request_id) AS request_id, c.order_item_id,
       t.code, c.is_passed, c.message, c.checked_at
FROM check_results c JOIN check_types t USING (check_type_id)
LEFT JOIN order_items oi USING (order_item_id)
LEFT JOIN orders o USING (order_id)
ORDER BY c.checked_at, c.check_result_id;

-- Прогноз для ещё не обработанных заявок на контрольный момент КТ3.
WITH demand AS (
    SELECT i.request_id, i.product_id, sum(i.quantity) AS needed
    FROM request_items i JOIN requests r USING (request_id)
    WHERE r.status = 'new' GROUP BY i.request_id, i.product_id
)
SELECT d.request_id, d.product_id, d.needed, s.available_quantity,
       d.needed <= s.available_quantity AS enough, p.price_value,
       d.needed::numeric * p.price_value AS subtotal_kopecks
FROM demand d LEFT JOIN stocks s USING (product_id)
LEFT JOIN prices p ON p.product_id = d.product_id
    AND tstzrange(p.valid_from, p.valid_to, '[)') @> timestamptz '2026-11-01 12:00+03'
ORDER BY d.request_id, d.product_id;
