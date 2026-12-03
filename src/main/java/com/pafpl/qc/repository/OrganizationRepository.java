package com.pafpl.qc.repository;

import com.pafpl.qc.entity.Organization;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrganizationRepository extends JpaRepository<Organization, Long> {
    List<Organization> findAllByOrderByNameAsc();
    boolean existsByNameIgnoreCase(String name);

    /** Locks the organization row: changes to its admins are made one at a time, so it can never be left without one. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select o from Organization o where o.id = :id")
    Optional<Organization> lockById(@org.springframework.data.repository.query.Param("id") Long id);
}
