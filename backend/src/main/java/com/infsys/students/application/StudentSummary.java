package com.infsys.students.application;

public record StudentSummary(long id, String firstName, String lastName, String notes, String shareToken) {
    public StudentSummary(long id, String firstName, String lastName, String notes) {
        this(id, firstName, lastName, notes, null);
    }

    public String displayName() {
        if (lastName == null || lastName.isBlank()) {
            return firstName;
        }
        return firstName + " " + lastName.trim();
    }
}
