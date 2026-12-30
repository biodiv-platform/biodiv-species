package com.strandls.species.pojo;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Optional "Save as a datatable" details of a species batch upload. When sent, a
 * SPECIES datatable is created before any row is saved, and every species page the
 * upload fills is listed in species_data_table.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpeciesBatchDataTable {

	public static final String TYPE_SPECIES = "SPECIES";
	public static final int MAX_SUMMARY_LENGTH = 255;

	private String title;
	private String summary;
	/** Defaults to the uploader */
	private Long partyContributorId;
	/** Species group ids, at least one */
	private List<Long> taxonomicCoverageGroupIds = new ArrayList<>();

	public SpeciesBatchDataTable() {
		super();
	}

	public String getTitle() {
		return title;
	}

	public void setTitle(String title) {
		this.title = title;
	}

	public String getSummary() {
		return summary;
	}

	public void setSummary(String summary) {
		this.summary = summary;
	}

	public Long getPartyContributorId() {
		return partyContributorId;
	}

	public void setPartyContributorId(Long partyContributorId) {
		this.partyContributorId = partyContributorId;
	}

	public List<Long> getTaxonomicCoverageGroupIds() {
		return taxonomicCoverageGroupIds;
	}

	public void setTaxonomicCoverageGroupIds(List<Long> taxonomicCoverageGroupIds) {
		this.taxonomicCoverageGroupIds = taxonomicCoverageGroupIds;
	}
}
