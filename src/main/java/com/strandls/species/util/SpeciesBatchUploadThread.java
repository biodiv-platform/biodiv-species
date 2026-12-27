package com.strandls.species.util;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.strandls.activity.pojo.MailData;
import com.strandls.activity.pojo.SpeciesMailData;
import com.strandls.activity.pojo.UserGroupMailData;
import com.strandls.resource.controllers.ResourceServicesApi;
import com.strandls.resource.pojo.Resource;
import com.strandls.resource.pojo.ResourceData;
import com.strandls.species.Headers;
import com.strandls.species.config.CacheConfig;
import com.strandls.species.dao.DataTableItemDao;
import com.strandls.species.dao.ReferenceDao;
import com.strandls.species.dao.SpeciesDao;
import com.strandls.species.pojo.DataTableItem;
import com.strandls.species.pojo.Reference;
import com.strandls.species.pojo.Species;
import com.strandls.species.pojo.SpeciesBatchFieldValue;
import com.strandls.species.pojo.SpeciesBatchMedia;
import com.strandls.species.pojo.SpeciesBatchUploadResult;
import com.strandls.species.pojo.SpeciesBatchUploadRow;
import com.strandls.species.pojo.SpeciesFieldUpdateData;
import com.strandls.species.pojo.SpeciesResourceData;
import com.strandls.species.service.Impl.LogActivities;
import com.strandls.species.service.Impl.SpeciesBatchServiceImpl;
import com.strandls.species.service.Impl.SpeciesBatchWriter;
import com.strandls.species.service.Impl.SpeciesHelper;
import com.strandls.species.service.SpeciesServices;
import com.strandls.taxonomy.controllers.SpeciesServicesApi;
import com.strandls.taxonomy.pojo.SpeciesGroup;
import com.strandls.userGroup.controller.UserGroupServiceApi;
import com.strandls.userGroup.pojo.UserGroupIbp;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.HttpHeaders;

/**
 * Saves the rows of a species batch upload after the response is sent (like
 * SpeciesListCSVThread for the CSV download).
 */
public class SpeciesBatchUploadThread implements Runnable {

	private final Logger logger = LoggerFactory.getLogger(SpeciesBatchUploadThread.class);

	private final List<SpeciesBatchUploadRow> rows;
	private final Long uploaderId;
	private final Long dataTableId;
	private final String requestAuthHeader;
	private final Headers headers;
	private final SpeciesBatchWriter writer;
	private final SpeciesDao speciesDao;
	private final ReferenceDao referenceDao;
	private final DataTableItemDao dataTableItemDao;
	private final SpeciesServices speciesServices;
	private final SpeciesHelper speciesHelper;
	private final ResourceServicesApi resourceServices;
	private final SpeciesServicesApi sgroupServices;
	private final UserGroupServiceApi ugService;
	private final LogActivities logActivity;
	private final CacheConfig cacheConfig;

	public SpeciesBatchUploadThread(List<SpeciesBatchUploadRow> rows, Long uploaderId, Long dataTableId,
			HttpServletRequest request, Headers headers, SpeciesBatchWriter writer, SpeciesDao speciesDao,
			ReferenceDao referenceDao, DataTableItemDao dataTableItemDao, SpeciesServices speciesServices,
			SpeciesHelper speciesHelper, ResourceServicesApi resourceServices, SpeciesServicesApi sgroupServices,
			UserGroupServiceApi ugService, LogActivities logActivity, CacheConfig cacheConfig) {
		super();
		this.rows = rows;
		this.uploaderId = uploaderId;
		this.dataTableId = dataTableId;
		this.requestAuthHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
		this.headers = headers;
		this.writer = writer;
		this.speciesDao = speciesDao;
		this.referenceDao = referenceDao;
		this.dataTableItemDao = dataTableItemDao;
		this.speciesServices = speciesServices;
		this.speciesHelper = speciesHelper;
		this.resourceServices = resourceServices;
		this.sgroupServices = sgroupServices;
		this.ugService = ugService;
		this.logActivity = logActivity;
		this.cacheConfig = cacheConfig;
	}

