package com.factory.orderaudit.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    Page<AuditLog> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);

    Page<AuditLog> findByEntityTypeOrderByCreatedAtDescIdDesc(String entityType, Pageable pageable);

    Page<AuditLog> findByActorUsernameOrderByCreatedAtDescIdDesc(String actorUsername, Pageable pageable);

    @Query("""
            SELECT a FROM AuditLog a
            WHERE a.entityType = :entityType AND a.actorUsername = :actor
            ORDER BY a.createdAt DESC, a.id DESC
            """)
    Page<AuditLog> findByEntityAndActor(
            @Param("entityType") String entityType,
            @Param("actor") String actor,
            Pageable pageable
    );

    default Page<AuditLog> search(String entityType, String actor, Pageable pageable) {
        if (entityType != null && actor != null) {
            return findByEntityAndActor(entityType, actor, pageable);
        }
        if (entityType != null) {
            return findByEntityTypeOrderByCreatedAtDescIdDesc(entityType, pageable);
        }
        if (actor != null) {
            return findByActorUsernameOrderByCreatedAtDescIdDesc(actor, pageable);
        }
        return findAllByOrderByCreatedAtDescIdDesc(pageable);
    }
}
