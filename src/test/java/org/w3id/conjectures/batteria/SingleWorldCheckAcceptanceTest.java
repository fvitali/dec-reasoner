/*
 * SPDX-License-Identifier: MIT
 * SingleWorldCheckAcceptanceTest.java - acceptance of the check of one world, ":W dec:checkInconsistencies true" in the default graph (part 2).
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
import static org.w3id.conjectures.batteria.DiagnosisSupport.diagnoses;
import static org.w3id.conjectures.batteria.DiagnosisSupport.ex;
import static org.w3id.conjectures.batteria.DiagnosisSupport.hasReport;
import static org.w3id.conjectures.batteria.DiagnosisSupport.named;
import static org.w3id.conjectures.batteria.DiagnosisSupport.pair;
import static org.w3id.conjectures.batteria.DiagnosisSupport.pairs;
import static org.w3id.conjectures.batteria.DiagnosisSupport.qualifications;

import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Part 2 of the task, the check of a single world: {@code :W dec:checkInconsistencies true} in the default graph checks W by itself and
 * against the other worlds of its container and against the container (for a world of the reality: the other worlds of the reality
 * and the reality), with the qualifications and diagnoses of the global check for the pairs with W only; more worlds add up; with the
 * global check the global check holds; shared worlds are left out.
 */
class SingleWorldCheckAcceptanceTest {
	/**
	 * Daily Planet: three couples of hypotheses that clash by OWL (a reporter cannot be a superhero) and a harmless one. Hypotheses are
	 * conjectural worlds, which receive the schema of the reality.
	 */
	private static final String PLANET = GOV + EXCLUSION
		+ t(":Lois :supposes :loisNote") + world(":loisNote", t(":ClarkKent a :Reporter"))
		+ t(":Jimmy :supposes :jimmyNote") + world(":jimmyNote", t(":ClarkKent a :Superhero"))
		+ t(":Perry :supposes :perryNote") + world(":perryNote", t(":LucyLane a :Reporter"))
		+ t(":Cat :supposes :catNote") + world(":catNote", t(":LucyLane a :Superhero"))
		+ t(":Lana :supposes :lanaNote") + world(":lanaNote", t(":Superman a :Reporter"))
		+ t(":Lex :supposes :lexNote") + world(":lexNote", t(":Superman a :Superhero"))
		+ t(":Olsen :supposes :olsenNote") + world(":olsenNote", t(":DailyPlanet a :Newspaper"));
	/** Two worlds that contradict their own schema, and a world that does not. */
	private static final String DOUBTS = GOV
		+ t(":Lois :believes :loisDoubt") + world(":loisDoubt", EXCLUSION, t(":ClarkKent a :Reporter"), t(":ClarkKent a :Superhero"))
		+ t(":Perry :believes :perryDoubt") + world(":perryDoubt", EXCLUSION, t(":LucyLane a :Reporter"), t(":LucyLane a :Superhero"))
		+ t(":Olsen :believes :olsenView") + world(":olsenView", t(":DailyPlanet a :Newspaper"));
	/** The reality knows who is who; two hypotheses say the opposite, each about someone else. */
	private static final String REALITY_KNOWS = GOV + EXCLUSION + t(":Businessman owl:disjointWith :Superhero") + t(":ClarkKent a :Reporter") + t(":LexLuthor a :Businessman")
		+ t(":Perry :supposes :tabloid") + world(":tabloid", t(":ClarkKent a :Superhero"))
		+ t(":Jimmy :supposes :gossip") + world(":gossip", t(":LexLuthor a :Superhero"))
		+ t(":Olsen :supposes :olsenNote") + world(":olsenNote", t(":DailyPlanet a :Newspaper"));
	/** Two curators contest the attribution of a painting, a third has nothing to say about it. */
	private static final String CONTESTED = GOV + t("rdf:subject dec:closedFor :attributedTo")
		+ t(":Kemp :believes :kempView") + world(":kempView", t(":SalvatorMundi :attributedTo :Leonardo"))
		+ t(":Berger :believes :bergerView") + world(":bergerView", t(":SalvatorMundi :attributedTo :Boltraffio"))
		+ t(":Hoeniger :believes :hoenigerView") + world(":hoenigerView", t(":MonaLisa :attributedTo :Leonardo"));

	static String fullData() {
		return PLANET + REALITY_KNOWS.replace(GOV, "").replace(t(":Olsen :supposes :olsenNote") + world(":olsenNote", t(":DailyPlanet a :Newspaper")), "") + DOUBTS.replace(GOV, "");
	}

	private static Harness owl(String data) {
		return Harness.fresh(Profile.IO).load(data);
	}

	private static String flag(String world) {
		return t(":" + world + " dec:checkInconsistencies true");
	}

	/** Checks that every diagnosis of the report names the world among the two it compares. */
	private static void assertEveryDiagnosisIsAbout(Harness h, String world) {
		for (String text : diagnoses(h)) {
			assertTrue(Set.of(text.split("\\|")).contains(ex(world)), "a diagnosis that is not about " + world + ": " + text);
		}
	}

	// ---- what W is checked against

