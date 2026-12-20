/*
 * SPDX-License-Identifier: MIT
 * AtomicUpdatesTest.java - an update that fails leaves nothing behind, in memory as on TDB2.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.apache.jena.query.ReadWrite;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3id.conjectures.DecDataset;

/**
 * Decision of the PM: an update of several operations of which one is refused (a write to
 * {@code dec:validationReport}, an option that is not admitted, two options that conflict) stores nothing, whatever the
 * storage: the in-memory dataset is transactional like TDB2, so Fuseki's abort undoes the operations that came first.
 * Plain tests through SPARQL Update on the public interface of {@link DecDataset}; the storage is read directly, since
 * what is asked is what is stored.
 */
class AtomicUpdatesTest {
	static {
		// Jena's own initialisation must run before a reasoner is created (as in Harness)
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = Harness.PREFIXES;
	private static final String GOOD = "INSERT DATA { :a :p :b . GRAPH :g { :c :p :d } }";
	private static final String REFUSED_REPORT = "INSERT DATA { GRAPH dec:validationReport { :x :y :z } }";
	private static final String REFUSED_OPTION = "INSERT DATA { [] dec:baseReasoner <urn:example:NotAReasoner> }";
	private static final String REFUSED_USE_COUNTERPARTS = "INSERT DATA { [] dec:useCounterparts \"true\"^^<http://www.w3.org/2001/XMLSchema#integer> }";

	private static DecDataset dataset(boolean tdb2) {
		return new DecDataset(tdb2 ? Harness.tempDirectory("atomic", "tdb2-").toString() : null, tdb2, false, 60000,
			Profile.I0.newReasoner(), "0");
	}

	/** The quads of the storage, as sorted text. */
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

	/** Runs an update the way Fuseki does: in a write transaction of its own, aborted if the update fails. */
	private static void fuseki(DecDataset d, String update) {
		d.begin(ReadWrite.WRITE);
		try {
			UpdateExec.dataset(d).update(UpdateFactory.create(PREFIXES + update)).execute();
			d.commit();
		} catch (RuntimeException e) {
			d.abort();
			throw e;
		} finally {
			d.end();
		}
	}

	/** A refused operation after good ones, in one request of several operations, as Fuseki runs it. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aRefusedOperationLeavesNothingOfTheEarlierOnes(boolean tdb2) {
		for (String refused : new String[] { REFUSED_REPORT, REFUSED_OPTION, REFUSED_USE_COUNTERPARTS }) {
			DecDataset d = dataset(tdb2);
			assertThrows(RuntimeException.class, () -> fuseki(d, GOOD + " ;\n" + refused), refused);
			assertEquals(List.of(), stored(d), "nothing is stored: " + refused);
			fuseki(d, GOOD);
			assertEquals(2, stored(d).size(), "the dataset works after the failure");
		}
	}

	/** The refused operation comes in the middle: those before and those after it are not stored either. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aRefusedOperationInTheMiddle(boolean tdb2) {
		DecDataset d = dataset(tdb2);
		assertThrows(RuntimeException.class, () -> fuseki(d, GOOD + " ;\n" + REFUSED_REPORT + " ;\nINSERT DATA { :e :p :f }"));
		assertEquals(List.of(), stored(d));
	}

	/** What was stored before the failed request stays, deletions of the request included: the failed update does not delete. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aFailedUpdateDoesNotDeleteEither(boolean tdb2) {
		DecDataset d = dataset(tdb2);
		fuseki(d, GOOD);
		List<String> before = stored(d);
		assertThrows(RuntimeException.class, () -> fuseki(d, "DELETE DATA { :a :p :b } ;\nCLEAR GRAPH :g ;\n" + REFUSED_REPORT));
		assertEquals(before, stored(d), "the earlier data are all still there");
	}

	/** Two options that conflict inside one request: the first of them is not stored, nor the data before it. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void conflictingOptionsStoreNothing(boolean tdb2) {
		DecDataset d = dataset(tdb2);
		String conflict = "INSERT DATA { :a :p :b . [] dec:validate true } ;\nINSERT DATA { [] dec:validate false }";
		assertThrows(RuntimeException.class, () -> fuseki(d, conflict));
		assertEquals(List.of(), stored(d));
		String conflictUseCounterparts = "INSERT DATA { :a :p :b . [] dec:useCounterparts true } ;\nINSERT DATA { [] dec:useCounterparts false }";
		DecDataset again = dataset(tdb2);
		assertThrows(RuntimeException.class, () -> fuseki(again, conflictUseCounterparts));
		assertEquals(List.of(), stored(again));
	}

	/** An update that works is stored whole, in a request of several operations. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void anUpdateThatWorksIsStoredWhole(boolean tdb2) {
		DecDataset d = dataset(tdb2);
		fuseki(d, GOOD + " ;\nINSERT DATA { :e :p :f }");
		assertEquals(3, stored(d).size());
	}

	/** An abort, however it comes, leaves the storage as it was, in memory as on TDB2 (the storage supports it). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void anAbortUndoesTheWrites(boolean tdb2) {
		DecDataset d = dataset(tdb2);
		assertTrue(d.supportsTransactionAbort());
		fuseki(d, GOOD);
		d.begin(ReadWrite.WRITE);
		try {
			UpdateExec.dataset(d).update(UpdateFactory.create(PREFIXES + "INSERT DATA { :e :p :f } ; DELETE DATA { :a :p :b }")).execute();
			d.abort();
		} finally {
			d.end();
		}
		assertEquals(2, stored(d).size());
		assertTrue(stored(d).stream().anyMatch(q -> q.contains("urn:example:a")));
	}

	/** The reads that follow a failed update answer as before it: the evaluation cache does not keep what was undone. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void theAnswersAfterAFailedUpdateAreThoseOfBefore(boolean tdb2) {
		DecDataset d = dataset(tdb2);
		Harness h = tdb2 ? HarnessFactories.wrapTdb2(d) : HarnessFactories.wrap(d);
		h.load(":a :p :b .");
		assertTrue(h.ask("ASK { :a :p :b }"));
		assertThrows(RuntimeException.class, () -> fuseki(d, "INSERT DATA { :n :p :m } ;\n" + REFUSED_REPORT));
		assertTrue(h.ask("ASK { :a :p :b }"));
		assertEquals(false, h.ask("ASK { :n :p :m }"), "what the failed update inserted is not seen");
	}

	/**
	 * A reader that began before a failed update never sees what the update wrote before it failed, and the one that begins
	 * after sees the old state: the writes of a transaction that is aborted are never visible to anyone, in memory as on TDB2.
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aReaderNeverSeesWhatAFailedUpdateWrote(boolean tdb2) {
		DecDataset d = dataset(tdb2);
		fuseki(d, GOOD);
		d.begin(ReadWrite.READ);
		try {
			assertEquals(2, count(d));
			assertThrows(RuntimeException.class, () -> fuseki(d, "INSERT DATA { :n :p :m } ;\n" + REFUSED_REPORT));
			assertEquals(2, count(d), "the reader that was open sees the state it began with");
		} finally {
			d.end();
		}
		assertEquals(2, stored(d).size());
		assertEquals(false, HarnessFactories.wrap(d).ask("ASK { :n :p :m }"));
	}

	/** The quads of the dataset seen by the transaction the thread is in. */
	private static int count(DecDataset d) {
		int quads = 0;
		var all = d.getDatasetGraph().find();
		while (all.hasNext()) {
			all.next();
			quads++;
		}
		return quads;
	}

	/** A failure in the middle of a request that works on a world without a name: the data of the earlier operations, with their counterparts, are not stored. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aFailedUpdateOfWorldsLeavesNoWorldBehind(boolean tdb2) {
		DecDataset d = dataset(tdb2);
		Harness h = tdb2 ? HarnessFactories.wrapTdb2(d) : HarnessFactories.wrap(d);
		assertThrows(RuntimeException.class, () -> fuseki(d, "INSERT DATA { :isBelievedBy a dec:doxasticReversePredicate . :Alice :believes :W . "
			+ ":Alice :believes << :x a :Cane >> . GRAPH :W { :Carla :believes << :y a :Cane >> } } ;\n" + REFUSED_REPORT));
		assertEquals(List.of(), stored(d));
		assertEquals(false, h.ask("ASK { ?s ?p ?o }"));
		assertEquals(java.util.Set.of(), h.rows("SELECT ?g WHERE { GRAPH ?g { ?s ?p ?o } }"));
	}
}
