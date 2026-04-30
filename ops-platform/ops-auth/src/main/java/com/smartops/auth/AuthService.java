package com.smartops.auth;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final long sessionHours;

    public AuthService(
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder,
            @Value("${smartops.auth.session-hours:12}") long sessionHours
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.sessionHours = sessionHours;
    }

    @PostConstruct
    void seedDefaultUsers() {
        seedUser("ops.admin", "smartops123", "Operations Admin",
                List.of("ROLE_ADMIN", "ROLE_DUTY_MANAGER"), List.of("project-shanghai-mall"));
        seedUser("shift.lead", "smartops123", "Shift Lead",
                List.of("ROLE_DUTY_MANAGER"), List.of("project-shanghai-mall"));
    }

    public LoginResponse login(LoginRequest request) {
        AuthenticatedUser user = jdbcTemplate.query(
                """
                select username, password_hash, display_name, roles_csv, projects_csv, active
                from app_users
                where username = ?
                """,
                ps -> ps.setString(1, request.username()),
                rs -> rs.next() ? mapUserWithPassword(rs) : null
        );

        if (user == null) {
            throw new InvalidCredentialsException();
        }

        String passwordHash = jdbcTemplate.queryForObject(
                "select password_hash from app_users where username = ?",
                String.class,
                request.username()
        );
        if (passwordHash == null || !passwordEncoder.matches(request.password(), passwordHash)) {
            throw new InvalidCredentialsException();
        }

        String token = "smops-" + UUID.randomUUID();
        long expiresAt = Instant.now().plus(sessionHours, ChronoUnit.HOURS).toEpochMilli();
        jdbcTemplate.update("delete from app_sessions where username = ?", request.username());
        jdbcTemplate.update(
                "insert into app_sessions (token, username, expires_at) values (?, ?, ?)",
                token,
                request.username(),
                expiresAt
        );
        return new LoginResponse(token, expiresAt, user.profile());
    }

    public Optional<AuthenticatedUser> authenticate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        purgeExpiredSessions();
        return jdbcTemplate.query(
                """
                select u.username, u.password_hash, u.display_name, u.roles_csv, u.projects_csv, u.active
                from app_sessions s
                join app_users u on u.username = s.username
                where s.token = ? and s.expires_at > ? and u.active = true
                """,
                ps -> {
                    ps.setString(1, token);
                    ps.setLong(2, Instant.now().toEpochMilli());
                },
                rs -> rs.next() ? Optional.of(mapUserWithPassword(rs)) : Optional.empty()
        );
    }

    public void revoke(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        jdbcTemplate.update("delete from app_sessions where token = ?", token);
    }

    private void seedUser(
            String username,
            String password,
            String displayName,
            List<String> roles,
            List<String> projects
    ) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from app_users where username = ?",
                Integer.class,
                username
        );
        if (count != null && count > 0) {
            return;
        }

        jdbcTemplate.update(
                """
                insert into app_users (username, password_hash, display_name, roles_csv, projects_csv, active)
                values (?, ?, ?, ?, ?, ?)
                """,
                username,
                passwordEncoder.encode(password),
                displayName,
                String.join(",", roles),
                String.join(",", projects),
                true
        );
    }

    private void purgeExpiredSessions() {
        jdbcTemplate.update("delete from app_sessions where expires_at <= ?", Instant.now().toEpochMilli());
    }

    private AuthenticatedUser mapUserWithPassword(ResultSet resultSet) throws SQLException {
        return new AuthenticatedUser(
                resultSet.getString("username"),
                resultSet.getString("display_name"),
                splitCsv(resultSet.getString("roles_csv")),
                splitCsv(resultSet.getString("projects_csv"))
        );
    }

    private List<String> splitCsv(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .toList();
    }
}
