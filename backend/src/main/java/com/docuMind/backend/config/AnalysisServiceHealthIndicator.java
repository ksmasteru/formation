package com.docuMind.backend.config;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import com.docuMind.backend.services.AnalysisServiceClient;

// "analysisService" in GET /actuator/health: whether the FastAPI side service answers.
// UNKNOWN (not DOWN) when it doesn't: nothing depends on it yet, so the backend itself stays UP.
@Component("analysisService")
public class AnalysisServiceHealthIndicator implements HealthIndicator {

    private final AnalysisServiceClient client;

    public AnalysisServiceHealthIndicator(AnalysisServiceClient client) {
        this.client = client;
    }

    @Override
    public Health health() {
        return client.isUp()
            ? Health.up().build()
            : Health.unknown().withDetail("reachable", false).build();
    }
}
