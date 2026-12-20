/*
 * SPDX-License-Identifier: MIT
 * NestedCheckAcceptanceTest.java - acceptance of the global check extended to the nested worlds, one level at a time (part 2).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.DiagnosisSupport.CHECK;
import static org.w3id.conjectures.batteria.DiagnosisSupport.CLOSED_FOR;
import static org.w3id.conjectures.batteria.DiagnosisSupport.EXCLUSION;
import static org.w3id.conjectures.batteria.DiagnosisSupport.OWL;
import static org.w3id.conjectures.batteria.DiagnosisSupport.about;
import static org.w3id.conjectures.batteria.DiagnosisSupport.alone;
import static org.w3id.conjectures.batteria.DiagnosisSupport.assertCoherentReport;
import static org.w3id.conjectures.batteria.DiagnosisSupport.assertViolationsWithEnglishMessages;
import static org.w3id.conjectures.batteria.DiagnosisSupport.counterpartsNamedIn;
import static org.w3id.conjectures.batteria.DiagnosisSupport.diagnoses;
import static org.w3id.conjectures.batteria.DiagnosisSupport.ex;
import static org.w3id.conjectures.batteria.DiagnosisSupport.hasReport;
import static org.w3id.conjectures.batteria.DiagnosisSupport.pair;
import static org.w3id.conjectures.batteria.DiagnosisSupport.pairs;
import static org.w3id.conjectures.batteria.DiagnosisSupport.qualifications;
import static org.w3id.conjectures.batteria.DiagnosisSupport.qualificationsIn;

import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * The global check extends to the nested worlds: at every level, the couples of brothers and the couple of each with its container,
 * which stands in for the reality; a nested world in disagreement with its container is delusional as an occurrence (the name of the
 * counterpart), never as a graph; nothing is compared beyond one level; shared worlds are left out; the check of one world does not
 * go down. The names of the counterparts are read from the data, as the contract says, never written in a query.
 */
class NestedCheckAcceptanceTest {
	/** Perry believes that Lois supposes Clark is a reporter and Jimmy supposes he is a superhero; his belief holds the schema. */
	private static final String BROTHERS = GOV + t(":Perry :believes :perryView")
		+ world(":perryView", EXCLUSION, t(":Lois :supposes << :ClarkKent a :Reporter >>"), t(":Jimmy :supposes << :ClarkKent a :Superhero >>"));
	/** Perry's belief says Clark is a reporter; Jimmy, in it, supposes he is a superhero; Lois supposes something harmless. */
	private static final String CHILD_AGAINST_CONTAINER = GOV + t(":Perry :believes :perryView")
		+ world(":perryView", EXCLUSION, t(":ClarkKent a :Reporter"), t(":Jimmy :supposes << :ClarkKent a :Superhero >>"), t(":Lois :supposes << :LucyLane a :Photographer >>"));
	/** The same, with the supposition of Jimmy as a graph of its own, that the belief of Perry cites. */
	private static final String NAMED_CHILD_AGAINST_CONTAINER = GOV + t(":Perry :believes :perryView")
		+ world(":perryView", EXCLUSION, t(":ClarkKent a :Reporter"), t(":Jimmy :supposes :jimmyClaim")) + world(":jimmyClaim", t(":ClarkKent a :Superhero"));
	/** Three levels: the reality, Perry's belief, Lois's belief in it, and two suppositions in this one. Only the grandparent knows Clark is a reporter. */
	private static final String DEEP = GOV + t(":Perry :believes :perryView")
		+ world(":perryView", t(":ClarkKent a :Reporter"), t(":Lois :believes :loisView"))
		+ world(":loisView", EXCLUSION, t(":Jimmy :supposes << :ClarkKent a :Superhero >>"), t(":Cat :supposes << :ClarkKent a :Reporter >>"));
	/** The contested attribution of a painting, in the beliefs that two curators have in the belief of Perry. */
	private static final String CONTESTED = GOV + t("rdf:subject dec:closedFor :attributedTo") + t(":Perry :believes :perryView")
		+ world(":perryView", t(":Kemp :believes << :SalvatorMundi :attributedTo :Leonardo >>"), t(":Berger :believes << :SalvatorMundi :attributedTo :Boltraffio >>"),
			t(":Hoeniger :believes << :MonaLisa :attributedTo :Leonardo >>"));

