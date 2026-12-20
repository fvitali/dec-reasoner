/*
 * SPDX-License-Identifier: MIT
 * PlanObservations.java - the observations of the plan that the reasoner under test does not expose yet.
 */
package org.w3id.conjectures.batteria;

import java.util.Set;

/**
 * The plan's observations that have no public form in the reasoner under test (COUNT_W, ID(W), ORIGIN, NEG, BAD,
 * SUSPENDED, CALLS, VISITED, completeness state...). Each raises {@link NotObservable} instead of guessing an answer,
 * so the case that needs one fails and is listed as "not realized". When an epoch gives one of them a public form, only
 * the method here changes, and it will need the dataset of the {@link Harness} (it is a parameter then, not state).
 */
final class PlanObservations {
	/** Static holder, not instantiable. */
	private PlanObservations() {
	}

	/**
	 * COUNT_W: number of world occurrences.
	 *
	 * @return the resulting count
	 */
	public static int countWorlds() {
		throw new NotObservable("COUNT_W", "no public count of world occurrences");
	}

	/**
	 * W(C,a,pred,G): ids of the world that context C attributes to actor a through predicate pred.
	 *
	 * @param context the context name, {@code R} for the root reality
	 * @param actor the governing actor, e.g. {@code :Alice}
	 * @param predicate the governing predicate, e.g. {@code :believes}
	 * @return the resulting text
	 */
	public static String worldOf(String context, String actor, String predicate) {
		throw new NotObservable("W(" + context + "," + actor + "," + predicate + ")", "no public access to a contextual world occurrence");
	}

	/**
	 * Triples (as text) of the world occurrence W(C,a,pred,G).
	 *
	 * @param context the context name, {@code R} for the root reality
	 * @param actor the governing actor, e.g. {@code :Alice}
	 * @param predicate the governing predicate, e.g. {@code :believes}
	 * @return the resulting rows, sorted
	 */
	public static Set<String> contentOf(String context, String actor, String predicate) {
		throw new NotObservable("content of W(" + context + "," + actor + "," + predicate + ")", "no public access to a contextual world occurrence");
	}

	/**
	 * ID(W): the opaque stable identity of an occurrence.
	 *
	 * @param context the context name, {@code R} for the root reality
	 * @param actor the governing actor, e.g. {@code :Alice}
	 * @param predicate the governing predicate, e.g. {@code :believes}
	 * @return the resulting text
	 */
	public static String worldId(String context, String actor, String predicate) {
		throw new NotObservable("ID(W)", "no public stable identity of occurrences");
	}

	/**
	 * ORIGIN(C,p): supports of the triple in context C.
	 *
	 * @param context the context name, {@code R} for the root reality
	 * @param triple the triple text, e.g. {@code :item :p :v}
	 * @return the resulting rows, sorted
	 */
	public static Set<String> origin(String context, String triple) {
		throw new NotObservable("ORIGIN(" + context + ")", "no public record of supports");
	}

	/**
	 * NEG(C): atomic negative commitments of context C.
	 *
	 * @param context the context name, {@code R} for the root reality
	 * @return the resulting rows, sorted
	 */
	public static Set<String> negations(String context) {
		throw new NotObservable("NEG(" + context + ")", "no public form for negative commitments");
	}

	/**
	 * Constraints on sets of statements registered in context C (e.g. the incompatibility of {p,q}), as texts.
	 *
	 * @param context the context name, {@code R} for the root reality
	 * @return the resulting rows, sorted
	 */
	public static Set<String> setConstraints(String context) {
		throw new NotObservable("set constraints of " + context, "no public form for constraints on sets of statements");
	}

	/**
	 * Why the world G is incoherent (e.g. it holds p and receives the negation of p); empty when coherent.
	 *
	 * @param graph the graph name, e.g. {@code :G}
	 * @return the resulting rows, sorted
	 */
	public static Set<String> incoherence(String graph) {
		throw new NotObservable("incoherence of " + graph, "no public form for the coherence state of a world");
	}

