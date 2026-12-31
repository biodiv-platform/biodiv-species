package com.strandls.species.pojo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Id and title of a datatable that lists a species page, kept in the species index.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpeciesDataTableInfo {

	private Long id;
	private String title;

	public SpeciesDataTableInfo() {
		super();
	}

	public SpeciesDataTableInfo(Long id, String title) {
		super();
		this.id = id;
		this.title = title;
	}

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public String getTitle() {
		return title;
	}

	public void setTitle(String title) {
		this.title = title;
	}
}
