package com.infsys.curriculum.application;

public record LessonTopicSummary(
        long id,
        Long courseId,
        String courseTitle,
        String title,
        int position,
        short lessonPosition,
        boolean completed) {
    public LessonTopicSummary(long id, String title, int position, short lessonPosition, boolean completed) {
        this(id, null, null, title, position, lessonPosition, completed);
    }
}
