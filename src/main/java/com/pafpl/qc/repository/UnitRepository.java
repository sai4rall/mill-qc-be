package com.pafpl.qc.repository;

import com.pafpl.qc.entity.Unit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UnitRepository extends JpaRepository<Unit, Long> {
    boolean existsByOrgIdAndNameIgnoreCase(Long orgId, String name);
    java.util.List<com.pafpl.qc.entity.Unit> findByOrgIdOrderByNameAsc(Long orgId);
    long countByOrgId(Long orgId);
}
