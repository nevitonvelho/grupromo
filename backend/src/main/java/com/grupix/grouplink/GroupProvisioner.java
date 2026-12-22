package com.grupix.grouplink;

import com.grupix.group.GroupSender;
import com.grupix.group.GroupSenderRepository;
import com.grupix.group.SenderRole;
import com.grupix.group.WhatsAppGroup;
import com.grupix.group.WhatsAppGroup.LinkState;
import com.grupix.group.WhatsAppGroupRepository;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.integration.evolution.EvolutionModels.GroupInfo;
import com.grupix.media.MediaService;
import com.grupix.whatsapp.InstanceStatus;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Cria grupos da sequência no WhatsApp e os registra no Grupromo. As chamadas à Evolution ficam
 * fora de transação (podem levar segundos); o registro é feito depois, tolerando que o webhook
 * {@code groups.upsert} do mesmo grupo tenha chegado antes.
 */
@Component
public class GroupProvisioner {

    private static final Logger log = LoggerFactory.getLogger(GroupProvisioner.class);

    private final EvolutionApiClient evolution;
    private final WhatsAppGroupRepository groups;
    private final GroupSenderRepository senders;
    private final WhatsAppInstanceRepository instances;
    private final MediaService media;
    private final GroupLinkRepository links;
    private final TransactionTemplate tx;

