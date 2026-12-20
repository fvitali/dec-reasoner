/*
 * SPDX-License-Identifier: MIT
 * BackendClosureAxiomsTest.java - the fixed point of the RDFS backend is Jena run again on its own result, axioms included.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;

/**
 * The closure to the fixed point is the Jena RDFS reasoner run again on its own result, as materialized with its axioms, until a run adds nothing. A run that is
 * given the result without the axioms loses what the axioms derive only together with the data of the first run (five statements about {@code rdf:List},
 * {@code rdf:Statement}, {@code rdfs:Literal}, {@code rdfs:Datatype} and {@code rdfs:ContainerMembershipProperty}), and never derives what they derive among
 * themselves ({@code rdfs:range rdfs:subPropertyOf rdfs:range} and the like).
 */
class BackendClosureAxiomsTest {
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private final Reasoner backend = BaseReasoners.create(RDFSRuleReasonerFactory.URI, null, false);

	private static Node ex(String name) {
		return NodeFactory.createURI("http://ex/" + name);
	}

	/** A small world in which a run on the result without the axioms loses five statements that the first run gave (seed 1000222 of {@code RdfsClosureTest}). */
	private Graph data() {
		Graph graph = GraphFactory.createDefaultGraph();
		Node blank = NodeFactory.createBlankNode("b");
		Node other = NodeFactory.createBlankNode("n");
		graph.add(Triple.create(ex("C0"), ex("p2"), blank));
		graph.add(Triple.create(ex("C3"), ex("p0"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDinteger)));
		graph.add(Triple.create(ex("i1"), ex("p1"), ex("p2")));
		graph.add(Triple.create(ex("p2"), ex("p3"), ex("p2")));
		graph.add(Triple.create(ex("p3"), ex("p3"), ex("p1")));
		graph.add(Triple.create(ex("p3"), NodeFactory.createURI(RDF + "type"), NodeFactory.createURI(RDF + "Property")));
		graph.add(Triple.create(blank, NodeFactory.createURI(RDF + "type"), ex("C3")));
		graph.add(Triple.create(other, ex("p2"), ex("p3")));
		return graph;
	}

	private static Triple sub(String subject, String predicate, String object) {
		return Triple.create(NodeFactory.createURI(subject), NodeFactory.createURI(predicate), NodeFactory.createURI(object));
	}

	private Set<Triple> run(Graph graph) {
		return new HashSet<>(ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(graph)).getGraph().find().toList());
	}

	/** Jena run on its own result, whole, until it adds nothing. */
	private Set<Triple> repeated(Graph graph) {
		Graph current = graph;
		for (int i = 0; i < 10; i++) {
			Graph next = GraphFactory.createDefaultGraph();
			run(current).forEach(next::add);
			if (next.size() == current.size()) {
				return next.find().toSet();
			}
			current = next;
		}
		throw new IllegalStateException("Jena does not settle");
	}

	@Test
	void theFiveStatementsOfASingleRunOfJenaAreKept() {
		Set<Triple> closed = BackendClosure.close(backend, data()).find().toSet();
		assertTrue(closed.containsAll(run(data())), "the fixed point holds all that one run of Jena gives");
		for (Triple five : new Triple[] { sub(RDF + "List", RDFS + "subClassOf", RDF + "List"), sub(RDF + "Statement", RDFS + "subClassOf", RDF + "Statement"),
			sub(RDFS + "ContainerMembershipProperty", RDFS + "subClassOf", RDFS + "Resource"), sub(RDFS + "Datatype", RDFS + "subClassOf", RDFS + "Resource"),
			sub(RDFS + "Literal", RDFS + "subClassOf", RDFS + "Literal") }) {
			assertTrue(closed.contains(five), five.toString());
		}
	}

	@Test
	void whatTheAxiomsDeriveAmongThemselvesIsKept() {
		Set<Triple> closed = BackendClosure.close(backend, data()).find().toSet();
		assertTrue(closed.contains(sub(RDFS + "range", RDFS + "subPropertyOf", RDFS + "range")));
		assertTrue(closed.contains(sub(RDF + "Seq", RDFS + "subClassOf", RDFS + "Resource")));
	}

	@Test
	void theFixedPointIsJenaRepeatedOnItsOwnResult() {
		Graph world = data();
		assertEquals(repeated(world), BackendClosure.close(backend, world).find().toSet());
		assertEquals(repeated(GraphFactory.createDefaultGraph()), BackendClosure.close(backend, GraphFactory.createDefaultGraph()).find().toSet());
	}
}
