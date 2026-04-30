package com.smartops.admin;

import com.smartops.core.AssetNode;
import com.smartops.core.AssetType;
import com.smartops.core.EnergyAggregationMode;
import com.smartops.core.PointDefinition;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.List;

@Service
public class AssetCatalogService {

    private final JdbcTemplate jdbcTemplate;

    public AssetCatalogService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    void seedIfEmpty() {
        Integer count = jdbcTemplate.queryForObject("select count(*) from asset_nodes", Integer.class);
        if (count != null && count > 0) {
            backfillSeedPointMetadata();
            return;
        }

        saveAsset(new AssetNode("project-shanghai-mall", null, "project-shanghai-mall", "Shanghai Mall", AssetType.PROJECT, "PROJECT", false));
        saveAsset(new AssetNode("building-a", "project-shanghai-mall", "project-shanghai-mall", "Building A", AssetType.BUILDING, "BLDG", false));
        saveAsset(new AssetNode("hvac-system-1", "building-a", "project-shanghai-mall", "HVAC Main Loop", AssetType.SYSTEM, "HVAC", false));
        saveAsset(new AssetNode("lighting-zone-l1", "building-a", "project-shanghai-mall", "Lighting Zone L1", AssetType.ZONE, "LIGHTING", true));
        saveAsset(new AssetNode("meter-chiller-01", "hvac-system-1", "project-shanghai-mall", "Chiller Meter 01", AssetType.DEVICE, "ENERGY", false));
        saveAsset(new AssetNode("light-panel-01", "lighting-zone-l1", "project-shanghai-mall", "Lighting Panel 01", AssetType.DEVICE, "LIGHTING", true));

        upsertPoint(new PointDefinition("chiller_01_kwh_total", "meter-chiller-01", "project-shanghai-mall", "Chiller 01 Accumulated kWh", "kWh", 1.0, 4200.0, 0.0, false, EnergyAggregationMode.CUMULATIVE_DELTA, true, 1800.0));
        upsertPoint(new PointDefinition("ahu_supply_temp", "hvac-system-1", "project-shanghai-mall", "AHU Supply Temperature", "C", 1.0, 28.0, 10.0, false, EnergyAggregationMode.NONE, false, null));
        upsertPoint(new PointDefinition("lighting_zone_l1_state", "light-panel-01", "project-shanghai-mall", "Lighting Zone L1 State", "state", 1.0, 1.0, 0.0, true, EnergyAggregationMode.NONE, false, null));
        upsertPoint(new PointDefinition("lighting_zone_l1_kw", "light-panel-01", "project-shanghai-mall", "Lighting Zone L1 Power", "kW", 1.0, 65.0, 0.0, false, EnergyAggregationMode.POWER_INTEGRAL, true, 600.0));
        upsertPoint(new PointDefinition("meter_chiller_01_kw", "meter-chiller-01", "project-shanghai-mall", "Chiller 01 Instantaneous Power", "kW", 1.0, 180.0, 0.0, false, EnergyAggregationMode.NONE, false, null));
        backfillSeedPointMetadata();
    }

    public List<AssetNode> listAssets() {
        return jdbcTemplate.query(
                "select id, parent_id, project_id, name, type, system_code, low_risk_writable from asset_nodes order by id",
                (rs, rowNum) -> new AssetNode(
                        rs.getString("id"),
                        rs.getString("parent_id"),
                        rs.getString("project_id"),
                        rs.getString("name"),
                        AssetType.valueOf(rs.getString("type")),
                        rs.getString("system_code"),
                        rs.getBoolean("low_risk_writable")
                )
        );
    }

    public List<PointDefinition> listPoints() {
        return jdbcTemplate.query(
                """
                select point_code, device_id, project_id, display_name, unit, scale, high_threshold, low_threshold,
                       low_risk_writable, energy_aggregation_mode, include_in_energy, baseline_daily_kwh
                from point_definitions
                order by point_code
                """,
                (rs, rowNum) -> new PointDefinition(
                        rs.getString("point_code"),
                        rs.getString("device_id"),
                        rs.getString("project_id"),
                        rs.getString("display_name"),
                        rs.getString("unit"),
                        rs.getDouble("scale"),
                        (Double) rs.getObject("high_threshold"),
                        (Double) rs.getObject("low_threshold"),
                        rs.getBoolean("low_risk_writable"),
                        EnergyAggregationMode.valueOf(rs.getString("energy_aggregation_mode")),
                        rs.getBoolean("include_in_energy"),
                        (Double) rs.getObject("baseline_daily_kwh")
                )
        );
    }

