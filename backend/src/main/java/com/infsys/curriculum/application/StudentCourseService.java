package com.infsys.curriculum.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.domain.LessonContent;
import com.infsys.curriculum.domain.LessonContentResolver;
import com.infsys.curriculum.domain.StudentLessonState;
import com.infsys.curriculum.persistence.CourseTemplate;
import com.infsys.curriculum.persistence.CourseTemplateRepository;
import com.infsys.curriculum.persistence.HiddenTemplateLesson;
import com.infsys.curriculum.persistence.HiddenTemplateLessonRepository;
import com.infsys.curriculum.persistence.StudentCourse;
import com.infsys.curriculum.persistence.StudentCourseRepository;
import com.infsys.curriculum.persistence.StudentLesson;
import com.infsys.curriculum.persistence.StudentLessonRepository;
import com.infsys.curriculum.persistence.TemplateLesson;
import com.infsys.curriculum.persistence.TemplateLessonRepository;
import com.infsys.curriculum.application.StudentCourseView.StudentLessonView;
import com.infsys.curriculum.application.StudentCourseView.StudentCurriculumView;
import com.infsys.identity.application.TutorLock;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.LessonSummaryQueryService.LessonBrief;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.students.application.StudentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Курс ученика: своя структура, живой контент (§1–§4).
 *
 * <p>Структура копируется один раз при назначении шаблона, контент читается
 * из шаблона в момент чтения с наложением разреженного оверлея ученика.
 * Правка ученика шаблон не трогает, перестановка список не реинтерпретирует,
 * прохождение замораживает контент снимком.
 */
@Service
public class StudentCourseService {
    private static final int REORDER_OFFSET = 1_000_000;
    private static final int MAX_LESSONS_PER_CLASS = 10;

    private final StudentCourseRepository courses;
    private final StudentLessonRepository courseLessons;
    private final CourseTemplateRepository templates;
    private final TemplateLessonRepository templateLessons;
    private final HiddenTemplateLessonRepository hiddenLessons;
    private final StudentService studentService;
    private final TutorLock tutorLock;
    private final LessonSummaryQueryService lessonQueryService;
    private final CourseMaterialService courseMaterials;

    public StudentCourseService(StudentCourseRepository courses,
                                StudentLessonRepository courseLessons,
                                CourseTemplateRepository templates,
                                TemplateLessonRepository templateLessons,
                                HiddenTemplateLessonRepository hiddenLessons,
                                StudentService studentService,
                                TutorLock tutorLock,
                                LessonSummaryQueryService lessonQueryService,
                                CourseMaterialService courseMaterials) {
        this.courses = courses;
        this.courseLessons = courseLessons;
        this.templates = templates;
        this.templateLessons = templateLessons;
        this.hiddenLessons = hiddenLessons;
        this.studentService = studentService;
        this.tutorLock = tutorLock;
        this.lessonQueryService = lessonQueryService;
        this.courseMaterials = courseMaterials;
    }

