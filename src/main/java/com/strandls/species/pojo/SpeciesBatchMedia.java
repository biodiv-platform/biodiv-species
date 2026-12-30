package com.strandls.species.pojo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One media file of a species batch upload row, added to the species page gallery or to
 * one of the row's species fields.
 *
 * The UI matches each file name of the row's Media columns to the user's My Uploads
 * (the same uploads the observation datatable uses) and sends:
 * <ul>
 * <li>name: the file name as typed in the sheet</li>
 * <li>path: its My Uploads path, or null when no upload has that name</li>
 * <li>type: its mime type (image/..., video/..., audio/...)</li>
 * <li>uploading: true when the file is in My Uploads but hasn't finished uploading</li>
 * <li>caption, license, contributor: only for a file described in a media sheet, as typed
 * there; a blank license or contributor falls back to the row's MediaLicense or MediaContributor</li>
 * </ul>
 * The preview fills in licenseId, licenseName and contributor; upload sends it back as is.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpeciesBatchMedia {

	private String name;
	private String path;
	private String type;
	private Boolean uploading;
	private String license;
	private Long licenseId;
	private String licenseName;
	private String contributor;
	private String caption;

	public SpeciesBatchMedia() {
		super();
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getPath() {
		return path;
	}

	public void setPath(String path) {
		this.path = path;
	}

	public String getType() {
		return type;
	}

	public void setType(String type) {
		this.type = type;
	}

	public Boolean getUploading() {
		return uploading;
	}

	public void setUploading(Boolean uploading) {
		this.uploading = uploading;
	}

	public String getLicense() {
		return license;
	}

	public void setLicense(String license) {
		this.license = license;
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

	public String getContributor() {
		return contributor;
	}

	public void setContributor(String contributor) {
		this.contributor = contributor;
	}

	public String getCaption() {
		return caption;
	}

	public void setCaption(String caption) {
		this.caption = caption;
	}
}