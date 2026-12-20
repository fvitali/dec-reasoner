/*
 * SPDX-License-Identifier: MIT
 * WorldFragmentsTest.java - SHACL shapes and OWL fragments inside the worlds, and dec:inconsistentWorld.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.withoutCopiesOf;
import static org.w3id.conjectures.batteria.Harness.worldRows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * The decision "forme SHACL e frammenti OWL dentro i mondi" of docs/architettura.md (with the clarifications PM-34) as
 * the answers of the dataset show it (docs/contratto-api.md, "Cosa il reasoner aggiunge nelle risposte": Incoerenza and
 * Forme SHACL nei mondi). Plain tests through SPARQL on the public interface; the OWL profile unless a test says otherwise.
 * Nested worlds inside other worlds and {@code sh:rule} are outside what these tests cover.
 */
class WorldFragmentsTest {
	private static final String CHECK = t("[] dec:checkInconsistencies true");
	private static final String SHACL_VIOLATION = "http://www.w3.org/ns/shacl#Violation";
	private static final String INCONSISTENT = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";
	private static final String DELUSIONAL = "SELECT ?w WHERE { ?w a dec:delusionalWorld }";
	/** The qualifications that SHACL can give a world, in the reality's answers. */
	private static final String SHACL_QUALIFICATIONS = "SELECT ?w ?q WHERE { ?w a ?q FILTER (?q IN (dec:delusionalWorld, dec:inconsistentWorld)) }";
	private static final Set<String> NO_WORLDS = Set.of();
	private static final Set<String> ONLY_REALITY = Set.of("?w=http://w3id.org/conjectures/reality");

	/** Who wrote about a painting cannot have died before it was created: the Vasari case, with a violation of the default severity. */
	static final String CHRONOLOGY_SHAPE = """
		:ChronologyShape a sh:NodeShape ;
		  sh:targetSubjectsOf :wrote ;
		  sh:sparql :ChronologyConstraint .
		:ChronologyConstraint a sh:SPARQLConstraint ;
		  sh:message "An author cannot describe a painting before its creation" ;
		  sh:select '''
		    PREFIX : <urn:example:>
		    SELECT $this ?work WHERE {
		      $this :wrote ?g ; :diedIn ?death .
		      ?painter :painted ?work .
		      ?work :createdIn ?creation .
		      FILTER (?death < ?creation)
		    }
		  ''' .
		""";
	/** Two classes that exclude each other and an individual in both: an inconsistent OWL fragment. */
	private static final String BIRD_AND_FISH = t(":Bird owl:disjointWith :Fish") + t(":flipper a :Bird") + t(":flipper a :Fish");
	private static final String VASARI_DEATH = t(":Vasari :diedIn 1574");
	/** A conjecture with harmless content of its own. */
	private static final String HARMLESS_CONJECTURE = t(":Carl :supposes :cj") + world(":cj", t(":rex a :Dog"));

	/**
	 * The expected answer of a query that returns worlds in the variable {@code ?w}, the reality included.
	 *
	 * @param names the local names of the other worlds
	 * @return the rows
	 */
	private static Set<String> withReality(String... names) {
		Set<String> rows = new TreeSet<>(worldRows("w", names));
		rows.addAll(ONLY_REALITY);
		return rows;
	}

	/**
	 * The Guernica data of the battery (Vasari believed by Bruno, Zervos known by Alice) with the shape in a world
	 * that the curator knows, so that it enters the reality.
	 *
	 * @return the TriG text
	 */
	private static String guernicaWithEpistemicShape() {
		return Fixtures.readFixture("guernica.trig") + t(":Curator :knows :chronologyRules") + world(":chronologyRules", CHRONOLOGY_SHAPE);
	}

	/**
	 * Checks that Bruno's belief is in disagreement with the reality, delusional and reported with one violation.
	 *
	 * @param h the harness
	 */
	private static void expectBrunoDelusionWithReport(Harness h) {
		h.expectRoot(":brunoView dec:disagreesWith dec:reality", true);
		assertEquals(worldRows("w", "brunoView"), h.rows(DELUSIONAL));
		assertEquals(Set.of("?focus=urn:example:Vasari ?world=urn:example:brunoView ?severity=" + SHACL_VIOLATION), h.validationReport());
	}

