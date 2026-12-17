package com.grupix.group;

/** Se o número ainda participa do grupo. */
public enum SenderStatus {
    /** O número participa do grupo. */
    ACTIVE,
    /** O número saiu ou foi removido do grupo (detectado na sincronização). */
    REMOVED
}
