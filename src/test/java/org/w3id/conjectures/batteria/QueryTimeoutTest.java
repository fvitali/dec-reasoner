/*
 * SPDX-License-Identifier: MIT
 * QueryTimeoutTest.java - dec:queryTimeout caps the evaluation too, and a request that runs out of time leaves nothing behind.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.ArrayList;
import java.util.List;

import org.apache.jena.query.QueryCancelledException;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.core.DatasetGraph;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.DecDataset;

/**
 * Decision of the user of 2026-11-26 (realised on 2026-11-27): {@code dec:queryTimeout} is the time cap of a
 * request, the evaluation included. On expiry the request ends with an error ({@link QueryCancelledException}, which
 * Fuseki answers with 503), nothing is stored by it and nothing is kept in the cache: the next request starts again.
 * Plain tests through SPARQL on the public interface of {@link DecDataset}.
 */
class QueryTimeoutTest {
	static {
		// Jena's own initialisation must run before the reasoner is created (as in Harness)
		org.apache.jena.sys.JenaSystem.init();
	}

	/** A cap that no evaluation of the heavy data can meet, and that a trivial one does not need. */
	private static final int TINY_CAP = 3;
	/** A cap of a minute: the same data are answered. */
	private static final int GENEROUS_CAP = 60000;
	/** The distinct counterparts the heavy data produce when they are evaluated (see {@link #heavy}). */
	private static final int CONJECTURES = 12;

	/**
	 * Data that take far more than {@link #TINY_CAP} milliseconds to evaluate: {@code CONJECTURES} conjectures of Alice that
	 * all cite each other, each with a few triples, so that the evaluation builds a thousand counterparts and closes each
	 * of them with the RDFS reasoner. The declared data are a couple of hundred triples.
	 *
	 * @return the TriG text
	 */
	private static String heavy() {
		StringBuilder data = new StringBuilder(GOV);
		for (int i = 1; i <= CONJECTURES; i++) {
			data.append(t(":Alice :supposes :c" + i));
		}
		for (int i = 1; i <= CONJECTURES; i++) {
			List<String> lines = new ArrayList<>();
			lines.add(t(":s" + i + " a :Thing"));
			lines.add(t(":Thing rdfs:subClassOf :Being"));
			for (int j = 1; j <= CONJECTURES; j++) {
				if (j != i) {
					lines.add(t(":B" + i + "x" + j + " :supposes :c" + j));
				}
			}
			data.append(world(":c" + i, lines.toArray(new String[0])));
		}
		return data.toString();
	}

	private static DecDataset dataset(int cap) {
		return new DecDataset(null, false, false, cap, ReasonerRegistry.getRDFSReasoner(), "0");
	}

	/** The quads of the storage, the declared data and nothing else, as sorted text. */
	private static List<String> stored(DecDataset d) {
		List<String> quads = new ArrayList<>();
		DatasetGraph storage = d.getDatasetGraph();
		storage.begin(ReadWrite.READ);
		try {
			storage.find().forEachRemaining(q -> quads.add(q.toString()));
		} finally {
			storage.end();
		}
		quads.sort(null);
		return quads;
	}

	/** The cap reaches the evaluation: a read of heavy data ends with the error of the cap, and the data are what was inserted. */
	@Test
	void aReadOfHeavyDataRunsOutOfTime() {
		DecDataset d = dataset(TINY_CAP);
		Harness h = HarnessFactories.wrap(d).load(heavy());
		List<String> before = stored(d);
		assertTrue(before.size() > 150, "heavy data are declared: " + before.size());
		QueryCancelledException e = assertThrows(QueryCancelledException.class, () -> h.ask("ASK { ?s ?p ?o }"));
		assertTrue(e.getMessage().contains("dec:queryTimeout (" + TINY_CAP + " ms)"), "the message names the cap: " + e.getMessage());
		assertEquals(before, stored(d), "the storage is as it was");
	}

