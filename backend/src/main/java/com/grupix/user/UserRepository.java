package com.grupix.user;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repositório de usuários. Consultas de negócio SEMPRE recebem o tenantId
 * (vindo do token), garantindo o isolamento entre clientes.
 */
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByRole(Role role);

    List<User> findAllByTenantIdOrderByCreatedAtAsc(UUID tenantId);

    Optional<User> findByIdAndTenantId(UUID id, UUID tenantId);

    long countByTenantIdAndRoleAndStatus(UUID tenantId, Role role, UserStatus status);
}
