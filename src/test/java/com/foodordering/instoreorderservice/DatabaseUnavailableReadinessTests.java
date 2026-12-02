package com.foodordering.instoreorderservice;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
		"SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:1/in_store_orders",
		"SPRING_DATASOURCE_USERNAME=test",
		"SPRING_DATASOURCE_PASSWORD=test",
		"spring.datasource.driver-class-name=org.postgresql.Driver",
		"spring.datasource.hikari.connection-timeout=1000",
		"spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
class DatabaseUnavailableReadinessTests {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void reportsNotReadyWhenPostgresIsUnavailable() throws Exception {
		mockMvc.perform(get("/actuator/health/readiness"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.status").value("DOWN"));
	}
}
