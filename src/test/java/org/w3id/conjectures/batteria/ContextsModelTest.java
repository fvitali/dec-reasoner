/*
 * SPDX-License-Identifier: MIT
 * ContextsModelTest.java - the model of the worlds per context: precedence, counterparts, local and global declarations, circles.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.Q;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.apache.jena.query.ReadWrite;
import org.junit.jupiter.api.Test;

/**
 * Cases outside the plan of 76, written against the decisions of docs/architettura.md (2026-11-25): identity of
 * the worlds, precedence of the types, global and local declarations, nesting without limit and circles. They go
 * through the public interface (SPARQL on the dataset) only, with the RDFS profile; there is no expected-failure
 * gate here: every test must pass.
 */
class ContextsModelTest {
	/**
	 * Several attributions of one content in one context are one world with all their types, whatever the order; the answer writes only the most specific
	 * ones: doxastic is the generic above epistemic and conjectural, so it is not written (decision of 2026-11-29, "the answers write only the most specific
	 * type, no subclass rule").
	 */
	@Test
	void types_accumulateInAList() {
		String attributions = t(":Alice :believes :G") + t(":Bruno :supposes :G") + t(":Carla :knows :G");
		for (boolean reversed : new boolean[] { false, true }) {
			Harness h = Harness.fresh(Profile.IR).load(GOV).load(world(":G", t(P)));
			List<String> blocks = new ArrayList<>(Fixtures.quadBlocks(attributions));
			if (reversed) {
				Collections.reverse(blocks);
			}
			blocks.forEach(block -> h.insertBlocks(List.of(block)));
			h.expectRoot(P, true);
			h.expectRoot(":G a dec:epistemicWorld", true).expectRoot(":G a dec:doxasticWorld", false)
				.expectRoot(":G a dec:conjecturalWorld", true);
		}
	}

