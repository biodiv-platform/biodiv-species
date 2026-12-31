/**
 * 
 */
package com.strandls.species.service.Impl;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.HttpHeaders;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.strandls.activity.controller.ActivityServiceApi;
import com.strandls.esmodule.controllers.EsServicesApi;
import com.strandls.esmodule.pojo.AggregationResponse;
import com.strandls.esmodule.pojo.MapDocument;
import com.strandls.esmodule.pojo.MapResponse;
import com.strandls.esmodule.pojo.MapSearchParams;
import com.strandls.esmodule.pojo.MapSearchQuery;
import com.strandls.resource.pojo.ResourceData;
import com.strandls.species.Headers;
import com.strandls.species.es.util.ESUtility;
import com.strandls.species.es.util.SpeciesIndex;
import com.strandls.species.es.util.SpeciesListCSVThread;
import com.strandls.species.pojo.MapAggregationResponse;
import com.strandls.species.pojo.ShowSpeciesPage;
import com.strandls.species.pojo.SpeciesListPageData;
import com.strandls.species.pojo.SpeciesListTiles;
import com.strandls.species.service.SpeciesListService;
import com.strandls.species.service.SpeciesServices;
import com.strandls.taxonomy.pojo.CommonName;
import com.strandls.taxonomy.pojo.TaxonomicNames;
import com.strandls.user.controller.UserServiceApi;
import com.strandls.utility.controller.UtilityServiceApi;

/**
 * @author Abhishek Rudra
 *
 * 
 */
public class SpeciesListServiceImpl implements SpeciesListService {

	private final Logger logger = LoggerFactory.getLogger(SpeciesListServiceImpl.class);
	private final ExecutorService executor = Executors.newFixedThreadPool(20);

//	Dao injection

	@Inject
	private EsServicesApi esService;

	@Inject
	private ObjectMapper objectMapper;

	@Inject
	private ESUtility esUtility;

	@Inject
	private UserServiceApi userService;

	@Inject
	private UtilityServiceApi utilityServices;

	@Inject
	private Headers headers;

	@Inject
	private SpeciesServices speciesService;

	@Inject
	private ActivityServiceApi activityService;

	@Override
	public SpeciesListPageData searchList(String index, String type, MapSearchQuery querys,
			MapAggregationResponse aggregationResult) {
		SpeciesListPageData listData = null;

		try {
			MapResponse result = esService.search(index, type, null, null, false, null, null, querys);
			List<MapDocument> documents = result.getDocuments();
			Long totalCount = result.getTotalDocuments();
			List<ShowSpeciesPage> specieList = new ArrayList<ShowSpeciesPage>();
// 			SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss");
// 			objectMapper.setDateFormat(df);
			for (MapDocument document : documents) {
				JsonNode rootNode = objectMapper.readTree(document.getDocument().toString());
				((ObjectNode) rootNode).remove("id");
				((ObjectNode) rootNode).replace("featured", null);
				((ObjectNode) rootNode).replace("facts", null);
				((ObjectNode) rootNode).replace("fieldData", null);
				JsonNode child = ((ObjectNode) rootNode).get("taxonomyDefinition");
				((ObjectNode) child).replace("defaultHierarchy", null);

				try {

					specieList.add(objectMapper.readValue(String.valueOf(rootNode), ShowSpeciesPage.class));
				} catch (IOException e) {
					logger.error(e.getMessage());
				}
			}

			List<SpeciesListTiles> speciesListTile = specieList.stream().map(item -> new SpeciesListTiles(
					item.getSpecies().getId(), item.getTaxonomyDefinition().getItalicisedForm(),
					item.getSpecies().getReprImageId() != null ? getResourceImageAndContext(item)[1] : null,
					item.getSpecies().getReprImageId() != null ? getResourceImageAndContext(item)[0] : null,
					item.getTaxonomyDefinition().getStatus(),
					item.getSpecies().getTaxonConceptId() != null ? getPrefferedCommonName(item.getTaxonomicNames())
							: null,
					item.getSpeciesGroup() != null ? item.getSpeciesGroup().getId() : null))
					.collect(Collectors.toList());

			listData = new SpeciesListPageData(totalCount, speciesListTile, aggregationResult);
		} catch (Exception e) {
			logger.error(e.getMessage());
		}

		return listData;
	}

