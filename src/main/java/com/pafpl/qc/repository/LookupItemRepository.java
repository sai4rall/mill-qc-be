package com.pafpl.qc.repository;

import com.pafpl.qc.entity.LookupItem;
import com.pafpl.qc.domain.Enums.LookupKind;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LookupItemRepository extends JpaRepository<LookupItem, Long> {
    List<LookupItem> findByOrgIdOrderByKindAscNameAsc(Long orgId);
    boolean existsByOrgIdAndKindAndNameIgnoreCase(Long orgId, LookupKind kind, String name);
}
