package com.factory.orderaudit.audit;

import com.factory.orderaudit.common.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    @Transactional
    public void log(String entityType, Long entityId, String action, String details) {
        AuditLog log = new AuditLog();
        log.setEntityType(entityType);
        log.setEntityId(entityId != null ? entityId : 0L);
        log.setAction(action);
        log.setActorUsername(truncate(resolveCurrentUsername(), 60));
        log.setDetails(details);
        auditLogRepository.save(log);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logSecurityEvent(String action, Long entityId, String actorUsername, String details) {
        AuditLog log = new AuditLog();
        log.setEntityType("AUTH");
        log.setEntityId(entityId != null ? entityId : 0L);
        log.setAction(truncate(action, 40));
        log.setActorUsername(truncate(
                (actorUsername != null && !actorUsername.isBlank()) ? actorUsername.trim() : resolveCurrentUsername(),
                60));
        log.setDetails(details);
        auditLogRepository.save(log);
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLog> search(String entityType, String actor, int page, int size) {
        String et = (entityType != null && !entityType.isBlank()) ? entityType : null;
        String act = (actor != null && !actor.isBlank()) ? actor : null;
        return PageResponse.from(auditLogRepository.search(et, act, PageRequest.of(page, size)));
    }

    private String resolveCurrentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            return "SYSTEM";
        }
        return auth.getName();
    }

    private String truncate(String value, int maxLen) {
        if (value == null) return "";
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}
