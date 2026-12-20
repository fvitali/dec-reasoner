/*
 * SPDX-License-Identifier: MIT
 * ForwardingDatasetGraph.java - the parts of the DEC dataset that only forward: to the declared store or to the evaluation.
 */
package org.w3id.conjectures;

import java.util.Iterator;
import java.util.stream.Stream;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.StreamSupport;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.query.TxnType;
import org.apache.jena.riot.system.PrefixMap;
import org.apache.jena.shared.Lock;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.core.Transactional;
import org.apache.jena.sparql.util.Context;

/**
 * The methods of {@link DatasetGraph} that {@link DecDataset} does not decide anything about. The ones that describe the store
 * (the prefixes, the context, the lock, the size, the state of the transaction, the promotion) ask the declared store, and the ones
 * that open, commit, end or abort a transaction do it on the store and tell the {@link EvaluationCache}; the ones
 * that look for quads, as queried, ask the evaluation of the data visible to the current thread. What the dataset decides
 * (the graphs that exist, the writes, the evaluation) stays in {@link DecDataset}.
 *
 * <p>Place in the model: the base class of {@link DecDataset}, which gives the three things it forwards to. No state.
 */
abstract class ForwardingDatasetGraph implements DatasetGraph {
	private static final DecLog log = DecLog.of(DecLog.DATASET);

	/**
	 * The declared store.
	 *
	 * @return the store that holds what was inserted, never what was derived
	 */
	abstract DatasetGraph declared();

	/**
	 * The cache that decides which evaluation answers a read; the transactions and the writes tell it what happened.
	 *
	 * @return the evaluation cache of the dataset
	 */
	abstract EvaluationCache cache();

	/**
	 * The evaluation to answer the current thread's reads with.
	 *
	 * @return the evaluation of the data visible to the current thread
	 */
	abstract Evaluation evaluation();

	/**
	 * Finds all the quads of the dataset as queried.
	 *
	 * @return an iterator over the quads
	 */
	@Override public Iterator<Quad> find() {
		return evaluation().quads(Node.ANY, Node.ANY, Node.ANY, Node.ANY);
	}

	/**
	 * Finds quads in the dataset as queried, matching the given pattern.
	 *
	 * @param g the graph node, {@code Node.ANY} for every graph
	 * @param s the subject node
	 * @param p the predicate node
	 * @param o the object node
	 * @return an iterator over the matching quads
	 */
	@Override public Iterator<Quad> find(Node g, Node s, Node p, Node o) {
		log.debug("find", g, s, p, o);
		return evaluation().quads(g, s, p, o);
	}

	/**
	 * Finds quads in the dataset matching the given quad pattern.
	 *
	 * @param quad the quad pattern
	 * @return an iterator over the matching quads
	 */
	@Override public Iterator<Quad> find(Quad quad) {
		return find(quad.getGraph(), quad.getSubject(), quad.getPredicate(), quad.getObject());
	}

	/**
	 * Finds quads in the named graphs as queried, matching the given pattern.
	 *
	 * @param g the graph node, null or {@code Node.ANY} for every named graph
	 * @param s the subject node
	 * @param p the predicate node
	 * @param o the object node
	 * @return an iterator over the matching quads
	 */
	@Override public Iterator<Quad> findNG(Node g, Node s, Node p, Node o) {
		return evaluation().namedQuads(g, s, p, o);
	}

	/**
	 * The prefix map of the declared store.
	 *
	 * @return the prefix map
	 */
	@Override public PrefixMap prefixes() { return declared().prefixes(); }

	/**
	 * Streams all quads in the dataset.
	 *
	 * @return a stream of quads
	 */
	@Override public Stream<Quad> stream() {
		return StreamSupport.stream(Spliterators.spliteratorUnknownSize(find(), Spliterator.ORDERED), false);
	}

	/**
	 * Streams quads in the dataset matching the given pattern.
	 *
	 * @param g the graph node
	 * @param s the subject node
	 * @param p the predicate node
	 * @param o the object node
	 * @return a stream of matching quads
	 */
	@Override public Stream<Quad> stream(Node g, Node s, Node p, Node o) {
		return StreamSupport.stream(Spliterators.spliteratorUnknownSize(find(g, s, p, o), Spliterator.ORDERED), false);
	}

