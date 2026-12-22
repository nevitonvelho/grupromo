package com.grupix.grouplink;

import com.grupix.audit.AuditService;
import com.grupix.group.GroupSenderRepository;
import com.grupix.group.GroupSetting;
import com.grupix.group.SenderRole;
import com.grupix.group.SenderStatus;
import com.grupix.group.WhatsAppGroup;
import com.grupix.group.WhatsAppGroup.LinkState;
import com.grupix.group.WhatsAppGroupRepository;
import com.grupix.grouplink.GroupProvisioner.Plan;
import com.grupix.grouplink.GroupProvisioner.ProvisionException;
import com.grupix.grouplink.dto.GroupLinkDtos.GroupLinkDetail;
import com.grupix.grouplink.dto.GroupLinkDtos.GroupLinkRequest;
import com.grupix.grouplink.dto.GroupLinkDtos.GroupLinkResponse;
import com.grupix.grouplink.dto.GroupLinkDtos.GroupRef;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.media.MediaFileRepository;
import com.grupix.shared.error.BusinessException;
import com.grupix.whatsapp.InstanceStatus;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Links de convite com rotação de grupos: cadastro, edição e resolução do link público. */
@Service
public class GroupLinkService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";

    private final GroupLinkRepository links;
    private final WhatsAppGroupRepository groups;
    private final GroupSenderRepository senders;
    private final WhatsAppInstanceRepository instances;
    private final MediaFileRepository mediaFiles;
    private final GroupProvisioner provisioner;
    private final EvolutionApiClient evolution;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final String publicUrl;

    public GroupLinkService(GroupLinkRepository links, WhatsAppGroupRepository groups, GroupSenderRepository senders,
                            WhatsAppInstanceRepository instances, MediaFileRepository mediaFiles,
                            GroupProvisioner provisioner, EvolutionApiClient evolution, AuditService audit,
                            PlatformTransactionManager transactionManager,
                            @Value("${grupix.app.public-url}") String publicUrl) {
        this.links = links;
        this.groups = groups;
        this.senders = senders;
        this.instances = instances;
        this.mediaFiles = mediaFiles;
        this.provisioner = provisioner;
        this.evolution = evolution;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
        this.publicUrl = publicUrl.replaceAll("/+$", "");
    }

    public List<GroupLinkResponse> list(UUID tenantId) {
        return tx.execute(s -> {
            List<GroupLink> all = links.findAllByTenantIdOrderByCreatedAtDesc(tenantId);
            Map<UUID, String> names = instanceNames(tenantId);
            return all.stream().map(l -> toResponse(l, groups.findAllByLinkIdOrderByLinkSeqAsc(l.getId()), names)).toList();
        });
    }

    public GroupLinkDetail get(UUID tenantId, UUID id) {
        return tx.execute(s -> {
            GroupLink link = find(tenantId, id);
            List<WhatsAppGroup> sequence = groups.findAllByLinkIdOrderByLinkSeqAsc(id);
            return new GroupLinkDetail(toResponse(link, sequence, instanceNames(tenantId)),
                    sequence.stream().map(GroupLinkService::ref).toList());
        });
    }

    /**
     * Cria o link e o primeiro grupo da sequência: um grupo existente (o número precisa ser
     * administrador para gerar o convite) ou um novo "Nome #01".
     */
    public GroupLinkDetail create(UUID tenantId, UUID userId, GroupLinkRequest r) {
        WhatsAppInstance creator = validate(tenantId, null, r);
        String slug = r.slug() != null && !r.slug().isBlank() ? r.slug() : generateSlug(r.name());
        if (links.existsBySlug(slug)) {
            throw new BusinessException(HttpStatus.CONFLICT, "slug-in-use", "Este endereço já está em uso. Escolha outro.");
        }
        WhatsAppGroup existing = null;
        if (r.existingGroupId() != null) {
            existing = groups.findByIdAndTenantId(r.existingGroupId(), tenantId).orElseThrow(() -> notFound("Grupo não encontrado."));
            if (existing.getLinkId() != null) {
                throw unprocessable("group-in-link", "Este grupo já faz parte de outro link.");
            }
            UUID existingId = existing.getId();
            boolean admin = senders.findAllByTenantIdAndGroupIdIn(tenantId, List.of(existingId)).stream()
                    .anyMatch(x -> x.getInstanceId().equals(creator.getId()) && x.getStatus() == SenderStatus.ACTIVE
                            && x.getRole() != SenderRole.MEMBER);
            if (!admin) {
                throw unprocessable("not-group-admin", "O número “" + creator.getDisplayName() + "” precisa ser "
                        + "administrador do grupo “" + existing.getName() + "” para gerar o link de convite.");
            }
        } else if (provisioner.participants(tenantId, creator.getId(), participantIds(r), phones(r)).isEmpty()) {
            throw unprocessable("participants-required", "O WhatsApp exige ao menos um participante além do número que "
                    + "cria o grupo. Escolha um dos seus números (conectado) ou informe um telefone.");
        }

        GroupLink link = new GroupLink(tenantId, userId, slug, creator.getId());
        configure(link, r);
        link.number(position(r), r.startSeq() == null ? 1 : r.startSeq(), false);
        int firstSeq = link.getNextSeq();
        tx.executeWithoutResult(s -> links.saveAndFlush(link));
        try {
            if (existing != null) {
                String code = evolution.inviteCode(creator.getEvolutionName(), existing.getJid());
                UUID groupId = existing.getId();
                tx.executeWithoutResult(s -> {
                    WhatsAppGroup g = groups.findById(groupId).orElseThrow();
                    g.joinLink(link.getId(), firstSeq, LinkState.CURRENT, code);
                    g.setActive(true);
                    GroupLink saved = links.findByIdForUpdate(link.getId()).orElseThrow();
                    saved.startAfter(firstSeq);
                    saved.pointTo(groupId);
                });
            } else {
                WhatsAppGroup first = provisioner.create(Plan.of(link, firstSeq, link.groupName(firstSeq), creator),
                        LinkState.CURRENT);
                tx.executeWithoutResult(s -> links.findByIdForUpdate(link.getId()).ifPresent(l -> l.pointTo(first.getId())));
            }
        } catch (ProvisionException | EvolutionException ex) {
            // Sem o primeiro grupo o link não serve: desfaz o cadastro e informa o motivo.
            tx.executeWithoutResult(s -> links.findById(link.getId()).ifPresent(links::delete));
            String message = ex instanceof ProvisionException ? ex.getMessage()
                    : "Não foi possível obter o link de convite do grupo no WhatsApp.";
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "group-link-failed", message);
        }
        audit.record(tenantId, userId, "GROUP_LINK_CREATED", "group_link", link.getId(), Map.of("name", link.getName()));
        return get(tenantId, link.getId());
    }

    /**
     * Altera as configurações, que valem para os próximos grupos. As de {@code applyToExisting} são
     * aplicadas também aos grupos já criados, aos poucos, pelo {@link GroupSettingsApplier}.
     */
    public GroupLinkDetail update(UUID tenantId, UUID userId, UUID id, GroupLinkRequest r) {
        WhatsAppInstance creator = validate(tenantId, id, r);
        tx.executeWithoutResult(s -> {
            GroupLink link = links.findByIdForUpdate(id).filter(l -> l.getTenantId().equals(tenantId))
                    .orElseThrow(() -> notFound("Link não encontrado."));
            if (r.slug() != null && !r.slug().isBlank() && !r.slug().equals(link.getSlug())) {
                if (links.existsBySlug(r.slug())) {
                    throw new BusinessException(HttpStatus.CONFLICT, "slug-in-use", "Este endereço já está em uso. Escolha outro.");
                }
                link.setSlug(r.slug());
            }
            link.setInstanceId(creator.getId());
            configure(link, r);
            List<WhatsAppGroup> sequence = groups.findAllByLinkIdForUpdate(id);
            link.number(position(r), r.startSeq() == null ? link.getStartSeq() : r.startSeq(), !sequence.isEmpty());
            if (r.applyToExisting() != null) {
                Instant now = Instant.now();
                sequence.forEach(g -> g.requestSettings(r.applyToExisting().stream()
                        .filter(x -> needsApplying(x, link, g)).toList(), now));
            }
            link.clearError();
            link.checked(null); // confere de novo na próxima rodada
            audit.record(tenantId, userId, "GROUP_LINK_UPDATED", "group_link", id, Map.of("name", link.getName()));
        });
        return get(tenantId, id);
    }

    /** Evita alterações sem efeito no WhatsApp (que avisam os participantes) e as que a Evolution não aceita. */
    private static boolean needsApplying(GroupSetting setting, GroupLink link, WhatsAppGroup group) {
        return switch (setting) {
            case NAME -> !link.groupName(group.getLinkSeq()).equals(group.getName());
            case DESCRIPTION -> link.getDescription() != null;
            case PICTURE -> link.getImageId() != null;
            case ONLY_ADMINS -> link.isOnlyAdmins() != group.isAnnounce();
            case ONLY_ADMINS_EDIT, MEMBERS_INVITE -> true;
        };
    }

    public GroupLinkDetail setEnabled(UUID tenantId, UUID userId, UUID id, boolean enabled) {
        tx.executeWithoutResult(s -> {
            GroupLink link = find(tenantId, id);
            link.setEnabled(enabled);
            link.checked(null);
            audit.record(tenantId, userId, enabled ? "GROUP_LINK_ENABLED" : "GROUP_LINK_DISABLED", "group_link", id, null);
        });
        return get(tenantId, id);
    }

    /** Exclui o link; os grupos continuam no WhatsApp e no Grupromo como grupos avulsos. */
    public void delete(UUID tenantId, UUID userId, UUID id) {
        tx.executeWithoutResult(s -> {
            GroupLink link = find(tenantId, id);
            List<WhatsAppGroup> sequence = groups.findAllByLinkIdOrderByLinkSeqAsc(id);
            sequence.forEach(WhatsAppGroup::leaveLink);
            links.delete(link);
            audit.record(tenantId, userId, "GROUP_LINK_DELETED", "group_link", id, Map.of("name", link.getName()));
        });
    }

    /** Destino do link público: o convite do grupo atual. Conta o clique. */
    public Optional<String> resolve(String slug) {
        return tx.execute(s -> links.findBySlug(slug.toLowerCase(Locale.ROOT))
                .filter(GroupLink::isEnabled)
                .flatMap(l -> Optional.ofNullable(l.getCurrentGroupId())
                        .flatMap(groups::findById)
                        .map(WhatsAppGroup::getInviteCode)
                        .map(code -> {
                            links.countClick(l.getId());
                            return "https://chat.whatsapp.com/" + code;
                        })));
    }

    private WhatsAppInstance validate(UUID tenantId, UUID linkId, GroupLinkRequest r) {
        if (r.prepareAt() >= r.switchAt() || r.switchAt() > r.maxParticipants()) {
            throw unprocessable("invalid-limits", "Use: criar o próximo grupo < trocar o link ≤ limite de participantes.");
        }
        WhatsAppInstance creator = instances.findById(r.instanceId()).filter(i -> i.getTenantId().equals(tenantId))
                .orElseThrow(() -> notFound("Número não encontrado."));
        if (linkId == null && creator.getStatus() != InstanceStatus.CONNECTED) {
            throw unprocessable("instance-not-connected", "Conecte o número “" + creator.getDisplayName() + "” antes de criar o link.");
        }
        if (r.participantInstanceIds() != null && !r.participantInstanceIds().isEmpty()) {
            long own = instances.findAllById(r.participantInstanceIds()).stream()
                    .filter(i -> i.getTenantId().equals(tenantId)).count();
            if (own != r.participantInstanceIds().stream().distinct().count()) {
                throw notFound("Número não encontrado.");
            }
        }
        if (r.imageId() != null && mediaFiles.findByIdAndTenantId(r.imageId(), tenantId).isEmpty()) {
            throw notFound("Imagem não encontrada.");
        }
        String name = r.name().strip();
        boolean duplicate = links.findAllByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .anyMatch(l -> !l.getId().equals(linkId) && l.getName().equalsIgnoreCase(name));
        if (duplicate) {
            throw new BusinessException(HttpStatus.CONFLICT, "link-name-in-use", "Já existe um link com este nome.");
        }
        return creator;
    }

    private void configure(GroupLink link, GroupLinkRequest r) {
        link.configure(r.name().strip(), r.maxParticipants(), r.prepareAt(), r.switchAt(), r.description(),
                r.onlyAdmins(), r.onlyAdminsEdit() == null || r.onlyAdminsEdit(), r.membersInvite(),
                r.imageId(), phones(r), participantIds(r), r.promoteParticipants());
    }

    private static GroupLink.NumberPosition position(GroupLinkRequest r) {
        return r.numberPosition() == null ? GroupLink.NumberPosition.SUFFIX : r.numberPosition();
    }

    private static List<UUID> participantIds(GroupLinkRequest r) {
        return r.participantInstanceIds() == null ? List.of()
                : r.participantInstanceIds().stream().distinct().filter(id -> !id.equals(r.instanceId())).toList();
    }

    private static List<String> phones(GroupLinkRequest r) {
        return r.extraPhones() == null ? List.of() : r.extraPhones().stream().distinct().toList();
    }

    private String generateSlug(String name) {
        String base = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        if (base.length() > 40) {
            base = base.substring(0, 40).replaceAll("-+$", "");
        }
        if (base.length() < 3) {
            base = "grupo";
        }
        for (int i = 0; i < 10; i++) {
            StringBuilder suffix = new StringBuilder();
            for (int j = 0; j < 5; j++) {
                suffix.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
            String slug = base + "-" + suffix;
            if (!links.existsBySlug(slug)) {
                return slug;
            }
        }
        throw new IllegalStateException("Não foi possível gerar um endereço único");
    }

    private Map<UUID, String> instanceNames(UUID tenantId) {
        return instances.findAllByTenantIdOrderByCreatedAtAsc(tenantId).stream()
                .collect(Collectors.toMap(WhatsAppInstance::getId, WhatsAppInstance::getDisplayName));
    }

    private GroupLinkResponse toResponse(GroupLink l, List<WhatsAppGroup> sequence, Map<UUID, String> instanceNames) {
        Map<UUID, WhatsAppGroup> byId = sequence.stream().collect(Collectors.toMap(WhatsAppGroup::getId, Function.identity()));
        WhatsAppGroup current = l.getCurrentGroupId() == null ? null : byId.get(l.getCurrentGroupId());
        return new GroupLinkResponse(l.getId(), l.getName(), l.getSlug(), publicUrl + "/g/" + l.getSlug(),
                l.getInstanceId(), l.getInstanceId() == null ? null : instanceNames.get(l.getInstanceId()),
                l.getMaxParticipants(), l.getPrepareAt(), l.getSwitchAt(), l.getDescription(), l.isOnlyAdmins(), l.isOnlyAdminsEdit(), l.isMembersInvite(),
                l.getImageId(), l.getExtraPhones(), l.getParticipantInstanceIds(), l.isPromoteParticipants(),
                l.getNumberPosition(), l.getStartSeq(), l.isEnabled(), l.getClicks(), l.getLastError(), l.getLastErrorAt(),
                l.getCheckedAt(), current == null ? null : ref(current), sequence.size(), l.getNextSeq(), l.getCreatedAt());
    }

    private static GroupRef ref(WhatsAppGroup g) {
        return new GroupRef(g.getId(), g.getName(), g.getLinkSeq(), g.getLinkState(), g.getParticipantsCount(),
                g.getInviteCode() == null ? null : "https://chat.whatsapp.com/" + g.getInviteCode(),
                g.getPendingSettings(), g.getSettingsError());
    }

    private GroupLink find(UUID tenantId, UUID id) {
        return links.findByIdAndTenantId(id, tenantId).orElseThrow(() -> notFound("Link não encontrado."));
    }

    private static BusinessException notFound(String message) {
        return new BusinessException(HttpStatus.NOT_FOUND, "not-found", message);
    }

    private static BusinessException unprocessable(String code, String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }
}
