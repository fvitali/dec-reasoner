/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationLocalConfirmTest.java - the confirmation of a piece that is not valid by the module of the piece.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.SharedBaseKit.Cut;
import org.w3id.conjectures.SharedBaseKit.Whole;
import org.w3id.conjectures.SharedBaseWorlds.Flavor;
import org.w3id.conjectures.SharedBaseWorlds.Pair;
import org.w3id.conjectures.SharedBaseWorlds.Place;

/**
 * {@value SlicedValidation#LOCAL_CONFIRM_PROPERTY}: a piece that is not valid is taken as an error of the union, with no validation of the union, when the module of schema of the piece is plain; if
 * another piece that is not valid has a module that is not plain the union is validated whole and its report is Jena's. Off when unset. The differential tests run with {@code sharedBase.verify}, which
 * validates the union whole and fails on a difference of verdict or of nodes blamed, and compare with Jena's own report as well.
 * {@code -Dindependent.seeds=N} sets the unions of each case (12 by default).
 */
class SlicedValidationLocalConfirmTest {
	private static final int SEEDS = Integer.getInteger("independent.seeds", 12);
	private static final String LOCAL = SlicedValidation.LOCAL_CONFIRM_PROPERTY;
	private Map<String, String> before;
	private String localBefore;

	/** the refusal for the restrictions that make witnesses is not what this test is about (the local confirmation); the cases of the refusal are in {@link SlicingWitnessRefusalTest}. */
	private static final String WITNESSES = Slicing.witnesses;

	@AfterEach
	void restore() {
		Slicing.witnesses = WITNESSES;
		if (before != null) {
			SharedBaseKit.restore(before);
		}
		if (localBefore == null) {
			System.clearProperty(LOCAL);
		} else {
			System.setProperty(LOCAL, localBefore);
		}
		System.clearProperty(SlicedValidation.SHARED_VERIFY_PROPERTY);
		EvaluationStats.end();
	}

	/** The cut at every size with the local confirmation as given (null: not set), and the verification of the union on or off. */
	private void use(String local, boolean verify) {
		Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
		if (before == null) {
			before = was;
			localBefore = System.getProperty(LOCAL);
		}
		if (local == null) {
			System.clearProperty(LOCAL);
		} else {
			System.setProperty(LOCAL, local);
		}
		if (verify) {
			System.setProperty(SlicedValidation.SHARED_VERIFY_PROPERTY, "true");
		} else {
			System.clearProperty(SlicedValidation.SHARED_VERIFY_PROPERTY);
		}
	}

	/** A plain schema: two disjoint classes, and a third pair; and a restriction on a value in a corner of the schema that the other terms do not reach. */
	private static final String PLAIN = "ex:C1 a owl:Class . ex:C2 a owl:Class . ex:C1 owl:disjointWith ex:C2 . ex:D1 a owl:Class . ex:D2 a owl:Class . ex:D1 owl:disjointWith ex:D2 . ";
	private static final String CORNER = "ex:R a owl:Class . ex:R rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:rp ; owl:hasValue ex:rv ] . ";
	/** The restriction is on a class that two of the disjoint ones reach. */
	private static final String REACHED = "ex:E1 a owl:Class . ex:E2 a owl:Class . ex:E1 owl:disjointWith ex:E2 . ex:E1 rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:ep ; owl:hasValue ex:ev ] . ";

