package com.smartops.timeseries;

import com.smartops.core.EnergyAggregationMode;
import com.smartops.core.EnergySnapshot;
import com.smartops.core.PointQuality;
import com.smartops.core.TelemetryRecord;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

abstract class AbstractTelemetryStoreService implements TelemetryStoreService {

    private final JdbcTemplate businessJdbcTemplate;

    protected AbstractTelemetryStoreService(JdbcTemplate businessJdbcTemplate) {
        this.businessJdbcTemplate = businessJdbcTemplate;
    }

    @Override
    public EnergySnapshot buildEnergySnapshot(String projectId) {
        EnergyComputation computation = computeEnergy(projectId);
        double baselineDelta = computation.baselineDailyKwh() == 0
                ? 0
                : ((computation.todayKwh() - computation.baselineDailyKwh()) / computation.baselineDailyKwh()) * 100.0;
        return new EnergySnapshot(
                projectId,
                round(computation.todayKwh()),
                round(computation.monthKwh()),
                round(baselineDelta),
                computation.anomalyCount()
        );
    }

    @Override
    public List<Map<String, Object>> hourlyTrend(String projectId) {
        EnergyComputation computation = computeEnergy(projectId);
        List<Map<String, Object>> rows = new ArrayList<>();
        computation.hourlyKwh().forEach((hour, value) -> rows.add(Map.of("hour", hour, "value", round(value))));
        return rows;
    }

    protected abstract List<TelemetryRecord> fetchProjectRecords(String projectId);

    private EnergyComputation computeEnergy(String projectId) {
        List<EnergyPointConfig> energyPoints = loadEnergyPoints(projectId);
        Map<Integer, Double> hourlyKwh = new TreeMap<>();
        for (int hour = 0; hour < 24; hour++) {
            hourlyKwh.put(hour, 0.0);
        }
        if (energyPoints.isEmpty()) {
            return new EnergyComputation(0.0, 0.0, 0.0, 0.0, hourlyKwh);
        }

        Map<String, EnergyPointConfig> energyPointByCode = new HashMap<>();
        for (EnergyPointConfig energyPoint : energyPoints) {
            energyPointByCode.put(energyPoint.pointCode(), energyPoint);
        }

        Map<String, List<TelemetryRecord>> recordsByPoint = new HashMap<>();
        for (TelemetryRecord record : fetchProjectRecords(projectId)) {
            if (record.quality() != PointQuality.GOOD) {
                continue;
            }
            if (!energyPointByCode.containsKey(record.pointCode())) {
                continue;
            }
            recordsByPoint.computeIfAbsent(record.pointCode(), ignored -> new ArrayList<>()).add(record);
        }

        LocalDate today = LocalDate.now();
        YearMonth currentMonth = YearMonth.from(today);
        double todayKwh = 0.0;
        double monthKwh = 0.0;
        double baselineDailyKwh = energyPoints.stream()
                .map(EnergyPointConfig::baselineDailyKwh)
                .filter(value -> value != null && value > 0)
                .mapToDouble(Double::doubleValue)
                .sum();
        long anomalyCount = 0L;

        for (EnergyPointConfig config : energyPoints) {
            List<TelemetryRecord> records = recordsByPoint.getOrDefault(config.pointCode(), List.of());
            anomalyCount += countAnomalies(records, config);
            EnergyTotals totals = switch (config.energyAggregationMode()) {
                case CUMULATIVE_DELTA -> accumulateCumulative(records, today, currentMonth, hourlyKwh);
                case POWER_INTEGRAL -> integratePower(records, today, currentMonth, hourlyKwh);
                case NONE -> EnergyTotals.zero();
            };
            todayKwh += totals.todayKwh();
            monthKwh += totals.monthKwh();
        }

        return new EnergyComputation(todayKwh, monthKwh, baselineDailyKwh, anomalyCount, hourlyKwh);
    }

