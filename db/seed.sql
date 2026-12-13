-- Данные КТ3 и новые заявки без заказов.
-- 105: успех, 106: нет адреса, 107: пустая, 108: суммарный дефицит,
-- 109: ровно весь остаток, 110: нет цены, 111: неполная позиция.
BEGIN;

INSERT INTO clients (client_id, first_name, middle_name, last_name) VALUES
    (1, 'Александр', 'Сергеевич', 'Петров'),
    (2, 'Мария', NULL, '');

INSERT INTO emails (email_id, client_id, email) VALUES
    (1, 1, 'petrov@example.com');

INSERT INTO phone_numbers (phone_id, client_id, phone_number) VALUES
    (1, 1, '+7 900 111-22-33');

INSERT INTO addresses (address_id, country, city, street, house) VALUES
    (1, 'Россия', 'Москва', 'Ленина', '5');

INSERT INTO products (product_id, name, category) VALUES
    (1, 'Стиральная машина X1', 'Стиральные машины'),
    (2, 'Электрочайник B2', 'Электрочайники'),
    (3, 'Холодильник C3', 'Холодильники'),
    (4, 'Пылесос D4', 'Пылесосы');

INSERT INTO prices (price_id, product_id, price_value, valid_from, valid_to) VALUES
    (1, 1, 5299000, '2025-12-31T21:00:00+00:00', '2026-09-30T21:00:00+00:00'),
    (2, 1, 4999000, '2026-09-30T21:00:00+00:00', NULL),
    (3, 2, 749000, '2025-12-31T21:00:00+00:00', NULL),
    (4, 3, 7999000, '2025-12-31T21:00:00+00:00', NULL);

INSERT INTO stocks (product_id, available_quantity, updated_at) VALUES
    (1, 2, '2026-11-01T08:57:32.902943+00:00'),
    (2, 3, '2026-11-01T08:57:32.902943+00:00'),
    (3, 1, '2026-10-31T09:00:00+00:00'),
    (4, 2, '2026-10-31T09:00:00+00:00');

INSERT INTO requests (request_id, client_id, received_at, delivery_address_id, status) VALUES
    (101, 1, '2026-10-31T09:00:00+00:00', 1, 'confirmed'),
    (102, 1, '2026-10-31T09:00:00+00:00', 1, 'rejected'),
    (103, 2, '2026-10-31T09:00:00+00:00', 1, 'needs_clarification'),
    (104, 1, '2026-10-31T09:00:00+00:00', 1, 'awaiting_price'),
    (105, 1, '2026-11-01T08:59:00+00:00', 1, 'new'),
    (106, 1, '2026-11-01T08:59:00+00:00', NULL, 'new'),
    (107, 1, '2026-11-01T08:59:00+00:00', 1, 'new'),
    (108, 1, '2026-11-01T08:59:00+00:00', 1, 'new'),
    (109, 1, '2026-11-01T08:59:00+00:00', 1, 'new'),
    (110, 1, '2026-11-01T08:59:00+00:00', 1, 'new'),
    (111, 1, '2026-11-01T08:59:00+00:00', 1, 'new');

INSERT INTO request_items (request_item_id, request_id, product_id, quantity) VALUES
    (1, 101, 1, 1),
    (2, 101, 2, 2),
    (3, 102, 3, 2),
    (4, 103, 1, 1),
    (5, 104, 4, 1),
    (6, 105, 1, 1),
    (7, 105, 2, 2),
    (8, 106, 1, 1),
    (9, 108, 1, 2),
    (10, 108, 1, 1),
    (11, 109, 2, 3),
    (12, 110, 4, 1),
    (13, 111, NULL, NULL);

