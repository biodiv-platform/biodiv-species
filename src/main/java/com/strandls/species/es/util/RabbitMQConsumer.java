package com.strandls.species.es.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.Recoverable;
import com.rabbitmq.client.RecoveryListener;
import com.strandls.esmodule.pojo.TaxonomyBulkUpdateRequest;
import com.strandls.esmodule.pojo.TaxonomyUpdateData;
import com.strandls.species.service.Impl.SpeciesServiceImpl;
import com.fasterxml.jackson.core.type.TypeReference;

import jakarta.inject.Inject;

public class RabbitMQConsumer {

	private static final String SERVICE_NAME = "biodiv-species";

	private final Logger logger = LoggerFactory.getLogger(RabbitMQConsumer.class);

	private static final String SPECIES_QUEUE = "speciesQueue";

	@Inject
	private Connection connection;

	@Inject
	private SpeciesServiceImpl speciesService;

	// Dedicated to consuming only, never touched by publisher code, so it is
	// safe for basicConsume's own dispatch thread(s) to own exclusively.
	private Channel consumerChannel;

	// Messages can carry the user's token, so parse errors must not quote the
	// message text
	private final ObjectMapper objectMapper = new ObjectMapper()
			.configure(JsonParser.Feature.INCLUDE_SOURCE_IN_LOCATION, false);

	private synchronized Channel getConsumerChannel() throws Exception {
		if (consumerChannel == null || !consumerChannel.isOpen()) {
			consumerChannel = connection.createChannel();
		}
		return consumerChannel;
	}

	/**
	 * Subscribes the consumer and, since topology recovery is disabled on the
	 * shared {@link Connection} (see
	 * {@link com.strandls.species.RabbitMqConnection}), re-subscribes it itself
	 * whenever the connection recovers from a drop - the broker forgets consumer
	 * registrations on disconnect, so this is a plain re-subscribe rather than a
	 * duplicate.
	 */
	public void startConsuming() throws Exception {
		listenToTaxonomyEvents();
		if (connection instanceof Recoverable) {
			((Recoverable) connection).addRecoveryListener(new RecoveryListener() {
				@Override
				public void handleRecovery(Recoverable recoverable) {
					try {
						listenToTaxonomyEvents();
						logger.info("[{}] Re-subscribed RabbitMQ consumer after connection recovery", SERVICE_NAME);
					} catch (Exception e) {
						logger.error("[{}] Failed to re-subscribe RabbitMQ consumer after recovery", SERVICE_NAME, e);
					}
				}

				@Override
				public void handleRecoveryStarted(Recoverable recoverable) {
				}
			});
		}
	}

	public void listenToTaxonomyEvents() throws Exception {
		DeliverCallback deliverCallback = (consumerTag, delivery) -> {
			// An exception escaping this callback closes the channel and stops the
			// consumer, so one bad message must not get past here.
			try {
				handleMessage(new String(delivery.getBody(), StandardCharsets.UTF_8));
			} catch (Exception e) {
				logger.error("[{}] Failed to process taxonomy event ({} bytes), skipping it", SERVICE_NAME,
						delivery.getBody().length, e);
			}
		};

		getConsumerChannel().basicConsume(SPECIES_QUEUE, true, deliverCallback, consumerTag -> {
		});
	}

	// Never log the message itself: it can contain the user's authHeader.
	private void handleMessage(String message) throws IOException {
		JsonNode node = objectMapper.readTree(message);

		if (node.isArray()) {
			logger.info("[{}] Received species create event", SERVICE_NAME);
			List<String> events = objectMapper.readValue(message, new TypeReference<List<String>>() {
			});
			speciesService.handleSpeciesCreate(events, null);
		} else if (node.has("creates")) {
			logger.info("[{}] Received species create event", SERVICE_NAME);
			List<String> events = objectMapper.convertValue(node.get("creates"), new TypeReference<List<String>>() {
			});
			String authHeader = node.hasNonNull("authHeader") ? node.get("authHeader").asText() : null;
			speciesService.handleSpeciesCreate(events, authHeader);
		} else if (node.has("updates")) {
			logger.info("[{}] Received bulk taxonomy update event", SERVICE_NAME);
			TaxonomyBulkUpdateRequest bulkRequest = objectMapper.readValue(message, TaxonomyBulkUpdateRequest.class);
			speciesService.handleBulkTaxonUpdate(bulkRequest);
		} else {
			logger.info("[{}] Received taxonomy update event", SERVICE_NAME);
			TaxonomyUpdateData event = objectMapper.readValue(message, TaxonomyUpdateData.class);
			speciesService.handleTaxonomyUpdate(event);
		}
	}
}
