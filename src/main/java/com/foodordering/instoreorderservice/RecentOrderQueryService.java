package com.foodordering.instoreorderservice;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecentOrderQueryService {

	private final JdbcTemplate jdbcTemplate;

	public RecentOrderQueryService(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Transactional(readOnly = true)
	public List<RecentOrderSummary> findRecentOrders() {
		return jdbcTemplate.query("""
				SELECT
					order_id,
					order_type,
					submitted_at,
					payload ->> 'fulfillmentType' AS fulfillment_type,
					NULLIF(payload #>> '{deliveryAddress,city}', '') AS city,
					ARRAY(
						SELECT order_item.item ->> 'productId'
						FROM jsonb_array_elements(payload -> 'items')
							WITH ORDINALITY AS order_item(item, ordinality)
						ORDER BY order_item.ordinality
					) AS product_ids
				FROM orders
				ORDER BY submitted_at DESC, order_id ASC
				LIMIT 30
				""",
				(resultSet, rowNumber) -> mapRecentOrder(resultSet));
	}

	private RecentOrderSummary mapRecentOrder(ResultSet resultSet) throws SQLException {
		return new RecentOrderSummary(
				resultSet.getObject("order_id", UUID.class),
				resultSet.getString("order_type"),
				resultSet.getObject("submitted_at", OffsetDateTime.class),
				readProductIds(resultSet),
				resultSet.getString("fulfillment_type"),
				resultSet.getString("city"));
	}

	private List<String> readProductIds(ResultSet resultSet) throws SQLException {
		Array productIds = resultSet.getArray("product_ids");
		if (productIds == null) {
			throw new SQLException("Recent-order query returned null product IDs.");
		}

		try {
			return Arrays.stream((Object[]) productIds.getArray())
					.map(String.class::cast)
					.toList();
		} finally {
			productIds.free();
		}
	}
}
