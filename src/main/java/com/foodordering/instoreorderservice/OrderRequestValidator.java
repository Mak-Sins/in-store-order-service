package com.foodordering.instoreorderservice;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;

@Component
public class OrderRequestValidator {

	private static final Pattern UUID_PATTERN = Pattern.compile(
			"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

	public Optional<String> validateInStoreOrder(JsonNode order) {
		if (!order.isObject()) {
			return Optional.of("Order must be a JSON object.");
		}
		if (!order.has("schemaVersion") || !order.get("schemaVersion").isNumber()) {
			return Optional.of("schemaVersion must be 1 or 2.");
		}
		BigDecimal schemaVersion = order.get("schemaVersion").decimalValue();
		if (schemaVersion.compareTo(BigDecimal.ONE) != 0
				&& schemaVersion.compareTo(BigDecimal.valueOf(2)) != 0) {
			return Optional.of("schemaVersion must be 1 or 2.");
		}

		JsonNode orderId = order.get("orderId");
		if (orderId == null || !orderId.isString() || !UUID_PATTERN.matcher(orderId.stringValue()).matches()) {
			return Optional.of("orderId must be a UUID.");
		}

		JsonNode orderType = order.get("orderType");
		if (orderType == null || !orderType.isString()
				|| !("ONLINE".equals(orderType.stringValue()) || "IN_STORE".equals(orderType.stringValue()))) {
			return Optional.of("orderType must be ONLINE or IN_STORE.");
		}
		if (!"IN_STORE".equals(orderType.stringValue())) {
			return Optional.of("orderType must be IN_STORE.");
		}

		JsonNode submittedAt = order.get("submittedAt");
		if (submittedAt == null || !submittedAt.isString() || !isDateTime(submittedAt.stringValue())) {
			return Optional.of("submittedAt must be an RFC 3339 date-time.");
		}

		JsonNode items = order.get("items");
		if (items == null || !items.isArray() || items.size() == 0) {
			return Optional.of("items must be a non-empty array.");
		}
		for (JsonNode item : items) {
			if (!item.isObject()) {
				return Optional.of("Each item must be a JSON object.");
			}
			JsonNode productId = item.get("productId");
			if (productId == null || !productId.isString() || productId.stringValue().isEmpty()) {
				return Optional.of("Each item must have a non-empty productId.");
			}
			JsonNode quantity = item.get("quantity");
			if (quantity == null || !quantity.isNumber() || !isInteger(quantity)
					|| quantity.decimalValue().compareTo(BigDecimal.ONE) < 0) {
				return Optional.of("Each item must have an integer quantity of at least 1.");
			}
		}

		if (schemaVersion.compareTo(BigDecimal.valueOf(2)) == 0) {
			JsonNode fulfillmentType = order.get("fulfillmentType");
			if (fulfillmentType == null || !fulfillmentType.isString()
					|| !(fulfillmentType.stringValue().equals("DELIVERY")
					|| fulfillmentType.stringValue().equals("PICKUP"))) {
				return Optional.of("fulfillmentType must be DELIVERY or PICKUP.");
			}
			if ("DELIVERY".equals(fulfillmentType.stringValue())) {
				Optional<String> addressError = validateDeliveryAddress(order.get("deliveryAddress"));
				if (addressError.isPresent()) {
					return addressError;
				}
			}
		}

		return Optional.empty();
	}

	private Optional<String> validateDeliveryAddress(JsonNode address) {
		if (address == null || !address.isObject()) {
			return Optional.of("deliveryAddress is required for DELIVERY orders.");
		}
		JsonNode city = address.get("city");
		if (city == null || !city.isString()
				|| !city.stringValue().matches("Beograd|Novi Sad|Niš|Kragujevac|Subotica")) {
			return Optional.of("deliveryAddress.city is unsupported.");
		}
		JsonNode streetName = address.get("streetName");
		if (streetName == null || !streetName.isString()
				|| !streetName.stringValue().matches(
						"Nigrutinova|Moskrijeva|Mikrijeva|Teslina|Ajnštajnova|Duleta Pacova|"
								+ "Maksimova|Babina|Dedina|Ćalova|Kevina|Kevina Pantera|Lebronova")) {
			return Optional.of("deliveryAddress.streetName is unsupported.");
		}
		JsonNode houseNumber = address.get("houseNumber");
		if (houseNumber == null || !houseNumber.isNumber() || !isInteger(houseNumber)
				|| houseNumber.decimalValue().compareTo(BigDecimal.ONE) < 0
				|| houseNumber.decimalValue().compareTo(BigDecimal.valueOf(50)) > 0) {
			return Optional.of("deliveryAddress.houseNumber must be an integer from 1 through 50.");
		}
		if (address.size() != 3) {
			return Optional.of("deliveryAddress contains unexpected fields.");
		}
		return Optional.empty();
	}

	private boolean isDateTime(String value) {
		try {
			OffsetDateTime.parse(value);
			return true;
		} catch (DateTimeParseException exception) {
			return false;
		}
	}

	private boolean isInteger(JsonNode value) {
		return value.decimalValue().stripTrailingZeros().scale() <= 0;
	}
}