	@Override
	public void run() {
		long started = System.currentTimeMillis();
		logger.info("Species batch upload by user {} started: {} rows, datatable {}", uploaderId, rows.size(),
				dataTableId);
		try {
			List<SpeciesBatchUploadResult> results = saveRows();
			long saved = 0;
			for (SpeciesBatchUploadResult result : results) {
				if (SpeciesBatchUploadResult.SAVED.equals(result.getStatus()))
					saved++;
				else
					logger.warn("Species batch upload by user {}: row {} ({}) {}: {}", uploaderId,
							result.getRowNumber(), result.getScientificName(), result.getStatus(),
							result.getMessage());
			}
			logger.info("Species batch upload by user {} finished in {} ms: {} of {} rows saved, datatable {}",
					uploaderId, System.currentTimeMillis() - started, saved, rows.size(), dataTableId);
		} catch (Exception e) {
			logger.error("Species batch upload by user {} stopped after {} ms, datatable {}: {}", uploaderId,
					System.currentTimeMillis() - started, dataTableId, e.getMessage(), e);
		}
	}

	private List<SpeciesBatchUploadResult> saveRows() {
		Map<Long, Species> pages = new HashMap<>();
		// Map<Long, MailData> mailData = new HashMap<>();
		Set<Long> changedPages = new LinkedHashSet<>();
		// Common references on each page ("title|url"), existing and added by this
		// upload,
		// so rows for the same page (e.g. one per language) don't add them twice
		Map<Long, Set<String>> pageReferences = new HashMap<>();
		// Taxon id -> its species page, found or created by this upload, so every row
		// of a
		// taxon fills the same page and a page is created at most once
		Map<Long, Long> taxonPages = new HashMap<>();
		// Media of the saved rows, per page: added to each gallery once, after every
		// row
		Map<Long, List<SpeciesBatchMedia>> pageMedia = new LinkedHashMap<>();
		Map<Long, List<SpeciesBatchUploadResult>> pageMediaRows = new HashMap<>();
		List<SpeciesBatchUploadResult> results = new ArrayList<>();

		for (SpeciesBatchUploadRow row : rows) {
			SpeciesBatchUploadResult result = new SpeciesBatchUploadResult(row.getRowNumber(), row.getScientificName(),
					row.getSpeciesId(), null, null);
			results.add(result);

			String problem = payloadProblem(row);
			if (problem != null) {
				result.setStatus(SpeciesBatchUploadResult.SKIPPED);
				result.setMessage(problem);
				continue;
			}

			// Inside the try, so a row whose page lookup fails doesn't stop the other rows
			try {
				// The page to fill: the given SpeciesId, or the taxon's page (created if it has
				// none)
				Species page;
				boolean created = false;
				if (row.getSpeciesId() != null) {
					// One lookup per page, so content is never added to a missing or deleted page
					if (!pages.containsKey(row.getSpeciesId()))
						pages.put(row.getSpeciesId(), speciesDao.findById(row.getSpeciesId()));
					page = pages.get(row.getSpeciesId());
					if (page == null || Boolean.TRUE.equals(page.getIsDeleted())) {
						result.setStatus(SpeciesBatchUploadResult.FAILED);
						result.setMessage("Species page " + row.getSpeciesId() + " doesn't exist");
						continue;
					}
				} else {
					Long existingId = taxonPages.get(row.getTaxonConceptId());
					if (existingId == null) {
						Species existing = findPageOfTaxon(row.getTaxonConceptId());
						if (existing == null) {
							existingId = createPage(row);
							created = existingId != null;
						} else {
							existingId = existing.getId();
						}
					}
					page = existingId == null ? null : pages.computeIfAbsent(existingId, id -> speciesDao.findById(id));
					if (page == null) {
						result.setStatus(SpeciesBatchUploadResult.FAILED);
						result.setMessage("Couldn't create a species page for taxon " + row.getTaxonConceptId());
						continue;
					}
					taxonPages.put(row.getTaxonConceptId(), page.getId());
					result.setSpeciesId(page.getId());
				}

				// New entries always start as UNDER_CREATION, whatever was sent
				if (row.getFieldPayloads() == null)
					row.setFieldPayloads(new ArrayList<>());
				row.getFieldPayloads().forEach(p -> p.setSfStatus(SpeciesBatchServiceImpl.DEFAULT_STATUS));

				List<Long> ids = writer.saveRow(page.getId(), uploaderId, row.getFieldPayloads());
				result.setSpeciesFieldIds(ids);
				result.setStatus(SpeciesBatchUploadResult.SAVED);
				changedPages.add(page.getId());
				if (created)
					result.setMessage("New species page created");
				if (!addCommonReferences(page.getId(), row.getReferences(), pageReferences))
					result.setMessage((created ? "New species page created. " : "")
							+ "Species fields saved, but the common references couldn't be added");
				if (dataTableId != null)
					addToDataTable(page, row, result);
				if (row.getMedia() != null && !row.getMedia().isEmpty()) {
					pageMedia.computeIfAbsent(page.getId(), id -> new ArrayList<>()).addAll(row.getMedia());
					pageMediaRows.computeIfAbsent(page.getId(), id -> new ArrayList<>()).add(result);
				}
				// logRowActivity(page, row, ids, mailData);
			} catch (Exception e) {
				logger.error("Batch upload failed for row {}: {}", row.getRowNumber(), e.getMessage());
				result.setStatus(SpeciesBatchUploadResult.FAILED);
				result.setMessage("Couldn't save this row: " + e.getMessage());
			}
		}

		// Media: one gallery update per page, keeping the media the page already has
		for (Map.Entry<Long, List<SpeciesBatchMedia>> entry : pageMedia.entrySet()) {
			Long speciesId = entry.getKey();
			if (!attachMedia(speciesId, entry.getValue())) {
				for (SpeciesBatchUploadResult result : pageMediaRows.get(speciesId)) {
					String message = result.getMessage();
					result.setMessage((message == null ? "" : message + ". ")
							+ "Species fields saved, but the media couldn't be added to the gallery");
				}
			}
			// The gallery update changed the page (representative image); don't overwrite
			// it below
			try {
				pages.put(speciesId, speciesDao.findById(speciesId));
			} catch (Exception e) {
				logger.error("Couldn't reload species {} after its gallery update: {}", speciesId, e.getMessage());
			}
		}

		// Once per page, not once per field: last revised date, page cache, search
		// index
		for (Long speciesId : changedPages)
			refreshPage(pages.get(speciesId));

		return results;
	}

