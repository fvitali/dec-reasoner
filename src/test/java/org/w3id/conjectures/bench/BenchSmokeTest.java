/*
 * SPDX-License-Identifier: MIT
 * BenchSmokeTest.java - the two measurement datasets parse and the reasoner 2.0 loads them and answers.
 */
package org.w3id.conjectures.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;

import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.riot.RDFDataMgr;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.DecDataset;

/**
 * Quick check of the files in {@code src/test/resources/bench}: they parse with riot, they have the figures the README
 * declares, and the reasoner answers a query on the common file, loaded without domain inference (a few seconds). The full
 * file is not loaded here: the first answer takes about 25 s (see the README).
 */
class BenchSmokeTest {
	static {
		// Jena's own initialisation must run before a reasoner is created (as in Harness)
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final Path FOLDER = Path.of("src/test/resources/bench");
	private static final String PREFIXES = "PREFIX : <http://example.org/bench/>\nPREFIX dec: <http://w3id.org/conjectures/>\n";

	private static long triples(Dataset dataset) {
		long total = dataset.getDefaultModel().size();
		for (Iterator<String> names = dataset.listNames(); names.hasNext();) {
			total += dataset.getNamedModel(names.next()).size();
		}
		return total;
	}

	private static int namedGraphs(Dataset dataset) {
		int n = 0;
		for (Iterator<String> names = dataset.listNames(); names.hasNext(); names.next()) {
			n++;
		}
		return n;
	}

	@Test
	void bothFilesParseWithTheDeclaredFigures() {
		Dataset full = RDFDataMgr.loadDataset(FOLDER.resolve("dec-bench.trig").toString());
		Dataset common = RDFDataMgr.loadDataset(FOLDER.resolve("dec-bench-common.trig").toString());
		assertTrue(triples(full) >= 10000, "the full file has at least 10000 triples");
		assertEquals(50, namedGraphs(full));
		assertTrue(triples(common) >= 10000, "the common file has at least 10000 triples");
		assertEquals(27, namedGraphs(common));
	}

	@Test
	void theReasonerLoadsTheCommonFileAndAnswers() {
		DecDataset dataset = new DecDataset(null, false, false, 60000, new FBRuleReasoner(new ArrayList<>()), "0");
		dataset.begin(ReadWrite.WRITE);
		try {
			RDFDataMgr.read(dataset, FOLDER.resolve("dec-bench-common.trig").toString());
			dataset.commit();
		} finally {
			dataset.end();
		}
		long born = count(dataset, "SELECT (COUNT(DISTINCT ?x) AS ?n) WHERE { ?x :bornIn ?city }");
		assertTrue(born >= 140, "every person of the default graph is born somewhere");
		long worlds = count(dataset, "SELECT (COUNT(DISTINCT ?w) AS ?n) WHERE { ?w a dec:doxasticWorld }");
		assertTrue(worlds > 0, "the doxastic worlds are typed by their citations");
	}

	private static long count(DecDataset dataset, String query) {
		dataset.begin(ReadWrite.READ);
		try (QueryExecution execution = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + query), DatasetFactory.wrap(dataset))) {
			return execution.execSelect().next().getLiteral("n").getLong();
		} finally {
			dataset.end();
		}
	}
}
