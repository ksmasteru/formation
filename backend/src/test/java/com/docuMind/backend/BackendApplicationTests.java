package com.docuMind.backend;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.context.SpringBootTest;

// the whole application against the compose Postgres (database formation_test) and Redis:
// Flyway's migrations, Hibernate's schema validation, every bean
@SpringBootTest
@ActiveProfiles("dbtest")
@Tag("db")
class BackendApplicationTests {

	@Test
	void contextLoads() {
	}

}
