/*
 * SPDX-License-Identifier: MIT
 * RdfsClosureTest.java - the closure by statement of the RDFS reasoner against the Jena RDFS reasoner.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;

/**
 * {@link RdfsClosure} must give the closure of the Jena RDFS reasoner, whatever the world: the statements the world is made of, as one graph or as
 * several, with doubles, with a graph that other worlds share, and as a receiver of what a donor hands on. The oracle is
 * {@link BackendClosure#close} on the union of the graphs; the cases are random, with fixed seeds (a failure says the seed and prints the graphs), and a
 * few are fixed. A world that {@code deductions} declines (answers null) is closed by the reasoner and is not compared; a minimum share of the
 * worlds must be served, or the test would compare nothing.
 */
class RdfsClosureTest {
	private static final String EX = "urn:example:rdfs-closure:";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String XSD = "http://www.w3.org/2001/XMLSchema#";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";

	private static final Node TYPE = uri(RDF + "type");
	private static final Node SUB_CLASS = uri(RDFS + "subClassOf");
	private static final Node SUB_PROPERTY = uri(RDFS + "subPropertyOf");
	private static final Node DOMAIN = uri(RDFS + "domain");
	private static final Node RANGE = uri(RDFS + "range");
	private static final Node RDFS_CLASS = uri(RDFS + "Class");
	private static final Node RDF_PROPERTY = uri(RDF + "Property");
	private static final Node MEMBER_PROPERTY = uri(RDFS + "ContainerMembershipProperty");
	private static final Node MEMBER = uri(RDFS + "member");

	private static final List<Node> CLASSES = List.of(uri(EX + "C0"), uri(EX + "C1"), uri(EX + "C2"), uri(EX + "C3"));
	private static final List<Node> PROPERTIES = List.of(uri(EX + "p0"), uri(EX + "p1"), uri(EX + "p2"), uri(EX + "p3"));
	private static final List<Node> INDIVIDUALS = List.of(uri(EX + "i0"), uri(EX + "i1"), uri(EX + "i2"), uri(EX + "i3"), uri(EX + "i4"));
	/** Nodes whose text begins with "rdf": the permeation takes the statements about them for noise of the reasoner (DecUtils.isTrivial), whatever they are. */
	private static final Node RDF_BLANK = NodeFactory.createBlankNode("rdfNodo");
	private static final Node RDF_URI = uri("rdfNodo");
	private static final List<Node> BLANKS = List.of(NodeFactory.createBlankNode("b0"), NodeFactory.createBlankNode("b1"));
	private static final List<Node> LITERALS = List.of(NodeFactory.createLiteralString("text"),
		NodeFactory.createLiteralDT("1", XSDDatatype.XSDinteger),
		NodeFactory.createLiteralLang("testo", "it"));
	private static final List<Node> DATA_PREDICATES = List.of(TYPE, uri(RDFS + "label"), uri(OWL + "sameAs"), uri(RDF + "_1"), MEMBER, uri(RDF + "subject"),
		uri(EX + "q"));

	/** The blank nodes the graphs declare: the others are inventions of the reasoner and are not handed on. */
	private static final Set<Node> DECLARED_BLANKS = new HashSet<>(List.of(RDF_BLANK, BLANKS.get(0), BLANKS.get(1)));

	private final Reasoner backend = BaseReasoners.create(RDFSRuleReasonerFactory.URI, null, false);

