package com.smartops.api;

import com.smartops.OperationsPlatformApplication;
import com.smartops.core.PointQuality;
import com.smartops.core.TelemetryRecord;
import com.smartops.timeseries.TdengineSqlSupport;
import com.smartops.timeseries.TelemetryStoreService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        classes = OperationsPlatformApplication.class,
        properties = {
                "smartops.tdengine.enabled=true",
                "smartops.tdengine.jdbc-url=jdbc:TAOS-RS://localhost:6041",
                "smartops.tdengine.database=smartops_ts",
                "smartops.tdengine.auto-init=false",
                "smartops.neuronex.enabled=false",
                "smartops.mqtt.ingest.enabled=false",
                "smartops.mqtt.publish.enabled=false"
        }
)
@AutoConfigureMockMvc
class TdenginePlatformFlowTest {

    private static final Pattern CREATE_TABLE_PATTERN = Pattern.compile(
            "create table if not exists\\s+([a-z0-9_]+)\\s+using\\s+telemetry_points\\s+tags\\s*\\((.*)\\)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern INSERT_TABLE_PATTERN = Pattern.compile(
            "insert into\\s+([a-z0-9_]+)\\s*\\(",
            Pattern.CASE_INSENSITIVE
    );

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TelemetryStoreService telemetryStoreService;

    @MockBean(name = "tdengineJdbcTemplate")
    private JdbcTemplate tdengineJdbcTemplate;

    @SuppressWarnings("unused")
    @MockBean(name = "tdengineAdminJdbcTemplate")
    private JdbcTemplate tdengineAdminJdbcTemplate;

    private final Map<String, PointIdentity> tableMappings = new HashMap<>();
    private final List<TelemetryRecord> tdengineRows = new ArrayList<>();

