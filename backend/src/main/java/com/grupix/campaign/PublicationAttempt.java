package com.grupix.campaign;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/** Registro de cada tentativa de envio (histórico detalhado e escolha de número alternativo). */
@Entity
@Table(name = "publication_attempts")
public class PublicationAttempt implements Persistable<UUID> {

    public enum Outcome { SENT, RETRY, FAILED }

    @Id
    private UUID id;

    @Column(name = "publication_id", nullable = false, updatable = false)
    private UUID publicationId;

    @Column(name = "instance_id")
    private UUID instanceId;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Outcome outcome;

    @Column(name = "error_message", length = 300)
    private String errorMessage;

    @Column(nullable = false)
    private Instant at;

    @Transient
    private boolean isNew = true;

    protected PublicationAttempt() {
    }

    public PublicationAttempt(UUID publicationId, UUID instanceId, Outcome outcome, String errorMessage, Instant at) {
        this.id = UUID.randomUUID();
        this.publicationId = publicationId;
        this.instanceId = instanceId;
        this.outcome = outcome;
        this.errorMessage = errorMessage == null || errorMessage.length() <= 300 ? errorMessage : errorMessage.substring(0, 300);
        this.at = at;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getInstanceId() {
        return instanceId;
    }

    public Outcome getOutcome() {
        return outcome;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getAt() {
        return at;
    }
}
