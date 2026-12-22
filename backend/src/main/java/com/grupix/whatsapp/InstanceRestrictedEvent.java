package com.grupix.whatsapp;

import java.util.UUID;

/** O WhatsApp restringiu/bloqueou um número (publicado na mesma transação da mudança de status). */
public record InstanceRestrictedEvent(UUID tenantId, UUID instanceId, String instanceName) {
}
