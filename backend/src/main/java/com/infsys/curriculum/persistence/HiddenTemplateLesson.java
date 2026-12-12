package com.infsys.curriculum.persistence;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;

/**
 * Скрытый урок шаблона (HiddenTemplateLesson): отметка «ученик убрал этот
 * урок», чтобы он не предлагался к добавлению повторно (§4.9).
 */
@Entity
@Table(name = "hidden_template_lessons")
public class HiddenTemplateLesson {
    @EmbeddedId
    private Key id;

    protected HiddenTemplateLesson() {}

    public HiddenTemplateLesson(long courseId, long templateLessonId) {
        this.id = new Key(courseId, templateLessonId);
    }

    public Key getId() { return id; }
    public long getCourseId() { return id.getCourseId(); }
    public long getTemplateLessonId() { return id.getTemplateLessonId(); }

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "course_id")
        private long courseId;
        @Column(name = "template_lesson_id")
        private long templateLessonId;

        protected Key() {}

        public Key(long courseId, long templateLessonId) {
            this.courseId = courseId;
            this.templateLessonId = templateLessonId;
        }

        public long getCourseId() { return courseId; }
        public long getTemplateLessonId() { return templateLessonId; }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && courseId == key.courseId && templateLessonId == key.templateLessonId;
        }

        @Override
        public int hashCode() { return Objects.hash(courseId, templateLessonId); }
    }
}
