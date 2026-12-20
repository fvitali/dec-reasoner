/*
 * SPDX-License-Identifier: MIT
 * CircleStepsTest.java - how far a chain of citations goes inside a group of worlds that cite each other.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Harness.worldRows;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The rule of the user followed along the chain of contexts with the chain query: the absolute worlds
 * are evaluated normally; the first citation of a world of the group is a normal counterpart (Harald cites Gazette:
 * GazetteFromHarald); the next citation of a world of the group, inside it, is a circular counterpart
 * (HaraldFromGazetteFromHarald): shown as declared, with no inference, no permeation in or out, no citation followed.
 * The counterparts are found through {@code dec:counterpartOf} and the chain query, never by their names. Plain tests
 * through SPARQL, with the RDFS profile.
 */
class CircleStepsTest {
	/** The chain from the reality: Alice's attribution, then the attribution inside the world it names, then the one inside the counterpart reached. */
	private static final String CHAIN = """
		?p1 a dec:cognitivePredicate . :Alice ?p1 ?w1 .
		GRAPH ?w1 { ?a2 ?p2 ?w2 } ?p2 a dec:cognitivePredicate .
		GRAPH ?w2 { ?a3 ?p3 ?w3 } ?p3 a dec:cognitivePredicate .
		""";

	/** A tight ceiling for the evaluation of nine worlds that all cite each other (it takes about 50 ms; a tenfold slowdown must fail). */
	private static final Duration TIGHT = Duration.ofMillis(400);

	/** The most that the time of a ring of 9 worlds may be over the one of a ring of 3, for a reasoner other than RDFS (measured ratios 2.2 to 2.6, so about twice the worst). */
	private static final long GROWTH = 5;

	/** The absolute ceiling for OWL Full at 9 worlds: three times the worst measure (393 ms in four runs, 2026-12-05). */
	private static final Duration CEILING_OWL_FULL = Duration.ofMillis(1200);

	/** Loads a small circle once, so that the first loading of Jena and of the reasoner is not counted in the timed evaluation. */
	@BeforeAll
	static void warmUp() {
		Circles.count(Harness.fresh(Profile.IR).load(everyoneCitesEveryone(3)));
	}

	/**
	 * The one name that the chain gives to a variable, which must be a counterpart of {@code stands}.
	 *
	 * @param h the dataset
	 * @param chain the chain of patterns
	 * @param variable the variable, without the question mark
	 * @param stands the world it must stand for, as SPARQL text
	 * @return the name in angle brackets, to use after {@code GRAPH}
	 */
	private static String reached(Harness h, String chain, String variable, String stands) {
		Set<String> names = h.rows("SELECT DISTINCT ?" + variable + " WHERE { " + chain + " GRAPH dec:counterparts { ?" + variable + " dec:counterpartOf " + stands + " } }");
		assertEquals(1, names.size(), "the chain reaches one counterpart of " + stands + ": " + names);
		return "<" + names.iterator().next().replace("?" + variable + "=", "") + ">";
	}

	/**
	 * Whether the counterpart name is qualified circular.
	 *
	 * @param h the dataset
	 * @param name the name in angle brackets
	 * @return the answer
	 */
	private static boolean circular(Harness h, String name) {
		return Circles.isCircular(h, name);
	}

	/**
	 * The text of a ring of {@code n} worlds {@code g1..gn} where each cites all the others, the reality citing {@code g1};
	 * world {@code i} declares {@code :s<i> :a :b}.
	 *
	 * @param n the number of worlds
	 * @return the TriG text
	 */
	private static String everyoneCitesEveryone(int n) {
		StringBuilder data = new StringBuilder(GOV + t(":Alice :knows :g1"));
		for (int i = 1; i <= n; i++) {
			String[] lines = new String[n];
			int k = 0;
			lines[k++] = t(":s" + i + " :a :b");
			for (int j = 1; j <= n; j++) {
				if (j != i) {
					lines[k++] = t(":X" + i + "x" + j + " :knows :g" + j);
				}
			}
			data.append(world(":g" + i, lines));
		}
		return data.toString();
	}