    public GroupProvisioner(EvolutionApiClient evolution, WhatsAppGroupRepository groups, GroupSenderRepository senders,
                            WhatsAppInstanceRepository instances, MediaService media, GroupLinkRepository links,
                            PlatformTransactionManager transactionManager) {
        this.links = links;
        this.evolution = evolution;
        this.groups = groups;
        this.senders = senders;
        this.instances = instances;
        this.media = media;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** Dados do link necessários para criar um grupo (lidos antes, fora de transação longa). */
    public record Plan(UUID tenantId, UUID linkId, int seq, String subject, String description, boolean onlyAdmins,
                       boolean onlyAdminsEdit, boolean membersInvite,
                       UUID imageId, List<String> extraPhones, List<UUID> participantInstanceIds,
                       boolean promoteParticipants, WhatsAppInstance creator) {

        public static Plan of(GroupLink link, int seq, String subject, WhatsAppInstance creator) {
            return new Plan(link.getTenantId(), link.getId(), seq, subject, link.getDescription(), link.isOnlyAdmins(),
                    link.isOnlyAdminsEdit(), link.isMembersInvite(),
                    link.getImageId(), link.getExtraPhones(), link.getParticipantInstanceIds(),
                    link.isPromoteParticipants(), creator);
        }
    }

    /** Falha com mensagem para o cliente. */
    public static class ProvisionException extends RuntimeException {
        public ProvisionException(String message) {
            super(message);
        }
    }

    /**
     * Participantes iniciais escolhidos no link: números da empresa (se conectados) e telefones
     * extras. O WhatsApp exige ao menos um além do criador.
     */
    public List<String> participants(UUID tenantId, UUID creatorId, List<UUID> participantInstanceIds,
                                     List<String> extraPhones) {
        Set<String> phones = new LinkedHashSet<>();
        instances.findAllByTenantIdOrderByCreatedAtAsc(tenantId).stream()
                .filter(i -> participantInstanceIds.contains(i.getId()) && !i.getId().equals(creatorId)
                        && i.getStatus() == InstanceStatus.CONNECTED && i.getPhoneNumber() != null)
                .forEach(i -> phones.add(i.getPhoneNumber()));
        phones.addAll(extraPhones);
        WhatsAppInstance creator = instances.findById(creatorId).orElse(null);
        if (creator != null && creator.getPhoneNumber() != null) {
            phones.remove(creator.getPhoneNumber());
        }
        return new ArrayList<>(phones);
    }

    /** Cria o grupo no WhatsApp, aplica as configurações e registra no Grupromo. */
    public WhatsAppGroup create(Plan plan, LinkState state) {
        WhatsAppInstance creator = plan.creator();
        if (creator.getStatus() != InstanceStatus.CONNECTED) {
            throw new ProvisionException("O número “" + creator.getDisplayName() + "” está desconectado.");
        }
        List<String> participants = participants(plan.tenantId(), creator.getId(), plan.participantInstanceIds(),
                plan.extraPhones());
        if (participants.isEmpty()) {
            throw new ProvisionException("O WhatsApp exige ao menos um participante além do número que cria o grupo. "
                    + "Escolha um participante no link (e confira se o número escolhido está conectado).");
        }
        GroupInfo info;
        try {
            info = evolution.createGroup(creator.getEvolutionName(), plan.subject(), plan.description(), participants,
                    plan.promoteParticipants());
        } catch (EvolutionException ex) {
            throw new ProvisionException("Não foi possível criar o grupo “" + plan.subject() + "” no WhatsApp"
                    + (ex.getStatus() > 0 ? " (HTTP " + ex.getStatus() + ")." : ": o serviço não respondeu."));
        }
        String jid = info.jid();
        boolean announce = Boolean.TRUE.equals(info.announce());
        // Configurações adicionais: falhas aqui não desfazem o grupo, só são registradas.
        try {
            if (plan.onlyAdmins()) {
                evolution.setGroupAnnouncement(creator.getEvolutionName(), jid, true);
                announce = true;
            }
        } catch (EvolutionException ex) {
            log.warn("Grupo {} criado, mas sem a configuração 'só administradores'", jid);
        }
        try {
            if (plan.onlyAdminsEdit()) {
                evolution.setGroupLocked(creator.getEvolutionName(), jid, true);
            }
        } catch (EvolutionException ex) {
            log.warn("Grupo {} criado, mas qualquer participante pode editar os dados", jid);
        }
        try {
            evolution.setGroupMembersInvite(creator.getEvolutionName(), jid, plan.membersInvite());
        } catch (EvolutionException ex) {
            log.warn("Grupo {} criado, mas sem a configuração de quem pode convidar", jid);
        }
        if (plan.imageId() != null) {
            try {
                evolution.setGroupPicture(creator.getEvolutionName(), jid, media.load(plan.tenantId(), plan.imageId()).content());
            } catch (RuntimeException ex) {
                log.warn("Grupo {} criado, mas sem a foto", jid);
            }
        }
        String invite = null;
        try {
            invite = evolution.inviteCode(creator.getEvolutionName(), jid);
        } catch (EvolutionException ex) {
            log.warn("Grupo {} criado, mas sem código de convite (nova tentativa na próxima verificação)", jid);
        }
        Integer size = info.size() != null ? info.size() : participants.size() + 1;
        Map<String, WhatsAppInstance> tenantByPhone = instances.findAllByTenantIdOrderByCreatedAtAsc(plan.tenantId())
                .stream().filter(i -> i.getPhoneNumber() != null)
                .collect(Collectors.toMap(WhatsAppInstance::getPhoneNumber, Function.identity(), (a, b) -> a));
        boolean finalAnnounce = announce;
        String finalInvite = invite;
        try {
            return register(plan, state, jid, size, finalAnnounce, finalInvite, participants, tenantByPhone);
        } catch (DataIntegrityViolationException ex) {
            // O webhook do novo grupo foi gravado ao mesmo tempo: tenta de novo, agora atualizando.
            return register(plan, state, jid, size, finalAnnounce, finalInvite, participants, tenantByPhone);
        }
    }

    private WhatsAppGroup register(Plan plan, LinkState state, String jid, Integer size, boolean announce, String invite,
                                   List<String> participants, Map<String, WhatsAppInstance> tenantByPhone) {
        return tx.execute(s -> {
            Instant now = Instant.now();
            WhatsAppGroup group = groups.findByTenantIdAndJid(plan.tenantId(), jid)
                    .orElseGet(() -> groups.saveAndFlush(new WhatsAppGroup(plan.tenantId(), jid)));
            group.applyMetadata(plan.subject(), size, announce, now);
            group.setActive(true);
            group.joinLink(plan.linkId(), plan.seq(), state, invite);
            links.findByIdForUpdate(plan.linkId()).ifPresent(l -> l.startAfter(plan.seq()));
            List<GroupSender> existing = new ArrayList<>(
                    senders.findAllByTenantIdAndGroupIdIn(plan.tenantId(), List.of(group.getId())));
            int priority = existing.stream().mapToInt(GroupSender::getPriority).max().orElse(0);
            priority = ensureSender(existing, group, plan.creator(), SenderRole.SUPERADMIN, priority, now);
            for (String phone : participants) {
                WhatsAppInstance other = tenantByPhone.get(phone);
                if (other != null) {
                    priority = ensureSender(existing, group, other,
                            plan.promoteParticipants() ? SenderRole.ADMIN : SenderRole.MEMBER, priority, now);
                }
            }
            return group;
        });
    }

    private int ensureSender(List<GroupSender> existing, WhatsAppGroup group, WhatsAppInstance instance, SenderRole role,
                             int priority, Instant now) {
        GroupSender sender = existing.stream().filter(x -> x.getInstanceId().equals(instance.getId())).findFirst()
                .orElse(null);
        if (sender == null) {
            sender = senders.save(new GroupSender(group.getTenantId(), group.getId(), instance.getId(), ++priority));
            existing.add(sender);
        }
        sender.seen(role, now);
        return priority;
    }
}
