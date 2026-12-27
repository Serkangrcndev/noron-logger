package io.noron.servers;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/servers")
public class ServerController {

    private final ServerService service;

    public ServerController(ServerService service) {
        this.service = service;
    }

    @GetMapping
    public List<ServerResponse> list(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) ServerStatus status,
            @RequestParam(required = false) String search) {
        return service.list(limit, status, search);
    }
}
