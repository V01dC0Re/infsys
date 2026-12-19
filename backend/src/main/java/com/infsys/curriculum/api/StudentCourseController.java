package com.infsys.curriculum.api;

import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.MaterialBriefView;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.curriculum.application.StudentCourseView;
import com.infsys.identity.application.TutorContext;
import com.infsys.schedule.application.LessonSummaryQueryService.LessonBrief;
import com.infsys.schedule.domain.LessonStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class StudentCourseController {
    private final StudentCourseService service;
    private final TutorContext tutorContext;

    public StudentCourseController(StudentCourseService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    // ---------- Курсы ученика ----------

    @GetMapping("/students/{studentId}/courses")
    public StudentCurriculumResponse getStudentCurriculum(@PathVariable long studentId) {
        var curriculum = service.getStudentCurriculum(tutorContext.tutorId(), studentId);
        var coursesDto = curriculum.courses().stream().map(StudentCourseController::toCourseDto).toList();
        var topicsByClass = new java.util.LinkedHashMap<Long, List<AssignedLessonDto>>();
        for (var course : coursesDto) {
            for (var lesson : course.lessons()) {
                if (lesson.lessonId() != null) {
                    topicsByClass.computeIfAbsent(lesson.lessonId(), ignored -> new java.util.ArrayList<>())
                            .add(new AssignedLessonDto(
                                    lesson.id(),
                                    course.id(),
                                    course.title(),
                                    lesson.title(),
                                    lesson.position(),
                                    lesson.lessonPosition(),
                                    lesson.completed()));
                }
            }
        }
        topicsByClass.values().forEach(list ->
                list.sort(java.util.Comparator.comparingInt(AssignedLessonDto::lessonPosition)
                        .thenComparingLong(AssignedLessonDto::id)));
        return new StudentCurriculumResponse(
                curriculum.studentId(),
                coursesDto,
                curriculum.upcomingLessons().stream()
                        .map(brief -> toLessonBriefDto(brief, topicsByClass.getOrDefault(brief.id(), List.of())))
                        .toList());
    }

    @PostMapping("/students/{studentId}/courses")
    public ResponseEntity<CourseDto> createCourse(@PathVariable long studentId,
                                                  @Valid @RequestBody CreateCourseRequest request) {
        var created = service.createCourse(tutorContext.tutorId(), studentId, request.templateId(), request.title());
        return ResponseEntity.status(HttpStatus.CREATED).body(toCourseDto(created));
    }

    @PatchMapping("/courses/{courseId}")
    public CourseDto updateCourse(@PathVariable long courseId,
                                  @Valid @RequestBody SaveCourseContentRequest request) {
        return toCourseDto(service.updateCourseContent(
                tutorContext.tutorId(), courseId, request.title(), request.description()));
    }

    /** Сброс переопределения контента курса: поля снова наследуются. */
    @PostMapping("/courses/{courseId}/reset")
    public CourseDto resetCourse(@PathVariable long courseId) {
        return toCourseDto(service.resetCourseContent(tutorContext.tutorId(), courseId));
    }

    @DeleteMapping("/courses/{courseId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCourse(@PathVariable long courseId) {
        service.deleteCourse(tutorContext.tutorId(), courseId);
    }

    // ---------- Уроки курса ----------

    @PostMapping("/courses/{courseId}/lessons")
    public ResponseEntity<CourseDto> addOwnLesson(@PathVariable long courseId,
                                                  @Valid @RequestBody CreateOwnLessonRequest request) {
        var updated = service.addOwnLesson(
                tutorContext.tutorId(),
                courseId,
                request.title(),
                request.description());
        return ResponseEntity.status(HttpStatus.CREATED).body(toCourseDto(updated));
    }

    @PutMapping("/courses/{courseId}/lessons/{lessonId}")
    public CourseDto updateLessonContent(@PathVariable long courseId,
                                         @PathVariable long lessonId,
                                         @Valid @RequestBody UpdateLessonContentRequest request) {
        return toCourseDto(service.updateLessonContent(
                tutorContext.tutorId(),
                courseId,
                lessonId,
                request.title(),
                request.description()));
    }

    /** Сброс переопределения урока: поля снова наследуются из шаблона. */
    @PostMapping("/courses/{courseId}/lessons/{lessonId}/reset")
    public CourseDto resetLessonContent(@PathVariable long courseId, @PathVariable long lessonId) {
        return toCourseDto(service.resetLessonContent(tutorContext.tutorId(), courseId, lessonId));
    }

    /** Удаление урока: свой исчезает, связанный скрывается (§4.6). */
    @DeleteMapping("/courses/{courseId}/lessons/{lessonId}")
    public CourseDto deleteLesson(@PathVariable long courseId,
                                  @PathVariable long lessonId,
                                  @RequestParam(name = "confirmCompleted", defaultValue = "false")
                                  boolean confirmCompleted) {
        return toCourseDto(service.deleteLesson(
                tutorContext.tutorId(), courseId, lessonId, confirmCompleted));
    }

    @PutMapping("/courses/{courseId}/lessons/order")
    public CourseDto reorderLessons(@PathVariable long courseId,
                                    @Valid @RequestBody ReorderLessonsRequest request) {
        return toCourseDto(service.reorderLessons(tutorContext.tutorId(), courseId, request.lessonIds()));
    }

    /** Материалы курса ученика: первая правка включает переопределение набора шаблона. */
    @PostMapping("/courses/{courseId}/materials/{materialId}")
    public CourseDto attachMaterial(@PathVariable long courseId, @PathVariable long materialId) {
        return toCourseDto(service.attachMaterial(tutorContext.tutorId(), courseId, materialId));
    }

    @DeleteMapping("/courses/{courseId}/materials/{materialId}")
    public CourseDto detachMaterial(@PathVariable long courseId, @PathVariable long materialId) {
        return toCourseDto(service.detachMaterial(tutorContext.tutorId(), courseId, materialId));
    }

    /** Материалы урока курса: свой файл добавляется, унаследованный — скрывается. */
    @PostMapping("/courses/{courseId}/lessons/{lessonId}/materials/{materialId}")
    public CourseDto attachLessonMaterial(@PathVariable long courseId,
                                          @PathVariable long lessonId,
                                          @PathVariable long materialId) {
        return toCourseDto(service.attachLessonMaterial(
                tutorContext.tutorId(), courseId, lessonId, materialId));
    }

    @DeleteMapping("/courses/{courseId}/lessons/{lessonId}/materials/{materialId}")
    public CourseDto detachLessonMaterial(@PathVariable long courseId,
                                          @PathVariable long lessonId,
                                          @PathVariable long materialId) {
        return toCourseDto(service.detachLessonMaterial(
                tutorContext.tutorId(), courseId, lessonId, materialId));
    }

    @PostMapping("/courses/{courseId}/lessons/{lessonId}/complete")
    public CourseDto completeLesson(@PathVariable long courseId, @PathVariable long lessonId) {
        return toCourseDto(service.completeLesson(tutorContext.tutorId(), courseId, lessonId));
    }

    @PostMapping("/courses/{courseId}/lessons/{lessonId}/detach")
    public CourseDto detachLesson(@PathVariable long courseId, @PathVariable long lessonId) {
        return toCourseDto(service.detachLesson(tutorContext.tutorId(), courseId, lessonId));
    }

    /** Добавление уроков шаблона в курс: в конец или перед выбранным уроком (§4.9). */
    @PostMapping("/courses/{courseId}/lessons/from-template")
    public CourseDto addTemplateLessons(@PathVariable long courseId,
                                        @Valid @RequestBody AddTemplateLessonsRequest request) {
        return toCourseDto(service.addTemplateLessons(
                tutorContext.tutorId(), courseId, request.templateLessonIds(), request.beforeLessonId()));
    }

    @PostMapping("/courses/{courseId}/lessons/{lessonId}/assign")
    public CourseDto assignLessonToClass(@PathVariable long courseId,
                                         @PathVariable long lessonId,
                                         @RequestBody AssignClassRequest request) {
        return toCourseDto(service.assignLessonToClass(
                tutorContext.tutorId(), courseId, lessonId, request.lessonId()));
    }

    @PostMapping("/courses/{courseId}/lessons/{lessonId}/pair")
    public CourseDto pairAdjacent(@PathVariable long courseId,
                                  @PathVariable long lessonId,
                                  @Valid @RequestBody PairClassRequest request) {
        return toCourseDto(service.pairAdjacentLessons(
                tutorContext.tutorId(), courseId, lessonId, request.lessonId()));
    }

    @PutMapping("/lessons/{lessonId}/topics")
    public LessonTopicsResponse assignClassTopics(@PathVariable long lessonId,
                                                  @Valid @RequestBody AssignCourseLessonsRequest request) {
        var topics = service.assignClassTopics(tutorContext.tutorId(), lessonId, request.lessonIds());
        return new LessonTopicsResponse(topics.stream().map(StudentCourseController::toTopicDto).toList());
    }

    @PostMapping("/courses/{courseId}/sync-order")
    public CourseDto syncCourseOrder(@PathVariable long courseId) {
        return toCourseDto(service.rebalanceCourseOrder(tutorContext.tutorId(), courseId));
    }

    @PostMapping("/courses/{courseId}/distribute")
    public CourseDto distributeCourse(@PathVariable long courseId,
                                      @RequestParam(defaultValue = "false") boolean rebalance) {
        return toCourseDto(service.distributeCourseToUpcoming(tutorContext.tutorId(), courseId, rebalance));
    }

    // ---------- Преобразования ----------

    private static CourseDto toCourseDto(StudentCourseView view) {
        var lessons = view.lessons().stream()
                .map(l -> new CourseLessonDto(
                        l.id(),
                        l.courseId(),
                        l.templateLessonId(),
                        l.position(),
                        l.title(),
                        l.description(),
                        l.titleOverridden(),
                        l.descriptionOverridden(),
                        l.completed(),
                        l.removedFromTemplate(),
                        l.materials().stream().map(CourseTemplateController::toMaterialDto).toList(),
                        l.hiddenMaterials().stream().map(CourseTemplateController::toMaterialDto).toList(),
                        l.lessonId(),
                        l.lessonPosition(),
                        l.assignedLesson() != null ? toLessonBriefDto(l.assignedLesson()) : null))
                .toList();
        var newLessons = view.newTemplateLessons().stream()
                .map(l -> new NewTemplateLessonDto(
                        l.id(), l.position(), l.title(), l.description()))
                .toList();
        return new CourseDto(
                view.id(),
                view.studentId(),
                view.templateId(),
                view.title(),
                view.description(),
                view.titleOverridden(),
                view.descriptionOverridden(),
                view.materialsOverridden(),
                view.materials().stream().map(CourseTemplateController::toMaterialDto).toList(),
                lessons,
                newLessons);
    }

    private static LessonBriefDto toLessonBriefDto(LessonBrief brief) {
        return toLessonBriefDto(brief, List.of());
    }

    private static LessonBriefDto toLessonBriefDto(LessonBrief brief, List<AssignedLessonDto> topics) {
        return new LessonBriefDto(
                brief.id(), brief.startAt(), brief.endAt(), brief.status(), brief.version(), topics);
    }

    private static AssignedLessonDto toTopicDto(LessonTopicSummary topic) {
        return new AssignedLessonDto(
                topic.id(),
                topic.courseId(),
                topic.courseTitle(),
                topic.title(),
                topic.position(),
                topic.lessonPosition(),
                topic.completed());
    }

    // ---------- DTO ----------

    public record StudentCurriculumResponse(
            long studentId,
            List<CourseDto> courses,
            List<LessonBriefDto> upcomingLessons) {
    }

    public record CourseDto(
            long id,
            long studentId,
            Long templateId,
            String title,
            String description,
            boolean titleOverridden,
            boolean descriptionOverridden,
            boolean materialsOverridden,
            List<CourseTemplateController.CourseMaterialDto> materials,
            List<CourseLessonDto> lessons,
            List<NewTemplateLessonDto> newTemplateLessons) {
    }

    public record CourseLessonDto(
            long id,
            long courseId,
            Long templateLessonId,
            int position,
            String title,
            String description,
            boolean titleOverridden,
            boolean descriptionOverridden,
            boolean completed,
            boolean removedFromTemplate,
            List<CourseTemplateController.CourseMaterialDto> materials,
            List<CourseTemplateController.CourseMaterialDto> hiddenMaterials,
            Long lessonId,
            short lessonPosition,
            LessonBriefDto assignedLesson) {
    }

    public record NewTemplateLessonDto(long id, int position, String title, String description) {
    }

    public record LessonBriefDto(
            long id,
            Instant startAt,
            Instant endAt,
            LessonStatus status,
            int version,
            List<AssignedLessonDto> topics) {
    }

    public record LessonTopicsResponse(List<AssignedLessonDto> topics) {
    }

    public record AssignedLessonDto(
            long id,
            Long courseId,
            String courseTitle,
            String title,
            int position,
            short lessonPosition,
            boolean completed) {
    }

    // ---------- Запросы ----------

    public record CreateCourseRequest(
            Long templateId,
            @Size(max = 200, message = "Название курса не длиннее 200 символов")
            String title) {
    }

    /**
     * Правка контента курса. Все поля необязательны: {@code null} означает
     * «поле не трогаем, оно продолжает наследоваться», пустая строка —
     * «переопределено пустым» (§4.3).
     */
    public record SaveCourseContentRequest(
            @Size(max = 200, message = "Название курса не длиннее 200 символов")
            String title,
            @Size(max = 2000, message = "Описание курса не длиннее 2000 символов")
            String description) {
    }

    /** Свой урок: заголовок обязателен, остальное — по желанию. */
    public record CreateOwnLessonRequest(
            @NotBlank(message = "Укажите название урока")
            @Size(max = 200, message = "Название урока не длиннее 200 символов")
            String title,
            @Size(max = 2000, message = "Описание урока не длиннее 2000 символов")
            String description) {
    }

    /** Правка урока курса: пофайлово, {@code null} — поле не трогаем. */
    public record UpdateLessonContentRequest(
            @Size(max = 200, message = "Название урока не длиннее 200 символов")
            String title,
            @Size(max = 2000, message = "Описание урока не длиннее 2000 символов")
            String description) {
    }

    public record ReorderLessonsRequest(
            @NotNull(message = "Передайте список уроков")
            List<Long> lessonIds) {
    }

    public record AddTemplateLessonsRequest(
            @NotNull(message = "Передайте список уроков шаблона")
            List<Long> templateLessonIds,
            Long beforeLessonId) {
    }

    public record AssignClassRequest(Long lessonId) {
    }

    public record PairClassRequest(@NotNull(message = "Выберите занятие") Long lessonId) {
    }

    public record AssignCourseLessonsRequest(
            @NotNull(message = "Передайте список уроков") List<Long> lessonIds) {
    }
}
