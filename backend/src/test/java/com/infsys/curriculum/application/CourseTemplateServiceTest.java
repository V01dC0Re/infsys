package com.infsys.curriculum.application;

import com.infsys.curriculum.persistence.CourseTemplate;
import com.infsys.curriculum.persistence.CourseTemplateRepository;
import com.infsys.curriculum.persistence.TemplateTopic;
import com.infsys.curriculum.persistence.TemplateTopicRepository;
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
    @Mock private TemplateTopicRepository topics;
    @Mock private UserAccountRepository accounts;
    @Mock private TutorLock tutorLock;

    private CourseTemplateService service;

    @BeforeEach
    void setUp() {
        service = new CourseTemplateService(templates, topics, accounts, tutorLock);
    }

    @Test
    void createsTemplateAndReordersTopicsWithoutPositionCollision() {
        when(accounts.existsById(TUTOR_ID)).thenReturn(true);
        when(templates.saveAndFlush(any(CourseTemplate.class))).thenAnswer(inv -> {
            CourseTemplate template = inv.getArgument(0);
            ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
            return template;
        });

        var created = service.createTemplate(TUTOR_ID, "Алгебра", "Базовый курс");
        assertThat(created.id()).isEqualTo(TEMPLATE_ID);
        assertThat(created.description()).isEqualTo("Базовый курс");

        var template = new CourseTemplate(TUTOR_ID, "Алгебра", "Базовый курс");
        ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
        var topic1 = topic(10L, 0, "Тема 1");
        var topic2 = topic(11L, 1, "Тема 2");

        when(templates.findByIdAndTutorId(TEMPLATE_ID, TUTOR_ID)).thenReturn(Optional.of(template));
        when(topics.findByTemplateIdOrderByPosition(TEMPLATE_ID)).thenReturn(List.of(topic1, topic2));

        var reordered = service.reorderTopics(TUTOR_ID, TEMPLATE_ID, List.of(11L, 10L));

        assertThat(reordered.topics()).extracting(CourseTemplateView.TemplateTopicView::id)
                .containsExactly(11L, 10L);
        assertThat(topic2.getPosition()).isZero();
        assertThat(topic1.getPosition()).isEqualTo(1);
        verify(topics, times(2)).saveAllAndFlush(any());
    }

    @Test
    void rejectsIncompleteTopicListOnReorder() {
        var template = new CourseTemplate(TUTOR_ID, "Алгебра");
        ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
        when(templates.findByIdAndTutorId(TEMPLATE_ID, TUTOR_ID)).thenReturn(Optional.of(template));
        when(topics.findByTemplateIdOrderByPosition(TEMPLATE_ID))
                .thenReturn(List.of(topic(10L, 0, "Тема 1"), topic(11L, 1, "Тема 2")));

        assertThatThrownBy(() -> service.reorderTopics(TUTOR_ID, TEMPLATE_ID, List.of(10L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static TemplateTopic topic(long id, int pos, String title) {
        var t = new TemplateTopic(TEMPLATE_ID, pos, title);
        ReflectionTestUtils.setField(t, "id", id);
        return t;
    }
}