	/**
	 * Lists a saved row's species page in data_table_item (once per page).
	 * The row stays saved if this fails; its message says so.
	 */
	private void addToDataTable(Species page, SpeciesBatchUploadRow row, SpeciesBatchUploadResult result) {
		String name = SpeciesBatchParser.isBlank(row.getScientificName()) ? page.getTitle()
				: row.getScientificName().trim();
		try {
			dataTableItemDao.addIfAbsent(dataTableId, DataTableItem.TYPE_SPECIES, page.getId(),
					name);
		} catch (Exception e) {
			logger.error("Couldn't add species page {} to datatable {}: {}", page.getId(), dataTableId,
					e.getMessage());
			String message = result.getMessage();
			result.setMessage((message == null ? "" : message + ". ")
					+ "Species fields saved, but the page couldn't be added to the datatable");
		}
	}

	/**
	 * Adds media from the user's My Uploads to the species page gallery, as the
	 * site's "edit gallery" does. That replaces the whole gallery, so the page's
	 * current media are sent along unchanged. A file already in the gallery or listed twice is added once.
	 * Returns false if adding them failed; the gallery is then left as it was.
	 */
	private boolean attachMedia(Long speciesId, List<SpeciesBatchMedia> media) {
		try {
			// Read straight from the resource service: an error here must stop the update,
			// or the gallery would be replaced by the new media alone
			List<ResourceData> existing = resourceServices.getImageResource("SPECIES", speciesId.toString());

			List<SpeciesResourceData> gallery = new ArrayList<>();
			Set<String> paths = new HashSet<>();
			if (existing != null) {
				for (ResourceData data : existing) {
					Resource r = data == null ? null : data.getResource();
					if (r == null)
						continue;
					gallery.add(new SpeciesResourceData(r.getFileName(), r.getUrl(), r.getType(), r.getDescription(),
							r.getRating(), r.getLicenseId(), r.getContributor()));
					if (r.getFileName() != null)
						paths.add(r.getFileName());
				}
			}

			int added = 0;
			for (SpeciesBatchMedia m : media) {
				if (m == null || SpeciesBatchParser.isBlank(m.getPath()) || !paths.add(m.getPath()))
					continue;
				gallery.add(new SpeciesResourceData(m.getPath(), null, m.getType(), null, 0, m.getLicenseId(),
						m.getContributor()));
				added++;
			}
			if (added == 0)
				return true;

			List<Resource> resources = speciesHelper.createResourceMapping(requestAuthHeader, uploaderId, "SPECIES",
					gallery);
			if (resources == null)
				return false;
			headers.addResourceHeaders(resourceServices, requestAuthHeader).updateResources("SPECIES",
					speciesId.toString(), resources);

			Species page = updateReprImage(speciesId);
			logActivity.LogActivity(requestAuthHeader, "Updated species gallery", speciesId, speciesId, "species",
					speciesId, "Updated species gallery", speciesMailData(page));
			return true;
		} catch (Exception e) {
			logger.error("Couldn't add media to species {}: {}", speciesId, e.getMessage());
			return false;
		}
	}

