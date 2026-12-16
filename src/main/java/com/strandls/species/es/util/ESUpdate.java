package com.strandls.species.es.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.strandls.esmodule.ApiException;
import com.strandls.esmodule.controllers.EsServicesApi;
import com.strandls.taxonomy.controllers.TaxonomyServicesApi;
import com.strandls.taxonomy.pojo.TaxonomicNames;
import com.strandls.userGroup.controller.UserGroupServiceApi;
import com.strandls.userGroup.pojo.UserGroupIbp;

import jakarta.inject.Inject;

public class ESUpdate {

	private final Logger logger = LoggerFactory.getLogger(ESUpdate.class);

	@Inject
	private EsServicesApi esService;

	@Inject
	private UserGroupServiceApi ugService;

	@Inject
	private TaxonomyServicesApi taxonomyService;

	public void esBulkUpload(String speciesIds) {

		if (speciesIds == null || speciesIds.isEmpty()) {
			return;
		}

		List<Map<String, Object>> ESSpeciesShowList = new ArrayList<>();

		try {

			for (String id : speciesIds.split(",")) {
				List<UserGroupIbp> userGroupList;

				try {
					userGroupList = ugService.getSpeciesUserGroup(id);
				} catch (Exception e) {
					logger.error("Could not fetch user groups for species {}, leaving its ES user groups unchanged", id,
							e);
					continue;
				}

				// An empty list means no groups; null means no answer, so keep what ES has
				if (userGroupList == null) {
					logger.warn("No user groups returned for species {}, leaving its ES user groups unchanged", id);
					continue;
				}

				Map<String, Object> payload = new HashMap<>();
				payload.put("id", id);
				payload.put("userGroups", userGroupList);
				ESSpeciesShowList.add(payload);

			}

			if (!ESSpeciesShowList.isEmpty()) {

				esService.bulkUpdate(SpeciesIndex.INDEX.getValue(), SpeciesIndex.TYPE.getValue(), ESSpeciesShowList);

			}

		} catch (ApiException e) {
			logger.error(e.getMessage());
		}
	}

	public void esBulkTaxonUpload(List<String> speciesIds) {

		if (speciesIds == null || speciesIds.isEmpty()) {
			return;
		}

		List<Map<String, Object>> ESSpeciesShowList = new ArrayList<>();

		try {

			for (String id : speciesIds) {
				TaxonomicNames names;

				try {
					names = taxonomyService.getNames(id.split("#")[1]);
				} catch (Exception e) {
					logger.error("Could not fetch names for species#taxon {}, leaving its ES names unchanged", id, e);
					continue;
				}

				// An empty object here would overwrite the names already in ES
				if (names == null) {
					logger.warn("No names returned for species#taxon {}, leaving its ES names unchanged", id);
					continue;
				}

				Map<String, Object> payload = new HashMap<>();
				payload.put("id", id.split("#")[0]);
				payload.put("taxonomicNames", names);
				ESSpeciesShowList.add(payload);

			}

			if (!ESSpeciesShowList.isEmpty()) {

				esService.bulkUpdate(SpeciesIndex.INDEX.getValue(), SpeciesIndex.TYPE.getValue(), ESSpeciesShowList);

			}

		} catch (Exception e) {
			logger.error("Could not update the names of species#taxon {} in ES", speciesIds, e);
		}
	}

}
