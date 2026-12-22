package com.grupix.grouplink;

import com.grupix.campaign.worker.WorkerRole;
import com.grupix.group.GroupSetting;
import com.grupix.group.WhatsAppGroup;
import com.grupix.group.WhatsAppGroupRepository;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.media.MediaService;
import com.grupix.whatsapp.InstanceStatus;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Aplica no WhatsApp as configurações pendentes (nome, descrição, foto, só administradores) dos
 * grupos já criados. A cada rodada altera no máximo um grupo por link, para não disparar muitas
 * alterações seguidas pelo mesmo número.
 */
@Component
@WorkerRole
public class GroupSettingsApplier {

    private static final Logger log = LoggerFactory.getLogger(GroupSettingsApplier.class);
    static final int MAX_ATTEMPTS = 5;
    static final Duration RETRY = Duration.ofMinutes(1);
    /** Reserva do grupo enquanto é alterado; se o worker cair, outro tenta depois disso. */
    static final Duration CLAIM = Duration.ofMinutes(15);

    private final GroupLinkRepository links;
    private final WhatsAppGroupRepository groups;
    private final WhatsAppInstanceRepository instances;
    private final MediaService media;
    private final EvolutionApiClient evolution;
    private final TransactionTemplate tx;

    public GroupSettingsApplier(GroupLinkRepository links, WhatsAppGroupRepository groups,
                                WhatsAppInstanceRepository instances, MediaService media, EvolutionApiClient evolution,
                                PlatformTransactionManager transactionManager) {
        this.links = links;
        this.groups = groups;
        this.instances = instances;
        this.media = media;
        this.evolution = evolution;
        this.tx = new TransactionTemplate(transactionManager);
    }

    private record Job(UUID groupId, UUID linkId, String jid, int seq, List<GroupSetting> settings, int version) {
    }

    @Scheduled(fixedDelayString = "PT5S", initialDelayString = "PT15S")
    public void scheduledTick() {
        tick(Instant.now());
    }

    public void tick(Instant now) {
        List<Job> jobs = tx.execute(s -> {
            Set<UUID> seen = new HashSet<>();
            return groups.findPendingSettingsForUpdate(now, Limit.of(100)).stream()
                    .filter(g -> seen.add(g.getLinkId()))
                    .map(g -> {
                        g.postponeSettings(null, now.plus(CLAIM));
                        return new Job(g.getId(), g.getLinkId(), g.getJid(), g.getLinkSeq(), g.getPendingSettings(),
                                g.getSettingsVersion());
                    }).toList();
        });
        for (Job job : jobs) {
            try {
                apply(job, now);
            } catch (RuntimeException ex) {
                log.error("Falha ao aplicar configurações ao grupo {}", job.groupId(), ex);
            }
        }
    }

    private void apply(Job job, Instant now) {
        GroupLink link = links.findById(job.linkId()).orElse(null);
        if (link == null) {
            return; // link excluído: o grupo já saiu da sequência
        }
        WhatsAppInstance admin = link.getInstanceId() == null ? null : instances.findById(link.getInstanceId()).orElse(null);
        if (admin == null || admin.getStatus() != InstanceStatus.CONNECTED) {
            // Não conta como tentativa: é aplicado quando o número voltar.
            finish(job, g -> g.postponeSettings("Aguardando o número administrador conectar.", now.plus(RETRY)));
            return;
        }
        List<GroupSetting> failed = new ArrayList<>();
        for (GroupSetting setting : job.settings()) {
            try {
                apply(setting, job, link, admin.getEvolutionName());
                finish(job, g -> g.settingApplied(setting));
            } catch (EvolutionException ex) {
                failed.add(setting);
            } catch (RuntimeException ex) {
                log.warn("Grupo {}: falha ao aplicar {}", job.groupId(), setting, ex);
                failed.add(setting);
            }
        }
        if (!failed.isEmpty()) {
            String what = failed.stream().map(GroupSetting::label).collect(Collectors.joining(", "));
            finish(job, g -> g.settingsFailed("Não foi possível aplicar no WhatsApp: " + what + ". Confira se o número “"
                    + admin.getDisplayName() + "” ainda é administrador do grupo.", MAX_ATTEMPTS, now, RETRY));
        }
    }

    private void apply(GroupSetting setting, Job job, GroupLink link, String instance) {
        switch (setting) {
            case NAME -> {
                String subject = link.groupName(job.seq());
                evolution.setGroupSubject(instance, job.jid(), subject);
                metadata(job, subject, null);
            }
            case DESCRIPTION -> {
                // A Evolution não aceita descrição vazia: sem descrição no link, o grupo fica como está.
                if (link.getDescription() != null) {
                    evolution.setGroupDescription(instance, job.jid(), link.getDescription());
                }
            }
            case PICTURE -> {
                if (link.getImageId() != null) {
                    evolution.setGroupPicture(instance, job.jid(), media.load(link.getTenantId(), link.getImageId()).content());
                }
            }
            case ONLY_ADMINS -> {
                evolution.setGroupAnnouncement(instance, job.jid(), link.isOnlyAdmins());
                metadata(job, null, link.isOnlyAdmins());
            }
            case ONLY_ADMINS_EDIT -> evolution.setGroupLocked(instance, job.jid(), link.isOnlyAdminsEdit());
            case MEMBERS_INVITE -> evolution.setGroupMembersInvite(instance, job.jid(), link.isMembersInvite());
        }
    }

    private void metadata(Job job, String subject, Boolean announce) {
        tx.executeWithoutResult(s -> groups.findByIdForUpdate(job.groupId())
                .ifPresent(g -> g.applyMetadata(subject, null, announce, null)));
    }

    /** Grava o resultado, a menos que tenha havido outro pedido enquanto este era aplicado (refaz tudo). */
    private void finish(Job job, Consumer<WhatsAppGroup> result) {
        tx.executeWithoutResult(s -> groups.findByIdForUpdate(job.groupId())
                .filter(g -> g.getSettingsVersion() == job.version()).ifPresent(result));
    }
}
