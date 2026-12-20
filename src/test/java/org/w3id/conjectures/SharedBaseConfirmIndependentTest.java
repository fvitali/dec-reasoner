/*
 * SPDX-License-Identifier: MIT
 * SharedBaseConfirmIndependentTest.java - the local confirmation of the violations of the cut validation: same answers as the whole validation, and the whole is validated again only where it must be.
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
import org.apache.jena.graph.NodeFactory;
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
 * What the contract of the cut validation says: the verdict of the cut validation and the nodes that its report blames are
 * the ones of the validation of the whole union, with {@code dec.opt.slicing.sharedBase} on and off, for RDFS, OWL Micro, Mini and Full. And the part that the switch changes: with a plain
 * schema (sub-classes, sub-properties, domains, ranges, disjointnesses, equivalences, inverses, typings of properties) no whole graph is validated again to confirm a violation; for Mini and Full with
 * a restriction or an enumeration it is, once; for RDFS and Micro it is never. Unions are generated with many violations in different pieces of the same union ({@link SharedBaseWorlds}).
 * {@code -Dindependent.seeds=N} sets how many unions each case has (12 by default). The properties of the cut are always all set here.
 */
class SharedBaseConfirmIndependentTest {
	private static final int SEEDS = Integer.getInteger("independent.seeds", 12);
	private Map<String, String> before;

	private String witnessesBefore;

	/** These tests say what the refusal of the witnesses does: the default is certify since E08-T125a (sixth part). */
	@org.junit.jupiter.api.BeforeEach
	void refuseTheWitnesses() {
		witnessesBefore = Slicing.witnesses;
		Slicing.witnesses = "refuse";
	}

	@org.junit.jupiter.api.AfterEach
	void certifyAgain() {
		Slicing.witnesses = witnessesBefore;
	}

	@AfterEach
	void restore() {
		if (before != null) {
			SharedBaseKit.restore(before);
		}
		EvaluationStats.end();
	}

	private void use(Map<String, String> values) {
		Map<String, String> was = SharedBaseKit.apply(values);
		if (before == null) {
			before = was;
		}
	}

	static Stream<Arguments> cases() {
		List<Arguments> all = new ArrayList<>();
		for (int profile = 0; profile < SharedBaseKit.PROFILES.length; profile++) {
			for (Flavor flavor : Flavor.values()) {
				for (Place place : Place.values()) {
					all.add(Arguments.of(profile, flavor, place));
				}
			}
		}
		return all.stream();
	}

	static Stream<Arguments> profiles() {
		return Stream.of(0, 1, 2, 3).map(Arguments::of);
	}

	/** What one union gave. */
	private record Sample(Pair pair, boolean closed, Whole whole, Cut on, Cut off) {
		String describe() {
			return pair.name() + (closed ? " closed" : " raw") + ": whole " + whole.valid() + " " + whole.blamed() + ", on " + on.valid() + " " + on.blamed() + ", off " + off.valid() + " " + off.blamed()
				+ "\n  first: " + pair.first().replace("\n", " ") + "\n  second: " + pair.second().replace("\n", " ");
		}
	}

	/** The unions of a case, validated whole by Jena, cut with sharedBase on and cut with it off. Unions on which Jena itself does not repeat its answer are left out. */
	private List<Sample> samples(int profile, Flavor flavor, Place place, boolean[] flaky) {
		List<Sample> samples = new ArrayList<>();
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		for (int seed = 0; seed < SEEDS; seed++) {
			Pair pair = SharedBaseWorlds.pair(seed, flavor, place, 6 + seed % 6, 20 + (seed * 13) % 60);
			boolean closed = seed % 2 == 0;
			Graph[] graphs = pair.graphs();
			if (closed) {
				graphs = new Graph[] { SharedBaseKit.closure(backend, graphs[0]), SharedBaseKit.closure(backend, graphs[1]) };
			}
			Graph thin = SharedBaseKit.thin(backend, graphs);
			Whole whole;
			try {
				whole = SharedBaseKit.whole(backend, thin);
				if (!whole.equals(SharedBaseKit.whole(backend, thin))) {
					flaky[0] = true;
					continue;
				}
			} catch (RuntimeException e) {
				continue;
			}
			boolean asked = seed % 3 != 0;
			use(SharedBaseKit.cutting(true));
			Cut on = SharedBaseKit.cut(backend, List.of(graphs), asked);
			use(SharedBaseKit.cutting(false));
			Cut off = SharedBaseKit.cut(backend, List.of(graphs), asked);
			samples.add(new Sample(pair, closed, whole, on, off));
		}
		return samples;
	}

