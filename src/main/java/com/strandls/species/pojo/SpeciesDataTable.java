package com.strandls.species.pojo;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/**
 * A species page listed in a datatable. A page can be in several datatables.
 */
@Entity
@Table(name = "species_data_table")
@IdClass(SpeciesDataTableCompositeKey.class)
public class SpeciesDataTable implements Serializable {

	private static final long serialVersionUID = 2873645091827364501L;
	private Long speciesId;
	private Long dataTableId;

	public SpeciesDataTable() {
		super();
	}

	public SpeciesDataTable(Long speciesId, Long dataTableId) {
		super();
		this.speciesId = speciesId;
		this.dataTableId = dataTableId;
	}

	@Id
	@Column(name = "species_data_tables_id")
	public Long getSpeciesId() {
		return speciesId;
	}

	public void setSpeciesId(Long speciesId) {
		this.speciesId = speciesId;
	}

	@Id
	@Column(name = "data_table_id")
	public Long getDataTableId() {
		return dataTableId;
	}

	public void setDataTableId(Long dataTableId) {
		this.dataTableId = dataTableId;
	}
}