	/**
	 * Checks that no world is delusional or in disagreement and the report is empty.
	 *
	 * @param h the harness
	 */
	private static void expectNoDelusion(Harness h) {
		assertEquals(NO_WORLDS, h.rows(DELUSIONAL));
		assertFalse(h.askRoot("?w dec:disagreesWith ?x"), "no world disagrees with the reality");
		assertEquals(NO_WORLDS, h.validationReport());
	}

	/** A shape in an epistemic world enters the reality: Bruno's belief that Vasari wrote about Guernica violates it and is delusional. */
	@Test
	void epistemicShape_makesTheBeliefDelusionalAndIsReported() {
		Harness h = Harness.fresh(Profile.IO).load(guernicaWithEpistemicShape());
		expectBrunoDelusionWithReport(h);
		assertEquals(NO_WORLDS, h.rows(INCONSISTENT), "without the declaration nothing is inconsistent");
		h.expectWorld("<" + h.citedIn(":brunoView", ":Vasari :wrote") + ">", ":Picasso :painted :Guernica", true);
	}

	/** Without the shape, or without Vasari's date, nothing happens. */
	@Test
	void epistemicShape_withoutTheShapeOrTheDateDoesNothing() {
		Harness noShape = Harness.fresh(Profile.IO).load(guernicaWithEpistemicShape());
		noShape.remove(world(":chronologyRules", CHRONOLOGY_SHAPE));
		expectNoDelusion(noShape);
		Harness noDate = Harness.fresh(Profile.IO).load(guernicaWithEpistemicShape());
		noDate.remove(VASARI_DEATH);
		expectNoDelusion(noDate);
	}

	/**
	 * The shapes written in the default graph hold for the reality, as those of the shapes file do, and for the worlds that receive the reality
	 * (F8, PM-6-212: the default graph is not left out as a source of shapes any more): the same shape written there as in an epistemic world
	 * makes Bruno's belief delusional with RDFS and with OWL, with and without the declaration.
	 */
	@Test
	void shapeInTheDefaultGraph_holdsForTheReality() {
		for (Profile profile : new Profile[] { Profile.IR, Profile.IO }) {
			for (String declaration : new String[] { "", CHECK }) {
				Harness h = Harness.fresh(profile).load(Fixtures.readFixture("guernica.trig") + CHRONOLOGY_SHAPE + declaration);
				expectBrunoDelusionWithReport(h);
				assertEquals(NO_WORLDS, h.rows(INCONSISTENT), profile + " " + declaration);
			}
		}
	}

	/**
	 * The Guernica data of the battery with the shape in a shared world and, in Bruno's belief itself, the dates that violate it.
	 *
	 * @param datesInTheBelief whether the dates are in the belief; otherwise they stay in the reality, where the fixture has them
	 * @return the TriG text
	 */
	private static String guernicaWithSharedShape(boolean datesInTheBelief) {
		return Fixtures.readFixture("guernica.trig") + t(":chronologyRules a dec:sharedWorld")
			+ world(":chronologyRules", CHRONOLOGY_SHAPE)
			+ (datesInTheBelief ? world(":brunoView", VASARI_DEATH, t(":Guernica :createdIn 1937")) : "");
	}

	/**
	 * A shape in a shared world reaches the belief, whose own dates violate it: the belief is incoherent by itself, so it is not in disagreement with the
	 * reality and not delusional (B1). With the declaration it is inconsistent; without it the violation is only in the report.
	 */
	@Test
	void sharedShape_inconsistentOnlyWithTheDeclaration() {
		Harness declared = Harness.fresh(Profile.IO).load(guernicaWithSharedShape(true) + CHECK);
		assertEquals(worldRows("w", "brunoView"), declared.rows(INCONSISTENT));
		assertEquals(NO_WORLDS, declared.rows(DELUSIONAL));
		assertFalse(declared.askRoot("?w dec:disagreesWith ?x"));
		assertEquals(Set.of("?focus=urn:example:Vasari ?world=urn:example:brunoView ?severity=" + SHACL_VIOLATION), declared.validationReport());
		Harness undeclared = Harness.fresh(Profile.IO).load(guernicaWithSharedShape(true));
		assertEquals(NO_WORLDS, undeclared.rows(INCONSISTENT));
		assertEquals(NO_WORLDS, undeclared.rows(DELUSIONAL));
		assertEquals(declared.validationReport(), undeclared.validationReport());
	}