    private List<EnergyPointConfig> loadEnergyPoints(String projectId) {
        return businessJdbcTemplate.query(
                """
                select point_code, energy_aggregation_mode, baseline_daily_kwh, high_threshold
                from point_definitions
                where project_id = ? and include_in_energy = true
                order by point_code
                """,
                (rs, rowNum) -> new EnergyPointConfig(
                        rs.getString("point_code"),
                        EnergyAggregationMode.valueOf(rs.getString("energy_aggregation_mode")),
                        (Double) rs.getObject("baseline_daily_kwh"),
                        (Double) rs.getObject("high_threshold")
                ),
                projectId
        );
    }

    private long countAnomalies(List<TelemetryRecord> records, EnergyPointConfig config) {
        if (config.highThreshold() == null) {
            return 0L;
        }
        return records.stream()
                .filter(record -> record.value() > config.highThreshold())
                .count();
    }

    private EnergyTotals accumulateCumulative(
            List<TelemetryRecord> records,
            LocalDate today,
            YearMonth currentMonth,
            Map<Integer, Double> hourlyKwh
    ) {
        if (records.size() < 2) {
            return EnergyTotals.zero();
        }

        double todayTotal = 0.0;
        double monthTotal = 0.0;
        TelemetryRecord previous = records.get(0);

        for (int index = 1; index < records.size(); index++) {
            TelemetryRecord current = records.get(index);
            double delta = current.value() - previous.value();
            if (delta < 0) {
                delta = Math.max(current.value(), 0.0);
            }
            if (delta <= 0) {
                previous = current;
                continue;
            }

            LocalDate currentDate = recordDate(current.ts());
            if (YearMonth.from(currentDate).equals(currentMonth)) {
                monthTotal += delta;
            }
            if (currentDate.equals(today)) {
                todayTotal += delta;
                hourlyKwh.merge(recordHour(current.ts()), delta, Double::sum);
            }
            previous = current;
        }

        return new EnergyTotals(todayTotal, monthTotal);
    }

    private EnergyTotals integratePower(
            List<TelemetryRecord> records,
            LocalDate today,
            YearMonth currentMonth,
            Map<Integer, Double> hourlyKwh
    ) {
        if (records.size() < 2) {
            return EnergyTotals.zero();
        }

        double todayTotal = 0.0;
        double monthTotal = 0.0;

        for (int index = 1; index < records.size(); index++) {
            TelemetryRecord previous = records.get(index - 1);
            TelemetryRecord current = records.get(index);
            double elapsedHours = (current.ts() - previous.ts()) / 3_600_000.0;
            if (elapsedHours <= 0) {
                continue;
            }

            double intervalKwh = ((previous.value() + current.value()) / 2.0) * elapsedHours;
            if (intervalKwh <= 0) {
                continue;
            }

            LocalDate currentDate = recordDate(current.ts());
            if (YearMonth.from(currentDate).equals(currentMonth)) {
                monthTotal += intervalKwh;
            }
            if (currentDate.equals(today)) {
                todayTotal += intervalKwh;
                hourlyKwh.merge(recordHour(current.ts()), intervalKwh, Double::sum);
            }
        }

        return new EnergyTotals(todayTotal, monthTotal);
    }

    private LocalDate recordDate(long timestamp) {
        return Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private int recordHour(long timestamp) {
        return Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).getHour();
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record EnergyPointConfig(
            String pointCode,
            EnergyAggregationMode energyAggregationMode,
            Double baselineDailyKwh,
            Double highThreshold
    ) {
    }

    private record EnergyTotals(double todayKwh, double monthKwh) {
        private static EnergyTotals zero() {
            return new EnergyTotals(0.0, 0.0);
        }
    }

    private record EnergyComputation(
            double todayKwh,
            double monthKwh,
            double baselineDailyKwh,
            double anomalyCount,
            Map<Integer, Double> hourlyKwh
    ) {
    }
}