    public PointDefinition findPoint(String pointCode) {
        List<PointDefinition> results = jdbcTemplate.query(
                """
                select point_code, device_id, project_id, display_name, unit, scale, high_threshold, low_threshold,
                       low_risk_writable, energy_aggregation_mode, include_in_energy, baseline_daily_kwh
                from point_definitions where point_code = ?
                """,
                (rs, rowNum) -> new PointDefinition(
                        rs.getString("point_code"),
                        rs.getString("device_id"),
                        rs.getString("project_id"),
                        rs.getString("display_name"),
                        rs.getString("unit"),
                        rs.getDouble("scale"),
                        (Double) rs.getObject("high_threshold"),
                        (Double) rs.getObject("low_threshold"),
                        rs.getBoolean("low_risk_writable"),
                        EnergyAggregationMode.valueOf(rs.getString("energy_aggregation_mode")),
                        rs.getBoolean("include_in_energy"),
                        (Double) rs.getObject("baseline_daily_kwh")
                ),
                pointCode
        );
        return results.isEmpty() ? null : results.get(0);
    }

    public void upsertPoint(PointDefinition definition) {
        jdbcTemplate.update("delete from point_definitions where point_code = ?", definition.pointCode());
        jdbcTemplate.update(
                """
                insert into point_definitions
                (point_code, device_id, project_id, display_name, unit, scale, high_threshold, low_threshold,
                 low_risk_writable, energy_aggregation_mode, include_in_energy, baseline_daily_kwh)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                definition.pointCode(),
                definition.deviceId(),
                definition.projectId(),
                definition.displayName(),
                definition.unit(),
                definition.scale(),
                definition.highThreshold(),
                definition.lowThreshold(),
                definition.lowRiskWritable(),
                definition.energyAggregationMode().name(),
                definition.includeInEnergy(),
                definition.baselineDailyKwh()
        );
    }

    public List<String> validatePointImports(List<PointDefinition> imported) {
        List<String> issues = new ArrayList<>();
        for (PointDefinition definition : imported) {
            if (definition.pointCode() == null || definition.pointCode().isBlank()) {
                issues.add("pointCode is required");
            }
            if (definition.deviceId() == null || definition.deviceId().isBlank()) {
                issues.add("deviceId is required for " + definition.pointCode());
            }
            if (definition.includeInEnergy() && definition.energyAggregationMode() == EnergyAggregationMode.NONE) {
                issues.add("energyAggregationMode is required when includeInEnergy=true for " + definition.pointCode());
            }
            if (definition.baselineDailyKwh() != null && definition.baselineDailyKwh() < 0) {
                issues.add("baselineDailyKwh must be >= 0 for " + definition.pointCode());
            }
        }
        return issues;
    }

    private void backfillSeedPointMetadata() {
        jdbcTemplate.update(
                """
                update point_definitions
                set energy_aggregation_mode = ?, include_in_energy = ?, baseline_daily_kwh = ?
                where point_code = ?
                """,
                EnergyAggregationMode.CUMULATIVE_DELTA.name(),
                true,
                1800.0,
                "chiller_01_kwh_total"
        );
        jdbcTemplate.update(
                """
                update point_definitions
                set energy_aggregation_mode = ?, include_in_energy = ?, baseline_daily_kwh = ?
                where point_code = ?
                """,
                EnergyAggregationMode.POWER_INTEGRAL.name(),
                true,
                600.0,
                "lighting_zone_l1_kw"
        );
    }

    private void saveAsset(AssetNode assetNode) {
        jdbcTemplate.update(
                "insert into asset_nodes (id, parent_id, project_id, name, type, system_code, low_risk_writable) values (?, ?, ?, ?, ?, ?, ?)",
                assetNode.id(),
                assetNode.parentId(),
                assetNode.projectId(),
                assetNode.name(),
                assetNode.type().name(),
                assetNode.systemCode(),
                assetNode.lowRiskWritable()
        );
    }
}
