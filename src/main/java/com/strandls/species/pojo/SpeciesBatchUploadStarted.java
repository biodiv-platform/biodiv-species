package com.strandls.species.pojo;

/**
 * Answer of POST /v1/species/batch/upload: the rows were accepted and are saved in
 * the background.
 */
public class SpeciesBatchUploadStarted {

	/** Number of rows being saved */
	private Integer rows;
	/** The datatable this upload is saved as, if any */
	private Long dataTableId;

	public SpeciesBatchUploadStarted() {
		super();
	}

	public SpeciesBatchUploadStarted(Integer rows, Long dataTableId) {
		super();
		this.rows = rows;
		this.dataTableId = dataTableId;
	}

	public Integer getRows() {
		return rows;
	}

	public void setRows(Integer rows) {
		this.rows = rows;
	}

	public Long getDataTableId() {
		return dataTableId;
	}

	public void setDataTableId(Long dataTableId) {
		this.dataTableId = dataTableId;
	}
}
