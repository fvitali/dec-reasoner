/*
 * SPDX-License-Identifier: MIT
 * SelfDelusionCircleTest.java - a world that declares itself delusional is a circle, not a delusion.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * {@code GRAPH :liar { :liar a dec:delusionalWorld }} (or a delusional predicate that names the world inside the world) is an autoreference: the default
 * graph says {@code :liar a dec:circularWorld}, the statement stays in the content of the world as written, and no delusion, disagreement or
 * inconsistency is computed for it. The other self-citations are not circles. Plain tests through SPARQL, OWL profile.
 */
class SelfDelusionCircleTest {
	private static final String LIAR = world(":liar", t(":liar a dec:delusionalWorld"));
	private static final String REJECTS = ":rejects a dec:delusionalPredicate .\n:deniedBy a dec:delusionalReversePredicate .\n";
	/** Every computed qualification about the worlds, in any graph except the content of the world itself, which holds what it says. */
	private static final String QUALIFIED = "SELECT ?w WHERE { { ?w a ?q } UNION { GRAPH ?g { ?w a ?q } FILTER (?g NOT IN (:liar, :w)) } "
		+ "FILTER (?q IN (dec:delusionalWorld, dec:inconsistentWorld)) }";
	/** The results of the report: an empty report may exist (a control was asked), a result may not. */
	private static final String RESULTS = "SELECT ?r WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c } }";
	private static final String DISAGREES = "SELECT ?a WHERE { { ?a dec:disagreesWith ?b } UNION { GRAPH ?g { ?a dec:disagreesWith ?b } } }";

	private static void expectNothingComputed(Harness h) {
		assertEquals(Set.of(), h.rows(QUALIFIED), "no delusion or inconsistency is computed for a world that speaks about itself");
		assertEquals(Set.of(), h.rows(DISAGREES));
		assertEquals(Set.of(), h.rows(RESULTS), "nothing to report");
	}

	/** Points 1-3: the circle is in the default graph, the statement stays where it is written, nothing is computed. */
	@Test
	void liarAlone_isCircularAndNotDelusional() {
		Harness h = Harness.fresh(Profile.IO).load(LIAR);
		h.expectRoot(":liar a dec:circularWorld", true).expectRoot(":liar a dec:delusionalWorld", false);
		h.expectWorld(":liar", ":liar a dec:delusionalWorld", true).expectWorld(":liar", ":liar a dec:inconsistentWorld", false);
		expectNothingComputed(h);
		Harness controlled = Harness.fresh(Profile.IO).load("[] dec:checkInconsistencies true .\n" + LIAR);
		controlled.expectRoot(":liar a dec:circularWorld", true);
		expectNothingComputed(controlled);
	}

	/** A delusional predicate that names the world inside the world, forward or reverse: the same. */
	@Test
	void delusionalPredicateInsideTheWorld_isTheSame() {
		Harness forward = Harness.fresh(Profile.IO).load(REJECTS + world(":w", t(":a :rejects :w")));
		forward.expectRoot(":w a dec:circularWorld", true).expectWorld(":w", ":a :rejects :w", true);
		expectNothingComputed(forward);
		Harness reverse = Harness.fresh(Profile.IO).load(REJECTS + world(":w", t(":w :deniedBy :a")));
		reverse.expectRoot(":w a dec:circularWorld", true).expectWorld(":w", ":w :deniedBy :a", true);
		expectNothingComputed(reverse);
	}

	/** Point 4: the other self-citations are no circle, and a delusion that another world declares is still evaluated. */
	@Test
	void otherSelfCitationsAreNoCircle() {
		Harness believes = Harness.fresh(Profile.IO).load(GOV + world(":w", t(":a :believes :w")));
		believes.expectRoot(":w a dec:circularWorld", false);
		Harness other = Harness.fresh(Profile.IO).load(REJECTS + t(":Lois :rejects :w") + world(":w", t(":x :y :z")));
		other.expectRoot(":w a dec:circularWorld", false).expectRoot(":w a dec:delusionalWorld", true);
		Harness about = Harness.fresh(Profile.IO).load(REJECTS + world(":w", t(":a :rejects :v")) + world(":v", t(":b :y :c")));
		about.expectRoot(":w a dec:circularWorld", false).expectRoot(":v a dec:circularWorld", false);
	}

	/** Point 5: the reality cites the world: the same, with the type of the citation. */
	@Test
	void theRealityCitesTheWorld_sameOutcomeAndItsType() {
		Harness says = Harness.fresh(Profile.IO).load(GOV + t(":Epimenides :believes :liar") + LIAR);
		says.expectRoot(":liar a dec:circularWorld", true).expectRoot(":liar a dec:doxasticWorld", true).expectRoot(":liar a dec:delusionalWorld", false);
		expectNothingComputed(says);
		Harness supposes = Harness.fresh(Profile.IO).load(GOV + t(":Epimenides :supposes :liar") + LIAR);
		supposes.expectRoot(":liar a dec:circularWorld", true).expectRoot(":liar a dec:conjecturalWorld", true).expectRoot(":liar a dec:delusionalWorld", false);
		expectNothingComputed(supposes);
		Harness knows = Harness.fresh(Profile.IO).load(GOV + t(":Epimenides :knows :liar") + LIAR);
		// an epistemic world gives its content to the reality: what it writes is there as written, and it declares nothing: the reality is not inconsistent
		knows.expectRoot(":liar a dec:circularWorld", true).expectRoot(":liar a dec:epistemicWorld", true).expectRoot("dec:reality a dec:inconsistentWorld", false);
		assertEquals(Set.of(), knows.rows(RESULTS));
	}

	/** Point 5: a world that cites the liar says it in its own graph, as for the other circles. */
	@Test
	void nested_theMarkIsInTheGraphOfTheContainer() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Alice :believes :g") + world(":g", t(":Bob :believes :liar")) + LIAR);
		h.expectWorld(":g", ":liar a dec:circularWorld", true).expectWorld(":g", ":liar a dec:delusionalWorld", false);
		h.expectRoot(":liar a dec:circularWorld", true);
		expectNothingComputed(h);
		Harness predicate = Harness.fresh(Profile.IO).load(GOV + REJECTS + t(":Alice :believes :g") + world(":g", t(":Bob :believes :w")) + world(":w", t(":a :rejects :w")));
		predicate.expectWorld(":g", ":w a dec:circularWorld", true).expectWorld(":g", ":w a dec:delusionalWorld", false);
		expectNothingComputed(predicate);
	}
}
