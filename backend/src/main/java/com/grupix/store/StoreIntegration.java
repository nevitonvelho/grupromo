package com.grupix.store;

import com.grupix.offer.Marketplace;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** Conta de afiliado de uma empresa em uma loja (no máximo uma por loja). */
@Entity
@Table(name = "store_integrations")
public class StoreIntegration {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private Marketplace marketplace;

    @Column(name = "credential_id", nullable = false, length = 200)
    private String credentialId;

    @Column(name = "secret_encrypted", nullable = false, columnDefinition = "text")
    private String secretEncrypted;

    @Column(name = "credential_version", length = 10)
    private String credentialVersion;

    @Column(name = "partner_tag", length = 64)
    private String partnerTag;

    /** Preenchido quando a loja passa a recusar as credenciais; limpo na próxima verificação com sucesso. */
    @Column(name = "last_error", length = 300)
    private String lastError;

    @Column(name = "verified_at", nullable = false)
    private Instant verifiedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected StoreIntegration() {
    }

    public StoreIntegration(UUID tenantId, Marketplace marketplace) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.marketplace = marketplace;
    }

    public void connect(String credentialId, String secretEncrypted, String credentialVersion, String partnerTag,
                        Instant now) {
        this.credentialId = credentialId;
        this.secretEncrypted = secretEncrypted;
        this.credentialVersion = credentialVersion;
        this.partnerTag = partnerTag;
        verified(now);
    }

    public void verified(Instant now) {
        this.verifiedAt = now;
        this.lastError = null;
    }

    public void failed(String error) {
        this.lastError = error;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public Marketplace getMarketplace() {
        return marketplace;
    }

    public String getCredentialId() {
        return credentialId;
    }

    public String getSecretEncrypted() {
        return secretEncrypted;
    }

    public String getCredentialVersion() {
        return credentialVersion;
    }

    public String getPartnerTag() {
        return partnerTag;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }
}
