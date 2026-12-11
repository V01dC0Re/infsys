package com.infsys.curriculum.application;

import com.infsys.curriculum.persistence.PlanItem;
import com.infsys.curriculum.persistence.PlanItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class LessonTopicsQueryService {
    private final PlanItemRepository planItems;

    public LessonTopicsQueryService(PlanItemRepository planItems) {
        this.planItems = planItems;
    }

    @Transactional(readOnly = true)
    public Map<Long, List<LessonTopicSummary>> findTopicsByLessonIds(Collection<Long> lessonIds) {
        if (lessonIds.isEmpty()) {
            return Map.of();
        }
        var grouped = new LinkedHashMap<Long, List<LessonTopicSummary>>();
        for (var item : planItems.findByLessonIdInOrderByLessonIdAscLessonPositionAsc(lessonIds)) {
            if (item.getLessonId() == null) {
                continue;
            }
            grouped.computeIfAbsent(item.getLessonId(), ignored -> new ArrayList<>())
                    .add(toSummary(item));
        }
        return grouped;
    }

    @Transactional(readOnly = true)
    public List<LessonTopicSummary> findTopicsForLesson(long lessonId) {
        return planItems.findByLessonIdOrderByLessonPosition(lessonId).stream()
                .map(LessonTopicsQueryService::toSummary)
                .toList();
    }

    private static LessonTopicSummary toSummary(PlanItem item) {
        return new LessonTopicSummary(item.getId(), item.getTitle(), item.getPosition(),
                item.getLessonPosition(), item.isCompleted());
    }
}