    // ------------------------------------------------------------------
    // Чтение (invariant 6: без синхронизации и побочных эффектов)
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public StudentCurriculumView getStudentCurriculum(long tutorId, long studentId) {
        studentService.requireOwned(tutorId, studentId);
        var studentCourses = courses.findByStudentIdOrderById(studentId);
        var upcomingLessons = lessonQueryService.findUpcomingForStudent(tutorId, studentId);
        if (studentCourses.isEmpty()) {
            return new StudentCurriculumView(studentId, List.of(), upcomingLessons);
        }
        var courseIds = studentCourses.stream().map(StudentCourse::getId).toList();
        var allLessons = courseLessons.findByCourseIdInOrderByCourseIdAscPositionAsc(courseIds);

        var templateIds = studentCourses.stream()
                .map(StudentCourse::getTemplateId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var templatesById = templateIds.isEmpty()
                ? Map.<Long, CourseTemplate>of()
                : templates.findAllById(templateIds).stream()
                        .collect(Collectors.toMap(CourseTemplate::getId, Function.identity()));

        var templateLessonIds = allLessons.stream()
                .map(StudentLesson::getTemplateLessonId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var templateLessonsById = templateLessonIds.isEmpty()
                ? Map.<Long, TemplateLesson>of()
                : templateLessons.findAllById(templateLessonIds).stream()
                        .collect(Collectors.toMap(TemplateLesson::getId, Function.identity()));

        var classIds = allLessons.stream()
                .map(StudentLesson::getLessonId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var classBriefsById = lessonQueryService.findMapByIds(tutorId, classIds);

        var lessonsByCourse = new LinkedHashMap<Long, List<StudentLesson>>();
        for (var lesson : allLessons) {
            lessonsByCourse.computeIfAbsent(lesson.getCourseId(), ignored -> new ArrayList<>()).add(lesson);
        }

        var lessonMaterialsByLesson = courseMaterials.lessonsMaterials(tutorId, allLessons);
        var views = studentCourses.stream()
                .map(course -> toCourseView(
                        course,
                        lookup(templatesById, course.getTemplateId()),
                        lessonsByCourse.getOrDefault(course.getId(), List.of()),
                        templateLessonsById,
                        classBriefsById,
                        courseMaterials.courseMaterials(tutorId, course),
                        lessonMaterialsByLesson))
                .toList();
        return new StudentCurriculumView(studentId, views, upcomingLessons);
    }

    // ------------------------------------------------------------------
    // Назначение шаблона и курс (§4.2)
    // ------------------------------------------------------------------

    /**
     * Единственный момент копирования структуры: создаются ссылки и порядок,
     * контент не копируется.
     */
    @Transactional
    public StudentCourseView createCourse(long tutorId, long studentId, Long templateId, String title) {
        tutorLock.lock(tutorId);
        studentService.requireOwned(tutorId, studentId);

        if (templateId == null) {
            var own = new StudentCourse(studentId, null);
            own.overrideTitle(CourseTemplateService.normalizeRequired(title, "Укажите название курса"));
            var saved = courses.saveAndFlush(own);
            return buildCourseView(tutorId, saved);
        }

        var template = templates.findByIdAndTutorId(templateId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Шаблон курса не найден: " + templateId));
        var course = new StudentCourse(studentId, templateId);
        var requestedTitle = CourseTemplateService.normalizeOptional(title);
        if (requestedTitle != null && !requestedTitle.equals(template.getTitle())) {
            course.overrideTitle(requestedTitle);
        }
        var savedCourse = courses.saveAndFlush(course);

        var sourceLessons = templateLessons.findByTemplateIdOrderByPosition(templateId);
        var created = new ArrayList<StudentLesson>(sourceLessons.size());
        for (int i = 0; i < sourceLessons.size(); i++) {
            var templateLesson = sourceLessons.get(i);
            if (templateLesson.isArchived()) {
                continue;
            }
            var courseLesson = new StudentLesson(savedCourse.getId(), templateLesson.getId(), i, null);
            created.add(courseLesson);
        }
        if (!created.isEmpty()) {
            courseLessons.saveAllAndFlush(created);
        }
        return buildCourseView(tutorId, savedCourse);
    }

    /**
     * Правка контента курса. Пофайлово: {@code null} — поле не трогаем
     * (оно продолжает наследоваться), пустая строка — «переопределено пустым».
     * Свой курс (без шаблона) правится так же: наследовать ему неоткуда,
     * поэтому его контент целиком живёт в оверлее.
     */
    @Transactional
    public StudentCourseView updateCourseContent(long tutorId,
                                                 long courseId,
                                                 String title,
                                                 String description) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        if (title != null) {
            course.overrideTitle(CourseTemplateService.normalizeRequired(title, "Укажите название курса"));
        }
        if (description != null) {
            course.overrideDescription(CourseTemplateService.normalizeOverride(description));
        }
        var saved = courses.saveAndFlush(course);
        return buildCourseView(tutorId, saved);
    }

    /**
     * Сброс переопределения: поле снова наследуется из шаблона.
     * У своего курса наследовать нечего, поэтому сброс запрещён: курс
     * остался бы без названия.
     */
    @Transactional
    public StudentCourseView resetCourseContent(long tutorId, long courseId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        requireOverridable(course.getTemplateId(), "у курса нет шаблона");
        course.resetTitle();
        course.resetDescription();
        courseMaterials.resetCourseMaterials(course);
        var saved = courses.saveAndFlush(course);
        return buildCourseView(tutorId, saved);
    }

    @Transactional
    public void deleteCourse(long tutorId, long courseId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        courses.delete(course);
    }

    // ------------------------------------------------------------------
    // Уроки курса (§4.3–4.7)
    // ------------------------------------------------------------------

    /** Правка контента: пишем в оверлей, шаблон не затрагиваем (invariant 1). */
    @Transactional
    public StudentCourseView updateLessonContent(long tutorId,
                                                 long courseId,
                                                 long lessonId,
                                                 String title,
                                                 String description) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var lesson = requireCourseLesson(courseId, lessonId);
        requireEditableContent(lesson);
        // Пофайлово (§4.3): правится только присланное поле, остальные
        // продолжают наследоваться из шаблона и не «замораживаются».
        if (title != null) {
            lesson.overrideTitle(CourseTemplateService.normalizeRequired(title, "Укажите название урока"));
        }
        if (description != null) {
            lesson.overrideDescription(CourseTemplateService.normalizeOverride(description));
        }
        courseLessons.saveAndFlush(lesson);
        return buildCourseView(tutorId, course);
    }

    /** Сброс переопределения: поле снова наследуется (или становится пустым у своего урока). */
    @Transactional
    public StudentCourseView resetLessonContent(long tutorId, long courseId, long lessonId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var lesson = requireCourseLesson(courseId, lessonId);
        requireEditableContent(lesson);
        if (lesson.getTemplateLessonId() == null) {
            throw new ConflictException("OWN_LESSON_HAS_NO_TEMPLATE",
                    "У своего урока нет шаблона: сбрасывать нечего");
        }
        lesson.resetOverride();
        courseLessons.saveAndFlush(lesson);
        return buildCourseView(tutorId, course);
    }

    /** Свой урок (§4.5): строка без ссылки, контент целиком в оверлее. */
    @Transactional
    public StudentCourseView addOwnLesson(long tutorId,
                                          long courseId,
                                          String title,
                                          String description) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var existing = courseLessons.findByCourseIdOrderByPosition(courseId);
        var nextPos = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getPosition() + 1;

        var lesson = new StudentLesson(courseId, null, nextPos,
                CourseTemplateService.normalizeRequired(title, "Укажите название урока"));
        lesson.overrideDescription(CourseTemplateService.normalizeOverride(description));
        courseLessons.saveAndFlush(lesson);
        return buildCourseView(tutorId, course);
    }

    /**
     * Удаление урока (§4.6): свой урок просто исчезает; связанный помечается
     * скрытым, чтобы не предлагался снова. Пройденный урок удаляется только
     * с явным подтверждением — вместе со строкой исчезает снимок.
     */
    @Transactional
    public StudentCourseView deleteLesson(long tutorId, long courseId, long lessonId, boolean confirmCompleted) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var lesson = requireCourseLesson(courseId, lessonId);
        if (lesson.isDone() && !confirmCompleted) {
            throw new ConflictException("COMPLETED_LESSON_DELETE_CONFIRMATION_REQUIRED",
                    "Урок уже пройден: его удаление стирает историю прохождения, подтвердите удаление");
        }
        var oldClassId = lesson.getLessonId();
        var templateLessonId = lesson.getTemplateLessonId();

        courseLessons.delete(lesson);
        courseLessons.flush();

        if (templateLessonId != null && templateLessons.existsById(templateLessonId)) {
            hiddenLessons.save(new HiddenTemplateLesson(courseId, templateLessonId));
        }
        if (oldClassId != null) {
            compactClassAssignments(oldClassId);
        }
        renumber(courseId);
        return buildCourseView(tutorId, course);
    }

