package com.foodordering.instoreorderservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.annotation.Rollback;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
		"SPRING_DATASOURCE_URL=jdbc:tc:postgresql:17-alpine:///in_store_orders",
		"SPRING_DATASOURCE_USERNAME=test",
		"SPRING_DATASOURCE_PASSWORD=test",
		"spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver"
})
@AutoConfigureMockMvc
class OrderPersistenceIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MeterRegistry meterRegistry;

	@Autowired
	private ObjectMapper objectMapper;

	@Test
	@Transactional
	@Rollback
	void returnsOrderedRecentOrderSummariesCappedAtThirtyWithoutChangingOrderOrOutboxState() throws Exception {
		UUID firstTiedOrderId = UUID.fromString("00000000-0000-4000-8000-000000000001");
		UUID secondTiedOrderId = UUID.fromString("00000000-0000-4000-8000-000000000002");
		OffsetDateTime latestSubmittedAt = OffsetDateTime.parse("2100-01-01T00:00:00Z");
		List<UUID> expectedOrderIds = new ArrayList<>(List.of(firstTiedOrderId, secondTiedOrderId));

		insertPersistedOrder(
				firstTiedOrderId,
				latestSubmittedAt,
				recentOrderJson(
						firstTiedOrderId,
						latestSubmittedAt,
						"[{\"productId\":\"coffee\",\"quantity\":1},{\"productId\":\"tea\",\"quantity\":1}]",
						null));
		insertPersistedOrder(
				secondTiedOrderId,
				latestSubmittedAt,
				recentOrderJson(
						secondTiedOrderId,
						latestSubmittedAt,
						"[{\"productId\":\"pastry\",\"quantity\":1}]",
						"DELIVERY"));
		insertDeliveryOutboxEntry(secondTiedOrderId);

		for (int index = 0; index < 30; index++) {
			UUID orderId = index == 0
					? UUID.fromString("00000000-0000-4000-8000-000000000003")
					: UUID.randomUUID();
			OffsetDateTime submittedAt = latestSubmittedAt.minusMinutes(index + 1);
			String fulfillmentType = index == 0 ? "PICKUP" : null;
			insertPersistedOrder(
					orderId,
					submittedAt,
					recentOrderJson(orderId, submittedAt, "[{\"productId\":\"product-" + index
							+ "\",\"quantity\":1}]", fulfillmentType));
			if (index < 28) {
				expectedOrderIds.add(orderId);
			}
		}

		List<PersistedOrderState> orderStateBeforeRequest = readPersistedOrderState();
		List<DeliveryOutboxState> outboxStateBeforeRequest = readDeliveryOutboxState();
		MvcResult response = mockMvc.perform(get("/api/v1/orders/recent"))
				.andExpect(status().isOk())
				.andReturn();
		String responseBody = response.getResponse().getContentAsString();
		List<RecentOrderSummary> summaries = objectMapper.readValue(
				responseBody,
				new TypeReference<>() {});

		assertEquals(30, summaries.size());
		assertEquals(expectedOrderIds, summaries.stream().map(RecentOrderSummary::orderId).toList());
		assertEquals(List.of("coffee", "tea"), summaries.get(0).productIds());
		assertNull(summaries.get(0).fulfillmentType());
		assertNull(summaries.get(0).city());
		assertEquals("DELIVERY", summaries.get(1).fulfillmentType());
		assertEquals("Novi Sad", summaries.get(1).city());
		assertEquals("PICKUP", summaries.get(2).fulfillmentType());
		assertNull(summaries.get(2).city());
		assertNull(summaries.get(3).fulfillmentType());
		assertNull(summaries.get(3).city());
		assertFalse(responseBody.contains("\"payload\""));
		assertFalse(responseBody.contains("\"payload_sha256\""));
		assertEquals(orderStateBeforeRequest, readPersistedOrderState());
		assertEquals(outboxStateBeforeRequest, readDeliveryOutboxState());
	}

	@Test
	void commitsNewOrderBeforeReturningCreated() throws Exception {
		UUID orderId = UUID.randomUUID();

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(orderId, 2)))
				.andExpect(status().isCreated());

		assertEquals(1, countOrders(orderId));
	}

	@Test
	void returnsOkForEquivalentPayloadWithDifferentKeyOrderAndWhitespace() throws Exception {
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
	void returnsConflictForDifferentContentWithExistingOrderId() throws Exception {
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
	void recordsCreatedReplayAndConflictPersistenceOutcomes() throws Exception {
		UUID orderId = UUID.randomUUID();
		double createdBefore = persistenceOutcome(
				OrderPersistenceMetrics.Outcome.CREATED,
				OrderPersistenceMetrics.FailureCategory.NONE);
		double replayBefore = persistenceOutcome(
				OrderPersistenceMetrics.Outcome.EQUIVALENT_REPLAY,
				OrderPersistenceMetrics.FailureCategory.NONE);
		double conflictBefore = persistenceOutcome(
				OrderPersistenceMetrics.Outcome.CONFLICT,
				OrderPersistenceMetrics.FailureCategory.ORDER_ID_CONFLICT);
		long durationBefore = persistenceAttemptCount();

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(orderId, 2)))
				.andExpect(status().isCreated());

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(equivalentOrderJson(orderId)))
				.andExpect(status().isOk());

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(orderId, 3)))
				.andExpect(status().isConflict());

		assertEquals(createdBefore + 1, persistenceOutcome(
				OrderPersistenceMetrics.Outcome.CREATED,
				OrderPersistenceMetrics.FailureCategory.NONE));
		assertEquals(replayBefore + 1, persistenceOutcome(
				OrderPersistenceMetrics.Outcome.EQUIVALENT_REPLAY,
				OrderPersistenceMetrics.FailureCategory.NONE));
		assertEquals(conflictBefore + 1, persistenceOutcome(
				OrderPersistenceMetrics.Outcome.CONFLICT,
				OrderPersistenceMetrics.FailureCategory.ORDER_ID_CONFLICT));
		assertEquals(durationBefore + 3, persistenceAttemptCount());
		assertEquals(1, countOrders(orderId));
	}

	@Test
	void preservesArrayOrderWhenComparingPayloads() throws Exception {
		UUID orderId = UUID.randomUUID();
		String firstOrder = orderJsonWithItems(orderId,
				"[{\"productId\":\"coffee\",\"quantity\":1},{\"productId\":\"tea\",\"quantity\":1}]");
		String reorderedItems = orderJsonWithItems(orderId,
				"[{\"productId\":\"tea\",\"quantity\":1},{\"productId\":\"coffee\",\"quantity\":1}]");

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(firstOrder))
				.andExpect(status().isCreated());

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(reorderedItems))
				.andExpect(status().isConflict());

		assertEquals(1, countOrders(orderId));
	}

	@Test
	void resolvesConcurrentEquivalentSubmissionsWithoutServerErrors() throws Exception {
		UUID orderId = UUID.randomUUID();
		installInsertDelay();

		try {
			List<Integer> responseStatuses = submitConcurrently(
					orderJson(orderId, 2),
					orderJson(orderId, 2));

			assertEquals(1, responseStatuses.stream().filter(status -> status == 201).count());
			assertEquals(1, responseStatuses.stream().filter(status -> status == 200).count());
			assertEquals(1, countOrders(orderId));
		} finally {
			removeInsertDelay();
		}
	}

	@Test
	void resolvesConcurrentConflictingSubmissionsWithoutServerErrors() throws Exception {
		UUID orderId = UUID.randomUUID();
		installInsertDelay();

		try {
			List<Integer> responseStatuses = submitConcurrently(
					orderJson(orderId, 2),
					orderJson(orderId, 3));

			assertEquals(1, responseStatuses.stream().filter(status -> status == 201).count());
			assertEquals(1, responseStatuses.stream().filter(status -> status == 409).count());
			assertTrue(responseStatuses.stream().allMatch(status -> status == 201 || status == 409));
			assertEquals(1, countOrders(orderId));
		} finally {
			removeInsertDelay();
		}
	}

	@Test
	void invalidRequestsDoNotCreateRows() throws Exception {
		UUID invalidQuantityOrderId = UUID.randomUUID();
		UUID onlineOrderId = UUID.randomUUID();
		UUID unsupportedVersionOrderId = UUID.randomUUID();

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(invalidQuantityOrderId, 0)))
				.andExpect(status().isBadRequest());

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(onlineOrderId, 1).replace("\"IN_STORE\"", "\"ONLINE\"")))
				.andExpect(status().isBadRequest());

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(orderJson(unsupportedVersionOrderId, 1)
						.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")))
				.andExpect(status().isBadRequest());

		assertEquals(0, countOrders(invalidQuantityOrderId));
		assertEquals(0, countOrders(onlineOrderId));
		assertEquals(0, countOrders(unsupportedVersionOrderId));
	}

	private int countOrders(UUID orderId) {
		return jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM orders WHERE order_id = ?",
				Integer.class,
				orderId);
	}

	private void insertPersistedOrder(UUID orderId, OffsetDateTime submittedAt, String payload) {
		jdbcTemplate.update("""
				INSERT INTO orders (order_id, order_type, submitted_at, payload, payload_sha256)
				VALUES (?, 'IN_STORE', ?, CAST(? AS JSONB), ?)
				""",
				orderId,
				submittedAt,
				payload,
				"a".repeat(64));
	}

	private void insertDeliveryOutboxEntry(UUID orderId) {
		jdbcTemplate.update("""
				INSERT INTO delivery_outbox (event_id, order_id, payload)
				VALUES (?, ?, CAST(? AS JSONB))
				""",
				UUID.randomUUID(),
				orderId,
				"{\"eventType\":\"DeliveryRequested\",\"orderId\":\"" + orderId + "\"}");
	}

	private String recentOrderJson(
			UUID orderId,
			OffsetDateTime submittedAt,
			String itemsJson,
			String fulfillmentType) {
		int schemaVersion = fulfillmentType == null ? 1 : 2;
		String fulfillmentProperty = fulfillmentType == null
				? ""
				: ",\"fulfillmentType\":\"" + fulfillmentType + "\"";
		String deliveryAddressProperty = "DELIVERY".equals(fulfillmentType)
				? ",\"deliveryAddress\":{\"city\":\"Novi Sad\",\"streetName\":\"Nigrutinova\",\"houseNumber\":1}"
				: "";
		return """
				{
				  "schemaVersion": %d,
				  "orderId": "%s",
				  "orderType": "IN_STORE",
				  "submittedAt": "%s",
				  "items": %s%s%s
				}
				""".formatted(
				schemaVersion,
				orderId,
				submittedAt,
				itemsJson,
				fulfillmentProperty,
				deliveryAddressProperty);
	}

	private List<PersistedOrderState> readPersistedOrderState() {
		return jdbcTemplate.query("""
				SELECT order_id, order_type, submitted_at, payload::text AS payload_json,
					payload_sha256, created_at
				FROM orders
				ORDER BY order_id
				""",
				(resultSet, rowNumber) -> new PersistedOrderState(
						resultSet.getObject("order_id", UUID.class),
						resultSet.getString("order_type"),
						resultSet.getObject("submitted_at", OffsetDateTime.class),
						resultSet.getString("payload_json"),
						resultSet.getString("payload_sha256"),
						resultSet.getObject("created_at", OffsetDateTime.class)));
	}

	private List<DeliveryOutboxState> readDeliveryOutboxState() {
		return jdbcTemplate.query("""
				SELECT event_id, order_id, payload::text AS payload_json,
					status, attempts, created_at, published_at
				FROM delivery_outbox
				ORDER BY order_id
				""",
				(resultSet, rowNumber) -> new DeliveryOutboxState(
						resultSet.getObject("event_id", UUID.class),
						resultSet.getObject("order_id", UUID.class),
						resultSet.getString("payload_json"),
						resultSet.getString("status"),
						resultSet.getInt("attempts"),
						resultSet.getObject("created_at", OffsetDateTime.class),
						resultSet.getObject("published_at", OffsetDateTime.class)));
	}

	private record PersistedOrderState(
			UUID orderId,
			String orderType,
			OffsetDateTime submittedAt,
			String payload,
			String payloadSha256,
			OffsetDateTime createdAt) {
	}

	private record DeliveryOutboxState(
			UUID eventId,
			UUID orderId,
			String payload,
			String status,
			int attempts,
			OffsetDateTime createdAt,
			OffsetDateTime publishedAt) {
	}

	private double persistenceOutcome(
			OrderPersistenceMetrics.Outcome outcome,
			OrderPersistenceMetrics.FailureCategory failureCategory) {
		Counter counter = meterRegistry.find(OrderPersistenceMetrics.PERSISTENCE_COUNTER)
				.tags(
						"order_type", "in_store",
						"outcome", outcome.label(),
						"failure_category", failureCategory.label())
				.counter();
		return counter == null ? 0 : counter.count();
	}

	private long persistenceAttemptCount() {
		Timer timer = meterRegistry.find(OrderPersistenceMetrics.PERSISTENCE_DURATION)
				.tag("order_type", "in_store")
				.timer();
		return timer == null ? 0 : timer.count();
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

			if (!ready.await(10, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Concurrent order requests did not become ready.");
			}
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

	private void installInsertDelay() {
		jdbcTemplate.execute("DROP TRIGGER IF EXISTS delay_in_store_order_insert_trigger ON orders");
		jdbcTemplate.execute("""
				CREATE OR REPLACE FUNCTION delay_in_store_order_insert() RETURNS trigger
				LANGUAGE plpgsql AS $$
				BEGIN
					PERFORM pg_sleep(0.5);
					RETURN NEW;
				END;
				$$
				""");
		jdbcTemplate.execute("""
				CREATE TRIGGER delay_in_store_order_insert_trigger
				BEFORE INSERT ON orders
				FOR EACH ROW EXECUTE FUNCTION delay_in_store_order_insert()
				""");
	}

	private void removeInsertDelay() {
		jdbcTemplate.execute("DROP TRIGGER IF EXISTS delay_in_store_order_insert_trigger ON orders");
		jdbcTemplate.execute("DROP FUNCTION IF EXISTS delay_in_store_order_insert()");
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

	private String orderJsonWithItems(UUID orderId, String itemsJson) {
		return """
				{
				  "schemaVersion": 1,
				  "orderId": "%s",
				  "orderType": "IN_STORE",
				  "submittedAt": "2026-12-02T10:05:00Z",
				  "items": %s
				}
				""".formatted(orderId, itemsJson);
	}

	private String equivalentOrderJson(UUID orderId) {
		return """
				{"items":[{"quantity":2,"productId":"coffee"}],"submittedAt":"2026-12-02T10:05:00Z",
				 "orderType":"IN_STORE","orderId":"%s","schemaVersion":1}
				""".formatted(orderId);
	}
}
