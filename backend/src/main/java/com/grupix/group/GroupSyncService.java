package com.grupix.group;

import com.fasterxml.jackson.databind.JsonNode;
import com.grupix.audit.AuditService;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.integration.evolution.EvolutionModels.GroupInfo;
import com.grupix.shared.error.BusinessException;
import com.grupix.whatsapp.InstanceConnectedEvent;
import com.grupix.whatsapp.InstanceStatus;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sincroniza os grupos de cada número com o WhatsApp (via Evolution API).
 *
 * <p>Fluxo: marca a sincronização como em andamento (uma por número por vez), busca a lista na
 * Evolution fora de transação (pode levar minutos) e aplica o resultado em uma única transação,
 * com a linha do número bloqueada para não competir com exclusão ou webhooks. Grupos em que o
 * número não aparece mais têm o vínculo marcado como {@link SenderStatus#REMOVED}; o grupo em si
 * e as preferências do cliente (ativo, favorito) são preservados.
 */
@Service
public class GroupSyncService {

    private static final Logger log = LoggerFactory.getLogger(GroupSyncService.class);
    /** Sincronização "em andamento" há mais tempo que isto é considerada abandonada. */
    static final Duration STALE_AFTER = Duration.ofMinutes(10);

    private final WhatsAppInstanceRepository instances;
    private final WhatsAppGroupRepository groups;
    private final GroupSenderRepository senders;
    private final EvolutionApiClient evolution;
    private final AuditService audit;
    private final TaskExecutor executor;
    private final TransactionTemplate tx;

    public GroupSyncService(WhatsAppInstanceRepository instances, WhatsAppGroupRepository groups,
                            GroupSenderRepository senders, EvolutionApiClient evolution, AuditService audit,
                            @Qualifier("groupSyncExecutor") TaskExecutor executor,
                            PlatformTransactionManager transactionManager) {
        this.instances = instances;
        this.groups = groups;
        this.senders = senders;
        this.evolution = evolution;
        this.audit = audit;
        this.executor = executor;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Solicita a sincronização dos números conectados da empresa (ou de um número específico).
     * Retorna imediatamente; o andamento é consultado pelo status de cada número.
     *
     * @return quantos números tiveram a sincronização iniciada agora
     */
    public int requestForTenant(UUID tenantId, UUID instanceId) {
        List<WhatsAppInstance> targets;
        if (instanceId != null) {
            WhatsAppInstance instance = instances.findByIdAndTenantId(instanceId, tenantId)
                    .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Número não encontrado."));
            if (instance.getStatus() != InstanceStatus.CONNECTED) {
                throw new BusinessException(HttpStatus.CONFLICT, "instance-not-connected",
                        "Conecte o número “" + instance.getDisplayName() + "” para buscar os grupos dele.");
            }
            targets = List.of(instance);
        } else {
            targets = instances.findAllByTenantIdAndStatus(tenantId, InstanceStatus.CONNECTED);
            if (targets.isEmpty()) {
                throw new BusinessException(HttpStatus.CONFLICT, "no-connected-instance",
                        "Conecte um número de WhatsApp para buscar os grupos.");
            }
        }
        int started = 0;
        for (WhatsAppInstance instance : targets) {
            if (start(instance.getId())) {
                started++;
            }
        }
        return started;
    }

    /** Ao conectar um número, busca os grupos dele automaticamente. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onInstanceConnected(InstanceConnectedEvent event) {
        start(event.instanceId());
    }

    /** Marca a sincronização como iniciada e a executa em segundo plano. false se já havia uma em andamento. */
    boolean start(UUID instanceId) {
        Instant now = Instant.now();
        Integer claimed = tx.execute(s -> instances.claimGroupSync(instanceId, now, now.minus(STALE_AFTER)));
        if (claimed == null || claimed == 0) {
            return false;
        }
        executor.execute(() -> run(instanceId));
        return true;
    }

    /** Executa a sincronização já marcada como iniciada. */
    void run(UUID instanceId) {
        WhatsAppInstance instance = instances.findById(instanceId).orElse(null);
        if (instance == null) {
            return;
        }
        List<GroupInfo> fetched;
        try {
            fetched = evolution.fetchGroups(instance.getEvolutionName());
        } catch (EvolutionException ex) {
            fail(instanceId, "Não foi possível buscar os grupos no WhatsApp. Tente novamente em instantes.");
            return;
        } catch (RuntimeException ex) {
            log.error("Falha inesperada ao buscar grupos do número {}", instanceId, ex);
            fail(instanceId, "Erro inesperado ao buscar os grupos.");
            return;
        }
        try {
            tx.executeWithoutResult(s -> apply(instanceId, fetched));
        } catch (RuntimeException ex) {
            log.error("Falha ao gravar grupos do número {}", instanceId, ex);
            fail(instanceId, "Erro inesperado ao salvar os grupos.");
        }
    }

    private void fail(UUID instanceId, String message) {
        tx.executeWithoutResult(s -> instances.findByIdForUpdate(instanceId)
                .ifPresent(i -> i.markGroupsSyncFailed(message)));
    }

    /** Grava a lista completa de grupos de um número. Executado dentro de transação. */
    private void apply(UUID instanceId, List<GroupInfo> fetched) {
        WhatsAppInstance instance = instances.findByIdForUpdate(instanceId).orElse(null);
        if (instance == null) {
            return; // excluído durante a busca
        }
        Instant now = Instant.now();
        UUID tenantId = instance.getTenantId();
        Map<String, GroupInfo> byJid = new LinkedHashMap<>();
        fetched.forEach(g -> byJid.put(g.jid(), g));

        Map<String, WhatsAppGroup> existing = byJid.isEmpty() ? Map.of()
                : groups.findAllByTenantIdAndJidIn(tenantId, byJid.keySet()).stream()
                        .collect(Collectors.toMap(WhatsAppGroup::getJid, Function.identity()));
        Map<UUID, GroupSender> previous = senders.findAllByInstanceId(instanceId).stream()
                .collect(Collectors.toMap(GroupSender::getGroupId, Function.identity()));

        List<WhatsAppGroup> created = new ArrayList<>();
        List<WhatsAppGroup> touched = new ArrayList<>(byJid.size());
        for (GroupInfo info : byJid.values()) {
            WhatsAppGroup group = existing.get(info.jid());
            if (group == null) {
                group = new WhatsAppGroup(tenantId, info.jid());
                created.add(group);
            }
            group.applyMetadata(info.subject(), info.size(), info.announce(), now);
            touched.add(group);
        }
        groups.saveAll(created);

        Map<UUID, Integer> maxPriority = maxPriorities(touched.stream()
                .map(WhatsAppGroup::getId).filter(id -> !previous.containsKey(id)).toList());
        List<GroupSender> newSenders = new ArrayList<>();
        String phone = instance.getPhoneNumber();
        for (WhatsAppGroup group : touched) {
            SenderRole role = SenderRole.of(byJid.get(group.getJid()).roleOf(phone));
            GroupSender sender = previous.remove(group.getId());
            if (sender == null) {
                sender = new GroupSender(tenantId, group.getId(), instanceId,
                        maxPriority.getOrDefault(group.getId(), 0) + 1);
                newSenders.add(sender);
            }
            sender.seen(role, now);
        }
        senders.saveAll(newSenders);
        // O número não aparece mais nesses grupos.
        previous.values().forEach(GroupSender::markRemoved);

        instance.markGroupsSynced(now);
        audit.record(tenantId, null, "WHATSAPP_GROUPS_SYNCED", "whatsapp_instance", instanceId,
                Map.of("groups", touched.size(), "new", created.size(), "removed", previous.size()));
        log.info("Grupos do número {} sincronizados: {} grupos ({} novos, {} saídas)",
                instanceId, touched.size(), created.size(), previous.size());
    }

    /**
     * Atualizações de grupos recebidas por webhook ({@code groups.upsert}, {@code group.update}).
     * Novos grupos são criados apenas em {@code groups.upsert} (o número entrou em um grupo).
     */
    @Transactional
    public void applyWebhook(WhatsAppInstance instance, String eventType, JsonNode data) {
        boolean upsert = "groups.upsert".equals(eventType);
        List<JsonNode> items = new ArrayList<>();
        if (data.isArray()) {
            data.forEach(items::add);
        } else if (data.isObject()) {
            items.add(data);
        }
        Instant now = Instant.now();
        for (JsonNode node : items) {
            GroupInfo info = EvolutionApiClient.parseGroup(node, true);
            if (info == null) {
                continue;
            }
            WhatsAppGroup group = groups.findByTenantIdAndJid(instance.getTenantId(), info.jid()).orElse(null);
            if (group == null) {
                if (!upsert) {
                    continue;
                }
                group = groups.save(new WhatsAppGroup(instance.getTenantId(), info.jid()));
            }
            group.applyMetadata(info.subject(), info.size(), info.announce(), upsert ? now : null);
            if (upsert) {
                linkSender(instance, group, info.adminsByPhone() == null ? null
                        : SenderRole.of(info.roleOf(instance.getPhoneNumber())), now);
            }
        }
    }

    private void linkSender(WhatsAppInstance instance, WhatsAppGroup group, SenderRole role, Instant now) {
        List<GroupSender> current = senders.findAllByTenantIdAndGroupIdIn(instance.getTenantId(), List.of(group.getId()));
        GroupSender sender = current.stream().filter(s -> s.getInstanceId().equals(instance.getId())).findFirst()
                .orElse(null);
        if (sender == null) {
            int priority = current.stream().mapToInt(GroupSender::getPriority).max().orElse(0) + 1;
            sender = senders.save(new GroupSender(instance.getTenantId(), group.getId(), instance.getId(), priority));
            sender.seen(role == null ? SenderRole.MEMBER : role, now);
        } else {
            sender.seen(role, now);
        }
    }

    private Map<UUID, Integer> maxPriorities(List<UUID> groupIds) {
        Map<UUID, Integer> result = new HashMap<>();
        if (groupIds.isEmpty()) {
            return result;
        }
        for (int i = 0; i < groupIds.size(); i += 1000) {
            for (Object[] row : senders.maxPriorityByGroup(groupIds.subList(i, Math.min(i + 1000, groupIds.size())))) {
                result.put((UUID) row[0], ((Number) row[1]).intValue());
            }
        }
        return result;
    }
}
