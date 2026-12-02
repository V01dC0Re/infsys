package com.infsys.curriculum.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TemplateTopicRepository extends JpaRepository<TemplateTopic, Long> {
    List<TemplateTopic> findByTemplateIdOrderByPosition(long templateId);
}