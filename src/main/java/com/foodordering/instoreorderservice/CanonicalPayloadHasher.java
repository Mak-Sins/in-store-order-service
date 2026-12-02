package com.foodordering.instoreorderservice;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class CanonicalPayloadHasher {

	public String hash(JsonNode payload) {
		byte[] canonicalJson = canonicalize(payload).toString().getBytes(StandardCharsets.UTF_8);
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonicalJson);
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable.", exception);
		}
	}

	private JsonNode canonicalize(JsonNode node) {
		if (node.isObject()) {
			ObjectNode sortedObject = JsonNodeFactory.instance.objectNode();
			node.properties().stream()
					.sorted(Map.Entry.comparingByKey())
					.forEach(property -> sortedObject.set(property.getKey(), canonicalize(property.getValue())));
			return sortedObject;
		}
		if (node.isArray()) {
			ArrayNode orderedArray = JsonNodeFactory.instance.arrayNode();
			node.forEach(value -> orderedArray.add(canonicalize(value)));
			return orderedArray;
		}
		return node;
	}
}
