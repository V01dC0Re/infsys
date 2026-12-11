package com.infsys.curriculum.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TemplateTopicRepository extends JpaRepository<TemplateTopic, Long> {
    List<TemplateTopic> findByTemplateIdOrderByPosition(long templateId);
    List<TemplateTopic> findByTemplateIdInOrderByTemplateIdAscPositionAsc(Collection<Long> templateIds);
    Optional<TemplateTopic> findByIdAndTemplateId(long id, long templateId);
}
