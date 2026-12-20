/*
 * SPDX-License-Identifier: MIT
 * CounterpartsGraphTest.java - the reserved graph dec:counterparts says whose counterpart each name is, and nothing else does.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The triples {@code <counterpart> dec:counterpartOf <world>} are in the graph {@code dec:counterparts}: not in the default graph, not in the lists of
 * the graphs, never written by a client, read only by its name, and always those of the worlds that exist.
 */
class CounterpartsGraphTest {
	/** Alice believes g1, in which Bruno believes g2 and a shared world is cited: g2 receives it there, so g2 as g1 cites it is not g2 by itself, and it has a counterpart. */
	private static final String ALICE = GOV + t(":Alice :believes :g1") + world(":g1", t(":Bruno :believes :g2"), t(":sh a dec:sharedWorld")) + world(":g2", t(":a :p :b")) + world(":sh", t(":r :p :q"));
	private static final String OF_THE_WORLDS = "SELECT ?c ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }";

	private static Harness alice() {
		return Harness.fresh(Profile.IR).load(ALICE);
	}

	@Test
	void theDefaultGraphAndTheListsOfTheGraphsDoNotHaveIt() {
		Harness h = alice();
		assertFalse(h.ask("ASK { ?c dec:counterpartOf ?g }"), "not in the default graph");
		assertFalse(h.ask("ASK { GRAPH ?n { ?c dec:counterpartOf ?g } }"), "not in a graph that the lists show");
		assertFalse(h.rows("SELECT DISTINCT ?n WHERE { GRAPH ?n { ?s ?p ?o } }").contains("?n=http://w3id.org/conjectures/counterparts"), "not in the list of the graphs");
		assertTrue(h.ask("ASK { GRAPH dec:counterparts { ?c dec:counterpartOf :g2 } }"), "it is read by its name");
	}

	@Test
	void theGraphSaysWhichWorldEachNameStandsForAndTheNamesReachTheWorld() {
		Harness h = alice();
		assertEquals(1, h.rows(OF_THE_WORLDS).size(), h.rows(OF_THE_WORLDS).toString());
		assertTrue(h.ask("ASK { GRAPH :g1 { :Bruno :believes ?c } GRAPH dec:counterparts { ?c dec:counterpartOf :g2 } GRAPH ?c { :a :p :b } }"),
			"the name Bruno's attribution points to is the counterpart of :g2, and has its content");
	}

	@Test
	void aClientCannotWriteIt() {
		Harness h = alice();
		RuntimeException error = assertThrows(RuntimeException.class, () -> h.update("INSERT DATA { GRAPH dec:counterparts { :a dec:counterpartOf :b } }"));
		assertTrue(error.toString().contains("reserved"), "the error says why: " + error);
		assertEquals(1, h.rows(OF_THE_WORLDS).size());
	}

	/** Creating and removing worlds that are cited in other worlds keeps the graph equal to the one of the data that is left, loaded from nothing. */
	@Test
	void creatingAndRemovingWorldsKeepsItAsIfLoadedFromNothing() {
		String base = ALICE;
		String more = t(":Carla :believes :g3") + world(":g3", t(":Dora :believes :g2"), t(":Dora :believes :g4"), t(":sh a dec:sharedWorld")) + world(":g4", t(":d :p :e"));
		Harness h = Harness.fresh(Profile.IR).load(base);
		Set<String> before = h.rows(OF_THE_WORLDS);
		h.load(more);
		Set<String> grown = h.rows(OF_THE_WORLDS);
		assertEquals(Harness.fresh(Profile.IR).load(base + more).rows(OF_THE_WORLDS), grown, "after the creation");
		assertTrue(grown.size() > before.size());
		h.remove(more);
		assertEquals(before, h.rows(OF_THE_WORLDS), "after the removal of what was created");
		assertEquals(Harness.fresh(Profile.IR).load(base).rows(OF_THE_WORLDS), h.rows(OF_THE_WORLDS));
		h.remove(t(":Alice :believes :g1"));
		// :g1 is no longer cited by the reality, but it still cites :g2: the counterpart stays, as in the data loaded without the citation
		assertEquals(Harness.fresh(Profile.IR).load(GOV + world(":g1", t(":Bruno :believes :g2"), t(":sh a dec:sharedWorld")) + world(":g2", t(":a :p :b")) + world(":sh", t(":r :p :q"))).rows(OF_THE_WORLDS), h.rows(OF_THE_WORLDS));
	}
}
