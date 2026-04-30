package com.smartops.api;

import com.smartops.timeseries.TdengineSqlSupport;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "smartops.tdengine", name = "enabled", havingValue = "true")
public class TdengineDatabaseInitializer {

    private final TdengineProperties properties;
    private final JdbcTemplate tdengineAdminJdbcTemplate;
    private final JdbcTemplate tdengineJdbcTemplate;

    public TdengineDatabaseInitializer(
            TdengineProperties properties,
            @Qualifier("tdengineAdminJdbcTemplate") JdbcTemplate tdengineAdminJdbcTemplate,
            @Qualifier("tdengineJdbcTemplate") JdbcTemplate tdengineJdbcTemplate
    ) {
        this.properties = properties;
        this.tdengineAdminJdbcTemplate = tdengineAdminJdbcTemplate;
        this.tdengineJdbcTemplate = tdengineJdbcTemplate;
    }

    @PostConstruct
    void initialize() {
        if (!properties.isAutoInit()) {
            return;
        }

        tdengineAdminJdbcTemplate.execute(
                "create database if not exists " + properties.getDatabase() + " precision 'ms' keep 3650"
        );
        tdengineJdbcTemplate.execute(
                "create stable if not exists " + TdengineSqlSupport.STABLE_NAME
                        + " (ts timestamp, reading_value double, quality binary(16), unit binary(32))"
                        + " tags (project_id binary(128), device_id binary(128), point_code binary(128))"
        );
    }
}
