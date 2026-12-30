package com.grupix.whatsapp;

import com.grupix.audit.AuditService;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.integration.evolution.EvolutionModels;
import com.grupix.integration.evolution.EvolutionModels.ConnectResult;
import com.grupix.integration.evolution.EvolutionModels.InstanceInfo;
import com.grupix.security.AuthenticatedUser;
import com.grupix.shared.crypto.Tokens;
import com.grupix.shared.error.BusinessException;
import com.grupix.whatsapp.dto.WhatsAppDtos.ConnectResponse;
import com.grupix.whatsapp.dto.WhatsAppDtos.InstanceResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ciclo de vida dos números de WhatsApp de um cliente.
 * Toda operação recebe o tenant do token; números de outros tenants resultam em 404.
 */
@Service
public class WhatsAppInstanceService {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppInstanceService.class);
    public static final String WEBHOOK_SECRET_HEADER = "X-Grupix-Webhook-Secret";
    static final int QR_CODE_TTL_SECONDS = 40;

    private final WhatsAppInstanceRepository repository;
    private final EvolutionApiClient evolution;
    private final InstanceStatusUpdater statusUpdater;
    private final AuditService audit;
    private final int maxInstancesPerTenant;

    public WhatsAppInstanceService(WhatsAppInstanceRepository repository, EvolutionApiClient evolution,
                                   InstanceStatusUpdater statusUpdater, AuditService audit,
                                   @Value("${grupix.whatsapp.max-instances-per-tenant:10}") int maxInstancesPerTenant) {
        this.repository = repository;
        this.evolution = evolution;
        this.statusUpdater = statusUpdater;
        this.audit = audit;
        this.maxInstancesPerTenant = maxInstancesPerTenant;
    }

    @Transactional(readOnly = true)
    public List<InstanceResponse> list(UUID tenantId) {
        return repository.findAllByTenantIdOrderByCreatedAtAsc(tenantId).stream().map(InstanceResponse::of).toList();
    }

    @Transactional(readOnly = true)
    public InstanceResponse get(UUID tenantId, UUID id) {
        return InstanceResponse.of(repository.findByIdAndTenantId(id, tenantId).orElseThrow(WhatsAppInstanceService::notFound));
    }

    /**
     * Cria o número no Grupromo e a instância correspondente na Evolution, já com o webhook
     * autenticado por um segredo exclusivo (guardamos apenas o hash).
     */
    @Transactional
    public InstanceResponse create(AuthenticatedUser auth, UUID tenantId, String rawName) {
        String name = rawName.trim();
        if (repository.countByTenantId(tenantId) >= maxInstancesPerTenant) {
            throw new BusinessException(HttpStatus.CONFLICT, "instance-limit",
                    "Você atingiu o limite de " + maxInstancesPerTenant + " números da sua conta.");
        }
        if (repository.existsByTenantIdAndDisplayNameIgnoreCase(tenantId, name)) {
            throw new BusinessException(HttpStatus.CONFLICT, "instance-name-in-use",
                    "Já existe um número com este nome. Escolha outro.");
        }
        String secret = Tokens.random();
        WhatsAppInstance instance = repository.saveAndFlush(new WhatsAppInstance(tenantId, name, Tokens.sha256Hex(secret)));
        provisionInEvolution(instance, secret);
        audit.record(tenantId, auth.userId(), "WHATSAPP_INSTANCE_CREATED", "whatsapp_instance", instance.getId(),
                Map.of("name", name));
        return InstanceResponse.of(instance);
    }

    /** Gera um QR Code novo (ou informa que já está conectado). O QR Code não é armazenado. */
    @Transactional
    public ConnectResponse connect(UUID tenantId, UUID id) {
        WhatsAppInstance instance = find(tenantId, id);
        ConnectResult result;
        try {
            result = evolution.connect(instance.getEvolutionName());
        } catch (EvolutionException ex) {
            if (!ex.isNotFound()) {
                throw unavailable();
            }
            // A instância sumiu da Evolution (ex.: volume recriado): reprovisiona e tenta de novo.
            log.info("Instância {} ausente na Evolution; reprovisionando", instance.getId());
            String secret = Tokens.random();
            reprovision(instance, secret);
            result = guard(() -> evolution.connect(instance.getEvolutionName()));
        }
        Instant now = Instant.now();
        if (result.alreadyConnected()) {
            statusUpdater.apply(instance, InstanceStatus.CONNECTED, null, now);
            refreshProfile(instance);
            return new ConnectResponse(InstanceStatus.CONNECTED, null, null, 0);
        }
        statusUpdater.apply(instance, InstanceStatus.CONNECTING, null, now);
        return new ConnectResponse(InstanceStatus.CONNECTING, result.qrCodeDataUri(), result.pairingCode(),
                QR_CODE_TTL_SECONDS);
    }

    /** Consulta o estado real na Evolution e atualiza o registro (complementa os webhooks). */
    @Transactional
    public InstanceResponse syncState(UUID tenantId, UUID id) {
        WhatsAppInstance instance = find(tenantId, id);
        Optional<InstanceInfo> info = guard(() -> evolution.fetchInstance(instance.getEvolutionName()));
        Instant now = Instant.now();
        if (info.isEmpty()) {
            if (instance.getStatus() != InstanceStatus.PENDING) {
                statusUpdater.apply(instance, InstanceStatus.DISCONNECTED, "Conexão não encontrada no serviço", now);
            }
            return InstanceResponse.of(instance);
        }
        InstanceInfo i = info.get();
        instance.updateProfile(EvolutionModels.phoneFromJid(i.ownerJid()), i.profileName());
        switch (i.state()) {
            case OPEN -> statusUpdater.apply(instance, InstanceStatus.CONNECTED, null, now);
            case CONNECTING -> {
                if (instance.getStatus() != InstanceStatus.PENDING) {
                    statusUpdater.apply(instance, InstanceStatus.CONNECTING, null, now);
                }
            }
            case CLOSE -> {
                if (instance.getStatus() == InstanceStatus.CONNECTED || instance.getStatus() == InstanceStatus.CONNECTING) {
                    statusUpdater.applyDisconnect(instance, i.disconnectionReasonCode(), now);
                }
            }
            case UNKNOWN -> { }
        }
        return InstanceResponse.of(instance);
    }

    @Transactional
    public InstanceResponse rename(AuthenticatedUser auth, UUID tenantId, UUID id, String rawName) {
        WhatsAppInstance instance = find(tenantId, id);
        String name = rawName.trim();
        if (!instance.getDisplayName().equalsIgnoreCase(name)
                && repository.existsByTenantIdAndDisplayNameIgnoreCase(tenantId, name)) {
            throw new BusinessException(HttpStatus.CONFLICT, "instance-name-in-use",
                    "Já existe um número com este nome. Escolha outro.");
        }
        instance.setDisplayName(name);
        audit.record(tenantId, auth.userId(), "WHATSAPP_INSTANCE_RENAMED", "whatsapp_instance", id, Map.of("name", name));
        return InstanceResponse.of(instance);
    }

    @Transactional
    public InstanceResponse disconnect(AuthenticatedUser auth, UUID tenantId, UUID id) {
        WhatsAppInstance instance = find(tenantId, id);
        try {
            evolution.logout(instance.getEvolutionName());
        } catch (EvolutionException ex) {
            // 400/404: a instância já não estava conectada na Evolution — o resultado desejado.
            if (ex.getStatus() != 400 && !ex.isNotFound()) {
                throw unavailable();
            }
        }
        statusUpdater.apply(instance, InstanceStatus.DISCONNECTED, "Desconectado pelo usuário", Instant.now());
        audit.record(tenantId, auth.userId(), "WHATSAPP_INSTANCE_DISCONNECTED", "whatsapp_instance", id, null);
        return InstanceResponse.of(instance);
    }

    @Transactional
    public void delete(AuthenticatedUser auth, UUID tenantId, UUID id) {
        WhatsAppInstance instance = find(tenantId, id);
        try {
            evolution.logout(instance.getEvolutionName());
        } catch (EvolutionException ignored) {
            // Pode já estar desconectada; a exclusão abaixo é o que importa.
        }
        guard(() -> {
            evolution.deleteInstance(instance.getEvolutionName());
            return null;
        });
        repository.delete(instance);
        audit.record(tenantId, auth.userId(), "WHATSAPP_INSTANCE_DELETED", "whatsapp_instance", id,
                Map.of("name", instance.getDisplayName()));
    }

    /** Liga ou desliga o recebimento das mensagens deste número. O segredo não é guardado, então é trocado junto. */
    @Transactional
    public void listenMessages(UUID id, boolean listen) {
        repository.findByIdForUpdate(id).ifPresent(instance -> {
            String secret = Tokens.random();
            guard(() -> {
                evolution.setWebhook(instance.getEvolutionName(), evolution.webhookUrl(id.toString()),
                        Map.of(WEBHOOK_SECRET_HEADER, secret), listen);
                return null;
            });
            instance.webhookConfigured(Tokens.sha256Hex(secret), listen);
        });
    }

    private void provisionInEvolution(WhatsAppInstance instance, String secret) {
        guard(() -> {
            evolution.createInstance(instance.getEvolutionName());
            return null;
        });
        try {
            evolution.setWebhook(instance.getEvolutionName(), evolution.webhookUrl(instance.getId().toString()),
                    Map.of(WEBHOOK_SECRET_HEADER, secret));
        } catch (EvolutionException ex) {
            // Não deixa instância órfã na Evolution; a transação desfaz o registro local.
            try {
                evolution.deleteInstance(instance.getEvolutionName());
            } catch (EvolutionException cleanup) {
                log.warn("Falha ao remover instância órfã {} da Evolution", instance.getEvolutionName());
            }
            throw unavailable();
        }
    }

    private void reprovision(WhatsAppInstance instance, String secret) {
        provisionInEvolution(instance, secret);
        statusUpdater.replaceWebhookSecret(instance, Tokens.sha256Hex(secret));
    }

    private void refreshProfile(WhatsAppInstance instance) {
        try {
            evolution.fetchInstance(instance.getEvolutionName()).ifPresent(i ->
                    instance.updateProfile(EvolutionModels.phoneFromJid(i.ownerJid()), i.profileName()));
        } catch (EvolutionException ignored) {
            // Perfil é informativo; o webhook de conexão também traz o número.
        }
    }

    /** Busca com bloqueio da linha (usado por todas as operações que alteram o número). */
    private WhatsAppInstance find(UUID tenantId, UUID id) {
        return repository.findForUpdate(id, tenantId).orElseThrow(WhatsAppInstanceService::notFound);
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Número não encontrado.");
    }

    private static <T> T guard(Supplier<T> call) {
        try {
            return call.get();
        } catch (EvolutionException ex) {
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.BAD_GATEWAY, "whatsapp-unavailable",
                "Não foi possível falar com o serviço de WhatsApp agora. Tente novamente em instantes.");
    }
}
