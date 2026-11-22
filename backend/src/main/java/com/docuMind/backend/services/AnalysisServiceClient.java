// AnalysisServiceClient.java
package com.docuMind.backend.services;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

// The backend's client of analysis-service, the FastAPI side service (analysis-service/main.py).
// A skeleton for now: it only checks the service answers. It will send DOCX QCM files to parse later.
@Service
public class AnalysisServiceClient {

    private final RestTemplate restTemplate;

    @Value("${analysis.service.url}")
    private String analysisServiceUrl;

    public AnalysisServiceClient() {
        // short timeouts: /actuator/health calls this, and must not hang on a stopped service
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(2000);
        this.restTemplate = new RestTemplate(factory);
    }

    // true when GET /health answers {"status": "ok"}
    public boolean isUp() {
        try {
            Map<?, ?> body = restTemplate.getForObject(analysisServiceUrl + "/health", Map.class);
            return body != null && "ok".equals(body.get("status"));
        }
        catch (RestClientException ex) {
            return false;
        }
    }

    public String getUrl() {
        return analysisServiceUrl;
    }
}
