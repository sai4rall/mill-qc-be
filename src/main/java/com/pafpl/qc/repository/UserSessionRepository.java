package com.pafpl.qc.repository;

import com.pafpl.qc.entity.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface UserSessionRepository extends JpaRepository<UserSession, Long> {
    Optional<UserSession> findByJti(String jti);
    List<UserSession> findByUserIdAndEndedAtIsNull(Long userId);

    /** Sessions nobody has used since {@code cutoff} that were never closed (browser closed, PC switched off …). */
    @Query("select s from UserSession s where s.endedAt is null and s.lastSeenAt < :cutoff")
    List<UserSession> findIdle(@Param("cutoff") LocalDateTime cutoff);

    /** Closes the session if it is still open; 1 when this call closed it (so a session's end is logged exactly once). */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query("update UserSession s set s.endedAt = :at, s.endReason = :reason where s.id = :id and s.endedAt is null")
    int close(@Param("id") Long id, @Param("at") LocalDateTime at, @Param("reason") String reason);
}