	/**
	 * BAD(C,G): conflict between G and its relative reality C; returns the cited cause.
	 *
	 * @param context the context name, {@code R} for the root reality
	 * @param graph the graph name, e.g. {@code :G}
	 * @return the resulting rows, sorted
	 */
	public static Set<String> conflicts(String context, String graph) {
		throw new NotObservable("BAD(" + context + "," + graph + ")", "no public form for contextual conflicts");
	}

	/**
	 * SUSPENDED(G): the control of G cannot be evaluated; returns the cause.
	 *
	 * @param graph the graph name, e.g. {@code :G}
	 * @return the resulting rows, sorted
	 */
	public static Set<String> suspended(String graph) {
		throw new NotObservable("SUSPENDED(" + graph + ")", "no public evaluation state per control");
	}

	/**
	 * CALLS: calls to the domain inference backend so far.
	 *
	 * @return the resulting count
	 */
	public static long backendCalls() {
		throw new NotObservable("CALLS", "no instrumentation of backend calls");
	}

	/**
	 * Calls to the domain backend made on behalf of one world.
	 *
	 * @param graph the graph name, e.g. {@code :G}
	 * @return the resulting count
	 */
	public static long backendCallsFor(String graph) {
		throw new NotObservable("CALLS(" + graph + ")", "no per-world instrumentation of backend calls");
	}

	/**
	 * VISITED: worlds visited by the evaluation so far.
	 *
	 * @return the resulting count
	 */
	public static long visitedWorlds() {
		throw new NotObservable("VISITED", "no instrumentation of visited worlds");
	}

	/**
	 * Completeness state of the last answer (complete, incomplete, error with reason).
	 *
	 * @return the resulting text
	 */
	public static String completeness() {
		throw new NotObservable("completeness state", "answers carry no completeness state");
	}

	/**
	 * State of a classical reification node: complete or incomplete (A06).
	 *
	 * @param node the node name
	 * @return the resulting text
	 */
	public static String reificationState(String node) {
		throw new NotObservable("reification state of " + node, "incomplete reifications are not distinguishable through the public interface");
	}

	/**
	 * Exports the dataset in a DEC-aware serialization and returns its text.
	 *
	 * @return the resulting text
	 */
	public static String export() {
		throw new NotObservable("export", "no DEC-aware export that rebuilds the attribution structure");
	}

	/**
	 * Whether the occurrence W(C,a,pred,G) carries the delusion qualification.
	 *
	 * @param context the context name, {@code R} for the root reality
	 * @param actor the governing actor, e.g. {@code :Alice}
	 * @param predicate the governing predicate, e.g. {@code :believes}
	 * @return whether the condition described above holds
	 */
	public static boolean delusional(String context, String actor, String predicate) {
		throw new NotObservable("delusion of W(" + context + "," + actor + "," + predicate + ")", "no public form for the delusion qualification of an occurrence");
	}

	/**
	 * Consistency state of a world: consistent, inconsistent or unchecked.
	 *
	 * @param graph the graph name, e.g. {@code :G}
	 * @return the resulting text
	 */
	public static String consistency(String graph) {
		throw new NotObservable("consistency state of " + graph, "no public report of the validation of a world");
	}

	/**
	 * Profile (CP on/off, backend, configuration) recorded with the last answer.
	 *
	 * @return the resulting text
	 */
	public static String answerProfile() {
		throw new NotObservable("answer profile", "answers do not record the profile that produced them");
	}

	/**
	 * Switches query slicing on or off (P01-P10).
	 *
	 * @param on whether the switch is on
	 */
	public static void useSlicing(boolean on) {
		throw new NotObservable("slicing switch", "no slicing mode in the reasoner");
	}

	/**
	 * Sets the evaluation limits (maximum iterations, timeout) of the stabilization cycle (V08).
	 *
	 * @param maxIterations the maximum number of rounds
	 * @param timeoutMillis the timeout in milliseconds
	 */
	public static void configureLimits(int maxIterations, long timeoutMillis) {
		throw new NotObservable("evaluation limits", "no configuration of iteration or time limits");
	}
}
