package com.pafpl.qc.repository;

import com.pafpl.qc.domain.Screen;
import com.pafpl.qc.entity.ScreenRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ScreenRuleRepository extends JpaRepository<ScreenRule, Long> {
    List<ScreenRule> findBySubjectIn(Collection<String> subjects);
    Optional<ScreenRule> findBySubjectAndScreen(String subject, Screen screen);
    List<ScreenRule> findBySubjectStartingWith(String prefix);
}
