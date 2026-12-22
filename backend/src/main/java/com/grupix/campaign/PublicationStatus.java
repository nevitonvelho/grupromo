package com.grupix.campaign;

public enum PublicationStatus {
    PENDING, PROCESSING, SENT, FAILED, CANCELLED;

    public boolean isFinal() {
        return this == SENT || this == FAILED || this == CANCELLED;
    }
}
