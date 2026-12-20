/*
 * SPDX-License-Identifier: MIT
 * GraphNameGuard.java - GRAPH ?w gives no rows, and no error, for a binding of ?w that cannot name a graph.
 */
package org.w3id.conjectures;

import org.apache.jena.graph.Node;
import org.apache.jena.sparql.algebra.op.OpGraph;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.ExecutionContext;
import org.apache.jena.sparql.engine.QueryIterator;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.engine.iterator.QueryIterProcessBinding;
import org.apache.jena.sparql.engine.main.OpExecutor;
import org.apache.jena.sparql.engine.main.OpExecutorFactory;

/**
 * The query engine of Jena raises {@code ARQInternalErrorException} ("Not a URI or blank node") when the variable of a {@code GRAPH ?w}
 * pattern is already bound to something that cannot name a graph: a triple term or a literal. In the chain of queries of the contract
 * ({@code ?a1 ?k ?w1 . GRAPH ?w1 { ?a2 ?k ?w2 } GRAPH ?w2 { … }}) that happens as soon as a cognitive predicate cites a world without a
 * name, which stays a triple term in the reality (and a literal, if the object of a cognitive predicate is one). The SPARQL
 * rule is that such a binding matches nothing, and the reasoner never answers a query with an error of its own, so this executor drops
 * the solutions whose graph variable is bound to such a term before the pattern is evaluated: zero rows for that binding, the others
 * unchanged. Everything else is the standard executor.
 *
 * <p>The guard acts only when the data call dec ({@link Evaluation#callsDec()}): without a triple that has a term in the DEC namespace the
 * reasoner answers as a plain Fuseki with inference would, and Fuseki raises its error. The executor is chosen for each query, on the
 * evaluation that answers it.
 *
 * <p>State: none. {@link #FACTORY} is installed in the context of the dataset by {@link DecDataset}, which the engine reads for every query.
 */
final class GraphNameGuard extends OpExecutor {
	/** The factory to install in the context of a dataset with {@code QC.setFactory}. */
	static final OpExecutorFactory FACTORY = execCxt -> execCxt.getDataset() instanceof DecDataset dataset && !dataset.evaluation().callsDec()
		? OpExecutor.stdFactory.create(execCxt) : new GraphNameGuard(execCxt);

	private GraphNameGuard(ExecutionContext execCxt) {
		super(execCxt);
	}

	/**
	 * Evaluates a {@code GRAPH} pattern as the standard executor does, after dropping the solutions whose graph variable is bound to a
	 * term that cannot name a graph.
	 *
	 * @param opGraph the pattern
	 * @param input the solutions so far
	 * @return the solutions of the pattern
	 */
	@Override
	protected QueryIterator execute(OpGraph opGraph, QueryIterator input) {
		Node graph = opGraph.getNode();
		if (!graph.isVariable()) {
			return super.execute(opGraph, input);
		}
		Var variable = Var.alloc(graph);
		QueryIterator names = new QueryIterProcessBinding(input, execCxt) {
			@Override
			public Binding accept(Binding binding) {
				Node bound = binding.get(variable);
				return bound == null || bound.isURI() || bound.isBlank() ? binding : null;
			}
		};
		return super.execute(opGraph, names);
	}
}
