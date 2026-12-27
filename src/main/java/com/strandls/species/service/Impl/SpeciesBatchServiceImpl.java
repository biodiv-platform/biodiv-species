package com.strandls.species.service.Impl;

import java.util.ArrayList;
import java.util.Date;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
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
import com.strandls.authentication_utility.util.AuthUtil;
import com.strandls.dataTable.controllers.DataTableServiceApi;
import com.strandls.dataTable.pojo.BulkDTO;
import com.strandls.dataTable.pojo.DataTableWkt;
import com.strandls.observation.controller.ObservationServiceApi;
import com.strandls.observation.pojo.Language;
import com.strandls.resource.controllers.LicenseControllerApi;
import com.strandls.resource.controllers.ResourceServicesApi;
import com.strandls.resource.pojo.License;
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
import com.strandls.species.pojo.SpeciesBatchUploadRow;
import com.strandls.species.pojo.SpeciesBatchUploadStarted;
import com.strandls.species.pojo.SpeciesField;
import com.strandls.species.pojo.SpeciesFieldUpdateData;
import com.strandls.species.service.SpeciesBatchService;
import com.strandls.species.service.SpeciesServices;
import com.strandls.species.util.PropertyFileUtil;
import com.strandls.species.util.SpeciesBatchParser;
import com.strandls.species.util.SpeciesBatchUploadThread;
import com.strandls.taxonomy.controllers.SpeciesServicesApi;
import com.strandls.taxonomy.controllers.TaxonomyServicesApi;
import com.strandls.taxonomy.pojo.TaxonomyDefinition;
import com.strandls.user.controller.UserServiceApi;
import com.strandls.user.pojo.EsLocationListParams;
import com.strandls.user.pojo.User;
import com.strandls.user.pojo.UserListData;
import com.strandls.user.pojo.UserMappingList;
import com.strandls.userGroup.controller.UserGroupServiceApi;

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
	public static final String DEFAULT_STATUS = "UNDER_CREATION";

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
	private SpeciesHelper speciesHelper;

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
	public SpeciesBatchUploadStarted upload(HttpServletRequest request, SpeciesBatchUploadRequest uploadRequest) {

		// The rows are the preview's checked payloads; no preview lookup is repeated
		// here
		CommonProfile profile = requireAdmin(request);
		if (uploadRequest == null || uploadRequest.getRows() == null || uploadRequest.getRows().isEmpty())
			throw new IllegalArgumentException("No rows to upload");

		Long uploaderId = Long.parseLong(profile.getId());
		String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);

		// Optional datatable: checked and created before any row is saved, so a failure
		// saves nothing
		Long dataTableId = null;
		if (uploadRequest.getDataTable() != null) {
			validateDataTable(uploadRequest.getDataTable());
			dataTableId = createDataTable(authHeader, uploadRequest.getDataTable(), uploaderId);
		}

		List<SpeciesBatchUploadRow> rows = new ArrayList<>(uploadRequest.getRows());
		SpeciesBatchUploadThread uploadThread = new SpeciesBatchUploadThread(rows, uploaderId, dataTableId, request,
				headers, writer, speciesDao, referenceDao, dataTableItemDao, speciesServices, speciesHelper,
				resourceServices, sgroupServices, ugService, logActivity, cacheConfig);
		Thread thread = new Thread(uploadThread);
		thread.start();
		return new SpeciesBatchUploadStarted(rows.size(), dataTableId);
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

	/** The taxon's species page that isn't deleted, or null */
	private Species findPageOfTaxon(Long taxonConceptId) {
		Species page = speciesDao.findByTaxonId(taxonConceptId);
		return page == null || Boolean.TRUE.equals(page.getIsDeleted()) ? null : page;
	}

	/** The caller's profile, if they are an admin */
	private static CommonProfile requireAdmin(HttpServletRequest request) {
		CommonProfile profile = AuthUtil.getProfileFromRequest(request);
		JSONArray roles = profile == null ? null : (JSONArray) profile.getAttribute("roles");
		if (roles == null || !roles.contains("ROLE_ADMIN"))
			throw new SecurityException("Only admins can batch upload species pages");
		return profile;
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