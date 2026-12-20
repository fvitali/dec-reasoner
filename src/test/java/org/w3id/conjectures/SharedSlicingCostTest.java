/*
 * SPDX-License-Identifier: MIT
 * SharedSlicingCostTest.java - a chain of diamonds of citations with a shared world in every world costs the worlds and not the paths.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.function.Supplier;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;

/**
 * The cost of a chain of diamonds of citations where every desk and every account declares the same shared world, so that every citation receives something and the
 * counterparts exist (the second measure of {@code docs/paper/controparti-rombi.md}). The paths that lead to the last desk are {@code width^depth}. With an occurrence for every
 * path the evaluation did not end within the cap of a request (60 s) from depth 11 with width 3 (177.147 paths) and from depth 9 with width 4 (262.144 paths), with either
 * reasoner, and used 4 GB of heap before it was cancelled. The occurrences that give a world the same shared worlds are one ({@link SharedOccurrences}), so what the evaluation
 * builds depends on the worlds, not on the paths: the counts below are exact, a polynomial of degree two in the depth (the counterparts: a world is told apart by how many shared
 * worlds reach it, which depends on how far down the chain the first context that cites it is, and the first contexts are the worlds that the reality cites), and the time is
 * the one of the closures of the backend, made once for each different input. The counterparts are the same, with the same names and labels, as those of the evaluation with an
 * occurrence for every path ({@code SharedSlicingDifferentialTest}).
 *
 */
class SharedSlicingCostTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n"
		+ "PREFIX owl: <http://www.w3.org/2002/07/owl#>\n";
	private static final String COUNT = PREFIXES + "SELECT (COUNT(DISTINCT ?c) AS ?n) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?w } }";

	/** What every world holds for the backend to work on: a class, an axiom and an individual. */
	private static String content(String name) {
		return ":Reporter rdfs:subClassOf :Person . :Person owl:disjointWith :Machine . :Author" + name + " a :Reporter .";
	}

	/** The update that loads the chain: the publisher believes the first desk, every desk and every account declares {@code :sh}, and the editors of the accounts believe the next desk. */
	static String chain(int depth, int width) {
		StringBuilder data = new StringBuilder(PREFIXES).append("INSERT DATA {\n:believes a dec:doxasticPredicate . :Publisher :believes :Desk0 .\nGRAPH :sh { :rule :v :shared }\n");
		for (int level = 0; level < depth; level++) {
			data.append("GRAPH :Desk").append(level).append(" { ").append(content("Desk" + level)).append(" :sh a dec:sharedWorld .");
			for (int r = 1; r <= width; r++) {
				data.append(" :Reporter").append(r).append("OfDesk").append(level).append(" :believes :Account").append(r).append("OfDesk").append(level).append(" .");
			}
			data.append(" }\n");
			for (int r = 1; r <= width; r++) {
				String account = "Account" + r + "OfDesk" + level;
				data.append("GRAPH :").append(account).append(" { ").append(content(account)).append(" :sh a dec:sharedWorld . :Editor").append(r).append("OfDesk").append(level)
					.append(" :believes :Desk").append(level + 1).append(" . }\n");
			}
		}
		return data.append("GRAPH :Desk").append(depth).append(" { ").append(content("Desk" + depth)).append(" :Desk").append(depth).append(" a :Newspaper }\n}").toString();
	}

	private record Outcome(int born, EvaluationStats stats, Duration elapsed) {
	}

	private static Outcome evaluate(Supplier<Reasoner> backend, int depth, int width) {
		DecDataset dataset = new DecDataset(null, false, false, 60000, backend.get(), "0");
		dataset.begin(ReadWrite.WRITE);
		UpdateExec.dataset(dataset).update(UpdateFactory.create(chain(depth, width))).execute();
		dataset.commit();
		dataset.end();
		long start = System.nanoTime();
		dataset.begin(ReadWrite.READ);
		try (QueryExecution execution = QueryExecutionFactory.create(QueryFactory.create(COUNT), DatasetFactory.wrap(dataset))) {
			int born = Integer.parseInt(execution.execSelect().next().getLiteral("n").getLexicalForm());
			return new Outcome(born, dataset.evaluation().stats(), Duration.ofNanos(System.nanoTime() - start));
		} finally {
			dataset.end();
		}
	}

	private static void check(Supplier<Reasoner> backend, int depth, int width, Duration cap) {
		Outcome outcome = evaluate(backend, depth, width);
		String what = "depth " + depth + " width " + width + ": " + outcome.stats() + ", " + outcome.elapsed().toMillis() + " ms";
		assertEquals((width + 1) * depth * depth + depth, outcome.born(), "the counterparts are the ones of an occurrence for every path (" + what + ")");
		assertTrue(outcome.stats().occurrences() <= 4 * width * depth * depth, "the occurrences depend on the worlds, not on the paths (" + what + ")");
		assertTrue(outcome.stats().closures() <= 8 * depth, "the backend closes each different input once (" + what + ")");
		assertTrue(outcome.elapsed().compareTo(cap) < 0, "took too long (" + what + ")");
	}

	/** Depth 12 and width 3 with OWL: more than 500.000 paths, one level more than the first cell that did not end in a minute with an occurrence for every path. */
	@Test
	void twelveDiamondsOfWidthThreeWithOwl() {
		check(ReasonerRegistry::getOWLReasoner, 12, 3, Duration.ofSeconds(15));
	}

	/** Depth 10 and width 4 with RDFS: more than a million paths, one level more than the first cell that did not end in a minute. */
	@Test
	void tenDiamondsOfWidthFourWithRdfs() {
		check(ReasonerRegistry::getRDFSReasoner, 10, 4, Duration.ofSeconds(15));
	}

	/** Depth 10 and width 8 with RDFS: the widest of the measure. */
	@Test
	void tenDiamondsOfWidthEightWithRdfs() {
		// the bound on the closures is the one of the closure by statement of RDFS ({@link RdfsClosure}), which gives the fixed point and is used only with the option: with the default,
		// one run of the backend for every world, each different input is closed once too, and there are more of them than that bound allows
		System.setProperty(BackendClosure.FIXED_POINT_PROPERTY, "true");
		try {
			check(ReasonerRegistry::getRDFSReasoner, 10, 8, Duration.ofSeconds(15));
		} finally {
			System.clearProperty(BackendClosure.FIXED_POINT_PROPERTY);
		}
	}
}
