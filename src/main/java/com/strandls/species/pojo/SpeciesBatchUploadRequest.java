package com.strandls.species.pojo;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Body of POST /v1/species/batch/upload: previewed rows without errors.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpeciesBatchUploadRequest {

	private List<SpeciesBatchUploadRow> rows = new ArrayList<>();

	/** Optional: save the upload as a new SPECIES datatable */
	private SpeciesBatchDataTable dataTable;

	/**
	 * Optional: add the pages to the datatable an earlier request of the same upload
	 * created. A sheet is sent in several requests; only the first sends dataTable.
	 */
	private Long dataTableId;

	public SpeciesBatchUploadRequest() {
		super();
	}

	public List<SpeciesBatchUploadRow> getRows() {
		return rows;
	}

	public void setRows(List<SpeciesBatchUploadRow> rows) {
		this.rows = rows;
	}

	public SpeciesBatchDataTable getDataTable() {
		return dataTable;
	}

	public void setDataTable(SpeciesBatchDataTable dataTable) {
		this.dataTable = dataTable;
	}

	public Long getDataTableId() {
		return dataTableId;
	}

	public void setDataTableId(Long dataTableId) {
		this.dataTableId = dataTableId;
	}
}