	/**
	 * Full with a restriction that makes witnesses (someValuesFrom, minCardinality, cardinality) is not cut any more ({@code dec.opt.slicing.witnesses=refuse}): every union is declined for that
	 * reason, with the switch on and off, and the whole validation answers. Returns true when the case is this one and has been checked.
	 */
	private boolean checkWitnessRefusal(int profile, Flavor flavor, List<Sample> samples) {
		if (profile != 3 || flavor != Flavor.RESTRICTED) {
			return false;
		}
		assertFalse(samples.isEmpty(), "no union was generated");
		for (Sample sample : samples) {
			for (Cut c : List.of(sample.on(), sample.off())) {
				assertTrue(c.declined() != null && c.declined().contains("makes witnesses"), "Full with witnesses is not cut: " + sample.describe() + " declined " + c.declined());
			}
		}
		return true;
	}

	/** The verdict and the nodes blamed of the cut validation are the whole union's, with the switch on and off; and what the report says is the whole union's. */
	@ParameterizedTest(name = "{0} {1} {2}")
	@MethodSource("cases")
	void theCutAnswersAsTheWholeUnionWithTheSwitchOnAndOff(int profile, Flavor flavor, Place place) {
		boolean[] flaky = { false };
		List<Sample> samples = samples(profile, flavor, place, flaky);
		if (checkWitnessRefusal(profile, flavor, samples)) {
			return;
		}
		List<String> problems = new ArrayList<>();
		int cut = 0;
		int invalid = 0;
		int valid = 0;
		for (Sample sample : samples) {
			for (Cut c : List.of(sample.on(), sample.off())) {
				if (c.declined() != null) {
					continue;
				}
				cut++;
				if (c.valid() != sample.whole().valid()) {
					problems.add("verdict " + sample.describe());
				} else if (!c.valid() && !c.blamed().equals(sample.whole().blamed())) {
					problems.add("blamed " + sample.describe());
				} else if (!c.valid() && !c.errors().equals(sample.whole().errors())) {
					problems.add("report " + sample.describe() + "\n  only in the whole " + minus(sample.whole().errors(), c.errors()) + "\n  only in the cut " + minus(c.errors(), sample.whole().errors()));
				}
			}
			if (sample.on().declined() == null) {
				invalid += sample.whole().valid() ? 0 : 1;
				valid += sample.whole().valid() ? 1 : 0;
			}
			assertEquals(sample.on().declined() == null, sample.off().declined() == null, "the switch does not decide whether a union is cut: " + sample.describe());
		}
		assertTrue(problems.isEmpty(), SharedBaseKit.NAMES[profile] + " " + problems.size() + " difference(s), the first: " + (problems.isEmpty() ? "" : problems.get(0)));
		assertTrue(cut > 0, SharedBaseKit.NAMES[profile] + " " + flavor + ": no union was cut, so nothing was compared (flaky " + flaky[0] + "; declined: " + samples.stream().map(s -> s.on().declined()).distinct().toList() + ")");
		assertTrue(invalid > 0, SharedBaseKit.NAMES[profile] + " " + flavor + " " + place + ": no cut union was invalid: the unions do not exercise the violations (valid: " + valid + ")");
	}

	/** With a plain schema, and for RDFS and Micro whatever the schema, a violation is not confirmed on the whole graph and no whole union is validated. */
	@ParameterizedTest(name = "{0} {1} {2}")
	@MethodSource("cases")
	void noWholeGraphIsValidatedAgainWhereTheErrorsOfThePiecesAreTheErrorsOfTheUnion(int profile, Flavor flavor, Place place) {
		boolean local = flavor == Flavor.PLAIN || profile <= 1;
		if (!local) {
			return;
		}
		List<Sample> samples = samples(profile, flavor, place, new boolean[1]);
		int invalidCut = 0;
		List<String> problems = new ArrayList<>();
		for (Sample sample : samples) {
			if (sample.on().declined() != null) {
				continue;
			}
			if (sample.on().confirm() != 0 || sample.on().union() != 0) {
				problems.add("on: confirmations " + sample.on().confirm() + ", whole unions " + sample.on().union() + " " + sample.describe());
			}
			if (!sample.whole().valid()) {
				invalidCut++;
				// the control of the test: the mechanism of before, with the switch off, does validate the whole union again for a union that is not valid
				if (sample.off().confirm() < 1) {
					problems.add("off: no confirmation of a union that is not valid " + sample.describe());
				}
			}
		}
		assertTrue(problems.isEmpty(), SharedBaseKit.NAMES[profile] + " " + problems.size() + " problem(s), the first: " + (problems.isEmpty() ? "" : problems.get(0)));
		assertTrue(invalidCut > 0, "no union that is not valid was cut: " + samples.stream().map(s -> s.on().declined()).distinct().toList());
	}