    // ------------------------------------------------------------------
    // Материалы курса и урока
    // ------------------------------------------------------------------

    /** Прикрепление файла к курсу: первый раз включает переопределение набора шаблона. */
    @Transactional
    public StudentCourseView attachMaterial(long tutorId, long courseId, long materialId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        courseMaterials.attachToCourse(tutorId, course, materialId);
        return buildCourseView(tutorId, course);
    }

    @Transactional
    public StudentCourseView detachMaterial(long tutorId, long courseId, long materialId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        courseMaterials.detachFromCourse(course, materialId);
        return buildCourseView(tutorId, course);
    }

    /**
     * Прикрепление файла к уроку: свой файл добавляется в дельту, скрытый
     * файл шаблона возвращается. Пройденный урок менять нельзя.
     */
    @Transactional
    public StudentCourseView attachLessonMaterial(long tutorId, long courseId, long lessonId, long materialId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var lesson = requireCourseLesson(courseId, lessonId);
        courseMaterials.attachToLesson(tutorId, lesson, materialId);
        return buildCourseView(tutorId, course);
    }

    /** Открепление: свой файл удаляется, унаследованный — скрывается. */
    @Transactional
    public StudentCourseView detachLessonMaterial(long tutorId, long courseId, long lessonId, long materialId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var lesson = requireCourseLesson(courseId, lessonId);
        courseMaterials.detachFromLesson(lesson, materialId);
        return buildCourseView(tutorId, course);
    }

