package com.grupix.group;

import com.grupix.integration.evolution.EvolutionModels.GroupRole;

/** Papel de um número dentro de um grupo. */
public enum SenderRole {
    MEMBER, ADMIN, SUPERADMIN;

    public boolean isAdmin() {
        return this != MEMBER;
    }

    static SenderRole of(GroupRole role) {
        return switch (role) {
            case MEMBER -> MEMBER;
            case ADMIN -> ADMIN;
            case SUPERADMIN -> SUPERADMIN;
        };
    }
}
