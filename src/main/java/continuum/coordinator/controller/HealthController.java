package continuum.coordinator.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class HealthController {

    @GetMapping("/health")
    public Map<String, String> health() {

        return Map.of(
                "application", "Continuum",
                "service", "Coordinator",
                "version", "7.0.0-SNAPSHOT",
                "status", "UP"
        );
    }
}