	/** The belief is inconsistent only if the violation is already inside it: when the dates are in the reality it is delusional and nothing more. */
	@Test
	void sharedShape_violationBroughtByTheRealityIsNotInconsistency() {
		Harness h = Harness.fresh(Profile.IO).load(guernicaWithSharedShape(false) + CHECK);
		assertEquals(NO_WORLDS, h.rows(INCONSISTENT));
		expectBrunoDelusionWithReport(h);
	}

	/**
	 * The conjecture with the shape and the data that violate it.
	 *
	 * @param violation whether the data that violate the shape are there
	 * @return the TriG text
	 */
	private static String conjecture(boolean violation) {
		return GOV + t(":Picasso :painted :Guernica") + t(":Guernica :createdIn 1937") + CHECK + t(":Bruno :supposes :cj")
			+ world(":cj", CHRONOLOGY_SHAPE, t(":Vasari :wrote :treatise"), violation ? VASARI_DEATH : t(":Vasari :bornIn 1511"));
	}

	/**
	 * A conjecture whose shape is violated by the data that it receives from the reality is delusional and in disagreement with the reality, not inconsistent; the violation stays inside it.
	 * Rule of 15/12/2026: a conjectural world is judged on what it says by itself, without what it receives from the context; dec:inconsistentWorld stays for who contradicts itself.
	 */
	@Test
	void conjecturalShape_violatedInsideIsDelusionalAndStaysThere() {
		Harness h = Harness.fresh(Profile.IO).load(conjecture(true));
		assertEquals(NO_WORLDS, h.rows(INCONSISTENT), "not inconsistent: it does not contradict itself");
		assertEquals(worldRows("w", "cj"), withoutCopiesOf(h, h.rows(DELUSIONAL), ":cj"));
		h.expectRoot(":cj dec:disagreesWith dec:reality", true);
		h.expectRoot("dec:reality a dec:inconsistentWorld", false);
		h.expectRoot(":Vasari :diedIn 1574", false).expectRoot(":ChronologyShape a sh:NodeShape", false);
		h.expectWorld(":cj", ":Vasari :diedIn 1574", true);
		Harness without = Harness.fresh(Profile.IO).load(conjecture(false));
		assertEquals(NO_WORLDS, without.rows(INCONSISTENT));
	}

	/** The inconsistent OWL belief is inconsistent and nothing else: not in disagreement with the reality, not delusional (B1); the reality is not qualified. Without the declaration nothing. */
	@Test
	void doxasticOwlClash_isInconsistentOnlyWithTheDeclaration() {
		String data = GOV + t(":Bruno :believes :G") + world(":G", BIRD_AND_FISH);
		Harness h = Harness.fresh(Profile.IO).load(data + CHECK);
		// a world that is inconsistent by itself is not for that in disagreement with the reality (B1)
		h.expectRoot(":G dec:disagreesWith dec:reality", false);
		assertEquals(NO_WORLDS, h.rows(DELUSIONAL));
		assertEquals(worldRows("w", "G"), h.rows(INCONSISTENT), "the reality is not qualified");
		h.expectRoot("dec:reality a dec:inconsistentWorld", false);
		Harness undeclared = Harness.fresh(Profile.IO).load(data);
		expectNoDelusion(undeclared);
		assertEquals(NO_WORLDS, undeclared.rows(INCONSISTENT));
	}

