package io.noron.collector;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/processes")
public class ProcessController {

    private final ProcessSnapshotRepository processes;

    public ProcessController(ProcessSnapshotRepository processes) {
        this.processes = processes;
    }

    @GetMapping
    public List<ProcessInfoResponse> list() {
        return processes.findAll();
    }
}
