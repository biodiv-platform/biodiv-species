package com.strandls.species.pojo;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One species field of a batch upload row as sent to the preview: which leaf field it
 * fills, its content, and the raw cell text of this field's own contributor,
 * attribution, license and references. The preview parses and validates them.
 *
 * <ul>
 * <li>contributor: one or more user emails separated by , ; or new line</li>
 * <li>attribution: required</li>
 * <li>license: license name or id (required)</li>
 * <li>references: optional, one per line or ; separated, each "Title | URL", "Title" or
 * "URL". Saved with this field only.</li>
 * <li>media: optional images from My Uploads, shown with this field on the page</li>
 * </ul>
 *
 * A blank contributor, attribution or license falls back to the row's value, so sheets
 * mapped the old way (one set for the whole row) still work.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpeciesBatchFieldCell {

	private Long fieldId;
	/** The field's name as the UI shows it, for messages and activity */
	private String label;
	private String value;
	private String contributor;
	private String attribution;
	private String license;
	private String references;
	private List<SpeciesBatchMedia> media = new ArrayList<>();

	public SpeciesBatchFieldCell() {
		super();
	}

	public Long getFieldId() {
		return fieldId;
	}

	public void setFieldId(Long fieldId) {
		this.fieldId = fieldId;
	}

	public String getLabel() {
		return label;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	public String getValue() {
		return value;
	}

	public void setValue(String value) {
		this.value = value;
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

	public String getReferences() {
		return references;
	}

	public void setReferences(String references) {
		this.references = references;
	}

	public List<SpeciesBatchMedia> getMedia() {
		return media;
	}

	public void setMedia(List<SpeciesBatchMedia> media) {
		this.media = media;
	}
}
