/*
 * SPDX-License-Identifier: MIT
 * ReverseAttributionsTest.java - the reverse predicates are cognitive exactly as the direct ones, with subject and object exchanged.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Decision of the user of 2026-11-26 (realised on 2026-11-27): a reverse predicate
 * ({@code :isKnownBy a dec:epistemicReversePredicate}) is read as the direct one with subject and object exchanged:
 * {@code :g :isKnownBy :Alice} says what {@code :Alice :knows :g} says. It is a cognitive predicate, it gives the world
 * its type, the world takes part in the permeation as for the direct form, inside a world the citation points to the
 * counterpart, and deleting through the counterpart works. Every test states the equivalence against the direct form
 * on the same data. Plain tests through SPARQL on the public interface.
 */
class ReverseAttributionsTest {
	/** How a counterpart name looks inside the text of a row. */
	private static final Pattern NAME = Pattern.compile(Pattern.quote(Harness.COUNTERPART_NAMESPACE) + "[0-9a-f]+");
	/** The categories a predicate can have, with the type of world each one gives (there is no shared predicate: PM-142-1). */
	private static final String[] CATEGORIES = { "verbatim", "doxastic", "epistemic", "conjectural" };

	/**
	 * A reality with one world cited by an attribution of the category, in the direct form or in the reverse one, and two
	 * more worlds that give the permeation something to carry: an epistemic world of the reality and a shared one.
	 *
	 * @param category the category of the predicate
	 * @param reverse whether the attribution is written in the reverse form
	 * @return the TriG text
	 */
	private static String reality(String category, boolean reverse) {
		return t(":direct a dec:" + category + "Predicate") + t(":reverse a dec:" + category + "ReversePredicate")
			+ t(":knows a dec:epistemicPredicate")
			+ t(":Carla :knows :real") + world(":real", t(":r1 :v :real"), t(":Rule rdfs:subClassOf :Rule2"))
			+ t(":common a dec:sharedWorld") + world(":common", t(":c1 :v :common"))
			+ (reverse ? t(":g :reverse :Alice") : t(":Alice :direct :g")) + world(":g", t(":g1 :v :own"), t(":x a :Rule"));
	}

	/** What the answers show about the dataset, without the attribution and the declaration of the predicate themselves, by place. */
	private static Map<String, Set<String>> view(Harness h) {
		Map<String, Set<String>> view = new TreeMap<>();
		view.put("root", masked(h.rows("SELECT ?s ?p ?o WHERE { ?s ?p ?o FILTER (?s NOT IN (:direct, :reverse) && ?p NOT IN (:direct, :reverse)) }")));
		for (String world : new String[] { ":g", ":real", ":common" }) {
			view.put(world, masked(h.rows("SELECT ?s ?p ?o WHERE { GRAPH " + world + " { ?s ?p ?o FILTER (?s NOT IN (:direct, :reverse) && ?p NOT IN (:direct, :reverse)) } }")));
		}
		return view;
	}

	/** What differs between two views, for the failure message. */
	private static String difference(Map<String, Set<String>> expected, Map<String, Set<String>> actual) {
		StringBuilder text = new StringBuilder();
		for (String place : expected.keySet()) {
			Set<String> onlyDirect = new TreeSet<>(expected.get(place));
			onlyDirect.removeAll(actual.get(place));
			Set<String> onlyReverse = new TreeSet<>(actual.get(place));
			onlyReverse.removeAll(expected.get(place));
			if (!onlyDirect.isEmpty() || !onlyReverse.isEmpty()) {
				text.append(place).append(": only direct ").append(onlyDirect).append(", only reverse ").append(onlyReverse).append("; ");
			}
		}
		return text.toString();
	}

	private static Set<String> masked(Set<String> rows) {
		Set<String> result = new TreeSet<>();
		rows.forEach(row -> result.add(NAME.matcher(row).replaceAll("<counterpart>")));
		return result;
	}

	static Stream<Arguments> categories() {
		return Stream.of(CATEGORIES).flatMap(category -> Stream.of(Profile.I0, Profile.IR, Profile.IO).map(profile -> Arguments.of(category, profile)));
	}

