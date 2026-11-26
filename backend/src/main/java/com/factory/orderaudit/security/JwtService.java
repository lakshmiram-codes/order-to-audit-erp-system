package com.factory.orderaudit.security;

import com.factory.orderaudit.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

@Service
public class JwtService {

    private final SecretKey secretKey;
    private final long expirationMs;

    public JwtService(AppProperties appProperties, Environment environment) {
        String secret = appProperties.getJwt().getSecret();
        if (secret == null || secret.isBlank() || secret.length() < 32) {
            throw new IllegalStateException("JWT secret (JWT_SECRET) must be configured and at least 32 characters long");
        }
        if (environment.acceptsProfiles(Profiles.of("prod"))
                && (secret.contains("dev-only") || secret.contains("change-in-production") || secret.contains("test-only"))) {
            throw new IllegalStateException("Production profile requires a secure external JWT_SECRET (dev/test placeholder rejected)");
        }
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = appProperties.getJwt().getExpirationMs();
    }

    public String generateToken(CustomUserDetails userDetails) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expirationMs);
        return Jwts.builder()
                .subject(userDetails.getUsername())
                .claim("userId", userDetails.getId())
                .claim("tokenVersion", userDetails.getTokenVersion())
                .claim("roles", List.of(userDetails.getRoleNames().toArray(String[]::new)))
                .issuedAt(now)
                .expiration(expiry)
                .signWith(secretKey)
                .compact();
    }

    public String extractUsername(String token) {
        return parseClaims(token).getSubject();
    }

    public boolean isTokenValid(String token, UserDetails userDetails) {
        Claims claims = parseClaims(token);
        String username = claims.getSubject();
        Date expiration = claims.getExpiration();
        Number tokenVersionClaim = claims.get("tokenVersion", Number.class);
        boolean versionMatches = !(userDetails instanceof CustomUserDetails cud)
                || (tokenVersionClaim != null && tokenVersionClaim.longValue() == cud.getTokenVersion());
        return username != null
                && username.equals(userDetails.getUsername())
                && versionMatches
                && userDetails.isEnabled()
                && userDetails.isAccountNonLocked()
                && userDetails.isAccountNonExpired()
                && userDetails.isCredentialsNonExpired()
                && expiration != null
                && expiration.after(new Date());
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
