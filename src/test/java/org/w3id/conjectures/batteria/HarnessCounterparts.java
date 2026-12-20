/*
 * SPDX-License-Identifier: MIT
 * HarnessCounterparts.java - what the acceptance battery observes of the counterparts through the public interface.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Set;

/**
 * The observations of {@link Harness} on the names that the answers give to the counterparts. They are default methods of an interface so that a
 * case reads them on the harness ({@code h.citedIn(...)}); everything they know of the dataset comes from the queries below.
 */
interface HarnessCounterparts {

	/**
	 * Runs a SELECT and returns the binding rows as sorted strings.
	 *
	 * @param query the SPARQL query text
	 * @return the rows
	 */
	Set<String> rows(String query);

	/**
	 * Runs an ASK query.
	 *
	 * @param query the SPARQL query text
	 * @return the answer
	 */
	boolean ask(String query);

	/**
	 * Whether a triple is visible in the named world.
	 *
	 * @param graph the graph name
	 * @param triple the triple text
	 * @return whether it is
	 */
	boolean inWorld(String graph, String triple);

	/** The namespace of the names that the answers give to the counterparts. */
	String COUNTERPART_NAMESPACE = "http://w3id.org/conjectures/counterpart/";

	/**
	 * The name of the counterpart that the graph of {@code world} points to with the attribution {@code lead}: the
	 * object of {@code lead ?c} inside {@code GRAPH world}. Exactly one name must be there, in the counterpart namespace.
	 *
	 * @param world the graph name of the world that holds the attribution, e.g. {@code :brunoView}
	 * @param lead the subject and predicate of the attribution, e.g. {@code :Vasari :wrote}
	 * @return the full IRI of the counterpart
	 */
	default String counterpartCitedIn(String world, String lead) {
		Set<String> names = rows("SELECT ?c WHERE { GRAPH " + world + " { " + lead + " ?c } FILTER (STRSTARTS(STR(?c), \"" + COUNTERPART_NAMESPACE + "\")) }");
		assertEquals(1, names.size(), "inside " + world + " exactly one counterpart name is the object of: " + lead + " -> " + names);
		return names.iterator().next().replace("?c=", "");
	}

	/**
	 * The term that the graph of {@code world} points to with the attribution {@code lead}: the name of the counterpart of the world cited, or the name of
	 * the graph itself when the counterpart would hold what the graph holds by itself (decision of the user of 2026-11-29: a counterpart exists only if it is
	 * different). Exactly one term must be there.
	 *
	 * @param world the graph name of the world that holds the attribution, e.g. {@code :brunoView}
	 * @param lead the subject and predicate of the attribution, e.g. {@code :Vasari :wrote}
	 * @return the full IRI the attribution points to
	 */
	default String citedIn(String world, String lead) {
		Set<String> names = rows("SELECT ?c WHERE { GRAPH " + world + " { " + lead + " ?c } }");
		assertEquals(1, names.size(), "inside " + world + " exactly one term is the object of: " + lead + " -> " + names);
		return names.iterator().next().replace("?c=", "");
	}

	/**
	 * Whether a term is the name of a counterpart: the graph of the counterparts says what it is a counterpart of.
	 *
	 * @param term the full IRI, e.g. what {@link #citedIn(String, String)} returned
	 * @return whether it is a counterpart
	 */
	default boolean isCounterpart(String term) {
		return ask("ASK { GRAPH dec:counterparts { <" + term + "> dec:counterpartOf ?world } }");
	}

	/**
	 * Asserts that a term is a counterpart (a name of the counterpart namespace that the graph of the counterparts describes).
	 *
	 * @param term the full IRI
	 * @return the term, for chaining
	 */
	default String expectCounterpart(String term) {
		assertEquals(true, term.startsWith(COUNTERPART_NAMESPACE) && isCounterpart(term), "a counterpart is expected, and the term is: " + term);
		return term;
	}

	/**
	 * Asserts that a term is not a counterpart: the world cited keeps its own name, because it would hold what the graph holds by itself.
	 *
	 * @param term the full IRI
	 * @return the term, for chaining
	 */
	default String expectNotCounterpart(String term) {
		assertEquals(false, term.startsWith(COUNTERPART_NAMESPACE) || isCounterpart(term), "no counterpart is expected, and the term is: " + term);
		return term;
	}

	/**
	 * Asserts that inside {@code world} the attribution {@code lead} points to a counterpart of {@code target} (the default
	 * graph says {@code <name> dec:counterpartOf target}) and no longer to the name of the graph itself.
	 *
	 * @param world the graph name of the world that holds the attribution, e.g. {@code :brunoView}
	 * @param lead the subject and predicate of the attribution, e.g. {@code :Vasari :wrote}
	 * @param target the world the attribution is about, e.g. {@code :p}
	 * @return the full IRI of the counterpart, to look inside it
	 */
	default String expectCounterpartCited(String world, String lead, String target) {
		String name = counterpartCitedIn(world, lead);
		assertFalse(inWorld(world, lead + " " + target), "inside " + world + " the graph name is replaced by the counterpart: " + lead + " " + target);
		assertEquals(true, ask("ASK { GRAPH dec:counterparts { <" + name + "> dec:counterpartOf " + target + " } }"), "the graph of the counterparts says that " + name + " is a counterpart of " + target);
		return name;
	}
}
