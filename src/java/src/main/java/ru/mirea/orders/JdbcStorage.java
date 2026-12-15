package ru.mirea.orders;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

final class JdbcStorage implements OrderStorage {
    private static Connection connect() throws SQLException {
        Map<String, String> env = System.getenv();
        Properties options = new Properties();
        options.setProperty("user", env.getOrDefault("PGUSER", "electronics_app"));
        if (env.containsKey("PGPASSWORD")) options.setProperty("password", env.get("PGPASSWORD"));
        options.setProperty("connectTimeout", "5");
        String url = "jdbc:postgresql://" + env.getOrDefault("PGHOST", "127.0.0.1")
                + ":" + env.getOrDefault("PGPORT", "5432") + "/" + env.getOrDefault("PGDATABASE", "electronics_sell");
        return DriverManager.getConnection(url, options);
    }

    @Override
    public Map<Long, String> list() throws SQLException {
        Map<Long, String> rows = new LinkedHashMap<>();
        try (Connection db = connect();
             PreparedStatement query = db.prepareStatement("SELECT request_id, status FROM requests ORDER BY request_id");
             ResultSet rs = query.executeQuery()) {
            while (rs.next()) rows.put(rs.getLong(1), rs.getString(2));
        }
        return rows;
    }

    @Override
    public RequestResult show(long id) throws SQLException {
        return execute(id, null);
    }

    @Override
    public RequestResult process(long id, Instant at) throws SQLException {
        return execute(id, at);
    }

    private RequestResult execute(long id, Instant at) throws SQLException {
        boolean write = at != null;
        try (Connection db = connect()) {
            db.setReadOnly(!write);
            // После ожидания блокировки нужно увидеть уже зафиксированное списание.
            db.setTransactionIsolation(write ? Connection.TRANSACTION_READ_COMMITTED
                    : Connection.TRANSACTION_REPEATABLE_READ);
            db.setAutoCommit(false);
            try {
                ShopData data = new JdbcReader(db).load(id, write);
                Request request = data.request(id);
                Long orderId = request.order() == null ? null : request.order().id();
                if (write && !request.isFinal()) {
                    int previousChecks = data.checks().size();
                    OrderProcessingService service = new OrderProcessingService(data,
                            new RequestDataCheck(data.checkType("request_data")),
                            new StockAvailabilityCheck(data.checkType("stock")));
                    service.processRequest(request, at);
                    orderId = new JdbcWriter(db).save(request, orderId, data.checks(), previousChecks);
                }
                RequestResult result = new RequestResult(request, data.checks(), orderId);
                db.commit();
                return result;
            } catch (SQLException | RuntimeException error) {
                try {
                    db.rollback();
                } catch (SQLException rollbackError) {
                    error.addSuppressed(rollbackError);
                }
                throw error;
            }
        }
    }
}
