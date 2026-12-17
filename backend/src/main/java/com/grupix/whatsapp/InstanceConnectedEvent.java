package com.grupix.whatsapp;

import java.util.UUID;

/** Publicado quando um número passa a ficar conectado (usado para buscar os grupos dele). */
public record InstanceConnectedEvent(UUID instanceId) {
}