	private static Harness owl(String data) {
		return Harness.fresh(Profile.IO).load(data);
	}

	/** The names of the counterparts, in the order of the actors, of the worlds cited by these actors inside a graph: a world without a name always has a counterpart. */
	private static String cited(Harness h, String container, String actor, String predicate) {
		return h.expectCounterpart(h.citedIn(container, ":" + actor + " :" + predicate));
	}

	/** The qualifications (those of the reality and those in the graph of the belief of Perry) and the diagnoses together: what the answers say about the worlds. */
	private static Set<String> everything(Harness h) {
		Set<String> all = new TreeSet<>(qualifications(h));
		all.addAll(qualificationsIn(h, ex("perryView")));
		all.addAll(diagnoses(h));
		return all;
	}

	// ---- brothers

	/** Two suppositions in the same belief clash: brothers in disagreement, named by their counterparts, in the answers and in the report. */
	@Test
	void brothersAreComparedAtTheirLevel() {
		Harness h = owl(CHECK + BROTHERS);
		String lois = cited(h, ":perryView", "Lois", "supposes");
		String jimmy = cited(h, ":perryView", "Jimmy", "supposes");
		assertEquals(Set.of("disagrees " + lois + " " + jimmy, "disagrees " + jimmy + " " + lois), qualificationsIn(h, ex("perryView")),
			"the counterparts disagree with each other, in the graph of the belief that contains them, and nothing else is qualified: neither the belief of Perry nor the reality");
		assertEquals(Set.of(), qualifications(h), "the default graph holds only what is about the reality");
		assertEquals(Set.of(pair(lois, jimmy)), pairs(h, OWL));
		assertEquals(Set.of(), alone(h, OWL));
		assertViolationsWithEnglishMessages(h);
		assertEquals(1, DiagnosisSupport.reports(h));
		assertCoherentReport(h);
		assertFalse(DiagnosisSupport.conforms(h));
	}

	/** The brothers are not compared when nobody asked. */
	@Test
	void withoutTheRequestTheBrothersAreNotCompared() {
		Harness h = owl(BROTHERS);
		assertEquals(Set.of(), qualifications(h));
		assertFalse(hasReport(h));
	}

	/** Brothers that agree: the check was asked, nothing is found, and the report exists and conforms. */
	@Test
	void brothersThatAgreeGiveAConformingReport() {
		Harness h = owl(CHECK + BROTHERS.replace(":Jimmy :supposes << :ClarkKent a :Superhero >>", ":Jimmy :supposes << :ClarkKent a :Columnist >>"));
		assertEquals(Set.of(), qualifications(h));
		assertTrue(hasReport(h));
		assertTrue(DiagnosisSupport.conforms(h));
		assertCoherentReport(h);
	}

	/** Brothers whose disagreement is a closed predicate: the report says ClosedForViolation for the two counterparts, with the subject and the predicate. */
	@Test
	void brothersAreComparedOnClosedPredicates() {
		Harness h = owl(CHECK + CONTESTED);
		String kemp = cited(h, ":perryView", "Kemp", "believes");
		String berger = cited(h, ":perryView", "Berger", "believes");
		String hoeniger = cited(h, ":perryView", "Hoeniger", "believes");
		assertEquals(Set.of(pair(kemp, berger)), pairs(h, CLOSED_FOR));
		assertEquals(Set.of("disagrees " + kemp + " " + berger, "disagrees " + berger + " " + kemp), qualificationsIn(h, ex("perryView")));
		assertEquals(Set.of(), qualifications(h));
		assertFalse(everything(h).stream().anyMatch(text -> text.contains(hoeniger)), "the third brother says nothing about the same subject");
		assertEquals(Set.of("?f=urn:example:SalvatorMundi"),
			h.rows("SELECT ?f WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent dec:ClosedForViolation ; sh:focusNode ?f } }"));
		assertEquals(Set.of("?p=urn:example:attributedTo"),
			h.rows("SELECT ?p WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent dec:ClosedForViolation ; sh:resultPath ?p } }"));
		assertCoherentReport(h);
	}

