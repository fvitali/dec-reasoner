/*
 * SPDX-License-Identifier: MIT
 * ReceivedAttributionsTest.java - the attributions that a world receives point to counterparts, and the circles count them.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Decision of the user of 2026-11-26 (with the circle rule PM-60-1 applied to the received citations, PM of
 * 2026-11-27; realised in E03-T015b): an attribution that a world receives by permeation reads as one written in that
 * world. The cited world becomes a counterpart in the context of the world that receives it, and the attribution points
 * to it, inside that world (the chain of queries follows it). The circles are computed on the citations the worlds
 * receive too. Deleting a received triple deletes nothing; deleting the declared one takes the counterparts it caused with it.
 *
 * <p>Updated on 2026-12-05 for the decision of the user that supersedes PM-60-1 and PM-68-3 where they made a received citation not give and kept a circle
 * "cut": a counterpart born from a received attribution gives as the one born from a written attribution does, and a circle that the received
 * citations close is a circle as if they were written. The counts of the counterparts and of the circular ones are the ones of the same data with the citations written
 * in every world (the differential of {@link #theCountersOfTheConjecturesFollowTheKeyRule}); {@link ReceivedEqualsNativeTest} compares received and written.
 *
 * <p>The scenario: Alice knows {@code :wA}; a shared world {@code :S} holds "Bruno supposes {@code :g2}", so {@code :g2} is a
 * conjectural world. A shared world holds in every non verbatim world, so {@code:wA} receives that attribution
 * without having written it. A counterpart exists only if it differs from the graph, and here it does by the
 * content that a conjecture receives from its container: {@code:g2} inside {@code:wA} holds what {@code:wA}
 * holds (its own triple and the shared one), {@code :g2} inside {@code :S} what {@code :S} holds, and in the reality what the
 * reality holds, which has {@code:r1}, that an epistemic world such as {@code:wA} never receives. Three
 * contexts, three different contents. Plain tests through SPARQL.
 */
class ReceivedAttributionsTest {
	/** How a counterpart name looks inside the text of a row. */
	private static final Pattern NAME = Pattern.compile(Pattern.quote(Harness.COUNTERPART_NAMESPACE) + "[0-9a-f]+");
	/** Where a counterpart of {@code :g2} is the object of an attribution of Bruno, in the graph {@code ?w} bound by the pattern before. */
	private static final String BRUNO_IN = "?k a dec:cognitivePredicate .";

	/**
	 * The scenario, with the parts that the tests take away left out on request.
	 *
	 * @param omitted {@code shared} (the world that gives the attribution), {@code attribution} (the attribution inside it),
	 *        {@code reverse} (the attribution written in the reverse form)
	 * @return the TriG text
	 */
	private static String data(String... omitted) {
		Set<String> out = Set.of(omitted);
		String attribution = out.contains("attribution") ? "" : out.contains("reverse") ? t(":g2 :isSupposedBy :Bruno") : t(":Bruno :supposes :g2");
		return GOV + t(":isSupposedBy a dec:conjecturalReversePredicate")
			+ t(":r1 :v :real") + t(":Alice :knows :wA") + world(":wA", t(":a1 :v :one"))
			+ (out.contains("shared") ? "" : t(":S a dec:sharedWorld") + world(":S", t(":rule :v :shared"), attribution))
			+ world(":g2", t(":b2 :v :two"));
	}

