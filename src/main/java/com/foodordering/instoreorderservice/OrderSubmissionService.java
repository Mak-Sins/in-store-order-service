package com.foodordering.instoreorderservice;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.postgresql.util.PSQLException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

@Service
public class OrderSubmissionService {

	private final JdbcTemplate jdbcTemplate;
	private final CanonicalPayloadHasher payloadHasher;
	private final TransactionTemplate transactionTemplate;

	public OrderSubmissionService(
			JdbcTemplate jdbcTemplate,
			CanonicalPayloadHasher payloadHasher,
			PlatformTransactionManager transactionManager) {
		this.jdbcTemplate = jdbcTemplate;
		this.payloadHasher = payloadHasher;
		this.transactionTemplate = new TransactionTemplate(transactionManager);
	}

	public OrderSubmissionResult submit(JsonNode order) {
		UUID orderId = UUID.fromString(order.get("orderId").stringValue());
		String payloadHash = payloadHasher.hash(order);

		try {
			return transactionTemplate.execute(
					status -> submitWithinTransaction(order, orderId, payloadHash));
		} catch (DuplicateKeyException exception) {
			if (!isOrderIdUniqueViolation(exception)) {
				throw exception;
			}

			return transactionTemplate.execute(
					status -> resolveConcurrentSubmission(orderId, payloadHash, exception));
		}
	}

	private OrderSubmissionResult submitWithinTransaction(JsonNode order, UUID orderId, String payloadHash) {
		Optional<OrderSubmissionResult> existingResult = findExistingResult(orderId, payloadHash);
		if (existingResult.isPresent()) {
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

		return OrderSubmissionResult.CREATED;
	}

	private OrderSubmissionResult resolveConcurrentSubmission(
			UUID orderId,
			String payloadHash,
			DuplicateKeyException originalException) {
		return findExistingResult(orderId, payloadHash).orElseThrow(() -> originalException);
	}

	private Optional<OrderSubmissionResult> findExistingResult(UUID orderId, String payloadHash) {
		List<String> existingHashes = jdbcTemplate.query(
				"SELECT payload_sha256 FROM orders WHERE order_id = ?",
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
