/**
 * 
 */
package com.strandls.species.dao;

import java.util.ArrayList;
import java.util.List;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.query.Query;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.strandls.species.pojo.DataTableItem;
import com.strandls.species.pojo.Species;
import com.strandls.species.pojo.SpeciesDataTableItem;
import com.strandls.species.util.AbstractDAO;

import jakarta.inject.Inject;

/**
 * @author Abhishek Rudra
 *
 * 
 */
public class SpeciesDao extends AbstractDAO<Species, Long> {

	private final Logger logger = LoggerFactory.getLogger(SpeciesDao.class);

	/**
	 * @param sessionFactory
	 */
	@Inject
	protected SpeciesDao(SessionFactory sessionFactory) {
		super(sessionFactory);
	}

	@Override
	public Species findById(Long id) {
		Species result = null;
		Session session = sessionFactory.openSession();
		try {
			result = session.get(Species.class, id);
		} catch (Exception e) {
			logger.error(e.getMessage());
		} finally {
			session.close();
		}
		return result;
	}

	@SuppressWarnings("unchecked")
	public Species findByTaxonId(Long taxonId) {
		String qry = "from Species where taxonConceptId = :taxonId ";
		Session session = sessionFactory.openSession();
		Species result = null;
		try {
			Query<Species> query = session.createQuery(qry);
			query.setParameter("taxonId", taxonId);
			result = query.getSingleResult();
		} catch (Exception e) {
			logger.error(e.getMessage());
		} finally {
			session.close();
		}
		return result;
	}

	/**
	 * Which of the given taxa already have a species page, deleted pages included.
	 * Throws if the lookup fails: an empty result would read as "no pages exist"
	 * and lead to duplicates.
	 */
	public List<Long> findTaxonIdsWithSpecies(List<Long> taxonIds) {
		if (taxonIds == null || taxonIds.isEmpty()) {
			return new ArrayList<>();
		}
		String qry = "select distinct taxonConceptId from Species where taxonConceptId in (:taxonIds)";
		try (Session session = sessionFactory.openSession()) {
			return session.createQuery(qry, Long.class).setParameterList("taxonIds", taxonIds).getResultList();
		}
	}

	@SuppressWarnings("unchecked")
	public List<Species> fetchInBatches(String orderBy, String offset) {
		String qry = "from Species where isDeleted = false ";
		if (orderBy.equalsIgnoreCase("lastUpdated"))
			qry = qry + " order by lastUpdated DESC";
		else
			qry = qry + " order by dateCreated ASC";
		List<Species> result = null;
		Session session = sessionFactory.openSession();
		try {
			Query<Species> query = session.createQuery(qry);
			query.setFirstResult(Integer.parseInt(offset));
			query.setMaxResults(10);
			result = query.getResultList();
		} catch (Exception e) {
			logger.error(e.getMessage());
		} finally {
			session.close();
		}
		return result;
	}

	@SuppressWarnings("unchecked")
	public Long fetchCountOfSpeices() {
		String qry = "select count(id) from Species";
		Session session = sessionFactory.openSession();
		Long result = null;
		try {
			Query<Long> query = session.createQuery(qry, Long.class);
			result = query.getSingleResult();
		} catch (Exception e) {
			logger.error(e.getMessage());
		} finally {
			session.close();
		}
		return result;

	}

	public Species updateTaxonConceptId(Long speciesId, Long taxonId) {
		String qry = "UPDATE Species SET taxonConceptId = :taxonId, lastUpdated = :lastUpdated WHERE id = :speciesId";
		Session session = sessionFactory.openSession();
		Species result = null;

		try {
			session.beginTransaction();
			Query query = session.createQuery(qry);
			query.setParameter("taxonId", taxonId);
			query.setParameter("speciesId", speciesId);
			query.setParameter("lastUpdated", new java.util.Date());

			int rowsUpdated = query.executeUpdate();
			session.getTransaction().commit();

			if (rowsUpdated > 0) {
				// Fetch the updated species object
				result = session.get(Species.class, speciesId);
				logger.info("Successfully updated taxonConceptId for species ID: {} to taxonId: {}", speciesId,
						taxonId);
			} else {
				logger.warn("No species found with ID: {}", speciesId);
			}

		} catch (Exception e) {
			if (session.getTransaction() != null) {
				session.getTransaction().rollback();
			}
			logger.error("Error updating taxonConceptId for species ID: {} - {}", speciesId, e.getMessage());
		} finally {
			session.close();
		}

		return result;
	}

	@SuppressWarnings("unchecked")
	public List<Species> findByTaxonIds(List<Long> taxonIds) {
		if (taxonIds == null || taxonIds.isEmpty()) {
			return new ArrayList<>();
		}

		String qry = "from Species where taxonConceptId in (:taxonIds)";
		Session session = sessionFactory.openSession();
		List<Species> results = null;
		try {
			Query<Species> query = session.createQuery(qry);
			query.setParameterList("taxonIds", taxonIds);
			results = query.getResultList();
		} catch (Exception e) {
			logger.error(e.getMessage());
		} finally {
			session.close();
		}
		return results != null ? results : new ArrayList<>();
	}

	/**
	 * Species pages a datatable added (data_table_item, type SPECIES),
	 * without deleted pages
	 */
	private static final String DATATABLE_SPECIES_FROM = " from DataTableItem i, Species s"
			+ " where s.id = i.objectId and i.dataTableId = :dataTableId and i.objectType = '"
			+ DataTableItem.TYPE_SPECIES + "' and s.isDeleted = false";

	/** Species pages of a datatable, a page at a time */
	public List<SpeciesDataTableItem> findByDataTableId(Long dataTableId, Integer limit, Integer offset) {
		String qry = "select new com.strandls.species.pojo.SpeciesDataTableItem(s.id, s.taxonConceptId, i.name, s.dateCreated)"
				+ DATATABLE_SPECIES_FROM + " order by i.id";
		List<SpeciesDataTableItem> result = new ArrayList<>();
		Session session = sessionFactory.openSession();
		try {
			Query<SpeciesDataTableItem> query = session.createQuery(qry, SpeciesDataTableItem.class);
			query.setParameter("dataTableId", dataTableId);
			query.setFirstResult(offset);
			query.setMaxResults(limit);
			result = query.getResultList();
		} catch (Exception e) {
			logger.error(e.getMessage());
		} finally {
			session.close();
		}
		return result;
	}

	public Long countByDataTableId(Long dataTableId) {
		String qry = "select count(i.id)" + DATATABLE_SPECIES_FROM;
		Session session = sessionFactory.openSession();
		Long result = 0L;
		try {
			Query<Long> query = session.createQuery(qry, Long.class);
			query.setParameter("dataTableId", dataTableId);
			result = query.getSingleResult();
		} catch (Exception e) {
			logger.error(e.getMessage());
		} finally {
			session.close();
		}
		return result;
	}

}
