package com.strandls.species.util;

import java.io.Serializable;
import java.lang.reflect.ParameterizedType;
import java.util.Collections;
import java.util.List;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.hibernate.query.Query;

import jakarta.persistence.NoResultException;

public abstract class AbstractDAO<T, K extends Serializable> {
	private static final int BATCH_SIZE = 50;

	protected final SessionFactory sessionFactory;
	protected final Class<T> daoType;

	@SuppressWarnings("unchecked")
	protected AbstractDAO(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
		this.daoType = (Class<T>) ((ParameterizedType) getClass().getGenericSuperclass()).getActualTypeArguments()[0];
	}

	public T save(T entity) {
		return executeInTransaction(session -> {
			session.save(entity);
			return entity;
		});
	}

	public List<T> saveAll(List<T> entities) {
		if (entities == null || entities.isEmpty()) {
			return Collections.emptyList();
		}
		return executeInTransaction(session -> {
			session.setJdbcBatchSize(BATCH_SIZE); // send the inserts to the DB in batches
			for (int i = 0; i < entities.size(); i++) {
				session.persist(entities.get(i));
				if ((i + 1) % BATCH_SIZE == 0) {
					session.flush(); // push inserts to the DB
					session.clear(); // keep the session's memory bounded
				}
			}
			session.flush();
			return entities;
		});
	}

	public T update(T entity) {
		return executeInTransaction(session -> {
			session.update(entity);
			return entity;
		});
	}

	public T delete(T entity) {
		return executeInTransaction(session -> {
			session.delete(entity);
			return entity;
		});
	}

	public abstract T findById(K id);

	public List<T> findAll() {
		try (Session session = sessionFactory.openSession()) {
			String hql = "FROM " + daoType.getSimpleName();
			return session.createQuery(hql, daoType).list();
		}
	}

	public List<T> findAll(int limit, int offset) {
		try (Session session = sessionFactory.openSession()) {
			String hql = "FROM " + daoType.getSimpleName();
			return session.createQuery(hql, daoType).setFirstResult(offset).setMaxResults(limit).list();
		}
	}

	public T findByPropertyWithCondition(String property, Object value, String condition) {
		try (Session session = sessionFactory.openSession()) {
			String hql = "FROM " + daoType.getSimpleName() + " t WHERE t." + property + " " + condition + " :value";
			Query<T> query = session.createQuery(hql, daoType);
			query.setParameter("value", value);
			return query.getSingleResult();
		} catch (NoResultException e) {
			return null;
		}
	}

	public List<T> getByPropertyWithCondition(String property, Object value, String condition, int limit, int offset) {
		try (Session session = sessionFactory.openSession()) {
			String hql = "FROM " + daoType.getSimpleName() + " t WHERE t." + property + " " + condition
					+ " :value ORDER BY t.id";
			Query<T> query = session.createQuery(hql, daoType).setParameter("value", value).setFirstResult(offset)
					.setMaxResults(limit);
			return query.getResultList();
		}
	}

	// Generic transaction execution wrapper
	protected <R> R executeInTransaction(HibernateTransaction<R> action) {
		try (Session session = sessionFactory.openSession()) {
			Transaction tx = session.beginTransaction();
			try {
				R result = action.execute(session);
				tx.commit();
				return result;
			} catch (RuntimeException e) {
				// Roll back while the session is still open, and never let a failed
				// rollback hide the original error
				try {
					if (tx.isActive()) {
						tx.rollback();
					}
				} catch (RuntimeException rollbackError) {
					e.addSuppressed(rollbackError);
				}
				throw e;
			}
		}
	}

	@FunctionalInterface
	public interface HibernateTransaction<R> {
		R execute(Session session);
	}

}