	/**
	 * A world that is conjectural and doxastic receives the reality (the conjectural rule) and keeps both types for the permeation; the answer writes the most
	 * specific one, conjectural, and not doxastic, its generic (decision of 2026-11-29, "the answers write only the most specific type, no subclass rule").
	 */
	@Test
	void types_conjecturalAndDoxasticReceivesTheReality() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":r :s :t") + t(":Alice :believes :G") + t(":Bruno :supposes :G") + world(":G", t(P)));
		h.expectWorld(":G", ":r :s :t", true).expectRoot(":G a dec:conjecturalWorld", true).expectRoot(":G a dec:doxasticWorld", false)
			.expectRoot(P, false);
	}

	/** Settle: an epistemic declaration on a conjectural world sends its content to the reality, and the world has both types. */
	@Test
	void settle_epistemicOnAConjecturalWorld() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":r :s :t") + t(":Alice :supposes :G") + world(":G", t(P)));
		h.expectRoot(P, false).expectWorld(":G", ":r :s :t", true);
		h.load(t(":Bruno :knows :G"));
		h.expectRoot(P, true).expectWorld(":G", ":r :s :t", true);
		h.expectRoot(":G a dec:conjecturalWorld", true).expectRoot(":G a dec:epistemicWorld", true);
	}

	/**
	 * Modal collapse: a conjecture that becomes epistemic has already received the reality, gives back what it infers
	 * with it, and the reality has nothing left to give it. Here the reality holds the subclass axiom and the world the
	 * individual: settled, the reality has the individual's new type and the world still has the axiom.
	 */
	@Test
	void settle_modalCollapseReachesAFixedPoint() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Cane rdfs:subClassOf :Animale") + t(":Alice :supposes :G") + world(":G", t(CANE)));
		h.expectWorld(":G", ANIMAL, true).expectRoot(ANIMAL, false);
		h.load(t(":Bruno :knows :G"));
		h.expectRoot(ANIMAL, true).expectWorld(":G", ANIMAL, true).expectWorld(":G", SUBCLASS, true);
	}

	/**
	 * A shared world is not a cognitive world: two shared worlds in one context do not receive each other, each holds only what is written in it,
	 * and the reality, which is a real cognitive world under which both are declared, holds the content of both as written.
	 */
	@Test
	void fixedPoint_twoSharedWorldsDoNotReceiveEachOther() {
		Harness h = Harness.fresh(Profile.IR).load(t(":S1 a dec:sharedWorld") + t(":S2 a dec:sharedWorld")
			+ world(":S1", t(":a :p :b")) + world(":S2", t(":c :p :d")));
		h.expectWorld(":S1", ":a :p :b", true).expectWorld(":S1", ":c :p :d", false);
		h.expectWorld(":S2", ":c :p :d", true).expectWorld(":S2", ":a :p :b", false);
		h.expectRoot(":a :p :b", true).expectRoot(":c :p :d", true);
	}

	/**
	 * Many shared worlds in one context, none of which permeates the others: the evaluation ends at once, each keeps only its own statement, and the
	 * reality holds all of them.
	 */
	@Test
	void fixedPoint_manySharedWorldsStayApartAndTheRealityHoldsThemAll() {
		int worlds = 15;
		StringBuilder data = new StringBuilder();
		for (int i = 1; i <= worlds; i++) {
			data.append(t(":S" + i + " a dec:sharedWorld")).append(world(":S" + i, t(":s" + i + " :p :o")));
		}
		Harness h = Harness.fresh(Profile.I0).load(data.toString());
		for (int i = 1; i <= worlds; i++) {
			h.expectRoot(":s" + i + " :p :o", true);
			for (int j = 1; j <= worlds; j++) {
				h.expectWorld(":S" + i, ":s" + j + " :p :o", i == j);
			}
		}
	}

	/**
	 * The one incompatibility: a world that is epistemic and delusional keeps both types and makes the reality inconsistent
	 * (decision of 2026-11-26; before, the world was marked dec:contradictoryWorld, which no longer exists).
	 */
	@Test
	void incompatibility_epistemicAndDeclaredDelusionalIsMarked() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :G") + t(":G a dec:delusionalWorld") + world(":G", t(P)));
		h.expectRoot(":G a dec:epistemicWorld", true).expectRoot(":G a dec:delusionalWorld", true)
			.expectRoot("dec:reality a dec:inconsistentWorld", true).expectRoot(":G a dec:contradictoryWorld", false);
		Harness fine = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :H") + t(":H a dec:delusionalWorld") + world(":H", t(P)));
		fine.expectRoot("dec:reality a dec:inconsistentWorld", false).expectRoot(":H a dec:contradictoryWorld", false);
	}

	/**
	 * An epistemic world that clashes with the default graph, which is epistemic too, is not in disagreement with the reality and not delusional: the
	 * reality, which holds both, is the one that is inconsistent (B3, E06-T007a; before, the world was found delusional and for that the reality inconsistent).
	 */
	@Test
	void incompatibility_twoEpistemicContentsThatClashMakeTheRealityInconsistent() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":A owl:disjointWith :B") + t(":i a :A") + t("[] dec:checkInconsistencies true")
			+ t(":Alice :knows :G") + world(":G", t(":i a :B")));
		h.expectRoot(":G a dec:epistemicWorld", true).expectRoot(":G a dec:delusionalWorld", false).expectRoot(":G a dec:contradictoryWorld", false);
		// the two worlds are consistent alone and clash only together: the reality is the one qualified inconsistent
		h.expectRoot("dec:reality a dec:inconsistentWorld", true);
	}

	private static final Set<String> ONLY_THE_REALITY = Set.of("?w=http://w3id.org/conjectures/reality");
	private static final String INCONSISTENT = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";

	/**
	 * Two epistemic worlds that are consistent alone and incompatible together make the reality inconsistent
	 * (dec:reality a dec:inconsistentWorld) and neither of them is qualified; nothing is ever dec:contradictoryWorld.
	 */
	@Test
	void incompatibility_twoEpistemicWorldsThatClashMakeTheRealityInconsistent() {
		String clash = t(":A owl:disjointWith :B") + t("[] dec:checkInconsistencies true");
		Harness h = Harness.fresh(Profile.IO).load(GOV + clash + t(":Alice :knows :G1") + world(":G1", t(":i a :A")) + t(":Bruno :knows :G2") + world(":G2", t(":i a :B")));
		assertEquals(ONLY_THE_REALITY, h.rows(INCONSISTENT), "only the reality is inconsistent");
		h.expectRoot("dec:reality a dec:inconsistentWorld", true).expectRoot(":G1 a dec:inconsistentWorld", false).expectRoot(":G2 a dec:inconsistentWorld", false);
		assertFalse(h.ask("ASK { ?s ?p dec:contradictoryWorld }"), "dec:contradictoryWorld is never the class of anything");
		assertFalse(h.ask("ASK { ?s dec:contradictoryWorld ?o }"));
		// the same worlds as doxastic beliefs do not clash with each other: the reality stays consistent
		Harness beliefs = Harness.fresh(Profile.IO).load(GOV + clash + t(":Alice :believes :G1") + world(":G1", t(":i a :A")) + t(":Bruno :believes :G2") + world(":G2", t(":i a :B")));
		assertEquals(Set.of(), beliefs.rows(INCONSISTENT));
	}

	/**
	 * An epistemic world that is delusional makes the reality inconsistent whatever the order of the statements and whichever
	 * attribution makes it epistemic: the types are a list and nothing replaces another.
	 */
	@Test
	void incompatibility_epistemicAndDelusionalMakeTheRealityInconsistentInAnyOrder() {
		String attribution = t(":Alice :knows :G");
		String delusion = t(":G a dec:delusionalWorld");
		String content = world(":G", t(P));
		for (String data : new String[] { GOV + attribution + delusion + content, GOV + delusion + attribution + content, GOV + content + delusion + attribution }) {
			Harness h = Harness.fresh(Profile.IR).load(data);
			h.expectRoot("dec:reality a dec:inconsistentWorld", true).expectRoot(":G a dec:epistemicWorld", true).expectRoot(":G a dec:delusionalWorld", true);
			assertEquals(ONLY_THE_REALITY, h.rows(INCONSISTENT));
		}
		// epistemic through one actor and doxastic through another is still epistemic: the list holds both
		Harness two = Harness.fresh(Profile.IR).load(GOV + t(":Bruno :believes :G") + attribution + delusion + content);
		two.expectRoot("dec:reality a dec:inconsistentWorld", true);
		// not epistemic: the reality is consistent, the declaration of delusion stays what it is
		Harness doxastic = Harness.fresh(Profile.IR).load(GOV + t(":Bruno :believes :G") + delusion + content);
		doxastic.expectRoot("dec:reality a dec:inconsistentWorld", false).expectRoot(":G a dec:delusionalWorld", true);
		Harness conjectural = Harness.fresh(Profile.IR).load(GOV + t(":Bruno :supposes :G") + delusion + content);
		conjectural.expectRoot("dec:reality a dec:inconsistentWorld", false);
		// and if the epistemic attribution goes, the reality is consistent again
		two.remove(attribution);
		two.expectRoot("dec:reality a dec:inconsistentWorld", false);
	}

	/** The same content cited by two actors is two worlds without a name: actor and predicate make the world. */
	@Test
	void unnamedWorlds_sameContentUnderTwoActorsIsTwoWorlds() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << " + P + " >>") + t(":Bruno :knows << " + P + " >>"));
		h.expectRoot(P, true);
		h.expectRoot(":Alice :believes << " + P + " >>", true).expectRoot(":Bruno :knows << " + P + " >>", true);
		// Bruno's epistemic world brings p into the reality, Alice's doxastic one does not: delete Bruno's, p goes away
		h.remove(t(":Bruno :knows << " + P + " >>"));
		h.expectRoot(P, false).expectRoot(":Alice :believes << " + P + " >>", true);
	}

	private static final String CANE = ":x a :Cane";
	private static final String SUBCLASS = ":Cane rdfs:subClassOf :Animale";
	private static final String ANIMAL = ":x a :Animale";

	/** Contents cited with the same actor and predicate are one world and the inference goes across them. */
	@Test
	void unnamedWorlds_contentsOfOneActorAndPredicateInferTogether() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << " + CANE + " >>") + t(":Alice :believes << " + SUBCLASS + " >>"));
		h.expectRoot(":Alice :believes << " + ANIMAL + " >>", true);
		// they come back in the form they were cited with, and a doxastic world gives nothing to the reality
		h.expectRoot(":Alice :believes << " + CANE + " >>", true).expectRoot(ANIMAL, false);
		// another actor holding only one of the two contents does not infer it
		Harness other = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << " + CANE + " >>") + t(":Bruno :believes << " + SUBCLASS + " >>"));
		other.expectRoot(":Alice :believes << " + ANIMAL + " >>", false);
		// and neither does the same actor under another predicate
		Harness predicate = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << " + CANE + " >>") + t(":Alice :supposes << " + SUBCLASS + " >>"));
		predicate.expectRoot(":Alice :believes << " + ANIMAL + " >>", false);
	}

	/** The grouped world disappears content by content: deleting one of the two statements removes what only both gave. */
	@Test
	void unnamedWorlds_deletingOneOfTwoGroupedContents() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << " + CANE + " >>") + t(":Alice :believes << " + SUBCLASS + " >>"));
		h.expectRoot(":Alice :believes << " + ANIMAL + " >>", true);
		h.remove(t(":Alice :believes << " + SUBCLASS + " >>"));
		h.expectRoot(":Alice :believes << " + ANIMAL + " >>", false).expectRoot(":Alice :believes << " + CANE + " >>", true);
		h.remove(t(":Alice :believes << " + CANE + " >>"));
		h.expectRoot(":Alice :believes << " + CANE + " >>", false);
		// fresh load of what remained gives the same answers
		assertEquals(Harness.fresh(Profile.IR).load(GOV).vocabularyRows(), h.vocabularyRows());
	}

	/** The same grouping for reifications: the consequence comes back as a reification linked like the original ones. */
	@Test
	void unnamedWorlds_groupedReificationsInferTogether() {
		String r1 = t(":r1 rdf:subject :x") + t(":r1 rdf:predicate rdf:type") + t(":r1 rdf:object :Cane");
		String r2 = t(":r2 rdf:subject :Cane") + t(":r2 rdf:predicate rdfs:subClassOf") + t(":r2 rdf:object :Animale");
		Harness h = Harness.fresh(Profile.IR).load(GOV + r1 + r2 + t(":Alice :believes :r1") + t(":Alice :believes :r2"));
		h.expectRoot(":Alice :believes ?b . ?b rdf:subject :x ; rdf:predicate rdf:type ; rdf:object :Animale", true);
		h.remove(t(":Alice :believes :r2"));
		h.expectRoot(":Alice :believes ?b . ?b rdf:subject :x ; rdf:predicate rdf:type ; rdf:object :Animale", false);
	}

	/** A named graph cited inside two different worlds gives two independent worlds, each with the type of its context. */
	@Test
	void counterparts_sameGraphInTwoContextsIsTwoIndependentWorlds() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":X :knows :W1") + t(":X :knows :W2")
			+ world(":W1", t(":A :knows :G")) + world(":W2", t(":B :believes :G")) + world(":G", t(P)));
		h.expectWorld(":W1", P, true).expectWorld(":W2", P, false);
		h.expectRoot(P, true);
		// the declared world exists once and receives nothing from either context. The reality reads "A knows G", which W1 gives it, as written:
		// G is an epistemic world of the reality, so its graph is inferred like any world (the vocabulary of
		// the backend apart), and it is not the doxastic G of W2 (the contents of the two contexts do not reach it)
		assertTrue(h.askRoot(":G a dec:epistemicWorld"));
		assertEquals(Set.of("?o=urn:example:v"), h.rows("SELECT ?o WHERE { GRAPH :G { ?s ?p ?o FILTER (STRSTARTS(STR(?o), 'urn:example:')) } }"));
	}

	/** Consequences of one occurrence do not reach another: the doxastic counterpart of G never gets what W1's epistemic counterpart gets. */
	@Test
	void counterparts_aWorldKeepsItsDeclaredContentOnly() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":r :s :t") + t(":A :supposes :C") + t(":B :believes :C")
			+ world(":C", t(Q)));
		h.expectWorld(":C", ":r :s :t", true);
		// the declared graph is untouched: delete what was declared and nothing of the inference stays behind
		h.remove(t(":A :supposes :C"));
		h.expectWorld(":C", ":r :s :t", false).expectWorld(":C", Q, true);
	}

	/** A declaration of the type of a predicate inside a world is content of that world and has no operational effect. */
	@Test
	void declarations_predicateTypeInsideAWorldHasNoEffect() {
		String data = t(":believes a dec:doxasticPredicate") + t(":Alice :believes :outer")
			+ world(":outer", t(":Bruno :knows :inner"), t(":knows a dec:epistemicPredicate")) + world(":inner", t(P));
		Harness h = Harness.fresh(Profile.IR).load(data);
		h.expectWorld(":outer", ":knows a dec:epistemicPredicate", true);
		h.expectWorld(":outer", P, false).expectRoot(P, false).expectRoot(":inner a dec:epistemicWorld", false);
		// declared in the reality, the same statement is global and the nested attribution works
		h.load(t(":knows a dec:epistemicPredicate"));
		h.expectWorld(":outer", P, true).expectRoot(P, false);
	}

	/** A type declaration of a world made inside a world is local to that context, and does not type the world elsewhere. */
	@Test
	void declarations_worldTypeInsideAWorldIsLocalToItsContext() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :W") + world(":W", t(":g a dec:epistemicWorld")) + world(":g", t(P)));
		h.expectWorld(":W", P, true);
		h.expectRoot(":g a dec:epistemicWorld", false).expectRoot(P, false);
		h.expectWorld(":W", ":g a dec:epistemicWorld", true);
	}

	/** DEC statements inside a world stay in that world; they are not moved to the reality. */
	@Test
	void declarations_decStatementsInsideAWorldStayThere() {
		Harness h = Harness.fresh(Profile.IR).load(world(":W", t(":x a dec:delusionalWorld")));
		h.expectWorld(":W", ":x a dec:delusionalWorld", true).expectRoot(":x a dec:delusionalWorld", false);
	}

	/** Governing statements are recognised at any depth, and the content rises one level per epistemic link. */
	@Test
	void nesting_threeLevelsOfEpistemicLinksReachTheReality() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":A :knows :W1") + world(":W1", t(":B :knows :W2")) + world(":W2", t(":C :knows :W3"))
			+ world(":W3", t(P)));
		h.expectWorld(":W3", P, true).expectWorld(":W2", P, true).expectWorld(":W1", P, true).expectRoot(P, true);
	}

	/**
	 * A world that cites itself is the graph itself citing itself (decisions of 2026-11-29, "a counterpart exists only if it differs from the graph", and of
	 * 2026-11-30, "a self-citation is the graph itself, with no circle below"): the citation inside the world is shown as declared, no counterpart exists and
	 * nothing is circular. Before the decisions it was a counterpart (normal) with a circular one inside it, and a message in the log.
	 */
	@Test
	void circles_selfCitationIsTheGraphItselfWithNoCircle() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :g") + world(":g", t(":Bruno :believes :g"), t(":a :b :c")));
		h.expectWorld(":g", ":a :b :c", true).expectWorld(":g", ":Bruno :believes :g", true);
		assertEquals(Set.of(), h.rows(Circles.COUNTERPARTS), "no counterpart");
		assertEquals(0, Circles.count(h), "nothing is circular");
	}

	/**
	 * Two worlds that cite each other end up finite: each goes one step into the other, as a normal
	 * counterpart whose content rises to it, and the second step is circular. The reality still receives what each declares;
	 * the qualification is on counterparts, never on the absolute worlds.
	 */
	@Test
	void circles_mutualCitationGoesOneStepThenIsCircular() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":A :knows :G1") + t(":B :knows :G2")
			+ world(":G1", t(":C :knows :G2"), t(":s1 :a :b")) + world(":G2", t(":D :knows :G1"), t(":s2 :a :b")));
		h.expectRoot(":s1 :a :b", true).expectRoot(":s2 :a :b", true);
		h.expectWorld(":G1", ":s1 :a :b", true).expectWorld(":G2", ":s2 :a :b", true);
		h.expectWorld(":G1", ":s2 :a :b", true).expectWorld(":G2", ":s1 :a :b", true);
		assertEquals(Set.of("?g=urn:example:G1", "?g=urn:example:G2"), Circles.standFor(h), "the counterparts of both worlds");
		Circles.expectNoAbsoluteCircular(h);
		assertEquals(2, h.circles().size(), "one message for each citation that gives a circular counterpart");
	}

	/** The names the dataset uses inside never appear in answers: only graph names, triple terms and DEC vocabulary. */
	@Test
	void answers_neverShowInternalIdentifiers() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << " + P + " >>") + t(":Bruno :knows << " + Q + " >>")
			+ t(":r a rdf:Statement") + t(":r rdf:subject :item") + t(":r rdf:predicate :p") + t(":r rdf:object :v") + t(":Carl :supposes :r"));
		h.assertNoInternalIdentifiers();
	}

	/** A world that is only cited exists for SPARQL: a conjecture with no hypothesis of its own still receives the reality and can be queried. */
	@Test
	void sparql_aCitedWorldIsAGraph() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":r :s :t") + t(":Alice :supposes :x"));
		assertTrue(h.ask("ASK { GRAPH :x { :r :s :t } }"), "the conjecture :x holds the reality it receives");
		assertTrue(h.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }").contains("?g=urn:example:x"), "GRAPH ?g lists the cited world");
	}

	/** Only the named worlds of the reality's context are graphs: worlds without a name and counterparts in other contexts are not. */
	@Test
	void sparql_unnamedWorldsAndCounterpartsAreNotGraphs() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":A :knows :W") + t(":Alice :believes << " + P + " >>") + world(":W", t(":B :knows :G"), t(":w :p :o"))
			+ world(":G", t(P)));
		Set<String> graphs = h.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }");
		assertEquals(Set.of("?g=urn:example:W", "?g=urn:example:G"), graphs, "only W and G are graphs");
	}

	/** What the backend says about its own vocabulary is not given back as a belief: only the content and its consequences come out, with RDFS and OWL. */
	@Test
	void unnamedWorlds_backendAxiomsAreNotRestored() {
		for (Profile profile : new Profile[] { Profile.IR, Profile.IO }) {
			Harness h = Harness.fresh(profile).load(GOV + t(":Alice :believes << " + CANE + " >>") + t(":Alice :believes << " + SUBCLASS + " >>"));
			Set<String> beliefs = h.rows("SELECT ?o WHERE { :Alice :believes ?o }");
			assertEquals(3, beliefs.size(), profile + ": the two contents and the one consequence, not the axioms: " + beliefs);
			h.expectRoot(":Alice :believes << " + ANIMAL + " >>", true);
		}
	}

	/** Worlds that cite each other give one message per distinct circle, however many paths reach it. */
	@Test
	void circles_oneMessagePerDistinctCircle() {
		StringBuilder data = new StringBuilder(GOV);
		int graphs = 6;
		for (int i = 1; i <= graphs; i++) {
			data.append(t(":X :knows :G" + i));
			StringBuilder inside = new StringBuilder();
			for (int j = 1; j <= graphs; j++) {
				if (j != i) {
					inside.append(t(":C" + i + " :knows :G" + j));
				}
			}
			data.append(world(":G" + i, inside.toString()));
		}
		Harness h = Harness.fresh(Profile.I0).load(data.toString());
		List<String> circles = h.circles();
		assertFalse(circles.isEmpty(), "the circles are reported");
		assertEquals(circles.size(), Set.copyOf(circles).size(), "no message is repeated");
		assertTrue(circles.size() <= graphs * (graphs - 1), "at most one per citing statement: " + circles.size());
	}

	/** A declared type and a type from a governing statement are both shown; the declaration stays when the attribution goes. */
	@Test
	void types_declaredAndGovernedAreBothShown() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":G a dec:doxasticWorld") + t(":Bob :knows :G") + world(":G", t(P)));
		h.expectRoot(":G a dec:epistemicWorld", true).expectRoot(":G a dec:doxasticWorld", true);
		h.remove(t(":Bob :knows :G"));
		h.expectRoot(":G a dec:doxasticWorld", true).expectRoot(":G a dec:epistemicWorld", false);
	}

	private static final String OVERRIDDEN = t(":knows a dec:epistemicPredicate") + t(":C :knows :w") + t(":w a dec:doxasticWorld") + world(":w", t(P));

	/**
	 * Deleting everything empties the store (the storage, not the answer: an empty dataset answers with the axioms of the
	 * reasoner), also of a declared type the answer hides, and the next load is not affected.
	 * Every form is tried outside a transaction and in an explicit write transaction.
	 */
	@Test
	void deletions_reachWhatTheAnswerHides() {
		String[] deletions = { "CLEAR ALL", "DROP ALL", "CLEAR DEFAULT ; CLEAR GRAPH :w", "DELETE WHERE { ?s ?p ?o } ; DELETE WHERE { GRAPH ?g { ?s ?p ?o } }" };
		String everything = "SELECT * WHERE { { ?s ?p ?o } UNION { GRAPH ?g { ?s ?p ?o } } }";
		Set<String> emptyAnswer = Harness.fresh(Profile.IR).rows(everything);
		for (String deletion : deletions) {
			for (boolean inTransaction : new boolean[] { false, true }) {
				Harness h = Harness.fresh(Profile.IR).load(OVERRIDDEN);
				h.expectRoot(":w a dec:epistemicWorld", true).expectRoot(":w a dec:doxasticWorld", true);
				if (inTransaction) {
					h.dataset().begin(ReadWrite.WRITE);
					try {
						h.update(deletion);
						h.dataset().commit();
					} finally {
						h.dataset().end();
					}
				} else {
					h.update(deletion);
				}
				assertTrue(h.dataset().isEmpty(), "the store is empty after: " + deletion);
				assertEquals(emptyAnswer, h.rows(everything), "a query finds what an empty dataset answers after: " + deletion);
				// the next load is as if the dataset were new
				String next = GOV + t(":Bob :knows :w") + world(":w", t(Q));
				assertEquals(Harness.fresh(Profile.IR).load(next).snapshot(), h.load(next).snapshot(), "the load after " + deletion + " equals a load into a new dataset");
			}
		}
	}

	/** dec:reality is never a graph of the answers; it is only what a world disagrees with, the object of dec:disagreesWith. */
	@Test
	void reality_isOnlyTheObjectOfDisagreesWith() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":A owl:disjointWith :B") + t(":i a :A") + t("[] dec:checkInconsistencies true")
			+ t(":Alice :believes :G") + world(":G", t(":i a :B")));
		h.expectRoot(":G dec:disagreesWith dec:reality", true).expectRoot(":G a dec:delusionalWorld", true);
		assertFalse(h.askRoot("dec:reality dec:disagreesWith ?x"), "dec:reality is never the subject of dec:disagreesWith");
		assertFalse(h.ask("ASK { GRAPH dec:reality { ?s ?p ?o } }"), "dec:reality is not a graph");
		assertFalse(h.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }").contains("?g=http://w3id.org/conjectures/reality"));
	}

	/**
	 * Example S1 of the viewer (Superman, rdf-star, predicate not declared): the note says that no world is created, the triple
	 * stays plain content, and nothing is inferred from {@code owl:sameAs} on the triple term, so there is no paradox. That is what
	 * the reasoner does, with OWL Full as with RDFS: the triple term is not rewritten by the identity, and the predicate not declared
	 * makes no world and no counterpart.
	 */
	@Test
	void sameAsDoesNotRewriteATripleTermOfAPredicateThatIsNotDeclared() {
		for (Profile profile : new Profile[] { Profile.IR, Profile.IO }) {
			Harness h = Harness.fresh(profile).load(t(":superman owl:sameAs :clarkkent") + t(":loislane :thinks << :superman :can :fly >>"));
			assertTrue(h.inRoot(":loislane :thinks << :superman :can :fly >>"), profile + ": the triple stays as it is");
			assertFalse(h.inRoot(":loislane :thinks << :clarkkent :can :fly >>"), profile + ": the identity does not rewrite a triple term");
			assertFalse(h.askRoot("<< :clarkkent :can :fly >> ?p ?o"), profile.toString());
			assertFalse(h.ask("ASK { GRAPH dec:counterparts { ?c dec:counterpartOf ?f } }"), profile + ": no world, no counterpart");
			assertFalse(h.ask("ASK { ?w a dec:cognitiveWorld }"), profile + ": no world is created");
		}
	}
}
