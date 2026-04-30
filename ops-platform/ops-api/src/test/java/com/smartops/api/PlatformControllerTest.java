package com.smartops.api;

import com.smartops.OperationsPlatformApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.startsWith;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = OperationsPlatformApplication.class)
@AutoConfigureMockMvc
class PlatformControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void clearGatewayRuntimeSnapshots() {
        jdbcTemplate.update("delete from gateway_runtime_collectors");
        jdbcTemplate.update("delete from gateway_runtime_status");
    }

    @Test
    void rejectsAnonymousOverviewRequest() throws Exception {
        mockMvc.perform(get("/api/overview"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void overviewReturnsEnergyAndAlarmSummaryForAuthenticatedUser() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "ops.admin",
                                  "password": "smartops123"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token", startsWith("smops-")))
                .andReturn();

        String responseBody = loginResult.getResponse().getContentAsString();
        String token = responseBody.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(get("/api/overview")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.user").value("ops.admin"))
                .andExpect(jsonPath("$.profile.roles[0]").exists())
                .andExpect(jsonPath("$.alarmOverview.open").exists())
                .andExpect(jsonPath("$.energy.projectId").value("project-shanghai-mall"));
    }

    @Test
    void gatewayCollectorsCanBeQueriedAfterLogin() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "ops.admin",
                                  "password": "smartops123"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();

        String responseBody = loginResult.getResponse().getContentAsString();
        String token = responseBody.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(get("/api/gateway/collectors")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].collectorId").exists())
                .andExpect(jsonPath("$[0].points[0].pointCode").exists())
                .andExpect(jsonPath("$[0].points[0].dataType").exists())
                .andExpect(jsonPath("$[0].points[0].attribute").exists());
    }

    @Test
    void gatewayRuntimeStatusFallsBackGracefullyWhenGatewayIsUnavailable() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "ops.admin",
                                  "password": "smartops123"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();

        String responseBody = loginResult.getResponse().getContentAsString();
        String token = responseBody.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(get("/api/gateway/status")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("UNREACHABLE"))
                .andExpect(jsonPath("$.configSync.state").value("ERROR"));
    }
}
