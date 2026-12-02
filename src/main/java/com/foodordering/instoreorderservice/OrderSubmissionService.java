package com.foodordering.instoreorderservice;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

@Service
public class OrderSubmissionService {

	public void submit(JsonNode order) {
		throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
				"Order persistence is not available yet.");
	}
}
