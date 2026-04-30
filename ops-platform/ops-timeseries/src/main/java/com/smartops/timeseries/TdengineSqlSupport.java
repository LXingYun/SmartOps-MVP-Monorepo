package com.smartops.timeseries;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.CRC32;

public final class TdengineSqlSupport {

    public static final String STABLE_NAME = "telemetry_points";

    private TdengineSqlSupport() {
    }

    public static String telemetryTableName(String projectId, String deviceId, String pointCode) {
        String raw = projectId + "_" + deviceId + "_" + pointCode;
        String normalized = raw.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_]", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_+", "")
                .replaceAll("_+$", "");
        if (normalized.isBlank()) {
            normalized = "point";
        }
        String prefix = normalized.length() > 36 ? normalized.substring(0, 36) : normalized;
        return "pt_" + prefix + "_" + checksum(raw);
    }

    public static String appendDatabase(String jdbcUrl, String database) {
        String trimmed = jdbcUrl == null ? "" : jdbcUrl.trim();
        if (trimmed.isBlank()) {
            throw new IllegalArgumentException("TDengine JDBC URL must not be blank.");
        }
        int schemeIndex = trimmed.indexOf("://");
        int start = schemeIndex >= 0 ? schemeIndex + 3 : 0;
        int queryIndex = trimmed.indexOf('?', start);
        String query = queryIndex >= 0 ? trimmed.substring(queryIndex) : "";
        String base = queryIndex >= 0 ? trimmed.substring(0, queryIndex) : trimmed;
        int pathIndex = base.indexOf('/', start);
        if (pathIndex >= 0) {
            base = base.substring(0, pathIndex);
        }
        return base + "/" + database + query;
    }

    public static String baseJdbcUrl(String jdbcUrl) {
        String trimmed = jdbcUrl == null ? "" : jdbcUrl.trim();
        if (trimmed.isBlank()) {
            throw new IllegalArgumentException("TDengine JDBC URL must not be blank.");
        }
        int schemeIndex = trimmed.indexOf("://");
        int start = schemeIndex >= 0 ? schemeIndex + 3 : 0;
        int queryIndex = trimmed.indexOf('?', start);
        String query = queryIndex >= 0 ? trimmed.substring(queryIndex) : "";
        String base = queryIndex >= 0 ? trimmed.substring(0, queryIndex) : trimmed;
        int pathIndex = base.indexOf('/', start);
        if (pathIndex >= 0) {
            base = base.substring(0, pathIndex);
        }
        return base + query;
    }

    public static String sqlString(String value) {
        return "'" + (value == null ? "" : value.replace("'", "''")) + "'";
    }

    private static String checksum(String value) {
        CRC32 crc32 = new CRC32();
        crc32.update(value.getBytes(StandardCharsets.UTF_8));
        return Long.toHexString(crc32.getValue());
    }
}