	/** W against the other worlds of the reality: the pair with W is in disagreement, in both directions, and the pair of the others is not looked at. */
	@Test
	void aWorldIsComparedWithTheOtherWorldsOfItsContainer() {
		Harness h = owl(PLANET + flag("loisNote"));
		assertEquals(Set.of("disagrees urn:example:loisNote urn:example:jimmyNote", "disagrees urn:example:jimmyNote urn:example:loisNote"), qualifications(h));
		assertEquals(Set.of(pair(ex("loisNote"), ex("jimmyNote"))), pairs(h, OWL));
		assertEquals(Set.of(), alone(h, OWL), "the worlds are consistent by themselves");
		assertEveryDiagnosisIsAbout(h, "loisNote");
		assertViolationsWithEnglishMessages(h);
		assertCoherentReport(h);
		assertFalse(DiagnosisSupport.conforms(h));
	}

	/** Perry and Cat clash too, but Lois is the world that is checked: their pair is not looked at, not in the answers and not in the report. */
	@Test
	void thePairsWithoutTheWorldAreNotChecked() {
		Harness h = owl(PLANET + flag("loisNote"));
		h.expectRoot(":perryNote dec:disagreesWith :catNote", false).expectRoot(":catNote dec:disagreesWith :perryNote", false);
		h.expectRoot(":lanaNote dec:disagreesWith :lexNote", false);
		assertTrue(diagnoses(h).stream().noneMatch(text -> text.contains("perryNote") || text.contains("catNote") || text.contains("lanaNote") || text.contains("lexNote")));
	}

	/** The same data checked globally have all the pairs: the control of one world is a part of it, not a different thing. */
	@Test
	void theGlobalCheckOfTheSameDataFindsAllTheCouples() {
		Harness h = owl(PLANET + CHECK);
		assertEquals(Set.of(pair(ex("loisNote"), ex("jimmyNote")), pair(ex("perryNote"), ex("catNote")), pair(ex("lanaNote"), ex("lexNote"))), named(pairs(h, OWL)));
		assertEquals(6, named(qualifications(h)).size());
	}

	/** W against the reality: W is delusional and in disagreement with dec:reality; another world that is in disagreement with the reality is not looked at. */
	@Test
	void aWorldIsComparedWithTheReality() {
		Harness h = owl(REALITY_KNOWS + flag("tabloid"));
		assertEquals(Set.of("?w=urn:example:tabloid"), h.rows("SELECT ?w WHERE { ?w a dec:delusionalWorld }"));
		h.expectRoot(":tabloid dec:disagreesWith dec:reality", true);
		h.expectRoot(":gossip a dec:delusionalWorld", false).expectRoot(":gossip dec:disagreesWith dec:reality", false);
		assertTrue(pairs(h, OWL).contains(pair(ex("tabloid"), ex("reality"))), pairs(h, OWL).toString());
		assertEveryDiagnosisIsAbout(h, "tabloid");
		assertViolationsWithEnglishMessages(h);
		assertCoherentReport(h);
	}

	/** W by itself: W is inconsistent, the other world that is inconsistent by itself is not looked at. */
	@Test
	void aWorldIsCheckedByItself() {
		Harness h = owl(DOUBTS + flag("loisDoubt"));
		assertEquals(Set.of("?w=urn:example:loisDoubt"), h.rows("SELECT ?w WHERE { ?w a dec:inconsistentWorld }"));
		h.expectRoot(":perryDoubt a dec:inconsistentWorld", false);
		assertEquals(Set.of(ex("loisDoubt")), alone(h, OWL));
		assertViolationsWithEnglishMessages(h);
		assertCoherentReport(h);
		assertEquals(Set.of(ex("loisDoubt"), ex("perryDoubt")), alone(owl(DOUBTS + CHECK), OWL), "the global check finds both");
	}

	/** Closed predicates: the world is compared with the others on what dec:closedFor says, and the other pair of the data is not asked about. */
	@Test
	void aWorldIsComparedOnClosedPredicates() {
		Harness h = owl(CONTESTED + flag("kempView"));
		h.expectRoot(":kempView dec:disagreesWith :bergerView", true).expectRoot(":bergerView dec:disagreesWith :kempView", true);
		assertEquals(Set.of(pair(ex("kempView"), ex("bergerView"))), pairs(h, CLOSED_FOR));
		h.expectRoot(":hoenigerView dec:disagreesWith ?x", false);
		assertCoherentReport(h);
	}

	// ---- the same as the global check, restricted to W

