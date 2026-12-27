package io.noron.servers;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ServerRepository extends JpaRepository<ServerEntity, UUID> {

    long countByStatus(ServerStatus status);

    Optional<ServerEntity> findByHostname(String hostname);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ServerEntity> findByAgentTokenHash(String agentTokenHash);

    @Query("""
            select server from ServerEntity server
            where (:status is null or server.status = :status)
              and (:search = ''
                   or lower(server.hostname) like lower(concat('%', :search, '%'))
                   or lower(coalesce(server.displayName, '')) like lower(concat('%', :search, '%'))
                   or lower(coalesce(server.ipAddress, '')) like lower(concat('%', :search, '%')))
            order by server.lastSeenAt desc nulls last
            """)
    List<ServerEntity> search(
            @Param("status") ServerStatus status,
            @Param("search") String search,
            Pageable pageable);
}
