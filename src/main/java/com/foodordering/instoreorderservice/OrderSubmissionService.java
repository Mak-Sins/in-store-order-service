package com.foodordering.instoreorderservice;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Service
public class OrderSubmissionService {

	private final JdbcTemplate jdbcTemplate;
	private final CanonicalPayloadHasher payloadHasher;
	private final TransactionTemplate transactionTemplate;
	private final OrderPersistenceMetrics metrics;
	private final boolean noIndexPersistence;

	public OrderSubmissionService(
			JdbcTemplate jdbcTemplate,
			CanonicalPayloadHasher payloadHasher,
			PlatformTransactionManager transactionManager,
			OrderPersistenceMetrics metrics,
			@Value("${order.persistence.no-index:false}") boolean noIndexPersistence) {
		this.jdbcTemplate = jdbcTemplate;
		this.payloadHasher = payloadHasher;
		this.transactionTemplate = new TransactionTemplate(transactionManager);
		this.metrics = metrics;
		this.noIndexPersistence = noIndexPersistence;
	}

	public OrderSubmissionResult submit(JsonNode order) {
		UUID orderId = UUID.fromString(order.get("orderId").stringValue());
		String payloadHash = payloadHasher.hash(order);
		var persistence = metrics.startPersistence();

		try {
			OrderSubmissionResult result;
			try {
				result = transactionTemplate.execute(
						status -> submitWithinTransaction(order, orderId, payloadHash));
			} catch (DuplicateKeyException exception) {
				if (!isOrderIdUniqueViolation(exception)) {
					throw exception;
				}

				result = transactionTemplate.execute(
						status -> resolveConcurrentSubmission(orderId, payloadHash, exception));
			}

			metrics.recordOutcome(result, OrderPersistenceMetrics.FailureCategory.NONE);
			return result;
		} catch (ResponseStatusException exception) {
			metrics.recordOutcome(
					OrderPersistenceMetrics.Outcome.CONFLICT,
					OrderPersistenceMetrics.FailureCategory.ORDER_ID_CONFLICT);
			throw exception;
		} catch (DataAccessException exception) {
			metrics.recordOutcome(
					OrderPersistenceMetrics.Outcome.ERROR,
					OrderPersistenceMetrics.FailureCategory.DATABASE);
			throw exception;
		} finally {
			metrics.recordPersistenceDuration(persistence);
		}
	}

	private OrderSubmissionResult submitWithinTransaction(JsonNode order, UUID orderId, String payloadHash) {
		lockOrderIdentity(orderId);
		Optional<OrderSubmissionResult> existingResult = findExistingResult(orderId, payloadHash);
		if (existingResult.isPresent()) {
			if (isV2Delivery(order)) {
				ensureDeliveryOutbox(order, orderId);
			}
			return existingResult.get();
		}

		jdbcTemplate.update("""
				INSERT INTO orders (order_id, order_type, submitted_at, payload, payload_sha256)
				VALUES (?, ?, ?, CAST(? AS JSONB), ?)
				""",
				orderId,
				order.get("orderType").stringValue(),
				OffsetDateTime.parse(order.get("submittedAt").stringValue()),
				order.toString(),
				payloadHash);

		if (isV2Delivery(order)) {
			ensureDeliveryOutbox(order, orderId);
		}

		return OrderSubmissionResult.CREATED;
	}

	private void lockOrderIdentity(UUID orderId) {
		if (!noIndexPersistence) {
			return;
		}

		jdbcTemplate.query(
				"SELECT pg_advisory_xact_lock(hashtextextended(CAST(? AS TEXT), 0))",
				resultSet -> {
				},
				orderId.toString());
	}

	private boolean isV2Delivery(JsonNode order) {
		JsonNode version = order.get("schemaVersion");
		JsonNode fulfillment = order.get("fulfillmentType");
		return version != null && version.isNumber()
				&& version.decimalValue().compareTo(java.math.BigDecimal.valueOf(2)) == 0
				&& fulfillment != null && fulfillment.isString()
				&& "DELIVERY".equals(fulfillment.stringValue());
	}

	private void ensureDeliveryOutbox(JsonNode order, UUID orderId) {
		UUID eventId = UUID.nameUUIDFromBytes(
				("delivery-requested-v1:" + orderId).getBytes(StandardCharsets.UTF_8));
		if (noIndexPersistence) {
			if (!jdbcTemplate.queryForList(
					"SELECT 1 FROM delivery_outbox WHERE order_id = ? FOR UPDATE",
					Integer.class,
					orderId).isEmpty()) {
				return;
			}
		} else if (jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM delivery_outbox WHERE order_id = ?",
				Integer.class,
				orderId) > 0) {
			return;
		}

		JsonNode deliveryAddress = order.get("deliveryAddress");
		ObjectNode address = JsonNodeFactory.instance.objectNode();
		address.put("city", deliveryAddress.get("city").stringValue());
		address.put("streetName", deliveryAddress.get("streetName").stringValue());
		address.put("houseNumber", deliveryAddress.get("houseNumber").intValue());
		ObjectNode event = JsonNodeFactory.instance.objectNode();
		event.put("eventVersion", 1);
		event.put("eventId", eventId.toString());
		event.put("eventType", "DeliveryRequested");
		event.put("orderId", orderId.toString());
		event.put("requestedAt", order.get("submittedAt").stringValue());
		event.set("deliveryAddress", address);

		String insertSql = """
				INSERT INTO delivery_outbox (event_id, order_id, payload)
				VALUES (?, ?, CAST(? AS JSONB))
				""";
		if (noIndexPersistence) {
			jdbcTemplate.update(insertSql, eventId, orderId, event.toString());
			return;
		}

		jdbcTemplate.update(insertSql + "ON CONFLICT (order_id) DO NOTHING",
				eventId,
				orderId,
				event.toString());
	}

	private OrderSubmissionResult resolveConcurrentSubmission(
			UUID orderId,
			String payloadHash,
			DuplicateKeyException originalException) {
		return findExistingResult(orderId, payloadHash).orElseThrow(() -> originalException);
	}

	private Optional<OrderSubmissionResult> findExistingResult(UUID orderId, String payloadHash) {
		String selectExistingOrder = "SELECT payload_sha256 FROM orders WHERE order_id = ?";
		if (noIndexPersistence) {
			selectExistingOrder += " FOR UPDATE";
		}
		List<String> existingHashes = jdbcTemplate.query(
				selectExistingOrder,
				(resultSet, rowNumber) -> resultSet.getString("payload_sha256"),
				orderId);
		if (existingHashes.isEmpty()) {
			return Optional.empty();
		}
		if (payloadHash.equals(existingHashes.get(0))) {
			return Optional.of(OrderSubmissionResult.EQUIVALENT_REPLAY);
		}
		throw new ResponseStatusException(HttpStatus.CONFLICT,
				"orderId is already associated with different order content.");
	}

	private boolean isOrderIdUniqueViolation(DuplicateKeyException exception) {
		Throwable cause = exception;
		while (cause != null) {
			if (cause instanceof PSQLException postgresException) {
				var serverError = postgresException.getServerErrorMessage();
				return "23505".equals(postgresException.getSQLState())
						&& serverError != null
						&& "uq_orders_order_id".equals(serverError.getConstraint());
			}
			cause = cause.getCause();
		}
		return false;
	}
}
