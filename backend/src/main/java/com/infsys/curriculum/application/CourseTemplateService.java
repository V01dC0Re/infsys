package com.infsys.curriculum.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.persistence.CourseTemplate;
import com.infsys.curriculum.persistence.CourseTemplateRepository;
import com.infsys.curriculum.persistence.StudentCourseRepository;
import com.infsys.curriculum.persistence.StudentLesson;
import com.infsys.curriculum.persistence.StudentLessonRepository;
import com.infsys.curriculum.persistence.TemplateLesson;
import com.infsys.curriculum.persistence.TemplateLessonRepository;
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

/**
 * Шаблон курса: библиотека мастер-шаблонов.
 *
 * <p>Уроки шаблона не удаляются физически — архивация (§4.8) оставляет строку,
 * чтобы ссылки уроков учеников и пройденный прогресс продолжали жить.
 */
@Service
public class CourseTemplateService {
    private static final int REORDER_OFFSET = 1_000_000;

    private final CourseTemplateRepository templates;
    private final TemplateLessonRepository lessons;
    private final StudentCourseRepository courses;
    private final StudentLessonRepository courseLessons;
    private final UserAccountRepository accounts;
    private final TutorLock tutorLock;
    private final CourseMaterialService courseMaterials;

    public CourseTemplateService(CourseTemplateRepository templates,
                                 TemplateLessonRepository lessons,
                                 StudentCourseRepository courses,
                                 StudentLessonRepository courseLessons,
                                 UserAccountRepository accounts,
                                 TutorLock tutorLock,
                                 CourseMaterialService courseMaterials) {
        this.templates = templates;
        this.lessons = lessons;
        this.courses = courses;
        this.courseLessons = courseLessons;
        this.accounts = accounts;
        this.tutorLock = tutorLock;
        this.courseMaterials = courseMaterials;
    }