    @BeforeEach
    void configureTdengineMock() {
        tableMappings.clear();
        tdengineRows.clear();
        Mockito.reset(tdengineJdbcTemplate, tdengineAdminJdbcTemplate);
        clearEnsuredTables();

        doAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            Matcher matcher = CREATE_TABLE_PATTERN.matcher(sql);
            if (matcher.find()) {
                String tableName = matcher.group(1);
                List<String> tags = parseTags(matcher.group(2));
                tableMappings.put(tableName, new PointIdentity(tags.get(0), tags.get(1), tags.get(2)));
            }
            return null;
        }).when(tdengineJdbcTemplate).execute(anyString());

        doAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            Matcher matcher = INSERT_TABLE_PATTERN.matcher(sql);
            if (!matcher.find()) {
                throw new IllegalStateException("Unexpected TDengine insert SQL: " + sql);
            }
            String tableName = matcher.group(1);
            PointIdentity identity = tableMappings.get(tableName);
            if (identity == null) {
                throw new IllegalStateException("Missing table tags for TDengine table " + tableName);
            }
            long ts = ((Number) invocation.getArgument(1)).longValue();
            double value = ((Number) invocation.getArgument(2)).doubleValue();
            String quality = invocation.getArgument(3, String.class);
            String unit = invocation.getArgument(4, String.class);
            tdengineRows.removeIf(row ->
                    row.projectId().equals(identity.projectId())
                            && row.deviceId().equals(identity.deviceId())
                            && row.pointCode().equals(identity.pointCode())
                            && row.ts() == ts
            );
            tdengineRows.add(new TelemetryRecord(
                    identity.projectId(),
                    identity.deviceId(),
                    identity.pointCode(),
                    ts,
                    value,
                    PointQuality.valueOf(quality),
                    unit
            ));
            return 1;
        }).when(tdengineJdbcTemplate).update(anyString(), any(), any(), any(), any());

        when(tdengineJdbcTemplate.query(anyString(), any(RowMapper.class), any())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class).toLowerCase();
            String projectId = invocation.getArgument(2, String.class);
            List<TelemetryRecord> filtered = tdengineRows.stream()
                    .filter(row -> projectId.equals(row.projectId()))
                    .toList();
            if (sql.contains("order by ts desc")) {
                return filtered.stream()
                        .sorted(Comparator.comparingLong(TelemetryRecord::ts).reversed())
                        .limit(50)
                        .toList();
            }
            return filtered.stream()
                    .sorted(Comparator.comparing(TelemetryRecord::pointCode).thenComparingLong(TelemetryRecord::ts))
                    .toList();
        });
    }

    @SuppressWarnings("unchecked")
    private void clearEnsuredTables() {
        Object ensuredTables = ReflectionTestUtils.getField(telemetryStoreService, "ensuredTables");
        if (ensuredTables instanceof java.util.Set<?> tableSet) {
            ((java.util.Set<String>) tableSet).clear();
        }
    }

    @Test
    void telemetryEndpointWritesAndReadsThroughTdengineStore() throws Exception {
        assertThat(telemetryStoreService.getClass().getSimpleName()).isEqualTo("TdengineTelemetryStoreService");

        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "projectId": "project-shanghai-mall",
                                  "deviceId": "light-panel-01",
                                  "ts": 1714406400000,
                                  "points": [
                                    {
                                      "pointCode": "lighting_zone_l1_kw",
                                      "value": 12.5,
                                      "quality": "GOOD",
                                      "unit": "kW",
                                      "scale": 1.0
                                    },
                                    {
                                      "pointCode": "lighting_zone_l1_state",
                                      "value": 1.0,
                                      "quality": "GOOD",
                                      "unit": "state",
                                      "scale": 1.0
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("accepted"))
                .andExpect(jsonPath("$.pointCount").value(2));

        String token = login();

        mockMvc.perform(get("/api/telemetry/project-shanghai-mall")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].projectId").value("project-shanghai-mall"))
                .andExpect(jsonPath("$[0].pointCode").exists());

        assertThat(tdengineRows)
                .extracting(row -> row.pointCode() + ":" + row.value())
                .contains("lighting_zone_l1_kw:12.5", "lighting_zone_l1_state:1.0");
        assertThat(tableMappings).containsKey(TdengineSqlSupport.telemetryTableName(
                "project-shanghai-mall",
                "light-panel-01",
                "lighting_zone_l1_kw"
        ));
    }

    @Test
    void overviewUsesTdengineBackedEnergyCalculations() throws Exception {
        long hour0 = startOfToday();
        long hour1 = hour0 + 3_600_000L;
        long hour2 = hour1 + 3_600_000L;
        long hour3 = hour2 + 3_600_000L;

        postTelemetry("meter-chiller-01", hour0, "chiller_01_kwh_total", 1000.0, "kWh");
        postTelemetry("meter-chiller-01", hour1, "chiller_01_kwh_total", 1010.0, "kWh");
        postTelemetry("meter-chiller-01", hour2, "chiller_01_kwh_total", 1025.0, "kWh");
        postTelemetry("meter-chiller-01", hour3, "chiller_01_kwh_total", 3000.0, "kWh", "BAD");

        postTelemetry("light-panel-01", hour0, "lighting_zone_l1_kw", 10.0, "kW");
        postTelemetry("light-panel-01", hour1, "lighting_zone_l1_kw", 14.0, "kW");
        postTelemetry("light-panel-01", hour2, "lighting_zone_l1_kw", 8.0, "kW");
        postTelemetry("light-panel-01", hour3, "lighting_zone_l1_kw", 80.0, "kW", "BAD");

        String token = login();

        mockMvc.perform(get("/api/overview")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.energy.projectId").value("project-shanghai-mall"))
                .andExpect(jsonPath("$.energy.todayKwh").value(48.0))
                .andExpect(jsonPath("$.energy.monthKwh").value(48.0))
                .andExpect(jsonPath("$.hourlyTrend[1].value").value(22.0))
                .andExpect(jsonPath("$.hourlyTrend[2].value").value(26.0));
    }

    private void postTelemetry(String deviceId, long ts, String pointCode, double value, String unit) throws Exception {
        postTelemetry(deviceId, ts, pointCode, value, unit, "GOOD");
    }

    private void postTelemetry(String deviceId, long ts, String pointCode, double value, String unit, String quality) throws Exception {
        mockMvc.perform(post("/api/telemetry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "projectId": "project-shanghai-mall",
                                  "deviceId": "%s",
                                  "ts": %d,
                                  "points": [
                                    {
                                      "pointCode": "%s",
                                      "value": %s,
                                      "quality": "%s",
                                      "unit": "%s",
                                      "scale": 1.0
                                    }
                                  ]
                                }
                                """.formatted(deviceId, ts, pointCode, Double.toString(value), quality, unit)))
                .andExpect(status().isOk());
    }

    private String login() throws Exception {
        String responseBody = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "ops.admin",
                                  "password": "smartops123"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return responseBody.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
    }

    private long startOfToday() {
        return LocalDate.now()
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
    }

    private List<String> parseTags(String raw) {
        String cleaned = raw.trim();
        if (cleaned.isEmpty()) {
            return List.of();
        }
        return java.util.Arrays.stream(cleaned.split(","))
                .map(String::trim)
                .map(value -> value.substring(1, value.length() - 1).replace("''", "'"))
                .toList();
    }

    private record PointIdentity(String projectId, String deviceId, String pointCode) {
    }
}
