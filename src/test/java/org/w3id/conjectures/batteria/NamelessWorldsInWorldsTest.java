/*
 * SPDX-License-Identifier: MIT
 * NamelessWorldsInWorldsTest.java - rdf-star and reification as worlds inside the worlds: citations with counterparts and circles.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Harness.COUNTERPART_NAMESPACE;

import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Decision of the user: a world without a name, written in rdf-star or as a reification, is a world with a
 * name that is not published, and it can have a counterpart. Cited inside another world, in a graph with a name or in a world
 * without a name, it is a citation like the ones between the graphs with a name: an independent counterpart for each context,
 * with an opaque stable name, {@code dec:counterpartOf} the form it is cited with, never in the lists of the graphs; the
 * attribution inside the world points to it, direct or reverse; and the circles are recognised across it (rule PM-60-1: one
 * step inside the group is normal, the second is a circular counterpart). Plain tests through SPARQL on the public interface,
 * with the RDFS profile.
 */
class NamelessWorldsInWorldsTest {
	private static final String CANE = ":x a :Cane";
	private static final String RULE = ":Cane rdfs:subClassOf :Animale";

	/** The counterpart names of the answers. */
	private static Set<String> counterparts(Harness h) {
		return h.rows("SELECT DISTINCT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }");
	}

