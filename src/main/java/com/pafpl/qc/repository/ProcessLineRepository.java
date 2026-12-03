package com.pafpl.qc.repository;

import com.pafpl.qc.entity.ProcessLine;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessLineRepository extends JpaRepository<ProcessLine, Long> {
    List<ProcessLine> findAllByOrderByLineTypeAscSortOrderAscCodeAsc();
    boolean existsByUnitIdAndCodeIgnoreCase(Long unitId, String code);
}