	// ---- the container stands in for the reality

	/** A nested world that says what its container does not allow is delusional as an occurrence and in disagreement with the container. */
	@Test
	void aChildAgainstItsContainerIsDelusional() {
		Harness h = owl(CHECK + CHILD_AGAINST_CONTAINER);
		String jimmy = cited(h, ":perryView", "Jimmy", "supposes");
		String lois = cited(h, ":perryView", "Lois", "supposes");
		Set<String> quals = qualificationsIn(h, ex("perryView"));
		assertTrue(quals.contains("delusional " + jimmy), quals.toString());
		assertTrue(quals.contains("disagrees " + jimmy + " " + ex("perryView")), quals.toString());
		assertEquals(Set.of(), qualifications(h), "nothing of it is in the default graph, which is about the reality");
		assertFalse(quals.contains("delusional " + lois), "the harmless brother is not delusional");
		assertFalse(quals.contains("delusional " + ex("perryView")), "the container is not delusional: it is the reality of its children");
		assertFalse(quals.contains("delusional " + ex("reality")));
		assertTrue(pairs(h, OWL).contains(pair(jimmy, ex("perryView"))), "the report names the counterpart and the container: " + pairs(h, OWL));
		assertViolationsWithEnglishMessages(h);
		assertCoherentReport(h);
	}

	/**
	 * The delusion is relative to the container, and is written in its graph: the graph that the container cites by name, which has no counterpart because the occurrence holds what the
	 * graph holds, is delusional in the belief of Perry and not in the reality, nor is it in disagreement with it.
	 */
	@Test
	void theDelusionIsOfTheCounterpartAndNotOfTheNamedGraph() {
		Harness h = owl(CHECK + NAMED_CHILD_AGAINST_CONTAINER);
		String jimmy = cited(h, ":perryView", "Jimmy", "supposes");
		Set<String> quals = qualificationsIn(h, ex("perryView"));
		assertTrue(quals.contains("delusional " + jimmy), quals.toString());
		assertFalse(qualifications(h).contains("delusional " + ex("jimmyClaim")), "the graph with a name is not delusional in the reality: " + qualifications(h));
		assertFalse(qualifications(h).contains("disagrees " + ex("jimmyClaim") + " " + ex("reality")));
		assertFalse(quals.contains("disagrees " + ex("jimmyClaim") + " " + ex("reality")));
		assertFalse(quals.contains("delusional " + ex("perryView")));
		assertTrue(pairs(h, OWL).contains(pair(jimmy, ex("perryView"))), pairs(h, OWL).toString());
	}

	/** A nested world that agrees with its container is not delusional and not in disagreement with it. */
	@Test
	void aChildThatAgreesWithItsContainerIsNotQualified() {
		Harness h = owl(CHECK + CHILD_AGAINST_CONTAINER.replace(":ClarkKent a :Superhero", ":ClarkKent a :Reporter"));
		assertEquals(Set.of(), qualifications(h));
		assertEquals(Set.of(), diagnoses(h));
		assertTrue(DiagnosisSupport.conforms(h));
	}

