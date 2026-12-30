package com.strandls.species.service.Impl;

import java.util.ArrayList;
import java.util.Date;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.strandls.authentication_utility.util.AuthUtil;
import com.strandls.dataTable.controllers.DataTableServiceApi;
import com.strandls.dataTable.pojo.BulkDTO;
import com.strandls.dataTable.pojo.DataTableWkt;
import com.strandls.esmodule.controllers.EsServicesApi;
import com.strandls.esmodule.pojo.MapAndBoolQuery;
import com.strandls.esmodule.pojo.MapDocument;
import com.strandls.esmodule.pojo.MapResponse;
import com.strandls.esmodule.pojo.MapSearchParams;
import com.strandls.esmodule.pojo.MapSearchQuery;
import com.strandls.observation.controller.ObservationServiceApi;
import com.strandls.observation.pojo.Language;
import com.strandls.resource.controllers.LicenseControllerApi;
import com.strandls.resource.controllers.ResourceServicesApi;
import com.strandls.resource.pojo.License;
import com.strandls.species.Headers;
import com.strandls.species.config.CacheConfig;
import com.strandls.species.dao.DataTableItemDao;
import com.strandls.species.dao.ReferenceDao;
import com.strandls.species.dao.SpeciesDao;
import com.strandls.species.pojo.DataTableItem;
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
import com.strandls.species.pojo.SpeciesFieldUpdateData;
import com.strandls.species.pojo.SpeciesResourceData;
import com.strandls.species.service.SpeciesBatchService;
import com.strandls.species.service.SpeciesServices;
import com.strandls.species.util.PropertyFileUtil;
import com.strandls.species.util.SpeciesBatchParser;
import com.strandls.species.util.SpeciesBatchUploadThread;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.GenericType;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import net.minidev.json.JSONArray;

/**
 * Read-only preview of the species batch upload. Every lookup is cached for the
 * duration of one call, since many rows share contributors.
 */
public class SpeciesBatchServiceImpl implements SpeciesBatchService {

	private final Logger logger = LoggerFactory.getLogger(SpeciesBatchServiceImpl.class);

	/**
	 * Status of every species field the batch upload adds; not taken from the sheet
	 */
	public static final String DEFAULT_STATUS = "UNDER_CREATION";

	private static final String USER_INDEX = "extended_user";
	private static final String USER_EMAIL = "user.email.keyword";
	private static final String INDEX_TYPE = "_doc";

	/** Values per bulk search request */
	private static final int BULK_SEARCH_SIZE = 1000;

	@Inject
	private EsServicesApi esService;

	@Inject
	private ObjectMapper objectMapper;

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
	private ResourceServicesApi resourceServices;

	@Inject
	private ReferenceDao referenceDao;

	@Inject
	private DataTableServiceApi dataTableService;

