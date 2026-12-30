package com.strandls.species.pojo;

import java.util.List;

/**
 * A page of the species linked to a datatable (species_data_table).
 */
public class SpeciesDataTableList {

	private Long total;
	private List<SpeciesDataTableItem> list;

	public SpeciesDataTableList() {
		super();
	}

	public SpeciesDataTableList(Long total, List<SpeciesDataTableItem> list) {
		super();
		this.total = total;
		this.list = list;
	}

	public Long getTotal() {
		return total;
	}

	public void setTotal(Long total) {
		this.total = total;
	}

	public List<SpeciesDataTableItem> getList() {
		return list;
	}

	public void setList(List<SpeciesDataTableItem> list) {
		this.list = list;
	}
}
