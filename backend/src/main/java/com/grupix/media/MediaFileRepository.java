package com.grupix.media;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MediaFileRepository extends JpaRepository<MediaFile, UUID> {

    Optional<MediaFile> findByIdAndTenantId(UUID id, UUID tenantId);

    /**
     * Arquivos que nenhuma oferta nem link de grupo usa, criados antes de {@code before} (uploads abandonados ou de
     * ofertas excluídas). Novas referências a imagens devem ser incluídas aqui.
     */
    @Query("""
            select m from MediaFile m
             where m.createdAt < :before
               and not exists (select 1 from Offer o where o.imageId = m.id)
               and not exists (select 1 from com.grupix.grouplink.GroupLink l where l.imageId = m.id)
             order by m.createdAt""")
    List<MediaFile> findUnreferencedBefore(@Param("before") Instant before, Limit limit);
}