	/** The page's main image: the best rated one of its gallery, else the first */
	private Species updateReprImage(Long speciesId) throws Exception {
		Long reprImage = null;
		int rating = 0;
		List<ResourceData> gallery = resourceServices.getImageResource("SPECIES", speciesId.toString());
		if (gallery != null) {
			for (ResourceData data : gallery) {
				Resource r = data.getResource();
				if (!"IMAGE".equals(r.getType()))
					continue;
				if (reprImage == null || (r.getRating() != null && r.getRating() > rating)) {
					reprImage = r.getId();
					rating = r.getRating() != null ? r.getRating() : 0;
				}
			}
		}
		Species page = speciesDao.findById(speciesId);
		page.setReprImageId(reprImage);
		return speciesDao.update(page);
	}

	/**
	 * Adds the row's common references to the species page, skipping ones the page
	 * already has. The page is reindexed at the end of the upload. Returns false if
	 * adding them failed.
	 */
	private boolean addCommonReferences(Long speciesId, List<Reference> references,
			Map<Long, Set<String>> pageReferences) {
		if (references == null || references.isEmpty())
			return true;
		Set<String> onPage = pageReferences.computeIfAbsent(speciesId, id -> {
			Set<String> keys = new HashSet<>();
			List<Reference> existing = referenceDao.findBySpeciesId(id);
			if (existing != null)
				existing.stream().filter(r -> !Boolean.TRUE.equals(r.getIsDeleted()))
						.forEach(r -> keys.add(referenceKey(r.getTitle(), r.getUrl())));
			return keys;
		});

		List<Reference> toAdd = new ArrayList<>();
		Set<String> keys = new HashSet<>();
		for (Reference reference : references) {
			if (reference == null || SpeciesBatchParser.isBlank(reference.getTitle()))
				continue;
			String key = referenceKey(reference.getTitle(), reference.getUrl());
			if (onPage.contains(key) || !keys.add(key))
				continue;
			String url = SpeciesBatchParser.isBlank(reference.getUrl()) ? null : reference.getUrl().trim();
			Reference added = new Reference();
			added.setSpeciesId(speciesId);
			added.setTitle(reference.getTitle().trim());
			added.setUrl(url);
			added.setIsDeleted(false);
			toAdd.add(added);
		}
		if (toAdd.isEmpty())
			return true;

		try {
			for (Reference reference : toAdd)
				referenceDao.save(reference);
			onPage.addAll(keys);
			return true;
		} catch (Exception e) {
			logger.error("Couldn't add common references to species {}: {}", speciesId, e.getMessage());
			return false;
		}
	}

	private static String referenceKey(String title, String url) {
		return SpeciesBatchParser.trim(title).toLowerCase(Locale.ROOT) + "|"
				+ SpeciesBatchParser.trim(url).toLowerCase(Locale.ROOT);
	}

	/** The taxon's species page that isn't deleted, or null */
	private Species findPageOfTaxon(Long taxonConceptId) {
		Species page = speciesDao.findByTaxonId(taxonConceptId);
		return page == null || Boolean.TRUE.equals(page.getIsDeleted()) ? null : page;
	}

	/**
	 * Creates the taxon's species page, as the site's "create species page" does;
	 * null if the taxon has a deleted page. The title is the row's scientific name.
	 */
	private Long createPage(SpeciesBatchUploadRow row) {
		try {
			String title = SpeciesBatchParser.trim(row.getScientificName());
			if (speciesDao.findByTaxonId(row.getTaxonConceptId()) != null)
				return null;
			Species page = speciesDao.save(new Species(null, row.getTaxonConceptId(), title.isEmpty() ? null : title,
					new Date(), new Date(), 0, null, false, null, false, null));
			try {
				speciesServices.ESSpeciesUpdate(page.getId());
			} catch (Exception e) {
				logger.error("Couldn't index new species {}: {}", page.getId(), e.getMessage());
			}
			logActivity.LogActivity(requestAuthHeader, "Created species", page.getId(), page.getId(), "species", null,
					"Created species", speciesMailData(page));
			return page.getId();
		} catch (Exception e) {
			logger.error("Couldn't create species page for taxon {}: {}", row.getTaxonConceptId(), e.getMessage());
			return null;
		}
	}

