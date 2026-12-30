package com.strandls.species.dao;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.query.Query;

import com.strandls.species.pojo.SpeciesDataTable;
import com.strandls.species.pojo.SpeciesDataTableCompositeKey;
import com.strandls.species.util.AbstractDAO;

import jakarta.inject.Inject;

/**
 * species_data_table: which species pages a datatable lists
 */
public class SpeciesDataTableDao extends AbstractDAO<SpeciesDataTable, SpeciesDataTableCompositeKey> {

	@Inject
	protected SpeciesDataTableDao(SessionFactory sessionFactory) {
		super(sessionFactory);
	}

	@Override
	public SpeciesDataTable findById(SpeciesDataTableCompositeKey id) {
		try (Session session = sessionFactory.openSession()) {
			return session.get(SpeciesDataTable.class, id);
		}
	}

	private boolean exists(Long speciesId, Long dataTableId) {
		String qry = "select count(d.speciesId) from SpeciesDataTable d"
				+ " where d.speciesId = :speciesId and d.dataTableId = :dataTableId";
		try (Session session = sessionFactory.openSession()) {
			Query<Long> query = session.createQuery(qry, Long.class);
			query.setParameter("speciesId", speciesId);
			query.setParameter("dataTableId", dataTableId);
			return query.getSingleResult() > 0;
		}
	}

	/** Lists the species page in the datatable unless it is already there */
	public void addIfAbsent(Long speciesId, Long dataTableId) {
		if (!exists(speciesId, dataTableId))
			save(new SpeciesDataTable(speciesId, dataTableId));
	}
}
