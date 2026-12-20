/*
 * SPDX-License-Identifier: MIT
 * SharedRealityDifferentialTest.java - the worlds as layers over the closed reality give the answers of the worlds closed whole.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.SortedSet;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@code -Ddec.opt.sharedReality} ({@link SharedReality}) against {@code false}: the same data, written and rewritten in the same order into two datasets, give the same answers, graph by graph
 * (the default graph and every named graph, blank nodes masked), after every write. The data are random: a schema in the reality (sub-classes, sub-properties, domains and ranges), individuals, worlds that
 * the reality cites with a doxastic, a conjectural and an epistemic predicate, worlds with one statement, worlds that write schema (which take the way of before), worlds nested in worlds, and
 * sequences of insertions and deletions. A third dataset runs in the mode {@code verify}, which compares the closure of every world with the backend's and fails on a difference.
 * Not a test of speed: the cost is {@code reasoner/bench/catalogo}.
 */
class SharedRealityDifferentialTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n"
		+ "PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\n";

	@AfterEach
	void restore() {
		System.clearProperty(SharedReality.PROPERTY);
		System.clearProperty("dec.opt.fixedPoint");
	}

	/** The data of a seed as the statements of an INSERT DATA, in the order they are written. */
	static List<String> statements(long seed, boolean withSchemaInWorlds, int bulk) {
		Random random = new Random(seed);
		List<String> out = new ArrayList<>();
		out.add(":believes a dec:doxasticPredicate . :supposes a dec:conjecturalPredicate . :knows a dec:epistemicPredicate .");
		int classes = 3 + random.nextInt(4);
		int props = 3 + random.nextInt(4);
		for (int i = 1; i < classes; i++) {
			if (random.nextInt(3) > 0) {
				out.add(":C" + i + " rdfs:subClassOf :C" + random.nextInt(i) + " .");
			}
		}
		for (int i = 0; i < props; i++) {
			if (random.nextBoolean()) {
				out.add(":p" + i + " rdfs:domain :C" + random.nextInt(classes) + " .");
			}
			if (random.nextBoolean()) {
				out.add(":p" + i + " rdfs:range :C" + random.nextInt(classes) + " .");
			}
			if (i > 0 && random.nextInt(3) == 0) {
				out.add(":p" + i + " rdfs:subPropertyOf :p" + random.nextInt(i) + " .");
			}
		}
		int individuals = 6 + random.nextInt(10);
		for (int i = 0; i < individuals; i++) {
			if (random.nextInt(3) > 0) {
				out.add(":i" + i + " a :C" + random.nextInt(classes) + " .");
			}
			out.add(":i" + i + " :p" + random.nextInt(props) + " " + (random.nextInt(5) == 0 ? "\"v" + random.nextInt(4) + "\"" : ":i" + random.nextInt(individuals)) + " .");
		}
		for (int i = 0; i < bulk; i++) {
			// a reality of thousands of statements, so that an insertion is read as the same graph with a few statements more
			out.add(":b" + i + " :p" + random.nextInt(props) + " :b" + random.nextInt(bulk) + " .");
			if (i % 3 == 0) {
				out.add(":b" + i + " a :C" + random.nextInt(classes) + " .");
			}
		}
		int worlds = 2 + random.nextInt(6);
		String[] predicates = { ":believes", ":supposes", ":knows" };
		for (int w = 0; w < worlds; w++) {
			StringBuilder world = new StringBuilder("GRAPH :W" + w + " { ");
			world.append(":i").append(random.nextInt(individuals)).append(" :p").append(random.nextInt(props)).append(' ').append(":i").append(random.nextInt(individuals)).append(" . ");
			if (random.nextInt(3) == 0) {
				world.append(":i").append(random.nextInt(individuals)).append(" a :C").append(random.nextInt(classes)).append(" . ");
			}
			if (withSchemaInWorlds && random.nextInt(4) == 0) {
				world.append(":p").append(random.nextInt(props)).append(" rdfs:range :C").append(random.nextInt(classes)).append(" . ");
			}
			if (w > 1 && random.nextInt(4) == 0) {
				world.append(":i0 ").append(predicates[random.nextInt(2)]).append(" :W").append(random.nextInt(w)).append(" . ");
			}
			world.append('}');
			out.add(world.toString());
			out.add(":s" + random.nextInt(3) + " " + predicates[random.nextInt(predicates.length)] + " :W" + w + " .");
		}
		return out;
	}

	private static DecDataset dataset(Reasoner reasoner) {
		return new DecDataset(null, false, false, 60000, reasoner, "0");
	}

	private static void update(DecDataset dataset, String text) {
		dataset.begin(ReadWrite.WRITE);
		try {
			UpdateExec.dataset(dataset).update(UpdateFactory.create(PREFIXES + text)).execute();
			dataset.commit();
		} finally {
			dataset.end();
		}
	}

	/** The answers of a dataset: every graph as a sorted set of statements with the blank nodes masked, read with the mode {@code mode}. */
	private static SortedSet<String> answers(DecDataset dataset, String mode) {
		System.setProperty(SharedReality.PROPERTY, mode);
		SortedSet<String> all = new TreeSet<>();
		dataset.begin(ReadWrite.READ);
		try {
			Evaluation evaluation = dataset.evaluation();
			add(all, "<default>", evaluation.defaultView());
			List<Node> names = new ArrayList<>(evaluation.graphNames());
			names.sort((a, b) -> a.toString().compareTo(b.toString()));
			for (Node name : names) {
				add(all, name.toString(), evaluation.namedView(name));
			}
		} finally {
			dataset.end();
		}
		return all;
	}

	private static void add(SortedSet<String> all, String name, Graph graph) {
		graph.find().filterDrop(t -> t.getPredicate().getURI().equals(DecUtils.decPrefix + "buildTime")).forEachRemaining(
			t -> all.add(name + " " + t.toString().replaceAll("_:[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}|_:[0-9a-f]{32}|_:b[0-9]+", "_:b")));
	}

	private static void sameAnswers(DecDataset whole, DecDataset layered, DecDataset checked, String step) {
		SortedSet<String> expected = answers(whole, "false");
		SortedSet<String> got = answers(layered, "true");
		if (checked != null) {
			answers(checked, "verify");
		}
		SortedSet<String> missing = new TreeSet<>(expected);
		missing.removeAll(got);
		SortedSet<String> more = new TreeSet<>(got);
		more.removeAll(expected);
		assertTrue(missing.isEmpty() && more.isEmpty(), step + ": " + missing.size() + " statements missing (" + missing.stream().limit(4).toList() + "), " + more.size() + " more ("
			+ more.stream().limit(4).toList() + ")");
		assertEquals(expected.size(), got.size(), step);
		assertTrue(got.size() > 40, step + ": the answers are not trivial: " + got.size());
	}

	private static void run(long seed, Reasoner reasoner, boolean withSchemaInWorlds, boolean deletions, int bulk) {
		DecDataset whole = dataset(reasoner);
		DecDataset layered = dataset(reasoner);
		DecDataset checked = dataset(reasoner);
		List<String> data = statements(seed, withSchemaInWorlds, bulk);
		Random random = new Random(seed * 31 + 7);
		List<String> written = new ArrayList<>();
		// the first half at once, then one statement at a time, with an answer after each
		int first = bulk > 0 ? data.size() - 40 : data.size() / 2;
		StringBuilder block = new StringBuilder("INSERT DATA { ");
		for (int i = 0; i < first; i++) {
			block.append(data.get(i)).append('\n');
			written.add(data.get(i));
		}
		block.append('}');
		for (DecDataset d : List.of(whole, layered, checked)) {
			update(d, block.toString());
		}
		sameAnswers(whole, layered, checked, "seed " + seed + " first block");
		for (int i = first; i < data.size(); i++) {
			String text = "INSERT DATA { " + data.get(i) + " }";
			for (DecDataset d : List.of(whole, layered, checked)) {
				update(d, text);
			}
			written.add(data.get(i));
			sameAnswers(whole, layered, checked, "seed " + seed + " after the insertion of " + data.get(i));
			if (deletions && random.nextInt(3) == 0 && written.size() > 3) {
				String gone = written.remove(random.nextInt(written.size()));
				for (DecDataset d : List.of(whole, layered, checked)) {
					update(d, "DELETE DATA { " + gone + " }");
				}
				sameAnswers(whole, layered, checked, "seed " + seed + " after the deletion of " + gone);
			}
		}
	}

	@ParameterizedTest(name = "seed {0}")
	@ValueSource(longs = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20 })
	void randomWorldsWithInsertionsAndDeletionsAnswerAsBefore(long seed) {
		run(9_100_000L + seed, ReasonerRegistry.getRDFSReasoner(), false, true, 0);
	}

	@ParameterizedTest(name = "seed {0}")
	@ValueSource(longs = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10 })
	void worldsThatWriteSchemaTakeTheWayOfBefore(long seed) {
		run(9_200_000L + seed, ReasonerRegistry.getRDFSReasoner(), true, true, 0);
	}

	@Test
	void theFixedPointOptionStillAnswersTheSame() {
		System.setProperty("dec.opt.fixedPoint", "true");
		run(9_300_001L, ReasonerRegistry.getRDFSReasoner(), false, false, 0);
	}

	@ParameterizedTest(name = "seed {0}")
	@ValueSource(longs = { 1, 2, 3 })
	void aBigRealityThatGrowsAndShrinksAnswersAsBefore(long seed) {
		long before = RdfsClosure.INCREMENTS.get();
		long layered = SharedReality.LAYERED_WORLDS.get();
		run(9_400_000L + seed, ReasonerRegistry.getRDFSReasoner(), seed == 3, true, 4000);
		assertTrue(SharedReality.LAYERED_WORLDS.get() > layered, "the worlds that receive the reality read its core by reference");
		assertTrue(RdfsClosure.INCREMENTS.get() > before, "the facts of the graph that grew were taken from the graph it grew from");
	}
}
