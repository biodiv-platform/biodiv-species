package com.strandls.species.service.Impl;

import java.util.ArrayList;
import java.util.Date;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.pac4j.core.profile.CommonProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.inject.Inject;
import com.strandls.activity.pojo.MailData;
import com.strandls.activity.pojo.SpeciesMailData;
import com.strandls.activity.pojo.UserGroupMailData;
import com.strandls.authentication_utility.util.AuthUtil;
import com.strandls.dataTable.controllers.DataTableServiceApi;
import com.strandls.dataTable.pojo.BulkDTO;
import com.strandls.dataTable.pojo.DataTableWkt;
import com.strandls.observation.controller.ObservationServiceApi;
import com.strandls.observation.pojo.Language;
import com.strandls.resource.controllers.LicenseControllerApi;
import com.strandls.resource.controllers.ResourceServicesApi;
import com.strandls.resource.pojo.License;
import com.strandls.resource.pojo.Resource;
import com.strandls.resource.pojo.ResourceData;
import com.strandls.species.Headers;
import com.strandls.species.config.CacheConfig;
import com.strandls.species.dao.DataTableItemDao;
import com.strandls.species.dao.FieldHeaderDao;
import com.strandls.species.dao.FieldNewDao;
import com.strandls.species.dao.ReferenceDao;
import com.strandls.species.dao.SpeciesDao;
import com.strandls.species.dao.SpeciesFieldDao;
import com.strandls.species.pojo.DataTableItem;
import com.strandls.species.pojo.FieldHeader;
import com.strandls.species.pojo.FieldNew;
import com.strandls.species.pojo.Reference;
import com.strandls.species.pojo.ReferenceCreateData;
import com.strandls.species.pojo.Species;
import com.strandls.species.pojo.SpeciesBatchContributor;
import com.strandls.species.pojo.SpeciesBatchDataTable;
import com.strandls.species.pojo.SpeciesBatchFieldCell;
import com.strandls.species.pojo.SpeciesBatchFieldValue;
import com.strandls.species.pojo.SpeciesBatchMedia;
import com.strandls.species.pojo.SpeciesBatchPreviewRequest;
import com.strandls.species.pojo.SpeciesBatchPreviewResult;
import com.strandls.species.pojo.SpeciesBatchPreviewRow;
import com.strandls.species.pojo.SpeciesBatchUploadRequest;
import com.strandls.species.pojo.SpeciesBatchUploadResult;
import com.strandls.species.pojo.SpeciesBatchUploadRow;
import com.strandls.species.pojo.SpeciesCreateData;
import com.strandls.species.pojo.SpeciesField;
import com.strandls.species.pojo.SpeciesFieldUpdateData;
import com.strandls.species.pojo.SpeciesResourcesPreData;
import com.strandls.species.service.SpeciesBatchService;
import com.strandls.species.service.SpeciesServices;
import com.strandls.species.util.AppUtil;
import com.strandls.species.util.PropertyFileUtil;
import com.strandls.species.util.SpeciesBatchParser;
import com.strandls.taxonomy.controllers.SpeciesServicesApi;
import com.strandls.taxonomy.controllers.TaxonomyServicesApi;
import com.strandls.taxonomy.pojo.TaxonomyDefinition;
import com.strandls.taxonomy.pojo.SpeciesGroup;
import com.strandls.user.controller.UserServiceApi;
import com.strandls.user.pojo.EsLocationListParams;
import com.strandls.user.pojo.User;
import com.strandls.user.pojo.UserListData;
import com.strandls.user.pojo.UserMappingList;
import com.strandls.userGroup.controller.UserGroupServiceApi;
import com.strandls.userGroup.pojo.UserGroupIbp;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.GenericType;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import net.minidev.json.JSONArray;

/**
 * Read-only preview of the species batch upload. Every lookup is cached for the
 * duration of one call, since many rows share contributors, taxa and fields.
 */
public class SpeciesBatchServiceImpl implements SpeciesBatchService {

	private final Logger logger = LoggerFactory.getLogger(SpeciesBatchServiceImpl.class);

	/**
	 * Status of every species field the batch upload adds; not taken from the sheet
	 */
	static final String DEFAULT_STATUS = "UNDER_CREATION";

	private static final String USER_INDEX = "extended_user";
	private static final String USER_INDEX_TYPE = "_doc";

	@Inject
	private FieldNewDao fieldNewDao;

	@Inject
	private FieldHeaderDao fieldHeaderDao;

	@Inject
	private SpeciesFieldDao speciesFieldDao;

	@Inject
	private UserServiceApi userService;

	@Inject
	private LicenseControllerApi licenseService;

	@Inject
	private ObservationServiceApi observationService;

	@Inject
	private Headers headers;

	// ---- used by upload() -----------------------------------------------------

	@Inject
	private SpeciesBatchWriter writer;

	@Inject
	private SpeciesDao speciesDao;

	@Inject
	private SpeciesServices speciesServices;

	@Inject
	private CacheConfig cacheConfig;

	@Inject
	private LogActivities logActivity;

	@Inject
	private SpeciesServicesApi sgroupServices;

	@Inject
	private ResourceServicesApi resourceServices;

	@Inject
	private UserGroupServiceApi ugService;

	@Inject
	private ReferenceDao referenceDao;

	@Inject
	private TaxonomyServicesApi taxonomyService;

	@Inject
	private DataTableServiceApi dataTableService;

