package com.factory.orderaudit.auth;

import java.util.Set;

public record AuthResponse(
        String token,
        String tokenType,
        Long userId,
        String username,
        String fullName,
        String email,
        Set<String> roles
) {
}
