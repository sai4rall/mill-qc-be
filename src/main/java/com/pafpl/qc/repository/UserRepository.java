package com.pafpl.qc.repository;

import com.pafpl.qc.entity.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);
    boolean existsByUsername(String username);
    java.util.List<User> findByOrgIdOrderByUsernameAsc(Long orgId);
    boolean existsByRole(com.pafpl.qc.domain.Enums.Role role);

    /** Locks the account row (sign-in: two sign-ins at the same moment cannot both open a session). */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from User u where u.id = :id")
    Optional<User> lockById(@org.springframework.data.repository.query.Param("id") Long id);
}
