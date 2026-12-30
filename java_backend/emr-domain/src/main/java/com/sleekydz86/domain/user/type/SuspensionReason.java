package com.sleekydz86.domain.user.type;

public enum SuspensionReason {
    LEAVE,
    TRANSFER,
    WITHDRAWAL,
    OTHER;

    public boolean leavesInstitution() {
        return this == TRANSFER || this == WITHDRAWAL;
    }
}
