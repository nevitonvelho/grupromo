package com.grupix.group;

import com.grupix.audit.AuditService;
import com.grupix.group.dto.GroupDtos.BulkUpdateResponse;
import com.grupix.group.dto.GroupDtos.GroupPage;
import com.grupix.group.dto.GroupDtos.GroupResponse;
import com.grupix.group.dto.GroupDtos.InstanceSyncResponse;
import com.grupix.group.dto.GroupDtos.SenderResponse;
import com.grupix.group.dto.GroupDtos.SyncOverviewResponse;
import com.grupix.shared.error.BusinessException;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consulta e organização dos grupos de uma empresa. Tudo filtrado pelo tenant do token. */
@Service
public class GroupService {

    static final int MAX_PAGE_SIZE = 100;

    private final WhatsAppGroupRepository groups;
    private final GroupSenderRepository senders;
    private final WhatsAppInstanceRepository instances;
    private final AuditService audit;

    public GroupService(WhatsAppGroupRepository groups, GroupSenderRepository senders,
                        WhatsAppInstanceRepository instances, AuditService audit) {
        this.groups = groups;
        this.senders = senders;
        this.instances = instances;
        this.audit = audit;
    }

    public record Filter(String search, UUID instanceId, Boolean favorite, Boolean active) {
    }

    @Transactional(readOnly = true)
    public GroupPage list(UUID tenantId, Filter filter, int page, int size) {
        Specification<WhatsAppGroup> spec = GroupSpecifications.ofTenant(tenantId);
        if (filter.search() != null && !filter.search().isBlank()) {
            spec = spec.and(GroupSpecifications.search(filter.search().strip()));
        }
        if (filter.instanceId() != null) {
            spec = spec.and(GroupSpecifications.withInstance(filter.instanceId()));
        }
        if (filter.favorite() != null) {
            spec = spec.and(GroupSpecifications.favorite(filter.favorite()));
        }
        if (filter.active() != null) {
            spec = spec.and(GroupSpecifications.active(filter.active()));
        }
        int pageSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        Sort sort = Sort.by(Sort.Order.desc("favorite"), Sort.Order.asc("name").ignoreCase(), Sort.Order.asc("id"));
        Page<WhatsAppGroup> result = groups.findAll(spec, PageRequest.of(Math.max(page, 0), pageSize, sort));
        return new GroupPage(toResponses(tenantId, result.getContent()), result.getTotalElements(),
                result.getNumber(), result.getSize());
    }

    @Transactional
    public GroupResponse update(UUID tenantId, UUID userId, UUID id, Boolean active, Boolean favorite) {
        WhatsAppGroup group = groups.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Grupo não encontrado."));
        List<GroupSender> groupSenders = senders.findAllByTenantIdAndGroupIdIn(tenantId, List.of(id));
        if (Boolean.TRUE.equals(active) && !group.isActive()) {
            GroupAvailability availability = availability(group, groupSenders);
            if (availability != GroupAvailability.AVAILABLE) {
                throw new BusinessException(HttpStatus.CONFLICT, "group-not-sendable", notSendableMessage(availability));
            }
        }
        apply(tenantId, userId, group, active, favorite);
        return toResponses(tenantId, List.of(group)).getFirst();
    }

    @Transactional
    public BulkUpdateResponse bulkUpdate(UUID tenantId, UUID userId, List<UUID> ids, Boolean active, Boolean favorite) {
        List<WhatsAppGroup> found = groups.findAllByTenantIdAndIdIn(tenantId, ids);
        Map<UUID, List<GroupSender>> byGroup = senders.findAllByTenantIdAndGroupIdIn(tenantId, ids).stream()
                .collect(Collectors.groupingBy(GroupSender::getGroupId));
        int updated = 0;
        int skipped = 0;
        for (WhatsAppGroup group : found) {
            if (Boolean.TRUE.equals(active) && !group.isActive()
                    && availability(group, byGroup.getOrDefault(group.getId(), List.of())) != GroupAvailability.AVAILABLE) {
                skipped++;
                continue;
            }
            apply(tenantId, userId, group, active, favorite);
            updated++;
        }
        return new BulkUpdateResponse(updated, skipped);
    }

