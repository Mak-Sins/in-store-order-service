package com.foodordering.instoreorderservice;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RecentOrderSummary(
		UUID orderId,
		String orderType,
		OffsetDateTime submittedAt,
		List<String> productIds,
		String fulfillmentType,
		String city) {
}
