package com.foodordering.instoreorderservice;

import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

	private final OrderRequestValidator validator;
	private final OrderSubmissionService submissionService;
	private final RecentOrderQueryService recentOrderQueryService;

	public OrderController(
			OrderRequestValidator validator,
			OrderSubmissionService submissionService,
			RecentOrderQueryService recentOrderQueryService) {
		this.validator = validator;
		this.submissionService = submissionService;
		this.recentOrderQueryService = recentOrderQueryService;
	}

	@GetMapping("/recent")
	public List<RecentOrderSummary> recentOrders() {
		return recentOrderQueryService.findRecentOrders();
	}

	@PostMapping
	public ResponseEntity<Void> submit(@RequestBody JsonNode order) {
		Optional<String> validationError = validator.validateInStoreOrder(order);
		if (validationError.isPresent()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, validationError.get());
		}

		HttpStatus status = switch (submissionService.submit(order)) {
			case CREATED -> HttpStatus.CREATED;
			case EQUIVALENT_REPLAY -> HttpStatus.OK;
		};
		return ResponseEntity.status(status).build();
	}
}
