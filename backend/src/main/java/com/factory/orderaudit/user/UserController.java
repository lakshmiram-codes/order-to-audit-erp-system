package com.factory.orderaudit.user;

import com.factory.orderaudit.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.factory.orderaudit.user.UserDtos.*;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "User directory and role administration")
public class UserController {

    private final UserService userService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    @Operation(summary = "List ERP users")
    public ApiResponse<List<UserDto>> listUsers(@RequestParam(required = false) RoleName role) {
        List<UserDto> result = (role != null) ? userService.listByRole(role) : userService.listAll();
        return ApiResponse.ok(result);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','OWNER')")
    @Operation(summary = "Create ERP user", description = "Creates a user with BCrypt password hashing. Only OWNER can assign the OWNER role.")
    public ApiResponse<UserDto> createUser(@Valid @RequestBody CreateUserRequest request) {
        return ApiResponse.ok("User created", userService.createUser(request));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER')")
    @Operation(summary = "Activate or deactivate user account")
    public ApiResponse<UserDto> updateStatus(@PathVariable Long id, @RequestParam boolean active) {
        return ApiResponse.ok("User status updated", userService.updateActiveStatus(id, active));
    }

    @PatchMapping("/{id}/lock")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER')")
    @Operation(summary = "Lock or unlock a user account")
    public ApiResponse<UserDto> updateLockStatus(@PathVariable Long id, @RequestParam boolean locked) {
        return ApiResponse.ok("User lock status updated", userService.updateLockStatus(id, locked));
    }

    @PutMapping("/{id}/roles")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER')")
    @Operation(summary = "Update user assigned roles")
    public ApiResponse<UserDto> updateRoles(@PathVariable Long id, @Valid @RequestBody UpdateUserRolesRequest request) {
        return ApiResponse.ok("User roles updated", userService.updateRoles(id, request));
    }

    @PostMapping("/{id}/reset-password")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER')")
    @Operation(summary = "Reset password for an ERP user")
    public ApiResponse<Void> resetPassword(@PathVariable Long id, @Valid @RequestBody ResetPasswordRequest request) {
        userService.resetPassword(id, request);
        return ApiResponse.ok("User password updated", null);
    }
}
