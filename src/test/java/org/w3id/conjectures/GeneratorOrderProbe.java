/*
 * SPDX-License-Identifier: MIT
 * GeneratorOrderProbe.java - child JVM entry point of GeneratorOrderTest: validates a fixed OWL Full graph and prints verdict, culprits, kind of set used by Generator and where the class was loaded from.
 */
package org.w3id.conjectures;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphWrapper;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.TriplePattern;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.reasoner.rulesys.impl.Generator;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/** Not a test (no test annotation): the child JVM main and the helpers of the in-process checks. */
final class GeneratorOrderProbe {

	private static final String NS = "http://example.org/gen#";

	private GeneratorOrderProbe() {
	}

	/** Result of one validation. */
	record Outcome(boolean valid, List<String> culprits, long finds) {
	}

	static Node n(String local) {
		return NodeFactory.createURI(NS + local);
	}

	/** A fixed graph with sameAs chains, class hierarchies and exactly one inconsistency (disjoint classes, one individual in both). */
	static Graph graph() {
		Graph g = GraphFactory.createDefaultGraph();
		int classes = 12;
		for (int c = 0; c < classes; c++) {
			g.add(Triple.create(n("C" + c), RDF.type.asNode(), OWL.Class.asNode()));
			if (c > 0) {
				g.add(Triple.create(n("C" + c), RDFS.subClassOf.asNode(), n("C" + (c - 1))));
			}
		}
		g.add(Triple.create(n("P"), RDF.type.asNode(), OWL.ObjectProperty.asNode()));
		g.add(Triple.create(n("P"), RDFS.domain.asNode(), n("C3")));
		g.add(Triple.create(n("P"), RDFS.range.asNode(), n("C5")));
		g.add(Triple.create(n("A"), OWL.disjointWith.asNode(), n("B")));
		g.add(Triple.create(n("A"), RDF.type.asNode(), OWL.Class.asNode()));
		g.add(Triple.create(n("B"), RDF.type.asNode(), OWL.Class.asNode()));
		int inds = 30;
		for (int i = 0; i < inds; i++) {
			g.add(Triple.create(n("i" + i), RDF.type.asNode(), n("C" + (i % classes))));
			g.add(Triple.create(n("i" + i), n("P"), n("i" + ((i + 1) % inds))));
			if (i % 3 == 0) {
				g.add(Triple.create(n("i" + i), OWL.sameAs.asNode(), n("j" + i)));
			}
		}
		g.add(Triple.create(n("bad"), RDF.type.asNode(), n("A")));
		g.add(Triple.create(n("bad"), RDF.type.asNode(), n("B")));
		return g;
	}

	/** Counts the find calls on the data graph. */
	private static final class Counting extends GraphWrapper {
		final AtomicLong finds = new AtomicLong();

		Counting(Graph g) {
			super(g);
		}

		@Override
		public ExtendedIterator<Triple> find(Triple t) {
			finds.incrementAndGet();
			return super.find(t);
		}

		@Override
		public ExtendedIterator<Triple> find(Node s, Node p, Node o) {
			finds.incrementAndGet();
			return super.find(s, p, o);
		}
	}

	static Outcome validate() {
		Reasoner backend = ReasonerRegistry.getOWLReasoner();
		Counting data = new Counting(graph());
		ValidityReport report = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(data)).validate();
		List<String> culprits = new ArrayList<>();
		report.getReports().forEachRemaining(r -> culprits.add(r.getType() + "|" + r.getDescription() + "|" + r.getExtension()));
		Collections.sort(culprits);
		return new Outcome(report.isValid(), culprits, data.finds.get());
	}

	/** Runtime class of the set used for generatingCPs and consumingCPs by a fresh Generator, via reflection. */
	static String setType(String field) throws ReflectiveOperationException {
		Generator g = new Generator(null, new TriplePattern(n("a"), n("b"), n("c")));
		Field f = Generator.class.getDeclaredField(field);
		f.setAccessible(true);
		return f.get(g).getClass().getName();
	}

	static String origin() {
		return String.valueOf(Generator.class.getProtectionDomain().getCodeSource().getLocation());
	}

	public static void main(String[] args) throws Exception {
		Outcome o = validate();
		System.out.println("PROBE origin=" + origin());
		System.out.println("PROBE generatingCPs=" + setType("generatingCPs"));
		System.out.println("PROBE consumingCPs=" + setType("consumingCPs"));
		System.out.println("PROBE valid=" + o.valid());
		for (String c : o.culprits()) {
			System.out.println("PROBE culprit=" + c);
		}
	}
}
