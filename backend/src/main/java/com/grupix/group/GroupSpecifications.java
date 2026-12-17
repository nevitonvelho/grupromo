package com.grupix.group;

import jakarta.persistence.criteria.Subquery;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

/** Filtros da listagem de grupos. Todos partem de {@link #ofTenant}, que garante o isolamento. */
final class GroupSpecifications {

    private GroupSpecifications() {
    }

    static Specification<WhatsAppGroup> ofTenant(UUID tenantId) {
        return (root, query, cb) -> cb.equal(root.get("tenantId"), tenantId);
    }

    /** Nome ou identificador contém o texto (sem diferenciar maiúsculas). */
    static Specification<WhatsAppGroup> search(String text) {
        String pattern = "%" + text.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("name")), pattern, '\\'),
                cb.like(cb.lower(root.get("jid")), pattern, '\\'));
    }

    static Specification<WhatsAppGroup> favorite(boolean favorite) {
        return (root, query, cb) -> cb.equal(root.get("favorite"), favorite);
    }

    static Specification<WhatsAppGroup> active(boolean active) {
        return (root, query, cb) -> cb.equal(root.get("active"), active);
    }

    /** O número participa do grupo. */
    static Specification<WhatsAppGroup> withInstance(UUID instanceId) {
        return (root, query, cb) -> {
            Subquery<UUID> sub = query.subquery(UUID.class);
            var s = sub.from(GroupSender.class);
            sub.select(s.get("groupId")).where(
                    cb.equal(s.get("instanceId"), instanceId),
                    cb.equal(s.get("status"), SenderStatus.ACTIVE));
            return root.get("id").in(sub);
        };
    }
}
