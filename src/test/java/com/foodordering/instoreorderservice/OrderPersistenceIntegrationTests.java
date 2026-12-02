package com.foodordering.instoreorderservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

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