	@Inject
	private DataTableItemDao dataTableItemDao;

	private final Long defaultLanguageId = Long
			.parseLong(PropertyFileUtil.fetchProperty("config.properties", "defaultLanguageId"));

	private final Set<Long> blackListSFId = parseIds(
			PropertyFileUtil.fetchProperty("config.properties", "blackListSFId"));

	@Override
	public List<SpeciesBatchPreviewResult> preview(HttpServletRequest request,
			SpeciesBatchPreviewRequest previewRequest) {

		requireAdmin(request);

		if (previewRequest == null || previewRequest.getRows() == null || previewRequest.getRows().isEmpty())
			throw new IllegalArgumentException("No rows to preview");
		if (previewRequest.getRows().size() > MAX_PREVIEW_ROWS)
			throw new IllegalArgumentException(
					"Too many rows: " + previewRequest.getRows().size() + " (max " + MAX_PREVIEW_ROWS + ")");

		Lookups lookups = new Lookups(request.getHeader(HttpHeaders.AUTHORIZATION));

		List<SpeciesBatchPreviewResult> results = new ArrayList<>();
		for (SpeciesBatchPreviewRow row : previewRequest.getRows()) {
			try {
				results.add(previewRow(row, lookups));
			} catch (Exception e) {
				logger.error("Batch preview failed for row {}: {}", row.getRowNumber(), e.getMessage());
				SpeciesBatchPreviewResult failed = new SpeciesBatchPreviewResult();
				failed.setRowNumber(row.getRowNumber());
				failed.setScientificName(row.getScientificName());
				failed.getErrors().add("Couldn't check this row: " + e.getMessage());
				results.add(failed);
			}
		}
		return results;
	}

	// ---- upload ----------------------------------------------------------------

	@Override
	public List<SpeciesBatchUploadResult> upload(HttpServletRequest request, SpeciesBatchUploadRequest uploadRequest) {

		// The rows are the preview's checked payloads; no preview lookup is repeated
		// here
		CommonProfile profile = requireAdmin(request);
		if (uploadRequest == null || uploadRequest.getRows() == null || uploadRequest.getRows().isEmpty())
			throw new IllegalArgumentException("No rows to upload");
		if (uploadRequest.getRows().size() > MAX_PREVIEW_ROWS)
			throw new IllegalArgumentException(
					"Too many rows: " + uploadRequest.getRows().size() + " (max " + MAX_PREVIEW_ROWS + ")");

		Long uploaderId = Long.parseLong(profile.getId());
		String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);

		// Optional datatable: checked and created before any row is saved, so a failure
		// saves nothing. Later requests of the same upload send the id they got back.
		Long dataTableId = uploadRequest.getDataTableId();
		if (uploadRequest.getDataTable() != null) {
			if (dataTableId != null)
				throw new IllegalArgumentException("Send either dataTable or dataTableId, not both");
			validateDataTable(uploadRequest.getDataTable());
			dataTableId = createDataTable(authHeader, uploadRequest.getDataTable(), uploaderId);
		}

		Map<Long, Species> pages = new HashMap<>();
		Map<Long, MailData> mailData = new HashMap<>();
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

		for (SpeciesBatchUploadRow row : uploadRequest.getRows()) {
			SpeciesBatchUploadResult result = new SpeciesBatchUploadResult(row.getRowNumber(), row.getScientificName(),
					row.getSpeciesId(), null, null);
			result.setDataTableId(dataTableId);
			results.add(result);

			String problem = payloadProblem(row);
			if (problem != null) {
				result.setStatus(SpeciesBatchUploadResult.SKIPPED);
				result.setMessage(problem);
				continue;
			}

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
						existingId = createPage(request, row);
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
			row.getFieldPayloads().forEach(p -> p.setSfStatus(DEFAULT_STATUS));

			try {
				List<Long> ids = writer.saveRow(page.getId(), uploaderId, row.getFieldPayloads());
				result.setSpeciesFieldIds(ids);
				result.setStatus(SpeciesBatchUploadResult.SAVED);
				changedPages.add(page.getId());
				if (created)
					result.setMessage("New species page created");
				if (!addCommonReferences(request, page.getId(), row.getReferences(), pageReferences))
					result.setMessage((created ? "New species page created. " : "")
							+ "Species fields saved, but the common references couldn't be added");
				if (dataTableId != null)
					addToDataTable(dataTableId, page, row, result);
				if (row.getMedia() != null && !row.getMedia().isEmpty()) {
					pageMedia.computeIfAbsent(page.getId(), id -> new ArrayList<>()).addAll(row.getMedia());
					pageMediaRows.computeIfAbsent(page.getId(), id -> new ArrayList<>()).add(result);
				}
				// logRowActivity(request, authHeader, page, row, ids, mailData);
			} catch (Exception e) {
				logger.error("Batch upload failed for row {}: {}", row.getRowNumber(), e.getMessage());
				result.setStatus(SpeciesBatchUploadResult.FAILED);
				result.setMessage("Couldn't save this row: " + e.getMessage());
			}
		}

		// Media: one gallery update per page, keeping the media the page already has
		for (Map.Entry<Long, List<SpeciesBatchMedia>> entry : pageMedia.entrySet()) {
			Long speciesId = entry.getKey();
			if (!attachMedia(request, speciesId, entry.getValue())) {
				for (SpeciesBatchUploadResult result : pageMediaRows.get(speciesId)) {
					String message = result.getMessage();
					result.setMessage((message == null ? "" : message + ". ")
							+ "Species fields saved, but the media couldn't be added to the gallery");
				}
			}
			// The gallery update changed the page (representative image); don't overwrite
			// it below
			pages.put(speciesId, speciesDao.findById(speciesId));
		}

