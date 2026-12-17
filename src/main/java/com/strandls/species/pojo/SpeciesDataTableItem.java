package com.strandls.species.pojo;

import java.util.Date;

/**
 * One species row on a species datatable's show page.
 */
public class SpeciesDataTableItem {

	private Long id;
	private Long taxonConceptId;
	private String title;
	private Date dateCreated;

	public SpeciesDataTableItem() {
		super();
	}

	public SpeciesDataTableItem(Long id, Long taxonConceptId, String title, Date dateCreated) {
		super();
		this.id = id;
		this.taxonConceptId = taxonConceptId;
		this.title = title;
		this.dateCreated = dateCreated;
	}

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public Long getTaxonConceptId() {
		return taxonConceptId;
	}

	public void setTaxonConceptId(Long taxonConceptId) {
		this.taxonConceptId = taxonConceptId;
	}

	public String getTitle() {
		return title;
	}

	public void setTitle(String title) {
		this.title = title;
	}

	public Date getDateCreated() {
		return dateCreated;
	}

	public void setDateCreated(Date dateCreated) {
		this.dateCreated = dateCreated;
	}
}
