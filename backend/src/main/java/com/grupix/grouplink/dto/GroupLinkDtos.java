package com.grupix.grouplink.dto;

import com.grupix.group.GroupSetting;
import com.grupix.group.WhatsAppGroup.LinkState;
import com.grupix.grouplink.GroupLink;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class GroupLinkDtos {

    private GroupLinkDtos() {
    }

    public record GroupLinkRequest(
            @NotBlank(message = "Informe o nome dos grupos") @Size(max = 70, message = "Use no máximo 70 caracteres")
            String name,
            @Pattern(regexp = "^[a-z0-9][a-z0-9-]{2,59}$",
                    message = "Use de 3 a 60 letras minúsculas, números ou hífens (sem espaços nem acentos)")
            String slug,
            @NotNull(message = "Escolha o número que administra os grupos") UUID instanceId,
            @NotNull @Min(value = 10, message = "O limite mínimo é de 10 participantes")
            @Max(value = 1024, message = "O WhatsApp permite no máximo 1024 participantes por grupo") Integer maxParticipants,
            @NotNull @Min(1) Integer prepareAt,
            @NotNull @Min(2) Integer switchAt,
            @Size(max = 2000, message = "Use no máximo 2000 caracteres") String description,
            boolean onlyAdmins,
            /** Só administradores editam nome, foto e descrição (padrão: sim). */
            Boolean onlyAdminsEdit,
            /** Qualquer participante adiciona pessoas e compartilha o convite (padrão: não). */
            boolean membersInvite,
            UUID imageId,
            @Size(max = 10, message = "Informe no máximo 10 telefones") List<
                    @Pattern(regexp = "^\\d{10,15}$", message = "Telefone com DDI e DDD, só números (ex.: 5546999990000)")
                    String> extraPhones,
            @Size(max = 10) List<UUID> participantInstanceIds,
            boolean promoteParticipants,
            GroupLink.NumberPosition numberPosition,
            @Min(value = 1, message = "O número inicial deve ser pelo menos 1")
            @Max(value = 9999, message = "O número inicial deve ser no máximo 9999") Integer startSeq,
            /** Usar um grupo existente como o primeiro da sequência (o número precisa ser administrador). */
            UUID existingGroupId,
            /** Na edição: configurações a aplicar também aos grupos já criados. */
            Set<GroupSetting> applyToExisting) {
    }

    public record LinkUpdateRequest(@NotNull Boolean enabled) {
    }

    public record GroupRef(UUID id, String name, Integer seq, LinkState state, Integer participantsCount,
                           String inviteUrl,
                           /** Configurações ainda sendo aplicadas no WhatsApp (vazio = nada pendente). */
                           List<GroupSetting> pendingSettings, String settingsError) {
    }

    public record GroupLinkResponse(UUID id, String name, String slug, String publicUrl, UUID instanceId,
                                    String instanceName, int maxParticipants, int prepareAt, int switchAt,
                                    String description, boolean onlyAdmins, boolean onlyAdminsEdit, boolean membersInvite, UUID imageId, List<String> extraPhones,
                                    List<UUID> participantInstanceIds, boolean promoteParticipants,
                                    GroupLink.NumberPosition numberPosition, int startSeq, boolean enabled, long clicks, String lastError, Instant lastErrorAt,
                                    Instant checkedAt, GroupRef current, int groupsCount, int nextSeq,
                                    Instant createdAt) {
    }

    public record GroupLinkDetail(GroupLinkResponse link, List<GroupRef> groups) {
    }
}
