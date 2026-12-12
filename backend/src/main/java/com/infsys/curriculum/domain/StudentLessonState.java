package com.infsys.curriculum.domain;

/**
 * Состояние урока ученика: запланирован или пройден.
 *
 * <p>Пройденный урок неизменен: его контент берётся из снимка, правка
 * переопределений и сброс на нём недоступны.
 */
public enum StudentLessonState {
    PLANNED,
    DONE
}