	/** In every category, with every backend, the reverse form gives what the direct form gives: the type, the content of the world, what the world receives and gives. */
	@ParameterizedTest(name = "{0} [{1}]")
	@MethodSource("categories")
	void theReverseFormIsTheDirectFormWithSubjectAndObjectExchanged(String category, Profile profile) {
		Map<String, Set<String>> direct = view(Harness.fresh(profile).load(reality(category, false)));
		Map<String, Set<String>> reverse = view(Harness.fresh(profile).load(reality(category, true)));
		assertEquals(direct, reverse, category + " " + difference(direct, reverse));
		assertTrue(direct.get("root").stream().anyMatch(row -> row.contains("urn:example:g ") && row.contains(category + "World")),
			"the world has the type of the category: " + direct.get("root"));
	}

	/** The reverse predicate is a dec:cognitivePredicate, as the direct one, and only because of its declaration. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IO" })
	void aReversePredicateIsACognitivePredicate(Profile profile) {
		Harness h = Harness.fresh(profile).load(reality("epistemic", true));
		h.expectRoot(":reverse a dec:cognitivePredicate", true).expectRoot(":direct a dec:cognitivePredicate", true);
		Harness without = Harness.fresh(profile).load(t(":g :reverse :Alice") + world(":g", t(":g1 :v :own")));
		without.expectRoot(":reverse a dec:cognitivePredicate", false).expectRoot(":g a dec:cognitiveWorld", false);
	}

	/** The meaning of the reverse form: the subject is the world, so a statement with the actor as subject cites nothing. */
	@Test
	void theSubjectIsTheWorldAndTheObjectIsTheActor() {
		String declaration = t(":isKnownBy a dec:epistemicReversePredicate");
		Harness right = Harness.fresh(Profile.IR).load(declaration + t(":g :isKnownBy :Alice") + world(":g", t(":g1 :v :own")));
		right.expectRoot(":g a dec:epistemicWorld", true).expectRoot(":g1 :v :own", true).expectRoot(":Alice a dec:epistemicWorld", false);
		Harness wrong = Harness.fresh(Profile.IR).load(declaration + t(":Alice :isKnownBy :g") + world(":g", t(":g1 :v :own")));
		wrong.expectRoot(":g a dec:epistemicWorld", false).expectRoot(":g1 :v :own", false);
	}

	/** Each category with its own consequences, not only equal to the direct form: the epistemic world enters the reality, the doxastic does not, a verbatim receives nothing and a conjectural receives the reality. */
	@Test
	void theReverseFormHasTheConsequencesOfItsCategory() {
		Harness epistemic = Harness.fresh(Profile.IR).load(reality("epistemic", true));
		epistemic.expectRoot(":g1 :v :own", true).expectWorld(":g", ":c1 :v :common", true).expectWorld(":g", ":r1 :v :real", false);
		Harness doxastic = Harness.fresh(Profile.IR).load(reality("doxastic", true));
		doxastic.expectRoot(":g1 :v :own", false).expectWorld(":g", ":c1 :v :common", true).expectWorld(":g", ":r1 :v :real", false);
		Harness verbatim = Harness.fresh(Profile.IR).load(reality("verbatim", true));
		verbatim.expectRoot(":g1 :v :own", false).expectWorld(":g", ":c1 :v :common", false).expectWorld(":g", ":x a :Rule", true);
		Harness conjectural = Harness.fresh(Profile.IR).load(reality("conjectural", true));
		conjectural.expectRoot(":g1 :v :own", false).expectWorld(":g", ":r1 :v :real", true);
	}

