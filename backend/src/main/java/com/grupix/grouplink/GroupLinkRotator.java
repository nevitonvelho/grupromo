package com.grupix.grouplink;

import com.grupix.audit.AuditService;
import com.grupix.campaign.worker.WorkerRole;
import com.grupix.group.WhatsAppGroup;
import com.grupix.group.WhatsAppGroup.LinkState;
import com.grupix.group.WhatsAppGroupRepository;
import com.grupix.grouplink.GroupProvisioner.Plan;
import com.grupix.grouplink.GroupProvisioner.ProvisionException;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.integration.evolution.EvolutionModels.GroupInfo;
import com.grupix.whatsapp.InstanceStatus;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Confere os links ativos a cada 30 s: atualiza o total de participantes do grupo atual, cria o
 * próximo grupo da sequência ao atingir {@code prepareAt} e troca o destino do link em {@code switchAt}.
 */
@Component
@WorkerRole
public class GroupLinkRotator {

    private static final Logger log = LoggerFactory.getLogger(GroupLinkRotator.class);
    static final Duration INTERVAL = Duration.ofSeconds(30);

    private final GroupLinkRepository links;
    private final WhatsAppGroupRepository groups;
    private final WhatsAppInstanceRepository instances;
    private final GroupProvisioner provisioner;
    private final EvolutionApiClient evolution;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public GroupLinkRotator(GroupLinkRepository links, WhatsAppGroupRepository groups,
                            WhatsAppInstanceRepository instances, GroupProvisioner provisioner,
                            EvolutionApiClient evolution, AuditService audit,
                            PlatformTransactionManager transactionManager) {
        this.links = links;
        this.groups = groups;
        this.instances = instances;
        this.provisioner = provisioner;
        this.evolution = evolution;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "PT10S", initialDelayString = "PT20S")
    public void scheduledTick() {
        tick(Instant.now());
    }

    /** Reivindica os links vencidos e confere cada um; devolve quantos foram conferidos. */
    public int tick(Instant now) {
        List<UUID> due = tx.execute(s -> {
            List<GroupLink> list = links.findDueForUpdate(now.minus(INTERVAL), Limit.of(20));
            list.forEach(l -> l.checked(now));
            return list.stream().map(GroupLink::getId).toList();
        });
        if (due == null) {
            return 0;
        }
        for (UUID id : due) {
            try {
                check(id);
            } catch (ProvisionException ex) {
                recordError(id, ex.getMessage());
            } catch (EvolutionException ex) {
                recordError(id, "Não foi possível consultar o grupo atual no WhatsApp"
                        + (ex.getStatus() > 0 ? " (HTTP " + ex.getStatus() + ")." : ": o serviço não respondeu."));
            } catch (RuntimeException ex) {
                log.error("Falha ao conferir o link {}", id, ex);
                recordError(id, "Erro interno ao conferir o link.");
            }
        }
        return due.size();
    }

    void check(UUID linkId) {
        GroupLink link = links.findById(linkId).orElse(null);
        if (link == null || !link.isEnabled()) {
            return;
        }
        WhatsAppInstance creator = link.getInstanceId() == null ? null : instances.findById(link.getInstanceId()).orElse(null);
        if (creator == null) {
            throw new ProvisionException("O número que administra este link foi excluído. Escolha outro número.");
        }
        if (creator.getStatus() != InstanceStatus.CONNECTED) {
            throw new ProvisionException("O número “" + creator.getDisplayName() + "” está desconectado; o link continua "
                    + "levando ao grupo atual, mas novos grupos não são criados.");
        }
        List<WhatsAppGroup> sequence = groups.findAllByLinkIdOrderByLinkSeqAsc(linkId);
        WhatsAppGroup current = sequence.stream().filter(g -> g.getLinkState() == LinkState.CURRENT).findFirst().orElse(null);
        WhatsAppGroup prepared = sequence.stream().filter(g -> g.getLinkState() == LinkState.PREPARED).findFirst().orElse(null);

        if (current == null) {
            // Sem grupo atual (ex.: o anterior foi excluído): usa o preparado ou cria um novo.
            if (prepared != null) {
                promote(linkId, null, prepared);
            } else {
                WhatsAppGroup created = provisioner.create(plan(linkId, creator), LinkState.CURRENT);
                pointTo(linkId, created.getId());
            }
            clearError(linkId);
            return;
        }

        GroupInfo info = evolution.groupInfo(creator.getEvolutionName(), current.getJid());
        int size = info.size() == null ? 0 : info.size();
        tx.executeWithoutResult(s -> groups.findById(current.getId())
                .ifPresent(g -> g.applyMetadata(info.subject(), size, info.announce(), Instant.now())));
        if (current.getInviteCode() == null) {
            String code = evolution.inviteCode(creator.getEvolutionName(), current.getJid());
            tx.executeWithoutResult(s -> groups.findById(current.getId()).ifPresent(g -> g.setInviteCode(code)));
        }

        if (size >= link.getPrepareAt() && prepared == null) {
            prepared = provisioner.create(plan(linkId, creator), LinkState.PREPARED);
            log.info("Link {}: grupo {} preparado ({} de {} participantes no atual)", linkId, prepared.getName(), size,
                    link.getMaxParticipants());
        }
        if (size >= link.getSwitchAt()) {
            if (prepared == null) {
                throw new ProvisionException("O grupo atual chegou a " + size + " participantes e o próximo grupo ainda "
                        + "não foi criado.");
            }
            promote(linkId, current, prepared);
            log.info("Link {}: destino trocado para {}", linkId, prepared.getName());
        }
        clearError(linkId);
    }

    /** Plano de criação com o próximo número da sequência (consumido só quando o grupo é criado). */
    private Plan plan(UUID linkId, WhatsAppInstance creator) {
        return tx.execute(s -> {
            GroupLink link = links.findById(linkId).orElseThrow();
            int seq = link.getNextSeq();
            return Plan.of(link, seq, link.groupName(seq), creator);
        });
    }

    private void promote(UUID linkId, WhatsAppGroup full, WhatsAppGroup next) {
        tx.executeWithoutResult(s -> {
            GroupLink link = links.findByIdForUpdate(linkId).orElseThrow();
            if (full != null) {
                groups.findById(full.getId()).ifPresent(g -> g.setLinkState(LinkState.FULL));
            }
            groups.findById(next.getId()).ifPresent(g -> g.setLinkState(LinkState.CURRENT));
            link.pointTo(next.getId());
            audit.record(link.getTenantId(), null, "GROUP_LINK_ROTATED", "group_link", linkId,
                    Map.of("group", next.getName()));
        });
    }

    private void pointTo(UUID linkId, UUID groupId) {
        tx.executeWithoutResult(s -> links.findByIdForUpdate(linkId).ifPresent(l -> l.pointTo(groupId)));
    }

    private void clearError(UUID linkId) {
        tx.executeWithoutResult(s -> links.findById(linkId).ifPresent(GroupLink::clearError));
    }

    private void recordError(UUID linkId, String message) {
        log.warn("Link {}: {}", linkId, message);
        tx.executeWithoutResult(s -> links.findById(linkId).ifPresent(l -> l.fail(message, Instant.now())));
    }
}
