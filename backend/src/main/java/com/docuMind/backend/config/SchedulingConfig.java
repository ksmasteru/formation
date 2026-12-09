package com.docuMind.backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// The background jobs (@Scheduled): today the results released at their time (ResultsReleaseJob, D-64)
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