	/** An epistemic world inconsistent by itself makes the reality inconsistent and is inconsistent too; it is not delusional (B1) and not marked dec:contradictoryWorld, which no longer exists. */
	@Test
	void epistemicOwlClash_qualifiesTheRealityAndTheWorld() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + CHECK + t(":Alice :knows :G") + world(":G", BIRD_AND_FISH));
		assertEquals(withReality("G"), h.rows(INCONSISTENT));
		// inconsistent by itself, so not in disagreement with the reality (B1): the world is inconsistent and so is the reality that it gives to (C2)
		h.expectRoot(":G dec:disagreesWith dec:reality", false).expectRoot(":G a dec:delusionalWorld", false)
			.expectRoot(":G a dec:contradictoryWorld", false);
	}

	/** Two epistemic worlds that are consistent alone and inconsistent together qualify only the reality. */
	@Test
	void epistemicWorldsInconsistentTogether_qualifyOnlyTheReality() {
		Harness h = Harness.fresh(Profile.IO).load(epistemicPair());
		assertEquals(ONLY_REALITY, h.rows(INCONSISTENT));
	}

	/**
	 * Two epistemic worlds, one with the exclusion and one individual, one with the individual of the other class.
	 *
	 * @return the TriG text
	 */
	private static String epistemicPair() {
		return GOV + CHECK + t(":Alice :knows :G1") + t(":Bruno :knows :G2")
			+ world(":G1", t(":Bird owl:disjointWith :Fish"), t(":flipper a :Bird")) + world(":G2", t(":flipper a :Fish"));
	}

	/** RDFS does not detect incoherence: none of the OWL cases gives dec:inconsistentWorld. */
	@Test
	void rdfsProfile_neverFindsAnIncoherence() {
		String[] cases = { GOV + CHECK + t(":Bruno :believes :G") + world(":G", BIRD_AND_FISH),
			GOV + CHECK + t(":Alice :knows :G") + world(":G", BIRD_AND_FISH), epistemicPair() };
		for (String data : cases) {
			assertEquals(NO_WORLDS, Harness.fresh(Profile.IR).load(data).rows(INCONSISTENT), data);
		}
	}

	/** A shape that is not valid, written in the data, does not block the evaluation and is not applied. */
	@Test
	void invalidShapeInTheData_isNotAppliedAndDoesNotBlock() {
		String askInstead = """
			:BadShape a sh:NodeShape ; sh:targetSubjectsOf :wrote ; sh:sparql :BadConstraint .
			:BadConstraint a sh:SPARQLConstraint ; sh:select 'ASK { ?s ?p ?o }' .
			""";
		String missingShape = ":BadShape a sh:NodeShape ; sh:targetSubjectsOf :wrote ; sh:node :ShapeThatIsNotThere .\n";
		for (String bad : new String[] { askInstead, missingShape }) {
			for (String declaration : new String[] { "", CHECK }) {
				Harness h = Harness.fresh(Profile.IO).load(Fixtures.readFixture("guernica.trig") + t(":Curator :knows :badRules")
					+ world(":badRules", bad) + declaration);
				expectNoDelusion(h);
				assertEquals(NO_WORLDS, h.rows(INCONSISTENT), bad);
				h.expectRoot(":Vasari :diedIn 1574", true);
				h.expectWorld("<" + h.citedIn(":brunoView", ":Vasari :wrote") + ">", ":Picasso :painted :Guernica", true);
			}
		}
	}

	/**
	 * A conjecture that receives an incoherent reality is inconsistent as the reality is (what is received counts as written
	 * and gives the types it would give written); the same with the citations written inside the conjecture.
	 */
	@Test
	void conjectureReceivingAnIncoherentReality_isInconsistentAsTheRealityIs() {
		Harness pair = Harness.fresh(Profile.IO).load(epistemicPair() + HARMLESS_CONJECTURE);
		pair.expectWorld(":cj", ":flipper a :Fish", true);
		assertEquals(withReality("cj"), withoutCopiesOf(pair, pair.rows(INCONSISTENT), ":cj"), "the citations the reality gives cj clash in cj as well (and so do its copies, E2)");
		String writtenInside = epistemicPair() + t(":Carl :supposes :cj") + world(":cj", t(":rex a :Dog") + t(":Alice :knows :G1") + t(":Bruno :knows :G2"));
		Harness written = Harness.fresh(Profile.IO).load(writtenInside);
		assertEquals(withReality("cj"), withoutCopiesOf(written, written.rows(INCONSISTENT), ":cj"), "the same citations written inside cj give the same outcome");
		Harness single = Harness.fresh(Profile.IO).load(GOV + CHECK + t(":Alice :knows :G") + world(":G", BIRD_AND_FISH) + HARMLESS_CONJECTURE);
		single.expectWorld(":cj", ":flipper a :Fish", true);
		assertEquals(Set.of("G type inconsistentWorld", "cj type inconsistentWorld"), Diagnoses.qualificationsIn(single, java.util.Map.of(), ":cj"), "the occurrence of G in cj, which the reality gives it, is qualified in the graph of cj, and so is cj itself");
		assertEquals(withReality("G", "cj"), withoutCopiesOf(single, withoutCopiesOf(single, single.rows(INCONSISTENT), ":G"), ":cj"), "an epistemic world that clashes alone: that world, the reality and cj that receives it, and their copies (E2)");
	}

	/** A conjecture is inconsistent if its own content is, or if its content with what it receives from donors other than the reality is, also when the reality is incoherent. */
	@Test
	void conjectureWithIncoherentContentOrDonors_isInconsistent() {
		Harness own = Harness.fresh(Profile.IO).load(epistemicPair() + t(":Carl :supposes :cj") + world(":cj", BIRD_AND_FISH));
		assertEquals(withReality("cj"), withoutCopiesOf(own, own.rows(INCONSISTENT), ":cj"), "its own content clashes, whatever the reality is (and so do its copies, E2)");
		assertTrue(Diagnoses.qualificationsIn(own, java.util.Map.of(), ":cj").contains("cj type inconsistentWorld"), "the occurrence of cj in cj is qualified in the graph of cj");
		String clash = t(":Cat owl:disjointWith :Dog") + t(":tom a :Cat");
		Harness shared = Harness.fresh(Profile.IO).load(GOV + CHECK + t(":S a dec:sharedWorld")
			+ world(":S", t(":tom a :Dog")) + t(":Carl :supposes :cj") + world(":cj", clash));
		assertEquals(worldRows("w", "cj"), withoutCopiesOf(shared, shared.rows(INCONSISTENT), ":cj"), "its content clashes with what a shared world gives it (and so do its copies, E2)");
		assertTrue(Diagnoses.qualificationsIn(shared, java.util.Map.of(), ":cj").contains("cj type inconsistentWorld"),
			"the occurrence of cj in cj holds what the graph holds, shared content included, so it is inconsistent as the graph is, and qualified in the graph of its container: " + Diagnoses.qualificationsIn(shared, java.util.Map.of(), ":cj"));
		Harness fine = Harness.fresh(Profile.IO).load(GOV + CHECK + t(":S a dec:sharedWorld")
			+ world(":S", t(":tom a :Cat")) + t(":Carl :supposes :cj") + world(":cj", clash));
		assertEquals(NO_WORLDS, fine.rows(INCONSISTENT), "what the shared world gives agrees with the content");
	}

	/**
	 * With dec:validate false SHACL is off as a whole: the shapes written in the worlds do not apply either, there is no SHACL result
	 * (and no report unless a control dec:checkInconsistencies asks for it) and no qualification, as without SHACL; the same data, with validation on, give each a qualification.
	 *
	 * @throws IOException if the shapes file cannot be written
	 */
	@Test
	void validationOff_shapesInTheWorldsDoNotApply() throws IOException {
		Path shapesFile = Harness.tempDirectory("shacl", "off-").resolve("shapes.ttl");
		Files.writeString(shapesFile, Fixtures.readFixture("F5-union.ttl"), StandardCharsets.UTF_8);
		String[] data = { guernicaWithEpistemicShape(), guernicaWithSharedShape(true) + CHECK, conjecture(true) };
		for (String triples : data) {
			assertFalse(HarnessFactories.configured(null, true).load(triples).rows(SHACL_QUALIFICATIONS).isEmpty(), "validation on: the shapes in the worlds apply");
			for (String file : new String[] { null, shapesFile.toString() }) {
				Harness off = HarnessFactories.configured(file, false).load(triples);
				assertEquals(NO_WORLDS, off.rows(SHACL_QUALIFICATIONS), "validation off, shapes file " + file);
				expectNoDelusion(off);
				// the report exists when a control dec:checkInconsistencies asks for it, and then it has no SHACL result
				boolean asked = triples.contains("dec:checkInconsistencies");
				assertEquals(asked, off.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }").contains("?g=" + Harness.REPORT_GRAPH), "report graph only if asked");
				assertFalse(off.ask("ASK { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c FILTER (!STRSTARTS(STR(?c), STR(dec:))) } }"), "no SHACL result");
			}
		}
	}

	/** The names the dataset uses inside never appear in answers, also with shapes, fragments and incoherences in the worlds. */
	@Test
	void answers_neverShowInternalIdentifiers() {
		Harness h = Harness.fresh(Profile.IO).load(guernicaWithEpistemicShape() + CHECK + BIRD_AND_FISH
			+ t(":Carl :believes << :flipper a :Fish >>") + t(":Dora :knows :clash") + world(":clash", BIRD_AND_FISH));
		assertFalse(h.rows(INCONSISTENT).isEmpty(), "the case does produce inconsistent worlds");
		h.assertNoInternalIdentifiers();
	}
}
