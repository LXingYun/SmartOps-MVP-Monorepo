package com.smartops.auth;

import java.util.List;

public record AuthenticatedProfile(
        String user,
        String displayName,
        List<String> roles,
        List<String> projects
) {
}
