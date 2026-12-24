package com.foodordering.instoreorderservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
		"SPRING_DATASOURCE_URL=jdbc:tc:postgresql:17-alpine:///in_store_orders_no_index",
		"SPRING_DATASOURCE_USERNAME=test",
		"SPRING_DATASOURCE_PASSWORD=test",
		"spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver"
})
@AutoConfigureMockMvc
@ActiveProfiles("no-index")
class IndexFreeOrderPersistenceIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void createsNewOrderWithoutUniqueIndexes() throws Exception {
		UUID orderId = UUID.randomUUID();

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(orderId, 2)))
				.andExpect(status().isCreated());

		assertEquals(1, countOrders(orderId));
	}

	@Test
	void returnsEquivalentReplayWithoutCreatingAnotherOrder() throws Exception {
		UUID orderId = UUID.randomUUID();

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(orderId, 2)))
				.andExpect(status().isCreated());

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(equivalentOrderJson(orderId)))
				.andExpect(status().isOk());

		assertEquals(1, countOrders(orderId));
	}

	@Test
	void returnsConflictWhenOrderIdIsReusedWithDifferentContent() throws Exception {
		UUID orderId = UUID.randomUUID();

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(orderId, 2)))
				.andExpect(status().isCreated());

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(orderId, 3)))
				.andExpect(status().isConflict());

		assertEquals(1, countOrders(orderId));
	}

	@Test
	void createsOnlyOneOutboxEntryWhenDeliveryOrderIsReplayed() throws Exception {
		UUID orderId = UUID.randomUUID();
		String deliveryOrder = deliveryOrderJson(orderId);

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(deliveryOrder))
				.andExpect(status().isCreated());

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(deliveryOrder))
				.andExpect(status().isOk());

		assertEquals(1, countOrders(orderId));
		assertEquals(1, countOutboxEntries(orderId));
	}

	@Test
	void rollsBackOrderWhenDeliveryOutboxInsertFails() throws Exception {
		UUID orderId = UUID.randomUUID();
		installOutboxInsertFailure();

		try {
			ServletException failure = assertThrows(ServletException.class, () -> mockMvc.perform(
					post("/api/v1/orders")
							.contentType(MediaType.APPLICATION_JSON)
							.content(deliveryOrderJson(orderId))));

			assertTrue(failure.getMessage().contains("simulated delivery outbox failure"));
			assertEquals(0, countOrders(orderId));
			assertEquals(0, countOutboxEntries(orderId));
		} finally {
			removeOutboxInsertFailure();
		}
	}

	private void installOutboxInsertFailure() {
		jdbcTemplate.execute("""
				CREATE OR REPLACE FUNCTION fail_delivery_outbox_insert() RETURNS trigger
				LANGUAGE plpgsql AS $$
				BEGIN
					RAISE EXCEPTION 'simulated delivery outbox failure';
				END;
				$$
				""");
		jdbcTemplate.execute("""
				CREATE TRIGGER fail_delivery_outbox_insert_trigger
				BEFORE INSERT ON delivery_outbox
				FOR EACH ROW EXECUTE FUNCTION fail_delivery_outbox_insert()
				""");
	}

	private void removeOutboxInsertFailure() {
		jdbcTemplate.execute("DROP TRIGGER IF EXISTS fail_delivery_outbox_insert_trigger ON delivery_outbox");
		jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_delivery_outbox_insert()");
	}

	private int countOrders(UUID orderId) {
		return jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM orders WHERE order_id = ?",
				Integer.class,
				orderId);
	}

	private int countOutboxEntries(UUID orderId) {
		return jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM delivery_outbox WHERE order_id = ?",
				Integer.class,
				orderId);
	}

	private String orderJson(UUID orderId, int quantity) {
		return """
				{
				  "schemaVersion": 1,
				  "orderId": "%s",
				  "orderType": "IN_STORE",
				  "submittedAt": "2026-12-02T10:05:00Z",
				  "items": [{"productId": "coffee", "quantity": %d}]
				}
				""".formatted(orderId, quantity);
	}

	private String equivalentOrderJson(UUID orderId) {
		return """
				{"items":[{"quantity":2,"productId":"coffee"}],"submittedAt":"2026-12-02T10:05:00Z",
				 "orderType":"IN_STORE","orderId":"%s","schemaVersion":1}
				""".formatted(orderId);
	}

	private String deliveryOrderJson(UUID orderId) {
		return """
				{
				  "schemaVersion": 2,
				  "orderId": "%s",
				  "orderType": "IN_STORE",
				  "submittedAt": "2026-12-02T10:05:00Z",
				  "items": [{"productId": "coffee", "quantity": 1}],
				  "fulfillmentType": "DELIVERY",
				  "deliveryAddress": {
				    "city": "Novi Sad",
				    "streetName": "Nigrutinova",
				    "houseNumber": 1
				  }
				}
				""".formatted(orderId);
	}
}
