package com.strandls.species.dao;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.query.Query;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.strandls.species.pojo.DataTableItem;
import com.strandls.species.util.AbstractDAO;

import jakarta.inject.Inject;

/**
 * data_table_item: which content (e.g. species pages) a datatable added
 */
public class DataTableItemDao extends AbstractDAO<DataTableItem, Long> {

	private final Logger logger = LoggerFactory.getLogger(DataTableItemDao.class);

	@Inject
	protected DataTableItemDao(SessionFactory sessionFactory) {
		super(sessionFactory);
	}

	@Override
	public DataTableItem findById(Long id) {
		Session session = sessionFactory.openSession();
		try {
			return session.get(DataTableItem.class, id);
		} finally {
			session.close();
		}
	}

	public boolean exists(Long dataTableId, String objectType, Long objectId) {
		String qry = "select count(i.id) from DataTableItem i where i.dataTableId = :dataTableId"
				+ " and i.objectType = :objectType and i.objectId = :objectId";
		Session session = sessionFactory.openSession();
		try {
			Query<Long> query = session.createQuery(qry, Long.class);
			query.setParameter("dataTableId", dataTableId);
			query.setParameter("objectType", objectType);
			query.setParameter("objectId", objectId);
			return query.getSingleResult() > 0;
		} catch (Exception e) {
			logger.error(e.getMessage());
			return false;
		} finally {
			session.close();
		}
	}

	/** Adds the entry unless the datatable already lists this content */
	public void addIfAbsent(Long dataTableId, String objectType, Long objectId, String name) {
		if (!exists(dataTableId, objectType, objectId))
			save(new DataTableItem(dataTableId, objectId, objectType, name));
	}
}
