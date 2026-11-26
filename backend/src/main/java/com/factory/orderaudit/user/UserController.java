package com.factory.orderaudit.user;

import com.factory.orderaudit.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<List<UserDto>> listUsers(@RequestParam(required = false) RoleName role) {
        List<UserDto> result = (role != null) ? userService.listByRole(role) : userService.listAll();
        return ApiResponse.ok(result);
    }
}
