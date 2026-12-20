/*
 * SPDX-License-Identifier: MIT
 * ValidationCostGateIndependentTest.java - whatever times the cost gate is given, the validation says what the whole graph says.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The two paths of a validation, the cut in pieces and the whole graph, give the same verdict (the contract of {@link SlicedValidation}, {@code docs/paper/progetto-slicing-completo.md} §5.2,
 * and the invariant of the slicing in {@code docs/invarianti.md}), and for a graph that is not valid the report of Jena on the whole graph. So what {@link ValidationCostGate} believes of
 * the costs can only change the time: it is made to believe the worst, and the verdicts are compared with those of Jena on the whole graph. The gate has no point to give it the times, so they
 * are given through its own methods ({@code record} with the numbers that the test chooses, on the instance that a {@link SlicedValidation} holds) before each validation: that the gate is
 * always wrong, wrong by turns, probing at every call, and given garbage (zero, enormous). The first part tests the gate by what its documentation promises, with the numbers of the test.
 */
class ValidationCostGateIndependentTest {
	private static final String EX = "urn:example:independent:";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final Node TYPE = NodeFactory.createURI(RDF + "type");

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final List<String> PROPERTIES = List.of(Slicing.PROPERTY, Slicing.MIN_PROPERTY, Slicing.MAX_SLICE_PROPERTY, SlicedValidation.AUTO_PROPERTY, ValidationCostGate.PROPERTY, SlicedValidation.PROPERTY,
		SlicedValidation.FULL_PROPERTY);

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(SlicedValidation.PROPERTY, "true");
		System.setProperty(Slicing.MIN_PROPERTY, "1");
		System.setProperty(Slicing.MAX_SLICE_PROPERTY, "1");
		System.clearProperty(SlicedValidation.AUTO_PROPERTY);
		System.clearProperty(ValidationCostGate.PROPERTY);
		System.clearProperty(SlicedValidation.FULL_PROPERTY);
		EvaluationStats.begin();
	}

	@AfterEach
	void restore() {
		PROPERTIES.forEach(System::clearProperty);
		SlicedValidation.observer = null;
		SlicedValidation.declined = null;
		EvaluationStats.end();
	}

	// ---- the gate by its documentation

	private static ValidationCostGate.Choice whole() {
		return new ValidationCostGate.Choice(ValidationCostGate.Path.WHOLE, false);
	}

	private static ValidationCostGate.Choice cut() {
		return new ValidationCostGate.Choice(ValidationCostGate.Path.CUT, false);
	}

	/** Runs the trial of a class as the documentation says it goes: three graphs whole and then three cut, with the given times. */
	private static void trial(ValidationCostGate gate, int statements, long wholeNanos, long cutNanos) {
		for (int i = 0; i < 3; i++) {
			ValidationCostGate.Choice choice = gate.choose(statements);
			assertEquals(ValidationCostGate.Path.WHOLE, choice.path(), "graph " + i + " of the trial is validated whole");
			assertTrue(choice.trial());
			assertFalse(choice.probe());
			gate.record(statements, choice, wholeNanos);
		}
		for (int i = 0; i < 3; i++) {
			ValidationCostGate.Choice choice = gate.choose(statements);
			assertEquals(ValidationCostGate.Path.CUT, choice.path(), "graph " + (3 + i) + " of the trial is cut");
			assertTrue(choice.trial());
			gate.record(statements, choice, cutNanos);
		}
	}

	@Test
	void theFirstThreeGraphsOfAClassAreWholeAndTheNextThreeAreCut() {
		ValidationCostGate gate = new ValidationCostGate();
		trial(gate, 100, 1_000, 500);
		ValidationCostGate.Choice seventh = gate.choose(100);
		assertFalse(seventh.trial(), "the trial is over");
		assertEquals(ValidationCostGate.Path.CUT, seventh.path(), "the cut cost half: it is on");
	}

	@Test
	void theCutIsOffWhenItCostsMoreThanTheWhole() {
		ValidationCostGate gate = new ValidationCostGate();
		trial(gate, 100, 1_000, 5_000);
		for (int i = 0; i < 50; i++) {
			ValidationCostGate.Choice choice = gate.choose(100);
			assertEquals(ValidationCostGate.Path.WHOLE, choice.path());
			assertFalse(choice.trial());
			gate.record(100, choice, 1_000);
		}
	}

	@Test
	void theClassesAreIndependentAndAreByTheLogarithmOfTheStatements() {
		ValidationCostGate gate = new ValidationCostGate();
		trial(gate, 64, 1_000, 5_000);
		// 64 and 127 are in one class (2^6 to 2^7 - 1): its trial is over
		assertFalse(gate.choose(127).trial());
		// 128 and 1 are in other classes: their trials begin with a whole graph, whatever happened to 64
		ValidationCostGate.Choice other = gate.choose(128);
		assertTrue(other.trial());
		assertEquals(ValidationCostGate.Path.WHOLE, other.path());
		ValidationCostGate.Choice small = gate.choose(1);
		assertTrue(small.trial());
		assertEquals(ValidationCostGate.Path.WHOLE, small.path());
	}

	@Test
	void aClassStartsOffAndTheTrialTurnsItOnOnlyAtNineTenthsOfTheWhole() {
		// docs/paper/diagnosi-controllo-coppie.md 9.2, rule 2: "una classe parte spenta e la prova la decide", on at C <= 0.9 W
		ValidationCostGate between = new ValidationCostGate();
		trial(between, 100, 1_000, 950);
		assertEquals(ValidationCostGate.Path.WHOLE, between.choose(100).path(), "C = 0.95 W after the trial: not at 0.9 W, so it stays off");
		ValidationCostGate below = new ValidationCostGate();
		trial(below, 100, 1_000, 900);
		assertEquals(ValidationCostGate.Path.CUT, below.choose(100).path(), "C = 0.9 W: on");
	}

	/** One graph through the gate: a periodic try of the other path is let through (and costs what its path costs); any other graph must go the way that is expected. */
	private static void step(ValidationCostGate gate, ValidationCostGate.Path expected, long wholeNanos, long cutNanos, String when) {
		ValidationCostGate.Choice choice = gate.choose(100);
		if (!choice.probe()) {
			assertEquals(expected, choice.path(), when);
		}
		gate.record(100, choice, choice.path() == ValidationCostGate.Path.WHOLE ? wholeNanos : cutNanos);
	}

	@Test
	void turnedOnItStaysOnWhileTheCutCostsLessThanTheWholeAndGoesOffAboveIt() {
		ValidationCostGate gate = new ValidationCostGate();
		trial(gate, 100, 1_000, 500);
		// the cut gets dearer, to 990 (under the whole): still on
		for (int i = 0; i < 80; i++) {
			step(gate, ValidationCostGate.Path.CUT, 1_000, 990, "C below W: on, step " + i);
		}
		// dearer than the whole (1,100 against 1,000): off
		boolean off = false;
		for (int i = 0; i < 100 && !off; i++) {
			ValidationCostGate.Choice choice = gate.choose(100);
			off = choice.path() == ValidationCostGate.Path.WHOLE && !choice.probe();
			gate.record(100, choice, choice.path() == ValidationCostGate.Path.WHOLE ? 1_000 : 1_100);
		}
		assertTrue(off, "the cut costs 1,100 against the whole at 1,000: off");
	}

	@Test
	void turnedOffItComesBackOnOnlyAtNineTenthsOfTheWhole() {
		ValidationCostGate gate = new ValidationCostGate();
		trial(gate, 100, 1_000, 1_100);
		// the whole gets dearer, 1,200: the cut (1,100) is below the whole but not at 0.9 of it (1,080): it stays off, the tries of the cut included
		for (int i = 0; i < 150; i++) {
			step(gate, ValidationCostGate.Path.WHOLE, 1_200, 1_100, "C below W but above 0.9 W: it does not come back on, step " + i);
		}
		// whole at 1,400: 0.9 * 1,400 = 1,260 >= cut (1,100): on again
		boolean on = false;
		for (int i = 0; i < 300 && !on; i++) {
			ValidationCostGate.Choice choice = gate.choose(100);
			on = choice.path() == ValidationCostGate.Path.CUT && !choice.probe();
			gate.record(100, choice, choice.path() == ValidationCostGate.Path.WHOLE ? 1_400 : 1_100);
		}
		assertTrue(on, "the cut costs under nine tenths of the whole: on again");
	}

	@Test
	void theOtherPathIsTriedOnceTheTimeSpentOnTheChosenOneIsTwentyTimesTheCostOfTheOther() {
		ValidationCostGate gate = new ValidationCostGate();
		trial(gate, 100, 1_000_000, 1_000);
		int cuts = 0;
		ValidationCostGate.Choice probe = null;
		for (int i = 0; i < 100_000 && probe == null; i++) {
			ValidationCostGate.Choice choice = gate.choose(100);
			if (choice.probe()) {
				probe = choice;
			} else {
				assertEquals(ValidationCostGate.Path.CUT, choice.path());
				cuts++;
				gate.record(100, choice, 1_000);
			}
		}
		assertNotNull(probe, "the whole is tried at some point");
		assertEquals(ValidationCostGate.Path.WHOLE, probe.path());
		// 20 * 1,000,000 / 1,000 = 20,000 cuts of 1,000 ns have been spent (the six of the trial do not count)
		assertTrue(cuts >= 19_990 && cuts <= 20_010, "probe after " + cuts + " cuts");
		gate.record(100, probe, 1_000_000);
		// the clock of the spent time starts again: no probe for another stretch
		for (int i = 0; i < 1_000; i++) {
			ValidationCostGate.Choice choice = gate.choose(100);
			assertFalse(choice.probe());
			gate.record(100, choice, 1_000);
		}
	}

	@Test
	void theTriesOfTheOtherPathCostAtMostAFifthOfTheTimeSpentOnTheChosenOne() {
		for (long[] costs : new long[][] { { 1_000_000, 1_000 }, { 1_000, 1_000_000 }, { 1_000, 900 }, { 5_000, 4_000 } }) {
			ValidationCostGate gate = new ValidationCostGate();
			trial(gate, 500, costs[0], costs[1]);
			double chosenTime = 0;
			double probeTime = 0;
			for (int i = 0; i < 300_000; i++) {
				ValidationCostGate.Choice choice = gate.choose(500);
				long nanos = choice.path() == ValidationCostGate.Path.WHOLE ? costs[0] : costs[1];
				if (choice.probe()) {
					probeTime += nanos;
				} else {
					chosenTime += nanos;
				}
				gate.record(500, choice, nanos);
			}
			assertTrue(probeTime <= 0.055 * (chosenTime + probeTime), "whole " + costs[0] + ", cut " + costs[1] + ": tries " + probeTime + " of " + (chosenTime + probeTime));
		}
	}

	@Test
	void garbageTimesNeverBreakTheGate() {
		long[] garbage = { 0, 1, 7, 1_000, 1_000_000_000L, Long.MAX_VALUE / 4, Long.MAX_VALUE / 2, Long.MAX_VALUE };
		for (long seed = 0; seed < 20; seed++) {
			Random random = new Random(seed);
			ValidationCostGate gate = new ValidationCostGate();
			for (int i = 0; i < 5_000; i++) {
				int statements = random.nextInt(4) == 0 ? 0 : 1 + random.nextInt(1 << (1 + random.nextInt(20)));
				ValidationCostGate.Choice choice = gate.choose(statements);
				assertNotNull(choice);
				assertNotNull(choice.path());
				switch (random.nextInt(4)) {
					case 0 -> gate.record(statements, choice, garbage[random.nextInt(garbage.length)]);
					case 1 -> gate.sampleWhole(statements, garbage[random.nextInt(garbage.length)]);
					case 2 -> gate.record(statements, choice, 1 + random.nextInt(2_000));
					default -> assertTrue(gate.wholeCost(statements) >= 0);
				}
			}
		}
	}

	@Test
	void threadsThatAskAtTheSameTimeDoNotAllTakePartInTheTrial() throws Exception {
		for (int round = 0; round < 20; round++) {
			ValidationCostGate gate = new ValidationCostGate();
			AtomicInteger wholeTrials = new AtomicInteger();
			AtomicInteger cutTrials = new AtomicInteger();
			AtomicReference<Throwable> failed = new AtomicReference<>();
			ExecutorService pool = Executors.newFixedThreadPool(8);
			try {
				List<Future<?>> futures = new ArrayList<>();
				for (int thread = 0; thread < 8; thread++) {
					int seed = round * 8 + thread;
					futures.add(pool.submit(() -> {
						Random random = new Random(seed);
						try {
							for (int i = 0; i < 400; i++) {
								ValidationCostGate.Choice choice = gate.choose(300);
								if (choice.trial()) {
									(choice.path() == ValidationCostGate.Path.WHOLE ? wholeTrials : cutTrials).incrementAndGet();
								}
								Thread.onSpinWait();
								gate.record(300, choice, 1 + random.nextInt(100_000));
							}
						} catch (Throwable e) {
							failed.compareAndSet(null, e);
						}
					}));
				}
				for (Future<?> future : futures) {
					future.get();
				}
			} finally {
				pool.shutdownNow();
			}
			assertEquals(null, failed.get(), String.valueOf(failed.get()));
			assertEquals(3, wholeTrials.get(), "three graphs of the class are validated whole for the trial, however many threads ask");
			assertEquals(3, cutTrials.get(), "and three cut");
			assertFalse(gate.choose(300).trial());
		}
	}

	@Test
	void theGateIsOffWithEitherProperty() {
		assertTrue(ValidationCostGate.enabled());
		System.setProperty(ValidationCostGate.PROPERTY, "false");
		assertFalse(ValidationCostGate.enabled());
		System.clearProperty(ValidationCostGate.PROPERTY);
		System.setProperty(SlicedValidation.AUTO_PROPERTY, "false");
		assertFalse(ValidationCostGate.enabled());
		System.setProperty(SlicedValidation.AUTO_PROPERTY, "true");
		assertTrue(ValidationCostGate.enabled());
	}

	// ---- the verdicts with a gate that is wrong

	/** What the gate is made to believe before each validation. */
	enum Hostile {
		/** A fresh gate that believes the cut is far cheaper than the whole: it cuts everything, probes never. */
		ALWAYS_CUT,
		/** A fresh gate that believes the whole is far cheaper: it never cuts. */
		ALWAYS_WHOLE,
		/** A fresh gate, believing one then the other from one graph to the next. */
		ALTERNATING,
		/** One gate, with garbage times (zero, enormous, between) recorded before each graph. */
		GARBAGE,
		/** One gate, with the times it takes (the trial of three and three, then its own decisions). */
		HONEST,
		/** Cut on every graph, as with {@code dec.opt.slicing.costGate=false}. */
		GATE_OFF
	}

	private static Node ex(String name) {
		return NodeFactory.createURI(EX + name);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static Triple t(String s, String p, String o) {
		return t(ex(s), NodeFactory.createURI(p.contains(":") ? p : EX + p), ex(o));
	}

	private static Triple type(String s, String c) {
		return t(ex(s), TYPE, ex(c));
	}

	/** A graph and the two parts that it is made of: some are valid whole and some are valid in parts but not together, and some are not valid alone. */
	record Case(String name, Graph thin, List<Graph> parts) {
	}

	private static Graph graph(List<Triple> triples) {
		Graph graph = GraphFactory.createDefaultGraph();
		triples.forEach(graph::add);
		return graph;
	}

	static Case caseOf(long seed) {
		Random random = new Random(seed * 31 + 7);
		List<Triple> a = new ArrayList<>();
		List<Triple> b = new ArrayList<>();
		int archetype = (int) (seed % 7);
		a.add(t(ex("Bird"), NodeFactory.createURI(OWL + "disjointWith"), ex("Fish")));
		a.add(t(ex("Bird"), NodeFactory.createURI(RDFS + "subClassOf"), ex("Animal")));
		b.add(t(ex("Fish"), NodeFactory.createURI(RDFS + "subClassOf"), ex("Animal")));
		int inert = 4 + random.nextInt(60);
		for (int i = 0; i < inert; i++) {
			// each inert item is wholly in one part: with the parts valid alone the groups of a part need no validation in the union
			List<Triple> part = random.nextBoolean() ? a : b;
			part.add(type("thing" + i, "Class" + random.nextInt(6)));
			part.add(t("thing" + i, "label", "value" + i));
			if (i > 0 && random.nextInt(4) == 0) {
				part.add(t("thing" + i, "partOf", "thing" + i));
			}
		}
		switch (archetype) {
			case 0 -> {
				a.add(type("flipper", "Bird"));
				b.add(type("nemo", "Fish"));
			}
			case 1 -> {
				a.add(type("flipper", "Bird"));
				b.add(type("flipper", "Fish"));
			}
			case 2 -> {
				a.add(t(ex("wings"), TYPE, NodeFactory.createURI(OWL + "FunctionalProperty")));
				a.add(t(ex("wings"), TYPE, NodeFactory.createURI(OWL + "DatatypeProperty")));
				a.add(Triple.create(ex("Superman"), ex("wings"), NodeFactory.createLiteralByValue(2, org.apache.jena.datatypes.xsd.XSDDatatype.XSDinteger)));
				b.add(Triple.create(ex("Superman"), ex("wings"), NodeFactory.createLiteralByValue(0, org.apache.jena.datatypes.xsd.XSDDatatype.XSDinteger)));
			}
			case 3 -> {
				a.add(type("duck", "Bird"));
				a.add(type("duck", "Fish"));
			}
			case 4 -> {
				a.add(t("Kal", OWL + "sameAs", "Superman"));
				b.add(type("Superman", "Bird"));
				b.add(type("Kal", "Fish"));
			}
			case 5 -> {
				a.add(t(ex("year"), NodeFactory.createURI(RDFS + "range"), NodeFactory.createURI("http://www.w3.org/2001/XMLSchema#integer")));
				b.add(Triple.create(ex("Guernica"), ex("year"), NodeFactory.createLiteralDT("abc", org.apache.jena.datatypes.xsd.XSDDatatype.XSDinteger)));
			}
			default -> {
				a.add(type("rex", "Dog"));
				b.add(type("tom", "Cat"));
			}
		}
		Graph first = graph(a);
		Graph second = graph(b);
		Graph both = GraphFactory.createDefaultGraph();
		first.find().forEachRemaining(both::add);
		second.find().forEachRemaining(both::add);
		return new Case("seed " + seed + " archetype " + archetype, both, List.of(first, second));
	}

	private static Reasoner reasoner(String name) {
		return switch (name) {
			case "RDFS" -> ReasonerRegistry.getRDFSReasoner();
			case "Micro" -> ReasonerRegistry.getOWLMicroReasoner();
			case "Mini" -> ReasonerRegistry.getOWLMiniReasoner();
			default -> ReasonerRegistry.getOWLReasoner();
		};
	}

	static Stream<String> profiles() {
		return Stream.of("RDFS", "Micro", "Mini", "Full");
	}

	static Stream<org.junit.jupiter.params.provider.Arguments> profilesAndHostiles() {
		return profiles().flatMap(profile -> Stream.of(Hostile.values()).map(hostile -> org.junit.jupiter.params.provider.Arguments.of(profile, hostile)));
	}

	private static ValidityReport reference(Reasoner backend, Graph thin) {
		return ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(thin)).validate();
	}

	/** The reports of a validity report with the labels of blank nodes taken out, sorted: what two validations of the same graph must have in common. */
	private static List<String> reports(ValidityReport report) {
		List<String> rows = new ArrayList<>();
		for (Iterator<ValidityReport.Report> it = report.getReports(); it.hasNext();) {
			ValidityReport.Report r = it.next();
			rows.add((r.isError() ? "error " : "warning ") + r.getType() + " " + r.getDescription());
		}
		return rows.stream().map(row -> row.replaceAll("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}", "_:uuid").replaceAll("_:[A-Za-z0-9-]{6,}", "_:b")).sorted().toList();
	}

	private static ValidationCostGate gateOf(SlicedValidation validation) {
		try {
			Field field = SlicedValidation.class.getDeclaredField("gate");
			field.setAccessible(true);
			return (ValidationCostGate) field.get(validation);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("the gate of a SlicedValidation is not where this test looks for it", e);
		}
	}

	private static void believe(ValidationCostGate gate, int statements, long wholeNanos, long cutNanos) {
		for (int i = 0; i < 3; i++) {
			gate.record(statements, whole(), wholeNanos);
			gate.record(statements, cut(), cutNanos);
		}
	}

	/** Why the cuts that were asked for were not made, in the last check. */
	private static final java.util.Set<String> DECLINED = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private static final long[] GARBAGE = { 0, 1, 1_000, 5_000_000, 1_000_000_000L, Long.MAX_VALUE / 8, Long.MAX_VALUE / 2 };

	private record Choices(int cuts, int wholes, int probes, int cutAttempts) {
	}

	/** Validates the cases through the validations that the hostile asks for, and checks each verdict against Jena on the whole graph. Returns what the gate chose. */
	private static Choices check(String profile, Hostile hostile, List<Case> cases, boolean alone, long seed) {
		Reasoner backend = reasoner(profile);
		EvaluationStats stats = EvaluationStats.begin();
		AtomicInteger cutAttempts = new AtomicInteger();
		DECLINED.clear();
		SlicedValidation.declined = DECLINED::add;
		SlicedValidation.observer = text -> {
			if (text.contains("pieces")) {
				cutAttempts.incrementAndGet();
			}
		};
		if (hostile == Hostile.GATE_OFF) {
			System.setProperty(ValidationCostGate.PROPERTY, "false");
		}
		Random random = new Random(seed);
		SlicedValidation shared = new SlicedValidation();
		Predicate<Graph> validAlone = part -> reference(backend, part).isValid();
		int call = 0;
		for (Case c : cases) {
			SlicedValidation validation = hostile == Hostile.ALWAYS_CUT || hostile == Hostile.ALWAYS_WHOLE || hostile == Hostile.ALTERNATING ? new SlicedValidation() : shared;
			ValidationCostGate gate = gateOf(validation);
			int statements = c.thin().size();
			switch (hostile) {
				case ALWAYS_CUT -> believe(gate, statements, 1_000_000_000_000L, 1_000);
				case ALWAYS_WHOLE -> believe(gate, statements, 1_000, 1_000_000_000_000L);
				case ALTERNATING -> {
					if (call % 2 == 0) {
						believe(gate, statements, 1_000_000_000_000L, 1_000);
					} else {
						believe(gate, statements, 1_000, 1_000_000_000_000L);
					}
				}
				case GARBAGE -> {
					for (int i = 0; i < 1 + random.nextInt(8); i++) {
						ValidationCostGate.Choice choice = gate.choose(statements);
						gate.record(statements, choice, GARBAGE[random.nextInt(GARBAGE.length)]);
					}
					if (random.nextInt(3) == 0) {
						gate.sampleWhole(statements, GARBAGE[random.nextInt(GARBAGE.length)]);
					}
				}
				default -> {
				}
			}
			call++;
			ValidityReport expected = reference(backend, c.thin());
			ValidityReport actual = validation.validate(backend, c.thin(), c.parts(), alone ? validAlone : null);
			if (actual != null) {
				assertEquals(expected.isValid(), actual.isValid(), profile + " " + hostile + " " + c.name() + ": the verdict");
				if (!expected.isValid()) {
					assertEquals(reports(expected), reports(actual), profile + " " + hostile + " " + c.name() + ": a graph that is not valid has the report of Jena on the whole graph");
				}
			}
		}
		return new Choices(stats.gateCuts(), stats.gateWholes(), stats.gateProbes(), cutAttempts.get());
	}

	private static List<Case> cases(int count, long from) {
		List<Case> cases = new ArrayList<>();
		for (long seed = from; seed < from + count; seed++) {
			cases.add(caseOf(seed));
		}
		return cases;
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("profilesAndHostiles")
	void theVerdictIsThatOfTheWholeGraphWhateverTheGateBelieves(String profile, Hostile hostile) {
		int count = profile.equals("Full") ? 14 : 28;
		for (boolean alone : new boolean[] { false, true }) {
			Choices choices = check(profile, hostile, cases(count, alone ? 100 : 0), alone, 11);
			switch (hostile) {
				case ALWAYS_CUT -> assertEquals(0, choices.wholes(), profile + ": no graph is chosen whole by a gate that believes the cut is cheaper");
				case GATE_OFF -> assertEquals(0, choices.cuts() + choices.wholes(), profile + ": the gate is not asked when it is off");
				case ALWAYS_WHOLE -> assertEquals(0, choices.cuts(), profile + ": a gate that believes the whole is cheaper does not cut");
				case ALTERNATING -> {
					assertTrue(choices.cuts() > 0 && choices.wholes() > 0, profile + ": both paths are taken, cuts " + choices.cuts() + ", wholes " + choices.wholes());
				}
				default -> {
				}
			}
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theHostileGatesReallyTakeTheCutPathAndThePiecesAreValidated(String profile) {
		Choices cut = check(profile, Hostile.ALWAYS_CUT, cases(28, 200), true, 3);
		assertTrue(cut.cuts() > 0, profile + ": the gate says cut " + cut);
		assertTrue(cut.cutAttempts() > 0, profile + ": some graph is validated by pieces " + cut + ", declined: " + DECLINED);
		Choices whole = check(profile, Hostile.ALWAYS_WHOLE, cases(28, 200), true, 3);
		assertEquals(0, whole.cutAttempts(), profile + ": no piece is made when the gate says whole");
		assertTrue(whole.wholes() > 0);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void withTheCutOffEverywhereTheVerdictIsTheSame(String profile) {
		for (String off : List.of(ValidationCostGate.PROPERTY, SlicedValidation.AUTO_PROPERTY, SlicedValidation.PROPERTY, Slicing.PROPERTY)) {
			System.setProperty(off, "false");
			try {
				check(profile, Hostile.HONEST, cases(14, 300), true, 5);
			} finally {
				System.clearProperty(off);
				System.setProperty(Slicing.PROPERTY, "true");
				System.setProperty(SlicedValidation.PROPERTY, "true");
			}
		}
	}

	/** Eight threads validate the same cases through one {@link SlicedValidation}, while another changes what its gate believes: every verdict is that of the whole graph. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void severalThreadsOnOneValidationWithAGateThatChangesItsMindGiveTheVerdictsOfTheWholeGraph(String profile) throws Exception {
		Reasoner backend = reasoner(profile);
		List<Case> cases = cases(profile.equals("Full") ? 12 : 24, 400);
		List<Boolean> expectedValid = new ArrayList<>();
		List<List<String>> expectedReports = new ArrayList<>();
		for (Case c : cases) {
			ValidityReport expected = reference(backend, c.thin());
			expectedValid.add(expected.isValid());
			expectedReports.add(reports(expected));
		}
		for (int round = 0; round < 4; round++) {
			int roundSeed = round;
			SlicedValidation shared = new SlicedValidation();
			ValidationCostGate gate = gateOf(shared);
			AtomicReference<Throwable> failed = new AtomicReference<>();
			ExecutorService pool = Executors.newFixedThreadPool(9);
			try {
				List<Future<?>> futures = new ArrayList<>();
				int finishing = 8;
				AtomicInteger running = new AtomicInteger(finishing);
				for (int thread = 0; thread < 8; thread++) {
					int seed = round * 8 + thread;
					futures.add(pool.submit(() -> {
						try {
							EvaluationStats.begin();
							Random random = new Random(seed);
							List<Integer> order = new ArrayList<>();
							for (int i = 0; i < cases.size(); i++) {
								order.add(i);
							}
							java.util.Collections.shuffle(order, random);
							for (int i : order) {
								Case c = cases.get(i);
								ValidityReport actual = shared.validate(backend, c.thin(), c.parts(), random.nextBoolean() ? part -> reference(backend, part).isValid() : null);
								if (actual != null) {
									assertEquals(expectedValid.get(i), actual.isValid(), c.name());
									if (!expectedValid.get(i)) {
										assertEquals(expectedReports.get(i), reports(actual), c.name());
									}
								}
							}
						} catch (Throwable e) {
							failed.compareAndSet(null, e);
						} finally {
							running.decrementAndGet();
							EvaluationStats.end();
						}
					}));
				}
				futures.add(pool.submit(() -> {
					Random random = new Random(roundSeed);
					while (running.get() > 0) {
						Case c = cases.get(random.nextInt(cases.size()));
						ValidationCostGate.Choice choice = gate.choose(c.thin().size());
						gate.record(c.thin().size(), choice, GARBAGE[random.nextInt(GARBAGE.length)]);
					}
				}));
				for (Future<?> future : futures) {
					future.get();
				}
			} finally {
				pool.shutdownNow();
			}
			assertEquals(null, failed.get(), () -> String.valueOf(failed.get()));
		}
	}

	/**
	 * The comparison is sensitive: a partition that loses the groups that say something is Fish (the second half of every clash of these graphs) is noticed, with the gate made to cut. Without this
	 * the agreement above could be the agreement of two paths that both do not look.
	 */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aPartitionThatLosesAGroupIsNoticedByTheComparison(String profile) {
		org.junit.jupiter.api.Assumptions.assumeFalse(profile.equals("RDFS"), "the RDFS reasoner does not read owl:disjointWith: these graphs have no clash for it");
		Reasoner backend = reasoner(profile);
		Node fish = ex("Fish");
		SlicedValidation validation = new SlicedValidation(thin -> {
			Slicing.Grouped grouped = Slicing.groups(thin, backend);
			if (grouped.why() != null) {
				return grouped;
			}
			List<List<Triple>> kept = grouped.groups().stream().filter(group -> group.stream().noneMatch(triple -> triple.getObject().equals(fish))).toList();
			return new Slicing.Grouped(grouped.schema(), kept, null);
		});
		int mismatches = 0;
		for (Case c : cases(28, 500)) {
			believe(gateOf(validation), c.thin().size(), 1_000_000_000_000L, 1_000);
			ValidityReport expected = reference(backend, c.thin());
			ValidityReport actual = validation.validate(backend, c.thin(), c.parts(), part -> reference(backend, part).isValid());
			if (actual != null && actual.isValid() != expected.isValid()) {
				mismatches++;
			}
		}
		assertTrue(mismatches > 0, profile + ": the comparison does not see a partition that loses the clash");
	}

	@Test
	void anEmptyAndATinyGraphAreValidatedWhateverTheGateBelieves() {
		Reasoner backend = ReasonerRegistry.getOWLMiniReasoner();
		for (Hostile hostile : new Hostile[] { Hostile.ALWAYS_CUT, Hostile.ALWAYS_WHOLE }) {
			SlicedValidation validation = new SlicedValidation();
			ValidationCostGate gate = gateOf(validation);
			for (int size : new int[] { 0, 1, 2 }) {
				if (hostile == Hostile.ALWAYS_CUT) {
					believe(gate, size, 1_000_000_000_000L, 1_000);
				} else {
					believe(gate, size, 1_000, 1_000_000_000_000L);
				}
				Graph graph = GraphFactory.createDefaultGraph();
				for (int i = 0; i < size; i++) {
					graph.add(type("x" + i, "Class"));
				}
				ValidityReport actual = validation.validate(backend, graph, List.of(graph), null);
				assertTrue(actual == null || actual.isValid(), "size " + size);
			}
		}
	}
}
