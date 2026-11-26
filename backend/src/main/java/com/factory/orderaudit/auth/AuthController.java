package com.factory.orderaudit.auth;

import com.factory.orderaudit.common.ApiResponse;
import com.factory.orderaudit.security.CustomUserDetails;
import com.factory.orderaudit.security.JwtService;
import com.factory.orderaudit.user.UserDto;
import com.factory.orderaudit.user.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final UserService userService;

    @GetMapping("/health")
    public ApiResponse<Map<String, String>> health() {
        return ApiResponse.ok(Map.of("status", "UP", "service", "order-to-audit-backend"));
    }

    @PostMapping("/auth/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.username(), request.password())
        );
        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        String token = jwtService.generateToken(userDetails);
        AuthResponse response = new AuthResponse(
                token,
                "Bearer",
                userDetails.getId(),
                userDetails.getUsername(),
                userDetails.getFullName(),
                userDetails.getEmail(),
                userDetails.getRoleNames()
        );
        return ApiResponse.ok("Login successful", response);
    }

    @GetMapping("/auth/me")
    public ApiResponse<UserDto> me() {
        return ApiResponse.ok(UserDto.from(userService.getCurrentUser()));
    }
}
