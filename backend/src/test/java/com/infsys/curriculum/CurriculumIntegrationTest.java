package com.infsys.curriculum;

import com.infsys.common.application.ConflictException;
import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.CourseMaterialService;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.curriculum.domain.StudentLessonState;
import com.infsys.curriculum.persistence.StudentCourseRepository;
import com.infsys.curriculum.persistence.StudentLessonRepository;
import com.infsys.curriculum.persistence.TemplateLessonRepository;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.ScheduleService;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.LessonCancellation;
import com.infsys.students.application.StudentService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Модель «курс ученика: своя структура, живой контент»
 * (docs/course-inheritance.md) против реального PostgreSQL.
 *
 * <p>Покрывает алгоритмы §4 и каждый инвариант §6.
 */
@DataJpaTest(properties = {
        "spring.datasource.url=${PERSISTENCE_TEST_DB_URL}",
        "spring.datasource.username=${PERSISTENCE_TEST_DB_USERNAME:infsys}",
        "spring.datasource.password=${PERSISTENCE_TEST_DB_PASSWORD:infsys}"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "PERSISTENCE_TEST_DB_URL", matches = "jdbc:postgresql:.+")
@Import({
        StudentService.class,
        CourseTemplateService.class,
        StudentCourseService.class,
        CourseMaterialService.class,
        ScheduleService.class,
        TutorLock.class,
        LessonApplicationService.class,
        LessonCancellation.class,
        LessonSummaryQueryService.class
})
class CurriculumIntegrationTest {

    @Autowired private EntityManager entityManager;
    @Autowired private UserAccountRepository accounts;
    @Autowired private StudentService studentService;
    @Autowired private CourseTemplateService templateService;
    @Autowired private StudentCourseService courseService;
    @Autowired private LessonApplicationService lessonService;
    @Autowired private TemplateLessonRepository templateLessons;
    @Autowired private StudentLessonRepository courseLessons;
    @Autowired private StudentCourseRepository courses;

    @Test
    void inheritsContentFromTemplateAndFreezesItOnCompletion() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Алиса", "Соколова", "ЕГЭ");
        var other = studentService.createStudent(tutorId, "Борис", "Ким", null);

        var template = templateService.createTemplate(tutorId, "Математика", "База");
        template = templateService.addLesson(tutorId, template.id(), "Логарифмы", "Свойства");
        template = templateService.addLesson(tutorId, template.id(), "Производная", "Смысл");
        var firstTemplateLessonId = template.lessons().get(0).id();

        // §4.2: назначение копирует только ссылки и порядок
        var aliceCourse = courseService.createCourse(tutorId, student.id(), template.id(), null);
        assertThat(aliceCourse.lessons()).hasSize(2);
        assertThat(aliceCourse.lessons()).extracting(l -> l.title()).containsExactly("Логарифмы", "Производная");
        assertThat(aliceCourse.lessons()).allSatisfy(l -> assertThat(l.templateLessonId()).isNotNull());

        var borisCourse = courseService.createCourse(tutorId, other.id(), template.id(), "Индивидуально");
        assertThat(borisCourse.title()).isEqualTo("Индивидуально");
        assertThat(borisCourse.titleOverridden()).isTrue();
        var borisLessonId = borisCourse.lessons().get(0).id();
        var aliceLessonId = aliceCourse.lessons().get(0).id();

        // §4.3 / invariant 1: правка ученика не меняет шаблон
        courseService.updateLessonContent(tutorId, aliceCourse.id(), aliceLessonId,
                "Логарифмы (своё)", "Мой конспект");
        flushAndClear();
        var templateAfterEdit = templateService.getTemplate(tutorId, template.id());
        assertThat(templateAfterEdit.lessons().get(0).title()).isEqualTo("Логарифмы");
        var reloaded = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0);
        assertThat(reloaded.lessons().get(0).title()).isEqualTo("Логарифмы (своё)");
        assertThat(reloaded.lessons().get(0).titleOverridden()).isTrue();

        // §4.8 / invariant 3: правка шаблона видна всем, кроме переопределённого поля
        templateService.updateLesson(tutorId, template.id(), template.lessons().get(1).id(),
                "Производная (v2)", "Смысл v2");
        flushAndClear();
        var afterTemplateEdit = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0);
        assertThat(afterTemplateEdit.lessons().get(0).title()).isEqualTo("Логарифмы (своё)");
        assertThat(afterTemplateEdit.lessons().get(1).title()).isEqualTo("Производная (v2)");

        // §4.4 / invariant 2: перемещение не меняет контент
        courseService.reorderLessons(tutorId, aliceCourse.id(),
                List.of(afterTemplateEdit.lessons().get(1).id(), aliceLessonId));
        flushAndClear();
        var reordered = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0);
        assertThat(reordered.lessons()).extracting(l -> l.title())
                .containsExactly("Производная (v2)", "Логарифмы (своё)");

        // §4.7: прохождение замораживает контент снимком
        var derivedId = reordered.lessons().get(0).id();
        courseService.completeLesson(tutorId, aliceCourse.id(), derivedId);
        templateService.updateLesson(tutorId, template.id(), template.lessons().get(1).id(),
                "Производная (v3)", "Смысл v3");
        flushAndClear();
        var frozen = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0);
        assertThat(frozen.lessons().get(0).completed()).isTrue();
        assertThat(frozen.lessons().get(0).title()).isEqualTo("Производная (v2)");

        // invariant 4: пройденный урок неизменен — правка и сброс недоступны
        assertThatThrownBy(() -> courseService.updateLessonContent(tutorId, aliceCourse.id(), derivedId,
                "Правка после прохождения", null))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> courseService.resetLessonContent(tutorId, aliceCourse.id(), derivedId))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> courseService.deleteLesson(tutorId, aliceCourse.id(), derivedId, false))
                .isInstanceOf(ConflictException.class);

        // Курс Бориса от шаблона продолжает зависеть: у него урок не пройден
        var borisAfter = courseService.getStudentCurriculum(tutorId, other.id()).courses().get(0);
        assertThat(borisAfter.lessons().get(1).title()).isEqualTo("Производная (v3)");

        // §4.3: сброс переопределения возвращает наследование
        courseService.resetLessonContent(tutorId, aliceCourse.id(), aliceLessonId);
        flushAndClear();
        var reset = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0);
        assertThat(reset.lessons().get(1).title()).isEqualTo("Логарифмы");
        assertThat(reset.lessons().get(1).titleOverridden()).isFalse();

        assertThat(firstTemplateLessonId).isNotNull();
        assertThat(borisLessonId).isNotNull();
    }

    @Test
    void ownLessonsAreIndependentAndHiddenLessonsStayHidden() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Вера", "Лис", null);
        var template = templateService.createTemplate(tutorId, "Алгебра", null);
        template = templateService.addLesson(tutorId, template.id(), "A", null);
        template = templateService.addLesson(tutorId, template.id(), "B", null);

        // §4.5 / invariant 7: свой урок — строка без ссылки, контент в оверлее
        var course = courseService.createCourse(tutorId, student.id(), null, "Мой курс");
        course = courseService.addOwnLesson(tutorId, course.id(), "Своё введение", "Конспект");
        assertThat(course.lessons()).singleElement().satisfies(l -> {
            assertThat(l.templateLessonId()).isNull();
            assertThat(l.title()).isEqualTo("Своё введение");
            assertThat(l.titleOverridden()).isTrue();
        });

        // §4.6: удаление связанного урока скрывает его из кандидатов (§4.9)
        var withTemplate = courseService.createCourse(tutorId, student.id(), template.id(), null);
        assertThat(withTemplate.lessons()).hasSize(2);
        var removed = withTemplate.lessons().get(0);
        courseService.deleteLesson(tutorId, withTemplate.id(), removed.id(), false);
        flushAndClear();
        var afterDelete = courses.findById(withTemplate.id()).orElseThrow();
        var view = courseService.getStudentCurriculum(tutorId, student.id()).courses().stream()
                .filter(c -> c.id() == afterDelete.getId())
                .findFirst().orElseThrow();
        assertThat(view.lessons()).hasSize(1);
        assertThat(view.newTemplateLessons()).isEmpty();
        assertThat(courseLessons.findByCourseIdAndTemplateLessonId(withTemplate.id(), removed.templateLessonId()))
                .isEmpty();

        // §4.9: новый урок шаблона предлагается и добавляется явно, скрытие снимается
        template = templateService.addLesson(tutorId, template.id(), "C", null);
        flushAndClear();
        var withNew = courseService.getStudentCurriculum(tutorId, student.id()).courses().stream()
                .filter(c -> c.id() == afterDelete.getId())
                .findFirst().orElseThrow();
        assertThat(withNew.newTemplateLessons()).extracting(t -> t.title()).containsExactly("C");

        var newLessonId = withNew.newTemplateLessons().get(0).id();
        courseService.addTemplateLessons(tutorId, afterDelete.getId(), List.of(newLessonId), null);
        flushAndClear();
        var added = courseService.getStudentCurriculum(tutorId, student.id()).courses().stream()
                .filter(c -> c.id() == afterDelete.getId())
                .findFirst().orElseThrow();
        assertThat(added.lessons()).extracting(l -> l.title()).containsExactly("B", "C");
        assertThat(added.newTemplateLessons()).isEmpty();

        // Архивный урок остаётся у учеников и помечается «удалён из шаблона» (§4.8)
        var templateLessonIds = templateService.getTemplate(tutorId, template.id()).lessons().stream()
                .map(l -> new TemplateLessonKey(l.id(), l.title()))
                .toList();
        var bId = templateLessonIds.stream().filter(k -> k.title().equals("B")).findFirst().orElseThrow().id();
        templateService.archiveLesson(tutorId, template.id(), bId);
        flushAndClear();
        var withArchived = courseService.getStudentCurriculum(tutorId, student.id()).courses().stream()
                .filter(c -> c.id() == afterDelete.getId())
                .findFirst().orElseThrow();
        var bView = withArchived.lessons().stream().filter(l -> "B".equals(l.title())).findFirst().orElseThrow();
        assertThat(bView.removedFromTemplate()).isTrue();
        assertThat(bView.title()).isEqualTo("B");

        // Отвязка: контент записывается в оверлей, урок становится своим
        courseService.detachLesson(tutorId, afterDelete.getId(), bView.id());
        flushAndClear();
        var detached = courseService.getStudentCurriculum(tutorId, student.id()).courses().stream()
                .filter(c -> c.id() == afterDelete.getId())
                .findFirst().orElseThrow();
        var detachedView = detached.lessons().stream().filter(l -> "B".equals(l.title())).findFirst().orElseThrow();
        assertThat(detachedView.templateLessonId()).isNull();
        assertThat(detachedView.titleOverridden()).isTrue();
        assertThat(detachedView.removedFromTemplate()).isFalse();

        // invariant 6: чтение не имеет побочных эффектов
        var before = courseLessons.findByCourseIdOrderByPosition(afterDelete.getId());
        courseService.getStudentCurriculum(tutorId, student.id());
        flushAndClear();
        var after = courseLessons.findByCourseIdOrderByPosition(afterDelete.getId());
        assertThat(after).extracting(StudentLessonStateOf::of).containsExactlyElementsOf(
                before.stream().map(StudentLessonStateOf::of).toList());
    }

    @Test
    void distinguishesEmptyOverrideFromInheritedField() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Ева", "Ким", null);
        var template = templateService.createTemplate(tutorId, "Физика", null);
        template = templateService.addLesson(tutorId, template.id(), "Кинематика", "Описание шаблона");
        var templateLessonId = template.lessons().get(0).id();

        var course = courseService.createCourse(tutorId, student.id(), template.id(), null);
        var lessonId = course.lessons().get(0).id();
        assertThat(course.lessons()).singleElement().satisfies(l -> {
            assertThat(l.title()).isEqualTo("Кинематика");
            assertThat(l.description()).isEqualTo("Описание шаблона");
            assertThat(l.titleOverridden()).isFalse();
            assertThat(l.descriptionOverridden()).isFalse();
        });

        // §4.3: правка одного заголовка не замораживает описание
        var titleOnly = courseService.updateLessonContent(
                tutorId, course.id(), lessonId, "Моя кинематика", null).lessons().get(0);
        assertThat(titleOnly.title()).isEqualTo("Моя кинематика");
        assertThat(titleOnly.titleOverridden()).isTrue();
        assertThat(titleOnly.description()).isEqualTo("Описание шаблона");
        assertThat(titleOnly.descriptionOverridden()).isFalse();

        // Правка шаблона доезжает до унаследованного поля
        templateService.updateLesson(tutorId, template.id(), templateLessonId,
                "Кинематика v2", "Описание v2");
        flushAndClear();
        var afterTemplateEdit = courseService.getStudentCurriculum(tutorId, student.id())
                .courses().get(0).lessons().get(0);
        assertThat(afterTemplateEdit.title()).isEqualTo("Моя кинематика");
        assertThat(afterTemplateEdit.description()).isEqualTo("Описание v2");

        // Сброс возвращает оба поля к шаблону
        courseService.resetLessonContent(tutorId, course.id(), lessonId);
        flushAndClear();
        var reset = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0).lessons().get(0);
        assertThat(reset.title()).isEqualTo("Кинематика v2");
        assertThat(reset.description()).isEqualTo("Описание v2");
        assertThat(reset.titleOverridden()).isFalse();
        assertThat(reset.descriptionOverridden()).isFalse();

        // §4.1: «переопределено пустым» отличимо от «не переопределено»
        courseService.updateLessonContent(tutorId, course.id(), lessonId, null, "");
        flushAndClear();
        var emptied = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0).lessons().get(0);
        assertThat(emptied.descriptionOverridden()).isTrue();
        assertThat(emptied.description()).isEmpty();
        assertThat(emptied.titleOverridden()).isFalse();

        // Пустое переопределение не заполняется правкой шаблона
        templateService.updateLesson(tutorId, template.id(), templateLessonId,
                "Кинематика v3", "Описание v3");
        flushAndClear();
        var stillEmpty = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0).lessons().get(0);
        assertThat(stillEmpty.description()).isEmpty();
        assertThat(stillEmpty.descriptionOverridden()).isTrue();
        assertThat(stillEmpty.title()).isEqualTo("Кинематика v3");

        // Снимок замораживает контент целиком
        courseService.completeLesson(tutorId, course.id(), lessonId);
        templateService.updateLesson(tutorId, template.id(), templateLessonId,
                "Кинематика v4", "Описание v4");
        flushAndClear();
        var frozen = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0).lessons().get(0);
        assertThat(frozen.completed()).isTrue();
        assertThat(frozen.title()).isEqualTo("Кинематика v3");
        assertThat(frozen.description()).isEmpty();
    }

    /**
     * Пройденный урок зафиксирован (§6.4): его нельзя переставить, снять
     * с занятия или отвязать от шаблона. Планируемые уроки при этом остаются
     * подвижными, а назначение на занятие работает для всех.
     */
    @Test
    void completedLessonCannotBeReorderedUnassignedOrDetached() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Лада", "Ким", null);
        var template = templateService.createTemplate(tutorId, "Анализ", null);
        for (var title : List.of("A", "B", "C")) {
            template = templateService.addLesson(tutorId, template.id(), title, null);
        }
        var course = courseService.createCourse(tutorId, student.id(), template.id(), null);
        var idA = course.lessons().get(0).id();
        var idB = course.lessons().get(1).id();
        var idC = course.lessons().get(2).id();

        // Пройден средний урок.
        courseService.completeLesson(tutorId, course.id(), idB);
        flushAndClear();

        // Перестановка, сдвигающая пройденный урок, запрещена.
        assertThatThrownBy(() -> courseService.reorderLessons(tutorId, course.id(), List.of(idA, idC, idB)))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("LESSON_LOCKED");

        // Перестановка, при которой пройденный урок остаётся на месте, разрешена.
        var swapped = courseService.reorderLessons(tutorId, course.id(), List.of(idC, idB, idA));
        assertThat(swapped.lessons()).extracting(l -> l.id()).containsExactly(idC, idB, idA);
        flushAndClear();

        // Снятие пройденного урока с занятия запрещено.
        var day = Instant.now().truncatedTo(ChronoUnit.MINUTES).minus(1, ChronoUnit.DAYS);
        var classLesson = lessonService.createLesson(tutorId, student.id(), day, day.plus(1, ChronoUnit.HOURS));
        courseService.assignLessonToClass(tutorId, course.id(), idB, classLesson.id());
        flushAndClear();
        assertThatThrownBy(() -> courseService.assignLessonToClass(tutorId, course.id(), idB, null))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("LESSON_LOCKED");

        // Планируемый урок по-прежнему снимается с занятия.
        courseService.assignLessonToClass(tutorId, course.id(), idA, classLesson.id());
        flushAndClear();
        var withoutPlanned = courseService.assignLessonToClass(tutorId, course.id(), idA, null);
        assertThat(withoutPlanned.lessons()).filteredOn(l -> l.id() == idA)
                .singleElement().satisfies(l -> assertThat(l.lessonId()).isNull());

        // Полная замена состава урока (пикер тем в календаре) не снимает пройденный урок.
        assertThatThrownBy(() -> courseService.assignClassTopics(tutorId, classLesson.id(), List.of()))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("LESSON_LOCKED");

        // Отвязка пройденного урока запрещена.
        assertThatThrownBy(() -> courseService.detachLesson(tutorId, course.id(), idB))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("LESSON_LOCKED");

        // Планируемый урок отвязывается как раньше.
        var detached = courseService.detachLesson(tutorId, course.id(), idC);
        assertThat(detached.lessons()).filteredOn(l -> l.id() == idC)
                .singleElement().satisfies(l -> assertThat(l.templateLessonId()).isNull());
    }

    @Test
    void ownCourseWithoutTemplateCanBeRenamedAndKeepsItsContent() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Жанна", "Ким", null);

        // Свой курс: шаблона нет, контент целиком в оверлее
        var course = courseService.createCourse(tutorId, student.id(), null, "Мой курс");
        assertThat(course.templateId()).isNull();
        assertThat(course.title()).isEqualTo("Мой курс");

        // Переименование своего курса не должно падать
        var renamed = courseService.updateCourseContent(tutorId, course.id(), "Мой курс v2", "Своё описание");
        assertThat(renamed.title()).isEqualTo("Мой курс v2");
        assertThat(renamed.description()).isEqualTo("Своё описание");

        flushAndClear();
        var reloaded = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0);
        assertThat(reloaded.title()).isEqualTo("Мой курс v2");
        assertThat(reloaded.description()).isEqualTo("Своё описание");

        // Сбрасывать нечего: наследовать неоткуда
        assertThatThrownBy(() -> courseService.resetCourseContent(tutorId, course.id()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("нет шаблона");
    }

    @Test
    void deletingTemplateMaterializesInheritedContentForCoursesAndLessons() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Зоя", "Ким", null);
        var template = templateService.createTemplate(tutorId, "Химия", "Описание шаблона");
        template = templateService.addLesson(tutorId, template.id(), "Атомы", "Строение");
        template = templateService.addLesson(tutorId, template.id(), "Молекулы", "Связи");
        var templateId = template.id();

        var course = courseService.createCourse(tutorId, student.id(), templateId, null);
        var firstLessonId = course.lessons().get(0).id();
        // Второй урок пройден — его контент уже заморожен снимком
        courseService.completeLesson(tutorId, course.id(), course.lessons().get(1).id());
        flushAndClear();

        // Удаление шаблона не должно падать на CHECK-ограничениях
        templateService.deleteTemplate(tutorId, templateId);
        flushAndClear();

        var afterDelete = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0);
        // Курс пережил удаление: название и описание материализованы в оверлей
        assertThat(afterDelete.templateId()).isNull();
        assertThat(afterDelete.title()).isEqualTo("Химия");
        assertThat(afterDelete.description()).isEqualTo("Описание шаблона");
        assertThat(afterDelete.titleOverridden()).isTrue();
        // Запланированный урок сохранил унаследованный контент
        var planned = afterDelete.lessons().stream()
                .filter(l -> l.id() == firstLessonId)
                .findFirst().orElseThrow();
        assertThat(planned.title()).isEqualTo("Атомы");
        assertThat(planned.description()).isEqualTo("Строение");
        assertThat(planned.templateLessonId()).isNull();
        // Пройденный урок по-прежнему отдаёт снимок
        var done = afterDelete.lessons().stream().filter(l -> l.completed()).findFirst().orElseThrow();
        assertThat(done.title()).isEqualTo("Молекулы");
    }

    @Test
    void assignsCourseLessonsToClassesAndReassignsThemOnCancellation() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Гриша", "Ким", null);
        var template = templateService.createTemplate(tutorId, "Геометрия", null);
        template = templateService.addLesson(tutorId, template.id(), "Треугольники", null);
        template = templateService.addLesson(tutorId, template.id(), "Окружности", null);
        template = templateService.addLesson(tutorId, template.id(), "Векторы", null);

        var course = courseService.createCourse(tutorId, student.id(), template.id(), null);
        var lesson0 = course.lessons().get(0).id();
        var lesson2 = course.lessons().get(2).id();

        var day1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);
        var day2 = day1.plus(1, ChronoUnit.DAYS);
        var first = lessonService.createLesson(tutorId, student.id(), day1, day1.plus(1, ChronoUnit.HOURS));
        var second = lessonService.createLesson(tutorId, student.id(), day2, day2.plus(1, ChronoUnit.HOURS));

        // Спаривание: два соседних урока курса на одно занятие
        courseService.pairAdjacentLessons(tutorId, course.id(), lesson0, first.id());
        flushAndClear();

        // Отмена занятия переносит незавершённые уроки на следующее
        var cancelled = lessonService.cancelLesson(tutorId, first.id(), first.version());
        assertThat(cancelled.status()).isEqualTo(LessonStatus.CANCELLED);
        assertThat(cancelled.topics()).isEmpty();

        var calendar = lessonService.getCalendar(
                tutorId, day1.minus(1, ChronoUnit.HOURS), day2.plus(2, ChronoUnit.HOURS), false);
        assertThat(calendar.lessons()).singleElement().satisfies(l -> {
            assertThat(l.id()).isEqualTo(second.id());
            assertThat(l.topics()).extracting(LessonTopicSummary::title)
                    .containsExactly("Треугольники", "Окружности");
        });

        // Полная замена состава уроков занятия
        var replaced = courseService.assignClassTopics(tutorId, second.id(), List.of(lesson2));
        assertThat(replaced).extracting(LessonTopicSummary::title).containsExactly("Векторы");
    }

    @Test
    void compactLessonPositionsAfterCancellingPartiallyCompletedLesson() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Даша", "Ким", null);
        var template = templateService.createTemplate(tutorId, "Стереометрия", null);
        for (var title : List.of("A", "B", "C")) {
            template = templateService.addLesson(tutorId, template.id(), title, null);
        }
        var course = courseService.createCourse(tutorId, student.id(), template.id(), null);
        var idA = course.lessons().get(0).id();
        var idC = course.lessons().get(2).id();

        var day1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);
        var day2 = day1.plus(1, ChronoUnit.DAYS);
        var first = lessonService.createLesson(tutorId, student.id(), day1, day1.plus(1, ChronoUnit.HOURS));
        var second = lessonService.createLesson(tutorId, student.id(), day2, day2.plus(1, ChronoUnit.HOURS));

        courseService.pairAdjacentLessons(tutorId, course.id(), idA, first.id());
        courseService.completeLesson(tutorId, course.id(), idA);
        flushAndClear();

        lessonService.cancelLesson(tutorId, first.id(), first.version());
        flushAndClear();

        var movedB = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0)
                .lessons().stream().filter(l -> "B".equals(l.title())).findFirst().orElseThrow();
        assertThat(movedB.lessonId()).isEqualTo(second.id());
        assertThat(movedB.lessonPosition()).isZero();

        courseService.assignLessonToClass(tutorId, course.id(), idC, second.id());
        flushAndClear();

        var secondTopics = lessonService.getCalendar(
                        tutorId, day2.minus(1, ChronoUnit.HOURS), day2.plus(2, ChronoUnit.HOURS), false)
                .lessons().get(0).topics();
        assertThat(secondTopics).extracting(LessonTopicSummary::title).containsExactly("B", "C");
    }

    @Test
    void combinesTopicsFromDifferentCoursesAndShiftsAllOnCancellation() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Илья", "Орлов", null);
        var algebra = courseService.createCourse(tutorId, student.id(), null, "Алгебра");
        var geometry = courseService.createCourse(tutorId, student.id(), null, "Геометрия");
        var physics = courseService.createCourse(tutorId, student.id(), null, "Физика");

        var algId = courseService.addOwnLesson(tutorId, algebra.id(), "Логарифмы", null).lessons().get(0).id();
        var geomId = courseService.addOwnLesson(tutorId, geometry.id(), "Стереометрия", null).lessons().get(0).id();
        var physId = courseService.addOwnLesson(tutorId, physics.id(), "Оптика", null).lessons().get(0).id();

        var day1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);
        var day2 = day1.plus(1, ChronoUnit.DAYS);
        var first = lessonService.createLesson(tutorId, student.id(), day1, day1.plus(1, ChronoUnit.HOURS));
        var second = lessonService.createLesson(tutorId, student.id(), day2, day2.plus(1, ChronoUnit.HOURS));

        var assigned = courseService.assignClassTopics(tutorId, first.id(), List.of(algId, geomId, physId));
        assertThat(assigned).extracting(LessonTopicSummary::title)
                .containsExactly("Логарифмы", "Стереометрия", "Оптика");
        assertThat(assigned).extracting(LessonTopicSummary::courseTitle)
                .containsExactly("Алгебра", "Геометрия", "Физика");
        flushAndClear();

        lessonService.cancelLesson(tutorId, first.id(), first.version());
        flushAndClear();

        var shifted = lessonService.getCalendar(
                        tutorId, day2.minus(1, ChronoUnit.HOURS), day2.plus(2, ChronoUnit.HOURS), false)
                .lessons().get(0).topics();
        assertThat(shifted).extracting(LessonTopicSummary::title)
                .containsExactly("Логарифмы", "Стереометрия", "Оптика");
    }

    @Test
    void autoReordersPlannedTopicsByAssignedClassTimeWhileKeepingDoneFixed() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Марк", "Ким", null);
        var course = courseService.createCourse(tutorId, student.id(), null, "Алгебра");
        course = courseService.addOwnLesson(tutorId, course.id(), "Тема 1 (DONE)", null);
        course = courseService.addOwnLesson(tutorId, course.id(), "Тема 2 (позже)", null);
        course = courseService.addOwnLesson(tutorId, course.id(), "Тема 3 (раньше)", null);

        var id1 = course.lessons().get(0).id();
        var id2 = course.lessons().get(1).id();
        var id3 = course.lessons().get(2).id();

        var pastDay = Instant.now().truncatedTo(ChronoUnit.MINUTES).minus(2, ChronoUnit.DAYS);
        var earlierDay = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(2, ChronoUnit.DAYS);
        var laterDay = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(4, ChronoUnit.DAYS);

        var pastClass = lessonService.createLesson(tutorId, student.id(), pastDay, pastDay.plus(1, ChronoUnit.HOURS));
        var earlierClass = lessonService.createLesson(tutorId, student.id(), earlierDay, earlierDay.plus(1, ChronoUnit.HOURS));
        var laterClass = lessonService.createLesson(tutorId, student.id(), laterDay, laterDay.plus(1, ChronoUnit.HOURS));

        courseService.assignLessonToClass(tutorId, course.id(), id1, pastClass.id());
        courseService.completeLesson(tutorId, course.id(), id1);
        flushAndClear();

        // Сначала ставим тему 2 на более поздний день, затем тему 3 — на более ранний
        courseService.assignLessonToClass(tutorId, course.id(), id2, laterClass.id());
        courseService.assignLessonToClass(tutorId, course.id(), id3, earlierClass.id());
        flushAndClear();

        var reloaded = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0);
        assertThat(reloaded.lessons())
                .extracting(l -> l.title())
                .containsExactly("Тема 1 (DONE)", "Тема 3 (раньше)", "Тема 2 (позже)");
        assertThat(reloaded.lessons().get(0).completed()).isTrue();

        // Нельзя перенести уже пройденную тему на будущее непроведённое занятие
        long courseId = course.id();
        assertThatThrownBy(() -> courseService.assignLessonToClass(tutorId, courseId, id1, laterClass.id()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("пройденный");
    }

    @Test
    void createLessonWithCourseIdFillsCreatedAndUpcomingEmptyClassesChronologically() {
        var tutorId = newTutor();
        var student = studentService.createStudent(tutorId, "Аня", "Орлова", null);
        var course = courseService.createCourse(tutorId, student.id(), null, "Физика");
        course = courseService.addOwnLesson(tutorId, course.id(), "Механика", null);
        course = courseService.addOwnLesson(tutorId, course.id(), "Термодинамика", null);
        course = courseService.addOwnLesson(tutorId, course.id(), "Оптика", null);

        var t1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(2, ChronoUnit.DAYS);
        var t2 = t1.plus(3, ChronoUnit.DAYS);

        // Уже существующее пустое занятие позже нового
        var existingEmpty = lessonService.createLesson(tutorId, student.id(), t2, t2.plus(1, ChronoUnit.HOURS));
        var created = lessonService.createLesson(
                tutorId, student.id(), t1, t1.plus(1, ChronoUnit.HOURS), course.id(), true);
        flushAndClear();

        assertThat(created.topics()).extracting(LessonTopicSummary::title).containsExactly("Механика");

        var cal = lessonService.getCalendar(tutorId, t1.minus(1, ChronoUnit.HOURS), t2.plus(2, ChronoUnit.HOURS), false);
        assertThat(cal.lessons()).hasSize(2);
        assertThat(cal.lessons().get(0).id()).isEqualTo(created.id());
        assertThat(cal.lessons().get(0).topics()).extracting(LessonTopicSummary::title).containsExactly("Механика");
        assertThat(cal.lessons().get(1).id()).isEqualTo(existingEmpty.id());
        assertThat(cal.lessons().get(1).topics()).extracting(LessonTopicSummary::title).containsExactly("Термодинамика");

        var reloaded = courseService.getStudentCurriculum(tutorId, student.id()).courses().get(0);
        assertThat(reloaded.lessons().get(2).lessonId()).isNull();
    }

    private long newTutor() {
        return accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private record TemplateLessonKey(long id, String title) {
    }

    private record StudentLessonStateOf(long id, StudentLessonState state, String title) {
        static StudentLessonStateOf of(com.infsys.curriculum.persistence.StudentLesson lesson) {
            return new StudentLessonStateOf(lesson.getId(), lesson.getState(),
                    lesson.getOverrideTitle() != null ? lesson.getOverrideTitle() : "");
        }
    }
}
