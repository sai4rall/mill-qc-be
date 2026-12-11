package com.pafpl.qc.repository;

import com.pafpl.qc.entity.ParamSource;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ParamSourceRepository extends JpaRepository<ParamSource, Long> {
    List<ParamSource> findByOrgIdOrderByParameterAscSortOrderAscNameAsc(Long orgId);
    boolean existsByOrgIdAndParameterAndNameIgnoreCase(Long orgId, String parameter, String name);
}