	/** A nested world is compared with its container, not with the reality: what contradicts the reality only is not a delusion of the nested world. */
	@Test
	void aChildIsNotComparedWithTheReality() {
		String data = GOV + EXCLUSION + t(":ClarkKent a :Reporter") + t(":Perry :believes :perryView")
			+ world(":perryView", EXCLUSION, t(":Jimmy :supposes << :ClarkKent a :Superhero >>"));
		Harness h = owl(CHECK + data);
		String jimmy = cited(h, ":perryView", "Jimmy", "supposes");
		assertFalse(qualificationsIn(h, ex("perryView")).contains("delusional " + jimmy), "the container does not say that Clark is a reporter: the reality is not the child's business");
		assertTrue(everything(h).stream().noneMatch(text -> text.contains(jimmy + "|" + ex("reality")) || text.contains(jimmy + " " + ex("reality"))), everything(h).toString());
	}

	// ---- one level at a time

	/** Three levels: the brothers of the second level are compared, and nothing of the second level is compared with the first or with the reality. */
	@Test
	void nothingIsComparedBeyondOneLevel() {
		Harness h = owl(CHECK + DEEP);
		// the graph :loisView in the belief of Perry receives nothing and holds what the graph holds: it keeps its name and has no counterpart
		String loisView = h.expectNotCounterpart(h.citedIn(":perryView", ":Lois :believes"));
		String jimmy = h.rows("SELECT ?c WHERE { :Perry :believes ?w1 . GRAPH ?w1 { :Lois :believes ?w2 } GRAPH ?w2 { :Jimmy :supposes ?c } }").iterator().next().replace("?c=", "");
		String cat = h.rows("SELECT ?c WHERE { :Perry :believes ?w1 . GRAPH ?w1 { :Lois :believes ?w2 } GRAPH ?w2 { :Cat :supposes ?c } }").iterator().next().replace("?c=", "");
		assertTrue(jimmy.startsWith(Harness.COUNTERPART_NAMESPACE) && cat.startsWith(Harness.COUNTERPART_NAMESPACE) && !jimmy.equals(cat));
		assertEquals(Set.of("disagrees " + jimmy + " " + cat, "disagrees " + cat + " " + jimmy), about(qualificationsIn(h, ex("loisView")), jimmy),
			"the two brothers of the second level disagree with each other, in the graph that contains them, and with nobody else: not with their container, not with the belief of Perry that says Clark is a reporter");
		assertEquals(Set.of(), qualifications(h), "and the default graph holds nothing of it");
		String ownJimmy = h.rows("SELECT ?c WHERE { GRAPH :loisView { :Jimmy :supposes ?c } }").iterator().next().replace("?c=", "");
		String ownCat = h.rows("SELECT ?c WHERE { GRAPH :loisView { :Cat :supposes ?c } }").iterator().next().replace("?c=", "");
		assertEquals(jimmy, ownJimmy, "the belief of Lois in the belief of Perry holds what the graph :loisView holds by itself: it is the graph (decision of 2026-11-29)");
		assertEquals(cat, ownCat);
		// the tree holds the belief of Lois in the belief of Perry as an occurrence with children of its own, which the control compares as well, and the graph :loisView with its
		// own: they are the same counterparts (fusion, decision of 2026-11-29), so the report has one pair; no pair with the container, the belief of Perry or the reality
		Set<String> found = pairs(h, OWL);
		assertEquals(Set.of(pair(jimmy, cat)), found, "the brothers of the graph :loisView and those of its occurrence in the belief of Perry are the same two counterparts: " + found);
		assertTrue(about(qualificationsIn(h, ex("perryView")), loisView).isEmpty(), "the belief of Lois, in the belief of Perry, agrees with it and holds nothing against it");
		assertCoherentReport(h);
	}

	// ---- decisions D1 and D2

	/** D1: a declaration of closedFor is the global request at every level: with no dec:checkInconsistencies, the nested brothers are compared on the closed predicate. */
	@Test
	void closedForGoesDownToTheNestedWorldsByItself() {
		Harness h = owl(CONTESTED);
		String kemp = cited(h, ":perryView", "Kemp", "believes");
		String berger = cited(h, ":perryView", "Berger", "believes");
		assertEquals(Set.of(pair(kemp, berger)), pairs(h, CLOSED_FOR));
		assertTrue(hasReport(h));
		assertCoherentReport(h);
	}

