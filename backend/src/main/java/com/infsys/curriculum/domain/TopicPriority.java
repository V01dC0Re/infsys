package com.infsys.curriculum.domain;

public enum TopicPriority {
    HIGH(1),
    STANDARD(0),
    OPTIONAL(-1);

    private final int code;

    TopicPriority(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static TopicPriority fromCode(int code) {
        if (code > 0) {
            return HIGH;
        }
        if (code < 0) {
            return OPTIONAL;
        }
        return STANDARD;
    }
}
