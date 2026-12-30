package com.strandls.species.pojo;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One checked species field of a batch upload row: which leaf field it fills, the
 * content (HTML or plain text), and this field's own resolved contributors,
 * attribution, license, images and its own references (common references go on the page). The
 * label and the resolved values are filled in by the preview.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpeciesBatchFieldValue {

	private Long fieldId;
	private String label;
	private String value;
	private List<SpeciesBatchContributor> contributors = new ArrayList<>();
	private String attributions;
	private Long licenseId;
	private String licenseName;
	private List<Reference> references = new ArrayList<>();
	private List<SpeciesBatchMedia> media = new ArrayList<>();

	public SpeciesBatchFieldValue() {
		super();
	}

	public SpeciesBatchFieldValue(Long fieldId, String label, String value) {
		super();
		this.fieldId = fieldId;
		this.label = label;
		this.value = value;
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

	public List<SpeciesBatchContributor> getContributors() {
		return contributors;
	}

	public void setContributors(List<SpeciesBatchContributor> contributors) {
		this.contributors = contributors;
	}

	public String getAttributions() {
		return attributions;
	}

	public void setAttributions(String attributions) {
		this.attributions = attributions;
	}

	public Long getLicenseId() {
		return licenseId;
	}

	public void setLicenseId(Long licenseId) {
		this.licenseId = licenseId;
	}

	public String getLicenseName() {
		return licenseName;
	}

	public void setLicenseName(String licenseName) {
		this.licenseName = licenseName;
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
}
