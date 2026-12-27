package io.noron.collector;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ProcessSnapshotRepository {

    private static final String UPSERT_PROCESS = """
            insert into server_processes
                (server_id, process_id, process_name, cpu_usage, memory_bytes, started_at, captured_at)
            values (?, ?, ?, ?, ?, ?, ?)
            on conflict (server_id, process_id) do update set
                process_name = excluded.process_name,
                cpu_usage = excluded.cpu_usage,
                memory_bytes = excluded.memory_bytes,
                started_at = excluded.started_at,
                captured_at = excluded.captured_at
            """;

    private final JdbcTemplate jdbcTemplate;

    public ProcessSnapshotRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public void replace(UUID serverId, java.time.Instant capturedAt, List<ProcessSnapshotItem> processes) {
        jdbcTemplate.batchUpdate(UPSERT_PROCESS, processes, 250, (statement, process) -> {
            statement.setObject(1, serverId);
            statement.setLong(2, process.processId());
            statement.setString(3, process.processName());
            statement.setDouble(4, process.cpuUsage());
            statement.setLong(5, process.memoryBytes());
            statement.setTimestamp(6, process.startedAt() == null ? null : Timestamp.from(process.startedAt()));
            statement.setTimestamp(7, Timestamp.from(capturedAt));
        });

        if (processes.isEmpty()) {
            jdbcTemplate.update("delete from server_processes where server_id = ?", serverId);
            return;
        }

        String processIds = processes.stream()
                .map(process -> "?")
                .collect(Collectors.joining(","));
        List<Object> parameters = new ArrayList<>(processes.size() + 1);
        parameters.add(serverId);
        processes.forEach(process -> parameters.add(process.processId()));
        jdbcTemplate.update(
                "delete from server_processes where server_id = ? and process_id not in (" + processIds + ")",
                parameters.toArray());
    }

    @Transactional(readOnly = true)
    public List<ProcessInfoResponse> findAll() {
        return jdbcTemplate.query("""
                select sp.server_id,
                       s.hostname,
                       sp.process_id,
                       sp.process_name,
                       sp.cpu_usage,
                       sp.memory_bytes,
                       sp.started_at,
                       sp.captured_at
                from server_processes sp
                join servers s on s.id = sp.server_id
                where sp.captured_at >= CURRENT_TIMESTAMP - INTERVAL '30 seconds'
                order by lower(s.hostname), lower(sp.process_name)
                """, (result, rowNumber) -> new ProcessInfoResponse(
                result.getObject("server_id", UUID.class),
                result.getString("hostname"),
                result.getLong("process_id"),
                result.getString("process_name"),
                result.getDouble("cpu_usage"),
                result.getLong("memory_bytes"),
                result.getTimestamp("started_at") == null ? null : result.getTimestamp("started_at").toInstant(),
                result.getTimestamp("captured_at").toInstant()));
    }
}