    @Transactional(readOnly = true)
    public List<CourseTemplateView> listTemplates(long tutorId) {
        var list = templates.findByTutorIdOrderByTitleAscIdAsc(tutorId);
        if (list.isEmpty()) {
            return List.of();
        }
        var templateIds = list.stream().map(CourseTemplate::getId).toList();
        var lessonsByTemplate = new LinkedHashMap<Long, List<TemplateLesson>>();
        for (var lesson : lessons.findByTemplateIdInOrderByTemplateIdAscPositionAsc(templateIds)) {
            lessonsByTemplate.computeIfAbsent(lesson.getTemplateId(), ignored -> new ArrayList<>()).add(lesson);
        }
        return list.stream()
                .map(template -> toView(tutorId, template, lessonsByTemplate.getOrDefault(template.getId(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    public CourseTemplateView getTemplate(long tutorId, long templateId) {
        var template = requireOwnedTemplate(tutorId, templateId);
        return toView(tutorId, template, lessons.findByTemplateIdOrderByPosition(templateId));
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
        return toView(tutorId, saved, List.of());
    }

    @Transactional
    public CourseTemplateView updateTemplate(long tutorId, long templateId, String title, String description) {
        var template = requireOwnedTemplate(tutorId, templateId);
        template.setTitle(normalizeRequired(title, "Укажите название шаблона"));
        template.setDescription(normalizeOptional(description));
        var saved = templates.saveAndFlush(template);
        return toView(tutorId, saved, lessons.findByTemplateIdOrderByPosition(templateId));
    }

    /**
     * Удаление шаблона. Курсы учеников переживают его: структура и прогресс
     * остаются, но наследовать становится неоткуда. Поэтому сначала итоговый
     * контент материализуется в оверлеи — иначе после ON DELETE SET NULL
     * у курса не осталось бы названия, а у запланированного урока заголовка.
     * Пройденный урок уже заморожен снимком, ему оверлей не нужен (§4.3).
     */
    @Transactional
    public void deleteTemplate(long tutorId, long templateId) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);

        var templateLessons = lessons.findByTemplateIdOrderByPosition(templateId);
        var templateLessonsById = templateLessons.stream()
                .collect(Collectors.toMap(TemplateLesson::getId, Function.identity()));

        var affectedCourses = courses.findByTemplateId(templateId);
        for (var course : affectedCourses) {
            if (course.getOverrideTitle() == null) {
                course.overrideTitle(template.getTitle());
            }
            if (course.getOverrideDescription() == null) {
                course.overrideDescription(template.getDescription());
            }
        }
        if (!affectedCourses.isEmpty()) {
            courses.saveAllAndFlush(affectedCourses);
        }

        for (var course : affectedCourses) {
            var courseLessonEntities = courseLessons.findByCourseIdOrderByPosition(course.getId()).stream()
                    .filter(lesson -> lesson.getTemplateLessonId() != null
                            && templateLessonsById.containsKey(lesson.getTemplateLessonId()))
                    .toList();
            courseMaterials.materializeFromTemplate(tutorId, course, courseLessonEntities);
        }

        if (!templateLessonsById.isEmpty()) {
            var affectedLessons = courseLessons.findByTemplateLessonIdIn(templateLessonsById.keySet());
            var materialized = new ArrayList<StudentLesson>(affectedLessons.size());
            for (var lesson : affectedLessons) {
                if (lesson.isDone()) {
                    // Контент уже в снимке: переопределения на пройденном не пишутся.
                    continue;
                }
                var source = templateLessonsById.get(lesson.getTemplateLessonId());
                if (lesson.getOverrideTitle() == null) {
                    lesson.overrideTitle(source.getTitle());
                }
                if (lesson.getOverrideDescription() == null) {
                    lesson.overrideDescription(source.getDescription());
                }
                materialized.add(lesson);
            }
            if (!materialized.isEmpty()) {
                courseLessons.saveAllAndFlush(materialized);
            }
        }

        templates.delete(template);
    }

    @Transactional
    public CourseTemplateView addLesson(long tutorId,
                                        long templateId,
                                        String title,
                                        String description) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        var existing = lessons.findByTemplateIdOrderByPosition(templateId);
        var nextPos = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getPosition() + 1;

        var lesson = new TemplateLesson(templateId, nextPos, normalizeRequired(title, "Укажите название урока"));
        lesson.updateContent(lesson.getTitle(), normalizeOverride(description));
        lessons.saveAndFlush(lesson);

        return toView(tutorId, template, lessons.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView updateLesson(long tutorId,
                                           long templateId,
                                           long lessonId,
                                           String title,
                                           String description) {
        var template = requireOwnedTemplate(tutorId, templateId);
        var lesson = requireTemplateLesson(templateId, lessonId);
        lesson.updateContent(
                normalizeRequired(title, "Укажите название урока"),
                normalizeOverride(description));
        lessons.saveAndFlush(lesson);

        return toView(tutorId, template, lessons.findByTemplateIdOrderByPosition(templateId));
    }

    /**
     * «Удаление» урока шаблона — архивация: строки учеников и ссылки
     * не трогаются, контент архивного урока продолжает читаться (§4.8).
     */
    @Transactional
    public CourseTemplateView attachMaterial(long tutorId, long templateId, long materialId) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        courseMaterials.attachToTemplate(tutorId, templateId, materialId);
        return toView(tutorId, template, lessons.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView detachMaterial(long tutorId, long templateId, long materialId) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        courseMaterials.detachFromTemplate(templateId, materialId);
        return toView(tutorId, template, lessons.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView attachLessonMaterial(long tutorId, long templateId, long lessonId, long materialId) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        var lesson = requireTemplateLesson(templateId, lessonId);
        courseMaterials.attachToTemplateLesson(tutorId, lesson.getId(), materialId);
        return toView(tutorId, template, lessons.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView detachLessonMaterial(long tutorId, long templateId, long lessonId, long materialId) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        var lesson = requireTemplateLesson(templateId, lessonId);
        courseMaterials.detachFromTemplateLesson(lesson.getId(), materialId);
        return toView(tutorId, template, lessons.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView archiveLesson(long tutorId, long templateId, long lessonId) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        var lesson = requireTemplateLesson(templateId, lessonId);
        lesson.setArchived(true);
        lessons.saveAndFlush(lesson);
        return toView(tutorId, template, lessons.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView restoreLesson(long tutorId, long templateId, long lessonId) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        var lesson = requireTemplateLesson(templateId, lessonId);
        lesson.setArchived(false);
        lessons.saveAndFlush(lesson);
        return toView(tutorId, template, lessons.findByTemplateIdOrderByPosition(templateId));
    }

    @Transactional
    public CourseTemplateView reorderLessons(long tutorId, long templateId, List<Long> orderedLessonIds) {
        tutorLock.lock(tutorId);
        var template = requireOwnedTemplate(tutorId, templateId);
        var existing = lessons.findByTemplateIdOrderByPosition(templateId);
        if (orderedLessonIds == null || orderedLessonIds.size() != existing.size()
                || new HashSet<>(orderedLessonIds).size() != existing.size()) {
            throw new IllegalArgumentException("Перечень уроков для сортировки должен полностью совпадать с уроками шаблона");
        }
        var byId = existing.stream().collect(Collectors.toMap(TemplateLesson::getId, Function.identity()));
        var reordered = new ArrayList<TemplateLesson>(existing.size());
        for (var id : orderedLessonIds) {
            var lesson = byId.get(id);
            if (lesson == null) {
                throw new IllegalArgumentException("Урок не принадлежит шаблону: " + id);
            }
            reordered.add(lesson);
        }

        // Избегаем временной коллизии UNIQUE(template_id, position) при перестановке.
        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).setPosition(REORDER_OFFSET + i);
        }
        lessons.saveAllAndFlush(reordered);

        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).setPosition(i);
        }
        lessons.saveAllAndFlush(reordered);

        return toView(tutorId, template, reordered);
    }

    CourseTemplate requireOwnedTemplate(long tutorId, long templateId) {
        return templates.findByIdAndTutorId(templateId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Шаблон курса не найден: " + templateId));
    }

    private TemplateLesson requireTemplateLesson(long templateId, long lessonId) {
        return lessons.findByIdAndTemplateId(lessonId, templateId)
                .orElseThrow(() -> new ResourceNotFoundException("Урок шаблона не найден: " + lessonId));
    }

    static String normalizeRequired(String value, String errorMessage) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(errorMessage);
        }
        return value.trim();
    }

    static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    /**
     * Значение поля из оверлея. Отличие от {@link #normalizeOptional}: пустая
     * строка — это осознанное «переопределено пустым», а не «не переопределено»
     * (§4.1). {@code null} по-прежнему означает «наследовать».
     */
    static String normalizeOverride(String value) {
        return value == null ? null : value.trim();
    }

    private CourseTemplateView toView(long tutorId, CourseTemplate template, List<TemplateLesson> lessonEntities) {
        var materials = courseMaterials.templateMaterials(tutorId, template.getId());
        var lessonMaterialIds = lessonEntities.stream().map(TemplateLesson::getId).toList();
        var byLesson = courseMaterials.templateLessonsMaterials(tutorId, lessonMaterialIds);
        var lessonViews = lessonEntities.stream()
                .map(l -> new CourseTemplateView.TemplateLessonView(
                        l.getId(),
                        l.getPosition(),
                        l.getTitle(),
                        l.getDescription(),
                        l.isArchived(),
                        byLesson.getOrDefault(l.getId(), List.of())))
                .toList();
        return new CourseTemplateView(
                template.getId(),
                template.getTitle(),
                template.getDescription(),
                materials,
                lessonViews);
    }
}
