/*
 * SPDX-License-Identifier: MIT
 * OriginForms.java - the form a world without a name is given back in, and what of the backend's closure is noise (taken from Evaluation).
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_OBJECT;
import static org.w3id.conjectures.DecUtils.RDF_PREDICATE;
import static org.w3id.conjectures.DecUtils.RDF_STATEMENT;
import static org.w3id.conjectures.DecUtils.RDF_SUBJECT;
import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * How {@link Evaluation} writes the consequences of a world cited without a name (a triple term or a reification) in the form it was cited with, and what it leaves out of
 * them: what the backend says about its own vocabulary ({@link #isBackendNoise}).
 *
 * <p>State: none, the methods are static.
 */
final class OriginForms {
	private OriginForms() {
	}

	/** The predicates whose statements can be a mere tautology or a typing against the standard vocabulary. */
	private static final Set<String> SELF_DESCRIBING = Set.of(RDF_TYPE.getURI(),
		DecUtils.RDFS_NS + "subClassOf", DecUtils.RDFS_NS + "subPropertyOf",
		DecUtils.OWL_SAME_AS.getURI(), DecUtils.OWL_NS + "equivalentClass", DecUtils.OWL_NS + "equivalentProperty");

	/**
	 * Gives back a world cited without a name in the form it was cited with. The world groups every content cited with
	 * the same actor and predicate, so for each non-trivial statement X it holds that was not declared, and each
	 * statement that cites it: a triple term gives {@code s p <<X>>}; a reification gives a
	 * reification of X linked to the same subject (or object) as the original one. The content the world was declared
	 * with needs no new form: it is in the answer as declared, whichever of the grouped contents it is. What the backend
	 * says about its own vocabulary is not given back as a belief either ({@link #isBackendNoise}), so only the
	 * consequences of the content come out.
	 *
	 * <p>The reification nodes of the other statements are blank nodes whose label is a digest of the world's id and
	 * of X: deterministic (the same content in the same context gives the same label, whatever was loaded before),
	 * never a counter, and the id itself does not appear.
	 */
	static void restoreOriginForm(Graph view, DecWorld world, Graph axioms) {
		for (Triple citing : world.citingStatements()) {
			boolean citesAsObject = world.origins().contains(citing.getObject());
			boolean star = citing.getObject().isNodeTriple() || citing.getSubject().isNodeTriple();
			world.core().find().forEachRemaining(x -> {
				// the contents the world was declared with are already in the answer, in the form they were cited with
				if (DecUtils.isTrivial(x) || world.declared().contains(x) || isBackendNoise(x, axioms)) {
					return;
				}
				Node form;
				if (star) {
					form = NodeFactory.createTripleNode(x);
				} else {
					form = reification(view, world, x);
				}
				view.add(citesAsObject
					? Triple.create(citing.getSubject(), citing.getPredicate(), form)
					: Triple.create(form, citing.getPredicate(), citing.getObject()));
			});
		}
	}

	/**
	 * The statements the backend produces from nothing: its closure of the empty graph, to the fixed point as the closure of every world is when the data call dec
	 * (what the axioms derive among themselves, {@code rdfs:range rdfs:subPropertyOf rdfs:range}, is in the closure of a world and is not a consequence of its content).
	 *
	 * @param backend the domain inference backend
	 * @param toFixedPoint true when the closures of the evaluation are to the fixed point (the data call dec), false for one run of the backend
	 * @return its axioms, as a graph (empty for a backend without any)
	 */
	static Graph backendAxioms(Reasoner backend, boolean toFixedPoint) {
		if (toFixedPoint) {
			return BackendClosure.close(backend, GraphFactory.createDefaultGraph());
		}
		Graph axioms = GraphFactory.createDefaultGraph();
		ModelFactory.createInfModel(backend, ModelFactory.createDefaultModel()).getGraph().find().forEachRemaining(axioms::add);
		return axioms;
	}

	/**
	 * Whether a statement is something the backend would say about its own vocabulary and not a consequence of what a
	 * world holds: a statement of the closure of the empty graph, or a typing or subsumption of a term against the
	 * standard vocabulary ({@code :x a rdfs:Resource}, {@code :C a rdfs:Class}, {@code :C rdfs:subClassOf rdfs:Resource}),
	 * or a tautology ({@code :C rdfs:subClassOf :C}, {@code :x owl:sameAs :x}). Typing statements against RDF, RDFS, OWL
	 * and XSD hold of any term the backend sees, whatever the content says.
	 *
	 * @param x a statement of the closure of a world
	 * @param axioms the backend's closure of the empty graph
	 * @return true if the statement must not be given back as a consequence of the content
	 */
	static boolean isBackendNoise(Triple x, Graph axioms) {
		if (axioms.contains(x)) {
			return true;
		}
		if (!SELF_DESCRIBING.contains(x.getPredicate().getURI())) {
			return false;
		}
		Node o = x.getObject();
		return x.getSubject().equals(o) || (o.isURI() && DecUtils.isStandardVocabulary(o.getURI()));
	}

	/** Adds the reification of {@code x} to the view under a blank node derived from the world and from {@code x}; returns that node. */
	private static Node reification(Graph view, DecWorld world, Triple x) {
		Node node = NodeFactory.createBlankNode("dec" + DecUtils.digest(world.id() + " " + x));
		view.add(Triple.create(node, RDF_TYPE, RDF_STATEMENT));
		view.add(Triple.create(node, RDF_SUBJECT, x.getSubject()));
		view.add(Triple.create(node, RDF_PREDICATE, x.getPredicate()));
		view.add(Triple.create(node, RDF_OBJECT, x.getObject()));
		return node;
	}
}
