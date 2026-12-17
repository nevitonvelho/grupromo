package com.grupix.group.dto;

import com.grupix.group.GroupAvailability;
import com.grupix.group.SenderRole;
import com.grupix.group.SenderStatus;
import com.grupix.whatsapp.GroupSyncStatus;
import com.grupix.whatsapp.InstanceStatus;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class GroupDtos {

    private GroupDtos() {
    }

    /** Número que participa do grupo. */
    public record SenderResponse(UUID instanceId, String instanceName, String phoneNumber,
                                 InstanceStatus instanceStatus, SenderRole role, SenderStatus status,
                                 int priority, boolean canSend) {
    }

    public record GroupResponse(UUID id, String jid, String name, Integer participantsCount, boolean announce,
                                boolean active, boolean favorite, GroupAvailability availability,
                                Instant lastSyncedAt, List<SenderResponse> senders) {
    }

    public record GroupPage(List<GroupResponse> items, long total, int page, int size) {
    }

    /** Campos ausentes não são alterados. */
    public record UpdateGroupRequest(Boolean active, Boolean favorite) {
    }

    public record BulkUpdateRequest(
            @NotEmpty(message = "Selecione ao menos um grupo")
            @Size(max = 500, message = "Selecione no máximo 500 grupos por vez") List<UUID> ids,
            Boolean active, Boolean favorite) {
    }

    /** {@code skipped}: grupos que não puderam ser ativados porque nenhum número pode publicar neles. */
    public record BulkUpdateResponse(int updated, int skipped) {
    }

    public record InstanceSyncResponse(UUID instanceId, String instanceName, String phoneNumber,
                                       InstanceStatus instanceStatus, GroupSyncStatus syncStatus,
                                       Instant syncStartedAt, Instant syncedAt, String syncError) {
    }

    public record SyncOverviewResponse(List<InstanceSyncResponse> instances, long totalGroups, long activeGroups) {
    }
}