	/**
	 * Checks that need no lookup: everything a species field entry must have is
	 * present
	 */
	private static String payloadProblem(SpeciesBatchUploadRow row) {
		if (row.getTaxonConceptId() == null)
			return "TaxonConceptId missing";
		boolean hasMedia = row.getMedia() != null && !row.getMedia().isEmpty();
		if ((row.getFieldPayloads() == null || row.getFieldPayloads().isEmpty()) && !hasMedia)
			return "No species field values or media";
		if (row.getFieldPayloads() == null)
			return null;
		for (SpeciesFieldUpdateData p : row.getFieldPayloads()) {
			if (p == null || p.getFieldId() == null || SpeciesBatchParser.isBlank(p.getSfDescription()))
				return "A species field or its content is missing";
			if (SpeciesBatchParser.isBlank(p.getAttributions()))
				return "Attribution missing";
			if (p.getLicenseId() == null)
				return "License missing";
			if (p.getLanguageId() == null)
				return "Language missing";
			if (p.getContributorIds() == null || p.getContributorIds().isEmpty()
					|| p.getContributorIds().stream().anyMatch(id -> id == null))
				return "Contributor missing";
		}
		return null;
	}

	/**
	 * One activity entry per row, listing its fields (the form logs one per field)
	 */
	private void logRowActivity(Species page, SpeciesBatchUploadRow row, List<Long> ids,
			Map<Long, MailData> mailData) {
		List<String> names = new ArrayList<>();
		for (int i = 0; i < row.getFieldPayloads().size(); i++) {
			SpeciesBatchFieldValue field = row.getFields() != null && i < row.getFields().size()
					? row.getFields().get(i)
					: null;
			names.add(field != null && field.getLabel() != null ? field.getLabel().replace(" \u203A ", " > ")
					: "field " + row.getFieldPayloads().get(i).getFieldId());
		}
		String description = (names.size() == 1 ? "Added species field : " : "Added species fields : ")
				+ String.join(", ", names);
		MailData mail = mailData.computeIfAbsent(page.getId(), id -> speciesMailData(page));
		logActivity.LogActivity(requestAuthHeader, description, page.getId(), page.getId(), "species", ids.get(0),
				"Added species field", mail);
	}

	private void refreshPage(Species page) {
		try {
			page.setLastUpdated(new Date());
			speciesDao.update(page);
		} catch (Exception e) {
			logger.error("Couldn't update last revised of species {}: {}", page.getId(), e.getMessage());
		}
		cacheConfig.invalidateSpeciesCache(page.getId());
		try {
			speciesServices.ESSpeciesUpdate(page.getId());
		} catch (Exception e) {
			logger.error("Couldn't reindex species {}: {}", page.getId(), e.getMessage());
		}
	}

	/**
	 * Same mail data SpeciesServiceImpl.getSpeciesMailData builds, made once per
	 * page
	 */
	private MailData speciesMailData(Species species) {
		try {
			SpeciesGroup speciesGroup = sgroupServices.getGroupId(species.getTaxonConceptId());
			Resource resourceData = species.getReprImageId() != null
					? resourceServices.getResourceDataById(species.getReprImageId().toString())
					: null;
			SpeciesMailData speciesData = new SpeciesMailData();
			speciesData.setAuthorId(uploaderId);
			speciesData.setGroup(speciesGroup != null ? speciesGroup.getName().toLowerCase() : null);
			speciesData.setIconUrl(resourceData != null && AppUtil.getResourceContext(resourceData.getContext()) != null
					? AppUtil.getResourceContext(resourceData.getContext()) + "/" + resourceData.getFileName()
					: null);
			speciesData.setSpeciesId(species.getId());
			speciesData.setSpeciesName(species.getTitle());

			List<UserGroupMailData> userGroupData = new ArrayList<>();
			List<UserGroupIbp> userGroups = ugService.getSpeciesUserGroup(species.getId().toString());
			if (userGroups != null) {
				for (UserGroupIbp ug : userGroups) {
					UserGroupMailData ugMailData = new UserGroupMailData();
					ugMailData.setId(ug.getId());
					ugMailData.setIcon(ug.getIcon());
					ugMailData.setName(ug.getName());
					ugMailData.setWebAddress(ug.getWebAddress());
					userGroupData.add(ugMailData);
				}
			}

			MailData payload = new MailData();
			payload.setUserGroupData(userGroupData);
			payload.setSpeciesData(speciesData);
			return payload;
		} catch (Exception e) {
			logger.error("Couldn't build mail data for species {}: {}", species.getId(), e.getMessage());
		}
		return null;
	}
}