	/** Mini and Full with a restriction or an enumeration in the schema: the violation is confirmed on the whole graph, once. */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("restrictedProfiles")
	void aSchemaWithRestrictionsOrEnumerationsKeepsTheWholeConfirmation(int profile, Place place) {
		List<Sample> samples = samples(profile, Flavor.RESTRICTED, place, new boolean[1]);
		if (checkWitnessRefusal(profile, Flavor.RESTRICTED, samples)) {
			return;
		}
		int invalidCut = 0;
		List<String> problems = new ArrayList<>();
		for (Sample sample : samples) {
			if (sample.on().declined() != null) {
				continue;
			}
			if (!sample.whole().valid()) {
				invalidCut++;
				if (sample.on().confirm() != 1) {
					problems.add("confirmations " + sample.on().confirm() + " (one expected) " + sample.describe());
				}
				if (sample.off().confirm() != 1) {
					problems.add("off: confirmations " + sample.off().confirm() + " (one expected) " + sample.describe());
				}
			} else if (sample.on().confirm() != 0) {
				problems.add("a valid union is confirmed on the whole graph " + sample.describe());
			}
		}
		assertTrue(problems.isEmpty(), SharedBaseKit.NAMES[profile] + " " + problems.size() + " problem(s), the first: " + (problems.isEmpty() ? "" : problems.get(0)));
		assertTrue(invalidCut > 0, "no union that is not valid was cut: " + samples.stream().map(s -> s.on().declined()).distinct().toList());
	}

	private static java.util.Set<String> minus(java.util.Set<String> from, java.util.Set<String> what) {
		java.util.Set<String> left = new java.util.TreeSet<>(from);
		left.removeAll(what);
		return left;
	}

	static Stream<Arguments> restrictedProfiles() {
		List<Arguments> all = new ArrayList<>();
		for (int profile : new int[] { 2, 3 }) {
			for (Place place : Place.values()) {
				all.add(Arguments.of(profile, place));
			}
		}
		return all.stream();
	}

	// ---- the boundary cases

	private static final String SCHEMA = "ex:C1 a owl:Class . ex:C2 a owl:Class . ex:C1 owl:disjointWith ex:C2 . ex:d a owl:DatatypeProperty ; rdfs:range xsd:integer . ";

