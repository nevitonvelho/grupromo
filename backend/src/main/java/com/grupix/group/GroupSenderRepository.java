package com.grupix.group;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GroupSenderRepository extends JpaRepository<GroupSender, UUID> {

    List<GroupSender> findAllByInstanceId(UUID instanceId);

    List<GroupSender> findAllByTenantIdAndGroupIdIn(UUID tenantId, Collection<UUID> groupIds);

    /** Maior prioridade em uso por grupo, para que um número novo entre como alternativo. */
    @Query("select s.groupId, max(s.priority) from GroupSender s where s.groupId in :groupIds group by s.groupId")
    List<Object[]> maxPriorityByGroup(@Param("groupIds") Collection<UUID> groupIds);
}
