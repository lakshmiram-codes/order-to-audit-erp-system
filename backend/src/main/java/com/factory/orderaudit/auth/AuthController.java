package com.factory.orderaudit.auth;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.common.ApiResponse;
import com.factory.orderaudit.config.AppProperties;
import com.factory.orderaudit.exception.RateLimitExceededException;
import com.factory.orderaudit.security.CustomUserDetails;
import com.factory.orderaudit.security.JwtService;
import com.factory.orderaudit.security.LoginRateLimiterService;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserDto;
import com.factory.orderaudit.user.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.factory.orderaudit.user.UserDtos.ChangeOwnPasswordRequest;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Stateless JWT authentication and current identity endpoints")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final UserService userService;
    private final AuditService auditService;
    private final LoginRateLimiterService rateLimiterService;
    private final AppProperties appProperties;
    private final Environment environment;

    @GetMapping("/health")
    @SecurityRequirements
    @Operation(summary = "Service health check")
    public ApiResponse<Map<String, String>> health() {
        return ApiResponse.ok(Map.of("status", "UP", "service", "order-to-audit-backend"));
    }

    @GetMapping("/auth/client-config")
    @SecurityRequirements
    @Operation(
            summary = "Get non-sensitive UI authentication capabilities",
            description = "Indicates whether development/demo quick-fill buttons may be shown. Returns only a boolean flag; never exposes credentials or secrets."
    )
    public ApiResponse<Map<String, Boolean>> clientConfig() {
        boolean demoEnabled = appProperties.getSeed().isDemoUsers()
                && environment.acceptsProfiles(Profiles.of("dev", "demo", "test"));
        return ApiResponse.ok(Map.of("demoLoginEnabled", demoEnabled));
    }

    @PostMapping("/auth/login")
    @SecurityRequirements
    @Operation(
            summary = "Authenticate user with username or email",
            description = "Validates credentials and active account status using BCrypt and issues a signed stateless JWT Bearer token."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Authenticated; signed JWT returned"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Missing username/email or password"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Invalid username or password"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Too many failed login attempts")
    })
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        String identifier = request.username().trim();
        String clientIp = httpRequest.getRemoteAddr();
        try {
            rateLimiterService.checkAllowed(clientIp, identifier);
        } catch (RateLimitExceededException ex) {
            auditService.logSecurityEvent(
                    "LOGIN_THROTTLED",
                    0L,
                    identifier,
                    "Temporarily throttled repeated login failures from IP " + clientIp
            );
            throw ex;
        }
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(identifier, request.password())
            );
            CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
            rateLimiterService.recordSuccess(clientIp, identifier);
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
            auditService.logSecurityEvent(
                    "LOGIN_SUCCESS",
                    userDetails.getId(),
                    userDetails.getUsername(),
                    "Authenticated successfully with roles " + userDetails.getRoleNames()
            );
            return ApiResponse.ok("Login successful", response);
        } catch (AuthenticationException ex) {
            rateLimiterService.recordFailure(clientIp, identifier);
            auditService.logSecurityEvent(
                    "LOGIN_FAILED",
                    0L,
                    identifier,
                    "Authentication failed (" + ex.getClass().getSimpleName() + ")"
            );
            throw ex;
        }
    }

    @GetMapping("/auth/me")
    @Operation(summary = "Get current authenticated user identity and roles")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Authenticated user details"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid JWT token")
    })
    public ApiResponse<UserDto> me() {
        return ApiResponse.ok(UserDto.from(userService.getCurrentUser()));
    }

    @PostMapping("/auth/logout")
    @Operation(
            summary = "Record stateless JWT logout event",
            description = "Logs user logout for audit traceability. Because authentication uses stateless JWTs without a server-side token store, clients must discard the token; existing unexpired tokens are not server-revoked."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Logout audit event recorded"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Authentication required")
    })
    public ApiResponse<Void> logout() {
        User current = userService.getCurrentUser();
        auditService.logSecurityEvent(
                "LOGOUT",
                current.getId(),
                current.getUsername(),
                "Stateless JWT logout acknowledged; client must discard token"
        );
        return ApiResponse.ok("Signed out client session. Stateless JWTs are not server-revoked; discard the token on client.", null);
    }

    @PostMapping("/auth/change-password")
    @Operation(summary = "Change password for the currently authenticated user")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Password updated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid current password or weak new password"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Authentication required")
    })
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangeOwnPasswordRequest request) {
        userService.changeOwnPassword(request);
        return ApiResponse.ok("Password updated successfully", null);
    }
}