	/**
	 * For several worlds of a data set rich in clashes, the answers of the check of one world are exactly the answers of the global check
	 * that are about that world, and the diagnoses of its report the diagnoses of the global report that are about it.
	 */
	@Test
	void qualificationsAndDiagnosesAreThoseOfTheGlobalCheckForTheWorld() {
		String data = PLANET + REALITY_KNOWS.replace(GOV, "").replace(t(":Olsen :supposes :olsenNote") + world(":olsenNote", t(":DailyPlanet a :Newspaper")), "")
			+ DOUBTS.replace(GOV, "");
		Harness global = owl(data + CHECK);
		Set<String> globalQualifications = named(qualifications(global));
		Set<String> globalDiagnoses = named(diagnoses(global));
		assertFalse(globalDiagnoses.isEmpty());
		for (String world : new String[] { "loisNote", "tabloid", "loisDoubt", "olsenNote", "gossip", "lexNote" }) {
			Harness single = owl(data + flag(world));
			assertEquals(about(globalQualifications, ex(world)), qualifications(single), "qualifications of " + world);
			Set<String> expectedDiagnoses = new TreeSet<>();
			globalDiagnoses.stream().filter(text -> Set.of(text.split("\\|")).contains(ex(world))).forEach(expectedDiagnoses::add);
			assertEquals(expectedDiagnoses, diagnoses(single), "diagnoses of " + world);
		}
		assertFalse(about(globalQualifications, ex("lexNote")).isEmpty(), "the comparison is not about nothing");
		assertFalse(about(globalQualifications, ex("tabloid")).isEmpty());
		assertFalse(about(globalQualifications, ex("loisDoubt")).isEmpty());
	}

	// ---- more worlds, the global check, no check

	/** Two worlds asked: the answers are the two checks put together; the third couple is not looked at. */
	@Test
	void moreWorldsAdd() {
		Harness h = owl(PLANET + flag("loisNote") + flag("perryNote"));
		assertEquals(Set.of(pair(ex("loisNote"), ex("jimmyNote")), pair(ex("perryNote"), ex("catNote"))), pairs(h, OWL));
		Set<String> sum = new TreeSet<>(qualifications(owl(PLANET + flag("loisNote"))));
		sum.addAll(qualifications(owl(PLANET + flag("perryNote"))));
		assertEquals(sum, qualifications(h));
		h.expectRoot(":lanaNote dec:disagreesWith :lexNote", false);
		assertCoherentReport(h);
	}

	/** The global check and the check of one world together: the global check holds, nothing is lost and nothing is doubled. */
	@Test
	void withTheGlobalCheckTheGlobalCheckHolds() {
		Harness both = owl(PLANET + CHECK + flag("olsenNote"));
		Harness global = owl(PLANET + CHECK);
		assertEquals(qualifications(global), qualifications(both));
		assertEquals(diagnoses(global), diagnoses(both));
		assertEquals(3, named(pairs(both, OWL)).size());
		assertCoherentReport(both);
	}

	/** Without any check the couples are not looked at: no qualification, no diagnosis, no report. */
	@Test
	void withoutTheRequestNothingIsChecked() {
		Harness h = owl(PLANET);
		assertEquals(Set.of(), qualifications(h));
		assertFalse(hasReport(h));
	}

	/** The request is read in the default graph only: written inside a world it asks for nothing. */
	@Test
	void theRequestInsideAWorldAsksForNothing() {
		Harness h = owl(PLANET.replace(world(":olsenNote", t(":DailyPlanet a :Newspaper")), world(":olsenNote", t(":DailyPlanet a :Newspaper"), flag("loisNote").trim())));
		assertEquals(Set.of(), qualifications(h));
		assertEquals(Set.of(), diagnoses(h));
	}

	// ---- the report

	/** A world that has nothing against it, while other worlds of the data clash: the request was made, the report exists and conforms. */
	@Test
	void aWorldThatIsFineGivesAConformingReport() {
		Harness h = owl(PLANET + flag("olsenNote"));
		assertTrue(hasReport(h), "a control was asked: there is a report");
		assertTrue(DiagnosisSupport.conforms(h), "and the clashes of the other worlds are not its business");
		assertEquals(Set.of(), qualifications(h));
		assertCoherentReport(h);
	}

	/** A name that is not a world asks for nothing that can be found: no error, no diagnosis. */
	@Test
	void aNameThatIsNotAWorldFindsNothing() {
		Harness h = owl(PLANET + flag("nobody"));
		assertEquals(Set.of(), qualifications(h));
		assertEquals(Set.of(), diagnoses(h));
	}

	/** The request is data like any other and stays in the storage; what the check finds does not. */
	@Test
	void thePerWorldRequestIsStoredAsDataAndNothingElse() {
		Harness h = owl(PLANET + flag("loisNote"));
		assertEquals(Set.of(), DiagnosisSupport.answerQuadsInStorage((org.w3id.conjectures.DecDataset) h.dataset()));
		h.expectRoot(":loisNote dec:checkInconsistencies true", true);
	}

	// ---- shared worlds

	/** A shared world is not compared: with one in the data, the answers and the report of the check are the same, and none of them names it. */
	@Test
	void sharedWorldsAreLeftOut() {
		String shared = t(":dailyPlanetArchive a dec:sharedWorld") + world(":dailyPlanetArchive", t(":Metropolis a :City"));
		Harness with = owl(PLANET + shared + flag("loisNote"));
		Harness without = owl(PLANET + flag("loisNote"));
		assertEquals(qualifications(without), qualifications(with));
		assertEquals(diagnoses(without), diagnoses(with));
		assertTrue(diagnoses(with).stream().noneMatch(text -> text.contains("dailyPlanetArchive")));
		assertTrue(qualifications(with).stream().noneMatch(text -> text.contains("dailyPlanetArchive")));
	}
}