	/** The deletion of the attribution takes the world back: as if it had never been loaded, in the reverse form as in the direct. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void deletingTheReverseAttributionIsLikeNeverHavingLoadedIt(Profile profile) {
		Harness deleted = Harness.fresh(profile).load(reality("epistemic", true));
		deleted.remove(t(":g :reverse :Alice"));
		Harness never = Harness.fresh(profile).load(reality("epistemic", true).replace(t(":g :reverse :Alice"), ""));
		assertEquals(never.snapshot(), deleted.snapshot());
		deleted.expectRoot(":g1 :v :own", false);
	}

	// ---- inside the worlds

	/**
	 * The chain of the user with reverse predicates: Alice believes {@code :g1}; inside it Bruno knows {@code :g2}; the
	 * content of the counterpart of {@code :g2} is read. {@code reverse} writes both attributions in the reverse form.
	 *
	 * @param reverse whether the attributions are reverse
	 * @param withShared whether a shared world is cited by {@code :g1}, so that {@code :g2} as {@code :g1} cites it holds more than the world in the reality
	 * @return the TriG text
	 */
	private static String nested(boolean reverse, boolean withShared) {
		String declarations = t(":believes a dec:doxasticPredicate") + t(":isBelievedBy a dec:doxasticReversePredicate")
			+ t(":knows a dec:epistemicPredicate") + t(":isKnownBy a dec:epistemicReversePredicate");
		return declarations + (reverse ? t(":g1 :isBelievedBy :Alice") : t(":Alice :believes :g1"))
			+ world(":g1", reverse ? t(":g2 :isKnownBy :Bruno") : t(":Bruno :knows :g2"), t(":a1 :v :one"),
				withShared ? t(":sh a dec:sharedWorld") : "")
			+ world(":g2", t(":a2 :v :two")) + world(":sh", t(":rule :v :shared"));
	}

	/** The chain through the first attribution and the second one, to the content of the counterpart that the second one reaches. */
	private static final String CHAIN = """
		?k1 a dec:cognitivePredicate . %s
		GRAPH ?w1 { %s } ?k2 a dec:cognitivePredicate .
		GRAPH ?w2 { ?s ?p ?o }""";

	private static String chain(boolean reverse) {
		return String.format(CHAIN, reverse ? "?w1 ?k1 ?a1 ." : "?a1 ?k1 ?w1 .", reverse ? "?w2 ?k2 ?a2 ." : "?a2 ?k2 ?w2 .");
	}

