/*
 * SPDX-License-Identifier: MIT
 * DeclaredDelusionReceivedTest.java - the delusion declared in the reality, and the world that receives the reality.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * The same negation ({@code :Y :denies :WW}, WW holds the statement that the reality has) reaches a conjectural world, which receives the
 * reality, in two ways: written in the reality, or coming up from an epistemic world. The contract says the received content is as if
 * written, so the two must give the same verdict on the conjectural world.
 */
class DeclaredDelusionReceivedTest {
	private static final String ORB = ":SalvatorMundi :depicts :Orb";
	private static final String DENIES = t(":denies a dec:delusionalPredicate");
	private static final String CONJECTURE = t(":X :supposes :CJ") + world(":CJ", t(":SalvatorMundi :depicts :Bronze"));
	private static final String DENIED = world(":WW", t(ORB));
	private static final String CONTRADICTIONS = "SELECT (CONCAT(REPLACE(STR(?w), \"^.*[/:#]\", \"\"), \" vs \", REPLACE(STR(?o), \"^.*[/:#]\", \"\")) AS ?c) WHERE { GRAPH dec:validationReport { "
		+ "?r sh:sourceConstraintComponent dec:DelusionContradiction ; dec:validatedWorld ?w ; dec:comparedWith ?o } }";

	private static Set<String> contradictions(Harness h) {
		Set<String> rows = new TreeSet<>();
		h.rows(CONTRADICTIONS).forEach(row -> rows.add(row.substring("?c=".length())));
		return rows;
	}