	private String getPrefferedCommonName(TaxonomicNames taxonomicName) {
		String preferredCommonName = null;
		if (taxonomicName.getCommonNames() == null || taxonomicName.getCommonNames().isEmpty()
				|| taxonomicName.getCommonNames().get(0) == null)
			return preferredCommonName;
		List<CommonName> prefName = taxonomicName.getCommonNames().stream()
				.filter(item -> item.getIsPreffered() != null && item.getIsPreffered().equals(Boolean.TRUE))
				.collect(Collectors.toList());
		if (!prefName.isEmpty()) {
			preferredCommonName = prefName.get(0).getName();
		}
		return preferredCommonName;
	}

	private String[] getResourceImageAndContext(ShowSpeciesPage showSpecies) {
		String[] result = new String[2];

		List<ResourceData> resource = showSpecies.getResourceData().stream()
				.filter(resc -> resc.getResource().getId() != null && resc.getResource().getId().toString()
						.contentEquals(showSpecies.getSpecies().getReprImageId().toString()))
				.collect(Collectors.toList());
		if (resource != null && !resource.isEmpty()) {
			result[0] = resource.get(0).getResource().getFileName();
			result[1] = resource.get(0).getResource().getContext();
		}

		return result;

	}

	private void getAggregateLatch(String index, String type, String filter, MapSearchQuery searchQuery,
			Map<String, AggregationResponse> mapResponse, CountDownLatch latch, String namedAgg) {

//		LatchThreadWorker worker = new LatchThreadWorker(index, type, filter, searchQuery, mapResponse, namedAgg, latch,
//				esService);

		executor.submit(
				new LatchThreadWorker(index, type, filter, searchQuery, mapResponse, namedAgg, latch, esService));

		// worker.start();

	}

	/** Counts the species without media, for the media filter */
	private void getNoMediaCountLatch(String index, String type, MapSearchQuery searchQuery,
			Map<String, Long> mediaCount, CountDownLatch latch) {
		executor.submit(() -> {
			try {
				MapResponse response = esService.search(index, type, null, null, false, null, null, searchQuery);
				if (response != null && response.getTotalDocuments() != null)
					mediaCount.put(ESUtility.NO_MEDIA, response.getTotalDocuments());
			} catch (Exception e) {
				logger.error("Couldn't count the species without media: {}", e.getMessage());
			} finally {
				latch.countDown();
			}
		});
	}

