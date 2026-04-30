package com.smartops.auth;

import java.util.List;

public record AuthenticatedUser(
        String username,
        String displayName,
        List<String> roles,
        List<String> projects
) {
    public AuthenticatedProfile profile() {
        return new AuthenticatedProfile(username, displayName, roles, projects);
    }
}