INSERT INTO orders (order_id, request_id, status, created_at, updated_at) VALUES
    (1, 101, 'confirmed', '2026-11-01T08:57:32.902943+00:00', '2026-11-01T08:57:32.902943+00:00'),
    (2, 102, 'rejected', '2026-11-01T08:58:04.953885+00:00', '2026-11-01T08:58:04.953885+00:00'),
    (3, 104, 'awaiting_price', '2026-11-01T08:58:21.615551+00:00', '2026-11-01T08:58:21.615551+00:00');

INSERT INTO order_items (order_item_id, order_id, request_item_id, price) VALUES
    (1, 1, 1, 4999000),
    (2, 1, 2, 749000),
    (3, 2, 3, NULL),
    (4, 3, 5, NULL);

INSERT INTO reservations (reservation_id, order_item_id, reserved_quantity, reserved_at) VALUES
    (1, 1, 1, '2026-11-01T08:57:32.902943+00:00'),
    (2, 2, 2, '2026-11-01T08:57:32.902943+00:00');

INSERT INTO check_types (check_type_id, code, name) VALUES
    (1, 'request_data', 'Полнота данных заявки'),
    (2, 'stock', 'Наличие товара'),
    (3, 'reservation', 'Успешность резервирования');

INSERT INTO check_results (check_result_id, request_id, check_type_id, order_item_id, is_passed, message, checked_at) VALUES
    (1, 103, 1, NULL, false, 'Не заполнено поле last_name. Не заполнено поле contact.', '2026-11-01T08:54:44.717967+00:00'),
    (2, 103, 1, NULL, false, 'Не заполнено поле last_name. Не заполнено поле contact.', '2026-11-01T08:55:21.070332+00:00'),
    (3, 101, 1, NULL, true, 'Данные заявки заполнены.', '2026-11-01T08:57:32.902943+00:00'),
    (4, NULL, 2, 1, true, 'Товар 1 доступен в нужном количестве.', '2026-11-01T08:57:32.902943+00:00'),
    (5, NULL, 2, 2, true, 'Товар 2 доступен в нужном количестве.', '2026-11-01T08:57:32.902943+00:00'),
    (6, NULL, 3, 1, true, 'Весь состав заказа зарезервирован.', '2026-11-01T08:57:32.902943+00:00'),
    (7, NULL, 3, 2, true, 'Весь состав заказа зарезервирован.', '2026-11-01T08:57:32.902943+00:00'),
    (8, 102, 1, NULL, true, 'Данные заявки заполнены.', '2026-11-01T08:58:04.953885+00:00'),
    (9, NULL, 2, 3, false, 'Товар 3: требуется 2, доступно 1.', '2026-11-01T08:58:04.953885+00:00'),
    (10, 104, 1, NULL, true, 'Данные заявки заполнены.', '2026-11-01T08:58:21.615551+00:00'),
    (11, NULL, 2, 4, true, 'Товар 4 доступен в нужном количестве.', '2026-11-01T08:58:21.615551+00:00'),
    (12, NULL, 3, 4, false, 'Резервирование не выполнено: для одной или нескольких позиций нет единственной действующей цены.', '2026-11-01T08:58:21.615551+00:00'),
    (13, 103, 1, NULL, false, 'Не заполнено поле last_name. Не заполнено поле contact.', '2026-11-02T06:48:43.054545+00:00');

-- После явной загрузки ключей следующий ID должен быть свободен.
DO $$
DECLARE
    col record;
BEGIN
    FOR col IN SELECT table_name, column_name FROM information_schema.columns
               WHERE table_schema = 'public' AND is_identity = 'YES'
                 AND table_name IN ('clients', 'emails', 'phone_numbers', 'addresses', 'products', 'prices', 'requests', 'request_items', 'orders', 'order_items', 'reservations', 'check_types', 'check_results')
    LOOP
        EXECUTE format('SELECT setval(%L, max(%I)) FROM public.%I',
            pg_get_serial_sequence('public.' || col.table_name, col.column_name),
            col.column_name, col.table_name);
    END LOOP;
END;
$$;
COMMIT;
