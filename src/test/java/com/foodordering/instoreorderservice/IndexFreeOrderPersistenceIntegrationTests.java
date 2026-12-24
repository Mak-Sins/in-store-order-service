package com.foodordering.instoreorderservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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

	@Test
	void serializesConcurrentEquivalentDeliverySubmissions() throws Exception {
		UUID orderId = UUID.randomUUID();
		installOrderInsertDelay();

		try {
			List<Integer> responseStatuses = submitConcurrently(
					deliveryOrderJson(orderId, 1),
					deliveryOrderJson(orderId, 1));

			assertEquals(1, responseStatuses.stream().filter(status -> status == 201).count());
			assertEquals(1, responseStatuses.stream().filter(status -> status == 200).count());
			assertTrue(responseStatuses.stream().allMatch(status -> status == 201 || status == 200));
			assertEquals(1, countOrders(orderId));
			assertEquals(1, countOutboxEntries(orderId));
		} finally {
			removeOrderInsertDelay();
		}
	}

	@Test
	void serializesConcurrentConflictingDeliverySubmissions() throws Exception {
		UUID orderId = UUID.randomUUID();
		installOrderInsertDelay();

		try {
			List<Integer> responseStatuses = submitConcurrently(
					deliveryOrderJson(orderId, 1),
					deliveryOrderJson(orderId, 2));

			assertEquals(1, responseStatuses.stream().filter(status -> status == 201).count());
			assertEquals(1, responseStatuses.stream().filter(status -> status == 409).count());
			assertTrue(responseStatuses.stream().allMatch(status -> status == 201 || status == 409));
			assertEquals(1, countOrders(orderId));
			assertEquals(1, countOutboxEntries(orderId));
		} finally {
			removeOrderInsertDelay();
		}
	}

	private List<Integer> submitConcurrently(String... orderJsonBodies) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(orderJsonBodies.length);
		CountDownLatch ready = new CountDownLatch(orderJsonBodies.length);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<Integer>> responses = new ArrayList<>();
			for (String body : orderJsonBodies) {
				responses.add(executor.submit(() -> {
					ready.countDown();
					start.await();
					return mockMvc.perform(post("/api/v1/orders")
							.contentType(MediaType.APPLICATION_JSON)
							.content(body))
							.andReturn()
							.getResponse()
							.getStatus();
				}));
			}

			assertTrue(ready.await(10, TimeUnit.SECONDS), "Concurrent submissions did not become ready.");
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> response : responses) {
				statuses.add(response.get(30, TimeUnit.SECONDS));
			}
			return statuses;
		} finally {
			start.countDown();
			executor.shutdownNow();
		}
	}

	private void installOrderInsertDelay() {
		jdbcTemplate.execute("""
				CREATE OR REPLACE FUNCTION delay_index_free_order_insert() RETURNS trigger
				LANGUAGE plpgsql AS $$
				BEGIN
					PERFORM pg_sleep(0.5);
					RETURN NEW;
				END;
				$$
				""");
		jdbcTemplate.execute("""
				CREATE TRIGGER delay_index_free_order_insert_trigger
				BEFORE INSERT ON orders
				FOR EACH ROW EXECUTE FUNCTION delay_index_free_order_insert()
				""");
	}

	private void removeOrderInsertDelay() {
		jdbcTemplate.execute("DROP TRIGGER IF EXISTS delay_index_free_order_insert_trigger ON orders");
		jdbcTemplate.execute("DROP FUNCTION IF EXISTS delay_index_free_order_insert()");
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
		return deliveryOrderJson(orderId, 1);
	}

	private String deliveryOrderJson(UUID orderId, int quantity) {
		return """
				{
				  "schemaVersion": 2,
				  "orderId": "%s",
				  "orderType": "IN_STORE",
				  "submittedAt": "2026-12-02T10:05:00Z",
				  "items": [{"productId": "coffee", "quantity": %d}],
				  "fulfillmentType": "DELIVERY",
				  "deliveryAddress": {
				    "city": "Novi Sad",
				    "streetName": "Nigrutinova",
				    "houseNumber": 1
				  }
				}
				""".formatted(orderId, quantity);
	}
}
