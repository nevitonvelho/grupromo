package com.grupix.group;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GroupSenderRepository extends JpaRepository<GroupSender, UUID> {

    List<GroupSender> findAllByInstanceId(UUID instanceId);

    List<GroupSender> findAllByTenantIdAndGroupIdIn(UUID tenantId, Collection<UUID> groupIds);

    /** Há um número conectado da empresa que administra o grupo (e pode promover os outros). */
    @Query("""
            select count(s) > 0 from GroupSender s, WhatsAppInstance i
             where s.groupId = :groupId and i.id = s.instanceId
               and s.status = com.grupix.group.SenderStatus.ACTIVE and s.role <> com.grupix.group.SenderRole.MEMBER
               and i.status = com.grupix.whatsapp.InstanceStatus.CONNECTED""")
    boolean hasConnectedAdmin(@Param("groupId") UUID groupId);

    /** Libera novas tentativas de promover estes números a administrador. */
    @Modifying(flushAutomatically = true)
    @Query("""
            update GroupSender s set s.promoteAttempts = 0, s.promoteNextAt = null
             where s.tenantId = :tenantId and s.instanceId in :instanceIds and s.promoteAttempts > 0""")
    void resetPromotion(@Param("tenantId") UUID tenantId, @Param("instanceIds") Collection<UUID> instanceIds);

    /** Libera novas tentativas de colocar estes números nos grupos. */
    @Modifying(flushAutomatically = true)
    @Query(value = "delete from group_join_attempts where instance_id in (:instanceIds)", nativeQuery = true)
    void resetJoins(@Param("instanceIds") Collection<UUID> instanceIds);

    /** Confere de novo, já na próxima rodada do worker, os participantes dos grupos em campanha. */
    @Modifying(flushAutomatically = true)
    @Query(value = "update whatsapp_groups set members_check_at = null where tenant_id = :tenantId and members_check_at is not null",
            nativeQuery = true)
    void requestMembersCheck(@Param("tenantId") UUID tenantId);

    /** Maior prioridade em uso por grupo, para que um número novo entre como alternativo. */
    @Query("select s.groupId, max(s.priority) from GroupSender s where s.groupId in :groupIds group by s.groupId")
    List<Object[]> maxPriorityByGroup(@Param("groupIds") Collection<UUID> groupIds);
}
