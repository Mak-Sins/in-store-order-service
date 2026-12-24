package com.foodordering.instoreorderservice;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
		"SPRING_DATASOURCE_URL=jdbc:tc:postgresql:17-alpine:///in_store_orders_no_index",
		"SPRING_DATASOURCE_USERNAME=test",
		"SPRING_DATASOURCE_PASSWORD=test",
		"spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver"
})
@ActiveProfiles("no-index")
class IndexFreeOrderSchemaTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void benchmarkMigrationsCreateApplicationTablesWithoutIndexes() {
		Set<String> tableNames = new HashSet<>(jdbcTemplate.queryForList("""
				SELECT table_name
				FROM information_schema.tables
				WHERE table_schema = current_schema()
				  AND table_type = 'BASE TABLE'
				  AND table_name IN ('orders', 'delivery_outbox')
				""", String.class));

		assertEquals(Set.of("orders", "delivery_outbox"), tableNames);

		Long indexCount = jdbcTemplate.queryForObject("""
				SELECT COUNT(*)
				FROM pg_indexes
				WHERE schemaname = current_schema()
				  AND tablename IN ('orders', 'delivery_outbox')
				""", Long.class);
		assertEquals(0L, indexCount);
	}
}
