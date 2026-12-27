package io.noron.dashboard;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    public DashboardSummaryResponse summary(@RequestParam(defaultValue = "24h") String range) {
        return service.summary(range);
    }

    @GetMapping("/metrics")
    public List<MetricPointResponse> metrics(@RequestParam(defaultValue = "24h") String range) {
        return service.metrics(range);
    }
}
