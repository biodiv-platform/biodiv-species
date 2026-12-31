/**
 * 
 */
package com.strandls.species.service;

import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import com.strandls.esmodule.pojo.MapSearchParams;
import com.strandls.esmodule.pojo.MapSearchQuery;
import com.strandls.species.pojo.MapAggregationResponse;
import com.strandls.species.pojo.SpeciesListPageData;

/**
 * @author Abhishek Rudra
 *
 * 
 */
public interface SpeciesListService {

	public SpeciesListPageData searchList(String index, String type, MapSearchQuery querys,
			MapAggregationResponse aggregationResult);

	public MapAggregationResponse mapAggregate(String index, String type, String scientificName, String commonName,
			String sGroup, String userGroupList, String taxonId, String mediaFilter, String createdOnMaxDate,
			String createdOnMinDate, String revisedOnMinDate, String revisedOnMaxDate, String rank, String position,
			String path, String userId, String attributes, String reference, String description, String dataTableId,
			String dataTableName, Integer colorRange,
			Map<String, List<String>> traitParams, MapSearchParams mapSearchParams);

	public void csvDownload(MapSearchQuery mapSearchQuery, String index, String type, HttpServletRequest request, MapSearchParams mapSearchParams, String string, String authorId);

}
