package com.foodordering.instoreorderservice;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DeliveryOutboxPublisher {

	private final JdbcTemplate jdbcTemplate;
	private final RabbitTemplate rabbitTemplate;
	private final String exchange;
	private final String routingKey;
	private final long confirmTimeoutMillis;

	public DeliveryOutboxPublisher(
			JdbcTemplate jdbcTemplate,
			RabbitTemplate rabbitTemplate,
			@Value("${delivery.outbox.exchange:delivery.events}") String exchange,
			@Value("${delivery.outbox.routing-key:delivery.requested.v1}") String routingKey,
			@Value("${delivery.outbox.confirm-timeout-millis:5000}") long confirmTimeoutMillis) {
		this.jdbcTemplate = jdbcTemplate;
		this.rabbitTemplate = rabbitTemplate;
		this.exchange = exchange;
		this.routingKey = routingKey;
		this.confirmTimeoutMillis = confirmTimeoutMillis;
	}

	@Scheduled(fixedDelayString = "${delivery.outbox.poll-delay-millis:1000}")
	@Transactional
	public void publishPending() {
		var rows = jdbcTemplate.query("""
				SELECT event_id, payload::text
				FROM delivery_outbox
				WHERE status = 'PENDING'
				ORDER BY created_at
				LIMIT 20
				FOR UPDATE SKIP LOCKED
				""",
				(resultSet, rowNumber) -> new OutboxRow(
						UUID.fromString(resultSet.getString("event_id")),
						resultSet.getString("payload")));

		for (OutboxRow row : rows) {
			CorrelationData correlationData = new CorrelationData(row.eventId().toString());
			MessageProperties properties = new MessageProperties();
			properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
			properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
			org.springframework.amqp.core.Message message =
					new org.springframework.amqp.core.Message(
							row.payload().getBytes(StandardCharsets.UTF_8),
							properties);
			rabbitTemplate.send(exchange, routingKey, message, correlationData);

			CorrelationData.Confirm confirm;
			try {
				confirm = correlationData.getFuture().get(confirmTimeoutMillis, TimeUnit.MILLISECONDS);
			} catch (TimeoutException exception) {
				throw new IllegalStateException("Timed out waiting for DeliveryRequested publisher confirm.", exception);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException("Interrupted waiting for DeliveryRequested publisher confirm.", exception);
			} catch (Exception exception) {
				throw new IllegalStateException("DeliveryRequested publisher confirm failed.", exception);
		}
			if (!confirm.isAck()) {
				throw new IllegalStateException("RabbitMQ negatively acknowledged DeliveryRequested.");
			}
			if (correlationData.getReturned() != null) {
				throw new IllegalStateException("RabbitMQ returned DeliveryRequested as unroutable.");
			}

			jdbcTemplate.update("""
					UPDATE delivery_outbox
					SET status = 'PUBLISHED', published_at = ?, attempts = attempts + 1
					WHERE event_id = ?
					""",
					OffsetDateTime.now(),
					row.eventId());
		}
	}

	private record OutboxRow(UUID eventId, String payload) {
	}
}