    @Transactional(readOnly = true)
    public SyncOverviewResponse syncOverview(UUID tenantId) {
        List<InstanceSyncResponse> list = instances.findAllByTenantIdOrderByCreatedAtAsc(tenantId).stream()
                .map(i -> new InstanceSyncResponse(i.getId(), i.getDisplayName(), i.getPhoneNumber(), i.getStatus(),
                        i.getGroupsSyncStatus(), i.getGroupsSyncStartedAt(), i.getGroupsSyncedAt(),
                        i.getGroupsSyncError()))
                .toList();
        return new SyncOverviewResponse(list, groups.countByTenantId(tenantId), groups.countByTenantIdAndActiveTrue(tenantId));
    }

    private void apply(UUID tenantId, UUID userId, WhatsAppGroup group, Boolean active, Boolean favorite) {
        if (favorite != null) {
            group.setFavorite(favorite);
        }
        if (active != null && active != group.isActive()) {
            group.setActive(active);
            audit.record(tenantId, userId, active ? "GROUP_ACTIVATED" : "GROUP_DEACTIVATED", "whatsapp_group",
                    group.getId(), Map.of("name", group.getName()));
        }
    }

    static GroupAvailability availability(WhatsAppGroup group, List<GroupSender> groupSenders) {
        boolean anyActive = false;
        for (GroupSender s : groupSenders) {
            if (s.getStatus() == SenderStatus.ACTIVE) {
                anyActive = true;
                if (s.canSend(group)) {
                    return GroupAvailability.AVAILABLE;
                }
            }
        }
        return anyActive ? GroupAvailability.ADMINS_ONLY : GroupAvailability.UNAVAILABLE;
    }

    private static String notSendableMessage(GroupAvailability availability) {
        return availability == GroupAvailability.ADMINS_ONLY
                ? "Neste grupo só administradores podem enviar mensagens, e nenhum dos seus números é administrador."
                : "Nenhum dos seus números participa mais deste grupo.";
    }

    private List<GroupResponse> toResponses(UUID tenantId, List<WhatsAppGroup> page) {
        if (page.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<GroupSender>> byGroup = senders
                .findAllByTenantIdAndGroupIdIn(tenantId, page.stream().map(WhatsAppGroup::getId).toList())
                .stream().collect(Collectors.groupingBy(GroupSender::getGroupId));
        Map<UUID, WhatsAppInstance> instanceById = instances.findAllByTenantIdOrderByCreatedAtAsc(tenantId).stream()
                .collect(Collectors.toMap(WhatsAppInstance::getId, Function.identity()));
        return page.stream().map(g -> {
            List<GroupSender> list = byGroup.getOrDefault(g.getId(), List.of());
            List<SenderResponse> senderResponses = list.stream()
                    .sorted(Comparator.comparing((GroupSender s) -> s.getStatus() != SenderStatus.ACTIVE)
                            .thenComparingInt(GroupSender::getPriority))
                    .map(s -> {
                        WhatsAppInstance i = instanceById.get(s.getInstanceId());
                        return new SenderResponse(s.getInstanceId(), i == null ? null : i.getDisplayName(),
                                i == null ? null : i.getPhoneNumber(), i == null ? null : i.getStatus(),
                                s.getRole(), s.getStatus(), s.getPriority(), s.canSend(g));
                    }).toList();
            return new GroupResponse(g.getId(), g.getJid(), g.getName(), g.getParticipantsCount(), g.isAnnounce(),
                    g.isActive(), g.isFavorite(), availability(g, list), g.getLastSyncedAt(), senderResponses);
        }).toList();
    }
}