	private static String inert(String prefix, int count) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; i++) {
			text.append("ex:").append(prefix).append(i).append(" ex:label \"v").append(i).append("\" ; ex:next ex:").append(prefix).append(i + 1).append(" .\n");
		}
		return text.toString();
	}

	static Stream<Arguments> miniAndFull() {
		return Stream.of(Arguments.of(2), Arguments.of(3));
	}

	private record Outcome(Whole whole, Cut cut) {
	}

	private Outcome run(int profile, String local, boolean verify, String first, String second) {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		Graph[] graphs = { SlicingKit.parse(first), SlicingKit.parse(second) };
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
		// the option is on when unset (sixth part): the control of "without" is the value false
		local = local == null ? "false" : local;
		if (verify) {
			// the verification validates the union whole inside and fails on a difference; its own confirmation is not what is counted below
			use(local, true);
			SharedBaseKit.cut(backend, List.of(graphs), false);
		}
		use(local, false);
		Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
		return new Outcome(whole, cut);
	}

	/** The schema of the union has a restriction, the pieces that are not valid have plain modules: no whole graph is validated, the answer is Jena's. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("miniAndFull")
	void aPieceWithAPlainModuleIsTakenEvenIfTheSchemaOfTheUnionIsNot(int profile) {
		String first = PLAIN + CORNER + "ex:a a ex:C1 .\n" + inert("x", 10);
		String second = PLAIN + CORNER + "ex:a a ex:C2 .\n ex:b a ex:D1 .\n" + inert("y", 10);
		Outcome off = run(profile, null, false, first, second);
		Outcome on = run(profile, "true", true, first, second);
		assertNull(on.cut().declined(), "the union is cut");
		assertFalse(on.whole().valid());
		assertFalse(on.cut().valid());
		assertEquals(on.whole().blamed(), on.cut().blamed());
		assertEquals(on.whole().errors(), on.cut().errors());
		assertEquals(1, off.cut().confirm(), "control: without the option the union is validated whole, once");
		assertEquals(0, on.cut().confirm(), "with the option it is not");
	}

	/** Several pieces that are not valid, all with plain modules: the report has the nodes of all of them. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("miniAndFull")
	void severalPiecesThatAreNotValidAreAllInTheReport(int profile) {
		StringBuilder first = new StringBuilder(PLAIN + CORNER);
		StringBuilder second = new StringBuilder(PLAIN + CORNER);
		for (int i = 0; i < 6; i++) {
			first.append("ex:a").append(i).append(" a ex:C1 .\n");
			second.append("ex:a").append(i).append(" a ex:C2 .\n");
			first.append("ex:b").append(i).append(" a ex:D1 .\n");
			second.append("ex:b").append(i).append(i % 2 == 0 ? " a ex:D2 .\n" : " a ex:D1 .\n");
		}
		first.append(inert("x", 8));
		second.append(inert("y", 8));
		Outcome on = run(profile, "true", true, first.toString(), second.toString());
		assertNull(on.cut().declined());
		assertFalse(on.cut().valid());
		assertTrue(on.whole().blamed().size() >= 9, "many nodes: " + on.whole().blamed());
		assertEquals(on.whole().blamed(), on.cut().blamed());
		assertEquals(on.whole().errors(), on.cut().errors());
		assertEquals(0, on.cut().confirm());
		assertTrue(on.cut().pieces() >= 9, "the nodes are in different pieces: " + on.cut().pieces());
	}

	/** One piece that is not valid has a restriction in its module, another has not: the union is validated whole, once, and the report is Jena's. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("miniAndFull")
	void aPieceWhoseModuleIsNotPlainBringsTheWholeConfirmation(int profile) {
		String first = PLAIN + REACHED + "ex:a a ex:C1 .\n ex:e a ex:E1 .\n" + inert("x", 10);
		String second = PLAIN + REACHED + "ex:a a ex:C2 .\n ex:e a ex:E2 .\n" + inert("y", 10);
		Outcome on = run(profile, "true", true, first, second);
		assertNull(on.cut().declined());
		assertFalse(on.cut().valid());
		assertEquals(on.whole().blamed(), on.cut().blamed());
		assertEquals(on.whole().errors(), on.cut().errors());
		assertEquals(1, on.cut().confirm(), "a piece that is not valid has a restriction in its module");
	}

	/** Off (unset, false, or any other value), and with the property of the confirmation of the pieces off, nothing changes. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("miniAndFull")
	void withoutTheOptionTheUnionIsValidatedWhole(int profile) {
		String first = PLAIN + CORNER + "ex:a a ex:C1 .\n" + inert("x", 10);
		String second = PLAIN + CORNER + "ex:a a ex:C2 .\n" + inert("y", 10);
		for (String value : new String[] { "false", "off", "yes" }) {
			Outcome off = run(profile, value, false, first, second);
			assertEquals(1, off.cut().confirm(), "value " + value);
			assertEquals(off.whole().blamed(), off.cut().blamed());
		}
		Outcome noConfirm = run(profile, "true", false, first, second);
		assertEquals(0, noConfirm.cut().confirm(), "true: taken");
		System.setProperty(SlicedValidation.SHARED_CONFIRM_PROPERTY, "false");
		try {
			Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
			Cut cut = SharedBaseKit.cut(backend, List.of(SlicingKit.parse(first), SlicingKit.parse(second)), false);
			assertEquals(1, cut.confirm(), "sharedBase.confirm=false turns it off too");
		} finally {
			System.clearProperty(SlicedValidation.SHARED_CONFIRM_PROPERTY);
		}
	}

	/** A valid union is valid, whatever the option says, and not confirmed. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("miniAndFull")
	void aValidUnionIsStillValid(int profile) {
		Outcome on = run(profile, "true", true, PLAIN + REACHED + "ex:a a ex:C1 .\n ex:e a ex:E1 .\n" + inert("x", 10), PLAIN + REACHED + "ex:b a ex:C2 .\n ex:f a ex:E2 .\n" + inert("y", 10));
		assertTrue(on.whole().valid());
		assertTrue(on.cut().valid());
		assertEquals(0, on.cut().confirm());
	}

	static Stream<Arguments> generated() {
		List<Arguments> all = new ArrayList<>();
		for (int profile : new int[] { 2, 3 }) {
			for (Flavor flavor : Flavor.values()) {
				for (Place place : Place.values()) {
					all.add(Arguments.of(profile, flavor, place));
				}
			}
		}
		return all.stream();
	}

	/**
	 * The differential: the unions generated by {@link SharedBaseWorlds} (a plain schema or a schema with restrictions, in both worlds or in one), cut with the option on and the union verified
	 * whole inside ({@code sharedBase.verify}): the verdict, the nodes blamed and the errors are Jena's, and the confirmation is made in no more unions than without the option.
	 */
	@ParameterizedTest(name = "{0} {1} {2}")
	@MethodSource("generated")
	void generatedUnionsAnswerAsTheWholeUnion(int profile, Flavor flavor, Place place) {
		Slicing.witnesses = "fine";
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		int compared = 0;
		int saved = 0;
		int invalid = 0;
		List<String> problems = new ArrayList<>();
		for (int seed = 0; seed < SEEDS; seed++) {
			Pair pair = SharedBaseWorlds.pair(seed, flavor, place, 6 + seed % 6, 20 + (seed * 13) % 60);
			Graph[] graphs = pair.graphs();
			if (seed % 2 == 0) {
				graphs = new Graph[] { SharedBaseKit.closure(backend, graphs[0]), SharedBaseKit.closure(backend, graphs[1]) };
			}
			Whole whole;
			try {
				whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
				if (!whole.equals(SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs)))) {
					continue;
				}
			} catch (RuntimeException e) {
				continue;
			}
			boolean asked = seed % 3 != 0;
			use(null, false);
			Cut off = SharedBaseKit.cut(backend, List.of(graphs), asked);
			use("true", true);
			try {
				SharedBaseKit.cut(backend, List.of(graphs), asked);
			} catch (IllegalStateException e) {
				problems.add("verify " + e.getMessage() + " " + pair.name());
				continue;
			}
			use("true", false);
			Cut on = SharedBaseKit.cut(backend, List.of(graphs), asked);
			if (on.declined() != null) {
				continue;
			}
			compared++;
			invalid += whole.valid() ? 0 : 1;
			if (on.valid() != whole.valid() || !on.valid() && (!on.blamed().equals(whole.blamed()) || !on.errors().equals(whole.errors()))) {
				problems.add("answer " + pair.name() + ": whole " + whole.valid() + " " + whole.blamed() + ", on " + on.valid() + " " + on.blamed());
			}
			if (on.confirm() > off.confirm()) {
				problems.add("more confirmations with the option " + pair.name());
			}
			saved += off.confirm() > on.confirm() ? 1 : 0;
		}
		assertTrue(problems.isEmpty(), SharedBaseKit.NAMES[profile] + " " + flavor + " " + place + ": " + problems.size() + " problem(s), the first: " + (problems.isEmpty() ? "" : problems.get(0)));
		assertTrue(compared > 0, "no union was cut");
		System.out.println("LOCALCONFIRM " + SharedBaseKit.NAMES[profile] + " " + flavor + " " + place + ": compared " + compared + ", not valid " + invalid + ", confirmations saved " + saved);
	}

	/** The variant {@code whole} (not proved) on the same unions: its answers are compared with Jena's as well; a difference here is a finding, not a failure of the proved subset. */
	@ParameterizedTest(name = "{0} {1} {2}")
	@MethodSource("generated")
	void theUnprovedVariantIsComparedToo(int profile, Flavor flavor, Place place) {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		int compared = 0;
		List<String> problems = new ArrayList<>();
		for (int seed = 0; seed < SEEDS; seed++) {
			Pair pair = SharedBaseWorlds.pair(seed, flavor, place, 6 + seed % 6, 20 + (seed * 13) % 60);
			Graph[] graphs = pair.graphs();
			if (seed % 2 == 0) {
				graphs = new Graph[] { SharedBaseKit.closure(backend, graphs[0]), SharedBaseKit.closure(backend, graphs[1]) };
			}
			Whole whole;
			try {
				whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
				if (!whole.equals(SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs)))) {
					continue;
				}
			} catch (RuntimeException e) {
				continue;
			}
			use("whole", false);
			Cut on = SharedBaseKit.cut(backend, List.of(graphs), seed % 3 != 0);
			if (on.declined() != null) {
				continue;
			}
			compared++;
			if (on.valid() != whole.valid() || !on.valid() && !on.blamed().equals(whole.blamed())) {
				problems.add(pair.name() + ": whole " + whole.valid() + " " + whole.blamed() + ", variant " + on.valid() + " " + on.blamed());
			}
		}
		System.out.println("LOCALCONFIRM-WHOLE " + SharedBaseKit.NAMES[profile] + " " + flavor + " " + place + ": compared " + compared + ", differences " + problems.size());
		assertTrue(problems.isEmpty(), "variant whole: " + problems.size() + " difference(s), the first: " + (problems.isEmpty() ? "" : problems.get(0)));
	}

	/** The option is on when unset (sixth part): the union is not validated whole. */
	@Test
	void theOptionIsOnByDefault() {
		assertEquals("dec.opt.slicing.sharedBase.localConfirm", SlicedValidation.LOCAL_CONFIRM_PROPERTY);
		String value = System.getProperty(LOCAL);
		if (value == null) {
			Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
			Graph a = SlicingKit.parse(PLAIN + CORNER + "ex:a a ex:C1 .\n" + inert("x", 10));
			Graph b = SlicingKit.parse(PLAIN + CORNER + "ex:a a ex:C2 .\n" + inert("y", 10));
			// unset: use() would give "false" through run(); here the property is cleared
			Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
			System.clearProperty(LOCAL);
			try {
				assertEquals(0, SharedBaseKit.cut(backend, List.of(a, b), false).confirm());
			} finally {
				SharedBaseKit.restore(was);
			}
		}
	}
}
