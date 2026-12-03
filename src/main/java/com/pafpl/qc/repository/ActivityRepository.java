package com.pafpl.qc.repository;

import com.pafpl.qc.entity.ActivityEntry;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ActivityRepository extends JpaRepository<ActivityEntry, Long> {

    @Query("""
            select a from ActivityEntry a
            where (:orgId is null or a.orgId = :orgId)
              and (:actor is null or a.actorUsername = :actor)
              and (:role is null or a.actorRole = :role)
              and (:targetType is null or a.targetType = :targetType)
              and (:action is null or a.action = :action)
              and a.at >= :from and a.at < :to
            order by a.at desc, a.id desc""")
    List<ActivityEntry> search(@Param("orgId") Long orgId, @Param("actor") String actor, @Param("role") String role,
                               @Param("targetType") String targetType, @Param("action") String action,
                               @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, Pageable page);

    /** The newest change to a record that is still in effect (not rolled back, and not itself a rollback). */
    @Query("""
            select a from ActivityEntry a
            where a.targetType = :type and a.targetId = :id and a.rolledBackAt is null and a.action <> 'ROLLBACK'
              and a.targetType <> 'SESSION'
            order by a.at desc, a.id desc""")
    List<ActivityEntry> effective(@Param("type") String type, @Param("id") Long id, Pageable page);

    Optional<ActivityEntry> findFirstByTargetTypeAndTargetIdOrderByAtDescIdDesc(String targetType, Long targetId);
}