	/** The rows that are not counterpart names, for the lists of the graphs. */
	private static Set<String> listedGraphs(Harness h) {
		return h.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }");
	}

	// ---- triple terms in a graph with a name

	/**
	 * A triple term cited by a governing statement inside a world is a world: the attribution points to its counterpart, which is
	 * a doxastic world holding the cited statement and inferring from it, and the default graph says which form it stands for.
	 */
	@Test
	void aTripleTermInAWorldIsACounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":w :p :o"), t(":Carla :believes << " + CANE + " >>"),
			t(":Carla :believes << " + RULE + " >>")));
		String cp = h.counterpartCitedIn(":W", ":Carla :believes");
		assertTrue(cp.startsWith(COUNTERPART_NAMESPACE), cp);
		assertFalse(h.inWorld(":W", ":Carla :believes << " + CANE + " >>"), "the form is replaced by the counterpart inside the world");
		assertTrue(h.askRoot("GRAPH dec:counterparts { <" + cp + "> dec:counterpartOf << " + CANE + " >> }"), "the default graph says which form it is");
		assertTrue(h.askRoot("GRAPH dec:counterparts { <" + cp + "> dec:counterpartOf << " + RULE + " >> }"), "the contents cited with the same actor and predicate are one world");
		assertTrue(h.askGraph(":W", "<" + cp + "> a dec:doxasticWorld"), "its type in W is in the graph of W (decision of 2026-11-29)");
		assertFalse(h.askRoot("<" + cp + "> a ?t"), "and not in the default graph");
		assertTrue(h.askGraph("<" + cp + ">", CANE), "the counterpart holds what it was cited with");
		assertTrue(h.askGraph("<" + cp + ">", ":x a :Animale"), "and it infers from it (RDFS)");
		assertFalse(h.inWorld(":W", ":x a :Animale"), "a doxastic counterpart gives nothing to the world that cites it");
		assertFalse(h.inRoot(":x a :Animale"), "nor to the reality");
		assertFalse(h.inRoot(CANE));
		h.assertNoInternalIdentifiers();
	}

	/** The counterparts of a world without a name are not graphs: the lists of the graphs hold the named worlds only. */
	@Test
	void theyAreNeverInTheListsOfTheGraphs() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":Carla :believes << " + CANE + " >>")));
		assertEquals(Set.of("?g=urn:example:W"), listedGraphs(h));
		assertEquals(1, counterparts(h).size());
		String cp = h.counterpartCitedIn(":W", ":Carla :believes");
		assertTrue(h.askRoot("GRAPH dec:counterparts { <" + cp + "> dec:counterpartOf ?form } FILTER (isTRIPLE(?form))"));
	}

	/**
	 * A counterpart is independent for each context: the same form cited in two worlds gives two names and two contents. W is a belief of Alice, so what it declares
	 * (the shared world S) is valid in W and nowhere else: V does not receive it. If Alice knew W the declaration would reach the reality, and a shared world of the reality
	 * is valid in every world below it: see {@link #aSharedWorldThatReachesTheRealityIsInEveryContext}.
	 */
	@Test
	void theSameFormInTwoContextsGivesTwoIndependentCounterparts() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :W") + t(":Bruno :knows :V")
			+ world(":W", t(":Carla :believes << " + CANE + " >>"), t(":S a dec:sharedWorld"))
			+ world(":V", t(":Carla :believes << " + CANE + " >>"))
			+ world(":S", t(RULE)));
		String inW = h.counterpartCitedIn(":W", ":Carla :believes");
		String inV = h.counterpartCitedIn(":V", ":Carla :believes");
		assertNotEquals(inW, inV);
		assertTrue(h.askRoot("GRAPH dec:counterparts { <" + inW + "> dec:counterpartOf << " + CANE + " >> . <" + inV + "> dec:counterpartOf << " + CANE + " >> }"));
		assertTrue(h.askGraph("<" + inW + ">", ":x a :Animale"), "in W a belief receives the shared world of W");
		assertFalse(h.askGraph("<" + inV + ">", ":x a :Animale"), "in V it does not: each counterpart starts from the declared content");
		assertFalse(h.askGraph("<" + inV + ">", RULE));
	}

	/**
	 * Decision PM-7-387-1 (a shared world is the curator's way to write once what every non verbatim world holds): when the declaration of the shared world is given to the
	 * reality (W is known by Alice), the shared world is the reality's and its statements are valid in every world below it, so also in the counterpart of V. Before the
	 * decision of 2026-12-05 this case was the one of {@link #theSameFormInTwoContextsGivesTwoIndependentCounterparts} with a different expectation.
	 */
	@Test
	void aSharedWorldThatReachesTheRealityIsInEveryContext() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":Bruno :knows :V")
			+ world(":W", t(":Carla :believes << " + CANE + " >>"), t(":S a dec:sharedWorld"))
			+ world(":V", t(":Carla :believes << " + CANE + " >>"))
			+ world(":S", t(RULE)));
		String inW = h.counterpartCitedIn(":W", ":Carla :believes");
		String inV = h.counterpartCitedIn(":V", ":Carla :believes");
		assertNotEquals(inW, inV);
		assertTrue(h.askRoot(":S a dec:sharedWorld"), "the declaration of an epistemic world is the reality's");
		assertTrue(h.askGraph("<" + inW + ">", ":x a :Animale"));
		assertTrue(h.askGraph("<" + inV + ">", ":x a :Animale"), "the shared world of the reality is valid in every world below it");
	}

	/** The name is a function of the declared data: the order of loading does not change it. */
	@Test
	void theNameIsStableWhateverTheOrderOfLoading() {
		String citing = t(":Alice :knows :W");
		String inside = world(":W", t(":Carla :believes << " + CANE + " >>"), t(":Carla :believes << " + RULE + " >>"));
		Harness first = Harness.fresh(Profile.IR).load(GOV).load(citing).load(inside);
		Harness second = Harness.fresh(Profile.IR).load(citing + inside).load(GOV);
		Harness third = Harness.fresh(Profile.IR).load(inside).load(GOV).load(citing);
		assertEquals(counterparts(first), counterparts(second));
		assertEquals(counterparts(first), counterparts(third));
		assertEquals(first.rows("SELECT ?c ?s ?p ?o WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?f } . GRAPH ?c { ?s ?p ?o } FILTER (STRSTARTS(STR(?p), 'urn:example:')) }"),
			second.rows("SELECT ?c ?s ?p ?o WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?f } . GRAPH ?c { ?s ?p ?o } FILTER (STRSTARTS(STR(?p), 'urn:example:')) }"));
	}

	/** A world without a name cited inside a world without a name: the chain of counterparts is reached one attribution at a time. */
	@Test
	void aTripleTermInsideATripleTermIsACounterpartOfTheOuterOne() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << :Bruno :knows << " + CANE + " >> >>"));
		assertEquals(1, counterparts(h).size(), "the outer world has no name: only the one inside it is a counterpart");
		String inner = counterparts(h).iterator().next().replace("?c=", "");
		assertTrue(h.askRoot("GRAPH dec:counterparts { <" + inner + "> dec:counterpartOf << " + CANE + " >> } . <" + inner + "> a dec:epistemicWorld"));
		assertTrue(h.askGraph("<" + inner + ">", CANE));
		assertFalse(h.inRoot(CANE), "Alice only believes it: nothing reaches the reality");
		h.assertNoInternalIdentifiers();
	}

	/** Inside a world without a name, the content that the counterpart inside gives goes up through the epistemic worlds to the reality. */
	@Test
	void whatTheEpistemicCounterpartsKnowReachesTheReality() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows << :Bruno :knows << " + CANE + " >> >>"));
		assertTrue(h.inRoot(CANE), "Alice knows that Bruno knows it, so it is true");
		Harness doxastic = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows << :Bruno :believes << " + CANE + " >> >>"));
		assertFalse(doxastic.inRoot(CANE), "a belief of Bruno is not knowledge");
	}

	// ---- reifications

	/** A reification described in a world, and cited in it, is a counterpart like a triple term, with the node as its form. */
	@Test
	void aReificationInAWorldIsACounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":Carla :believes :r"), t(":r a rdf:Statement"), t(":r rdf:subject :x"),
			t(":r rdf:predicate rdf:type"), t(":r rdf:object :Cane")));
		String cp = h.counterpartCitedIn(":W", ":Carla :believes");
		assertFalse(h.inWorld(":W", ":Carla :believes :r"), "the node is replaced by the counterpart inside the world");
		assertTrue(h.askRoot("GRAPH dec:counterparts { <" + cp + "> dec:counterpartOf :r }"), "the form is the node of the reification");
		assertTrue(h.askGraph(":W", "<" + cp + "> a dec:doxasticWorld"));
		assertTrue(h.askGraph("<" + cp + ">", CANE));
		assertTrue(h.inWorld(":W", ":r rdf:subject :x"), "the description of the reification stays where it is described");
		assertFalse(h.inRoot(CANE));
		assertEquals(Set.of("?g=urn:example:W"), listedGraphs(h));
		h.assertNoInternalIdentifiers();
	}

	/** A reification is read in the graph that describes it: the same node, described in the reality only, is a plain name inside a world. */
	@Test
	void aReificationIsReadWhereItIsDescribed() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":r a rdf:Statement") + t(":r rdf:subject :x") + t(":r rdf:predicate rdf:type")
			+ t(":r rdf:object :Cane") + world(":W", t(":Carla :believes :r")));
		// the node names an empty world, which the reality holds as a world too (W knows it, so its citation is the reality's): the occurrence inside W is empty as
		// the graph is, so it is the graph itself, no counterpart
		String cp = h.citedIn(":W", ":Carla :believes");
		assertEquals("urn:example:r", cp);
		assertFalse(h.askRoot("GRAPH dec:counterparts { ?c dec:counterpartOf :r }"));
		assertFalse(h.askGraph("<" + cp + ">", CANE), "the node names an empty world: its description is not in W");
	}

	/** The two forms in the same world, cited with the same actor and predicate, are one counterpart (as in the reality). */
	@Test
	void theTwoFormsInOneWorldAreOneCounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":Carla :believes << " + CANE + " >>"), t(":Carla :believes :r"),
			t(":r rdf:subject :Cane"), t(":r rdf:predicate rdfs:subClassOf"), t(":r rdf:object :Animale")));
		String cp = h.counterpartCitedIn(":W", ":Carla :believes");
		assertTrue(h.askGraph("<" + cp + ">", ":x a :Animale"), "the inference goes across the two contents");
		assertTrue(h.askRoot("GRAPH dec:counterparts { <" + cp + "> dec:counterpartOf << " + CANE + " >> . <" + cp + "> dec:counterpartOf :r }"));
	}

	// ---- reverse predicates

	/** A reverse predicate cites the world with the form as the subject: the same as the direct one with subject and object exchanged. */
	@Test
	void aReversePredicateIsTheSameAsTheDirectOne() {
		String reverse = t(":isBelievedBy a dec:doxasticReversePredicate");
		Harness direct = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":Carla :believes << " + CANE + " >>"), t(":Carla :believes << " + RULE + " >>")));
		Harness inverse = Harness.fresh(Profile.IR).load(reverse + t(":knows a dec:epistemicPredicate") + t(":Alice :knows :W")
			+ world(":W", t("<< " + CANE + " >> :isBelievedBy :Carla"), t("<< " + RULE + " >> :isBelievedBy :Carla")));
		String dcp = direct.counterpartCitedIn(":W", ":Carla :believes");
		String icp = inverse.rows("SELECT ?c WHERE { GRAPH :W { ?c :isBelievedBy :Carla } FILTER (STRSTARTS(STR(?c), \"" + COUNTERPART_NAMESPACE + "\")) }")
			.iterator().next().replace("?c=", "");
		assertEquals(direct.rows("SELECT ?f WHERE { GRAPH dec:counterparts { <" + dcp + "> dec:counterpartOf ?f } }"), inverse.rows("SELECT ?f WHERE { GRAPH dec:counterparts { <" + icp + "> dec:counterpartOf ?f } }"));
		assertEquals(direct.rows("SELECT ?s ?p ?o WHERE { GRAPH <" + dcp + "> { ?s ?p ?o } FILTER (STRSTARTS(STR(?p), 'urn:example:') || ?p = rdf:type) }"),
			inverse.rows("SELECT ?s ?p ?o WHERE { GRAPH <" + icp + "> { ?s ?p ?o } FILTER (STRSTARTS(STR(?p), 'urn:example:') || ?p = rdf:type) }"));
		assertTrue(inverse.askGraph(":W", "<" + icp + "> a dec:doxasticWorld"));
		assertFalse(inverse.inWorld(":W", "<< " + CANE + " >> :isBelievedBy :Carla"));
	}

	/** A reification cited with a reverse predicate inside a world is a counterpart with the node as its form, as the direct one. */
	@Test
	void aReificationCitedByAReversePredicateInAWorldIsACounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(t(":isBelievedBy a dec:doxasticReversePredicate") + t(":knows a dec:epistemicPredicate") + t(":Alice :knows :W")
			+ world(":W", t(":r :isBelievedBy :Carla"), t(":r a rdf:Statement"), t(":r rdf:subject :x"), t(":r rdf:predicate rdf:type"), t(":r rdf:object :Cane")));
		String cp = h.rows("SELECT ?c WHERE { GRAPH :W { ?c :isBelievedBy :Carla } FILTER (STRSTARTS(STR(?c), \"" + COUNTERPART_NAMESPACE + "\")) }")
			.iterator().next().replace("?c=", "");
		assertFalse(h.inWorld(":W", ":r :isBelievedBy :Carla"), "the node is replaced by the counterpart inside the world");
		assertTrue(h.askRoot("GRAPH dec:counterparts { <" + cp + "> dec:counterpartOf :r }"));
		assertTrue(h.askGraph(":W", "<" + cp + "> a dec:doxasticWorld"));
		assertTrue(h.askGraph("<" + cp + ">", CANE));
		assertEquals(Set.of("?g=urn:example:W"), listedGraphs(h));
	}

	/** A reverse predicate that is not declared cites nothing: the triple term is plain content, with no counterpart. */
	@Test
	void aReversePredicateThatIsNotDeclaredMakesNoCounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t("<< " + CANE + " >> :isBelievedBy :Carla")));
		assertEquals(Set.of(), counterparts(h));
		assertTrue(h.inWorld(":W", "<< " + CANE + " >> :isBelievedBy :Carla"), "it stays content of the world");
	}

	/** An undeclared direct predicate makes no counterpart either. */
	@Test
	void aPredicateThatIsNotDeclaredMakesNoCounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":Carla :thinks << " + CANE + " >>")));
		assertEquals(Set.of(), counterparts(h));
		assertTrue(h.inWorld(":W", ":Carla :thinks << " + CANE + " >>"));
	}

	/** In the reality a world without a name stays in its form and has no counterpart (the counterpart is of the contexts inside a world). */
	@Test
	void inTheRealityAWorldWithoutANameHasNoCounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << " + CANE + " >>") + t(":Bruno :believes :r") + t(":r rdf:subject :x")
			+ t(":r rdf:predicate rdf:type") + t(":r rdf:object :Cane"));
		assertEquals(Set.of(), counterparts(h));
		assertTrue(h.inRoot(":Alice :believes << " + CANE + " >>"), "the form stays as written");
		assertTrue(h.inRoot(":Bruno :believes :r"));
	}

	// ---- circles

	/**
	 * Reifications that cite each other: r1 says that A knows r2, r2 that B knows r1. The group is r1 and r2, there is no named
	 * graph in it, and the construction ends: one step inside the group is normal, the second is circular. The reality cites r1 only,
	 * so r1 is its world and r2 is the counterpart inside it; r2, epistemic, gives to r1 the citation it holds, "B knows r1", and a
	 * world that cites itself is the graph itself: it is blocked, it is no counterpart and no circle (a
	 * received citation counts as a written one, and written in r1 it is a citation of itself). The only counterpart that re-enters
	 * the group is r1 inside r2: two counterparts, one of them circular. The same data with two named graphs gives four, two of
	 * them circular, because both graphs are worlds of the reality: here r2 is not, nothing in the reality cites it. Before
	 * E07-T022d the received citation made a circular counterpart of r1 in r1, and a second one of r2.
	 */
	@Test
	void aCircleOfReificationsEnds() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":X :believes :r1") + t(":r1 rdf:subject :A") + t(":r1 rdf:predicate :knows") + t(":r1 rdf:object :r2")
			+ t(":r2 rdf:subject :B") + t(":r2 rdf:predicate :knows") + t(":r2 rdf:object :r1"));
		Set<String> circular = h.rows("SELECT ?f WHERE { " + Circles.CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf ?f } }");
		assertEquals(Set.of("?f=urn:example:r1"), circular, "the second step into the group is circular, and it is a counterpart");
		Circles.expectNoAbsoluteCircular(h);
		Circles.expectOnlyCounterparts(h);
		assertEquals(Set.of("?f=urn:example:r1", "?f=urn:example:r2"), h.rows("SELECT ?f WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?f } }"));
		assertEquals(2, counterparts(h).size());
		assertEquals(2, h.circles().size());
		h.assertNoInternalIdentifiers();
	}

	/**
	 * A reification that cites itself is the world itself citing itself: the citation is always blocked, it gives no inference and
	 * leaves no counterpart and no circle (for the graphs with a name: {@code CircleBlockTest}). It is only not followed
	 * again, and the diagnosis says so. Before E07-T022d it was a circular counterpart.
	 */
	@Test
	void aReificationThatCitesItselfEnds() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":X :believes :r") + t(":r rdf:subject :A") + t(":r rdf:predicate :knows") + t(":r rdf:object :r"));
		assertEquals(Set.of(), h.rows("SELECT ?f WHERE { " + Circles.CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf ?f } }"));
		assertEquals(Set.of(), counterparts(h), "the world that cites itself is the world, no counterpart");
		assertTrue(h.inRoot(":X :believes :r"));
		assertEquals(1, h.circles().size());
		assertTrue(h.circles().get(0).contains("is the graph itself, not followed again"), h.circles().toString());
		h.assertNoInternalIdentifiers();
	}

	/**
	 * The group passes through a world without a name inside a graph: g1 holds a triple term whose content cites g2, g2 holds one
	 * that cites g1. The graphs are absolute and are never circular; the second step into the group is.
	 */
	@Test
	void aCircleThroughTripleTermsInsideTheGraphs() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1")
			+ world(":g1", t(":a :p :b"), t(":Carla :believes << :Dora :knows :g2 >>"))
			+ world(":g2", t(":c :p :d"), t(":Erik :believes << :Fabia :knows :g1 >>")));
		assertFalse(h.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " }").isEmpty(), "the group is recognised across the worlds without a name");
		Circles.expectNoAbsoluteCircular(h);
		Circles.expectOnlyCounterparts(h);
		h.expectWorld(":g1", ":a :p :b", true);
		h.expectWorld(":g2", ":c :p :d", true);
		h.assertNoInternalIdentifiers();
		// the same data with the worlds without a name made of names: the same graphs are in the circle
		Set<String> named = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1")
			+ world(":g1", t(":a :p :b"), t(":Dora :knows :g2")) + world(":g2", t(":c :p :d"), t(":Fabia :knows :g1")))
			.rows("SELECT DISTINCT ?g WHERE { " + Circles.CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }");
		Set<String> unnamed = h.rows("SELECT DISTINCT ?g WHERE { " + Circles.CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf ?g } FILTER (isIRI(?g)) }");
		assertEquals(named, unnamed, "the circular counterparts of graphs with a name are the same with or without the worlds without a name between them");
	}

	/** The circle of the triple terms holds with the reverse predicate as well: the form is the subject of the citation. */
	@Test
	void aCircleThroughReverseCitationsInsideTheGraphs() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":isBelievedBy a dec:doxasticReversePredicate") + t(":Alice :knows :g1")
			+ world(":g1", t(":a :p :b"), t("<< :Dora :knows :g2 >> :isBelievedBy :Carla"))
			+ world(":g2", t(":c :p :d"), t("<< :Fabia :knows :g1 >> :isBelievedBy :Erik")));
		assertFalse(h.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " }").isEmpty(), "the group is recognised through the reverse citations");
		Circles.expectNoAbsoluteCircular(h);
		Circles.expectOnlyCounterparts(h);
		h.expectWorld(":g1", ":a :p :b", true);
		h.assertNoInternalIdentifiers();
	}

	/** The same with the worlds without a name written as reifications. */
	@Test
	void aCircleThroughReificationsInsideTheGraphs() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1")
			+ world(":g1", t(":a :p :b"), t(":Carla :believes :q1"), t(":q1 rdf:subject :Dora"), t(":q1 rdf:predicate :knows"), t(":q1 rdf:object :g2"))
			+ world(":g2", t(":c :p :d"), t(":Erik :believes :q2"), t(":q2 rdf:subject :Fabia"), t(":q2 rdf:predicate :knows"), t(":q2 rdf:object :g1")));
		assertFalse(h.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " }").isEmpty());
		Circles.expectNoAbsoluteCircular(h);
		h.assertNoInternalIdentifiers();
	}

	/**
	 * Finite nestings are not circles: the same actor and predicate at two levels of triple terms are two worlds, and no
	 * counterpart is circular.
	 */
	@Test
	void aFiniteNestingWithTheSameActorAndPredicateIsNotACircle() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Dora :knows << :Dora :knows << " + CANE + " >> >>"));
		assertEquals(Set.of(), h.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " }"));
		assertEquals(1, counterparts(h).size());
		assertTrue(h.inRoot(CANE), "Dora knows that she knows it");
		Harness named = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1") + world(":g1", t(":Dora :believes << :Dora :believes << " + CANE + " >> >>")));
		assertEquals(Set.of(), named.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " }"));
		// 2, not the 3 that the tree makes: the epistemic g1 gives its citation to the reality, which reads it as written and holds the two forms as worlds of its own (the outer
		// one, which is a world of the reality's context and no counterpart, and the one inside it). That one and the world inside the outer form in g1 are the same
		// content, type and permeation (nothing is received in either), so they are one counterpart with one name; the outer form
		// in g1 is the second counterpart, a world without a name being always a counterpart
		assertEquals(2, counterparts(named).size(), "the world of the outer form in g1, and the one inside it, which the reality's reading of the form has too");
	}

	/** Worlds that cite each other through worlds without a name: one message per circle in the diagnosis, and no circular world is absolute. */
	@Test
	void theCirclesAreDiagnosed() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1")
			+ world(":g1", t(":Carla :believes << :Dora :knows :g2 >>")) + world(":g2", t(":Erik :believes << :Fabia :knows :g1 >>")));
		assertFalse(h.circles().isEmpty());
		assertEquals(new TreeSet<>(h.circles()).size(), h.circles().size(), "one message for each distinct citation");
	}

	// ---- cost

	/** Every graph cites every other one through a world without a name, as a triple term or as a reification. */
	private static String everyoneCitesEveryoneThroughUnnamedWorlds(int graphs, boolean reified, boolean alsoByName) {
		StringBuilder data = new StringBuilder(GOV);
		for (int i = 1; i <= graphs; i++) {
			data.append(t(":Alice :knows :g" + i));
		}
		for (int i = 1; i <= graphs; i++) {
			StringBuilder inside = new StringBuilder(t(":a" + i + " :p :b"));
			for (int j = 1; j <= graphs; j++) {
				if (j == i) {
					continue;
				}
				if (reified) {
					String node = ":q" + i + "x" + j;
					inside.append(t(":C" + i + "x" + j + " :believes " + node)).append(t(node + " rdf:subject :D")).append(t(node + " rdf:predicate :knows"))
						.append(t(node + " rdf:object :g" + j));
				} else {
					inside.append(t(":C" + i + "x" + j + " :believes << :D :knows :g" + j + " >>"));
				}
				if (alsoByName) {
					inside.append(t(":E" + j + " :believes :g" + j));
				}
			}
			data.append(world(":g" + i, inside.toString()));
		}
		return data.toString();
	}

	/**
	 * Nine graphs that cite each other through worlds without a name end within a tight time, with a polynomial number of
	 * counterparts: the world without a name in a graph is the one step inside the group, so the graph it cites is circular
	 * (9 + 9 * 8 counterparts: nine worlds without a name, each the same in every graph that cites it, and 72 circular ones); with the citations by name as well the count is the one of the graphs
	 * that cite each other plus these (at most the cube of the graphs). Triple terms and reifications give the same: the reality reads what it receives, but a citation that it
	 * receives from a world of a circle and that leads back into the circle is a circular counterpart there, and stays in the donor, so the reality grows no tree
	 * of its own. The
	 * times measured on the machine of development are in ARCHITETTURA.md.
	 */
	@Test
	void nineGraphsCitingEachOtherThroughUnnamedWorldsEndFast() {
		for (boolean reified : new boolean[] { false, true }) {
			long start = System.nanoTime();
			Harness h = Harness.fresh(Profile.IR).load(everyoneCitesEveryoneThroughUnnamedWorlds(9, reified, false));
			int all = counterparts(h).size();
			int circular = Circles.count(h);
			long elapsed = java.time.Duration.ofNanos(System.nanoTime() - start).toMillis();
			assertTrue(elapsed < 500, (reified ? "reifications" : "triple terms") + " took " + elapsed + " ms");
			// the nine worlds without a name that the graphs cite (the same content, type and permeation in every graph that cites it: one counterpart for each) and the 72
			// circular counterparts, which are never told apart
			assertEquals(9 + 9 * 8, all);
			assertEquals(9 * 8, circular);
			Circles.expectNoAbsoluteCircular(h);
		}
		long start = System.nanoTime();
		Harness both = Harness.fresh(Profile.IR).load(everyoneCitesEveryoneThroughUnnamedWorlds(9, false, true));
		int all = counterparts(both).size();
		long elapsed = java.time.Duration.ofNanos(System.nanoTime() - start).toMillis();
		assertTrue(elapsed < 500, "with the citations by name too: " + elapsed + " ms");
		assertTrue(all <= 9 * 9 * 9 * 2, "polynomial: " + all);
		Circles.expectNoAbsoluteCircular(both);
	}

	// ---- deleting

	/** An update that binds the counterpart of a world without a name deletes the statements that cite it, in every form. */
	@Test
	void deletingThroughTheCounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":w :p :o"), t(":Carla :believes << " + CANE + " >>"),
			t(":Carla :believes << " + RULE + " >>"), t(":Bruno :believes << :y a :Cane >>")));
		h.update("DELETE WHERE { GRAPH :W { :Carla :believes ?w } }");
		assertEquals(1, h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?f } }").size(), "only Bruno's world is left");
		assertTrue(h.askRoot("GRAPH dec:counterparts { ?c dec:counterpartOf << :y a :Cane >> }"));
		assertFalse(h.askRoot("GRAPH dec:counterparts { ?c dec:counterpartOf << " + CANE + " >> }"));
		h.expectWorld(":W", ":w :p :o", true);
		Harness never = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":w :p :o"), t(":Bruno :believes << :y a :Cane >>")));
		assertEquals(never.snapshot().keySet(), h.snapshot().keySet());
		assertEquals(masked(never), masked(h), "as if it had never been loaded");
	}

	/** The reverse attribution is deleted through the counterpart as the direct one, and the rest is as if it had never been loaded. */
	@Test
	void deletingAReverseAttributionThroughTheCounterpart() {
		String reverse = t(":isBelievedBy a dec:doxasticReversePredicate");
		Harness h = Harness.fresh(Profile.IR).load(reverse + t(":knows a dec:epistemicPredicate") + t(":Alice :knows :W")
			+ world(":W", t(":w :p :o"), t("<< " + CANE + " >> :isBelievedBy :Carla"), t("<< :y a :Cane >> :isBelievedBy :Bruno")));
		h.update("DELETE WHERE { GRAPH :W { ?c :isBelievedBy :Carla } }");
		assertEquals(1, counterparts(h).size(), "only Bruno's world is left");
		Harness never = Harness.fresh(Profile.IR).load(reverse + t(":knows a dec:epistemicPredicate") + t(":Alice :knows :W")
			+ world(":W", t(":w :p :o"), t("<< :y a :Cane >> :isBelievedBy :Bruno")));
		assertEquals(masked(never), masked(h), "as if it had never been loaded");
	}

	private static Set<String> masked(Harness h) {
		Set<String> all = new TreeSet<>();
		h.rows("SELECT ?g ?s ?p ?o WHERE { { ?s ?p ?o } UNION { GRAPH ?g { ?s ?p ?o } } FILTER (!ISBLANK(?s)) }")
			.forEach(row -> all.add(row.replaceAll("_:[0-9a-fA-F-]{8,}", "_:b").replaceAll(Harness.COUNTERPART_NAMESPACE + "[0-9a-f]+", "<counterpart>")));
		return all;
	}
}
