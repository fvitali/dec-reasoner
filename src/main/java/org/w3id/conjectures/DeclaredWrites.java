/*
 * SPDX-License-Identifier: MIT
 * DeclaredWrites.java - the writes of the DEC dataset: what an update stores in, or removes from, the declared data.
 */
package org.w3id.conjectures;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;

/**
 * The write side of a {@link DecDataset}: adds and deletes on the declared store, with the rules that make the declared data
 * the only thing that is written. Every spelling of the default graph becomes one name, the reserved name
 * {@code dec:validationReport} cannot be written to, an option of the data ({@code [] dec:baseReasoner}, {@code dec:validate},
 * {@code dec:useCounterparts}) whose value is not admitted or conflicts with one already written is refused as it is written, and a
 * delete that names a counterpart reaches the declared terms it stands for.
 *
 * <p>Place in the model: used by {@link DecDataset}, which keeps the javadoc of the interface it implements and calls here.
 * Every change goes through the {@link EvaluationCache}, so that the next read knows the data changed. State: the declared
 * store, the cache and the two functions the dataset hands in; nothing of its own.
 */
final class DeclaredWrites {
	private static final DecLog log = DecLog.of(DecLog.DATASET);

	private final DatasetGraph store;
	private final EvaluationCache cache;
	private final Supplier<Evaluation> evaluation;
	private final Function<String, Reasoner> dataReasoner;

	/**
	 * Creates the writes of a dataset.
	 *
	 * @param store the declared store
	 * @param cache the cache every change goes through
	 * @param evaluation the current evaluation, which says what a counterpart name stands for
	 * @param dataReasoner the reasoner a datum of the data names, created the first time it is asked for (it fails when it cannot be created)
	 */
	DeclaredWrites(DatasetGraph store, EvaluationCache cache, Supplier<Evaluation> evaluation, Function<String, Reasoner> dataReasoner) {
		this.store = store;
		this.cache = cache;
		this.evaluation = evaluation;
		this.dataReasoner = dataReasoner;
	}

	/**
	 * Whether a graph node is the default graph.
	 *
	 * @param graphName the node to check
	 * @return true for the default graph, expressed as null, any, or either default graph name
	 */
	static boolean isDefaultGraph(Node graphName) {
		return graphName == null || graphName == Node.ANY || Quad.isDefaultGraph(graphName);
	}

	/** The name a graph has in the declared store: every spelling of the default graph (null, ANY, either default node) becomes one. */
	static Node declaredName(Node g) {
		return isDefaultGraph(g) ? Quad.defaultGraphNodeGenerated : g;
	}

	/**
	 * The terms a delete reaches in the declared store: an update that binds a counterpart name stands for the declared
	 * graph name, or for every form a world without a name is cited with. A counterpart is the object of a direct attribution
	 * and the subject of a reverse one, so the rule is applied to both.
	 */
	private List<Node> declaredTerms(Node g, Node term) {
		return term != null && term.isURI() && term.getURI().startsWith(DecUtils.counterpartPrefix) ? evaluation.get().declaredTerms(declaredName(g), term) : List.of(term);
	}

	/**
	 * The names {@code dec:validationReport} (the SHACL report, with or without shapes configured) and {@code dec:counterparts} (which world each
	 * counterpart stands for) are reserved: nothing can be written to a graph of those names.
	 *
	 * @param g the name of the graph written to
	 * @throws IllegalArgumentException if it is a reserved name
	 */
	private static void refuseReportGraph(Node g) {
		if (Validation.REPORT_GRAPH.equals(g)) {
			throw new IllegalArgumentException("the graph name " + g.getURI() + " is reserved for the SHACL validation report and cannot be written to");
		}
		if (Counterparts.COUNTERPARTS_GRAPH.equals(g)) {
			throw new IllegalArgumentException("the graph name " + g.getURI() + " is reserved for the counterparts of the worlds and cannot be written to");
		}
	}

	/**
	 * Adds a quad to the declared data.
	 *
	 * @param g the graph node
	 * @param s the subject node
	 * @param p the predicate node
	 * @param o the object node
	 * @throws IllegalArgumentException if the graph is the reserved report graph
	 */
	void add(Node g, Node s, Node p, Node o) {
		refuseReportGraph(g);
		log.debug("Add", g, s, p, o, 4, true);
		Node name = declaredName(g);
		if (Quad.isDefaultGraph(name) && Declarations.isOption(p)) {
			refuseBadOption(p, o);
		}
		cache.change(() -> store.add(name, s, p, o));
	}

	/**
	 * Refuses, as the statement is written, an option of the data ({@code [] dec:baseReasoner <uri>},
	 * {@code [] dec:validate true|false}, {@code [] dec:useCounterparts auto|true|false}) whose value is not admitted (a reasoner that cannot be created, such as the
	 * generic rule reasoner without a rules file in the configuration, included) or that conflicts with one already
	 * written, so the update fails and stores nothing. Every evaluation checks the same again, on all the data.
	 */
	private void refuseBadOption(Node p, Node o) {
		Object value = Declarations.optionValue(p, o);
		if (value instanceof String uri) {
			dataReasoner.apply(uri);
		}
		store.find(Quad.defaultGraphNodeGenerated, Node.ANY, p, Node.ANY).forEachRemaining(existing -> {
			if (!value.equals(Declarations.optionValue(p, existing.getObject()))) {
				throw new IllegalArgumentException("conflicting " + DecUtils.replacePrefixes(p.getURI()) + " in the data: "
					+ existing.getObject() + " is already declared, and " + o + " was added");
			}
		});
	}

	/**
	 * Adds a graph to the declared data.
	 *
	 * @param graphName the name of the graph
	 * @param graph the graph to add
	 * @throws IllegalArgumentException if the graph name is the reserved report graph
	 */
	void addGraph(Node graphName, Graph graph) {
		refuseReportGraph(graphName);
		if (isDefaultGraph(graphName)) {
			graph.find().forEachRemaining(t -> add(Quad.defaultGraphNodeGenerated, t.getSubject(), t.getPredicate(), t.getObject()));
		} else {
			cache.change(() -> store.addGraph(graphName, graph));
		}
	}

	/** Clears all data from the declared store. */
	void clear() {
		log.debug("clear()");
		cache.change(store::clear);
	}

	/**
	 * Deletes a quad from the declared data. A statement that is only inferred is not declared, so nothing changes. A
	 * subject or an object that is the name of a counterpart cited in the graph stands for the graph it is a counterpart of.
	 */
	void delete(Node g, Node s, Node p, Node o) {
		log.trace("delete", g, s, p, o);
		List<Node> subjects = declaredTerms(g, s);
		List<Node> objects = declaredTerms(g, o);
		cache.change(() -> subjects.forEach(subject -> objects.forEach(object -> store.delete(declaredName(g), subject, p, object))));
	}

	/** Deletes any declared quads matching the pattern, with the same reading of counterpart names as {@link #delete}. */
	void deleteAny(Node g, Node s, Node p, Node o) {
		log.trace("deleteAny", g, s, p, o);
		List<Node> subjects = declaredTerms(g, s);
		List<Node> objects = declaredTerms(g, o);
		cache.change(() -> subjects.forEach(subject -> objects.forEach(object -> store.deleteAny(g, subject, p, object))));
	}

	/** Removes a graph from the declared data. */
	void removeGraph(Node graphName) {
		cache.change(() -> store.removeGraph(graphName));
	}
}
