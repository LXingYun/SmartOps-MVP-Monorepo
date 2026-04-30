package com.smartops.api;

import com.smartops.timeseries.TdengineSqlSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

@Configuration
@EnableConfigurationProperties(TdengineProperties.class)
public class TdengineConfiguration {

    private static final String TDENGINE_DRIVER = "com.taosdata.jdbc.rs.RestfulDriver";

    @Bean(name = "jdbcTemplate")
    @Primary
    @ConditionalOnMissingBean(name = "jdbcTemplate")
    public JdbcTemplate jdbcTemplate(@Qualifier("dataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean(name = "tdengineAdminJdbcTemplate")
    @ConditionalOnProperty(prefix = "smartops.tdengine", name = "enabled", havingValue = "true")
    public JdbcTemplate tdengineAdminJdbcTemplate(TdengineProperties properties) {
        return createJdbcTemplate(TdengineSqlSupport.baseJdbcUrl(properties.getJdbcUrl()), properties);
    }

    @Bean(name = "tdengineJdbcTemplate")
    @ConditionalOnProperty(prefix = "smartops.tdengine", name = "enabled", havingValue = "true")
    public JdbcTemplate tdengineJdbcTemplate(TdengineProperties properties) {
        return createJdbcTemplate(
                TdengineSqlSupport.appendDatabase(properties.getJdbcUrl(), properties.getDatabase()),
                properties
        );
    }

    private JdbcTemplate createJdbcTemplate(String jdbcUrl, TdengineProperties properties) {
        return new JdbcTemplate(createDataSource(jdbcUrl, properties));
    }

    private DataSource createDataSource(String jdbcUrl, TdengineProperties properties) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName(TDENGINE_DRIVER);
        dataSource.setUrl(jdbcUrl);
        dataSource.setUsername(properties.getUsername());
        dataSource.setPassword(properties.getPassword());
        return dataSource;
    }
}
