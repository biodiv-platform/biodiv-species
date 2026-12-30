package com.strandls.species.pojo;

import java.io.Serializable;
import java.util.Objects;

public class SpeciesDataTableCompositeKey implements Serializable {

	private static final long serialVersionUID = 6120394857261039485L;
	private Long speciesId;
	private Long dataTableId;

	public SpeciesDataTableCompositeKey() {
		super();
	}

	public Long getSpeciesId() {
		return speciesId;
	}

	public void setSpeciesId(Long speciesId) {
		this.speciesId = speciesId;
	}

	public Long getDataTableId() {
		return dataTableId;
	}

	public void setDataTableId(Long dataTableId) {
		this.dataTableId = dataTableId;
	}

	@Override
	public boolean equals(Object other) {
		if (this == other)
			return true;
		if (!(other instanceof SpeciesDataTableCompositeKey))
			return false;
		SpeciesDataTableCompositeKey key = (SpeciesDataTableCompositeKey) other;
		return Objects.equals(speciesId, key.speciesId) && Objects.equals(dataTableId, key.dataTableId);
	}

	@Override
	public int hashCode() {
		return Objects.hash(speciesId, dataTableId);
	}
}
