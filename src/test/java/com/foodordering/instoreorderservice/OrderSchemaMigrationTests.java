package com.foodordering.instoreorderservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.Rollback;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
		"SPRING_DATASOURCE_URL=jdbc:tc:postgresql:17-alpine:///in_store_orders_indexed_schema_test",
		"SPRING_DATASOURCE_USERNAME=test",
		"SPRING_DATASOURCE_PASSWORD=test",
		"spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver"
})
@ActiveProfiles("default")
class OrderSchemaMigrationTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	@Transactional
	@Rollback
	void migrationCreatesNamedUniqueConstraintOnOrderId() {
		UUID orderId = UUID.randomUUID();
		String insertSql = """
				INSERT INTO orders (order_id, order_type, submitted_at, payload, payload_sha256)
				VALUES (?, 'IN_STORE', ?, CAST(? AS JSONB), ?)
				""";

		jdbcTemplate.update(insertSql, orderId, OffsetDateTime.now(), "{}", "a".repeat(64));

		DuplicateKeyException exception = assertThrows(DuplicateKeyException.class,
				() -> jdbcTemplate.update(insertSql, orderId, OffsetDateTime.now(), "{}", "a".repeat(64)));
		PSQLException postgresException = assertInstanceOf(PSQLException.class, exception.getMostSpecificCause());
		assertNotNull(postgresException.getServerErrorMessage());
		assertEquals("uq_orders_order_id", postgresException.getServerErrorMessage().getConstraint());
	}

	@Test
	void migrationCreatesIndexForRecentOrderQuery() {
		String indexDefinition = jdbcTemplate.queryForObject("""
				SELECT indexdef
				FROM pg_indexes
				WHERE schemaname = current_schema()
				  AND tablename = 'orders'
				  AND indexname = 'idx_orders_recent'
				""", String.class);

		assertNotNull(indexDefinition);
		assertTrue(indexDefinition.contains("(submitted_at DESC, order_id)"));
	}
}
