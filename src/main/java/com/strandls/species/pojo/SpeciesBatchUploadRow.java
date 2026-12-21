package com.strandls.species.pojo;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One previewed row to save: the values POST /v1/species/batch/preview returned
 * for it, sent back as they are.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpeciesBatchUploadRow {

	private Integer rowNumber;
	private String scientificName;
	private Long speciesId;
	/**
	 * Taxon of the page; used to find or create the page when speciesId is empty
	 */
	private Long taxonConceptId;
	/** The row's fields with their labels; used for the activity entry */
	private List<SpeciesBatchFieldValue> fields = new ArrayList<>();
	/** The create payloads from the preview, one per species field */
	private List<SpeciesFieldUpdateData> fieldPayloads = new ArrayList<>();
	/**
	 * The row's common references (from the References column of the main mapping).
	 * Added to the species page itself, as POST
	 * /v1/species/add/reference/{speciesId} does, not to each species field.
	 */
	private List<Reference> references = new ArrayList<>();
	/** Files from My Uploads (as previewed) added to the species page gallery */
	private List<SpeciesBatchMedia> media = new ArrayList<>();

	public SpeciesBatchUploadRow() {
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

	public Long getSpeciesId() {
		return speciesId;
	}

	public void setSpeciesId(Long speciesId) {
		this.speciesId = speciesId;
	}

	public List<Reference> getReferences() {
		return references;
	}

	public void setReferences(List<Reference> references) {
		this.references = references;
	}

	public List<SpeciesBatchMedia> getMedia() {
		return media;
	}

	public void setMedia(List<SpeciesBatchMedia> media) {
		this.media = media;
	}

	public List<SpeciesBatchFieldValue> getFields() {
		return fields;
	}

	public void setFields(List<SpeciesBatchFieldValue> fields) {
		this.fields = fields;
	}

	public List<SpeciesFieldUpdateData> getFieldPayloads() {
		return fieldPayloads;
	}

	public void setFieldPayloads(List<SpeciesFieldUpdateData> fieldPayloads) {
		this.fieldPayloads = fieldPayloads;
	}

	public Long getTaxonConceptId() {
		return taxonConceptId;
	}

	public void setTaxonConceptId(Long taxonConceptId) {
		this.taxonConceptId = taxonConceptId;
	}
}