package com.smartops.auth;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class AccessService {

    public AuthenticatedProfile currentProfile() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return new AuthenticatedProfile("anonymous", "Guest", java.util.List.of(), java.util.List.of());
        }

        Object principal = authentication.getPrincipal();
        if (principal instanceof AuthenticatedUser user) {
            return user.profile();
        }

        return new AuthenticatedProfile(authentication.getName(), authentication.getName(), java.util.List.of(), java.util.List.of());
    }
}
