package com.infsys.students.application;

public record StudentSummary(long id, String firstName, String lastName, String notes) {
    public String displayName() {
        if (lastName == null || lastName.isBlank()) {
            return firstName;
        }
        return firstName + " " + lastName.trim();
    }
}
