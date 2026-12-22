package com.grupix.campaign;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PublicationAttemptRepository extends JpaRepository<PublicationAttempt, UUID> {

    List<PublicationAttempt> findAllByPublicationIdOrderByAtAsc(UUID publicationId);
}
