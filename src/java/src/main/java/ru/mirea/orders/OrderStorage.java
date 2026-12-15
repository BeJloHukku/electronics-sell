package ru.mirea.orders;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Map;

interface OrderStorage {
    Map<Long, String> list() throws IOException, SQLException;
    RequestResult show(long id) throws IOException, SQLException;
    RequestResult process(long id, Instant at) throws IOException, SQLException;
}
