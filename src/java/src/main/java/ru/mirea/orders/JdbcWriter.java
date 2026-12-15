package ru.mirea.orders;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class JdbcWriter {
    private final Connection db;

    JdbcWriter(Connection db) { this.db = db; }

    // Номера новых объектов ShopData локальны. Реальные ключи выдаёт PostgreSQL.
    Long save(Request request, Long existingId, List<CheckResult> checks, int previousChecks) throws SQLException {
        update("UPDATE requests SET status = ? WHERE request_id = ?", request.status(), request.id());
        Order order = request.order();
        Long orderId = existingId;
        Map<OrderItem, Long> ids = new HashMap<>();
        if (order != null) {
            if (existingId == null) {
                orderId = insert("INSERT INTO orders(request_id, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?) RETURNING order_id",
                        request.id(), order.status(), order.createdAt(), order.updatedAt());
            } else {
                update("UPDATE orders SET status = ?, updated_at = ? WHERE order_id = ?",
                        order.status(), order.updatedAt(), orderId);
            }
            for (OrderItem item : order.items()) {
                long id = item.id();
                if (existingId == null) {
                    id = insert("INSERT INTO order_items(order_id, request_item_id, price) "
                            + "VALUES (?, ?, ?) RETURNING order_item_id", orderId, item.source().id(), item.price());
                } else {
                    update("UPDATE order_items SET price = ? WHERE order_item_id = ?", item.price(), id);
                }
                ids.put(item, id);
                Reservation reservation = item.reservation();
                if (reservation != null) {
                    update("UPDATE stocks SET available_quantity = available_quantity - ?, updated_at = ? "
                            + "WHERE product_id = ? AND available_quantity >= ?", reservation.quantity(),
                            reservation.reservedAt(), item.source().productId(), reservation.quantity());
                    update("INSERT INTO reservations(order_item_id, reserved_quantity, reserved_at) VALUES (?, ?, ?)",
                            id, reservation.quantity(), reservation.reservedAt());
                }
            }
        }
        for (CheckResult check : checks.subList(previousChecks, checks.size())) {
            update("INSERT INTO check_results(request_id, check_type_id, order_item_id, is_passed, message, checked_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?)", check.request() == null ? null : request.id(), check.type().id(),
                    ids.get(check.orderItem()), check.isPassed(), check.message(), check.checkedAt());
        }
        return orderId;
    }

    private static void bind(PreparedStatement statement, Object[] values) throws SQLException {
        for (int i = 0; i < values.length; i++) {
            Object value = values[i];
            statement.setObject(i + 1, value instanceof Instant ? Timestamp.from((Instant) value) : value);
        }
    }

    private long insert(String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            bind(statement, values);
            try (ResultSet keys = statement.executeQuery()) {
                if (!keys.next()) throw new SQLException("Не получен ключ записи.");
                return keys.getLong(1);
            }
        }
    }

    private void update(String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            bind(statement, values);
            if (statement.executeUpdate() != 1) throw new SQLException("Ожидалось изменение одной строки.");
        }
    }
}
