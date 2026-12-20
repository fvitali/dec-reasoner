/*
 * SPDX-License-Identifier: MIT
 * IgnoredAxiomsTest.java - the nature of worlds and predicates is read only from explicit rdf:type statements; an axiom that would give it has no effect and a warning in the report.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Decision of the user of 2026-12-14: {@code :W a dec:delusionalWorld}, {@code :p a dec:doxasticPredicate} and the other explicit declarations hold where they held; a domain, a range
 * ({@code rdfs:range}, {@code owl:range}), a sub-class, sub-property, equivalence or inverse towards a DEC class of worlds or predicates has no effect, whatever the base reasoner, and the
 * report {@code dec:validationReport} has a {@code sh:Warning} of component {@code dec:IgnoredAxiom} that names the axiom. Plain tests through SPARQL.
 */
class IgnoredAxiomsTest {
	private static final String WARNINGS = "SELECT ?f ?w WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent dec:IgnoredAxiom ; sh:resultSeverity sh:Warning ; sh:focusNode ?f ; dec:validatedWorld ?w } }";
	private static final String FLIES = ":Superman :canFly true";

	private static Set<String> warnings(Harness h) {
		return h.rows(WARNINGS);
	}

	/** Each form of axiom is ignored, in each profile, and the warning names the subject and the world that writes it. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void everyFormOfAxiomIsIgnoredWithAWarning(Profile profile) {
		String[] axioms = { ":rejects rdfs:range dec:delusionalWorld", ":rejects owl:range dec:delusionalWorld", ":rejects rdfs:domain dec:delusionalWorld", ":Hoax rdfs:subClassOf dec:delusionalWorld",
			":Pondering owl:equivalentClass dec:epistemicPredicate", ":ponders rdfs:subPropertyOf dec:doxasticPredicate", ":rejectedBy owl:inverseOf dec:delusionalReversePredicate",
			"dec:sharedWorld owl:equivalentClass :Common" };
		for (String axiom : axioms) {
			Harness h = Harness.fresh(profile).load(GOV + t(axiom) + t(":LoisLane :rejects :denied") + t(":denied a :Hoax") + t(":LoisLane :ponders :other") + world(":denied", t(FLIES)));
			String subject = axiom.substring(0, axiom.indexOf(' '));
			String focus = subject.startsWith("dec:") ? "http://w3id.org/conjectures/" + subject.substring(4) : "urn:example:" + subject.substring(1);
			assertEquals(Set.of("?f=" + focus + " ?w=http://w3id.org/conjectures/reality"), warnings(h), axiom);
			assertFalse(h.askRoot(":denied a dec:delusionalWorld"), axiom);
			assertFalse(h.askRoot(":denied a dec:doxasticWorld"), axiom);
			assertFalse(h.askRoot(":rejects a dec:cognitivePredicate"), axiom);
			h.expectRoot(axiom, true);
		}
	}

	/** The same axiom inside a world is ignored too, and the warning is about that world: its derived types do not reach the answers. */
	@ParameterizedTest
	@ValueSource(strings = { "knows", "believes" })
	void anAxiomInAWorldIsIgnoredAndTheWarningIsAboutTheWorld(String governing) {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :" + governing + " :W") + world(":W", t(":Hoax rdfs:subClassOf dec:delusionalWorld"), t(":V a :Hoax")) + world(":V", t(FLIES)));
		assertEquals(Set.of("?f=urn:example:Hoax ?w=urn:example:W"), warnings(h));
		assertFalse(h.askGraph(":W", ":V a dec:delusionalWorld"));
		assertTrue(h.askGraph(":W", ":Hoax rdfs:subClassOf dec:delusionalWorld"), "the axiom stays in the answers as written");
	}

	/** Without such an axiom there is no warning, and the report does not exist for it. */
	@Test
	void withoutTheAxiomsThereIsNoWarning() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Hoax rdfs:subClassOf :Rumor") + t(":rejects rdfs:range :World") + t(":denies a dec:delusionalPredicate") + t(":LoisLane :denies :denied")
			+ world(":denied", t(FLIES)));
		assertEquals(Set.of(), warnings(h));
		assertFalse(h.ask("ASK { GRAPH dec:validationReport { ?r a sh:ValidationReport } }"), "no report for the sake of the rule");
	}

	/** The explicit declarations hold, and the use of a declared predicate makes the world of its nature, as before. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void theExplicitDeclarationsHold(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":denies a dec:delusionalPredicate") + t(":LoisLane :denies :denied") + t(":believes2 a dec:doxasticPredicate") + t(":Jimmy :believes2 :dream")
			+ t(":rumor a dec:delusionalWorld") + world(":denied", t(FLIES)) + world(":dream", t(":Jimmy a :Photographer")) + world(":rumor", t(":Perry a :Editor")));
		h.expectRoot(":denied a dec:delusionalWorld", true).expectRoot(":denied a dec:doxasticWorld", true).expectRoot(":dream a dec:doxasticWorld", true).expectRoot(":rumor a dec:delusionalWorld", true);
		assertEquals(Set.of(), warnings(h));
	}

	/** An axiom that derives nothing about the nature (a DEC class that is not one of worlds or predicates) is not an ignored axiom. */
	@Test
	void anAxiomAboutAnotherDecTermIsNotWarned() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t("dec:circularWorld rdfs:subClassOf :Suspect") + t(":x rdfs:subPropertyOf dec:counterpartOf"));
		assertEquals(Set.of(), warnings(h));
	}

	/** A written declaration received from an epistemic world counts as written in the reality (received is written), and an axiom received does not. */
	@Test
	void aDeclarationReceivedFromAnEpistemicWorldHoldsAndAnAxiomDoesNot() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :rules") + t(":Bob :trusts :V") + t(":Carl :wants :U")
			+ world(":rules", t(":trusts a dec:epistemicPredicate"), t(":wants rdfs:range dec:epistemicWorld")) + world(":V", t(":v1 :a :b")) + world(":U", t(":u1 :a :b")));
		assertTrue(h.askRoot(":V a dec:epistemicWorld"));
		assertFalse(h.askRoot(":U a dec:epistemicWorld"));
		assertEquals(Set.of("?f=urn:example:wants ?w=urn:example:rules"), warnings(h));
	}
}
