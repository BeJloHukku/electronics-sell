package ru.mirea.orders;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class JdbcReader {
    private final Connection db;

    JdbcReader(Connection db) { this.db = db; }

    @FunctionalInterface
    private interface Row {
        void read(ResultSet row) throws SQLException;
    }

    private void query(String sql, long id, Row action) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) action.read(rs);
            }
        }
    }

    ShopData load(long id, boolean write) throws SQLException {
        Request request = readRequest(id, write);
        boolean processing = write && !request.isFinal();
        Map<Long, Product> products = new HashMap<>();
        Map<Long, RequestItem> sources = new HashMap<>();
        query("SELECT i.*, p.name, p.category FROM request_items i LEFT JOIN products p USING(product_id) "
                + "WHERE request_id = ? ORDER BY request_item_id" + (processing ? " FOR SHARE OF i" : ""), id, r -> {
            Long productId = r.getObject("product_id", Long.class);
            if (productId != null) {
                products.putIfAbsent(productId, new Product(productId, r.getString("name"), r.getString("category")));
            }
            RequestItem item = new RequestItem(r.getLong("request_item_id"), productId,
                    r.getObject("quantity", Integer.class), products.get(productId), request);
            request.addItem(item);
            sources.put(item.id(), item);
        });
        if (processing) readInventory(id, products);

        Map<Long, OrderItem> items = new HashMap<>();
        Map<Long, Reservation> reservations = new HashMap<>();
        readOrder(request, sources, items, reservations);
        Map<String, CheckType> types = new HashMap<>();
        try (PreparedStatement statement = db.prepareStatement("SELECT * FROM check_types");
             ResultSet r = statement.executeQuery()) {
            while (r.next()) {
                CheckType type = new CheckType(r.getLong("check_type_id"), r.getString("code"), r.getString("name"));
                types.put(type.code(), type);
            }
        }
        if (!types.keySet().containsAll(List.of("request_data", "stock", "reservation"))) {
            throw new IllegalArgumentException("Не заполнен справочник видов проверок.");
        }
        List<CheckResult> history = new ArrayList<>();
        // Для описания статуса нужна только последняя неуспешная проверка.
        query("SELECT c.*, t.code FROM check_results c JOIN check_types t USING(check_type_id) "
                + "LEFT JOIN order_items i USING(order_item_id) LEFT JOIN orders o USING(order_id) "
                + "WHERE NOT c.is_passed AND coalesce(c.request_id, o.request_id) = ? "
                + "ORDER BY c.check_result_id DESC LIMIT 1", id, r -> {
            Long itemId = r.getObject("order_item_id", Long.class);
            history.add(new CheckResult(r.getLong("check_result_id"), types.get(r.getString("code")),
                    itemId == null ? request : null, items.get(itemId), false, r.getString("message"),
                    r.getTimestamp("checked_at").toInstant()));
        });
        Order order = request.order();
        return new ShopData(Map.of(id, request), order == null ? Map.of() : Map.of(order.id(), order),
                items, reservations, types, history);
    }

    private Request readRequest(long id, boolean write) throws SQLException {
        String sql = "SELECT r.*, c.first_name, c.middle_name, c.last_name, a.country, a.city, a.street, a.house "
                + "FROM requests r LEFT JOIN clients c USING(client_id) "
                + "LEFT JOIN addresses a ON a.address_id = r.delivery_address_id WHERE r.request_id = ?"
                + (write ? " FOR UPDATE OF r" : "");
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet r = statement.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Заявка " + id + " не найдена.");
                Long clientId = r.getObject("client_id", Long.class);
                Long addressId = r.getObject("delivery_address_id", Long.class);
                Client client = clientId == null ? null : new Client(clientId, r.getString("first_name"),
                        r.getString("middle_name"), r.getString("last_name"));
                if (client != null) {
                    query("SELECT email_id, email FROM emails WHERE client_id = ? ORDER BY email_id",
                            clientId, row -> client.addContact(new Email(row.getLong(1), row.getString(2))));
                    query("SELECT phone_id, phone_number FROM phone_numbers WHERE client_id = ? ORDER BY phone_id",
                            clientId, row -> client.addContact(new PhoneNumber(row.getLong(1), row.getString(2))));
                }
                Address address = addressId == null ? null : new Address(addressId, r.getString("country"),
                        r.getString("city"), r.getString("street"), r.getString("house"));
                return new Request(id, r.getTimestamp("received_at").toInstant(), r.getString("status"),
                        clientId, addressId, client, address);
            }
        }
    }

    private void readInventory(long id, Map<Long, Product> products) throws SQLException {
        // Один порядок блокировок для всех заявок, в том числе с повторяющимися товарами.
        String filter = " WHERE product_id IN (SELECT product_id FROM request_items WHERE request_id = ?)";
        query("SELECT * FROM stocks" + filter + " ORDER BY product_id FOR UPDATE", id, r ->
                products.get(r.getLong("product_id")).attachStock(new Stock(r.getInt("available_quantity"),
                        r.getTimestamp("updated_at").toInstant())));
        query("SELECT * FROM prices" + filter, id, r -> {
            Instant end = r.getTimestamp("valid_to") == null ? null : r.getTimestamp("valid_to").toInstant();
            products.get(r.getLong("product_id")).addPrice(new Price(r.getLong("price_id"),
                    r.getLong("price_value"), r.getTimestamp("valid_from").toInstant(), end));
        });
    }

    private void readOrder(Request request, Map<Long, RequestItem> sources, Map<Long, OrderItem> items,
                           Map<Long, Reservation> reservations) throws SQLException {
        query("SELECT * FROM orders WHERE request_id = ?", request.id(), r ->
                request.attachOrder(new Order(r.getLong("order_id"), request, r.getString("status"),
                        r.getTimestamp("created_at").toInstant(), r.getTimestamp("updated_at").toInstant())));
        Order order = request.order();
        if (order == null) {
            if (request.isFinal() || request.status().equals("awaiting_price")) {
                throw new IllegalArgumentException("У заявки отсутствует заказ.");
            }
            return;
        }
        query("SELECT i.*, v.reservation_id, v.reserved_quantity, v.reserved_at FROM order_items i "
                + "LEFT JOIN reservations v USING(order_item_id) WHERE order_id = ? ORDER BY order_item_id",
                order.id(), r -> {
            RequestItem source = sources.get(r.getLong("request_item_id"));
            if (source == null) throw new IllegalArgumentException("Позиция из другой заявки.");
            OrderItem item = new OrderItem(r.getLong("order_item_id"), order, source, r.getObject("price", Long.class));
            items.put(item.id(), item);
            order.addItem(item);
            Long reservationId = r.getObject("reservation_id", Long.class);
            if (reservationId != null) {
                Reservation reservation = new Reservation(reservationId, item, r.getInt("reserved_quantity"),
                        r.getTimestamp("reserved_at").toInstant());
                item.attachReservation(reservation);
                reservations.put(reservationId, reservation);
            }
        });
        if (!order.status().equals(request.status()) || items.isEmpty() || items.size() != sources.size()) {
            throw new IllegalArgumentException("Статус или состав заказа не соответствует заявке.");
        }
        for (OrderItem item : items.values()) {
            boolean confirmed = order.status().equals("confirmed");
            if (confirmed != (item.reservation() != null) || (confirmed && (item.price() == null
                    || !item.reservation().covers(item.source().quantity())))) {
                throw new IllegalArgumentException("Неверная цена или резерв заказа.");
            }
        }
    }
}