	@Override
	public MapAggregationResponse mapAggregate(String index, String type, String scientificName, String commonName,
			String sGroup, String userGroupList, String taxonId, String mediaFilter, String createdOnMaxDate,
			String createdOnMinDate, String revisedOnMinDate, String revisedOnMaxDate, String rank, String position,
			String path, String userId, String attributes, String reference, String description, String dataTableId,
			String dataTableName, Integer colorRange, Map<String, List<String>> traitParams, MapSearchParams mapSearchParams) {

		MapSearchQuery mapSearchQueryFilter;
		MapSearchQuery mapSearchQuery = esUtility.getMapSearchQuery(scientificName, commonName, sGroup, userGroupList,
				taxonId, mediaFilter, createdOnMaxDate, createdOnMinDate, revisedOnMinDate, revisedOnMaxDate, rank,
				position, path, userId, attributes, reference, description, dataTableId, dataTableName, colorRange,
					traitParams, mapSearchParams);

		String omiter = null;
		MapAggregationResponse aggregationResponse = new MapAggregationResponse();

		Map<String, AggregationResponse> mapAggResponse = new HashMap<String, AggregationResponse>();

		int totalLatch = 8;
//		latch count down
		CountDownLatch latch = new CountDownLatch(totalLatch);

//		sGroup aggregation
		if (sGroup != null && !sGroup.isEmpty()) {

			mapSearchQueryFilter = esUtility.getMapSearchQuery(scientificName, commonName, omiter, userGroupList,
					taxonId, mediaFilter, createdOnMaxDate, createdOnMinDate, revisedOnMinDate, revisedOnMaxDate, rank,
					position, path, userId, attributes, reference, description, dataTableId, dataTableName, colorRange,
					traitParams, mapSearchParams);

			getAggregateLatch(index, type, SpeciesIndex.SGROUP.getValue(), mapSearchQueryFilter, mapAggResponse, latch,
					null);

		} else {
			getAggregateLatch(index, type, SpeciesIndex.SGROUP.getValue(), mapSearchQuery, mapAggResponse, latch, null);
		}

//		userGroupList aggregation

		if (userGroupList != null && !userGroupList.isEmpty()) {

			mapSearchQueryFilter = esUtility.getMapSearchQuery(scientificName, commonName, sGroup, omiter, taxonId,
					mediaFilter, createdOnMaxDate, createdOnMinDate, revisedOnMinDate, revisedOnMaxDate, rank, position, path,
					userId, attributes, reference, description, dataTableId, dataTableName, colorRange,
					traitParams, mapSearchParams);

			getAggregateLatch(index, type, SpeciesIndex.USERGROUPID.getValue(), mapSearchQueryFilter, mapAggResponse,
					latch, null);

		} else {
			getAggregateLatch(index, type, SpeciesIndex.USERGROUPID.getValue(), mapSearchQuery, mapAggResponse, latch,
					null);
		}

//		mediaFilter aggregation

		if (mediaFilter != null && !mediaFilter.isEmpty()) {

			mapSearchQueryFilter = esUtility.getMapSearchQuery(scientificName, commonName, sGroup, userGroupList,
					taxonId, omiter, createdOnMaxDate, createdOnMinDate, revisedOnMinDate, revisedOnMaxDate, rank, position, path,
					userId, attributes, reference, description, dataTableId, dataTableName, colorRange,
					traitParams, mapSearchParams);

			getAggregateLatch(index, type, SpeciesIndex.MEDIA_TYPE_KEYWORD.getValue(), mapSearchQueryFilter,
					mapAggResponse, latch, null);

		} else {
			getAggregateLatch(index, type, SpeciesIndex.MEDIA_TYPE_KEYWORD.getValue(), mapSearchQuery, mapAggResponse,
					latch, null);
		}

//		species without media, only the count is needed
		MapSearchParams countParams = new MapSearchParams();
		countParams.setFrom(0);
		countParams.setLimit(0);
		Map<String, Long> noMediaCount = new ConcurrentHashMap<>();
		getNoMediaCountLatch(index, type,
				esUtility.getMapSearchQuery(scientificName, commonName, sGroup, userGroupList, taxonId,
						ESUtility.NO_MEDIA, createdOnMaxDate, createdOnMinDate, revisedOnMinDate, revisedOnMaxDate,
						rank, position, path, userId, attributes, reference, description, dataTableId, dataTableName,
						colorRange, traitParams, countParams),
				noMediaCount, latch);

//		traits aggregation
		if (traitParams != null && !traitParams.isEmpty()) {

			mapSearchQueryFilter = esUtility.getMapSearchQuery(scientificName, commonName, sGroup, userGroupList,
					taxonId, mediaFilter, createdOnMaxDate, createdOnMinDate, revisedOnMinDate, revisedOnMaxDate, rank,
					position, path, userId, attributes, reference, description, dataTableId, dataTableName, colorRange,
					null, mapSearchParams);

			getAggregateLatch(index, type, SpeciesIndex.FACT_KEYWORD.getValue(), mapSearchQueryFilter, mapAggResponse,
					latch, null);

		} else {
			getAggregateLatch(index, type, SpeciesIndex.FACT_KEYWORD.getValue(), mapSearchQuery, mapAggResponse, latch,
					null);
		}

//		rank aggregation
		if (rank != null && !rank.isEmpty()) {

			mapSearchQueryFilter = esUtility.getMapSearchQuery(scientificName, commonName, sGroup, userGroupList,
					taxonId, mediaFilter, createdOnMaxDate, createdOnMinDate, revisedOnMinDate, revisedOnMaxDate,
					omiter, position, path, userId, attributes, reference, description, dataTableId, dataTableName, colorRange,
					traitParams, mapSearchParams);

			getAggregateLatch(index, type, SpeciesIndex.RANK_KEYWORD.getValue(), mapSearchQueryFilter, mapAggResponse,
					latch, null);

		} else {
			getAggregateLatch(index, type, SpeciesIndex.RANK_KEYWORD.getValue(), mapSearchQuery, mapAggResponse, latch,
					null);
		}

//		position aggregation
		if (position != null && !position.isEmpty()) {

			mapSearchQueryFilter = esUtility.getMapSearchQuery(scientificName, commonName, sGroup, userGroupList,
					taxonId, mediaFilter, createdOnMaxDate, createdOnMinDate, revisedOnMinDate, revisedOnMaxDate, rank,
					omiter, path, userId, attributes, reference, description, dataTableId, dataTableName, colorRange,
					traitParams, mapSearchParams);

			getAggregateLatch(index, type, SpeciesIndex.POSITION_KEYWORD.getValue(), mapSearchQueryFilter,
					mapAggResponse, latch, null);

		} else {
			getAggregateLatch(index, type, SpeciesIndex.POSITION_KEYWORD.getValue(), mapSearchQuery, mapAggResponse,
					latch, null);
		}

//		traits name aggregation
		if (traitParams != null && !traitParams.isEmpty()) {

			mapSearchQueryFilter = esUtility.getMapSearchQuery(scientificName, commonName, sGroup, userGroupList,
					taxonId, mediaFilter, createdOnMaxDate, createdOnMinDate, revisedOnMinDate, revisedOnMaxDate, rank,
					position, path, userId, attributes, reference, description, dataTableId, dataTableName, colorRange,
					null, mapSearchParams);

			getAggregateLatch(index, type, SpeciesIndex.TRAITS_NAME_KEYWORD.getValue(), mapSearchQueryFilter,
					mapAggResponse, latch, null);

		} else {
			getAggregateLatch(index, type, SpeciesIndex.TRAITS_NAME_KEYWORD.getValue(), mapSearchQuery, mapAggResponse,
					latch, null);
		}

//		try {
//			latch.await();
//		} catch (Exception e) {
//			logger.error(e.getMessage());
//			Thread.currentThread().interrupt();
//		}

		try {
			if (!latch.await(30, TimeUnit.SECONDS)) { // Timeout after 30s
				logger.warn("Timed out waiting for aggregations");
				// Handle partial results or fail fast
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new RuntimeException("Aggregation interrupted", e);
		}

		aggregationResponse.setGroupSpeciesName(mapAggResponse.get(SpeciesIndex.SGROUP.getValue()) != null
				? mapAggResponse.get(SpeciesIndex.SGROUP.getValue()).getGroupAggregation()
				: null);
		aggregationResponse.setGroupUserGroupName(mapAggResponse.get(SpeciesIndex.USERGROUPID.getValue()) != null
				? mapAggResponse.get(SpeciesIndex.USERGROUPID.getValue()).getGroupAggregation()
				: null);
		aggregationResponse.setGroupTraits(mapAggResponse.get(SpeciesIndex.FACT_KEYWORD.getValue()) != null
				? mapAggResponse.get(SpeciesIndex.FACT_KEYWORD.getValue()).getGroupAggregation()
				: null);
		Map<String, Long> groupMediaType = new LinkedHashMap<>();
		AggregationResponse mediaAggregation = mapAggResponse.get(SpeciesIndex.MEDIA_TYPE_KEYWORD.getValue());
		if (mediaAggregation != null && mediaAggregation.getGroupAggregation() != null)
			groupMediaType.putAll(mediaAggregation.getGroupAggregation());
		groupMediaType.putAll(noMediaCount);
		aggregationResponse.setGroupMediaType(groupMediaType);

		aggregationResponse.setGroupRank(mapAggResponse.get(SpeciesIndex.RANK_KEYWORD.getValue()) != null
				? mapAggResponse.get(SpeciesIndex.RANK_KEYWORD.getValue()).getGroupAggregation()
				: null);
		aggregationResponse.setGroupPosition(mapAggResponse.get(SpeciesIndex.POSITION_KEYWORD.getValue()) != null
				? mapAggResponse.get(SpeciesIndex.POSITION_KEYWORD.getValue()).getGroupAggregation()
				: null);
		aggregationResponse.setGroupTraitsName(mapAggResponse.get(SpeciesIndex.TRAITS_NAME_KEYWORD.getValue()) != null
				? mapAggResponse.get(SpeciesIndex.TRAITS_NAME_KEYWORD.getValue()).getGroupAggregation()
				: null);
		return aggregationResponse;
	}

	@Override
	public void csvDownload(MapSearchQuery mapSearchQuery, String index, String type, HttpServletRequest request,
			MapSearchParams mapSearchParams, String string, String authorId) {
		userService = headers.addUserHeader(userService, request.getHeader(HttpHeaders.AUTHORIZATION));

		activityService = headers.addActivityHeader(activityService, request.getHeader(HttpHeaders.AUTHORIZATION));

		SpeciesListCSVThread csvThread = new SpeciesListCSVThread(mapSearchQuery, index, type, esService, objectMapper,
				speciesService, utilityServices, request, headers, mapSearchParams, string, authorId, userService,
				activityService);
		Thread thread = new Thread(csvThread);
		thread.start();
	}

}
