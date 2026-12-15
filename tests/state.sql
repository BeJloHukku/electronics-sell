-- Передать номера заявок через psql -v ids=105 или -v ids=112,113
WITH checks AS (
    SELECT coalesce(c.request_id, o.request_id) AS request_id,
           string_agg(t.code || CASE WHEN c.is_passed THEN '+' ELSE '-' END,
                      ',' ORDER BY c.check_result_id) AS journal
    FROM check_results c JOIN check_types t USING (check_type_id)
    LEFT JOIN order_items i USING (order_item_id)
    LEFT JOIN orders o USING (order_id)
    GROUP BY 1
)
SELECT r.request_id, r.status, o.order_id, o.status,
       string_agg(format('%s*%s@%s/%s', s.product_id, s.quantity,
                         coalesce(i.price::text, '-'), coalesce(v.reserved_quantity, 0)),
                  ',' ORDER BY s.request_item_id) FILTER (WHERE i.order_item_id IS NOT NULL),
       sum(s.quantity * i.price::numeric), c.journal,
       (SELECT string_agg(available_quantity::text, ',' ORDER BY product_id) FROM stocks)
FROM requests r
LEFT JOIN orders o USING (request_id)
LEFT JOIN order_items i USING (order_id)
LEFT JOIN request_items s ON s.request_item_id = i.request_item_id
LEFT JOIN reservations v USING (order_item_id)
LEFT JOIN checks c ON c.request_id = r.request_id
WHERE r.request_id IN (:ids)
GROUP BY r.request_id, o.order_id, c.journal
ORDER BY r.request_id;
