package com.smartops.api;

import com.smartops.timeseries.TdengineSqlSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TdengineSqlSupportTest {

    @Test
    void buildsDeterministicPointTableName() {
        String tableName = TdengineSqlSupport.telemetryTableName(
                "project-shanghai-mall",
                "light-panel-01",
                "lighting.zone/L1 kw"
        );

        assertThat(tableName).startsWith("pt_project_shanghai_mall_light_panel");
        assertThat(tableName).matches("pt_[a-z0-9_]+_[0-9a-f]+");
        assertThat(tableName).isEqualTo(TdengineSqlSupport.telemetryTableName(
                "project-shanghai-mall",
                "light-panel-01",
                "lighting.zone/L1 kw"
        ));
    }

    @Test
    void appendsDatabaseWhilePreservingQueryParameters() {
        assertThat(TdengineSqlSupport.appendDatabase(
                "jdbc:TAOS-RS://tdengine:6041?charset=UTF-8",
                "smartops_ts"
        )).isEqualTo("jdbc:TAOS-RS://tdengine:6041/smartops_ts?charset=UTF-8");

        assertThat(TdengineSqlSupport.baseJdbcUrl(
                "jdbc:TAOS-RS://tdengine:6041/some_db?charset=UTF-8"
        )).isEqualTo("jdbc:TAOS-RS://tdengine:6041?charset=UTF-8");
    }
}
