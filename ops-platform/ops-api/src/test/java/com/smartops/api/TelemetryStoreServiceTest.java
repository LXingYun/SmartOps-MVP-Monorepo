package com.smartops.api;

import com.smartops.OperationsPlatformApplication;
import com.smartops.core.EnergySnapshot;
import com.smartops.core.PointQuality;
import com.smartops.timeseries.TelemetryStoreService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = OperationsPlatformApplication.class)
class TelemetryStoreServiceTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TelemetryStoreService telemetryStoreService;

    @BeforeEach
    void clearTelemetry() {
        jdbcTemplate.update("delete from telemetry_records");
    }

    @Test
    void computesEnergyUsingConfiguredAggregationModesAndIgnoresBadQuality() {
        long hour0 = startOfToday();
        long hour1 = hour0 + 3_600_000L;
        long hour2 = hour1 + 3_600_000L;
        long hour3 = hour2 + 3_600_000L;

        insertTelemetry("meter-chiller-01", "chiller_01_kwh_total", hour0, 1000.0, PointQuality.GOOD, "kWh");
        insertTelemetry("meter-chiller-01", "chiller_01_kwh_total", hour1, 1010.0, PointQuality.GOOD, "kWh");
        insertTelemetry("meter-chiller-01", "chiller_01_kwh_total", hour2, 1025.0, PointQuality.GOOD, "kWh");
        insertTelemetry("meter-chiller-01", "chiller_01_kwh_total", hour3, 3000.0, PointQuality.BAD, "kWh");

        insertTelemetry("light-panel-01", "lighting_zone_l1_kw", hour0, 10.0, PointQuality.GOOD, "kW");
        insertTelemetry("light-panel-01", "lighting_zone_l1_kw", hour1, 14.0, PointQuality.GOOD, "kW");
        insertTelemetry("light-panel-01", "lighting_zone_l1_kw", hour2, 8.0, PointQuality.GOOD, "kW");
        insertTelemetry("light-panel-01", "lighting_zone_l1_kw", hour3, 80.0, PointQuality.BAD, "kW");

        EnergySnapshot snapshot = telemetryStoreService.buildEnergySnapshot("project-shanghai-mall");

        assertThat(snapshot.todayKwh()).isEqualTo(48.0);
        assertThat(snapshot.monthKwh()).isEqualTo(48.0);
        assertThat(snapshot.baselineDeltaPercent()).isEqualTo(-98.0);
        assertThat(snapshot.anomalyCount()).isEqualTo(0.0);

        List<Map<String, Object>> trend = telemetryStoreService.hourlyTrend("project-shanghai-mall");
        assertThat(trend).hasSize(24);
        assertThat(valueAtHour(trend, 0)).isEqualTo(0.0);
        assertThat(valueAtHour(trend, 1)).isEqualTo(22.0);
        assertThat(valueAtHour(trend, 2)).isEqualTo(26.0);
        assertThat(valueAtHour(trend, 3)).isEqualTo(0.0);
    }

    @Test
    void treatsMeterResetAsFreshAccumulationInsteadOfNegativeEnergy() {
        long hour0 = startOfToday();
        long hour1 = hour0 + 3_600_000L;
        long hour2 = hour1 + 3_600_000L;

        insertTelemetry("meter-chiller-01", "chiller_01_kwh_total", hour0, 100.0, PointQuality.GOOD, "kWh");
        insertTelemetry("meter-chiller-01", "chiller_01_kwh_total", hour1, 120.0, PointQuality.GOOD, "kWh");
        insertTelemetry("meter-chiller-01", "chiller_01_kwh_total", hour2, 5.0, PointQuality.GOOD, "kWh");

        EnergySnapshot snapshot = telemetryStoreService.buildEnergySnapshot("project-shanghai-mall");
        List<Map<String, Object>> trend = telemetryStoreService.hourlyTrend("project-shanghai-mall");

        assertThat(snapshot.todayKwh()).isEqualTo(25.0);
        assertThat(snapshot.monthKwh()).isEqualTo(25.0);
        assertThat(valueAtHour(trend, 1)).isEqualTo(20.0);
        assertThat(valueAtHour(trend, 2)).isEqualTo(5.0);
    }

    private void insertTelemetry(
            String deviceId,
            String pointCode,
            long timestamp,
            double value,
            PointQuality quality,
            String unit
    ) {
        jdbcTemplate.update(
                """
                insert into telemetry_records (project_id, device_id, point_code, ts, reading_value, quality, unit)
                values (?, ?, ?, ?, ?, ?, ?)
                """,
                "project-shanghai-mall",
                deviceId,
                pointCode,
                timestamp,
                value,
                quality.name(),
                unit
        );
    }

    private long startOfToday() {
        return LocalDate.now()
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
    }

    private double valueAtHour(List<Map<String, Object>> trend, int hour) {
        return trend.stream()
                .filter(item -> ((Number) item.get("hour")).intValue() == hour)
                .map(item -> ((Number) item.get("value")).doubleValue())
                .findFirst()
                .orElseThrow();
    }
}
