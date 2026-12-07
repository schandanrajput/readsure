package com.readsure.model;

public enum DocStatus {
    /** Read with high confidence and passed every rule. */
    AUTO_ACCEPTED,
    /** Low confidence or a rule failed: waits in the human review queue. */
    NEEDS_REVIEW,
    /** A reviewer confirmed or corrected the values. */
    APPROVED,
    REJECTED
}
