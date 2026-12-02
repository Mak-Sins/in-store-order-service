package com.foodordering.instoreorderservice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.JsonNode;

@WebMvcTest(OrderController.class)
@Import(OrderRequestValidator.class)
class OrderControllerTests {

	private static final Path PLATFORM_CONTRACTS = platformContractsPath();

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private OrderSubmissionService submissionService;

	@BeforeAll
	static void requirePlatformContractFiles() {
		if (!Files.isRegularFile(PLATFORM_CONTRACTS.resolve("order-v1.schema.json"))
				|| !Files.isDirectory(PLATFORM_CONTRACTS.resolve("fixtures/valid"))
				|| !Files.isDirectory(PLATFORM_CONTRACTS.resolve("fixtures/invalid"))) {
			throw new IllegalStateException("Platform contract files were not found in " + PLATFORM_CONTRACTS
					+ "; set FOOD_ORDERING_PLATFORM_DIR to the food-ordering-platform checkout.");
		}
	}

	@Test
	void acceptsValidInStoreFixtureAndDelegatesSubmission() throws Exception {
		when(submissionService.submit(any(JsonNode.class))).thenReturn(OrderSubmissionResult.CREATED);

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(readFixture("fixtures/valid/in-store-order.json")))
				.andExpect(status().isCreated());

		verify(submissionService).submit(any(JsonNode.class));
	}

	@Test
	void rejectsOnlineFixtureBeforeDelegatingSubmission() throws Exception {
		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(readFixture("fixtures/valid/online-order.json")))
				.andExpect(status().isBadRequest());

		verifyNoInteractions(submissionService);
	}

	@Test
	void acceptsAdditionalPropertiesFromPlatformContract() throws Exception {
		when(submissionService.submit(any(JsonNode.class))).thenReturn(OrderSubmissionResult.CREATED);

		String order = readFixture("fixtures/valid/in-store-order.json")
				.replaceFirst("^\\{", "{\"clientMetadata\":{\"source\":\"kiosk\"},");

		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(order))
				.andExpect(status().isCreated());

		verify(submissionService).submit(any(JsonNode.class));
	}

	@Test
	void rejectsEveryInvalidPlatformFixtureBeforeDelegatingSubmission() throws Exception {
		List<Path> fixtures;
		try (Stream<Path> paths = Files.list(PLATFORM_CONTRACTS.resolve("fixtures/invalid"))) {
			fixtures = paths.filter(path -> path.getFileName().toString().endsWith(".json"))
					.sorted(Comparator.naturalOrder())
					.toList();
		}
		if (fixtures.isEmpty()) {
			throw new IllegalStateException("No invalid platform contract fixtures were found in "
					+ PLATFORM_CONTRACTS.resolve("fixtures/invalid"));
		}

		for (Path fixture : fixtures) {
			mockMvc.perform(post("/api/v1/orders")
					.contentType(MediaType.APPLICATION_JSON)
					.content(Files.readString(fixture)))
					.andExpect(status().isBadRequest());
		}

		verifyNoInteractions(submissionService);
	}

	@Test
	void rejectsMalformedJsonBeforeDelegatingSubmission() throws Exception {
		mockMvc.perform(post("/api/v1/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"schemaVersion\":"))
				.andExpect(status().isBadRequest());

		verifyNoInteractions(submissionService);
	}

	private String readFixture(String relativePath) throws IOException {
		return Files.readString(PLATFORM_CONTRACTS.resolve(relativePath));
	}

	private static Path platformContractsPath() {
		String platformDir = System.getenv().getOrDefault("FOOD_ORDERING_PLATFORM_DIR", "../food-ordering-platform");
		return Path.of(platformDir).toAbsolutePath().normalize().resolve("contracts");
	}
}