	/** The same data under a generous cap are answered, so the error above is the cap and not the data. */
	@Test
	void theSameDataUnderAGenerousCapAreAnswered() {
		Harness h = HarnessFactories.wrap(dataset(GENEROUS_CAP)).load(heavy());
		assertTrue(h.ask("ASK { :Alice :supposes :c1 }"));
		assertTrue(h.ask("ASK { " + Circles.CIRCULAR + " }"));
	}

	/**
	 * A request that ran out of time published nothing: the next one, with the same data, runs out of time again (had the
	 * evaluation been cached, it would have been answered at once), also after the abandoned evaluation had time to end.
	 */
	@Test
	void anExpiredEvaluationIsNotCached() throws InterruptedException {
		DecDataset d = dataset(TINY_CAP);
		Harness h = HarnessFactories.wrap(d).load(heavy());
		assertThrows(QueryCancelledException.class, () -> h.ask("ASK { ?s ?p ?o }"));
		Thread.sleep(1500);
		assertThrows(QueryCancelledException.class, () -> h.ask("ASK { ?s ?p ?o }"), "after the abandoned evaluation had time to end");
		assertThrows(QueryCancelledException.class, () -> h.rows("SELECT * WHERE { :Alice :supposes ?w }"), "any other query too");
	}

	/** A deletion that needs the evaluation and runs out of time fails whole: nothing is deleted. */
	@Test
	void anUpdateThatRunsOutOfTimeDeletesNothing() {
		DecDataset d = dataset(TINY_CAP);
		Harness h = HarnessFactories.wrap(d).load(heavy());
		List<String> before = stored(d);
		assertThrows(QueryCancelledException.class, () -> h.update("DELETE WHERE { ?s :supposes ?o }"));
		assertEquals(before, stored(d), "the storage is as it was after the failed update");
		assertThrows(QueryCancelledException.class, () -> h.update("DELETE WHERE { GRAPH :c1 { ?s ?p ?o } }"));
		assertEquals(before, stored(d), "and after a second one");
	}

	/** On TDB2 the transaction of the failed deletion is aborted: the committed data are intact, and the next read is not left in a transaction. */
	@Test
	void onTdb2AnUpdateThatRunsOutOfTimeDeletesNothing() {
		DecDataset d = new DecDataset(Harness.tempDirectory("timeout", "cap-").toString(), true, false, TINY_CAP, ReasonerRegistry.getRDFSReasoner(), "0");
		Harness h = HarnessFactories.wrapTdb2(d).load(heavy());
		List<String> before = stored(d);
		assertTrue(before.size() > 150, "heavy data are declared: " + before.size());
		assertThrows(QueryCancelledException.class, () -> h.update("DELETE WHERE { ?s :supposes ?o }"));
		assertEquals(before, stored(d), "the storage is as it was after the failed update");
		assertFalse(d.isInTransaction(), "no transaction is left open");
		assertThrows(QueryCancelledException.class, () -> h.ask("ASK { ?s ?p ?o }"));
	}

	/** Loading data does not need the evaluation: it is not stopped by the cap, and everything inserted is stored. */
	@Test
	void insertingDoesNotNeedTheEvaluation() {
		DecDataset d = dataset(TINY_CAP);
		Harness h = HarnessFactories.wrap(d).load(heavy());
		int count = stored(d).size();
		h.update("INSERT DATA { :more :p :v }");
		assertEquals(count + 1, stored(d).size());
		assertFalse(stored(d).stream().anyMatch(q -> q.contains("counterpart")), "no counterpart is ever stored");
	}

	/** Without a cap (zero) there is no limit: the same data are answered. */
	@Test
	void withoutACapThereIsNoLimit() {
		DecDataset d = dataset(0);
		Harness h = HarnessFactories.wrap(d).load(heavy());
		assertTrue(h.ask("ASK { " + Circles.CIRCULAR + " }"));
		assertEquals(0, d.getQueryTimeout());
	}

	/** Trivial data, the evaluation of which is a few microseconds, meet even a tiny cap. */
	@Test
	void trivialDataMeetATinyCap() {
		Harness h = HarnessFactories.wrap(dataset(1000)).load(":a :p :b .");
		assertTrue(h.ask("ASK { :a :p :b }"));
	}
}
