package com.strandls.species.pojo;

import java.util.Date;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One piece of content added through a datatable: for a species batch upload, a
 * species page (objectType SPECIES, objectId = species id, name = species name).
 */
@Entity
@Table(name = "data_table_item")
public class DataTableItem {

	public static final String TYPE_SPECIES = "SPECIES";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	@Column(name = "data_table_id", nullable = false)
	private Long dataTableId;

	@Column(name = "object_id", nullable = false)
	private Long objectId;

	@Column(name = "object_type", nullable = false)
	private String objectType;

	@Column(name = "name")
	private String name;

	@Column(name = "created_on", nullable = false)
	private Date createdOn;

	public DataTableItem() {
		super();
	}

	public DataTableItem(Long dataTableId, Long objectId, String objectType, String name) {
		super();
		this.dataTableId = dataTableId;
		this.objectId = objectId;
		this.objectType = objectType;
		this.name = name;
		this.createdOn = new Date();
	}

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public Long getDataTableId() {
		return dataTableId;
	}

	public void setDataTableId(Long dataTableId) {
		this.dataTableId = dataTableId;
	}

	public Long getObjectId() {
		return objectId;
	}

	public void setObjectId(Long objectId) {
		this.objectId = objectId;
	}

	public String getObjectType() {
		return objectType;
	}

	public void setObjectType(String objectType) {
		this.objectType = objectType;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public Date getCreatedOn() {
		return createdOn;
	}

	public void setCreatedOn(Date createdOn) {
		this.createdOn = createdOn;
	}
}