	private static Node uri(String iri) {
		return NodeFactory.createURI(iri);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static Graph graphOf(Triple... triples) {
		return graphOf(List.of(triples));
	}

	private static Graph graphOf(List<Triple> triples) {
		Graph graph = GraphFactory.createDefaultGraph();
		triples.forEach(graph::add);
		return graph;
	}

	// ---- the generator ----

	private static <T> T pick(Random random, List<T> from) {
		return from.get(random.nextInt(from.size()));
	}

	/** 0-6 statements of schema: sub-classes, sub-properties, domains, ranges (also of literals), classes and properties, container membership. */
	private static List<Triple> schema(Random random, int most) {
		List<Triple> out = new ArrayList<>();
		int n = random.nextInt(most + 1);
		for (int i = 0; i < n; i++) {
			switch (random.nextInt(9)) {
				case 0 -> out.add(t(pick(random, CLASSES), SUB_CLASS, pick(random, CLASSES)));
				case 1 -> out.add(t(pick(random, PROPERTIES), SUB_PROPERTY, pick(random, PROPERTIES)));
				case 2 -> out.add(t(pick(random, PROPERTIES), DOMAIN, pick(random, CLASSES)));
				case 3 -> out.add(t(pick(random, PROPERTIES), RANGE, pick(random, CLASSES)));
				case 4 -> out.add(t(pick(random, PROPERTIES), RANGE, random.nextBoolean() ? uri(RDFS + "Literal") : uri(XSD + "integer")));
				case 5 -> out.add(t(pick(random, CLASSES), TYPE, RDFS_CLASS));
				case 6 -> out.add(t(pick(random, PROPERTIES), TYPE, random.nextBoolean() ? RDF_PROPERTY : MEMBER_PROPERTY));
				case 7 -> out.add(t(pick(random, PROPERTIES), SUB_PROPERTY, MEMBER));
				default -> out.add(t(pick(random, CLASSES), SUB_CLASS, uri(RDFS + "Resource")));
			}
		}
		return out;
	}

	private static Node someSubject(Random random, boolean rdfBlank) {
		return switch (random.nextInt(rdfBlank ? 5 : 4)) {
			case 0 -> pick(random, CLASSES);
			case 1 -> pick(random, PROPERTIES);
			case 2 -> pick(random, BLANKS);
			case 3 -> pick(random, INDIVIDUALS);
			default -> random.nextBoolean() ? RDF_BLANK : RDF_URI;
		};
	}

	/** 0-8 statements of data: any kind of subject, the predicates of the vocabularies and of the user, literals and nodes as objects. */
	private static List<Triple> data(Random random, int most, boolean rdfBlank) {
		List<Triple> out = new ArrayList<>();
		int n = random.nextInt(most + 1);
		for (int i = 0; i < n; i++) {
			Node subject = someSubject(random, rdfBlank);
			Node predicate = random.nextInt(3) == 0 ? pick(random, DATA_PREDICATES) : pick(random, PROPERTIES);
			Node object;
			if (predicate.equals(TYPE)) {
				object = random.nextBoolean() ? pick(random, CLASSES) : uri(RDFS + "Resource");
			} else {
				object = switch (random.nextInt(6)) {
					case 0 -> pick(random, LITERALS);
					case 1 -> pick(random, CLASSES);
					case 2 -> pick(random, PROPERTIES);
					case 3 -> pick(random, BLANKS);
					case 4 -> subject;
					default -> pick(random, INDIVIDUALS);
				};
			}
			out.add(t(subject, predicate, object));
		}
		return out;
	}

	private static List<Triple> mixed(Random random, int schemaMost, int dataMost, boolean rdfBlank) {
		List<Triple> all = schema(random, schemaMost);
		all.addAll(data(random, dataMost, rdfBlank));
		return all;
	}

	// ---- the comparison ----

	/** What the Jena reasoner gives for the statements of the graphs together. */
	private Set<Triple> jena(List<Graph> graphs) {
		Graph input = GraphFactory.createDefaultGraph();
		graphs.forEach(g -> g.find().forEachRemaining(input::add));
		return BackendClosure.close(backend, input).find().toSet();
	}

	/** The graphs and what the closure adds to them, read as a set. */
	private static Set<Triple> ours(List<Graph> graphs, RdfsClosure.Added added) {
		Set<Triple> all = new HashSet<>();
		graphs.forEach(g -> g.find().forEachRemaining(all::add));
		added.layers().forEach(g -> g.find().forEachRemaining(all::add));
		return all;
	}

	private static Set<String> show(Set<Triple> triples) {
		Set<String> out = new TreeSet<>();
		triples.forEach(x -> out.add(x.toString().replace(EX, ":")));
		return out;
	}

	/** The differences between the closure by statement and the one of Jena, or null if there are none or the world is declined. */
	private String difference(RdfsClosure closure, List<Graph> graphs, int[] counts) {
		RdfsClosure.Added added = closure.deductions(graphs);
		if (added == null) {
			counts[1]++;
			return null;
		}
		counts[0]++;
		Set<Triple> expected = jena(graphs);
		Set<Triple> actual = ours(graphs, added);
		if (expected.equals(actual)) {
			return null;
		}
		Set<Triple> missing = new HashSet<>(expected);
		missing.removeAll(actual);
		Set<Triple> extra = new HashSet<>(actual);
		extra.removeAll(expected);
		StringBuilder text = new StringBuilder("graphs:");
		for (Graph graph : graphs) {
			text.append("\n  ").append(show(graph.find().toSet()));
		}
		return text.append("\n  missing: ").append(show(missing)).append("\n  extra: ").append(show(extra)).toString();
	}

	private static void settle(List<String> failures, int[] counts, int minimumServed) {
		assertTrue(failures.isEmpty(), failures.size() + " worlds differ from the Jena closure; the first:\n" + String.join("\n", failures.subList(0, Math.min(3, failures.size()))));
		assertTrue(counts[0] >= minimumServed * (counts[0] + counts[1]) / 100, "too few worlds served by the closure by statement: " + counts[0] + " of " + (counts[0] + counts[1]));
	}

	// ---- random worlds ----

	@Test
	void randomWorldInOneGraph() {
		RdfsClosure closure = RdfsClosure.of(backend);
		List<String> failures = new ArrayList<>();
		int[] counts = new int[2];
		for (int seed = 0; seed < 1500; seed++) {
			Random random = new Random(1_000_000L + seed);
			String found = difference(closure, List.of(graphOf(mixed(random, 6, 8, true))), counts);
			if (found != null) {
				failures.add("seed " + (1_000_000L + seed) + " " + found);
			}
		}
		settle(failures, counts, 50);
	}

	@Test
	void randomWorldInSeveralGraphsWithDoubles() {
		RdfsClosure closure = RdfsClosure.of(backend);
		List<String> failures = new ArrayList<>();
		int[] counts = new int[2];
		for (int seed = 0; seed < 1500; seed++) {
			Random random = new Random(2_000_000L + seed);
			List<Triple> all = mixed(random, 6, 8, true);
			int graphCount = 2 + random.nextInt(2);
			List<List<Triple>> parts = new ArrayList<>();
			for (int i = 0; i < graphCount; i++) {
				parts.add(new ArrayList<>());
			}
			for (Triple triple : all) {
				parts.get(random.nextInt(graphCount)).add(triple);
				if (random.nextInt(4) == 0) {
					parts.get(random.nextInt(graphCount)).add(triple);
				}
			}
			List<Graph> graphs = new ArrayList<>();
			parts.forEach(part -> graphs.add(graphOf(part)));
			String found = difference(closure, graphs, counts);
			if (found != null) {
				failures.add("seed " + (2_000_000L + seed) + " " + found);
			}
		}
		settle(failures, counts, 50);
	}

	/** The same base graph in many worlds, with other graphs that change (and sometimes the schema): what a graph derives is kept with the graph. */
	@Test
	void randomWorldsThatShareABaseGraph() {
		RdfsClosure closure = RdfsClosure.of(backend);
		List<String> failures = new ArrayList<>();
		int[] counts = new int[2];
		for (int base = 0; base < 120; base++) {
			Random random = new Random(3_000_000L + base);
			Graph shared = graphOf(mixed(random, 4, 6, true));
			for (int world = 0; world < 12; world++) {
				List<Graph> graphs = new ArrayList<>();
				graphs.add(shared);
				int others = 1 + random.nextInt(2);
				for (int i = 0; i < others; i++) {
					graphs.add(graphOf(mixed(random, random.nextBoolean() ? 3 : 0, 6, true)));
				}
				String found = difference(closure, graphs, counts);
				if (found != null) {
					failures.add("base seed " + (3_000_000L + base) + " world " + world + " " + found);
				}
			}
		}
		settle(failures, counts, 50);
	}

	/**
	 * A chain of worlds each of which receives what the one before hands on, as {@link Permeation} does: the graphs of the donor without the trivial
	 * statements, what the closure derived, and the receiver's own graph, whose schema may be bigger. Each world is compared with the
	 * reasoner on the union of what it is made of.
	 */
	@Test
	void randomChainsOfDonorsAndReceivers() {
		chains(4_000_000L, false);
	}

	/** The same chains with a node whose text begins with "rdf" among the subjects: see {@link #aUriLabelledRdfAndASchemaThatGrowsBetweenDonorAndReceiver}. */
	@Test
	void randomChainsWithNodesLabelledRdf() {
		chains(5_000_000L, true);
	}

	private void chains(long firstSeed, boolean rdfNodes) {
		RdfsClosure closure = RdfsClosure.of(backend);
		List<String> failures = new ArrayList<>();
		int[] counts = new int[2];
		for (int seed = 0; seed < 1000; seed++) {
			long full = firstSeed + seed;
			Random random = new Random(full);
			List<Graph> graphs = new ArrayList<>(List.of(graphOf(mixed(random, 4, 6, rdfNodes))));
			for (int level = 0; level < 1 + random.nextInt(3) && graphs != null; level++) {
				String found = difference(closure, graphs, counts);
				if (found != null) {
					failures.add("chain seed " + full + " level " + level + " " + found);
					break;
				}
				graphs = receiver(closure, graphs, graphOf(mixed(random, random.nextBoolean() ? 3 : 0, 6, rdfNodes)));
			}
		}
		settle(failures, counts, 40);
	}

	/** The graphs of a world that receives from the world made of the graphs given, as Permeation builds them; null if the donor is not served. */
	private List<Graph> receiver(RdfsClosure closure, List<Graph> donor, Graph own) {
		RdfsClosure.Added added = closure.deductions(donor);
		if (added == null) {
			return null;
		}
		List<Graph> received = new ArrayList<>();
		received.add(own);
		donor.forEach(graph -> received.add(handedPart(graph)));
		added.layers().forEach(layer -> received.add(handedPart(layer)));
		return received;
	}

	/** What a graph contributes to what a world hands on: the graph if all its statements are handed on, else a graph of the ones that are. */
	private static Graph handedPart(Graph graph) {
		List<Triple> kept = new ArrayList<>();
		boolean all = true;
		for (Triple triple : graph.find().toList()) {
			if (DecUtils.isTrivial(triple) || !HandedOn.isHandedOn(triple, DECLARED_BLANKS)) {
				all = false;
			} else {
				kept.add(triple);
			}
		}
		return all ? graph : graphOf(kept);
	}

	// ---- fixed cases ----

	@Test
	void theSchemaGrowsBetweenDonorAndReceiver() {
		RdfsClosure closure = RdfsClosure.of(backend);
		Node a = INDIVIDUALS.get(0);
		Node b = INDIVIDUALS.get(1);
		Graph donor = graphOf(t(a, PROPERTIES.get(0), b), t(PROPERTIES.get(0), RANGE, CLASSES.get(0)), t(PROPERTIES.get(0), SUB_PROPERTY, PROPERTIES.get(1)));
		Graph own = graphOf(t(CLASSES.get(0), SUB_CLASS, CLASSES.get(1)), t(PROPERTIES.get(1), DOMAIN, CLASSES.get(2)));
		int[] counts = new int[2];
		assertNull(difference(closure, List.of(donor), counts));
		List<Graph> graphs = receiver(closure, List.of(donor), own);
		assertNotNull(graphs);
		assertNull(difference(closure, graphs, counts));
		Set<Triple> ours = ours(graphs, closure.deductions(graphs));
		assertTrue(ours.contains(t(a, TYPE, CLASSES.get(2))), "the receiver derives from what the donor derived under the bigger schema");
		assertTrue(ours.contains(t(b, TYPE, CLASSES.get(1))));
		assertEquals(2, counts[0]);
	}

	@Test
	void theSameGraphUnderAnotherSchemaDerivesAgain() {
		RdfsClosure closure = RdfsClosure.of(backend);
		Graph data = graphOf(t(INDIVIDUALS.get(0), PROPERTIES.get(0), INDIVIDUALS.get(1)));
		Graph first = graphOf(t(PROPERTIES.get(0), DOMAIN, CLASSES.get(0)));
		Graph second = graphOf(t(PROPERTIES.get(0), DOMAIN, CLASSES.get(1)), t(CLASSES.get(1), SUB_CLASS, CLASSES.get(2)));
		int[] counts = new int[2];
		assertNull(difference(closure, List.of(data, first), counts));
		assertNull(difference(closure, List.of(data, second), counts));
		assertNull(difference(closure, List.of(data), counts));
		assertNull(difference(closure, List.of(data, first, second), counts));
		assertEquals(4, counts[0]);
	}

	@Test
	void anEmptyWorldAndAWorldOfSchemaOnly() {
		RdfsClosure closure = RdfsClosure.of(backend);
		int[] counts = new int[2];
		assertNull(difference(closure, List.of(), counts));
		assertNull(difference(closure, List.of(GraphFactory.createDefaultGraph()), counts));
		assertNull(difference(closure, List.of(graphOf(t(CLASSES.get(0), SUB_CLASS, CLASSES.get(1)), t(PROPERTIES.get(0), DOMAIN, CLASSES.get(0)))), counts));
		assertEquals(3, counts[0]);
	}

	@Test
	void aWorldWithATripleTermOrALiteralSubjectIsDeclined() {
		RdfsClosure closure = RdfsClosure.of(backend);
		Node quoted = NodeFactory.createTripleNode(t(INDIVIDUALS.get(0), PROPERTIES.get(0), INDIVIDUALS.get(1)));
		assertNull(closure.deductions(List.of(graphOf(t(INDIVIDUALS.get(2), PROPERTIES.get(1), quoted)))));
		assertNull(closure.deductions(List.of(graphOf(t(quoted, PROPERTIES.get(1), INDIVIDUALS.get(2))))));
	}

	@Test
	void onlyTheStandardRdfsReasonerIsServed() {
		assertNotNull(RdfsClosure.of(backend));
		assertNull(RdfsClosure.of(BaseReasoners.create("http://jena.hpl.hp.com/2003/OWLMicroFBRuleReasoner", null, false)));
	}

	/** A blank node labelled "rdf..." is not noise: its text is "_:rdfNodo", and the donor hands on its statements, so nothing is lost. */
	@Test
	void aBlankNodeLabelledRdfAndASchemaThatGrowsBetweenDonorAndReceiver() {
		assertNull(growingSchemaThroughANode(RDF_BLANK));
	}

	/**
	 * The known case of the notes of E05-T013e (INVALIDAZIONE.md, "Terzo blocco", limits (b)): a node whose text begins with "rdf" and a schema that grows
	 * between the donor and the receiver. The donor hands on what it derived from the statement of that node ({@code <rdfNodo> p0 _:b0}, with a range: {@code _:b0 a C0}) as a
	 * derived graph, the statement itself it does not hand on (its subject is "trivial"), and the receiver, whose schema has {@code C0 rdfs:subClassOf C1}, does not
	 * derive again from the derived graph: it lacks {@code _:b0 a C1}, which the Jena reasoner gives.
	 */
	@Test
	void aUriLabelledRdfAndASchemaThatGrowsBetweenDonorAndReceiver() {
		assertNull(growingSchemaThroughANode(RDF_URI));
	}

	/** The difference of the receiver from the Jena closure when the donor's statement is about a given node; null if there is none. */
	private String growingSchemaThroughANode(Node source) {
		RdfsClosure closure = RdfsClosure.of(backend);
		Node target = BLANKS.get(0);
		Graph donor = graphOf(t(source, PROPERTIES.get(0), target), t(PROPERTIES.get(0), RANGE, CLASSES.get(0)));
		Graph own = graphOf(t(CLASSES.get(0), SUB_CLASS, CLASSES.get(1)));
		int[] counts = new int[2];
		assertNull(difference(closure, List.of(donor), counts));
		List<Graph> graphs = receiver(closure, List.of(donor), own);
		assertNotNull(graphs);
		String found = difference(closure, graphs, counts);
		assertEquals(2, counts[0], "the closure by statement declined a world of the case");
		return found;
	}
}
