package com.infsys.curriculum.domain;

/** Итоговый (разрешённый) контент урока: поля с уже применённым каскадом §4.1. */
public record LessonContent(String title, String description, Integer durationMinutes) {
}
