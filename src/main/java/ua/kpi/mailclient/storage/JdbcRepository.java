package ua.kpi.mailclient.storage;

import ua.kpi.mailclient.domain.Importance;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public abstract class JdbcRepository<T> {
    protected final Database db;

    protected JdbcRepository(Database db) {
        this.db = Objects.requireNonNull(db);
    }

    protected abstract T map(ResultSet rs) throws SQLException;

    protected List<T> list(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                List<T> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(map(rs));
                }
                return result;
            }
        }
    }

    protected Optional<T> one(Connection c, String sql, Object... params) throws SQLException {
        List<T> result = list(c, sql, params);
        return result.isEmpty() ? Optional.empty() : Optional.of(result.get(0));
    }

    protected static Optional<Long> insertReturningId(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty();
            }
        }
    }

    protected static int update(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            return ps.executeUpdate();
        }
    }

    protected static void bind(PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, toSql(params[i]));
        }
    }

    private static Object toSql(Object value) {
        if (value instanceof Importance importance) {
            return importance.code();
        }
        if (value instanceof Enum<?> e) {
            return e.name();
        }
        if (value instanceof Instant instant) {
            return instant.toEpochMilli();
        }
        if (value instanceof Boolean b) {
            return b ? 1 : 0;
        }
        if (value instanceof Path path) {
            return path.toString();
        }
        return value;
    }

    protected static Long getLong(ResultSet rs, String column) throws SQLException {
        long v = rs.getLong(column);
        return rs.wasNull() ? null : v;
    }

    protected static Instant getInstant(ResultSet rs, String column) throws SQLException {
        Long v = getLong(rs, column);
        return v == null ? null : Instant.ofEpochMilli(v);
    }

    protected static Path getPath(ResultSet rs, String column) throws SQLException {
        String v = rs.getString(column);
        return v == null ? null : Path.of(v);
    }
}