	/** D1 (corrected 2026-12-11): the OWL clash of the nested brothers is not looked for with closedFor alone, because the declaration is not the OWL request; it is with dec:checkInconsistencies. */
	@Test
	void closedForDoesNotAskForTheNestedOwlChecks() {
		Harness h = owl(BROTHERS + t("rdf:subject dec:closedFor :attributedTo"));
		assertEquals(Set.of(), pairs(h, OWL));
		Harness both = owl(BROTHERS + t("rdf:subject dec:closedFor :attributedTo") + CHECK);
		String lois = cited(both, ":perryView", "Lois", "supposes");
		String jimmy = cited(both, ":perryView", "Jimmy", "supposes");
		assertEquals(Set.of(pair(lois, jimmy)), pairs(both, OWL));
	}

	/** D2: a verbatim world cited nowhere, with the global check, is compared with nobody, even if it holds the same children of a believed world. */
	@Test
	void aVerbatimContainerIsNotCheckedInside() {
		Harness h = owl(CHECK + BROTHERS + world(":rumour", t(":Lois :supposes << :ClarkKent a :Reporter >>"), t(":Jimmy :supposes << :ClarkKent a :Superhero >>")));
		String lois = h.rows("SELECT ?c WHERE { GRAPH :rumour { :Lois :supposes ?c } }").iterator().next().replace("?c=", "");
		assertTrue(everything(h).stream().noneMatch(text -> text.contains(lois) || text.contains("rumour")), everything(h).toString());
	}

	// ---- shared worlds, the check of one world

	/** A shared world cited in a belief is not compared: its counterpart is named neither in the answers nor in the report. */
	@Test
	void sharedWorldsAreLeftOut() {
		String shared = BROTHERS.replace(t(":Lois :supposes << :ClarkKent a :Reporter >>"), t(":Lois :supposes << :ClarkKent a :Reporter >>") + t(":dailyPlanetArchive a dec:sharedWorld"))
			+ world(":dailyPlanetArchive", t(":Metropolis a :City"));
		Harness h = owl(CHECK + shared);
		String lois = cited(h, ":perryView", "Lois", "supposes");
		String jimmy = cited(h, ":perryView", "Jimmy", "supposes");
		assertTrue(pairs(h, OWL).contains(pair(lois, jimmy)), "the brothers are compared, shared or not: " + pairs(h, OWL));
		Set<String> named = counterpartsNamedIn(everything(h));
		assertTrue(Set.of(lois, jimmy).containsAll(named), "only the brothers are named, no counterpart of a shared world: " + named);
	}

	/** The check of one world does not go down: asked for the belief of Perry, the brothers inside it are not compared. */
	@Test
	void theCheckOfOneWorldDoesNotGoDown() {
		Harness h = owl(BROTHERS + t(":perryView dec:checkInconsistencies true"));
		assertEquals(Set.of(), counterpartsNamedIn(everything(h)), "no occurrence inside the belief is named: " + everything(h));
		assertTrue(hasReport(h), "a check was asked: there is a report");
		assertTrue(DiagnosisSupport.conforms(h), "and the belief of Perry, by itself and with the reality, has nothing against it");
	}

	/** The global check and the data that the nested worlds produce stay in the answers: the storage holds the declared data only. */
	@Test
	void nothingOfTheNestedCheckIsStored() {
		Harness h = owl(CHECK + BROTHERS);
		assertFalse(diagnoses(h).isEmpty() && qualifications(h).isEmpty());
		assertEquals(Set.of(), DiagnosisSupport.answerQuadsInStorage((org.w3id.conjectures.DecDataset) h.dataset()));
	}
}
