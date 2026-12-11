package com.infsys.curriculum.application;

import java.util.List;

public record CourseTemplateView(
        long id,
        String title,
        String description,
        List<TemplateTopicView> topics) {

    public record TemplateTopicView(
            long id,
            int position,
            String title,
            String description,
            Integer durationMinutes) {
    }
}