	/**
	 * Promotes the current read transaction to a write transaction.
	 *
	 * @return true if the promotion was successful, false otherwise
	 */
	@Override public boolean promote() { return declared().promote(); }

	/**
	 * Promotes the current transaction with the specified mode.
	 *
	 * @param mode the promotion mode
	 * @return true if the promotion was successful, false otherwise
	 */
	@Override public boolean promote(Transactional.Promote mode) { return declared().promote(mode); }

	/**
	 * The context of the declared store.
	 *
	 * @return the context
	 */
	@Override public Context getContext() { return declared().getContext(); }

	/**
	 * The union graph of the declared data.
	 *
	 * @return the union graph
	 */
	@Override public Graph getUnionGraph() { return declared().getUnionGraph(); }

	/**
	 * The lock of the declared store.
	 *
	 * @return the lock
	 */
	@Override public Lock getLock() { return declared().getLock(); }

	/**
	 * Whether the store supports transactions.
	 *
	 * @return true if transactions are supported, false otherwise
	 */
	@Override public boolean supportsTransactions() { return declared().supportsTransactions(); }

	/**
	 * Whether the store can abort a transaction.
	 *
	 * @return true if transaction abort is supported, false otherwise
	 */
	@Override public boolean supportsTransactionAbort() { return declared().supportsTransactionAbort(); }

	/**
	 * The size of the declared data.
	 *
	 * @return the number of declared quads
	 */
	@Override public long size() { return declared().size(); }

	/**
	 * Whether nothing is declared.
	 *
	 * @return true if the declared store is empty, false otherwise
	 */
	@Override public boolean isEmpty() { return declared().isEmpty(); }

	/**
	 * Whether the current thread is in a transaction.
	 *
	 * @return true if a transaction is in progress, false otherwise
	 */
	@Override public boolean isInTransaction() { return declared().isInTransaction(); }

	/**
	 * The mode of the current transaction.
	 *
	 * @return the transaction mode
	 */
	@Override public ReadWrite transactionMode() { return declared().transactionMode(); }

	/**
	 * The type of the current transaction.
	 *
	 * @return the transaction type
	 */
	@Override public TxnType transactionType() { return declared().transactionType(); }

	/**
	 * Checks if the dataset, as queried, contains a specific quad.
	 *
	 * @param g the graph node
	 * @param s the subject node
	 * @param p the predicate node
	 * @param o the object node
	 * @return true if the quad is contained in the dataset, false otherwise
	 */
	@Override public boolean contains(Node g, Node s, Node p, Node o) {
		return contains(Quad.create(g, s, p, o));
	}

	/**
	 * Checks if the dataset, as queried, contains a specific quad.
	 *
	 * @param quad the quad to check
	 * @return true if the quad is contained in the dataset, false otherwise
	 */
	@Override public boolean contains(Quad quad) {
		log.trace("contains:", quad);
		return find(quad).hasNext();
	}

	/**
	 * Aborts the current transaction. What it wrote is gone, and so is the private evaluation of it; the shared
	 * evaluation never included uncommitted data, so it stays valid.
	 */
	@Override public void abort() {
		log.trace("abort()");
		declared().abort();
		cache().forgetTransaction();
	}

	/**
	 * Begins a transaction with the specified read/write mode. The cache records the stamp around the opening, as for
	 * {@link #begin(TxnType)}, which differs only in that it first aborts a transaction the thread still has open.
	 *
	 * @param readWrite the read/write mode
	 */
	@Override public void begin(ReadWrite readWrite) {
		cache().begin(() -> declared().begin(readWrite));
	}

	/**
	 * Begins a transaction with the specified transaction type; one the thread still has open is aborted first. This
	 * is the form Fuseki calls.
	 *
	 * @param type the transaction type
	 */
	@Override public void begin(TxnType type) {
		try {
			if (isInTransaction()) {
				log.warn("DecDataset.begin(" + type + "): already in a transaction, aborting the previous one");
				abort();
			}
			cache().begin(() -> declared().begin(type));
		} catch (Exception e) {
			log.error("DecDataset.begin(" + type + ") failed:", e.toString());
			throw e;
		}
	}

	/**
	 * Commits the current transaction; a write transaction counts as a commit for the cache.
	 */
	@Override public void commit() {
		cache().commit(declared()::commit);
	}

	/**
	 * Ends the current transaction.
	 */
	@Override public void end() {
		declared().end();
		cache().forgetTransaction();
	}
}
