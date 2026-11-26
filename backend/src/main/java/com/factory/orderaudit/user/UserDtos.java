package com.factory.orderaudit.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;

public final class UserDtos {

    private UserDtos() {
    }

    public record CreateUserRequest(
            @NotBlank(message = "Username is required")
            @Size(min = 3, max = 60, message = "Username must be between 3 and 60 characters")
            String username,
            @NotBlank(message = "Full name is required")
            @Size(max = 120, message = "Full name must not exceed 120 characters")
            String fullName,
            @NotBlank(message = "Email is required")
            @Email(message = "Valid email address is required")
            @Size(max = 120)
            String email,
            @Size(max = 20)
            String phone,
            @NotBlank(message = "Password is required")
            @Size(min = 8, max = 100, message = "Password must be at least 8 characters long")
            String password,
            @NotEmpty(message = "At least one role is required")
            Set<RoleName> roles
    ) {
    }

    public record UpdateUserRolesRequest(
            @NotEmpty(message = "At least one role is required")
            Set<RoleName> roles
    ) {
    }

    public record ResetPasswordRequest(
            @NotBlank(message = "New password is required")
            @Size(min = 8, max = 100, message = "New password must be at least 8 characters long")
            String newPassword
    ) {
    }

    public record ChangeOwnPasswordRequest(
            @NotBlank(message = "Current password is required")
            String currentPassword,
            @NotBlank(message = "New password is required")
            @Size(min = 8, max = 100, message = "New password must be at least 8 characters long")
            String newPassword
    ) {
    }
}
