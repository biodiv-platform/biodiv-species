package com.strandls.species.pojo;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One spreadsheet row of the species batch upload, as mapped by the UI. Everything
 * except the species field values is the raw cell text: the preview parses and
 * validates it.
 *
 * <ul>
 * <li>taxonConceptId: taxon of the species page (required)</li>
 * <li>speciesId: id of the species page to fill (optional). When blank, the taxon's
 * existing page is used, or a new page is created for it on upload</li>
 * <li>language: language name (required)</li>
 * <li>references: optional, one per line or ; separated, each "Title | URL", "Title"
 * or "URL". Common references: added to the species page itself on upload.</li>
 * <li>fields: the species field values, each with its own contributor, attribution,
 * license and (optional) references</li>
 * <li>contributor, attribution, license: optional row-wide fallbacks, used only for a
 * field that leaves its own blank (sheets mapped the old way)</li>
 * <li>media: optional files from the user's My Uploads, matched by name to the Media
 * column; added to the species page gallery on upload</li>
 * <li>mediaLicense, mediaContributor: license (name or id) and contributor of every
 * media file of the row</li>
 * </ul>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpeciesBatchPreviewRow {

	private Integer rowNumber;
	private String scientificName;
	private String speciesId;
	/** Taxon of the species page (required). With no speciesId, its page is used or created */
	private String taxonConceptId;
	private String contributor;
	private String attribution;
	private String license;
	private String language;
	private String references;
	private List<SpeciesBatchFieldCell> fields = new ArrayList<>();
	private List<SpeciesBatchMedia> media = new ArrayList<>();
	private String mediaLicense;
	private String mediaContributor;

	public SpeciesBatchPreviewRow() {
		super();
	}

	public Integer getRowNumber() {
		return rowNumber;
	}

	public void setRowNumber(Integer rowNumber) {
		this.rowNumber = rowNumber;
	}

	public String getScientificName() {
		return scientificName;
	}

	public void setScientificName(String scientificName) {
		this.scientificName = scientificName;
	}

	public String getSpeciesId() {
		return speciesId;
	}

	public void setSpeciesId(String speciesId) {
		this.speciesId = speciesId;
	}

	public String getContributor() {
		return contributor;
	}

	public void setContributor(String contributor) {
		this.contributor = contributor;
	}

	public String getAttribution() {
		return attribution;
	}

	public void setAttribution(String attribution) {
		this.attribution = attribution;
	}

	public String getLicense() {
		return license;
	}

	public void setLicense(String license) {
		this.license = license;
	}

	public String getLanguage() {
		return language;
	}

	public void setLanguage(String language) {
		this.language = language;
	}

	public String getReferences() {
		return references;
	}

	public void setReferences(String references) {
		this.references = references;
	}

	public List<SpeciesBatchFieldCell> getFields() {
		return fields;
	}

	public void setFields(List<SpeciesBatchFieldCell> fields) {
		this.fields = fields;
	}

	public List<SpeciesBatchMedia> getMedia() {
		return media;
	}

	public void setMedia(List<SpeciesBatchMedia> media) {
		this.media = media;
	}

	public String getMediaLicense() {
		return mediaLicense;
	}

	public void setMediaLicense(String mediaLicense) {
		this.mediaLicense = mediaLicense;
	}

	public String getMediaContributor() {
		return mediaContributor;
	}

	public void setMediaContributor(String mediaContributor) {
		this.mediaContributor = mediaContributor;
	}

	public String getTaxonConceptId() {
		return taxonConceptId;
	}

	public void setTaxonConceptId(String taxonConceptId) {
		this.taxonConceptId = taxonConceptId;
	}
}
