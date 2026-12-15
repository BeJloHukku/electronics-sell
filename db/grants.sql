-- Выполнить владельцем БД после schema.sql. Роль electronics_app создаёт администратор.
BEGIN;
GRANT USAGE ON SCHEMA public TO electronics_app;
GRANT SELECT ON clients, emails, phone_numbers, addresses, requests, request_items,
    products, prices, stocks, orders, order_items, reservations, check_types, check_results TO electronics_app;
GRANT UPDATE (status) ON requests TO electronics_app;
-- FOR SHARE в триггере order_item_source требует UPDATE хотя бы на один столбец.
GRANT UPDATE (quantity) ON request_items TO electronics_app;
GRANT UPDATE (available_quantity, updated_at) ON stocks TO electronics_app;
GRANT INSERT ON orders, order_items, reservations, check_results TO electronics_app;
GRANT UPDATE (status, updated_at) ON orders TO electronics_app;
GRANT UPDATE (price) ON order_items TO electronics_app;
COMMIT;
