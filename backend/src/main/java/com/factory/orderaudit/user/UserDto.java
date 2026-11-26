package com.factory.orderaudit.user;

import java.util.Set;

public record UserDto(
        Long id,
        String username,
        String fullName,
        String email,
        String phone,
        boolean active,
        boolean accountLocked,
        Set<String> roles
) {
    public static UserDto from(User user) {
        return new UserDto(
                user.getId(),
                user.getUsername(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.isActive(),
                user.isAccountLocked(),
                user.getRoles().stream().map(r -> r.getName().name()).collect(java.util.stream.Collectors.toSet())
        );
    }
}