	@Inject
	private DataTableItemDao dataTableItemDao;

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
		lookups.defaultLicenseId = previewRequest.getDefaultLicenseId();
		lookups.loadUsers(previewRequest.getRows());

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
				resourceServices, logActivity, cacheConfig);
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

		resolveSpeciesPage(row, result);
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
			License license = resolveLicense(row.getLicense(), "", errors, result.getWarnings(), lookups);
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
	 * TaxonConceptId is required, SpeciesId is optional, and both must be numbers.
	 * Neither is looked up here: the upload checks a given SpeciesId, and with none
	 * uses the taxon's page or creates one.
	 */
	private void resolveSpeciesPage(SpeciesBatchPreviewRow row, SpeciesBatchPreviewResult result) {
		List<String> errors = result.getErrors();

		Long taxonId = SpeciesBatchParser.toLong(row.getTaxonConceptId());
		if (taxonId == null) {
			errors.add(SpeciesBatchParser.isBlank(row.getTaxonConceptId()) ? "TaxonConceptId missing"
					: "TaxonConceptId \"" + row.getTaxonConceptId().trim() + "\" isn't a number");
		} else {
			result.setTaxonConceptId(taxonId);
		}

		if (!SpeciesBatchParser.isBlank(row.getSpeciesId())) {
			Long speciesId = SpeciesBatchParser.toLong(row.getSpeciesId());
			if (speciesId == null)
				errors.add("SpeciesId \"" + row.getSpeciesId().trim() + "\" isn't a number");
			else
				result.setSpeciesId(speciesId);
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
	 * License of one cell by id or name. A blank one, one that isn't found, or any while
	 * the license list can't be loaded gets the site's default license, with a warning.
	 * Null, with the problem added to errors, only if there is no default to use.
	 */
	private License resolveLicense(String rawCell, String prefix, List<String> errors, List<String> warnings,
			Lookups lookups) {
		String cell = SpeciesBatchParser.trim(rawCell);
		List<License> licenses = lookups.licenses();

		String problem;
		if (cell.isEmpty()) {
			problem = "License missing";
		} else if (licenses == null) {
			problem = "Couldn't load the license list to check \"" + cell + "\"";
		} else {
			Long id = SpeciesBatchParser.toLong(cell);
			String normalized = SpeciesBatchParser.normalize(cell);
			License license = licenses.stream().filter(l -> (id != null && id.equals(l.getId()))
					|| SpeciesBatchParser.normalize(l.getName()).equals(normalized)).findFirst().orElse(null);
			if (license != null)
				return license;
			problem = "License \"" + cell + "\" not found";
		}

		License defaultLicense = lookups.defaultLicense();
		if (defaultLicense == null)
			errors.add(prefix + problem);
		else
			warnings.add(prefix + problem + "; the default license (" + defaultLicense.getName() + ") is used");
		return defaultLicense;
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

	/**
	 * Same key for every row of one species page. By taxon, since rows of one page
	 * can differ in whether they give its SpeciesId.
	 */
	private static String pageKey(SpeciesBatchPreviewResult result) {
		return result.getTaxonConceptId() == null ? null : "taxon-" + result.getTaxonConceptId();
	}

	private void resolveFields(SpeciesBatchPreviewRow row, SpeciesBatchPreviewResult result, Lookups lookups) {
		List<SpeciesBatchFieldCell> values = row.getFields() == null ? new ArrayList<>() : row.getFields();
		Long languageId = result.getLanguageId();
		String pageKey = pageKey(result);
		String languageName = result.getLanguageName() != null ? result.getLanguageName() : "this language";
		Set<Long> seen = new HashSet<>();

		for (SpeciesBatchFieldCell value : values) {
			if (value == null)
				continue;
			if (SpeciesBatchParser.isBlank(value.getValue())) {
				if (value.getMedia() != null && !value.getMedia().isEmpty())
					result.getWarnings().add((SpeciesBatchParser.isBlank(value.getLabel()) ? "Field " + value.getFieldId()
							: value.getLabel().trim()) + " has media but no text, so its media isn't added");
				continue;
			}
			Long fieldId = value.getFieldId();
			if (fieldId == null) {
				result.getErrors().add("Species field missing");
				continue;
			}
			// The name comes with the request, from the fields the UI lists for mapping
			String label = SpeciesBatchParser.isBlank(value.getLabel()) ? "Field " + fieldId : value.getLabel().trim();
			if (blackListSFId.contains(fieldId)) {
				result.getErrors().add(label + " isn't shown on species pages");
				continue;
			}
			if (!seen.add(fieldId)) {
				result.getWarnings().add(label + " is mapped more than once; each value is added");
			} else if (pageKey != null && languageId != null) {
				String fieldLanguage = fieldId + ":" + languageId;
				// Another row of this sheet for the same page, language and field
				Integer firstRow = lookups.sheetEntries.putIfAbsent(pageKey + ":" + fieldLanguage,
						result.getRowNumber());
				if (firstRow != null && !firstRow.equals(result.getRowNumber()))
					result.getWarnings().add(label + " is also filled in " + languageName + " in row " + firstRow
							+ " for this page; both are added");
			}

			result.getFields().add(resolveFieldDetails(row, result, value, label, lookups));
		}
	}

	// ---- media -------------------------------------------------------------

	/** The row's gallery files; see resolveMediaFiles */
	private void resolveMedia(SpeciesBatchPreviewRow row, SpeciesBatchPreviewResult result, Lookups lookups) {
		result.setMedia(resolveMediaFiles(row.getMedia(), pageKey(result), "the gallery", "Media", false, row, result,
				lookups));
	}

	/**
	 * Media files of the gallery or of one species field: each must be in the user's My
	 * Uploads (the UI matched the names and sent their paths) and be an image, video or
	 * audio file. Every file has its own license and contributor (from a media sheet),
	 * else the row's; a blank license gets the site's default. A file can go to one place
	 * only: once added, it moves out of My Uploads.
	 *
	 * @param place      identifies the gallery or field, null if the page isn't known
	 * @param placeName  how messages call it
	 * @param prefix     start of the messages, e.g. "Media" or "Brief: Media"
	 * @param imagesOnly species fields show images only
	 */
	private List<SpeciesBatchMedia> resolveMediaFiles(List<SpeciesBatchMedia> cells, String place, String placeName,
			String prefix, boolean imagesOnly, SpeciesBatchPreviewRow row, SpeciesBatchPreviewResult result,
			Lookups lookups) {
		List<SpeciesBatchMedia> files = new ArrayList<>();
		if (cells == null)
			return files;
		List<String> errors = result.getErrors();
		List<String> warnings = result.getWarnings();

		// Each different license cell is checked, and reported, once
		Map<String, Optional<License>> licenses = new HashMap<>();
		Set<String> seen = new HashSet<>();

		for (SpeciesBatchMedia cell : cells) {
			if (cell == null || SpeciesBatchParser.isBlank(cell.getName()))
				continue;
			String name = cell.getName().trim();
			String file = prefix + " \"" + name + "\"";
			if (Boolean.TRUE.equals(cell.getUploading())) {
				errors.add(file + " is still uploading; wait for it in the Media uploader, then check again");
				continue;
			}
			if (SpeciesBatchParser.isBlank(cell.getPath())) {
				errors.add(file + " isn't in My Uploads; add it in the Media uploader tab");
				continue;
			}
			String type = mediaType(cell.getType());
			if (type == null) {
				errors.add(file + " isn't an image, video or audio file");
				continue;
			}
			if (imagesOnly && !type.startsWith("image")) {
				errors.add(file + " isn't an image; species fields show images only");
				continue;
			}
			String path = cell.getPath().trim();
			if (!seen.add(path)) {
				warnings.add(file + " is listed more than once; it is added once");
				continue;
			}
			if (place != null) {
				MediaUse first = lookups.mediaUses.putIfAbsent(path,
						new MediaUse(place, placeName, result.getRowNumber()));
				if (first != null) {
					if (!first.place.equals(place)) {
						errors.add(file + " is also used in row " + first.rowNumber + " for " + first.placeName
								+ "; a file can be used in one place only");
					} else {
						warnings.add(file + " is also listed in row " + first.rowNumber
								+ " for this page; it is added once");
					}
					continue;
				}
			}

			SpeciesBatchMedia media = new SpeciesBatchMedia();
			media.setName(name);
			media.setPath(path);
			media.setType(type);
			String licenseCell = SpeciesBatchParser
					.trim(SpeciesBatchParser.isBlank(cell.getLicense()) ? row.getMediaLicense() : cell.getLicense());
			License license = licenses.computeIfAbsent(licenseCell,
					l -> Optional.ofNullable(resolveLicense(l, prefix + ": ", errors, warnings, lookups))).orElse(null);
			if (license != null) {
				media.setLicenseId(license.getId());
				media.setLicenseName(license.getName());
			}
			String contributor = SpeciesBatchParser.trim(
					SpeciesBatchParser.isBlank(cell.getContributor()) ? row.getMediaContributor() : cell.getContributor());
			media.setContributor(contributor.isEmpty() ? null : contributor);
			String caption = SpeciesBatchParser.trim(cell.getCaption());
			media.setCaption(caption.isEmpty() ? null : caption);
			files.add(media);
		}
		return files;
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
	 * This field's own contributors, attribution, license, references and images. A blank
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

		// License: the field's own, else the row-wide one, else the site's default
		if (SpeciesBatchParser.isBlank(cell.getLicense()) && !SpeciesBatchParser.isBlank(row.getLicense())) {
			field.setLicenseId(result.getLicenseId());
			field.setLicenseName(result.getLicenseName());
		} else {
			License license = resolveLicense(cell.getLicense(), prefix, errors, result.getWarnings(), lookups);
			if (license != null) {
				field.setLicenseId(license.getId());
				field.setLicenseName(license.getName());
			}
		}

		// References (optional): this field's own only; common references go on the
		// page
		List<Reference> own = SpeciesBatchParser.parseReferences(cell.getReferences());
		warnBadReferenceLinks(own, prefix, result.getWarnings());
		field.setReferences(own);

		// Images (optional). Every row adds an entry of its own for the field, so the row
		// is part of the place
		String pageKey = pageKey(result);
		field.setMedia(resolveMediaFiles(cell.getMedia(),
				pageKey == null ? null : pageKey + ":field-" + cell.getFieldId() + ":row-" + result.getRowNumber(),
				label, prefix + "Media", true, row, result, lookups));

		return field;
	}

	/** One create payload per species field, each with that field's own details */
	private List<SpeciesFieldUpdateData> buildPayloads(SpeciesBatchPreviewResult result) {
		List<SpeciesFieldUpdateData> payloads = new ArrayList<>();
		for (SpeciesBatchFieldValue field : result.getFields()) {
			List<Long> contributorIds = field.getContributors().stream().map(SpeciesBatchContributor::getUserId)
					.collect(Collectors.toList());
			List<SpeciesResourceData> resources = field.getMedia().stream()
					.map(m -> new SpeciesResourceData(m.getPath(), null, m.getType(), m.getCaption(), 0,
							m.getLicenseId(), m.getContributor()))
					.collect(Collectors.toList());
			payloads.add(new SpeciesFieldUpdateData(false, field.getFieldId(), null, field.getLicenseId(),
					field.getValue(), result.getStatus(), result.getLanguageId(), field.getAttributions(),
					resources, contributorIds, field.getReferences()));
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

	/** First row of a request that uses a media file, and the gallery or field it is for */
	private static class MediaUse {
		private final String place;
		private final String placeName;
		private final Integer rowNumber;

		MediaUse(String place, String placeName, Integer rowNumber) {
			this.place = place;
			this.placeName = placeName;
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

		/** Contributors by lower case email, found by loadUsers */
		private final Map<String, SpeciesBatchContributor> users = new HashMap<>();
		private boolean usersFailed;
		/**
		 * "page:fieldId:languageId" -> first sheet row that fills it, across this
		 * request
		 */
		private final Map<String, Integer> sheetEntries = new HashMap<>();
		/**
		 * My Uploads path -> first use of the file (its row and place), across this request
		 */
		private final Map<String, MediaUse> mediaUses = new HashMap<>();
		private Long defaultLicenseId;
		private List<License> licenses;
		private boolean licensesLoaded;
		private List<Language> languages;
		private boolean languagesLoaded;

		Lookups(String authHeader) {
			this.authHeader = authHeader;
		}

		/** Finds the user of every contributor email in the sheet with bulk searches */
		void loadUsers(List<SpeciesBatchPreviewRow> rows) {
			Set<Object> emails = new LinkedHashSet<>();
			for (SpeciesBatchPreviewRow row : rows) {
				addEmails(row.getContributor(), emails);
				if (row.getFields() != null)
					row.getFields().stream().filter(field -> field != null)
							.forEach(field -> addEmails(field.getContributor(), emails));
			}
			try {
				for (JsonNode document : searchInBulk(USER_INDEX, USER_EMAIL, emails)) {
					JsonNode user = document.path("user");
					if (!user.hasNonNull("id") || !user.hasNonNull("email") || user.path("isDeleted").asBoolean(false))
						continue;
					String email = user.get("email").asText().trim();
					String name = user.path("name").asText("").trim();
					users.putIfAbsent(email.toLowerCase(Locale.ROOT), new SpeciesBatchContributor(email,
							user.get("id").asLong(), name.isEmpty() || "null".equals(name) ? email : name));
				}
			} catch (Exception e) {
				logger.error("Bulk contributor search failed: {}", e.getMessage());
				usersFailed = true;
			}
		}

		/** The search is case sensitive, so look for the email as typed and in lower case */
		private void addEmails(String cell, Set<Object> emails) {
			for (String email : SpeciesBatchParser.splitList(cell)) {
				if (SpeciesBatchParser.isEmail(email)) {
					emails.add(email);
					emails.add(email.toLowerCase(Locale.ROOT));
				}
			}
		}

		/** Documents whose key is one of the values, a few requests for the whole sheet */
		private List<JsonNode> searchInBulk(String index, String key, Set<Object> values) throws Exception {
			List<JsonNode> documents = new ArrayList<>();
			List<Object> all = new ArrayList<>(values);
			for (int i = 0; i < all.size(); i += BULK_SEARCH_SIZE) {
				List<Object> batch = new ArrayList<>(all.subList(i, Math.min(i + BULK_SEARCH_SIZE, all.size())));
				MapAndBoolQuery anyOf = new MapAndBoolQuery();
				anyOf.setKey(key);
				anyOf.setValues(batch);
				MapSearchParams params = new MapSearchParams();
				params.setFrom(0);
				// Room for a few users sharing an email, e.g. deleted accounts
				params.setLimit(batch.size() * 5);
				MapSearchQuery query = new MapSearchQuery();
				query.setAndBoolQueries(new ArrayList<>(List.of(anyOf)));
				// The search service needs the other filters as empty lists, not null
				query.setOrBoolQueries(new ArrayList<>());
				query.setAndRangeQueries(new ArrayList<>());
				query.setOrRangeQueries(new ArrayList<>());
				query.setAndExistQueries(new ArrayList<>());
				query.setAndMatchPhraseQueries(new ArrayList<>());
				query.setOrMatchPhraseQueries(new ArrayList<>());
				query.setSearchParams(params);
				MapResponse response = esService.search(index, INDEX_TYPE, null, null, false, null, null, query);
				if (response == null || response.getDocuments() == null)
					continue;
				for (MapDocument document : response.getDocuments())
					documents.add(objectMapper.readTree(String.valueOf(document.getDocument())));
			}
			return documents;
		}

		UserLookup user(String email) {
			SpeciesBatchContributor user = users.get(email.toLowerCase(Locale.ROOT));
			return new UserLookup(user, user == null && usersFailed);
		}

		/** The site's default license, or null if there is none */
		License defaultLicense() {
			if (defaultLicenseId == null)
				return null;
			if (licenses() == null) {
				// Its name isn't known, but the id is all the upload needs
				License license = new License();
				license.setId(defaultLicenseId);
				license.setName("license " + defaultLicenseId);
				return license;
			}
			return licenses().stream().filter(l -> defaultLicenseId.equals(l.getId())).findFirst().orElse(null);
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