	/** In the reverse form the chain reaches the counterpart as in the direct one, and the content read is the same. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void theChainOfReverseAttributionsReachesTheCounterpart(Profile profile) {
		for (boolean withShared : new boolean[] { false, true }) {
			Harness reverse = Harness.fresh(profile).load(nested(true, withShared));
			Harness direct = Harness.fresh(profile).load(nested(false, withShared));
			// with a shared world g2 as g1 cites it holds more than g2 by itself, so it is a counterpart; without it, it is g2
			String reached = withShared ? " GRAPH dec:counterparts { ?w2 dec:counterpartOf :g2 }" : " FILTER (?w2 = :g2)";
			String query = "SELECT ?s ?p ?o WHERE { " + chain(true) + reached + " FILTER (STRSTARTS(STR(?p), 'urn:example:') && STRSTARTS(STR(?s), 'urn:example:')) }";
			Set<String> viaReverse = masked(reverse.rows(query));
			assertFalse(viaReverse.isEmpty(), "the chain reaches g2 as g1 cites it");
			assertTrue(viaReverse.contains("?s=urn:example:a2 ?p=urn:example:v ?o=urn:example:two"), viaReverse.toString());
			assertEquals(withShared, viaReverse.contains("?s=urn:example:rule ?p=urn:example:v ?o=urn:example:shared"), "g2 as g1 cites it holds the shared rule of g1, with a shared world cited");
			assertEquals(masked(direct.rows(query.replace(chain(true), chain(false)))), viaReverse, "the same as the chain of direct attributions");
		}
	}

	/** Inside the world the reverse attribution points to the counterpart, which the default graph names; the world in the reality is not that name. */
	@Test
	void insideAWorldTheReverseAttributionPointsToTheCounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(nested(true, true));
		Set<String> inside = h.rows("SELECT ?w WHERE { GRAPH :g1 { ?w :isKnownBy :Bruno } }");
		assertEquals(1, inside.size());
		assertTrue(NAME.matcher(inside.iterator().next()).find(), "the subject is the name of the counterpart: " + inside);
		assertEquals(1, h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :g2 } }").size());
		assertEquals(Set.of("?w=urn:example:g1"), h.rows("SELECT ?w WHERE { ?w :isBelievedBy :Alice }"), "in the reality the subject stays the world");
		h.expectRoot(":Bruno a dec:cognitiveWorld", false);
	}

	/** The picture of a dataset: its snapshot and the content of every counterpart, the names masked. */
	private static Map<String, Set<String>> picture(Harness h) {
		Map<String, Set<String>> view = new TreeMap<>();
		h.snapshot().forEach((place, rows) -> view.put(NAME.matcher(place).replaceAll("<counterpart>"), masked(rows)));
		view.put("counterparts", masked(h.rows("SELECT ?c ?g ?s ?p ?o WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } . GRAPH ?c { ?s ?p ?o } }")));
		return view;
	}

	/** A DELETE WHERE that binds the counterpart in the subject deletes the declared reverse attribution: the answers are those of a dataset loaded without it. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void deletingThroughTheCounterpartDeletesTheDeclaredAttribution(Profile profile) {
		String without = nested(true, true).replace(t(":g2 :isKnownBy :Bruno"), "");
		for (String deletion : new String[] { "DELETE WHERE { GRAPH :g1 { ?w :isKnownBy ?a } }", "DELETE WHERE { GRAPH :g1 { ?w :isKnownBy :Bruno } }",
			"DELETE { GRAPH :g1 { ?w :isKnownBy ?a } } WHERE { GRAPH :g1 { ?w :isKnownBy ?a } }" }) {
			Harness deleted = Harness.fresh(profile).load(nested(true, true));
			picture(deleted);
			deleted.update(deletion);
			assertEquals(picture(Harness.fresh(profile).load(without)), picture(deleted), deletion);
			assertFalse(deleted.ask("ASK { GRAPH dec:counterparts { ?c dec:counterpartOf :g2 } }"), "no counterpart of g2 once g1 does not cite it: " + deletion);
		}
	}

	/** Deleting the declared triple by its text works too, and the other reverse attribution of the same world stays. */
	@Test
	void deletingTheDeclaredTripleByItsTextAndTheOtherStays() {
		Harness h = Harness.fresh(Profile.IR).load(nested(true, true));
		h.remove(world(":g1", t(":g2 :isKnownBy :Bruno")));
		assertFalse(h.ask("ASK { GRAPH dec:counterparts { ?c dec:counterpartOf :g2 } }"));
		assertTrue(h.ask("ASK { GRAPH :g1 { :sh a dec:sharedWorld } }"), "the shared world is still cited, and it is sh itself: it holds there what it holds by itself");
		assertEquals(picture(Harness.fresh(Profile.IR).load(nested(true, true).replace(t(":g2 :isKnownBy :Bruno"), ""))), picture(h));
	}

	/** A reverse and a direct attribution in the same world cite two different worlds, each as its graph holds it (so, no counterpart: decision of 2026-11-29). */
	@Test
	void directAndReverseAttributionsInTheSameWorld() {
		Harness h = Harness.fresh(Profile.IR).load(t(":knows a dec:epistemicPredicate") + t(":isBelievedBy a dec:doxasticReversePredicate")
			+ t(":believes a dec:doxasticPredicate") + t(":Alice :believes :g1")
			+ world(":g1", t(":Bruno :knows :g2"), t(":g3 :isBelievedBy :Carla")) + world(":g2", t(":a2 :v :two")) + world(":g3", t(":a3 :v :three")));
		assertEquals(Set.of(), h.rows("SELECT ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }"), "each holds what its graph holds by itself");
		assertEquals("urn:example:g2", h.citedIn(":g1", ":Bruno :knows"));
		assertEquals(Set.of("?w=urn:example:g3"), h.rows("SELECT ?w WHERE { GRAPH :g1 { ?w :isBelievedBy :Carla } }"));
	}
}
