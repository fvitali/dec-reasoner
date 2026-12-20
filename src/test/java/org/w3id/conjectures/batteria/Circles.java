/*
 * SPDX-License-Identifier: MIT
 * Circles.java - what the tests of the circles of citations observe, through SPARQL.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;

/**
 * The circular counterparts of a dataset, as the user's rule shows them: the qualification
 * {@code dec:circularWorld} is on the name of a counterpart, never on the name of an absolute world (a graph with a name
 * in the context of the reality), and {@code dec:counterpartOf} says which world the counterpart stands for. Static
 * helpers on a {@link Harness}, no state.
 */
final class Circles {
	/**
	 * The qualification of a circular counterpart: it is written in the graph of the world that cites it (the container), which is a named graph, a
	 * counterpart or, when the container is a world of the reality without a name, the default graph (decision of 2026-11-29, "circular in the graph of
	 * the container"; reasoner/ARCHITETTURA.md, "Circoli di citazione"). Binds {@code ?c}.
	 */
	static final String CIRCULAR = "{ ?c a dec:circularWorld } UNION { GRAPH ?cw { ?c a dec:circularWorld } } "
		+ "UNION { GRAPH dec:counterparts { ?ck dec:counterpartOf ?cx } GRAPH ?ck { ?c a dec:circularWorld } }";
	/** The circular counterparts, by name. */
	static final String CIRCULAR_NAMES = "SELECT DISTINCT ?c WHERE { " + CIRCULAR + " }";
	/** The worlds that the circular counterparts stand for. */
	static final String CIRCULAR_STAND_FOR = "SELECT DISTINCT ?g WHERE { " + CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }";
	/** Every counterpart with the world it stands for. */
	static final String COUNTERPARTS = "SELECT ?c ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }";
	/** Everything that every counterpart shows, by name of the counterpart. */
	static final String COUNTERPART_CONTENTS = "SELECT ?c ?s ?p ?o WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } . GRAPH ?c { ?s ?p ?o } }";
	/** The one-step chain from the reality to the content of a world cited inside the world cited by the reality, with Alice as the first actor. */
	static final String FROM_ALICE = "?p1 a dec:cognitivePredicate . :Alice ?p1 ?w1 .";

	/** Static holder, not instantiable. */
	private Circles() {
	}

	/**
	 * The worlds that the circular counterparts stand for, as rows {@code ?g=urn:example:name}.
	 *
	 * @param h the dataset
	 * @return the rows
	 */
	static Set<String> standFor(Harness h) {
		return h.rows(CIRCULAR_STAND_FOR);
	}

	/**
	 * How many circular counterparts there are.
	 *
	 * @param h the dataset
	 * @return the number of distinct names
	 */
	static int count(Harness h) {
		return h.rows(CIRCULAR_NAMES).size();
	}

	/**
	 * Whether a counterpart is qualified circular, wherever the qualification is written (see {@link #CIRCULAR}).
	 *
	 * @param h the dataset
	 * @param name the name of the counterpart, in angle brackets
	 * @return the answer
	 */
	static boolean isCircular(Harness h, String name) {
		return h.ask("ASK { BIND(" + name + " AS ?c) " + CIRCULAR + " }");
	}

	/**
	 * Asserts that no absolute world is qualified circular: the only names with the qualification are counterparts.
	 *
	 * @param h the dataset
	 */
	static void expectNoAbsoluteCircular(Harness h) {
		assertEquals(Set.of(), h.rows("SELECT ?c WHERE { " + CIRCULAR + " FILTER (!STRSTARTS(STR(?c), \"" + Harness.COUNTERPART_NAMESPACE + "\")) }"),
			"an absolute world is never circular");
	}

	/**
	 * Asserts that every name with the qualification is a counterpart of some world.
	 *
	 * @param h the dataset
	 */
	static void expectOnlyCounterparts(Harness h) {
		assertEquals(Set.of(), h.rows("SELECT ?c WHERE { " + CIRCULAR + " FILTER NOT EXISTS { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } } }"),
			"the qualification goes with dec:counterpartOf");
	}
}