	/**
	 * (a) Harald and Gazette cite each other. The absolute worlds are normal; Gazette inside Harald is a normal counterpart,
	 * with its inference, whose content rises to Harald; Harald inside that is circular and verbatim: the declared
	 * triples, without the RDFS closure, nothing received, and nothing given to Gazette even with an epistemic predicate.
	 */
	@Test
	void haraldAndGazette_secondStepIsCircularAndVerbatim() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :Harald") + t(":Bob :believes :Gazette")
			+ world(":Harald", t(":hs :a :b"), t(":Cat rdfs:subClassOf :Animal"), t(":tom a :Cat"), t(":Ed :knows :Gazette"))
			+ world(":Gazette", t(":gs :a :b"), t(":Dog rdfs:subClassOf :Pet"), t(":rex a :Dog"), t(":Fay :knows :Harald")));
		assertEquals(worldRows("g", "Harald", "Gazette"), Circles.standFor(h));
		Circles.expectNoAbsoluteCircular(h);
		Circles.expectOnlyCounterparts(h);
		// the absolute worlds are evaluated normally
		h.expectWorld(":Harald", ":tom a :Animal", true).expectWorld(":Gazette", ":rex a :Pet", true);
		// the first step is a normal counterpart: evaluated, and its content rises to Harald (the link is epistemic)
		String gazette = reached(h, CHAIN, "w2", ":Gazette");
		assertFalse(circular(h, gazette), "GazetteFromHarald is a normal counterpart");
		h.expectWorld(gazette, ":gs :a :b", true).expectWorld(gazette, ":rex a :Pet", true);
		h.expectWorld(":Harald", ":gs :a :b", true).expectWorld(":Harald", ":rex a :Pet", true);
		// the second step is circular and verbatim
		String harald = reached(h, CHAIN, "w3", ":Harald");
		assertTrue(circular(h, harald), "HaraldFromGazetteFromHarald is circular");
		h.expectWorld(harald, ":hs :a :b", true).expectWorld(harald, ":tom a :Cat", true);
		h.expectWorld(harald, ":Cat rdfs:subClassOf :Animal", true).expectWorld(harald, ":Ed :knows :Gazette", true);
		h.expectWorld(harald, ":tom a :Animal", false);
		h.expectWorld(harald, ":gs :a :b", false);
		// with an epistemic predicate it gives nothing to the counterpart that cites it
		h.expectWorld(gazette, ":hs :a :b", false).expectWorld(gazette, ":tom a :Cat", false).expectWorld(gazette, ":tom a :Animal", false);
		assertTrue(h.ask("ASK { " + CHAIN + " GRAPH ?w2 { :Fay :knows ?w3 . ?w3 a dec:circularWorld } }"), "the citation of Harald inside GazetteFromHarald points to the circular counterpart, qualified in the graph of its container");
		assertEquals(2, h.circles().size(), "one message for each citation that gives a circular counterpart");
		h.assertNoInternalIdentifiers();
	}

	/**
	 * (b) Deleting the citation that closes a group gives the same dataset as never having loaded it: the same root view,
	 * the same worlds, the same counterparts with the same names and the same content, and the same messages. Three worlds
	 * in a ring with one citation outside it, and a world that cites itself.
	 */
	@Test
	void deletingWithCircles_isTheSameAsNeverHavingLoadedTheCitation() {
		String closing = world(":g3", t(":Eve :believes :g1"));
		// a shared world in g1, whose content the worlds that g1 cites receive there, so that they are not the graphs by themselves and have counterparts
		String ring = GOV + t(":Alice :knows :g1") + t(":Alice :believes :loop")
			+ world(":g1", t(":s1 :a :b"), t(":Bruno :knows :g2"), t(":Carl :believes :ext"), t(":sh a dec:sharedWorld")) + world(":sh", t(":rule :a :b"))
			+ world(":g2", t(":s2 :a :b"), t(":Dora :knows :g3"))
			+ world(":g3", t(":s3 :a :b"), t(":Cat rdfs:subClassOf :Animal"), t(":tom a :Cat"))
			+ world(":ext", t(":e :a :b"))
			+ world(":loop", t(":l :a :b"), t(":Fay :believes :loop"));
		Harness deleted = Harness.fresh(Profile.IR).load(ring + closing);
		assertTrue(Circles.count(deleted) > 0, "the ring is circular before the deletion");
		deleted.remove(closing).remove(world(":loop", t(":Fay :believes :loop")));
		Harness never = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1") + t(":Alice :believes :loop")
			+ world(":g1", t(":s1 :a :b"), t(":Bruno :knows :g2"), t(":Carl :believes :ext"), t(":sh a dec:sharedWorld")) + world(":sh", t(":rule :a :b"))
			+ world(":g2", t(":s2 :a :b"), t(":Dora :knows :g3"))
			+ world(":g3", t(":s3 :a :b"), t(":Cat rdfs:subClassOf :Animal"), t(":tom a :Cat"))
			+ world(":ext", t(":e :a :b"))
			+ world(":loop", t(":l :a :b")));
		assertEquals(0, Circles.count(deleted), "no circular counterpart is left");
		assertEquals(never.snapshot(), deleted.snapshot(), "same root view and same worlds");
		assertEquals(never.rows(Circles.COUNTERPARTS), deleted.rows(Circles.COUNTERPARTS), "same counterparts, with the same names");
		assertEquals(never.rows(Circles.COUNTERPART_CONTENTS), deleted.rows(Circles.COUNTERPART_CONTENTS), "same content in every counterpart");
		assertEquals(never.circles(), deleted.circles(), "same messages");
		assertFalse(never.rows(Circles.COUNTERPARTS).isEmpty(), "the comparison is not on an empty set");
	}

	/**
	 * (b, repeated) The same equivalence the other way: loading the closing citation again gives what a load from scratch
	 * gives, with the circular counterparts and their names.
	 */
	@Test
	void loadingTheClosingCitationAgain_isTheSameAsLoadingItAtOnce() {
		String closing = world(":g2", t(":Carl :knows :g1"));
		String start = GOV + t(":Alice :knows :g1") + world(":g1", t(":s1 :a :b"), t(":Bruno :knows :g2")) + world(":g2", t(":s2 :a :b"));
		Harness again = Harness.fresh(Profile.IR).load(start + closing);
		again.remove(closing).load(closing);
		Harness once = Harness.fresh(Profile.IR).load(start + closing);
		assertTrue(Circles.count(once) > 0);
		assertEquals(once.snapshot(), again.snapshot());
		assertEquals(once.rows(Circles.COUNTERPARTS), again.rows(Circles.COUNTERPARTS));
		assertEquals(once.rows(Circles.COUNTERPART_CONTENTS), again.rows(Circles.COUNTERPART_CONTENTS));
		assertEquals(once.circles(), again.circles());
	}

	/**
	 * (c) A group reached from outside: the reality cites {@code :h}, {@code :h} cites {@code :g1}, and {@code :g1} and
	 * {@code :g2} cite each other. {@code :h} is not circular and neither is anything of it. The counterpart of {@code :g1}
	 * in {@code :h} is the entry into the group, and is normal; below it a citation of {@code :g2} is the first step inside the
	 * group (normal, its content rises to {@code :h}); the citation of {@code :g1} below that is circular. As in the
	 * documented rule (reasoner/ARCHITETTURA.md: a world "entered from outside" is not reached from another world of the
	 * group, so a citation inside it is expanded normally).
	 */
	@Test
	void groupReachedFromOutside_theEntryIsNormalAndTheSecondCitationInsideIsCircular() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :h")
			+ world(":h", t(":h1 :a :b"), t(":Dora :knows :g1"))
			+ world(":g1", t(":s1 :a :b"), t(":Cat rdfs:subClassOf :Animal"), t(":tom a :Cat"), t(":Bruno :knows :g2"))
			+ world(":g2", t(":s2 :a :b"), t(":Carl :knows :g1")));
		// each step of the chain says which world it stands for: the content that rises into :h brings attributions of its own
		String toEntry = "?p1 a dec:cognitivePredicate . :Alice ?p1 ?w1 . GRAPH ?w1 { ?a2 ?p2 ?w2 } ?p2 a dec:cognitivePredicate . GRAPH dec:counterparts { ?w2 dec:counterpartOf :g1 } . ";
		String toStep = toEntry + "GRAPH ?w2 { ?a3 ?p3 ?w3 } ?p3 a dec:cognitivePredicate . GRAPH dec:counterparts { ?w3 dec:counterpartOf :g2 } . ";
		String toBack = toStep + "GRAPH ?w3 { ?a4 ?p4 ?w4 } ?p4 a dec:cognitivePredicate . GRAPH dec:counterparts { ?w4 dec:counterpartOf :g1 } . ";
		Circles.expectNoAbsoluteCircular(h);
		assertEquals(Set.of(), h.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf :h } }"), "nothing of :h is circular");
		String entry = reached(h, toEntry, "w2", ":g1");
		assertFalse(circular(h, entry), "the counterpart of :g1 in :h is normal");
		h.expectWorld(entry, ":tom a :Animal", true);
		String step = reached(h, toStep, "w3", ":g2");
		assertFalse(circular(h, step), "the first step inside the group is normal");
		h.expectWorld(step, ":s2 :a :b", true);
		String back = reached(h, toBack, "w4", ":g1");
		assertTrue(circular(h, back), "the next citation of a world of the group is circular");
		h.expectWorld(back, ":tom a :Cat", true).expectWorld(back, ":tom a :Animal", false).expectWorld(back, ":Bruno :knows :g2", true);
		h.expectWorld(":h", ":h1 :a :b", true).expectWorld(":h", ":s1 :a :b", true).expectWorld(":h", ":s2 :a :b", true);
		assertEquals(worldRows("g", "g1", "g2"), Circles.standFor(h));
	}

	/**
	 * (d) Nine worlds that all cite each other: it ends within a tight time, with 9 * 8 = 72 circular counterparts, one for each ordered pair of different
	 * worlds. Before the decision of 2026-11-29 ("a counterpart exists only if it differs from the graph; equal occurrences are the same counterpart") they were
	 * 9 * 9 * 8 = 648: a counterpart of the world itself at the first step and a separate one for each chain.
	 */
	@Test
	void nineWorldsCitingEachOther_endFastWith72CircularCounterparts() {
		long start = System.nanoTime();
		Harness h = Harness.fresh(Profile.IR).load(everyoneCitesEveryone(9));
		int circular = Circles.count(h);
		Set<String> stands = Circles.standFor(h);
		long elapsed = Duration.ofNanos(System.nanoTime() - start).toMillis();
		assertTrue(elapsed < TIGHT.toMillis(), "load and observation took " + elapsed + " ms");
		assertEquals(72, circular, "nine worlds, eight others cited by each, one circular counterpart for each ordered pair: occurrences with the same graph, type and permeation are one counterpart");
		assertEquals(worldRows("g", "g1", "g2", "g3", "g4", "g5", "g6", "g7", "g8", "g9"), stands);
		Circles.expectNoAbsoluteCircular(h);
		assertEquals(72, h.circles().size(), "one message for each of the 9 * 8 citations");
		assertEquals(h.circles().stream().distinct().count(), h.circles().size(), "no message twice");
		assertEquals(h.circles(), h.circles().stream().sorted().toList(), "in a fixed order");
	}

	/**
	 * (e) A ring of three worlds, A cites B, B cites C, C cites A: one step inside the group (B inside A) is normal and its
	 * content rises; the second (C inside that B) is circular and verbatim, and brings nothing up.
	 *
	 * <p>Updated on 2026-12-05 (which supersede PM-60-1 and PM-68-3 where they made a received citation not give): a counterpart that
	 * a world makes because it receives the citation gives as one made by a citation the world writes. A receives "Yb knows C" from B, so A has the counterpart of C,
	 * epistemic, and the content of C rises into A as if A had written the citation; the ring brings everything everywhere, as in the same data with every citation
	 * written in every world. Before, A held B's content and not C's ("a circle that was cut stays cut").
	 */
	@Test
	void ringOfThree_oneStepInsideThenCircular() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :A")
			+ world(":A", t(":a1 :p :q"), t(":Xa :knows :B"))
			+ world(":B", t(":b1 :p :q"), t(":Cat rdfs:subClassOf :Animal"), t(":tom a :Cat"), t(":Yb :knows :C"))
			+ world(":C", t(":c1 :p :q"), t(":Zc :knows :A")));
		Circles.expectNoAbsoluteCircular(h);
		assertEquals(worldRows("g", "A", "B", "C"), Circles.standFor(h), "each world is the target of a circular counterpart along some chain");
		String first = reached(h, CHAIN, "w2", ":B");
		assertFalse(circular(h, first), "B inside A is normal");
		h.expectWorld(first, ":b1 :p :q", true).expectWorld(first, ":tom a :Animal", true);
		// A also receives "Yb knows C" and "Zc knows A", so the chain from A reaches other counterparts of C: the one that this B cites is the one that is asked for
		String second = reached(h, CHAIN + " FILTER (?w2 = " + first + ")", "w3", ":C");
		assertTrue(circular(h, second), "C inside that B is circular");
		h.expectWorld(second, ":c1 :p :q", true).expectWorld(second, ":Zc :knows :A", true);
		// what the counterparts of the received citations bring up is there, as for the written ones: A holds the content of B and of C; the circular C inside the B of A
		// brings nothing up into that B
		h.expectWorld(":A", ":b1 :p :q", true).expectWorld(":A", ":c1 :p :q", true);
		h.expectWorld(first, ":c1 :p :q", false).expectRoot(":b1 :p :q", true);
		// the reality receives "Yb knows C" from A and reads it as written, so C is one of its own epistemic worlds
		h.expectRoot(":Yb :knows :C", true).expectRoot(":C a dec:epistemicWorld", true).expectRoot(":c1 :p :q", true);
		h.expectWorld(":B", ":c1 :p :q", true).expectWorld(":B", ":a1 :p :q", true);
		h.expectWorld(":C", ":a1 :p :q", true).expectWorld(":C", ":b1 :p :q", true);
		assertEquals(3, h.circles().size());
	}

	/**
	 * A world cited from inside two different groups stays out of the way: the messages and the counts do not depend on the
	 * order in which the worlds are loaded (a ring of three, loaded in every order of its worlds).
	 */
	@Test
	void theLoadingOrderDoesNotChangeTheCircularCounterparts() {
		List<String> parts = List.of(world(":A", t(":a1 :p :q"), t(":Xa :knows :B")), world(":B", t(":b1 :p :q"), t(":Yb :knows :C")),
			world(":C", t(":c1 :p :q"), t(":Zc :knows :A")), GOV + t(":Alice :knows :A"));
		Harness reference = Harness.fresh(Profile.IR).load(String.join("", parts));
		Map<String, Set<String>> snapshot = reference.snapshot();
		for (int shift = 1; shift < parts.size(); shift++) {
			Harness h = Harness.fresh(Profile.IR);
			for (int i = 0; i < parts.size(); i++) {
				h.load(parts.get((i + shift) % parts.size()));
			}
			assertEquals(snapshot, h.snapshot(), "shift " + shift);
			assertEquals(reference.rows(Circles.COUNTERPARTS), h.rows(Circles.COUNTERPARTS), "shift " + shift);
			assertEquals(reference.circles(), h.circles(), "shift " + shift);
		}
	}

	// ---- the same rules with the other base reasoners: the circles do not depend on the reasoner

	/** A dataset with the base reasoner chosen as Fuseki does through {@code dec:baseReasoner}. */
	private static Harness open(BaseReasoner reasoner, String trig) {
		return Harness.withReasoner(Profile.IO, reasoner.direct(), reasoner.name()).load(trig);
	}

	/**
	 * (a, by reasoner) Harald and Gazette: the second step is circular and verbatim, so with OWL Full no closure of the OWL rules is added to it either.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_FULL" })
	void haraldAndGazette_secondStepIsCircularAndVerbatimWithEveryReasoner(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":Alice :believes :Harald") + t(":Bob :believes :Gazette")
			+ world(":Harald", t(":hs :a :b"), t(":Cat rdfs:subClassOf :Animal"), t(":tom a :Cat"), t(":Ed :knows :Gazette"))
			+ world(":Gazette", t(":gs :a :b"), t(":Dog rdfs:subClassOf :Pet"), t(":rex a :Dog"), t(":Fay :knows :Harald")));
		assertEquals(worldRows("g", "Harald", "Gazette"), Circles.standFor(h));
		Circles.expectNoAbsoluteCircular(h);
		h.expectWorld(":Harald", ":tom a :Animal", true).expectWorld(":Gazette", ":rex a :Pet", true);
		String gazette = reached(h, CHAIN, "w2", ":Gazette");
		assertFalse(circular(h, gazette), "GazetteFromHarald is a normal counterpart");
		h.expectWorld(gazette, ":rex a :Pet", true).expectWorld(":Harald", ":rex a :Pet", true);
		String harald = reached(h, CHAIN, "w3", ":Harald");
		assertTrue(circular(h, harald), "HaraldFromGazetteFromHarald is circular");
		h.expectWorld(harald, ":tom a :Cat", true).expectWorld(harald, ":Ed :knows :Gazette", true);
		h.expectWorld(harald, ":tom a :Animal", false).expectWorld(harald, ":gs :a :b", false);
		h.expectWorld(gazette, ":hs :a :b", false).expectWorld(gazette, ":tom a :Animal", false);
		assertEquals(2, h.circles().size(), "one message for each citation that gives a circular counterpart");
		h.assertNoInternalIdentifiers();
	}

	/** (e, by reasoner) The ring of three, with the same expectations as the RDFS case above (received citations count as written). */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_FULL" })
	void ringOfThree_oneStepInsideThenCircularWithEveryReasoner(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":Alice :knows :A")
			+ world(":A", t(":a1 :p :q"), t(":Xa :knows :B"))
			+ world(":B", t(":b1 :p :q"), t(":Cat rdfs:subClassOf :Animal"), t(":tom a :Cat"), t(":Yb :knows :C"))
			+ world(":C", t(":c1 :p :q"), t(":Zc :knows :A")));
		Circles.expectNoAbsoluteCircular(h);
		assertEquals(worldRows("g", "A", "B", "C"), Circles.standFor(h));
		String first = reached(h, CHAIN, "w2", ":B");
		assertFalse(circular(h, first), "B inside A is normal");
		h.expectWorld(first, ":b1 :p :q", true).expectWorld(first, ":tom a :Animal", true);
		String second = reached(h, CHAIN + " FILTER (?w2 = " + first + ")", "w3", ":C");
		assertTrue(circular(h, second), "C inside that B is circular");
		h.expectWorld(second, ":c1 :p :q", true).expectWorld(second, ":Zc :knows :A", true);
		h.expectWorld(":A", ":b1 :p :q", true).expectWorld(":A", ":c1 :p :q", true);
		h.expectWorld(first, ":c1 :p :q", false).expectRoot(":b1 :p :q", true);
		h.expectRoot(":Yb :knows :C", true).expectRoot(":C a dec:epistemicWorld", true).expectRoot(":c1 :p :q", true);
		assertEquals(3, h.circles().size());
	}

	/** (d, by reasoner) The time of loading and observing a ring of {@code n} worlds, the best of three runs after a warm-up, in milliseconds. */
	private static long bestTime(BaseReasoner reasoner, int n) {
		open(reasoner, everyoneCitesEveryone(n));
		long best = Long.MAX_VALUE;
		for (int run = 0; run < 3; run++) {
			long start = System.nanoTime();
			Circles.count(open(reasoner, everyoneCitesEveryone(n)));
			best = Math.min(best, Duration.ofNanos(System.nanoTime() - start).toMillis());
		}
		return best;
	}

	/** (d, by reasoner) With RDFS the absolute ceiling of the first test stays: nine worlds that all cite each other, 72 circular counterparts, in less than {@link #TIGHT}. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS" })
	void nineWorldsCitingEachOther_endFastWith72CircularCounterpartsWithRdfs(BaseReasoner reasoner) {
		long elapsed = bestTime(reasoner, 9);
		assertTrue(elapsed < TIGHT.toMillis(), reasoner + ": load and observation took " + elapsed + " ms");
		Harness h = open(reasoner, everyoneCitesEveryone(9));
		assertEquals(72, Circles.count(h));
		assertEquals(worldRows("g", "g1", "g2", "g3", "g4", "g5", "g6", "g7", "g8", "g9"), Circles.standFor(h));
		assertEquals(72, h.circles().size(), "one message for each of the 9 * 8 citations");
	}

	/**
	 * (d, by reasoner) The cost of a circle does not depend on the number of paths (invariant): what counts is the growth, not the absolute time of Jena OWL Full, which is slower
	 * by itself. Rings of 3, 5 and 9 worlds: the time at 9 is at most {@link #GROWTH} times the time at 3 (with the paths growing exponentially it would be enormous), and
	 * stays under an absolute ceiling for the reasoner. Measures of 2026-12-05 (best of three after a warm-up): OWL_FULL, ms for 3, 5 and 9 worlds in four runs: 150-181, 207-251, 347-393 (ratio 9/3 between 2.2 and 2.6); RDFS at 9 worlds: 25-45.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "OWL_FULL" })
	void nineWorldsCitingEachOther_theCostGrowsLittleWithTheRingWithTheOtherReasoners(BaseReasoner reasoner) {
		long three = bestTime(reasoner, 3);
		bestTime(reasoner, 5);
		long nine = bestTime(reasoner, 9);
		assertTrue(nine <= GROWTH * Math.max(three, 1), reasoner + ": 9 worlds took " + nine + " ms, 3 worlds " + three + " ms: more than " + GROWTH + " times");
		assertTrue(nine < CEILING_OWL_FULL.toMillis(), reasoner + ": nine worlds took " + nine + " ms");
		Harness h = open(reasoner, everyoneCitesEveryone(9));
		assertEquals(72, Circles.count(h));
		assertEquals(72, h.circles().size(), "one message for each of the 9 * 8 citations");
	}
}
