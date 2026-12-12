package com.infsys.curriculum.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.application.StudyPlanView.PlanItemView;
import com.infsys.curriculum.application.StudyPlanView.StudentCurriculumView;
import com.infsys.curriculum.domain.TopicPriority;
import com.infsys.curriculum.persistence.CourseTemplateRepository;
import com.infsys.curriculum.persistence.PlanItem;
import com.infsys.curriculum.persistence.PlanItemRepository;
import com.infsys.curriculum.persistence.StudyPlan;
import com.infsys.curriculum.persistence.StudyPlanRepository;
import com.infsys.curriculum.persistence.TemplateTopicRepository;
import com.infsys.identity.application.TutorLock;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.LessonSummaryQueryService.LessonBrief;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.students.application.StudentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StudyPlanService {
    private static final int REORDER_OFFSET = 1_000_000;

    private final StudyPlanRepository studyPlans;
    private final PlanItemRepository planItems;
    private final CourseTemplateRepository templates;
    private final TemplateTopicRepository templateTopics;
    private final StudentService studentService;
    private final TutorLock tutorLock;
    private final LessonSummaryQueryService lessonQueryService;

    public StudyPlanService(StudyPlanRepository studyPlans,
                            PlanItemRepository planItems,
                            CourseTemplateRepository templates,
                            TemplateTopicRepository templateTopics,
                            StudentService studentService,
                            TutorLock tutorLock,
                            LessonSummaryQueryService lessonQueryService) {
        this.studyPlans = studyPlans;
        this.planItems = planItems;
        this.templates = templates;
        this.templateTopics = templateTopics;
        this.studentService = studentService;
        this.tutorLock = tutorLock;
        this.lessonQueryService = lessonQueryService;
    }

    @Transactional(readOnly = true)
    public StudentCurriculumView getStudentCurriculum(long tutorId, long studentId) {
        studentService.requireOwned(tutorId, studentId);
        var plans = studyPlans.findByStudentIdOrderById(studentId);
        var upcomingLessons = lessonQueryService.findUpcomingForStudent(tutorId, studentId);
        if (plans.isEmpty()) {
            return new StudentCurriculumView(studentId, List.of(), upcomingLessons);
        }

        var planIds = plans.stream().map(StudyPlan::getId).toList();
        var allItems = planItems.findByStudyPlanIdInOrderByStudyPlanIdAscPositionAsc(planIds);
        var lessonIds = allItems.stream()
                .map(PlanItem::getLessonId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var lessonsById = lessonQueryService.findMapByIds(tutorId, lessonIds);

        var itemsByPlan = new LinkedHashMap<Long, List<PlanItem>>();
        for (var item : allItems) {
            itemsByPlan.computeIfAbsent(item.getStudyPlanId(), ignored -> new ArrayList<>()).add(item);
        }

        var planViews = plans.stream()
                .map(plan -> toPlanView(plan, itemsByPlan.getOrDefault(plan.getId(), List.of()), lessonsById))
                .toList();
        return new StudentCurriculumView(studentId, planViews, upcomingLessons);
    }

    @Transactional
    public StudyPlanView createPlan(long tutorId, long studentId, Long templateId, String title) {
        tutorLock.lock(tutorId);
        studentService.requireOwned(tutorId, studentId);
        String resolvedTitle;
        List<PlanItem> createdItems = new ArrayList<>();

        if (templateId != null) {
            var template = templates.findByIdAndTutorId(templateId, tutorId)
                    .orElseThrow(() -> new ResourceNotFoundException("Шаблон курса не найден: " + templateId));
            resolvedTitle = isBlank(title) ? template.getTitle() : title.trim();
            var savedPlan = studyPlans.saveAndFlush(new StudyPlan(studentId, templateId, resolvedTitle));

            var sourceTopics = templateTopics.findByTemplateIdOrderByPosition(templateId);
            for (int i = 0; i < sourceTopics.size(); i++) {
                var topic = sourceTopics.get(i);
                var item = new PlanItem(savedPlan.getId(), topic.getId(), i, topic.getTitle());
                item.setDescription(topic.getDescription());
                item.setPriority(TopicPriority.STANDARD.code());
                createdItems.add(item);
            }
            if (!createdItems.isEmpty()) {
                createdItems = planItems.saveAllAndFlush(createdItems);
            }
            return toPlanView(savedPlan, createdItems, Map.of());
        }

        resolvedTitle = isBlank(title) ? "Индивидуальный план" : title.trim();
        var savedPlan = studyPlans.saveAndFlush(new StudyPlan(studentId, null, resolvedTitle));
        return toPlanView(savedPlan, List.of(), Map.of());
    }

    @Transactional
    public StudyPlanView updatePlan(long tutorId, long planId, String title) {
        var plan = requireOwnedPlan(tutorId, planId);
        plan.setTitle(normalizeRequired(title, "Укажите название учебного плана"));
        var saved = studyPlans.saveAndFlush(plan);
        return buildPlanView(tutorId, saved);
    }

    @Transactional
    public void deletePlan(long tutorId, long planId) {
        tutorLock.lock(tutorId);
        var plan = requireOwnedPlan(tutorId, planId);
        studyPlans.delete(plan);
    }

    @Transactional
    public StudyPlanView addItem(long tutorId,
                                 long planId,
                                 String title,
                                 String description,
                                 TopicPriority priority) {
        tutorLock.lock(tutorId);
        var plan = requireOwnedPlan(tutorId, planId);
        var existing = planItems.findByStudyPlanIdOrderByPosition(planId);
        var nextPos = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getPosition() + 1;

        var item = new PlanItem(planId, null, nextPos, normalizeRequired(title, "Укажите название темы"));
        item.setDescription(normalizeOptional(description));
        item.setPriority((priority != null ? priority : TopicPriority.STANDARD).code());
        planItems.saveAndFlush(item);

        return buildPlanView(tutorId, plan);
    }

    @Transactional
    public StudyPlanView updateItem(long tutorId,
                                    long planId,
                                    long itemId,
                                    String title,
                                    String description,
                                    TopicPriority priority,
                                    boolean completed) {
        tutorLock.lock(tutorId);
        var plan = requireOwnedPlan(tutorId, planId);
        var item = requirePlanItem(planId, itemId);
        item.setTitle(normalizeRequired(title, "Укажите название темы"));
        item.setDescription(normalizeOptional(description));
        item.setPriority((priority != null ? priority : TopicPriority.STANDARD).code());
        item.setCompleted(completed);
        planItems.saveAndFlush(item);

        return buildPlanView(tutorId, plan);
    }

    @Transactional
    public StudyPlanView deleteItem(long tutorId, long planId, long itemId) {
        tutorLock.lock(tutorId);
        var plan = requireOwnedPlan(tutorId, planId);
        var item = requirePlanItem(planId, itemId);
        var oldLessonId = item.getLessonId();

        planItems.delete(item);
        planItems.flush();

        if (oldLessonId != null) {
            compactLessonAssignments(oldLessonId);
        }

        var remaining = planItems.findByStudyPlanIdOrderByPosition(planId);
        for (int i = 0; i < remaining.size(); i++) {
            remaining.get(i).setPosition(i);
        }
        planItems.saveAllAndFlush(remaining);
        return buildPlanView(tutorId, plan);
    }

    @Transactional
    public StudyPlanView reorderItems(long tutorId, long planId, List<Long> orderedItemIds) {
        tutorLock.lock(tutorId);
        var plan = requireOwnedPlan(tutorId, planId);
        var existing = planItems.findByStudyPlanIdOrderByPosition(planId);
        if (orderedItemIds == null || orderedItemIds.size() != existing.size()
                || new HashSet<>(orderedItemIds).size() != existing.size()) {
            throw new IllegalArgumentException("Перечень тем для сортировки должен полностью совпадать с темами плана");
        }
        var byId = existing.stream().collect(Collectors.toMap(PlanItem::getId, Function.identity()));
        var reordered = new ArrayList<PlanItem>(existing.size());
        for (var id : orderedItemIds) {
            var item = byId.get(id);
            if (item == null) {
                throw new IllegalArgumentException("Тема не принадлежит учебному плану: " + id);
            }
            reordered.add(item);
        }

        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).setPosition(REORDER_OFFSET + i);
        }
        planItems.saveAllAndFlush(reordered);

        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).setPosition(i);
        }
        planItems.saveAllAndFlush(reordered);
        return buildPlanView(tutorId, plan);
    }

    @Transactional
    public List<LessonTopicSummary> assignLessonTopics(long tutorId, long lessonId, List<Long> orderedItemIds) {
        tutorLock.lock(tutorId);
        var lesson = lessonQueryService.requireOwned(tutorId, lessonId);
        requireMutableLessonStatus(lesson);

        var requestedIds = orderedItemIds == null ? List.<Long>of() : orderedItemIds;
        if (requestedIds.size() > 2) {
            throw new IllegalArgumentException("На один урок можно назначить максимум 2 темы");
        }
        if (new HashSet<>(requestedIds).size() != requestedIds.size()) {
            throw new IllegalArgumentException("Нельзя назначить одну и ту же тему на урок дважды");
        }

        var selectedItems = new ArrayList<PlanItem>(requestedIds.size());
        if (!requestedIds.isEmpty()) {
            var loadedById = planItems.findAllById(requestedIds).stream()
                    .collect(Collectors.toMap(PlanItem::getId, Function.identity()));
            for (var id : requestedIds) {
                var item = loadedById.get(id);
                if (item == null) {
                    throw new ResourceNotFoundException("Тема плана не найдена: " + id);
                }
                selectedItems.add(item);
            }
            var distinctPlanIds = selectedItems.stream().map(PlanItem::getStudyPlanId).distinct().toList();
            if (distinctPlanIds.size() > 1) {
                throw new ConflictException("PLAN_MISMATCH",
                        "Все темы одного урока должны относиться к одному учебному плану");
            }
            var plan = requireOwnedPlan(tutorId, distinctPlanIds.get(0));
            if (plan.getStudentId() != lesson.studentId()) {
                throw new ConflictException("STUDENT_MISMATCH",
                        "Можно назначать только темы из учебного плана ученика этого урока");
            }
        }

        var oldLessonsToCompact = new HashSet<Long>();
        var currentOnTarget = planItems.findByLessonIdOrderByLessonPosition(lessonId);
        for (var existing : currentOnTarget) {
            existing.unassignFromLesson();
        }
        if (!currentOnTarget.isEmpty()) {
            planItems.saveAllAndFlush(currentOnTarget);
        }

        for (var item : selectedItems) {
            if (item.getLessonId() != null && item.getLessonId() != lessonId) {
                oldLessonsToCompact.add(item.getLessonId());
            }
        }

        for (int i = 0; i < selectedItems.size(); i++) {
            selectedItems.get(i).assignToLesson(lessonId, (short) i);
        }
        if (!selectedItems.isEmpty()) {
            planItems.saveAllAndFlush(selectedItems);
        }

        for (var oldLessonId : oldLessonsToCompact) {
            compactLessonAssignments(oldLessonId);
        }

        return selectedItems.stream()
                .map(item -> new LessonTopicSummary(
                        item.getId(),
                        item.getTitle(),
                        item.getPosition(),
                        item.getLessonPosition(),
                        item.isCompleted()))
                .toList();
    }

    @Transactional
    public StudyPlanView assignSingleTopicToLesson(long tutorId, long planId, long itemId, Long lessonId) {
        tutorLock.lock(tutorId);
        var plan = requireOwnedPlan(tutorId, planId);
        var item = requirePlanItem(planId, itemId);

        if (lessonId == null) {
            var oldLessonId = item.getLessonId();
            item.unassignFromLesson();
            planItems.saveAndFlush(item);
            if (oldLessonId != null) {
                compactLessonAssignments(oldLessonId);
            }
            return buildPlanView(tutorId, plan);
        }

        var lesson = lessonQueryService.requireOwned(tutorId, lessonId);
        requireMutableLessonStatus(lesson);
        if (lesson.studentId() != plan.getStudentId()) {
            throw new ConflictException("STUDENT_MISMATCH",
                    "Нельзя назначить тему на урок другого ученика");
        }

        var currentOnLesson = planItems.findByLessonIdOrderByLessonPosition(lessonId);
        if (currentOnLesson.stream().anyMatch(existing -> Objects.equals(existing.getId(), itemId))) {
            return buildPlanView(tutorId, plan);
        }
        if (currentOnLesson.stream().anyMatch(existing -> existing.getStudyPlanId() != planId)) {
            throw new ConflictException("PLAN_MISMATCH",
                    "На этот урок уже назначена тема из другого учебного плана");
        }
        if (currentOnLesson.size() >= 2) {
            throw new ConflictException("LESSON_TOPICS_FULL",
                    "На один урок нельзя назначить больше двух тем");
        }

        var oldLessonId = item.getLessonId();
        item.assignToLesson(lessonId, (short) currentOnLesson.size());
        planItems.saveAndFlush(item);
        if (oldLessonId != null && !oldLessonId.equals(lessonId)) {
            compactLessonAssignments(oldLessonId);
        }
        return buildPlanView(tutorId, plan);
    }

    @Transactional
    public StudyPlanView pairAdjacentTopicsOnLesson(long tutorId, long planId, long firstItemId, long lessonId) {
        tutorLock.lock(tutorId);
        var plan = requireOwnedPlan(tutorId, planId);
        var items = planItems.findByStudyPlanIdOrderByPosition(planId);
        int index = -1;
        for (int i = 0; i < items.size(); i++) {
            if (Objects.equals(items.get(i).getId(), firstItemId)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            throw new ResourceNotFoundException("Тема плана не найдена: " + firstItemId);
        }
        if (index + 1 >= items.size()) {
            throw new IllegalArgumentException("Нет следующей темы для объединения в спаренный урок");
        }
        var secondItemId = items.get(index + 1).getId();
        assignLessonTopics(tutorId, lessonId, List.of(firstItemId, secondItemId));
        return buildPlanView(tutorId, plan);
    }

    private void compactLessonAssignments(long lessonId) {
        var remaining = planItems.findByLessonIdOrderByLessonPosition(lessonId);
        for (int i = 0; i < remaining.size(); i++) {
            remaining.get(i).assignToLesson(lessonId, (short) i);
        }
        if (!remaining.isEmpty()) {
            planItems.saveAllAndFlush(remaining);
        }
    }

    private static void requireMutableLessonStatus(LessonBrief lesson) {
        if (lesson.status() == LessonStatus.COMPLETED || lesson.status() == LessonStatus.CANCELLED) {
            throw new ConflictException("INVALID_STATUS_TRANSITION",
                    "Темы можно назначать только на запланированное или перенесённое занятие");
        }
    }

    private StudyPlan requireOwnedPlan(long tutorId, long planId) {
        var plan = studyPlans.findById(planId)
                .orElseThrow(() -> new ResourceNotFoundException("Учебный план не найден: " + planId));
        studentService.requireOwned(tutorId, plan.getStudentId());
        return plan;
    }

    private PlanItem requirePlanItem(long planId, long itemId) {
        return planItems.findByIdAndStudyPlanId(itemId, planId)
                .orElseThrow(() -> new ResourceNotFoundException("Тема учебного плана не найдена: " + itemId));
    }

    private StudyPlanView buildPlanView(long tutorId, StudyPlan plan) {
        var items = planItems.findByStudyPlanIdOrderByPosition(plan.getId());
        var lessonIds = items.stream()
                .map(PlanItem::getLessonId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var lessonsById = lessonQueryService.findMapByIds(tutorId, lessonIds);
        return toPlanView(plan, items, lessonsById);
    }

    private static StudyPlanView toPlanView(StudyPlan plan,
                                            List<PlanItem> items,
                                            Map<Long, LessonBrief> lessonsById) {
        var itemViews = items.stream()
                .map(item -> {
                    var assignedLesson = item.getLessonId() != null ? lessonsById.get(item.getLessonId()) : null;
                    return new PlanItemView(
                            item.getId(),
                            item.getStudyPlanId(),
                            item.getSourceTopicId(),
                            item.getPosition(),
                            item.getTitle(),
                            item.getDescription(),
                            TopicPriority.fromCode(item.getPriority()),
                            item.isCompleted(),
                            item.getLessonId(),
                            item.getLessonPosition(),
                            assignedLesson);
                })
                .toList();
        return new StudyPlanView(plan.getId(), plan.getStudentId(), plan.getTemplateId(), plan.getTitle(), itemViews);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String normalizeRequired(String value, String errorMessage) {
        if (isBlank(value)) {
            throw new IllegalArgumentException(errorMessage);
        }
        return value.trim();
    }

    private static String normalizeOptional(String value) {
        return isBlank(value) ? null : value.trim();
    }
}
