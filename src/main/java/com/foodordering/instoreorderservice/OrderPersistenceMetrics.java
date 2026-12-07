package com.foodordering.instoreorderservice;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

@Component
public class OrderPersistenceMetrics {

	static final String PERSISTENCE_COUNTER = "food_order_persistence";
	static final String PERSISTENCE_DURATION = "food_order_persistence_duration";

	private final MeterRegistry registry;

	public OrderPersistenceMetrics(MeterRegistry registry) {
		this.registry = registry;
	}

	public Timer.Sample startPersistence() {
		return Timer.start(registry);
	}

	public void recordPersistenceDuration(Timer.Sample persistence) {
		persistence.stop(Timer.builder(PERSISTENCE_DURATION)
				.tag("order_type", "in_store")
				.publishPercentileHistogram()
				.register(registry));
	}

	public void recordOutcome(Outcome outcome, FailureCategory failureCategory) {
		Counter.builder(PERSISTENCE_COUNTER)
				.tag("order_type", "in_store")
				.tag("outcome", outcome.label())
				.tag("failure_category", failureCategory.label())
				.register(registry)
				.increment();
	}

	public void recordOutcome(
			OrderSubmissionResult result, FailureCategory failureCategory) {
		Outcome outcome = switch (result) {
			case CREATED -> Outcome.CREATED;
			case EQUIVALENT_REPLAY -> Outcome.EQUIVALENT_REPLAY;
		};
		recordOutcome(outcome, failureCategory);
	}

	public enum Outcome {
		CREATED("created"),
		EQUIVALENT_REPLAY("equivalent_replay"),
		CONFLICT("conflict"),
		ERROR("error");

		private final String label;

		Outcome(String label) {
			this.label = label;
		}

		String label() {
			return label;
		}
	}

	public enum FailureCategory {
		NONE("none"),
		ORDER_ID_CONFLICT("order_id_conflict"),
		DATABASE("database");

		private final String label;

		FailureCategory(String label) {
			this.label = label;
		}

		String label() {
			return label;
		}
	}
}
