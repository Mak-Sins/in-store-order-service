package com.foodordering.instoreorderservice;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Timer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;

class OrderPersistenceMetricsTests {

	@Test
	void exportsDashboardMetricNamesAndHistogramBuckets() {
		PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
		try {
			OrderPersistenceMetrics metrics = new OrderPersistenceMetrics(registry);
			Timer.Sample persistence = metrics.startPersistence();
			metrics.recordPersistenceDuration(persistence);
			metrics.recordOutcome(
					OrderPersistenceMetrics.Outcome.EQUIVALENT_REPLAY,
					OrderPersistenceMetrics.FailureCategory.NONE);

			String scrape = registry.scrape();

			assertThat(scrape)
					.contains("food_order_persistence_total")
					.contains("food_order_persistence_duration_seconds_bucket")
					.contains("order_type=\"in_store\"")
					.contains("outcome=\"equivalent_replay\"")
					.contains("failure_category=\"none\"");
		} finally {
			registry.close();
		}
	}
}
