package com.grupix.security;

import com.grupix.user.Role;
import java.util.UUID;

/** Identidade extraída do access token. O tenant vem SEMPRE daqui, nunca do request. */
public record AuthenticatedUser(UUID userId, UUID tenantId, Role role) {
}
