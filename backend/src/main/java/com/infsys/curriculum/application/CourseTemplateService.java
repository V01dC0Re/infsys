package com.infsys.curriculum.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.persistence.CourseTemplate;
import com.infsys.curriculum.persistence.CourseTemplateRepository;
import com.infsys.curriculum.persistence.TemplateTopic;
import com.infsys.curriculum.persistence.TemplateTopicRepository;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CourseTemplateService {
    private static final int REORDER_OFFSET = 1_000_000;

    private final CourseTemplateRepository templates;
    private final TemplateTopicRepository topics;
    private final UserAccountRepository accounts;
    private final TutorLock tutorLock;

    public CourseTemplateService(CourseTemplateRepository templates,
                                 TemplateTopicRepository topics,
                                 UserAccountRepository accounts,
                                 TutorLock tutorLock) {
        this.templates = templates;
        this.topics = topics;
        this.accounts = accounts;
        this.tutorLock = tutorLock;
    }

    @Transactional(readOnly = true)
    public List<CourseTemplateView> listTemplates(long tutorId) {
        var list = templates.findByTutorIdOrderByTitleAscIdAsc(tutorId);
        if (list.isEmpty()) {
            return List.of();
        }
        var templateIds = list.stream().map(CourseTemplate::getId).toList();
        var topicsByTemplate = new LinkedHashMap<Long, List<TemplateTopic>>();
        for (var topic : topics.findByTemplateIdInOrderByTemplateIdAscPositionAsc(templateIds)) {
            topicsByTemplate.computeIfAbsent(topic.getTemplateId(), ignored -> new ArrayList<>()).add(topic);
        }
        return list.stream()
                .map(template -> toView(template, topicsByTemplate.getOrDefault(template.getId(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    public CourseTemplateView getTemplate(long tutorId, long templateId) {
        var template = requireOwnedTemplate(tutorId, templateId);
        return toView(template, topics.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView createTemplate(long tutorId, String title, String description) {
        if (!accounts.existsById(tutorId)) {
            throw new ResourceNotFoundException("Преподаватель не найден: " + tutorId);
        }
        var template = new CourseTemplate(
                tutorId,
                normalizeRequired(title, "Укажите название шаблона"),
                normalizeOptional(description));
        var saved = templates.saveAndFlush(template);
        return toView(saved, List.of());
    }

    @Transactional
    public CourseTemplateView updateTemplate(long tutorId, long templateId, String title, String description) {
        var template = requireOwnedTemplate(tutorId, templateId);
        template.setTitle(normalizeRequired(title, "Укажите название шаблона"));
        template.setDescription(normalizeOptional(description));
        var saved = templates.saveAndFlush(template);
        return toView(saved, topics.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public void deleteTemplate(long tutorId, long templateId) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        templates.delete(template);
    }

    @Transactional
    public CourseTemplateView addTopic(long tutorId,
                                       long templateId,
                                       String title,
                                       String description,
                                       Integer durationMinutes) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        validateDuration(durationMinutes);
        var existing = topics.findByTemplateIdOrderByPosition(templateId);
        var nextPos = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getPosition() + 1;

        var topic = new TemplateTopic(
                templateId,
                nextPos,
                normalizeRequired(title, "Укажите название темы"));
        topic.setDescription(normalizeOptional(description));
        topic.setDurationMinutes(durationMinutes);
        topics.saveAndFlush(topic);

        return toView(template, topics.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView updateTopic(long tutorId,
                                          long templateId,
                                          long topicId,
                                          String title,
                                          String description,
                                          Integer durationMinutes) {
        var template = requireOwnedTemplate(tutorId, templateId);
        validateDuration(durationMinutes);
        var topic = topics.findByIdAndTemplateId(topicId, templateId)
                .orElseThrow(() -> new ResourceNotFoundException("Тема шаблона не найдена: " + topicId));
        topic.setTitle(normalizeRequired(title, "Укажите название темы"));
        topic.setDescription(normalizeOptional(description));
        topic.setDurationMinutes(durationMinutes);
        topics.saveAndFlush(topic);

        return toView(template, topics.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView deleteTopic(long tutorId, long templateId, long topicId) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        var topic = topics.findByIdAndTemplateId(topicId, templateId)
                .orElseThrow(() -> new ResourceNotFoundException("Тема шаблона не найдена: " + topicId));
        topics.delete(topic);
        topics.flush();

        var remaining = topics.findByTemplateIdOrderByPosition(templateId);
        for (int i = 0; i < remaining.size(); i++) {
            remaining.get(i).setPosition(i);
        }
        topics.saveAllAndFlush(remaining);
        return toView(template, remaining);
    }

    @Transactional
    public CourseTemplateView reorderTopics(long tutorId, long templateId, List<Long> orderedTopicIds) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        var existing = topics.findByTemplateIdOrderByPosition(templateId);
        if (orderedTopicIds == null || orderedTopicIds.size() != existing.size()
                || new HashSet<>(orderedTopicIds).size() != existing.size()) {
            throw new IllegalArgumentException("Перечень тем для сортировки должен полностью совпадать с темами шаблона");
        }
        var byId = existing.stream().collect(Collectors.toMap(TemplateTopic::getId, Function.identity()));
        var reordered = new ArrayList<TemplateTopic>(existing.size());
        for (var id : orderedTopicIds) {
            var topic = byId.get(id);
            if (topic == null) {
                throw new IllegalArgumentException("Тема не принадлежит шаблону: " + id);
            }
            reordered.add(topic);
        }

        // Избегаем временной коллизии UNIQUE(template_id, position) при перестановке.
        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).setPosition(REORDER_OFFSET + i);
        }
        topics.saveAllAndFlush(reordered);

        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).setPosition(i);
        }
        topics.saveAllAndFlush(reordered);

        return toView(template, reordered);
    }

    private CourseTemplate requireOwnedTemplate(long tutorId, long templateId) {
        return templates.findByIdAndTutorId(templateId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Шаблон курса не найден: " + templateId));
    }

    private static void validateDuration(Integer durationMinutes) {
        if (durationMinutes != null && durationMinutes <= 0) {
            throw new IllegalArgumentException("Длительность темы должна быть положительной");
        }
    }

    private static String normalizeRequired(String value, String errorMessage) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(errorMessage);
        }
        return value.trim();
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static CourseTemplateView toView(CourseTemplate template, List<TemplateTopic> topicEntities) {
        var topicViews = topicEntities.stream()
                .map(t -> new CourseTemplateView.TemplateTopicView(
                        t.getId(),
                        t.getPosition(),
                        t.getTitle(),
                        t.getDescription(),
                        t.getDurationMinutes()))
                .toList();
        return new CourseTemplateView(
                template.getId(),
                template.getTitle(),
                template.getDescription(),
                topicViews);
    }
}
