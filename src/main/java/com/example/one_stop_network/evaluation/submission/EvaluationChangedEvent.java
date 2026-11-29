package com.example.one_stop_network.evaluation.submission;
/** Published inside the SQL transaction; consumers must use AFTER_COMMIT. */
public record EvaluationChangedEvent(Long periodId, Long studentId, Kind kind) {
    public enum Kind { STUDENT_CHANGED, PERIOD_CLOSED, PERIOD_ARCHIVED }
}