	/** A: the negation is written in the reality (declaredBelow reads the content of the reality). */
	@Test
	void writtenInTheReality() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DENIES + t(ORB) + t(":Y :denies :WW") + DENIED + CONJECTURE);
		assertEquals(Set.of("reality vs WW", "CJ vs WW"), contradictions(h));
	}

	/** B: the same negation comes up from an epistemic world. */
	@Test
	void comingUpFromAnEpistemicWorld() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DENIES + t(ORB) + t(":A :knows :EE") + world(":EE", t(":Y :denies :WW")) + DENIED + CONJECTURE);
		assertEquals(Set.of("reality vs WW", "CJ vs WW"), contradictions(h));
	}

	/** C: control, the negation is written in the reality and is open (the reality does not hold the statement). */
	@Test
	void controlOpen() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DENIES + t(":Y :denies :WW") + DENIED + CONJECTURE);
		assertEquals(Set.of(), contradictions(h));
	}

	/** The rows between two nested worlds, which the report names by their counterparts (sixteen hexadecimal digits). */
	private static Set<String> nestedContradictions(Harness h) {
		Set<String> rows = new TreeSet<>();
		contradictions(h).stream().filter(c -> c.matches("[0-9a-f]{16} vs [0-9a-f]{16}") && !c.substring(0, 16).equals(c.substring(20))).forEach(rows::add);
		return rows;
	}

	private static String nested(String denial) {
		return GOV + DENIES + t(ORB) + denial + t(":X :supposes :OUT") + world(":OUT", t(":B :supposes :CJ"), t(":B :supposes :W2")) + world(":W2", t(ORB))
			+ world(":CJ", t(":SalvatorMundi :depicts :Bronze"));
	}

	/** D: the negation is written in the reality, the conjectural world and the denied one are two levels down: the conjectural one is incoherent. */
	@Test
	void receivedByANestedWorld() {
		Harness h = Harness.fresh(Profile.IO).load(nested(t(":Y :denies :W2")));
		// the report names only counterparts that dec:counterparts registers. A second occurrence of W2 that no answer serves used to give a duplicate row
		// (CJ against an unregistered name): it is gone, the one row left is the conjectural world against the registered counterpart of W2.
		Set<String> rows = nestedContradictions(h);
		assertEquals(1, rows.size(), rows::toString);
		String[] sides = rows.iterator().next().split(" vs ");
		Set<String> registered = new TreeSet<>();
		h.rows("SELECT (CONCAT(REPLACE(STR(?c), \"^.*[/:#]\", \"\"), \" \", REPLACE(STR(?o), \"^.*[/:#]\", \"\")) AS ?x) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?o } }")
			.forEach(row -> registered.add(row.substring("?x=".length())));
		assertTrue(registered.contains(sides[0] + " CJ"), () -> registered.toString());
		assertTrue(registered.contains(sides[1] + " W2"), () -> registered.toString());
	}

	/** D control: the same worlds, no negation anywhere. */
	@Test
	void nestedControlOpen() {
		assertEquals(Set.of(), nestedContradictions(Harness.fresh(Profile.IO).load(nested(""))));
	}

	private static final String REPORTED = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";

	private static boolean circleOf(Harness h, String name) {
		return h.circles().stream().anyMatch(c -> c.contains(name + " cited by"));
	}

	/**
	 * E: the negation is written in a shared world, which the conjectural world receives; WW receives it too, and it names WW itself: a circle, signalled
	 * and not evaluated (R2 of the circles), so no row of WW with WW. The reality and the conjecture, which are not WW, are compared with it as usual.
	 */
	@Test
	void receivedThroughAShared() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DENIES + t(ORB) + t(":A :believes :WW") + t(":S a dec:sharedWorld") + world(":S", t(":Y :denies :WW")) + DENIED + CONJECTURE);
		assertEquals(Set.of("reality vs WW", "CJ vs WW"), contradictions(h));
		assertTrue(circleOf(h, "urn:example:WW"), () -> h.circles().toString());
	}

	/** E2: the same negation, written in WW itself (the equivalent of the shared one): the same verdict, the same circle. */
	@Test
	void writtenInTheWorldItself() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DENIES + t(ORB) + t(":A :believes :WW") + world(":WW", t(ORB), t(":Y :denies :WW")) + CONJECTURE);
		assertEquals(Set.of(), contradictions(h));
		assertTrue(circleOf(h, "urn:example:WW"), () -> h.circles().toString());
	}

	/** E3: the shared one names another world that does not hold it as a circle: normal. */
	@Test
	void sharedNamingAnotherWorld() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DENIES + t(ORB) + t(":A :believes :WW") + t(":S a dec:sharedWorld") + world(":S", t(":Y :denies :ZZ")) + DENIED + world(":ZZ", t(ORB))
			+ t(":A :believes :ZZ") + CONJECTURE);
		assertTrue(contradictions(h).contains("reality vs ZZ"), () -> contradictions(h).toString());
		assertFalse(contradictions(h).contains("ZZ vs ZZ"));
	}

	/** E4: an epistemic world that receives a negation of itself: no row of the world with itself. */
	@Test
	void epistemicReceivingItsOwnNegation() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DENIES + t(ORB) + t(":A :knows :EE") + world(":EE", t(ORB)) + t(":S a dec:sharedWorld") + world(":S", t(":Y :denies :EE")) + CONJECTURE);
		assertFalse(contradictions(h).contains("EE vs EE"), () -> contradictions(h).toString());
		assertTrue(circleOf(h, "urn:example:EE"), () -> h.circles().toString());
		Harness w = Harness.fresh(Profile.IO).load(GOV + DENIES + t(ORB) + t(":A :knows :EE") + world(":EE", t(ORB), t(":Y :denies :EE")) + CONJECTURE);
		assertFalse(contradictions(w).contains("EE vs EE"), () -> contradictions(w).toString());
	}

	/** E5: the negation of a world that holds the one that receives it (two levels): the same, no row of a world with itself. */
	@Test
	void receivedByANestedWorldThatIsHeldByTheNamedOne() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DENIES + t(ORB) + t(":A :believes :OUT") + world(":OUT", t(":B :believes :IN")) + world(":IN", t(ORB))
			+ t(":S a dec:sharedWorld") + world(":S", t(":Y :denies :OUT")) + CONJECTURE);
		assertEquals(Set.of(), contradictions(h).stream().filter(c -> c.matches("(.+) vs \\1")).collect(java.util.stream.Collectors.toSet()));
		assertTrue(circleOf(h, "urn:example:OUT"), () -> h.circles().toString());
	}
}
