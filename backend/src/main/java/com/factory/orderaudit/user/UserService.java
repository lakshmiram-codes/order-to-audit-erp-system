package com.factory.orderaudit.user;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ConflictException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.factory.orderaudit.user.UserDtos.*;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public User getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            throw new ResourceNotFoundException("No authenticated user in security context");
        }
        String username = auth.getName();
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found: " + username));
    }

    @Transactional(readOnly = true)
    public User getById(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<UserDto> listAll() {
        return userRepository.findAll().stream().map(UserDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<UserDto> listByRole(RoleName roleName) {
        return userRepository.findByRolesName(roleName).stream().map(UserDto::from).toList();
    }

    @Transactional
    public UserDto createUser(CreateUserRequest req) {
        String username = req.username().trim();
        String email = req.email().trim().toLowerCase();

        if (userRepository.existsByUsernameIgnoreCase(username)) {
            throw new ConflictException("Username already exists: " + username);
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Email already exists: " + email);
        }

        User actor = getCurrentUser();
        Set<Role> assignedRoles = resolveAndAuthorizeRoles(actor, req.roles());

        User user = new User();
        user.setUsername(username);
        user.setFullName(req.fullName().trim());
        user.setEmail(email);
        user.setPhone(req.phone() != null ? req.phone().trim() : null);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setActive(true);
        user.setRoles(assignedRoles);

        User saved = userRepository.save(user);
        auditService.log("USER", saved.getId(), "CREATE",
                "Created user " + saved.getUsername() + " with roles " + req.roles());
        return UserDto.from(saved);
    }

    @Transactional
    public UserDto updateActiveStatus(Long userId, boolean active) {
        User actor = getCurrentUser();
        User target = getById(userId);

        if (actor.getId().equals(target.getId()) && !active) {
            throw new BusinessException("Users cannot deactivate their own account");
        }
        enforceOwnerProtection(actor, target);

        target.setActive(active);
        target.setUpdatedAt(OffsetDateTime.now());
        User saved = userRepository.save(target);
        auditService.log("USER", saved.getId(), "STATUS_CHANGED",
                "Updated active status for " + saved.getUsername() + " to " + active);
        return UserDto.from(saved);
    }

    @Transactional
    public UserDto updateLockStatus(Long userId, boolean locked) {
        User actor = getCurrentUser();
        User target = getById(userId);

        if (actor.getId().equals(target.getId())) {
            throw new BusinessException("Users cannot change lock status on their own account");
        }
        enforceOwnerProtection(actor, target);

        target.setAccountLocked(locked);
        target.setUpdatedAt(OffsetDateTime.now());
        User saved = userRepository.save(target);
        auditService.log(
                "USER",
                saved.getId(),
                locked ? "ACCOUNT_LOCKED" : "ACCOUNT_UNLOCKED",
                (locked ? "Locked" : "Unlocked") + " user account " + saved.getUsername()
        );
        return UserDto.from(saved);
    }

    @Transactional
    public UserDto updateRoles(Long userId, UpdateUserRolesRequest req) {
        User actor = getCurrentUser();
        User target = getById(userId);

        if (actor.getId().equals(target.getId())) {
            throw new BusinessException("Users cannot modify their own assigned roles");
        }
        enforceOwnerProtection(actor, target);
        Set<Role> resolved = resolveAndAuthorizeRoles(actor, req.roles());

        target.setRoles(resolved);
        target.setTokenVersion(target.getTokenVersion() + 1L);
        target.setUpdatedAt(OffsetDateTime.now());
        User saved = userRepository.save(target);
        auditService.log("USER", saved.getId(), "ROLES_UPDATED",
                "Updated roles for " + saved.getUsername() + " to " + req.roles());
        return UserDto.from(saved);
    }

    @Transactional
    public void resetPassword(Long userId, ResetPasswordRequest req) {
        User actor = getCurrentUser();
        User target = getById(userId);
        if (actor.getId().equals(target.getId())) {
            throw new BusinessException(
                    "Administrators cannot reset their own password via the administrative endpoint. Use POST /api/auth/change-password instead.");
        }
        enforceOwnerProtection(actor, target);

        target.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        target.setTokenVersion(target.getTokenVersion() + 1L);
        target.setUpdatedAt(OffsetDateTime.now());
        userRepository.save(target);
        auditService.log("USER", target.getId(), "PASSWORD_RESET",
                "Administrator reset password for user " + target.getUsername());
    }

    @Transactional
    public void changeOwnPassword(ChangeOwnPasswordRequest req) {
        User current = getCurrentUser();
        if (!passwordEncoder.matches(req.currentPassword(), current.getPasswordHash())) {
            throw new BusinessException("Current password is incorrect");
        }
        current.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        current.setTokenVersion(current.getTokenVersion() + 1L);
        current.setUpdatedAt(OffsetDateTime.now());
        userRepository.save(current);
        auditService.log("USER", current.getId(), "PASSWORD_CHANGED",
                "User changed own password: " + current.getUsername());
    }

    private Set<Role> resolveAndAuthorizeRoles(User actor, Set<RoleName> requestedRoles) {
        boolean actorIsOwner = isOwner(actor);
        if (requestedRoles.contains(RoleName.OWNER) && !actorIsOwner) {
            throw new AccessDeniedException("Only an OWNER can assign the OWNER role");
        }
        return requestedRoles.stream()
                .map(rn -> roleRepository.findByName(rn)
                        .orElseThrow(() -> new ResourceNotFoundException("Role not found: " + rn)))
                .collect(Collectors.toSet());
    }

    private void enforceOwnerProtection(User actor, User target) {
        if (isOwner(target) && !isOwner(actor)) {
            throw new AccessDeniedException("Only an OWNER can modify an OWNER account");
        }
    }

    private boolean isOwner(User user) {
        return user.getRoles().stream().anyMatch(r -> r.getName() == RoleName.OWNER);
    }
}
