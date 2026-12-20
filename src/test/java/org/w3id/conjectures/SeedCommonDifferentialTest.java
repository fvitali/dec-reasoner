/*
 * SPDX-License-Identifier: MIT
 * SeedCommonDifferentialTest.java - the fixed point seeded with the closure of the common part of the worlds is the fixed point without the seed.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.query.ResultSet;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerException;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The seed ({@link CommonSeed}, {@code -Ddec.opt.seedCommon}) must not change a closure. The same sequence of worlds is closed by one {@link BackendClosure} with the switch off and by
 * another with it on (the seed lives as long as the closures of an evaluation, so the sequence is what makes it work), and for every world the part that says something of the names of the world
 * (the ground statements and the ones about the blank nodes the world declares: the blank nodes the backend invents are not comparable) must be the same, for OWL Mini and Full. The sequences are
 * families of worlds that share a random part (the generator of {@link OwlFixedPointTest}) and have each one of their own; the worlds of the existing datasets of the tests ({@link OwlFixedPointTest}
 * fixed worlds, with a schema in common); worlds that do not contain the common part (they must not be seeded, and are closed as always) and worlds that contain all of it but one statement
 * (the candidate must be rejected, not used); and a dataset with a shared world and many worlds, read through SPARQL. The least size of a common part is lowered to three statements,
 * because the worlds are small; each test says the seed was used, or the comparison would be blind.
 */
class SeedCommonDifferentialTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	/** The seed is a start of the fixed point of a world, and exists only with the option {@code dec.opt.fixedPoint}: the option is switched on for the class. */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	private static final String EX = "urn:example:seed-common:";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final int FAMILIES = Integer.getInteger("seedcommon.families", 12);
	private static final int WORLDS_IN_A_FAMILY = 6;
	/** The random worlds on which Jena does not return with OWL Full, as the standard reasoner (found by E08-T042a and E08-T048a): the common parts that are not used for Full. */
	private static final Set<Long> NOT_SETTLING_FULL = Set.of(8_000_012L, 8_000_031L, 8_000_040L);

	@BeforeEach
	void lowerTheLeastCommonPart() {
		System.setProperty(CommonSeed.MIN_PROPERTY, "3");
	}

	@AfterEach
	void restore() {
		System.clearProperty(CommonSeed.PROPERTY);
		System.clearProperty(CommonSeed.MIN_PROPERTY);
	}

	static Stream<String> profiles() {
		return Stream.of(OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI);
	}

	private static Node uri(String iri) {
		return NodeFactory.createURI(iri);
	}

	private static Node ex(String name) {
		return uri(EX + name);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static Graph graphOf(Set<Triple> triples) {
		Graph graph = GraphFactory.createDefaultGraph();
		triples.forEach(graph::add);
		return graph;
	}

	private static Set<Triple> triplesOf(Graph graph) {
		return new HashSet<>(graph.find().toList());
	}

	/** What the closures of a sequence gave, and how many worlds were seeded. */
	private record Outcome(List<Set<Triple>> closures, List<Set<Triple>> whole, int seeded, List<Integer> seededAfter) {
	}

	private static Set<Node> blanksOf(Graph graph) {
		Set<Node> blanks = new HashSet<>();
		graph.find().forEachRemaining(x -> {
			if (x.getSubject().isBlank()) {
				blanks.add(x.getSubject());
			}
			if (x.getObject().isBlank()) {
				blanks.add(x.getObject());
			}
		});
		return blanks;
	}

	private static Set<Triple> comparable(Graph closed, Set<Node> declared) {
		Set<Triple> out = new HashSet<>();
		closed.find().forEachRemaining(x -> {
			if ((!x.getSubject().isBlank() || declared.contains(x.getSubject())) && (!x.getObject().isBlank() || declared.contains(x.getObject()))) {
				out.add(x);
			}
		});
		return out;
	}

	/** Closes the worlds one after the other with one {@link BackendClosure}, as an evaluation does; a world that does not settle gives null. */
	private static Outcome close(Reasoner backend, List<Graph> worlds, boolean seed) {
		System.setProperty(CommonSeed.PROPERTY, String.valueOf(seed));
		EvaluationStats stats = EvaluationStats.begin();
		try {
			BackendClosure closures = new BackendClosure(backend, new ClosureMemo().begin(), stats, true);
			List<Set<Triple>> out = new ArrayList<>();
			List<Set<Triple>> whole = new ArrayList<>();
			List<Integer> seededAfter = new ArrayList<>();
			for (Graph world : worlds) {
				Set<Triple> closed;
				Set<Triple> all;
				try {
					Graph deduced = closures.deducedByBackend(world);
					closed = deduced == null ? null : comparable(UnionGraph.of(List.of(world, deduced)), blanksOf(world));
					all = deduced == null ? null : triplesOf(UnionGraph.of(List.of(world, deduced)));
				} catch (IllegalStateException | StackOverflowError | ReasonerException e) {
					closed = null;
					all = null;
				}
				out.add(closed);
				whole.add(all);
				seededAfter.add(stats.seeded());
			}
			return new Outcome(out, whole, stats.seeded(), seededAfter);
		} finally {
			EvaluationStats.end();
			System.clearProperty(CommonSeed.PROPERTY);
		}
	}

	/** Compares the sequence closed without and with the seed, world by world; returns the number of worlds that were compared and how many were seeded. */
	private static int[] compareSequence(String where, Reasoner backend, List<Graph> worlds) {
		Outcome without = close(backend, worlds, false);
		Outcome with = close(backend, worlds, true);
		assertEquals(0, without.seeded(), where + ": nothing is seeded with the switch off");
		int compared = 0;
		for (int i = 0; i < worlds.size(); i++) {
			Set<Triple> expected = without.closures().get(i);
			Set<Triple> actual = with.closures().get(i);
			if (expected == null || actual == null) {
				assertTrue(expected == null && actual == null, where + " world " + i + ": settles with only one of the two");
				continue;
			}
			compared++;
			assertEquals(expected, actual, where + " world " + i + ": missing " + minus(expected, actual) + " extra " + minus(actual, expected));
			assertEquivalentWithBlanks(where + " world " + i, worlds.get(i), without.whole().get(i), with.whole().get(i));
		}
		return new int[] { compared, with.seeded() };
	}

	/**
	 * The two closures of a world, whole (with the blank nodes that the backend invents: the witnesses of the existential restrictions of OWL Full), have the same ground part and imply each other
	 * by simple RDF entailment, in both directions ({@link BlankHomomorphism}). The comparison above does not see the loss of a true witness, because it leaves out the invented blank nodes.
	 */
	private static void assertEquivalentWithBlanks(String where, Graph world, Set<Triple> without, Set<Triple> with) {
		BlankHomomorphism.Verdict verdict = BlankHomomorphism.compare(without, with, blanksOf(world));
		assertTrue(verdict.equivalent(), where + ": without the seed and with it the closures are not equivalent: " + verdict.reason());
	}

	private static String minus(Set<Triple> first, Set<Triple> second) {
		Set<Triple> rest = new HashSet<>(first);
		rest.removeAll(second);
		return rest.size() > 6 ? rest.stream().limit(6).toList() + " and " + (rest.size() - 6) + " more" : rest.toString();
	}

	/**
	 * The worlds of a family: a random part in common, and a part of their own for each. For OWL Mini the own part is a random world too; for OWL Full, on which Jena does not return on a few
	 * unions of two random worlds (with the standard reasoner and without the seed too, found by running them), it is data only: typings and statements about the individuals the common part names.
	 */
	private static List<Graph> family(long seed, boolean dataOnly) {
		Set<Triple> common = triplesOf(OwlFixedPointTest.owlWorld(8_000_000L + seed));
		Random random = new Random(seed);
		List<Graph> worlds = new ArrayList<>();
		for (int i = 0; i < WORLDS_IN_A_FAMILY; i++) {
			Set<Triple> own = new HashSet<>();
			if (dataOnly) {
				for (int k = 1 + random.nextInt(4); k > 0; k--) {
					Node subject = uri("urn:example:owl-fixed-point:i" + random.nextInt(4));
					if (random.nextBoolean()) {
						own.add(t(subject, uri(RDF + "type"), uri("urn:example:owl-fixed-point:C" + random.nextInt(4))));
					} else {
						own.add(t(subject, uri("urn:example:owl-fixed-point:p" + random.nextInt(4)), uri("urn:example:owl-fixed-point:i" + random.nextInt(4))));
					}
				}
			} else {
				own.addAll(triplesOf(OwlFixedPointTest.owlWorld(8_200_000L + seed * 10 + i)));
			}
			own.addAll(common);
			worlds.add(graphOf(own));
		}
		return worlds;
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void randomFamiliesGiveTheSameClosures(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		boolean full = profile.equals(OWLFBRuleReasonerFactory.URI);
		int compared = 0;
		int seeded = 0;
		int families = full ? Math.max(1, FAMILIES / 2) : FAMILIES;
		for (long seed = 0; seed < families; seed++) {
			if (full && NOT_SETTLING_FULL.contains(8_000_000L + seed)) {
				continue;
			}
			int[] result = compareSequence(profile + " family " + seed, backend, family(seed, full));
			compared += result[0];
			seeded += result[1];
		}
		assertTrue(compared >= families * WORLDS_IN_A_FAMILY / 2, "most worlds are compared: " + compared);
		assertTrue(seeded > 0, "the seed was used in some world, or the comparison is blind");
	}

	/** Small worlds that share a schema, the fixed worlds of the existing test (little in common) and random worlds with nothing in common. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theFixedWorldsOfTheFixedPointTestGiveTheSameClosures(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Set<Triple> schema = Set.of(t(ex("Dog"), uri(RDFS + "subClassOf"), ex("Animal")), t(ex("Animal"), uri(RDFS + "subClassOf"), ex("Thing")), t(ex("owns"), uri(RDFS + "domain"), ex("Person")),
			t(ex("owns"), uri(RDFS + "range"), ex("Animal")), t(ex("near"), uri(RDF + "type"), uri(OWL + "SymmetricProperty")), t(ex("Hound"), uri(OWL + "equivalentClass"), ex("Dog")));
		List<Graph> worlds = new ArrayList<>();
		for (String data : List.of("rex a :Dog", "ann :owns :rex", "a :near b", "x :owns :y", "c a :Hound", "d :near e", "f :owns :g")) {
			Set<Triple> all = new HashSet<>(schema);
			String[] spo = data.split(" ");
			Node p = spo[1].equals("a") ? uri(RDF + "type") : ex(spo[1].substring(1));
			Node o = spo[2].startsWith(":") ? ex(spo[2].substring(1)) : ex(spo[2]);
			all.add(t(ex(spo[0]), p, o));
			worlds.add(graphOf(all));
		}
		int[] result = compareSequence(profile + " schema in common", backend, worlds);
		assertEquals(worlds.size(), result[0], "every world settles");
		assertTrue(result[1] > 0, "the schema in common was used as a seed");
		// the fixed worlds of the existing test as they are (nothing in common but what they happen to share), and the random worlds of its generator, unrelated
		compareSequence(profile + " fixed worlds", backend, new ArrayList<>(OwlFixedPointTest.fixedWorlds().values()));
		List<Graph> others = new ArrayList<>();
		for (long seed = 0; seed < 8; seed++) {
			others.add(OwlFixedPointTest.owlWorld(8_300_000L + seed));
		}
		compareSequence(profile + " worlds with nothing in common", backend, others);
	}

	/**
	 * Worlds that do not contain the common part are closed without the seed (and get the same closure), and a world that has the common part but one statement does not use the candidate
	 * that is not contained in it: the answers are the same, and the seed does not leak statements that the world does not have.
	 */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void worldsThatDoNotContainTheCommonPartAreNotSeededByIt(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Set<Triple> common = new HashSet<>(List.of(t(ex("A"), uri(RDFS + "subClassOf"), ex("B")), t(ex("B"), uri(RDFS + "subClassOf"), ex("C")), t(ex("p"), uri(RDFS + "domain"), ex("A")),
			t(ex("p"), uri(RDFS + "range"), ex("B")), t(ex("q"), uri(RDFS + "subPropertyOf"), ex("p"))));
		List<Graph> worlds = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			Set<Triple> own = new HashSet<>(common);
			own.add(t(ex("x" + i), ex("q"), ex("y" + i)));
			worlds.add(graphOf(own));
		}
		// no overlap with the common part: neither seeded nor changed
		Set<Triple> unrelated = new HashSet<>(List.of(t(ex("u1"), ex("r"), ex("u2")), t(ex("u2"), ex("r"), ex("u3")), t(ex("u3"), ex("r"), ex("u4")), t(ex("u4"), uri(RDF + "type"), ex("U"))));
		worlds.add(graphOf(unrelated));
		// all of the common part but one statement, plus one of its own
		Set<Triple> almost = new HashSet<>(common);
		almost.remove(t(ex("q"), uri(RDFS + "subPropertyOf"), ex("p")));
		almost.add(t(ex("z"), ex("p"), ex("w")));
		worlds.add(graphOf(almost));
		// the common part is back
		Set<Triple> again = new HashSet<>(common);
		again.add(t(ex("v"), ex("q"), ex("k")));
		worlds.add(graphOf(again));

		Outcome with = close(backend, worlds, true);
		Outcome without = close(backend, worlds, false);
		for (int i = 0; i < worlds.size(); i++) {
			assertNotNull(with.closures().get(i), "world " + i + " settles");
			assertEquals(without.closures().get(i), with.closures().get(i), "world " + i);
		}
		assertTrue(with.seededAfter().get(2) > 0, "the third world is given the closure of the common part of the first two");
		assertEquals(with.seededAfter().get(2), with.seededAfter().get(3), "the world with nothing in common is not seeded");
		// the statements of the closure of the missing statement must not be in the almost world
		Set<Triple> closedAlmost = with.closures().get(4);
		assertTrue(!closedAlmost.contains(t(ex("q"), uri(RDFS + "subPropertyOf"), ex("p"))), "a statement that the world does not have is not given by the seed");
		assertTrue(!closedAlmost.contains(t(ex("x0"), ex("p"), ex("y0"))), "what follows from the statement of another world is not given by the seed");
	}

	/** The seed enters the input of the world before the cut in slices ({@link Slicing}): with the slicing on (the least data lowered so that small worlds are cut) the closures are the same too. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theSeedWithTheSlicingOnGivesTheSameClosures(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(Slicing.MIN_PROPERTY, "3");
		try {
			int compared = 0;
			int seeded = 0;
			for (long seed = 0; seed < 6; seed++) {
				int[] result = compareSequence(profile + " sliced family " + seed, backend, family(seed, true));
				compared += result[0];
				seeded += result[1];
			}
			assertTrue(compared > 0 && seeded > 0, "compared " + compared + ", seeded " + seeded);
		} finally {
			System.clearProperty(Slicing.PROPERTY);
			System.clearProperty(Slicing.MIN_PROPERTY);
		}
	}

	/** The switch is off by default and nothing is seeded then. */
	@Test
	void theSeedIsOffByDefault() {
		System.clearProperty(CommonSeed.PROPERTY);
		assertTrue(!CommonSeed.enabled());
	}

	/** A dataset with a shared world and many worlds, with the switch off and on: the graphs and the default graph are the same, and the seed is used. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aDatasetWithManyWorldsGivesTheSameAnswers(String profile) {
		StringBuilder data = new StringBuilder("PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n"
			+ "PREFIX owl: <http://www.w3.org/2002/07/owl#>\nINSERT DATA {\n:believes a dec:doxasticPredicate . :sh a dec:sharedWorld .\n"
			+ "GRAPH :sh { :Dog rdfs:subClassOf :Animal . :Cat rdfs:subClassOf :Animal . :owns rdfs:domain :Person ; rdfs:range :Animal . :owns owl:inverseOf :ownedBy . :near a owl:SymmetricProperty . }\n");
		for (int i = 0; i < 8; i++) {
			data.append(":P").append(i).append(" :believes :W").append(i).append(" .\nGRAPH :W").append(i).append(" { :x").append(i).append(" a :Dog . :x").append(i).append(" :owns :y")
				.append(i).append(" . :y").append(i).append(" :near :z").append(i).append(" . }\n");
		}
		data.append("}");
		Object[] off = answers(profile, data.toString(), false);
		Object[] on = answers(profile, data.toString(), true);
		assertEquals(off[0], on[0], "the answers are the same");
		assertEquals(0, off[1], "nothing is seeded with the switch off");
		assertTrue(((Integer) on[1]) > 0, "the worlds of the dataset were seeded");
		assertTrue(((Set<?>) off[0]).size() > 20, "the graphs have statements: " + ((Set<?>) off[0]).size());
	}

	@SuppressWarnings("unchecked")
	private static Object[] answers(String profile, String data, boolean seed) {
		System.setProperty(CommonSeed.PROPERTY, String.valueOf(seed));
		DecDataset dataset = new DecDataset(null, false, false, 60000, BaseReasoners.create(profile, null, false), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create(data)).execute();
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				Set<String> rows = new HashSet<>();
				for (String query : List.of("SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }", "SELECT ?s ?p ?o WHERE { ?s ?p ?o }")) {
					try (QueryExecution select = QueryExecutionFactory.create(QueryFactory.create(query), DatasetFactory.wrap(dataset))) {
						ResultSet results = select.execSelect();
						while (results.hasNext()) {
							var row = results.next();
							StringBuilder line = new StringBuilder(query.length() > 60 ? "g " : "d ");
							boolean blank = false;
							for (String variable : results.getResultVars()) {
								var node = row.get(variable);
								blank |= node != null && node.isAnon();
								line.append(node).append(' ');
							}
							if (!blank) {
								rows.add(line.toString());
							}
						}
					}
				}
				return new Object[] { rows, dataset.evaluation().stats().seeded() };
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
			System.clearProperty(CommonSeed.PROPERTY);
		}
	}
}