	private static String inert(String prefix, int count) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; i++) {
			text.append("ex:").append(prefix).append(i).append(" ex:label \"v").append(i).append("\" ; ex:next ex:").append(prefix).append(i + 1).append(" .\n");
		}
		return text.toString();
	}

	/** Two worlds, each valid by itself, that together have a violation: it is found, for every kind of violation the backend knows, with the schema in one of them or in both. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aViolationBornOnlyFromTheUnionOfTwoPartsIsFound(int profile) {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		List<String> problems = new ArrayList<>();
		List<String[]> cases = new ArrayList<>();
		// the range of a datatype is in the first, the value that breaks it in the second
		cases.add(new String[] { "ex:d rdfs:range xsd:integer . " + inert("x", 12), "ex:z ex:d \"abc\" . " + inert("y", 12), "ex:z" });
		cases.add(new String[] { SCHEMA + inert("x", 12) + "ex:z ex:d 12 .", "ex:d a owl:DatatypeProperty . " + inert("y", 12) + "ex:z ex:d \"abc\" .", "ex:z" });
		if (profile > 0) {
			cases.add(new String[] { SCHEMA + inert("x", 12) + "ex:a a ex:C1 .", SCHEMA + inert("y", 12) + "ex:a a ex:C2 .", "ex:a" });
			cases.add(new String[] { SCHEMA + inert("x", 12) + "ex:a a ex:C1 .", inert("y", 12) + "ex:a a ex:C2 .", "ex:a" });
		}
		int found = 0;
		for (String[] c : cases) {
			for (boolean closed : new boolean[] { false, true }) {
				for (boolean asked : new boolean[] { false, true }) {
					Graph first = SlicingKit.parse(c[0]);
					Graph second = SlicingKit.parse(c[1]);
					if (closed) {
						first = SharedBaseKit.closure(backend, first);
						second = SharedBaseKit.closure(backend, second);
					}
					Whole alone1 = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, first));
					Whole alone2 = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, second));
					Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, first, second));
					if (!alone1.valid() || !alone2.valid() || whole.valid()) {
						problems.add("the case is not what it says (first valid " + alone1.valid() + ", second valid " + alone2.valid() + ", union valid " + whole.valid() + "): " + String.join(" | ", c));
						continue;
					}
					use(SharedBaseKit.cutting(true));
					Cut cut = SharedBaseKit.cut(backend, List.of(first, second), asked);
					if (cut.declined() != null) {
						continue;
					}
					found++;
					if (cut.valid() || !cut.blamed().equals(whole.blamed())) {
						problems.add("not found: cut says " + cut.valid() + " " + cut.blamed() + ", whole " + whole.blamed() + " (closed " + closed + ", asked " + asked + "): " + String.join(" | ", c));
					}
					if (cut.confirm() != 0) {
						problems.add("a plain schema and a violation that the union has: the whole graph is validated again " + cut.confirm() + " times: " + String.join(" | ", c));
					}
				}
			}
		}
		assertTrue(problems.isEmpty(), SharedBaseKit.NAMES[profile] + " " + problems.size() + " problem(s), the first: " + (problems.isEmpty() ? "" : problems.get(0)));
		assertTrue(found > 0, "no union was cut");
	}

	/** Many pieces say a violation in the same union, and each is a different node: all of them are in the report, as in the whole union's. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void everyViolationOfEveryPieceIsInTheReport(int profile) {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		StringBuilder first = new StringBuilder(SCHEMA);
		StringBuilder second = new StringBuilder(SCHEMA);
		int violations = 9;
		for (int i = 0; i < violations; i++) {
			// RDFS knows only the datatypes: the nine are datatype violations, some in the first, some in the second, some only together
			first.append("ex:z").append(i).append(i % 3 == 0 ? " ex:d \"bad\" ." : " ex:d 1 .").append('\n');
			second.append("ex:z").append(i).append(i % 3 == 1 ? " ex:d \"bad\" ." : i % 3 == 2 ? " ex:d \"worse\" ." : " ex:d 2 .").append('\n');
			if (profile > 0) {
				first.append("ex:a").append(i).append(" a ex:C1 .\n");
				second.append("ex:a").append(i).append(" a ex:C2 .\n");
			}
		}
		first.append(inert("x", 8));
		second.append(inert("y", 8));
		for (boolean sharedBase : new boolean[] { true, false }) {
			Graph[] graphs = { SlicingKit.parse(first.toString()), SlicingKit.parse(second.toString()) };
			Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
			use(SharedBaseKit.cutting(sharedBase));
			Cut cut = SharedBaseKit.cut(backend, List.of(graphs), true);
			assertNull(cut.declined(), "the union is cut");
			assertFalse(whole.valid());
			assertFalse(cut.valid());
			assertEquals(whole.blamed(), cut.blamed(), "sharedBase " + sharedBase);
			assertTrue(whole.blamed().size() >= 3, "several nodes are blamed: " + whole.blamed());
			assertEquals(whole.errors(), cut.errors(), "sharedBase " + sharedBase);
			assertTrue(cut.pieces() >= 3, "the violations are in different pieces: " + cut.pieces());
			if (sharedBase) {
				assertEquals(0, cut.confirm());
			}
		}
	}

	/** A world that has a violation by itself is a violation of the union too, and of no other node. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aViolationOfOnePartAloneIsThereAndNothingMore(int profile) {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		String bad = profile == 0 ? "ex:z ex:d \"abc\" ." : "ex:z ex:d \"abc\" . ex:a a ex:C1, ex:C2 .";
		Graph first = SlicingKit.parse(SCHEMA + bad + inert("x", 10));
		Graph second = SlicingKit.parse(SCHEMA + inert("y", 10) + "ex:other ex:d 3 .");
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, first, second));
		assertFalse(whole.valid());
		for (boolean asked : new boolean[] { false, true }) {
			use(SharedBaseKit.cutting(true));
			Cut cut = SharedBaseKit.cut(backend, List.of(first, second), asked);
			assertNull(cut.declined());
			assertFalse(cut.valid());
			assertEquals(whole.blamed(), cut.blamed(), "asked " + asked);
			assertFalse(cut.blamed().contains(NodeFactory.createURI("urn:ex:other")));
		}
	}

	/** Nothing in the cut changes a valid union: the verdict stays valid, with no confirmation, for the four backends. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aUnionWithoutViolationsIsValidAndNothingIsValidatedAgain(int profile) {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		Graph first = SlicingKit.parse(SCHEMA + "ex:a a ex:C1 . ex:z ex:d 1 ." + inert("x", 12));
		Graph second = SlicingKit.parse(SCHEMA + "ex:b a ex:C2 . ex:z ex:d 1 ." + inert("y", 12));
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, first, second));
		assertTrue(whole.valid());
		use(SharedBaseKit.cutting(true));
		Cut cut = SharedBaseKit.cut(backend, List.of(first, second), true);
		assertNull(cut.declined());
		assertTrue(cut.valid());
		assertEquals(0, cut.confirm());
		assertEquals(0, cut.union());
	}
}
