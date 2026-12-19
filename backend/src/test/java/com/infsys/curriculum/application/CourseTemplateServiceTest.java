package com.infsys.curriculum.application;

import com.infsys.curriculum.persistence.CourseTemplate;
import com.infsys.curriculum.persistence.CourseTemplateRepository;
import com.infsys.curriculum.persistence.TemplateLesson;
import com.infsys.curriculum.persistence.TemplateLessonRepository;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseTemplateServiceTest {
    private static final long TUTOR_ID = 1L;
    private static final long TEMPLATE_ID = 5L;

    @Mock private CourseTemplateRepository templates;
    @Mock private TemplateLessonRepository lessons;
    @Mock private com.infsys.curriculum.persistence.StudentCourseRepository courses;
    @Mock private com.infsys.curriculum.persistence.StudentLessonRepository courseLessons;
    @Mock private UserAccountRepository accounts;
    @Mock private TutorLock tutorLock;
    @Mock private com.infsys.curriculum.application.CourseMaterialService courseMaterials;

    private CourseTemplateService service;

    @BeforeEach
    void setUp() {
        service = new CourseTemplateService(templates, lessons, courses, courseLessons, accounts, tutorLock, courseMaterials);
    }

    @Test
    void createsTemplateAndReordersLessonsWithoutPositionCollision() {
        when(accounts.existsById(TUTOR_ID)).thenReturn(true);
        when(templates.saveAndFlush(any(CourseTemplate.class))).thenAnswer(inv -> {
            CourseTemplate template = inv.getArgument(0);
            ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
            return template;
        });

        var created = service.createTemplate(TUTOR_ID, "Алгебра", "Базовый курс");
        assertThat(created.id()).isEqualTo(TEMPLATE_ID);
        assertThat(created.description()).isEqualTo("Базовый курс");
        assertThat(created.lessons()).isEmpty();

        var template = new CourseTemplate(TUTOR_ID, "Алгебра", "Базовый курс");
        ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
        var lesson1 = lesson(10L, 0, "Урок 1");
        var lesson2 = lesson(11L, 1, "Урок 2");

        when(templates.findByIdAndTutorId(TEMPLATE_ID, TUTOR_ID)).thenReturn(Optional.of(template));
        when(lessons.findByTemplateIdOrderByPosition(TEMPLATE_ID)).thenReturn(List.of(lesson1, lesson2));
        when(lessons.saveAllAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        var reordered = service.reorderLessons(TUTOR_ID, TEMPLATE_ID, List.of(11L, 10L));

        // Позиции плотные и без коллизии UNIQUE(template_id, position): два прохода.
        assertThat(reordered.lessons()).extracting(l -> l.id()).containsExactly(11L, 10L);
        assertThat(lesson2.getPosition()).isZero();
        assertThat(lesson1.getPosition()).isEqualTo(1);
        verify(lessons, times(2)).saveAllAndFlush(any());
    }

    @Test
    void editingLessonReplacesTitleAndDescription() {
        var template = new CourseTemplate(TUTOR_ID, "Алгебра");
        ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
        var lesson = lesson(10L, 0, "Урок 1");

        when(templates.findByIdAndTutorId(TEMPLATE_ID, TUTOR_ID)).thenReturn(Optional.of(template));
        when(lessons.findByIdAndTemplateId(10L, TEMPLATE_ID)).thenReturn(Optional.of(lesson));
        when(lessons.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(lessons.findByTemplateIdOrderByPosition(TEMPLATE_ID)).thenReturn(List.of(lesson));

        service.updateLesson(TUTOR_ID, TEMPLATE_ID, 10L, "Урок 1 v2", "Новое описание");

        assertThat(lesson.getTitle()).isEqualTo("Урок 1 v2");
        assertThat(lesson.getDescription()).isEqualTo("Новое описание");
    }

    @Test
    void addsLessonAfterLastPosition() {
        var template = new CourseTemplate(TUTOR_ID, "Алгебра");
        ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
        var existing = lesson(10L, 3, "Урок 1");

        when(templates.findByIdAndTutorId(TEMPLATE_ID, TUTOR_ID)).thenReturn(Optional.of(template));
        when(lessons.findByTemplateIdOrderByPosition(TEMPLATE_ID)).thenReturn(List.of(existing));
        when(lessons.saveAndFlush(any(TemplateLesson.class))).thenAnswer(inv -> inv.getArgument(0));

        service.addLesson(TUTOR_ID, TEMPLATE_ID, " Урок 2 ", null);

        verify(lessons).saveAndFlush(org.mockito.ArgumentMatchers.argThat(
                saved -> saved.getPosition() == 4 && "Урок 2".equals(saved.getTitle())));
    }

    @Test
    void rejectsBlankLessonTitle() {
        var template = new CourseTemplate(TUTOR_ID, "Алгебра");
        ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
        when(templates.findByIdAndTutorId(TEMPLATE_ID, TUTOR_ID)).thenReturn(Optional.of(template));

        assertThatThrownBy(() -> service.addLesson(TUTOR_ID, TEMPLATE_ID, "  ", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Укажите название урока");
    }

    @Test
    void archivesLessonInsteadOfDeletingIt() {
        var template = new CourseTemplate(TUTOR_ID, "Алгебра");
        ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
        var lesson = lesson(10L, 0, "Урок 1");

        when(templates.findByIdAndTutorId(TEMPLATE_ID, TUTOR_ID)).thenReturn(Optional.of(template));
        when(lessons.findByIdAndTemplateId(10L, TEMPLATE_ID)).thenReturn(Optional.of(lesson));
        when(lessons.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(lessons.findByTemplateIdOrderByPosition(TEMPLATE_ID)).thenReturn(List.of(lesson));

        var archived = service.archiveLesson(TUTOR_ID, TEMPLATE_ID, 10L);
        assertThat(archived.lessons()).singleElement().satisfies(l -> assertThat(l.archived()).isTrue());
        assertThat(lesson.isArchived()).isTrue();

        var restored = service.restoreLesson(TUTOR_ID, TEMPLATE_ID, 10L);
        assertThat(restored.lessons()).singleElement().satisfies(l -> assertThat(l.archived()).isFalse());
    }

    private static TemplateLesson lesson(long id, int position, String title) {
        var lesson = new TemplateLesson(TEMPLATE_ID, position, title);
        ReflectionTestUtils.setField(lesson, "id", id);
        return lesson;
    }
}