    /** Перемещение уроков (§4.4): меняется только позиция строк. */
    @Transactional
    public StudentCourseView reorderLessons(long tutorId, long courseId, List<Long> orderedLessonIds) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var existing = courseLessons.findByCourseIdOrderByPosition(courseId);
        if (orderedLessonIds == null || orderedLessonIds.size() != existing.size()
                || new HashSet<>(orderedLessonIds).size() != existing.size()) {
            throw new IllegalArgumentException("Перечень уроков для сортировки должен полностью совпадать с уроками курса");
        }
        var byId = existing.stream().collect(Collectors.toMap(StudentLesson::getId, Function.identity()));
        var reordered = new ArrayList<StudentLesson>(existing.size());
        for (var id : orderedLessonIds) {
            var lesson = byId.get(id);
            if (lesson == null) {
                throw new IllegalArgumentException("Урок не принадлежит курсу: " + id);
            }
            reordered.add(lesson);
        }
        requireCompletedLessonsStayInPlace(existing, orderedLessonIds);
        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).setPosition(REORDER_OFFSET + i);
        }
        courseLessons.saveAllAndFlush(reordered);
        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).setPosition(i);
        }
        courseLessons.saveAllAndFlush(reordered);
        return buildCourseView(tutorId, course);
    }

    /** Прохождение (§4.7): снимок итогового контента, дальше шаблон не влияет. */
    @Transactional
    public StudentCourseView completeLesson(long tutorId, long courseId, long lessonId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var lesson = requireCourseLesson(courseId, lessonId);
        if (lesson.isDone()) {
            return buildCourseView(tutorId, course);
        }
        var content = resolveContent(lesson);
        courseMaterials.snapshotLesson(tutorId, lesson);
        lesson.complete(content.title(), content.description());
        courseLessons.saveAndFlush(lesson);
        return buildCourseView(tutorId, course);
    }

    // ------------------------------------------------------------------
    // Отвязка и новые уроки шаблона (§4.8, §4.9)
    // ------------------------------------------------------------------

    /**
     * Отвязка (§4.8): итоговый контент записывается в оверлей, ссылка
     * обнуляется — урок становится своим. Пройденный урок отвязать нельзя:
     * его контент заморожен снимком, а ссылка — часть истории прохождения.
     */
    @Transactional
    public StudentCourseView detachLesson(long tutorId, long courseId, long lessonId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var lesson = requireCourseLesson(courseId, lessonId);
        if (lesson.getTemplateLessonId() == null) {
            return buildCourseView(tutorId, course);
        }
        requireNotDone(lesson, "Пройденный урок нельзя отвязать от шаблона");
        // Урок становится своим, наследовать ему больше неоткуда:
        // итоговый контент записывается в оверлей целиком (§4.8).
        var content = resolveContent(lesson);
        courseMaterials.materializeLesson(tutorId, lesson);
        lesson.overrideTitle(content.title());
        lesson.overrideDescription(content.description());
        lesson.detachFromTemplate();
        courseLessons.saveAndFlush(lesson);
        return buildCourseView(tutorId, course);
    }

    /**
     * Явное добавление уроков шаблона в курс: в конец или перед уроком
     * {@code beforeLessonId}. Добавление — это и есть отмена скрытия.
     */
    @Transactional
    public StudentCourseView addTemplateLessons(long tutorId,
                                                long courseId,
                                                List<Long> templateLessonIds,
                                                Long beforeLessonId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        if (course.getTemplateId() == null) {
            throw new ConflictException("COURSE_WITHOUT_TEMPLATE",
                    "У курса нет шаблона: добавлять из шаблона нечего");
        }
        if (templateLessonIds == null || templateLessonIds.isEmpty()) {
            return buildCourseView(tutorId, course);
        }
        var templateLessonsToAdd = new ArrayList<TemplateLesson>(templateLessonIds.size());
        for (var id : templateLessonIds) {
            var templateLesson = templateLessons.findById(id)
                    .filter(tl -> tl.getTemplateId() == course.getTemplateId())
                    .orElseThrow(() -> new ResourceNotFoundException("Урок шаблона не найден: " + id));
            if (templateLesson.isArchived()) {
                throw new ConflictException("TEMPLATE_LESSON_ARCHIVED",
                        "Урок удалён из шаблона и не может быть добавлен");
            }
            templateLessonsToAdd.add(templateLesson);
        }

        var existing = new ArrayList<>(courseLessons.findByCourseIdOrderByPosition(courseId));
        int insertAt = existing.size();
        if (beforeLessonId != null) {
            insertAt = -1;
            for (int i = 0; i < existing.size(); i++) {
                if (Objects.equals(existing.get(i).getId(), beforeLessonId)) {
                    insertAt = i;
                    break;
                }
            }
            if (insertAt < 0) {
                throw new ResourceNotFoundException("Урок курса не найден: " + beforeLessonId);
            }
        }

        var created = new ArrayList<StudentLesson>(templateLessonsToAdd.size());
        for (var templateLesson : templateLessonsToAdd) {
            var addedLesson = new StudentLesson(courseId, templateLesson.getId(), 0, null);
            created.add(addedLesson);
        }
        existing.addAll(insertAt, created);

        // Сдвигаем позиции одним проходом: сначала в «безопасный» диапазон,
        // затем в плотную нумерацию — это одна транзакция (§4.4).
        for (int i = 0; i < existing.size(); i++) {
            existing.get(i).setPosition(REORDER_OFFSET + i);
        }
        courseLessons.saveAllAndFlush(existing);
        for (int i = 0; i < existing.size(); i++) {
            existing.get(i).setPosition(i);
        }
        courseLessons.saveAllAndFlush(existing);

        for (var templateLesson : templateLessonsToAdd) {
            hiddenLessons.deleteByIdCourseIdAndIdTemplateLessonId(courseId, templateLesson.getId());
        }
        return buildCourseView(tutorId, course);
    }

    // ------------------------------------------------------------------
    // Привязка уроков курса к занятию расписания
    // ------------------------------------------------------------------

    @Transactional
    public StudentCourseView assignLessonToClass(long tutorId, long courseId, long lessonId, Long classId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var lesson = requireCourseLesson(courseId, lessonId);

        if (classId == null) {
            requireNotDone(lesson, "Пройденный урок нельзя снять с занятия");
            var oldClassId = lesson.getLessonId();
            lesson.unassignFromLesson();
            courseLessons.saveAndFlush(lesson);
            if (oldClassId != null) {
                compactClassAssignments(oldClassId);
            }
            syncCourseOrderBySchedule(tutorId, courseId);
            return buildCourseView(tutorId, course);
        }

        var brief = lessonQueryService.requireOwned(tutorId, classId);
        requireMutableClassStatus(brief);
        if (brief.studentId() != course.getStudentId()) {
            throw new ConflictException("STUDENT_MISMATCH", "Нельзя назначить урок курса на занятие другого ученика");
        }
        if (lesson.isDone() && !Objects.equals(lesson.getLessonId(), classId)
                && brief.status() != LessonStatus.COMPLETED && brief.endAt().isAfter(Instant.now())) {
            throw new ConflictException("LESSON_LOCKED",
                    "Нельзя перенести уже пройденный урок курса на будущее занятие");
        }

        var currentOnClass = courseLessons.findByLessonIdOrderByLessonPosition(classId);
        if (currentOnClass.stream().anyMatch(existing -> Objects.equals(existing.getId(), lessonId))) {
            return buildCourseView(tutorId, course);
        }
        if (currentOnClass.size() >= MAX_LESSONS_PER_CLASS) {
            throw new ConflictException("LESSON_FULL",
                    "На одно занятие нельзя назначить больше " + MAX_LESSONS_PER_CLASS + " уроков");
        }

        var oldClassId = lesson.getLessonId();
        lesson.assignToLesson(classId, (short) currentOnClass.size());
        courseLessons.saveAndFlush(lesson);
        if (oldClassId != null && !oldClassId.equals(classId)) {
            compactClassAssignments(oldClassId);
        }
        syncCourseOrderBySchedule(tutorId, courseId);
        return buildCourseView(tutorId, course);
    }

    /** Спаривание урока с соседним по списку курса на одно занятие. */
    @Transactional
    public StudentCourseView pairAdjacentLessons(long tutorId, long courseId, long firstLessonId, long classId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var lessons = courseLessons.findByCourseIdOrderByPosition(courseId);
        int index = -1;
        for (int i = 0; i < lessons.size(); i++) {
            if (Objects.equals(lessons.get(i).getId(), firstLessonId)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            throw new ResourceNotFoundException("Урок курса не найден: " + firstLessonId);
        }
        if (index + 1 >= lessons.size()) {
            throw new IllegalArgumentException("Нет следующего урока для объединения в спаренное занятие");
        }
        assignLessonToClass(tutorId, courseId, firstLessonId, classId);
        assignLessonToClass(tutorId, courseId, lessons.get(index + 1).getId(), classId);
        return buildCourseView(tutorId, course);
    }

    /** Полная замена состава уроков на занятии (допускаются темы разных курсов того же ученика). */
    @Transactional
    public List<LessonTopicSummary> assignClassTopics(long tutorId, long classId, List<Long> orderedLessonIds) {
        return assignClassTopics(tutorId, classId, orderedLessonIds, null);
    }

    @Transactional
    public List<LessonTopicSummary> assignClassTopics(long tutorId, long classId,
                                                     List<Long> orderedLessonIds, Integer expectedVersion) {
        tutorLock.lock(tutorId);
        var brief = lessonQueryService.requireOwned(tutorId, classId);
        if (expectedVersion != null && brief.version() != expectedVersion) {
            throw new ConflictException("VERSION_CONFLICT", "Занятие было изменено. Обновите расписание и повторите попытку.");
        }
        requireMutableClassStatus(brief);

        var requestedIds = orderedLessonIds == null ? List.<Long>of() : orderedLessonIds;
        if (requestedIds.size() > MAX_LESSONS_PER_CLASS) {
            throw new IllegalArgumentException(
                    "На одно занятие можно назначить максимум " + MAX_LESSONS_PER_CLASS + " уроков");
        }
        if (new HashSet<>(requestedIds).size() != requestedIds.size()) {
            throw new IllegalArgumentException("Нельзя назначить один и тот же урок на занятие дважды");
        }

        var selected = new ArrayList<StudentLesson>(requestedIds.size());
        if (!requestedIds.isEmpty()) {
            var loaded = courseLessons.findAllById(requestedIds).stream()
                    .collect(Collectors.toMap(StudentLesson::getId, Function.identity()));
            for (var id : requestedIds) {
                var lesson = loaded.get(id);
                if (lesson == null) {
                    throw new ResourceNotFoundException("Урок курса не найден: " + id);
                }
                selected.add(lesson);
            }
            var courseIds = selected.stream().map(StudentLesson::getCourseId).distinct().toList();
            for (var courseId : courseIds) {
                var course = requireOwnedCourse(tutorId, courseId);
                if (course.getStudentId() != brief.studentId()) {
                    throw new ConflictException("STUDENT_MISMATCH",
                            "Можно назначать только уроки курсов этого ученика");
                }
                for (var item : selected) {
                    if (item.isDone() && !Objects.equals(item.getLessonId(), classId)
                            && brief.status() != LessonStatus.COMPLETED && brief.endAt().isAfter(Instant.now())) {
                        throw new ConflictException("LESSON_LOCKED",
                                "Нельзя перенести уже пройденный урок курса на будущее занятие");
                    }
                }
            }
        }

        var displacedClasses = new HashSet<Long>();
        var touchedCourses = new HashSet<Long>();
        var currentOnClass = courseLessons.findByLessonIdOrderByLessonPosition(classId);
        // Полная замена состава — тоже способ снять урок с занятия, поэтому
        // пройденный урок обязан остаться в списке.
        var requestedSet = new HashSet<>(requestedIds);
        for (var existing : currentOnClass) {
            if (existing.isDone() && !requestedSet.contains(existing.getId())) {
                throw new ConflictException("LESSON_LOCKED", "Пройденный урок нельзя снять с занятия");
            }
            touchedCourses.add(existing.getCourseId());
        }
        for (var existing : currentOnClass) {
            existing.unassignFromLesson();
        }
        if (!currentOnClass.isEmpty()) {
            courseLessons.saveAllAndFlush(currentOnClass);
        }

        for (var lesson : selected) {
            touchedCourses.add(lesson.getCourseId());
            if (lesson.getLessonId() != null && lesson.getLessonId() != classId) {
                displacedClasses.add(lesson.getLessonId());
            }
        }
        for (int i = 0; i < selected.size(); i++) {
            selected.get(i).assignToLesson(classId, (short) i);
        }
        if (!selected.isEmpty()) {
            courseLessons.saveAllAndFlush(selected);
        }
        for (var displaced : displacedClasses) {
            compactClassAssignments(displaced);
        }
        for (var touchedCourseId : touchedCourses) {
            syncCourseOrderBySchedule(tutorId, touchedCourseId);
        }

        var titlesByCourseId = loadCourseTitles(selected);
        return selected.stream()
                .map(lesson -> toTopicSummary(lesson, titlesByCourseId.get(lesson.getCourseId())))
                .toList();
    }

    /**
     * Перестраивает незавершённые уроки курса в хронологическом порядке привязанных занятий
     * (неназначенные остаются следом внутри своего сегмента; пройденные позиции не сдвигаются).
     */
    @Transactional
    public void syncCourseOrderBySchedule(long tutorId, long courseId) {
        var current = courseLessons.findByCourseIdOrderByPosition(courseId);
        if (current.size() <= 1) {
            return;
        }
        var classIds = current.stream()
                .map(StudentLesson::getLessonId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (classIds.isEmpty()) {
            return;
        }
        var classBriefs = lessonQueryService.findMapByIds(tutorId, classIds);

        var ordered = new ArrayList<StudentLesson>(current.size());
        int idx = 0;
        while (idx < current.size()) {
            var item = current.get(idx);
            if (item.isDone()) {
                ordered.add(item);
                idx++;
                continue;
            }
            int end = idx;
            while (end < current.size() && !current.get(end).isDone()) {
                end++;
            }
            var segment = new ArrayList<StudentLesson>(current.subList(idx, end));
            segment.sort(Comparator
                    .comparingInt((StudentLesson l) -> lookup(classBriefs, l.getLessonId()) != null ? 0 : 1)
                    .thenComparing(l -> {
                        var brief = lookup(classBriefs, l.getLessonId());
                        return brief != null ? brief.startAt() : Instant.MAX;
                    })
                    .thenComparingInt(l -> l.getLessonId() != null ? l.getLessonPosition() : 0)
                    .thenComparingInt(StudentLesson::getPosition));
            ordered.addAll(segment);
            idx = end;
        }

        boolean changed = false;
        for (int i = 0; i < current.size(); i++) {
            if (!Objects.equals(current.get(i).getId(), ordered.get(i).getId())) {
                changed = true;
                break;
            }
        }
        if (!changed) {
            return;
        }
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setPosition(REORDER_OFFSET + i);
        }
        courseLessons.saveAllAndFlush(ordered);
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setPosition(i);
        }
        courseLessons.saveAllAndFlush(ordered);
    }

    @Transactional
    public void syncStudentCourses(long tutorId, long studentId) {
        for (var course : courses.findByStudentIdOrderById(studentId)) {
            syncCourseOrderBySchedule(tutorId, course.getId());
        }
    }

    @Transactional
    public StudentCourseView rebalanceCourseOrder(long tutorId, long courseId) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        syncCourseOrderBySchedule(tutorId, courseId);
        return buildCourseView(tutorId, course);
    }

    @Transactional
    public StudentCourseView distributeCourseToUpcoming(long tutorId, long courseId, boolean rebalanceAllPlanned) {
        tutorLock.lock(tutorId);
        var course = requireOwnedCourse(tutorId, courseId);
        var upcoming = lessonQueryService.findUpcomingForStudent(tutorId, course.getStudentId());
        if (upcoming.isEmpty()) {
            return buildCourseView(tutorId, course);
        }
        var upcomingIds = upcoming.stream().map(LessonBrief::id).toList();
        var existingByClass = courseLessons.findByLessonIdInOrderByLessonIdAscLessonPositionAsc(upcomingIds).stream()
                .collect(Collectors.groupingBy(StudentLesson::getLessonId));

        if (rebalanceAllPlanned) {
            var toUnassign = new ArrayList<StudentLesson>();
            for (var brief : upcoming) {
                var assigned = existingByClass.getOrDefault(brief.id(), List.of());
                boolean hasForeignOrDone = assigned.stream()
                        .anyMatch(l -> l.isDone() || l.getCourseId() != courseId);
                if (!hasForeignOrDone) {
                    for (var l : assigned) {
                        l.unassignFromLesson();
                        toUnassign.add(l);
                    }
                }
            }
            if (!toUnassign.isEmpty()) {
                courseLessons.saveAllAndFlush(toUnassign);
            }
        }

        // Перечитываем после возможного снятия и распределяем на пустые будущие занятия по порядку
        var refreshedAssigned = courseLessons.findByLessonIdInOrderByLessonIdAscLessonPositionAsc(upcomingIds).stream()
                .collect(Collectors.groupingBy(StudentLesson::getLessonId));
        var emptyUpcomingIds = upcoming.stream()
                .filter(brief -> refreshedAssigned.getOrDefault(brief.id(), List.of()).isEmpty())
                .map(LessonBrief::id)
                .toList();

        autoAssignCourseLessons(tutorId, course.getStudentId(), courseId, emptyUpcomingIds);
        return buildCourseView(tutorId, course);
    }

    /**
     * Назначает свободные незавершённые уроки курса по очереди на хронологический список занятий.
     */
    @Transactional
    public int autoAssignCourseLessons(long tutorId,
                                       long studentId,
                                       long courseId,
                                       List<Long> orderedClassIds) {
        if (orderedClassIds == null || orderedClassIds.isEmpty()) {
            return 0;
        }
        var course = requireOwnedCourseForStudent(tutorId, studentId, courseId);
        var freeTopics = courseLessons.findByCourseIdOrderByPosition(course.getId()).stream()
                .filter(l -> !l.isDone() && l.getLessonId() == null)
                .toList();
        if (freeTopics.isEmpty()) {
            return 0;
        }

        var existingCounts = new LinkedHashMap<Long, Integer>();
        for (var assigned : courseLessons.findByLessonIdInOrderByLessonIdAscLessonPositionAsc(orderedClassIds)) {
            if (assigned.getLessonId() != null) {
                existingCounts.merge(assigned.getLessonId(), 1, Integer::sum);
            }
        }

        int topicCursor = 0;
        int assignedCount = 0;
        var toSave = new ArrayList<StudentLesson>();
        var briefsById = lessonQueryService.findMapByIds(tutorId, orderedClassIds);
        for (var classId : orderedClassIds) {
            if (topicCursor >= freeTopics.size()) {
                break;
            }
            var brief = briefsById.get(classId);
            if (brief == null || brief.studentId() != studentId
                    || brief.status() == LessonStatus.COMPLETED || brief.status() == LessonStatus.CANCELLED) {
                continue;
            }
            int currentCount = existingCounts.getOrDefault(classId, 0);
            if (currentCount >= MAX_LESSONS_PER_CLASS) {
                continue;
            }
            var topic = freeTopics.get(topicCursor++);
            topic.assignToLesson(classId, (short) currentCount);
            existingCounts.put(classId, currentCount + 1);
            toSave.add(topic);
            assignedCount++;
        }

        if (!toSave.isEmpty()) {
            courseLessons.saveAllAndFlush(toSave);
            syncCourseOrderBySchedule(tutorId, courseId);
        }
        return assignedCount;
    }

    @Transactional(readOnly = true)
    public StudentCourse requireOwnedCourseForStudent(long tutorId, long studentId, long courseId) {
        var course = requireOwnedCourse(tutorId, courseId);
        if (course.getStudentId() != studentId) {
            throw new ConflictException("STUDENT_MISMATCH",
                    "Выбранный курс принадлежит другому ученику");
        }
        return course;
    }

    @Transactional(readOnly = true)
    public Map<Long, String> resolveCourseTitles(Collection<Long> courseIds) {
        if (courseIds == null || courseIds.isEmpty()) {
            return Map.of();
        }
        var loadedCourses = courses.findAllById(courseIds);
        return resolveCourseTitlesFromEntities(loadedCourses);
    }

    @Transactional(readOnly = true)
    public List<LessonTopicSummary> findTopicsForClass(long classId) {
        var assigned = courseLessons.findByLessonIdOrderByLessonPosition(classId);
        var titlesByCourseId = loadCourseTitles(assigned);
        return assigned.stream()
                .map(lesson -> toTopicSummary(lesson, titlesByCourseId.get(lesson.getCourseId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, List<LessonTopicSummary>> findTopicsByClassIds(java.util.Collection<Long> classIds) {
        if (classIds.isEmpty()) {
            return Map.of();
        }
        var assigned = courseLessons.findByLessonIdInOrderByLessonIdAscLessonPositionAsc(classIds);
        var titlesByCourseId = loadCourseTitles(assigned);
        var grouped = new LinkedHashMap<Long, List<LessonTopicSummary>>();
        for (var lesson : assigned) {
            if (lesson.getLessonId() == null) {
                continue;
            }
            grouped.computeIfAbsent(lesson.getLessonId(), ignored -> new ArrayList<>())
                    .add(toTopicSummary(lesson, titlesByCourseId.get(lesson.getCourseId())));
        }
        return grouped;
    }

    private Map<Long, String> loadCourseTitles(List<StudentLesson> lessons) {
        if (lessons.isEmpty()) {
            return Map.of();
        }
        var courseIds = lessons.stream().map(StudentLesson::getCourseId).distinct().toList();
        return resolveCourseTitlesFromEntities(courses.findAllById(courseIds));
    }

    private Map<Long, String> resolveCourseTitlesFromEntities(List<StudentCourse> loadedCourses) {
        if (loadedCourses.isEmpty()) {
            return Map.of();
        }
        var templateIds = loadedCourses.stream()
                .map(StudentCourse::getTemplateId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var templatesById = templateIds.isEmpty()
                ? Map.<Long, CourseTemplate>of()
                : templates.findAllById(templateIds).stream()
                        .collect(Collectors.toMap(CourseTemplate::getId, Function.identity()));
        var titles = new LinkedHashMap<Long, String>();
        for (var course : loadedCourses) {
            String title = course.getOverrideTitle();
            if (title == null && course.getTemplateId() != null) {
                var tpl = templatesById.get(course.getTemplateId());
                if (tpl != null) {
                    title = tpl.getTitle();
                }
            }
            titles.put(course.getId(), title != null ? title : "");
        }
        return titles;
    }

    private LessonTopicSummary toTopicSummary(StudentLesson lesson, String courseTitle) {
        return new LessonTopicSummary(
                lesson.getId(),
                lesson.getCourseId(),
                courseTitle,
                resolveContent(lesson).title(),
                lesson.getPosition(),
                lesson.getLessonPosition(),
                lesson.isDone());
    }

    // ------------------------------------------------------------------
    // Внутреннее
    // ------------------------------------------------------------------

    private void compactClassAssignments(long classId) {
        var remaining = courseLessons.findByLessonIdOrderByLessonPosition(classId);
        for (int i = 0; i < remaining.size(); i++) {
            remaining.get(i).assignToLesson(classId, (short) i);
        }
        if (!remaining.isEmpty()) {
            courseLessons.saveAllAndFlush(remaining);
        }
    }

    private void renumber(long courseId) {
        var remaining = courseLessons.findByCourseIdOrderByPosition(courseId);
        for (int i = 0; i < remaining.size(); i++) {
            remaining.get(i).setPosition(i);
        }
        if (!remaining.isEmpty()) {
            courseLessons.saveAllAndFlush(remaining);
        }
    }

    private LessonContent resolveContent(StudentLesson lesson) {
        TemplateLesson template = lesson.getTemplateLessonId() == null
                ? null
                : templateLessons.findById(lesson.getTemplateLessonId()).orElse(null);
        return LessonContentResolver.resolve(lesson, template);
    }

    /**
     * Итоговый контент урока. Для пройденного — снимок; иначе оверлей
     * поверх шаблона; у своего урока шаблона нет.
     */
    public LessonContent resolveContentFor(long tutorId, long courseId, long lessonId) {
        requireOwnedCourse(tutorId, courseId);
        return resolveContent(requireCourseLesson(courseId, lessonId));
    }

    /**
     * Пройденный урок неизменен (§6.4): его позиция, привязка к занятию
     * и ссылка на шаблон зафиксированы, иначе поедет история прохождения.
     */
    private static void requireNotDone(StudentLesson lesson, String message) {
        if (lesson.isDone()) {
            throw new ConflictException("LESSON_LOCKED", message);
        }
    }

    /**
     * Перестановка разрешена, только если ни один пройденный урок не меняет
     * свою позицию: иначе пройденный урок «уехал» бы в списке вместе с соседями.
     */
    private static void requireCompletedLessonsStayInPlace(List<StudentLesson> current, List<Long> orderedLessonIds) {
        var newIndexById = new LinkedHashMap<Long, Integer>();
        for (int i = 0; i < orderedLessonIds.size(); i++) {
            newIndexById.put(orderedLessonIds.get(i), i);
        }
        for (int i = 0; i < current.size(); i++) {
            var lesson = current.get(i);
            if (lesson.isDone() && newIndexById.get(lesson.getId()) != i) {
                throw new ConflictException("LESSON_LOCKED",
                        "Пройденный урок нельзя переставить: его позиция в списке зафиксирована");
            }
        }
    }

    private static void requireEditableContent(StudentLesson lesson) {
        if (lesson.getState() == StudentLessonState.DONE) {
            throw new ConflictException("COMPLETED_LESSON_IS_IMMUTABLE",
                    "Пройденный урок неизменен: контент взят из снимка, правка и сброс недоступны");
        }
    }

    private static void requireOverridable(Long templateId, String reason) {
        if (templateId == null) {
            throw new ConflictException("NOTHING_TO_INHERIT", "Нечего наследовать: " + reason);
        }
    }

    private static void requireMutableClassStatus(LessonBrief brief) {
        if (brief.status() == LessonStatus.COMPLETED || brief.status() == LessonStatus.CANCELLED) {
            throw new ConflictException("INVALID_STATUS_TRANSITION",
                    "Уроки можно назначать только на запланированное или перенесённое занятие");
        }
    }

    @Transactional(readOnly = true)
    public void requireOwnedCourseLesson(long tutorId, long studentLessonId) {
        var lesson = courseLessons.findById(studentLessonId)
                .orElseThrow(() -> new ResourceNotFoundException("Урок курса не найден: " + studentLessonId));
        requireOwnedCourse(tutorId, lesson.getCourseId());
    }

    private StudentCourse requireOwnedCourse(long tutorId, long courseId) {
        var course = courses.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Курс ученика не найден: " + courseId));
        studentService.requireOwned(tutorId, course.getStudentId());
        return course;
    }

    private StudentLesson requireCourseLesson(long courseId, long lessonId) {
        return courseLessons.findByIdAndCourseId(lessonId, courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Урок курса не найден: " + lessonId));
    }

    private StudentCourseView buildCourseView(long tutorId, StudentCourse course) {
        var lessons = courseLessons.findByCourseIdOrderByPosition(course.getId());
        var templateIds = lessons.stream()
                .map(StudentLesson::getTemplateLessonId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var templateLessonsById = templateIds.isEmpty()
                ? Map.<Long, TemplateLesson>of()
                : templateLessons.findAllById(templateIds).stream()
                        .collect(Collectors.toMap(TemplateLesson::getId, Function.identity()));
        var classIds = lessons.stream()
                .map(StudentLesson::getLessonId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var classBriefs = lessonQueryService.findMapByIds(tutorId, classIds);
        var template = course.getTemplateId() == null ? null : templates.findById(course.getTemplateId()).orElse(null);
        var courseMaterialsView = courseMaterials.courseMaterials(tutorId, course);
        var lessonMaterialsView = courseMaterials.lessonsMaterials(tutorId, lessons);
        return toCourseView(course, template, lessons, templateLessonsById, classBriefs,
                courseMaterialsView, lessonMaterialsView);
    }

    /** Map.of() запрещает null-ключи в get(), а урок может быть без ссылки и без занятия. */
    private static <K, V> V lookup(Map<K, V> source, K key) {
        return key == null ? null : source.get(key);
    }

    private StudentCourseView toCourseView(StudentCourse course,
                                           CourseTemplate template,
                                           List<StudentLesson> lessons,
                                           Map<Long, TemplateLesson> templateLessonsById,
                                           Map<Long, LessonBrief> classBriefsById,
                                           List<MaterialBriefView> courseMaterialsView,
                                           Map<Long, CourseMaterialService.LessonMaterials> lessonMaterialsView) {
        var title = course.getOverrideTitle() != null
                ? course.getOverrideTitle()
                : (template != null ? template.getTitle() : "");
        var description = course.getOverrideDescription() != null
                ? course.getOverrideDescription()
                : (template != null ? template.getDescription() : null);

        var linkedTemplateLessonIds = lessons.stream()
                .map(StudentLesson::getTemplateLessonId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        var lessonViews = lessons.stream()
                .map(lesson -> toLessonView(
                        lesson,
                        lookup(templateLessonsById, lesson.getTemplateLessonId()),
                        lookup(classBriefsById, lesson.getLessonId()),
                        lessonMaterialsView.getOrDefault(lesson.getId(), CourseMaterialService.LessonMaterials.empty())))
                .toList();

        return new StudentCourseView(
                course.getId(),
                course.getStudentId(),
                course.getTemplateId(),
                title,
                description,
                course.getOverrideTitle() != null,
                course.getOverrideDescription() != null,
                course.isMaterialsOverridden(),
                courseMaterialsView,
                lessonViews,
                findNewTemplateLessons(course, linkedTemplateLessonIds));
    }

    private List<StudentCourseView.TemplateLessonView> findNewTemplateLessons(StudentCourse course,
                                                                             java.util.Set<Long> linkedIds) {
        if (course.getTemplateId() == null) {
            return List.of();
        }
        var hidden = hiddenLessons.findByIdCourseId(course.getId()).stream()
                .map(HiddenTemplateLesson::getTemplateLessonId)
                .collect(Collectors.toSet());
        return templateLessons.findByTemplateIdAndArchivedFalseOrderByPosition(course.getTemplateId()).stream()
                .filter(templateLesson -> !linkedIds.contains(templateLesson.getId()))
                .filter(templateLesson -> !hidden.contains(templateLesson.getId()))
                .sorted(Comparator.comparingInt(TemplateLesson::getPosition))
                .map(tl -> new StudentCourseView.TemplateLessonView(
                        tl.getId(), tl.getPosition(), tl.getTitle(), tl.getDescription()))
                .toList();
    }

    private static StudentLessonView toLessonView(StudentLesson lesson,
                                                  TemplateLesson template,
                                                  LessonBrief assignedClass,
                                                  CourseMaterialService.LessonMaterials materials) {
        var content = LessonContentResolver.resolve(lesson, template);
        return new StudentLessonView(
                lesson.getId(),
                lesson.getCourseId(),
                lesson.getTemplateLessonId(),
                lesson.getPosition(),
                content.title(),
                content.description(),
                LessonContentResolver.isTitleOverridden(lesson),
                LessonContentResolver.isDescriptionOverridden(lesson),
                lesson.isDone(),
                template != null && template.isArchived(),
                materials.visible(),
                materials.hidden(),
                lesson.getLessonId(),
                lesson.getLessonPosition(),
                assignedClass);
    }
}