		// Once per page, not once per field: last revised date, page cache, search
		// index
		for (Long speciesId : changedPages)
			refreshPage(pages.get(speciesId));

		return results;
	}

	// ---- datatable -------------------------------------------------------------

	/** Checks the optional datatable details; problems are a bad request */
	private static void validateDataTable(SpeciesBatchDataTable dataTable) {
		if (SpeciesBatchParser.isBlank(dataTable.getTitle()))
			throw new IllegalArgumentException("Datatable title is required");
		if (SpeciesBatchParser.isBlank(dataTable.getSummary()))
			throw new IllegalArgumentException("Datatable summary is required");
		if (dataTable.getSummary().trim().length() > SpeciesBatchDataTable.MAX_SUMMARY_LENGTH)
			throw new IllegalArgumentException(
					"Datatable summary is longer than " + SpeciesBatchDataTable.MAX_SUMMARY_LENGTH + " characters");
		List<Long> groups = dataTable.getTaxonomicCoverageGroupIds();
		if (groups == null || groups.stream().noneMatch(id -> id != null))
			throw new IllegalArgumentException("Datatable needs at least one species group (taxonomic coverage)");
	}

	/**
	 * Creates the SPECIES datatable of this upload in biodiv-datatable. Anything it
	 * doesn't send (license, location, file) gets that service's defaults.
	 *
	 * @throws IllegalStateException if the datatable couldn't be created
	 */
	private Long createDataTable(String authHeader, SpeciesBatchDataTable details, Long uploaderId) {
		BulkDTO bulkDto = new BulkDTO();
		bulkDto.setTitle(details.getTitle().trim());
		bulkDto.setSummary(details.getSummary().trim());
		bulkDto.setContributors(details.getPartyContributorId() != null ? details.getPartyContributorId() : uploaderId);
		bulkDto.setSpeciesGroup(details.getTaxonomicCoverageGroupIds().stream().filter(id -> id != null).distinct()
				.map(String::valueOf).collect(Collectors.joining(",")));
		bulkDto.setCreatedOn(new Date());
		bulkDto.setDataTableType(DataTableItem.TYPE_SPECIES);
		DataTableWkt dataTable;
		try {
			dataTableService = headers.addDataTableHeader(dataTableService, authHeader);
			dataTable = dataTableService.createDataTable(bulkDto);
		} catch (Exception e) {
			logger.error("Datatable creation failed: {}", e.getMessage());
			throw new IllegalStateException("Couldn't create the datatable, nothing was saved: " + e.getMessage());
		}
		if (dataTable == null || dataTable.getId() == null)
			throw new IllegalStateException("Couldn't create the datatable, nothing was saved: no id returned");
		return dataTable.getId();
	}

	/**
	 * Lists a saved row's species page in data_table_item (once per page).
	 * The row stays saved if this fails; its message says so.
	 */
	private void addToDataTable(Long dataTableId, Species page, SpeciesBatchUploadRow row,
			SpeciesBatchUploadResult result) {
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
	 * Adds media from the user's My Uploads to the species page gallery, with the
	 * same service call as PUT on the page's gallery (the site's "edit gallery").
	 * That call replaces the whole gallery, so the page's current media are sent
	 * along unchanged. A file already in the gallery or listed twice is added once.
	 * Returns false if adding them failed; the gallery is then left as it was.
	 */
	private boolean attachMedia(HttpServletRequest request, Long speciesId, List<SpeciesBatchMedia> media) {
		try {
			// Read straight from the resource service: an error here must stop the update,
			// or the gallery would be replaced by the new media alone
			List<ResourceData> existing = resourceServices.getImageResource("SPECIES", speciesId.toString());

			List<SpeciesResourcesPreData> gallery = new ArrayList<>();
			Set<String> paths = new HashSet<>();
			if (existing != null) {
				for (ResourceData data : existing) {
					Resource r = data == null ? null : data.getResource();
					if (r == null)
						continue;
					gallery.add(new SpeciesResourcesPreData(r.getFileName(), r.getUrl(), r.getType(),
							r.getDescription(), r.getRating(), r.getLicenseId(), r.getContributor(), null, null));
					if (r.getFileName() != null)
						paths.add(r.getFileName());
				}
			}

			int added = 0;
			for (SpeciesBatchMedia m : media) {
				if (m == null || SpeciesBatchParser.isBlank(m.getPath()) || !paths.add(m.getPath()))
					continue;
				gallery.add(new SpeciesResourcesPreData(m.getPath(), null, m.getType(), null, 0, m.getLicenseId(),
						m.getContributor(), null, null));
				added++;
			}
			if (added == 0)
				return true;

			return speciesServices.updateSpciesResources(request, speciesId, gallery) != null;
		} catch (Exception e) {
			logger.error("Couldn't add media to species {}: {}", speciesId, e.getMessage());
			return false;
		}
	}

	/**
	 * Adds the row's common references to the species page with the same service
	 * call as POST /v1/species/add/reference/{speciesId}, skipping ones the page
	 * already has. Returns false if adding them failed.
	 */
	private boolean addCommonReferences(HttpServletRequest request, Long speciesId, List<Reference> references,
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

		List<ReferenceCreateData> toAdd = new ArrayList<>();
		Set<String> keys = new HashSet<>();
		for (Reference reference : references) {
			if (reference == null || SpeciesBatchParser.isBlank(reference.getTitle()))
				continue;
			String key = referenceKey(reference.getTitle(), reference.getUrl());
			if (onPage.contains(key) || !keys.add(key))
				continue;
			String url = SpeciesBatchParser.isBlank(reference.getUrl()) ? null : reference.getUrl().trim();
			toAdd.add(new ReferenceCreateData(speciesId, reference.getTitle().trim(), url));
		}
		if (toAdd.isEmpty())
			return true;

		try {
			List<Reference> added = speciesServices.createReference(request, speciesId, toAdd);
			if (added == null)
				return false;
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
	 * Creates the taxon's species page with the same service call as POST
	 * /v1/species/add (the site's "create species page"). The title is the row's
	 * scientific name.
	 */
	private Long createPage(HttpServletRequest request, SpeciesBatchUploadRow row) {
		try {
			String title = SpeciesBatchParser.trim(row.getScientificName());
			return speciesServices.createSpeciesPage(request,
					new SpeciesCreateData(row.getTaxonConceptId(), title.isEmpty() ? null : title, null));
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

	/** The caller's profile, if they are an admin */
	private static CommonProfile requireAdmin(HttpServletRequest request) {
		CommonProfile profile = AuthUtil.getProfileFromRequest(request);
		JSONArray roles = profile == null ? null : (JSONArray) profile.getAttribute("roles");
		if (roles == null || !roles.contains("ROLE_ADMIN"))
			throw new SecurityException("Only admins can batch upload species pages");
		return profile;
	}

	/**
	 * One activity entry per row, listing its fields (the form logs one per field)
	 */
	private void logRowActivity(HttpServletRequest request, String authHeader, Species page, SpeciesBatchUploadRow row,
			List<Long> ids, Map<Long, MailData> mailData) {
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
		MailData mail = mailData.computeIfAbsent(page.getId(), id -> speciesMailData(request, page));
		logActivity.LogActivity(authHeader, description, page.getId(), page.getId(), "species", ids.get(0),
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
	private MailData speciesMailData(HttpServletRequest request, Species species) {
		try {
			SpeciesGroup speciesGroup = sgroupServices.getGroupId(species.getTaxonConceptId());
			Resource resourceData = species.getReprImageId() != null
					? resourceServices.getResourceDataById(species.getReprImageId().toString())
					: null;
			CommonProfile profile = AuthUtil.getProfileFromRequest(request);
			SpeciesMailData speciesData = new SpeciesMailData();
			speciesData.setAuthorId(Long.parseLong(profile.getId()));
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

	private SpeciesBatchPreviewResult previewRow(SpeciesBatchPreviewRow row, Lookups lookups) {
		SpeciesBatchPreviewResult result = new SpeciesBatchPreviewResult();
		List<String> errors = result.getErrors();
		List<String> warnings = result.getWarnings();
		result.setRowNumber(row.getRowNumber());
		result.setScientificName(SpeciesBatchParser.trim(row.getScientificName()));

		resolveSpeciesPage(row, result, lookups);
		resolveLanguage(row, result, lookups);

		// Contributor, Attribution and License belong to each species field
		// (resolveFields).
		// Row-wide values are optional fallbacks for fields that leave theirs blank;
		// they are
		// checked here once so a bad one is reported once, not once per field.
		if (!SpeciesBatchParser.isBlank(row.getContributor()))
			result.setContributors(resolveContributors(row.getContributor(), "", errors, lookups));
		result.setAttributions(SpeciesBatchParser.trim(row.getAttribution()));
		if (!SpeciesBatchParser.isBlank(row.getLicense())) {
			License license = resolveLicense(row.getLicense(), "", errors, lookups);
			if (license != null) {
				result.setLicenseId(license.getId());
				result.setLicenseName(license.getName());
			}
		}

		result.setStatus(DEFAULT_STATUS);

		// Common references: added to the species page itself on upload
		// (addCommonReferences),
		// not to each species field
		result.setReferences(SpeciesBatchParser.parseReferences(row.getReferences()));
		warnBadReferenceLinks(result.getReferences(), "", warnings);

		resolveFields(row, result, lookups);
		resolveMedia(row, result, lookups);
		if (result.getFields().isEmpty() && result.getMedia().isEmpty())
			warnings.add("No species field values or media in this row");

		if (errors.isEmpty())
			result.setFieldPayloads(buildPayloads(result));
		return result;
	}

	// ---- species page ------------------------------------------------------

	/**
	 * TaxonConceptId is required and must be a known taxon. SpeciesId is optional:
	 * <ul>
	 * <li>given: that page is filled; it must exist and belong to the same
	 * taxon</li>
	 * <li>blank: the taxon's page is filled, or a new page is created for the taxon
	 * on upload (newPage)</li>
	 * </ul>
	 */
	private void resolveSpeciesPage(SpeciesBatchPreviewRow row, SpeciesBatchPreviewResult result, Lookups lookups) {
		List<String> errors = result.getErrors();

		Long taxonId = SpeciesBatchParser.toLong(row.getTaxonConceptId());
		if (taxonId == null) {
			errors.add(SpeciesBatchParser.isBlank(row.getTaxonConceptId()) ? "TaxonConceptId missing"
					: "TaxonConceptId \"" + row.getTaxonConceptId().trim() + "\" isn't a number");
		} else {
			if (lookups.taxonName(taxonId) == null)
				errors.add("Taxon " + taxonId + " not found");
			else
				result.setTaxonConceptId(taxonId);
		}

		if (!SpeciesBatchParser.isBlank(row.getSpeciesId())) {
			Long speciesId = SpeciesBatchParser.toLong(row.getSpeciesId());
			if (speciesId == null) {
				errors.add("SpeciesId \"" + row.getSpeciesId().trim() + "\" isn't a number");
				return;
			}
			Species page = lookups.page(speciesId);
			if (page == null) {
				errors.add("Species page " + speciesId + " doesn't exist");
				return;
			}
			if (taxonId != null && !taxonId.equals(page.getTaxonConceptId()))
				errors.add(
						"Species page " + speciesId + " is for taxon " + page.getTaxonConceptId() + ", not " + taxonId);
			result.setSpeciesId(speciesId);
			return;
		}

		// No SpeciesId: use the taxon's page, or create one on upload
		if (result.getTaxonConceptId() == null)
			return;
		Species page = lookups.pageOfTaxon(taxonId);
		if (page != null) {
			result.setSpeciesId(page.getId());
			result.getWarnings().add("No SpeciesId: uses species page " + page.getId() + " of this taxon");
		} else {
			result.setNewPage(true);
			result.getWarnings().add("This taxon has no species page yet; a new one will be created");
		}
	}

	// ---- contributors ------------------------------------------------------

	/**
	 * Contributor emails of one cell resolved to users. Problems are added to
	 * errors, each starting with prefix (the field's label, or "" for the row-wide
	 * cell).
	 */
	private List<SpeciesBatchContributor> resolveContributors(String cell, String prefix, List<String> errors,
			Lookups lookups) {
		List<SpeciesBatchContributor> contributors = new ArrayList<>();
		List<String> emails = SpeciesBatchParser.splitList(cell);
		if (emails.isEmpty()) {
			errors.add(prefix + "Contributor missing");
			return contributors;
		}
		Set<Long> seen = new HashSet<>();
		for (String email : emails) {
			if (!SpeciesBatchParser.isEmail(email)) {
				errors.add(prefix + "Contributor \"" + email + "\" isn't an email address");
				continue;
			}
			UserLookup lookup = lookups.user(email);
			if (lookup.failed) {
				errors.add(prefix + "Couldn't look up contributor " + email + ", try again");
			} else if (lookup.contributor == null) {
				errors.add(prefix + "No user with email " + email);
			} else if (seen.add(lookup.contributor.getUserId())) {
				contributors.add(lookup.contributor);
			}
		}
		return contributors;
	}

	private static void warnBadReferenceLinks(List<Reference> references, String prefix, List<String> warnings) {
		for (Reference reference : references) {
			if (reference.getUrl() != null && !SpeciesBatchParser.isUrl(reference.getUrl()))
				warnings.add(prefix + "Reference link \"" + reference.getUrl() + "\" isn't an http(s) URL");
		}
	}

	// ---- license / language ------------------------------------------------

	/**
	 * License of one cell by id or name, or null with the problem added to errors
	 */
	private License resolveLicense(String rawCell, String prefix, List<String> errors, Lookups lookups) {
		String cell = SpeciesBatchParser.trim(rawCell);
		if (cell.isEmpty()) {
			errors.add(prefix + "License missing");
			return null;
		}
		List<License> licenses = lookups.licenses();
		if (licenses == null) {
			errors.add(prefix + "Couldn't load the license list, try again");
			return null;
		}
		Long id = SpeciesBatchParser.toLong(cell);
		String normalized = SpeciesBatchParser.normalize(cell);
		License license = licenses.stream().filter(l -> (id != null && id.equals(l.getId()))
				|| SpeciesBatchParser.normalize(l.getName()).equals(normalized)).findFirst().orElse(null);
		if (license == null)
			errors.add(prefix + "License \"" + cell + "\" not found");
		return license;
	}

	/** Language by name (case-insensitive) among all languages not marked dirty */
	private void resolveLanguage(SpeciesBatchPreviewRow row, SpeciesBatchPreviewResult result, Lookups lookups) {
		String cell = SpeciesBatchParser.trim(row.getLanguage());
		List<Language> languages = lookups.languages();

		if (cell.isEmpty()) {
			result.getErrors().add("Language missing");
			return;
		}
		if (languages == null) {
			result.getErrors().add("Couldn't load the language list, try again");
			return;
		}

		Language language = languages.stream().filter(l -> cell.equalsIgnoreCase(SpeciesBatchParser.trim(l.getName())))
				.findFirst().orElse(null);
		if (language == null) {
			result.getErrors().add("Language \"" + cell + "\" not found");
			return;
		}
		result.setLanguageId(language.getId());
		result.setLanguageName(language.getName());
	}

	// ---- fields ------------------------------------------------------------

	private void resolveFields(SpeciesBatchPreviewRow row, SpeciesBatchPreviewResult result, Lookups lookups) {
		List<SpeciesBatchFieldCell> values = row.getFields() == null ? new ArrayList<>() : row.getFields();
		Long speciesId = result.getSpeciesId();
		Long languageId = result.getLanguageId();
		// Content already on the page, as "fieldId:languageId": another language isn't
		// a duplicate
		Set<String> existing = speciesId == null ? new HashSet<>() : lookups.filledFields(speciesId);
		// Same key for every row of one page, including a page that is only created on
		// upload
		String pageKey = speciesId != null ? String.valueOf(speciesId)
				: result.getTaxonConceptId() != null ? "taxon-" + result.getTaxonConceptId() : null;
		String languageName = result.getLanguageName() != null ? result.getLanguageName() : "this language";
		Set<Long> seen = new HashSet<>();

		for (SpeciesBatchFieldCell value : values) {
			if (value == null || SpeciesBatchParser.isBlank(value.getValue()))
				continue;
			Long fieldId = value.getFieldId();
			FieldInfo field = fieldId == null ? null : lookups.field(fieldId);
			if (field == null) {
				result.getErrors().add("Species field " + fieldId + " doesn't exist");
				continue;
			}
			if (!field.isLeaf) {
				result.getErrors().add(field.label + " has sub-fields; map a sub-field instead");
				continue;
			}
			if (blackListSFId.contains(fieldId)) {
				result.getErrors().add(field.label + " isn't shown on species pages");
				continue;
			}
			if (!seen.add(fieldId)) {
				result.getWarnings().add(field.label + " is mapped more than once; each value is added");
			} else if (pageKey != null && languageId != null) {
				String fieldLanguage = fieldId + ":" + languageId;
				if (existing.contains(fieldLanguage))
					result.getWarnings()
							.add(field.label + " already has " + languageName + " content; this adds another entry");
				// Another row of this sheet for the same page, language and field
				Integer firstRow = lookups.sheetEntries.putIfAbsent(pageKey + ":" + fieldLanguage,
						result.getRowNumber());
				if (firstRow != null && !firstRow.equals(result.getRowNumber()))
					result.getWarnings().add(field.label + " is also filled in " + languageName + " in row " + firstRow
							+ " for this page; both are added");
			}

			result.getFields().add(resolveFieldDetails(row, result, value, field.label, lookups));
		}
	}

	// ---- media -------------------------------------------------------------

	/**
	 * The row's media files: each must be in the user's My Uploads (the UI matched
	 * the names and sent their paths) and be an image, video or audio file. Every
	 * file of the row gets the row's media license (required when there is media)
	 * and contributor. A file can go to one species page only: once added, it moves
	 * out of My Uploads.
	 */
	private void resolveMedia(SpeciesBatchPreviewRow row, SpeciesBatchPreviewResult result, Lookups lookups) {
		List<SpeciesBatchMedia> cells = row.getMedia() == null ? new ArrayList<>() : row.getMedia();
		if (cells.isEmpty())
			return;
		List<String> errors = result.getErrors();
		List<String> warnings = result.getWarnings();

		Long licenseId = null;
		String licenseName = null;
		License license = resolveLicense(row.getMediaLicense(), "Media: ", errors, lookups);
		if (license != null) {
			licenseId = license.getId();
			licenseName = license.getName();
		}
		String contributor = SpeciesBatchParser.trim(row.getMediaContributor());

		String pageKey = result.getSpeciesId() != null ? String.valueOf(result.getSpeciesId())
				: result.getTaxonConceptId() != null ? "taxon-" + result.getTaxonConceptId() : null;
		Set<String> seen = new HashSet<>();

		for (SpeciesBatchMedia cell : cells) {
			if (cell == null || SpeciesBatchParser.isBlank(cell.getName()))
				continue;
			String name = cell.getName().trim();
			if (Boolean.TRUE.equals(cell.getUploading())) {
				errors.add("Media \"" + name
						+ "\" is still uploading; wait for it in the Media uploader, then check again");
				continue;
			}
			if (SpeciesBatchParser.isBlank(cell.getPath())) {
				errors.add("Media \"" + name + "\" isn't in My Uploads; add it in the Media uploader tab");
				continue;
			}
			String type = mediaType(cell.getType());
			if (type == null) {
				errors.add("Media \"" + name + "\" isn't an image, video or audio file");
				continue;
			}
			String path = cell.getPath().trim();
			if (!seen.add(path)) {
				warnings.add("Media \"" + name + "\" is listed more than once; it is added once");
				continue;
			}
			if (pageKey != null) {
				MediaUse first = lookups.mediaUses.putIfAbsent(path, new MediaUse(pageKey, result.getRowNumber()));
				if (first != null && !first.rowNumber.equals(result.getRowNumber())) {
					if (!first.pageKey.equals(pageKey)) {
						errors.add("Media \"" + name + "\" is also used in row " + first.rowNumber
								+ " for another species page; a file can go to one page only");
						continue;
					}
					warnings.add("Media \"" + name + "\" is also listed in row " + first.rowNumber
							+ " for this page; it is added once");
					continue;
				}
			}

			SpeciesBatchMedia media = new SpeciesBatchMedia();
			media.setName(name);
			media.setPath(path);
			media.setType(type);
			media.setLicenseId(licenseId);
			media.setLicenseName(licenseName);
			media.setContributor(contributor.isEmpty() ? null : contributor);
			result.getMedia().add(media);
		}
	}

	/**
	 * The mime type if it is an image, video or audio type (as My Uploads reports
	 * it), else null
	 */
	private static String mediaType(String type) {
		String t = SpeciesBatchParser.trim(type).toLowerCase(Locale.ROOT);
		if (t.startsWith("image") || t.startsWith("video") || t.startsWith("audio"))
			return t;
		return null;
	}

	/**
	 * This field's own contributors, attribution, license and references. A blank
	 * contributor, attribution or license cell falls back to the row-wide one
	 * (already checked in previewRow, so its problems aren't repeated here).
	 * Problems start with the field's label, so the preview says which field they
	 * belong to.
	 */
	private SpeciesBatchFieldValue resolveFieldDetails(SpeciesBatchPreviewRow row, SpeciesBatchPreviewResult result,
			SpeciesBatchFieldCell cell, String label, Lookups lookups) {
		SpeciesBatchFieldValue field = new SpeciesBatchFieldValue(cell.getFieldId(), label, cell.getValue().trim());
		String prefix = label + ": ";
		List<String> errors = result.getErrors();

		// Contributor (required)
		if (!SpeciesBatchParser.isBlank(cell.getContributor()))
			field.setContributors(resolveContributors(cell.getContributor(), prefix, errors, lookups));
		else if (!SpeciesBatchParser.isBlank(row.getContributor()))
			field.setContributors(new ArrayList<>(result.getContributors()));
		else
			errors.add(prefix + "Contributor missing");

		// Attribution (required)
		String attribution = !SpeciesBatchParser.isBlank(cell.getAttribution()) ? cell.getAttribution().trim()
				: SpeciesBatchParser.trim(row.getAttribution());
		if (attribution.isEmpty())
			errors.add(prefix + "Attribution missing");
		field.setAttributions(attribution);

		// License (required)
		if (!SpeciesBatchParser.isBlank(cell.getLicense())) {
			License license = resolveLicense(cell.getLicense(), prefix, errors, lookups);
			if (license != null) {
				field.setLicenseId(license.getId());
				field.setLicenseName(license.getName());
			}
		} else if (!SpeciesBatchParser.isBlank(row.getLicense())) {
			field.setLicenseId(result.getLicenseId());
			field.setLicenseName(result.getLicenseName());
		} else {
			errors.add(prefix + "License missing");
		}

		// References (optional): this field's own only; common references go on the
		// page
		List<Reference> own = SpeciesBatchParser.parseReferences(cell.getReferences());
		warnBadReferenceLinks(own, prefix, result.getWarnings());
		field.setReferences(own);

		return field;
	}

	/** One create payload per species field, each with that field's own details */
	private List<SpeciesFieldUpdateData> buildPayloads(SpeciesBatchPreviewResult result) {
		List<SpeciesFieldUpdateData> payloads = new ArrayList<>();
		for (SpeciesBatchFieldValue field : result.getFields()) {
			List<Long> contributorIds = field.getContributors().stream().map(SpeciesBatchContributor::getUserId)
					.collect(Collectors.toList());
			payloads.add(new SpeciesFieldUpdateData(false, field.getFieldId(), null, field.getLicenseId(),
					field.getValue(), result.getStatus(), result.getLanguageId(), field.getAttributions(),
					new ArrayList<>(), contributorIds, field.getReferences()));
		}
		return payloads;
	}

	private static Set<Long> parseIds(String value) {
		if (SpeciesBatchParser.isBlank(value))
			return new HashSet<>();
		return Arrays.stream(value.split(",")).map(SpeciesBatchParser::toLong).filter(id -> id != null)
				.collect(Collectors.toSet());
	}

	// ---- per-request lookups -------------------------------------------------

	private static class FieldInfo {
		private final String label;
		private final boolean isLeaf;

		FieldInfo(String label, boolean isLeaf) {
			this.label = label;
			this.isLeaf = isLeaf;
		}
	}

	/** First row of a request that uses a media file, and its species page */
	private static class MediaUse {
		private final String pageKey;
		private final Integer rowNumber;

		MediaUse(String pageKey, Integer rowNumber) {
			this.pageKey = pageKey;
			this.rowNumber = rowNumber;
		}
	}

	private static class UserLookup {
		private final SpeciesBatchContributor contributor;
		private final boolean failed;

		UserLookup(SpeciesBatchContributor contributor, boolean failed) {
			this.contributor = contributor;
			this.failed = failed;
		}
	}

	/** Caches for one preview call */
	private class Lookups {
		private final String authHeader;

		private final Map<String, UserLookup> users = new HashMap<>();
		private final Map<Long, Set<String>> filledFields = new HashMap<>();
		/**
		 * "speciesId:fieldId:languageId" -> first sheet row that fills it, across this
		 * request
		 */
		private final Map<String, Integer> sheetEntries = new HashMap<>();
		/**
		 * My Uploads path -> first row (and its page) that uses it, across this request
		 */
		private final Map<String, MediaUse> mediaUses = new HashMap<>();
		private final Map<Long, FieldInfo> fields = new HashMap<>();
		private final Map<Long, Optional<String>> taxa = new HashMap<>();
		private final Map<Long, Optional<Species>> pages = new HashMap<>();
		private final Map<Long, Optional<Species>> taxonPages = new HashMap<>();
		private List<License> licenses;
		private boolean licensesLoaded;
		private List<Language> languages;
		private boolean languagesLoaded;

		Lookups(String authHeader) {
			this.authHeader = authHeader;
		}

		/** The taxon's name, or null if there is no such taxon */
		String taxonName(Long taxonId) {
			return taxa.computeIfAbsent(taxonId, id -> {
				try {
					taxonomyService = headers.addTaxonomyHeader(taxonomyService, authHeader);
					TaxonomyDefinition taxon = taxonomyService.getTaxonomyConceptName(id.toString());
					return Optional.ofNullable(taxon == null ? null : taxon.getName());
				} catch (Exception e) {
					// The taxonomy API answers an unknown id with an error, so treat it as not
					// found
					logger.error("Taxon lookup failed for {}: {}", id, e.getMessage());
					return Optional.<String>empty();
				}
			}).orElse(null);
		}

		/** The species page with this id that isn't deleted, or null */
		Species page(Long speciesId) {
			return pages.computeIfAbsent(speciesId, id -> {
				Species page = speciesDao.findById(id);
				return Optional.ofNullable(page == null || Boolean.TRUE.equals(page.getIsDeleted()) ? null : page);
			}).orElse(null);
		}

		/** The taxon's species page that isn't deleted, or null */
		Species pageOfTaxon(Long taxonId) {
			return taxonPages.computeIfAbsent(taxonId, id -> Optional.ofNullable(findPageOfTaxon(id))).orElse(null);
		}

		UserLookup user(String email) {
			return users.computeIfAbsent(email.toLowerCase(Locale.ROOT), this::findUser);
		}

		private UserLookup findUser(String email) {
			try {
				userService = headers.addUserHeader(userService, authHeader);
				UserListData data = userService.userList(USER_INDEX, USER_INDEX_TYPE, 10, 0, null, null, null, null,
						null, null, null, null, null, null, null, null, null, null, null, null, null, email, null, null,
						null, null, null, null, null, null, new EsLocationListParams());
				List<User> hits = new ArrayList<>();
				if (data != null && data.getUserList() != null) {
					for (UserMappingList mapping : data.getUserList()) {
						User user = mapping.getUser();
						if (user != null && user.getId() != null && !Boolean.TRUE.equals(user.getIsDeleted()))
							hits.add(user);
					}
				}
				// the ES search isn't an exact match, so insist on the same address
				User match = hits.stream().filter(u -> email.equalsIgnoreCase(u.getEmail())).findFirst().orElse(null);
				if (match == null && hits.size() == 1 && hits.get(0).getEmail() == null)
					match = hits.get(0);
				if (match == null)
					return new UserLookup(null, false);
				String name = SpeciesBatchParser.isBlank(match.getName()) ? email : match.getName().trim();
				return new UserLookup(new SpeciesBatchContributor(email, match.getId(), name), false);
			} catch (Exception e) {
				logger.error("User lookup failed for {}: {}", email, e.getMessage());
				return new UserLookup(null, true);
			}
		}

		/**
		 * Existing (not deleted) species field content of a page, as
		 * "fieldId:languageId"
		 */
		Set<String> filledFields(Long speciesId) {
			return filledFields.computeIfAbsent(speciesId, id -> {
				List<SpeciesField> existing = speciesFieldDao.findBySpeciesId(id);
				if (existing == null)
					return new HashSet<>();
				return existing.stream().filter(sf -> !Boolean.TRUE.equals(sf.getIsDeleted()))
						.map(sf -> sf.getFieldId() + ":"
								+ (sf.getLanguageId() != null ? sf.getLanguageId() : defaultLanguageId))
						.collect(Collectors.toSet());
			});
		}

		FieldInfo field(Long fieldId) {
			if (!fields.containsKey(fieldId)) {
				FieldNew field = fieldNewDao.findById(fieldId);
				if (field == null) {
					fields.put(fieldId, null);
				} else {
					List<FieldNew> children = fieldNewDao.findByParentId(fieldId);
					fields.put(fieldId, new FieldInfo(label(field), children == null || children.isEmpty()));
				}
			}
			return fields.get(fieldId);
		}

		/**
		 * "Concept > Category > Sub-category" (joined with a single right angle quote)
		 * in the default language
		 */
		private String label(FieldNew field) {
			List<String> reversed = new ArrayList<>();
			FieldNew current = field;
			Set<Long> visited = new HashSet<>();
			while (current != null && visited.add(current.getId())) {
				FieldHeader header = fieldHeaderDao.findByFieldIdAndLanguageId(current.getId(), defaultLanguageId);
				String name = header != null && !SpeciesBatchParser.isBlank(header.getHeader()) ? header.getHeader()
						: current.getHeader();
				reversed.add(0, SpeciesBatchParser.isBlank(name) ? "Field " + current.getId() : name.trim());
				current = current.getParentId() == null ? null : fieldNewDao.findById(current.getParentId());
			}
			return String.join(" \u203A ", reversed);
		}

		List<License> licenses() {
			if (!licensesLoaded) {
				licensesLoaded = true;
				try {
					licenseService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
					licenses = licenseService.getAllLicenses();
				} catch (Exception e) {
					logger.error("License list failed: {}", e.getMessage());
				}
			}
			return licenses;
		}

		List<Language> languages() {
			if (!languagesLoaded) {
				languagesLoaded = true;
				try {
					// GET /v1/observation/language?isDirty=false: the list the UI's axGetLangList
					// uses.
					// The generated getLanguaes() declares a single Language, so read the list
					// directly.
					com.strandls.observation.ApiClient client = observationService.getApiClient();
					languages = client.getHttpClient().target(client.getBasePath()).path("/v1/observation/language")
							.queryParam("isDirty", false).request(MediaType.APPLICATION_JSON)
							.header(HttpHeaders.AUTHORIZATION, authHeader).get(new GenericType<List<Language>>() {
							});
				} catch (Exception e) {
					logger.error("Language list failed: {}", e.getMessage());
				}
			}
			return languages;
		}
	}
}