	/** The counterparts of a world, by name, as rows. */
	private static Set<String> counterpartsOf(Harness h, String world) {
		return h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf " + world + " } }");
	}

	private static Set<String> masked(Set<String> rows) {
		Set<String> result = new TreeSet<>();
		rows.forEach(row -> result.add(NAME.matcher(row).replaceAll("<counterpart>")));
		return result;
	}

	/** The picture of a dataset: what it answers everywhere, the counterparts and their content included, the names masked. */
	private static Map<String, Set<String>> picture(Harness h) {
		Map<String, Set<String>> view = new TreeMap<>();
		h.snapshot().forEach((place, rows) -> view.put(NAME.matcher(place).replaceAll("<counterpart>"), masked(rows)));
		view.put("counterparts", masked(h.rows("SELECT ?c ?g ?s ?p ?o WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } . GRAPH ?c { ?s ?p ?o } }")));
		return view;
	}

	// ---- through a shared world

	/** The world that receives the attribution has, in its graph, a counterpart of the cited world as the object, and not the world itself. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void theReceivedAttributionPointsToTheCounterpartInTheContextOfWhoReceivesIt(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		Set<String> inWA = h.rows("SELECT ?o WHERE { GRAPH :wA { :Bruno :supposes ?o } }");
		assertEquals(1, inWA.size(), "wA holds the attribution it received: " + inWA);
		String object = inWA.iterator().next();
		assertTrue(NAME.matcher(object).find(), "the object is the name of a counterpart, not :g2: " + object);
		assertFalse(object.contains("urn:example:g2"), object);
		String name = object.replace("?o=", "");
		assertTrue(h.ask("ASK { GRAPH dec:counterparts { <" + name + "> dec:counterpartOf :g2 } }"), "that counterpart stands for g2");
		// what makes it a counterpart: it holds what wA holds and not what only the reality holds
		h.expectWorld("<" + name + ">", ":b2 :v :two", true).expectWorld("<" + name + ">", ":a1 :v :one", true).expectWorld("<" + name + ">", ":r1 :v :real", false);
		// a shared world is not a cognitive world: it has no counterparts, so in S the attribution is as written and points to:g2 itself
		Set<String> inS = h.rows("SELECT ?o WHERE { GRAPH :S { :Bruno :supposes ?o } }");
		assertEquals(Set.of("?o=urn:example:g2"), inS, "in S the object is the graph :g2, as written, not a counterpart");
		// since 2026-12-05 a world that is cited by what a world receives is read as one cited by what it writes: g2, a conjecture, receives the reality and so cites
		// wA, which receives the shared world and cites g2 again, and the second step into that circle is a circular counterpart of g2: the second one (S has none)
		assertEquals(2, counterpartsOf(h, ":g2").size(), "one in wA and one circular in the counterpart of wA that g2 cites (S has none, the reality is g2 itself)");
		// in the reality the shared attribution keeps the graph name, and the reality reads it as written::g2 is a world of the reality, not a counterpart
		h.expectRoot(":Bruno :supposes :g2", true);
		h.expectRoot(":g2 a dec:conjecturalWorld", true);
	}

	/** The chain of queries goes through the received attribution to the content of the counterpart. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void theChainOfQueriesFollowsTheReceivedAttribution(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		String chain = BRUNO_IN + " ?a1 ?k ?w1 . GRAPH ?w1 { ?a2 ?k2 ?w2 } ?k2 a dec:cognitivePredicate . GRAPH ?w2 { ?s ?p ?o } ?w1 a dec:epistemicWorld";
		Set<String> rows = masked(h.rows("SELECT ?w1 ?s ?p ?o WHERE { " + chain + " FILTER (?w1 = :wA && STRSTARTS(STR(?p), 'urn:example:')) }"));
		assertTrue(rows.contains("?w1=urn:example:wA ?s=urn:example:b2 ?p=urn:example:v ?o=urn:example:two"), "the content of g2 as wA receives it: " + rows);
		assertTrue(rows.contains("?w1=urn:example:wA ?s=urn:example:Bruno ?p=urn:example:supposes ?o=<counterpart>")
			|| rows.stream().anyMatch(row -> row.contains("urn:example:b2")), rows.toString());
	}

	/** Reading the received attribution does not need a declared one: every received attribution, in the reverse form too, points to a counterpart. */
	@Test
	void aReverseAttributionThatIsReceivedPointsToTheCounterpartToo() {
		Harness h = Harness.fresh(Profile.IR).load(data("reverse"));
		Set<String> inWA = h.rows("SELECT ?s WHERE { GRAPH :wA { ?s :isSupposedBy :Bruno } }");
		assertEquals(1, inWA.size(), inWA.toString());
		assertTrue(NAME.matcher(inWA.iterator().next()).find(), "the subject is the name of a counterpart: " + inWA);
		assertEquals(masked(Harness.fresh(Profile.IR).load(data()).rows("SELECT ?c ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }")),
			masked(h.rows("SELECT ?c ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }")), "the same counterparts as with the direct form");
	}

	/** The received attribution lives with its donor: taken away, or with the attribution out of the shared world, the counterpart of wA is gone and the answers are those of a dataset without it. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void withoutTheDonorThereIsNoReceivedAttribution(Profile profile) {
		for (String omitted : new String[] { "shared", "attribution" }) {
			Harness h = Harness.fresh(profile).load(data());
			assertFalse(counterpartsOf(h, ":g2").isEmpty());
			if (omitted.equals("shared")) {
				h.remove(t(":S a dec:sharedWorld"));
			} else {
				h.remove(world(":S", t(":Bruno :supposes :g2")));
			}
			assertEquals(Set.of(), h.rows("SELECT ?o WHERE { GRAPH :wA { :Bruno :supposes ?o } }"), "nothing is received: " + omitted);
			// what the world S still writes (uncited, so verbatim) cites g2, which holds there what it holds by itself: it is g2, no counterpart is left
			assertEquals(0, counterpartsOf(h, ":g2").size(), "the counterparts of g2: " + omitted);
			assertEquals(Set.of(), h.rows("SELECT ?c WHERE { GRAPH :wA { ?x ?p ?c } GRAPH dec:counterparts { ?c dec:counterpartOf :g2 } }"), "none inside wA: " + omitted);
		}
	}

	// ---- deleting

	/**
	 * Deleting a received triple deletes nothing: the update that binds the counterpart in the world that only received the
	 * attribution finds nothing declared there, and leaves every answer as it was.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void deletingAReceivedTripleDeletesNothing(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		Map<String, Set<String>> before = picture(h);
		for (String deletion : new String[] { "DELETE WHERE { GRAPH :wA { ?a :supposes ?w } }", "DELETE WHERE { GRAPH :wA { :Bruno :supposes ?w } }",
			"DELETE { GRAPH :wA { ?a :supposes ?w } } WHERE { GRAPH :wA { ?a :supposes ?w } }" }) {
			h.update(deletion);
			assertEquals(before, picture(h), deletion);
		}
		Harness reverse = Harness.fresh(profile).load(data("reverse"));
		Map<String, Set<String>> beforeReverse = picture(reverse);
		reverse.update("DELETE WHERE { GRAPH :wA { ?w :isSupposedBy ?a } }");
		assertEquals(beforeReverse, picture(reverse), "the reverse form, too");
	}

	/** Deleting the declared attribution, in the world that gives it, takes the counterparts it caused: the answers are those of a dataset loaded without it. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void deletingTheDeclaredAttributionDeletesTheReceivedOneToo(Profile profile) {
		Harness never = Harness.fresh(profile).load(data("attribution"));
		for (String deletion : new String[] { "DELETE DATA { GRAPH :S { :Bruno :supposes :g2 } }", "DELETE WHERE { GRAPH :S { ?a :supposes ?w } }" }) {
			Harness h = Harness.fresh(profile).load(data());
			picture(h);
			h.update(deletion);
			assertEquals(picture(never), picture(h), deletion);
			assertEquals(Set.of(), counterpartsOf(h, ":g2"), "no counterpart of g2 is left: " + deletion);
		}
	}

	/** The deletion of the declared attribution is not mistaken for that of a received one when both are written: the declared one goes, the one that wA wrote itself stays. */
	@Test
	void whatTheWorldWroteItselfIsNotTheReceivedOne() {
		String both = data() + world(":wA", t(":Bruno :supposes :g2"));
		Harness h = Harness.fresh(Profile.IR).load(both);
		picture(h);
		h.update("DELETE WHERE { GRAPH :wA { ?a :supposes ?w } }");
		Harness never = Harness.fresh(Profile.IR).load(data());
		assertEquals(picture(never), picture(h), "wA keeps receiving the attribution of S, and no longer writes its own");
		assertFalse(counterpartsOf(h, ":g2").isEmpty(), "S still cites g2");
	}

	// ---- through a conjecture

	/**
	 * A conjecture receives the reality, with "Alice supposes it", and so speaks of itself: the counterpart of c1 inside c1 holds what c1 holds (it receives c1, which
	 * received the reality, and the content of c1 is already there), so it is c1, as no counterpart exists if it is not different.
	 * The citation that the conjecture received is a citation of itself like the one it writes: the graph itself, never a circular counterpart;
	 * the message is the one of the written citation.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void aConjectureReceivesTheAttributionThatCitesIt(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Alice :supposes :c1") + world(":c1", t(":s1 :a :b")));
		assertEquals(Set.of("?w2=urn:example:c1"), h.rows("SELECT ?w2 WHERE { GRAPH :c1 { :Alice :supposes ?w2 } }"), "c1 holds the attribution it received, pointing to c1 itself");
		assertEquals(Set.of(), counterpartsOf(h, ":c1"), "no counterpart of c1 exists");
		assertFalse(h.ask("ASK { " + Circles.CIRCULAR + " }"), "the citation of itself is the graph itself, not a circular counterpart");
		Harness written = Harness.fresh(profile).load(GOV + t(":Alice :supposes :c1") + world(":c1", t(":s1 :a :b"), t(":Alice :supposes :c1")));
		assertEquals(written.circles(), h.circles(), "the same message as the written citation");
		assertTrue(h.ask("ASK { GRAPH :c1 { :c1 a dec:conjecturalWorld } }"), "its type in c1 is in the graph of c1");
		h.expectWorld(":c1", ":s1 :a :b", true);
		// the chain of the user: reality, then inside c1, then inside c1 again: it is c1 all the way
		String chain = "?k a dec:cognitivePredicate . :Alice ?k ?w1 . GRAPH ?w1 { :Alice ?k ?w2 } GRAPH ?w2 { :Alice ?k ?w3 }";
		assertTrue(h.ask("ASK { " + chain + " FILTER (?w1 = :c1 && ?w2 = :c1 && ?w3 = :c1) }"));
	}

	/** Nine conjectures of Alice: every one receives the nine attributions, and the evaluation ends within two seconds. */
	@Test
	void nineConjecturesEndWithinTwoSeconds() {
		StringBuilder data = new StringBuilder(GOV);
		for (int i = 1; i <= 9; i++) {
			data.append(t(":Alice :supposes :c" + i));
		}
		for (int i = 1; i <= 9; i++) {
			data.append(world(":c" + i, t(":s" + i + " :a :b")));
		}
		long start = System.nanoTime();
		Harness h = Harness.fresh(Profile.IR).load(data.toString());
		int counterparts = h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }").size();
		int circular = Circles.count(h);
		Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
		assertTrue(elapsed.compareTo(Duration.ofSeconds(2)) < 0, "nine conjectures took " + elapsed.toMillis() + " ms");
		// The nine conjectures cite one another (each receives the nine attributions of the reality) and form one group; a chain goes two steps inside the group.
		// Until 2026-12-05 the received citations closed no circle and the counterparts born from them gave nothing: 396 counterparts, n (n - 1) (n + 2) / 2 for n = 9, none circular.
		// Since the decision that a received citation is read as a written one every counterpart is the one of the same data with the nine attributions
		// written in every c_i, and the second step of every chain is circular: n * n * (n - 1) = 648 counterparts, all of them circular. See theCountersOfTheConjecturesFollowTheKeyRule
		// for the other sizes and the differential with the written data.
		assertEquals(648, counterparts);
		assertEquals(648, circular, "a received citation closes the circle as a written one does");
		// no absolute conjecture is circular
		assertEquals(Set.of(), h.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " FILTER (!STRSTARTS(STR(?c), '" + Harness.COUNTERPART_NAMESPACE + "')) }"));
		// a second evaluation of the same data does not start again
		long again = System.nanoTime();
		h.ask("ASK { ?s ?p ?o }");
		assertTrue(Duration.ofNanos(System.nanoTime() - again).compareTo(Duration.ofSeconds(2)) < 0);
	}

	/**
	 * The count of the counterparts of n conjectures that Alice supposes is n * n * (n - 1) (it was n (n - 1) + C(n, 2) * n until the received citations were read as written, 2026-12-05),
	 * and is the count of the same data with the n attributions written in every conjecture: received and written give the same.
	 */
	@ParameterizedTest
	@ValueSource(ints = { 2, 3, 4, 5, 6 })
	void theCountersOfTheConjecturesFollowTheKeyRule(int n) {
		StringBuilder data = new StringBuilder(GOV);
		for (int i = 1; i <= n; i++) {
			data.append(t(":Alice :supposes :c" + i));
		}
		for (int i = 1; i <= n; i++) {
			data.append(world(":c" + i, t(":s" + i + " :a :b")));
		}
		Harness h = Harness.fresh(Profile.IR).load(data.toString());
		StringBuilder everywhere = new StringBuilder(GOV);
		for (int i = 1; i <= n; i++) {
			everywhere.append(t(":Alice :supposes :c" + i));
		}
		for (int i = 1; i <= n; i++) {
			String[] lines = new String[n + 1];
			lines[0] = t(":s" + i + " :a :b");
			for (int k = 1; k <= n; k++) {
				lines[k] = t(":Alice :supposes :c" + k);
			}
			everywhere.append(world(":c" + i, lines));
		}
		String counterparts = "SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }";
		assertEquals(n * n * (n - 1), h.rows(counterparts).size(), n + " conjectures");
		assertEquals(h.rows(counterparts).size(), Harness.fresh(Profile.IR).load(everywhere.toString()).rows(counterparts).size(), n + " conjectures, the citations written in every conjecture");
	}

	/** The count of the nine conjectures does not depend on who is cited: the answers are the same whatever the order of loading. */
	@Test
	void theCounterpartsOfTheConjecturesDoNotDependOnTheOrderOfLoading() {
		StringBuilder forward = new StringBuilder(GOV);
		StringBuilder backward = new StringBuilder(GOV);
		for (int i = 1; i <= 4; i++) {
			forward.append(t(":Alice :supposes :c" + i)).append(world(":c" + i, t(":s" + i + " :a :b")));
			backward.insert(GOV.length(), t(":Alice :supposes :c" + i) + world(":c" + i, t(":s" + i + " :a :b")));
		}
		Harness a = Harness.fresh(Profile.IR).load(forward.toString());
		Harness b = Harness.fresh(Profile.IR).load(backward.toString());
		assertEquals(a.rows("SELECT ?c ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }"), b.rows("SELECT ?c ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }"), "the same names");
		assertEquals(a.snapshot(), b.snapshot());
	}

	// ---- the circles, on the received citations

	/** A scenario whose only circle closes through a received citation: g1 cites g2 by itself, and the shared world gives g2 the citation of g1. */
	private static String circleThroughAReceivedCitation(boolean withShared) {
		return GOV + t(":Alice :knows :g1") + t(":Alice :knows :g2")
			+ (withShared ? t(":S a dec:sharedWorld") + world(":S", t(":Yb :knows :g1")) : "")
			+ world(":g1", t(":a1 :v :one"), t(":Xa :knows :g2")) + world(":g2", t(":a2 :v :two"));
	}

	/**
	 * The received citation closes a circle as a written one does (decision of the user of 2026-12-05, PM-7-388-1, which supersedes the one of 2026-11-29 that the circles are the
	 * re-entries that the data write). With the shared world g2 receives "Yb knows g1", so it cites g1, which cites g2 again; the chain goes one step inside the group and the
	 * second is a circular counterpart, with its message. The circle goes with its cause.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void aCircleThatAReceivedCitationClosesIsACircle(Profile profile) {
		Harness without = Harness.fresh(profile).load(circleThroughAReceivedCitation(false));
		assertEquals(0, Circles.count(without), "g1 cites g2 and nothing cites g1 back: no circle");
		assertEquals(0, without.circles().size());
		Harness with = Harness.fresh(profile).load(circleThroughAReceivedCitation(true));
		// rule "received as native": the citations of a shared world count as written in every world that receives it, so the answer is the one of the
		// same data with "Yb knows g1" written in g1 and in g2; no fixed number, the written equivalent decides
		Harness written = Harness.fresh(profile).load(GOV + t(":Alice :knows :g1") + t(":Alice :knows :g2")
			+ world(":g1", t(":a1 :v :one"), t(":Xa :knows :g2"), t(":Yb :knows :g1")) + world(":g2", t(":a2 :v :two"), t(":Yb :knows :g1")));
		assertTrue(Circles.count(written) > 0, "the written equivalent has circular counterparts");
		assertEquals(Circles.count(written), Circles.count(with), "the citation of g1 that g2 receives closes the circle as if g2 wrote it");
		assertEquals(counterpartsOf(written, ":g1").size() + counterpartsOf(written, ":g2").size(), counterpartsOf(with, ":g1").size() + counterpartsOf(with, ":g2").size(),
			"the same counterparts as the written equivalent");
		assertEquals(written.circles().size(), with.circles().size(), "the same messages");
		assertFalse(with.circles().isEmpty(), "and the messages say it");
		Circles.expectNoAbsoluteCircular(with);
		// the received citation goes with its cause
		with.remove(world(":S", t(":Yb :knows :g1")) + t(":S a dec:sharedWorld"));
		assertEquals(0, Circles.count(with));
		assertEquals(picture(without), picture(with), "and the answers are those of the dataset loaded without it");
	}

	/**
	 * A counterpart born from a received attribution receives (and, since 2026-12-05, gives as its types say, like the one born from a written one: see
	 * {@link #aRingOfFourBringsTheContentOfEveryWorldInEveryWorld} and {@code CircleStepsTest#ringOfThree_oneStepInsideThenCircular}). Here g2 receives from the shared world
	 * "Yb knows g1": g2 has a counterpart of g1 (epistemic by the attribution), which shows its own content and receives the shared world that g2 cites in its own context.
	 */
	@Test
	void aCounterpartBornFromAReceivedAttributionReceives() {
		String inside = t(":S2 a dec:sharedWorld") + world(":S2", t(":rule2 :v :shared2"));
		String received = GOV + t(":Alice :knows :g1") + t(":Alice :knows :g2") + t(":S a dec:sharedWorld") + inside
			+ world(":S", t(":rule :v :shared"), t(":Yb :knows :g1")) + world(":g1", t(":a1 :v :one")) + world(":g2", t(":a2 :v :two"), t(":S2 a dec:sharedWorld"));
		Harness h = Harness.fresh(Profile.IR).load(received);
		Set<String> inG2 = h.rows("SELECT ?w WHERE { GRAPH :g2 { :Yb :knows ?w } }");
		assertEquals(1, inG2.size(), "g2 holds the attribution it received, pointing to a counterpart: " + inG2);
		String name = "<" + inG2.iterator().next().replace("?w=", "") + ">";
		assertTrue(h.ask("ASK { GRAPH dec:counterparts { " + name + " dec:counterpartOf :g1 } }"));
		h.expectWorld(name, ":a1 :v :one", true).expectWorld(name, ":rule2 :v :shared2", true);
		h.expectWorld(":g2", ":rule2 :v :shared2", true).expectWorld(":g2", ":rule :v :shared", true);
	}

	/**
	 * A ring of four worlds that cite the next one: a world holds the content of the next, and the counterparts of the others that its received citations make are epistemic and
	 * give as the ones of written citations do, so every world holds the content of all the others. Until then "a circle that is cut stays
	 * cut": a world held the content of the next and not of the ones beyond.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void aRingOfFourBringsTheContentOfEveryWorldInEveryWorld(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Alice :knows :A")
			+ world(":A", t(":a1 :p :q"), t(":Xa :knows :B"))
			+ world(":B", t(":b1 :p :q"), t(":Yb :knows :C"))
			+ world(":C", t(":c1 :p :q"), t(":Zc :knows :D"))
			+ world(":D", t(":d1 :p :q"), t(":Wd :knows :A")));
		for (String world : new String[] { ":A", ":B", ":C", ":D" }) {
			for (String content : new String[] { ":a1 :p :q", ":b1 :p :q", ":c1 :p :q", ":d1 :p :q" }) {
				h.expectWorld(world, content, true);
			}
		}
		Circles.expectNoAbsoluteCircular(h);
	}
}
