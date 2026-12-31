package com.strandls.species.dao;

import java.util.ArrayList;
import java.util.List;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.query.Query;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.strandls.species.pojo.SpeciesDataTable;
import com.strandls.species.pojo.SpeciesDataTableCompositeKey;
import com.strandls.species.pojo.SpeciesDataTableInfo;
import com.strandls.species.util.AbstractDAO;

import jakarta.inject.Inject;

/**
 * species_data_table: which species pages a datatable lists
 */
public class SpeciesDataTableDao extends AbstractDAO<SpeciesDataTable, SpeciesDataTableCompositeKey> {

	private final Logger logger = LoggerFactory.getLogger(SpeciesDataTableDao.class);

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

	/** Datatables that list a species page, without deleted ones */
	public List<SpeciesDataTableInfo> findDataTablesBySpeciesId(Long speciesId) {
		String qry = "select distinct d.id, d.title from species_data_table s"
				+ " join data_table d on d.id = s.data_table_id"
				+ " where s.species_data_tables_id = :speciesId and d.is_deleted = false order by d.id";
		List<SpeciesDataTableInfo> result = new ArrayList<>();
		try (Session session = sessionFactory.openSession()) {
			Query<Object[]> query = session.createNativeQuery(qry, Object[].class);
			query.setParameter("speciesId", speciesId);
			for (Object[] row : query.getResultList())
				result.add(new SpeciesDataTableInfo(((Number) row[0]).longValue(), (String) row[1]));
		} catch (Exception e) {
			logger.error("Couldn't get the datatables of species {}: {}", speciesId, e.getMessage());
		}
		return result;
	}

	/** Lists the species page in the datatable unless it is already there */
	public void addIfAbsent(Long speciesId, Long dataTableId) {
		if (!exists(speciesId, dataTableId))
			save(new SpeciesDataTable(speciesId, dataTableId));
	}
}
