package com.smartops.api;

import com.smartops.auth.AccessService;
import com.smartops.auth.AuthService;
import com.smartops.auth.LoginRequest;
import com.smartops.auth.LoginResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AccessService accessService;

    public AuthController(AuthService authService, AccessService accessService) {
        this.authService = authService;
        this.accessService = accessService;
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        return Map.of("profile", accessService.currentProfile());
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        if (authorization != null && authorization.startsWith("Bearer ")) {
            authService.revoke(authorization.substring("Bearer ".length()).trim());
        }
        return Map.of("revoked", true);
    }
}
