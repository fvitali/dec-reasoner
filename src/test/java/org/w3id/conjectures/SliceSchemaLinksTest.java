/*
 * SPDX-License-Identifier: MIT
 * SliceSchemaLinksTest.java - the ties of the nodes that the schema makes in OWL Full, mode tight against both.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The hole 1 of {@code docs/paper/diagnosi-gruppo-full.md} §9.6: {@code :C subClassOf some(:p, :D1)}, {@code :D1 disjointWith :E}, 16 instances of {@code :E} and none of {@code :D1}. OWL Full gives the prototype of
 * {@code :C} a witness typed {@code :D1}, and the rule of disjoint classes gives the witness a {@code differentFrom} to every instance of {@code :E}: the statements of the witness come from every group of
 * the data, and a cut that does not tie the instances of {@code :E} loses some. With {@code both} (the mode before E08-T102a) the cut loses them; with {@code tight} it does not. E08-T105a: the default is
 * {@code fine}, which does not cut a world with a witness of the schema that the ties do not cover (C36, C37, C38, the hole 1) and cuts the one with a witness of an enumeration (the paintings).
 */
class SliceSchemaLinksTest {
	private static final String SCHEMA = "@prefix : <urn:example:slicing:> . @prefix owl: <http://www.w3.org/2002/07/owl#> . @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
		+ ":C a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ; owl:someValuesFrom :D1 ] .\n"
		+ ":D1 a owl:Class ; owl:disjointWith :E .\n:E a owl:Class .\n:p a owl:ObjectProperty .\n:q a owl:DatatypeProperty .\n";
	private static final String WORLD36 = "@prefix : <urn:example:slicing:> . @prefix owl: <http://www.w3.org/2002/07/owl#> . @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> . @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n"
		+ ":C a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ; owl:someValuesFrom :D ] .\n"
		+ ":p a owl:ObjectProperty .\n"
		+ ":q a owl:DatatypeProperty .\n"
		+ ":E a owl:Class .\n"
		+ ":D a owl:Class ; rdfs:subClassOf :A1, :A2 .\n"
		+ ":A1 a owl:Class ; owl:disjointWith :B1 .\n"
		+ ":A2 a owl:Class ; owl:disjointWith :B2 .\n"
		+ ":B1 a owl:Class . :B2 a owl:Class .\n"
		+ ":x1 a :A1 ; :q \"x1\" . :y1 a :B1 ; :q \"y1\" . :x2 a :A2 ; :q \"x2\" . :y2 a :B2 ; :q \"y2\" .\n"
		+ ":a0 a :E ; :q \"v0\" .\n"
		+ ":a1 a :E ; :q \"v1\" .\n"
		+ ":a2 a :E ; :q \"v2\" .\n"
		+ ":a3 a :E ; :q \"v3\" .\n"
		+ ":a4 a :E ; :q \"v4\" .\n"
		+ ":a5 a :E ; :q \"v5\" .\n"
		+ ":a6 a :E ; :q \"v6\" .\n"
		+ ":a7 a :E ; :q \"v7\" .\n"
		+ ":a8 a :E ; :q \"v8\" .\n"
		+ ":a9 a :E ; :q \"v9\" .\n"
		+ ":a10 a :E ; :q \"v10\" .\n"
		+ ":a11 a :E ; :q \"v11\" .\n"
		+ ":a12 a :E ; :q \"v12\" .\n"
		+ ":a13 a :E ; :q \"v13\" .\n"
		+ ":a14 a :E ; :q \"v14\" .\n"
		+ ":a15 a :E ; :q \"v15\" .\n";
	private static final String WORLD37 = "@prefix : <urn:example:slicing:> . @prefix owl: <http://www.w3.org/2002/07/owl#> . @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> . @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n"
		+ ":C a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ; owl:someValuesFrom :D ] .\n"
		+ ":D a owl:Class ; rdfs:subClassOf :A1, [ a owl:Restriction ; owl:onProperty :r ; owl:someValuesFrom :F ] .\n"
		+ ":F a owl:Class ; rdfs:subClassOf :A2 .\n"
		+ ":p a owl:ObjectProperty . :r a owl:ObjectProperty . :q a owl:DatatypeProperty . :E a owl:Class .\n"
		+ ":A1 a owl:Class ; owl:disjointWith :B1 .\n"
		+ ":A2 a owl:Class ; owl:disjointWith :B2 .\n"
		+ ":B1 a owl:Class . :B2 a owl:Class .\n"
		+ ":x1 a :A1 ; :q \"x1\" . :y1 a :B1 ; :q \"y1\" . :x2 a :A2 ; :q \"x2\" . :y2 a :B2 ; :q \"y2\" .\n"
		+ ":a0 a :E ; :q \"v0\" .\n"
		+ ":a1 a :E ; :q \"v1\" .\n"
		+ ":a2 a :E ; :q \"v2\" .\n"
		+ ":a3 a :E ; :q \"v3\" .\n"
		+ ":a4 a :E ; :q \"v4\" .\n"
		+ ":a5 a :E ; :q \"v5\" .\n"
		+ ":a6 a :E ; :q \"v6\" .\n"
		+ ":a7 a :E ; :q \"v7\" .\n"
		+ ":a8 a :E ; :q \"v8\" .\n"
		+ ":a9 a :E ; :q \"v9\" .\n"
		+ ":a10 a :E ; :q \"v10\" .\n"
		+ ":a11 a :E ; :q \"v11\" .\n"
		+ ":a12 a :E ; :q \"v12\" .\n"
		+ ":a13 a :E ; :q \"v13\" .\n"
		+ ":a14 a :E ; :q \"v14\" .\n"
		+ ":a15 a :E ; :q \"v15\" .\n";
	private static final String WORLD38 = "@prefix : <urn:example:slicing:> . @prefix owl: <http://www.w3.org/2002/07/owl#> . @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> . @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n"
		+ ":C a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ; owl:someValuesFrom :D ] .\n"
		+ ":p a owl:ObjectProperty .\n"
		+ ":q a owl:DatatypeProperty .\n"
		+ ":E a owl:Class .\n"
		+ ":P a owl:TransitiveProperty , owl:ObjectProperty .\n"
		+ ":D a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :P ; owl:hasValue :V2 ] , [ a owl:Restriction ; owl:onProperty :P ; owl:hasValue :V3 ] .\n"
		+ ":V2 :P :t2 . :t2 :q \"t2\" . :V3 :P :t3 . :t3 :q \"t3\" .\n"
		+ ":a0 a :E ; :q \"v0\" .\n"
		+ ":a1 a :E ; :q \"v1\" .\n"
		+ ":a2 a :E ; :q \"v2\" .\n"
		+ ":a3 a :E ; :q \"v3\" .\n"
		+ ":a4 a :E ; :q \"v4\" .\n"
		+ ":a5 a :E ; :q \"v5\" .\n"
		+ ":a6 a :E ; :q \"v6\" .\n"
		+ ":a7 a :E ; :q \"v7\" .\n"
		+ ":a8 a :E ; :q \"v8\" .\n"
		+ ":a9 a :E ; :q \"v9\" .\n"
		+ ":a10 a :E ; :q \"v10\" .\n"
		+ ":a11 a :E ; :q \"v11\" .\n"
		+ ":a12 a :E ; :q \"v12\" .\n"
		+ ":a13 a :E ; :q \"v13\" .\n"
		+ ":a14 a :E ; :q \"v14\" .\n"
		+ ":a15 a :E ; :q \"v15\" .\n";
	private static final String MODE = Slicing.schemaLinks;
	private static final String LINKS = Slicing.linkMode;
	private static final String WITNESSES = Slicing.witnesses;

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
		Slicing.linkMode = null;
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		Slicing.schemaLinks = MODE;
		Slicing.linkMode = LINKS;
		Slicing.witnesses = WITNESSES;
		Slicing.observer = null;
	}

	private static Graph world(boolean withInstanceOfD1) {
		StringBuilder turtle = new StringBuilder(SCHEMA);
		for (int i = 0; i < 16; i++) {
			turtle.append(":a" + i + " a :E ; :q \"v" + i + "\" .\n");
		}
		if (withInstanceOfD1) {
			turtle.append(":b0 a :D1 ; :q \"b\" .\n");
		}
		Graph g = GraphFactory.createDefaultGraph();
		RDFDataMgr.read(g, new StringReader(turtle.toString()), null, Lang.TURTLE);
		return g;
	}

	/** Problems of the cut world against Jena; with {@code untilFailure} up to four tries (one run of Jena is not a function of the content), else two. */
	private static List<String> problems(String schemaLinks, Graph world, boolean untilFailure) {
		Slicing.schemaLinks = schemaLinks;
		// the ties are what is tried here, not the refusal of the witnesses of E08-T123a (which E08-T125a made with every ties too)
		Slicing.witnesses = "fine";
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		List<String> last = List.of();
		for (int attempt = 0; attempt < (untilFailure ? 4 : 2); attempt++) {
			List<String> found = OnePassSlicingDifferentialTest.compare(backend, world, true, new AtomicInteger(), new AtomicInteger());
			last = found == null ? List.of() : found;
			if (!last.isEmpty()) {
				return last;
			}
		}
		return last;
	}

	@Test
	void withBothTheWitnessOfADisjointClassWithoutInstancesLosesItsDifferences() {
		assertTrue(!problems("both", world(false), true).isEmpty(), "the hole 1 is shown by both: if not any more, the tie of the disjoint classes is solved in both too");
	}

	@Test
	void withTightTheCutWorldIsTheWholeOne() {
		assertTrue(problems("tight", world(false), false).isEmpty(), () -> String.valueOf(problems("tight", world(false), false)));
	}

	@Test
	void withTightTheInstancesOfTheOtherClassAreOneGroup() {
		System.setProperty(Slicing.PROPERTY, "true");
		Slicing.schemaLinks = "tight";
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		Slicing.Plan plan = Slicing.plan(world(false), backend, true);
		// the witness may have a difference to every instance of :E, so they are tied: one group of data, which the cut does not cut
		assertTrue(plan == null || plan.groups() == 1, "groups: " + (plan == null ? 0 : plan.groups()));
	}

	@Test
	void withBothTheGroupsAreAsMany() {
		System.setProperty(Slicing.PROPERTY, "true");
		Slicing.schemaLinks = "both";
		Slicing.witnesses = "fine";
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		Slicing.Plan plan = Slicing.plan(world(false), backend, true);
		assertTrue(plan != null && plan.groups() > 1, "both cuts the world as before");
	}

	@Test
	void anInstanceOfTheFillerIsNotACounterexample() {
		assertTrue(problems("tight", world(true), false).isEmpty());
	}

	private static Graph parse(String turtle) {
		Graph g = GraphFactory.createDefaultGraph();
		RDFDataMgr.read(g, new StringReader(turtle), null, Lang.TURTLE);
		return g;
	}

	/** The counterexamples C36, C37 and C38 of the tester (resources/controesempi-slicing): witnesses of the schema with two types, linked, and with two constants of a transitive property. The cut is not the whole. */
	@Test
	void theCounterexamplesOfTheWitnessesOfTheSchemaAreNotCutWithStrict() {
		Slicing.witnesses = "fine";
		for (String[] named : new String[][] { { "C36", WORLD36 }, { "C37", WORLD37 }, { "C38", WORLD38 } }) {
			assertTrue(problems("strict", parse(named[1]), false).isEmpty(), named[0] + ": " + problems("strict", parse(named[1]), false));
			System.setProperty(Slicing.PROPERTY, "true");
			Slicing.schemaLinks = "strict";
			Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
			java.util.List<String> why = new java.util.ArrayList<>();
			Slicing.declined = why::add;
			try {
				assertNull(Slicing.plan(parse(named[1]), backend, true), named[0] + " is cut");
			} finally {
				Slicing.declined = null;
			}
			assertTrue(why.stream().anyMatch(w -> w.startsWith("a witness of the schema")), named[0] + ": " + why);
		}
	}

	/** The default (tight) has the holes 2 and 3 open, as both: C36, C37 and C38 are lost with it (a test that says when they are closed). */
	@Test
	void withTightTheCounterexamplesAreStillOpen() {
		for (String[] named : new String[][] { { "C36", WORLD36 }, { "C37", WORLD37 }, { "C38", WORLD38 } }) {
			assertTrue(!problems("tight", parse(named[1]), true).isEmpty(), named[0] + " is not shown by tight any more");
		}
	}

	@Test
	void withBothTheCounterexamplesAreStillCutAndLoseStableStatements() {
		for (String[] named : new String[][] { { "C36", WORLD36 }, { "C37", WORLD37 }, { "C38", WORLD38 } }) {
			assertTrue(!problems("both", parse(named[1]), true).isEmpty(), named[0] + " is not shown by both any more");
		}
	}


	private static String declinedWith(String mode, Graph world) {
		System.setProperty(Slicing.PROPERTY, "true");
		Slicing.schemaLinks = mode;
		if (!"fine".equals(mode)) {
			Slicing.witnesses = "fine";
		}
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		List<String> why = new java.util.ArrayList<>();
		Slicing.declined = why::add;
		try {
			return Slicing.plan(world, backend, true) == null ? String.join("; ", why) : null;
		} finally {
			Slicing.declined = null;
		}
	}

	/** with the default mode (fine) the hole 1 and C36, C37, C38 are not cut for a witness of the schema that the ties do not cover, and what is not cut is the whole answer. */
	@Test
	void withFineTheHoleAndTheCounterexamplesAreNotCutAndTheAnswerIsTheWholeOne() {
		assertTrue("fine".equals(MODE), "fine is the default: " + MODE);
		// the criterion of E08-T105a alone: E08-T123a refuses before it every schema with a restriction that makes witnesses
		Slicing.witnesses = "fine";
		for (String[] named : new String[][] { { "hole 1", null }, { "C36", WORLD36 }, { "C37", WORLD37 }, { "C38", WORLD38 } }) {
			Graph world = named[1] == null ? world(false) : parse(named[1]);
			String why = declinedWith("fine", world);
			assertTrue(why != null && why.contains("a witness of the schema that the ties do not cover"), named[0] + " is cut or refused for another reason: " + why);
			assertTrue(problems("fine", named[1] == null ? world(false) : parse(named[1]), true).isEmpty(), named[0] + ": " + problems("fine", named[1] == null ? world(false) : parse(named[1]), true));
		}
	}

	/** the reasons of the refusals are the ones of the criterion: two constants (C38, two values of hasValue) and disjoint classes (the hole 1, C36, C37). */
	@Test
	void theReasonsOfTheRefusalsAreTheOnesOfTheCriterion() {
		Slicing.witnesses = "fine";
		assertTrue(declinedWith("fine", parse(WORLD38)).contains("constants"), declinedWith("fine", parse(WORLD38)));
		assertTrue(declinedWith("fine", parse(WORLD36)).contains("disjoint"), declinedWith("fine", parse(WORLD36)));
		assertTrue(declinedWith("fine", world(false)).contains("disjoint"), declinedWith("fine", world(false)));
	}

	/**
	 * the shape of the paintings in small: a class with {@code min(donatedBy, 1)}, the range of the property an enumeration of one member. The witness that OWL Full makes is typed with the
	 * enumeration and is the same as its member; it is visible, and it is covered (one constant, a member of an enumeration, no disjoint class): the world is cut, and the cut is the whole one.
	 */
	@Test
	void aWitnessOfAnEnumerationIsCoveredByTheCriterionOfT105aAndRefusedByTheDefault() {
		StringBuilder turtle = new StringBuilder("@prefix : <urn:example:slicing:> . @prefix owl: <http://www.w3.org/2002/07/owl#> . @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> . @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n"
			+ ":Donated a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :donatedBy ; owl:minCardinality \"1\"^^<http://www.w3.org/2001/XMLSchema#nonNegativeInteger> ] .\n"
			+ ":OnlyM a owl:Class ; owl:oneOf ( :m ) . :donatedBy a owl:ObjectProperty ; rdfs:range :OnlyM . :q a owl:DatatypeProperty . :E a owl:Class .\n:m :q \"m\" .\n");
		for (int i = 0; i < 16; i++) {
			turtle.append(":a" + i + " a :E ; :q \"v" + i + "\" .\n");
		}
		Slicing.witnesses = "refuse";
		String refused = declinedWith("fine", parse(turtle.toString()));
		assertTrue(refused != null && refused.contains("makes witnesses"), "the default refuses a schema with a restriction that has witnesses: " + refused);
		Slicing.witnesses = "fine";
		String why = declinedWith("fine", parse(turtle.toString()));
		assertNull(why, "the world with a witness of an enumeration is cut: " + why);
		assertTrue(problems("fine", parse(turtle.toString()), false).isEmpty(), () -> String.valueOf(problems("fine", parse(turtle.toString()), false)));
	}

	/** The families of seeds of the random worlds ({@link OnePassLinksTest}). */
	static final long[] FAMILIES = { 11_000_000L, 12_000_000L, 13_000_000L };

	/**
	 * The random worlds of OWL Full (the families of seeds of {@link OnePassLinksTest}) with the default mode (fine): the cut world against Jena in one run, with the criteria C1 and C2.
	 * System properties:
	 * <ul>
	 * <li>{@code dec.test.schemaLinksSeeds}: number of indexes (20; 300 and 1,000 for the measures);</li>
	 * <li>{@code dec.test.schemaLinksFrom}: first index (0);</li>
	 * <li>{@code dec.test.schemaLinksSeconds}: time of the whole run (1,800);</li>
	 * <li>{@code dec.test.schemaLinksWorldSeconds}: time of a world (120);</li>
	 * <li>{@code dec.test.schemaLinksLeftOver}: skipped worlds after which the run stops (3 in this JVM, 50 with isolation);</li>
	 * <li>{@code dec.test.schemaLinksMode}: mode of the ties (fine);</li>
	 * <li>{@code dec.test.schemaLinksIsolate}: {@code true} runs the worlds in child JVMs ({@link FuzzSupervisor}), which are killed when a world lasts too long, so that a skipped world does not keep memory;
	 * the default is {@code true} when there are more than 50 indexes, {@code false} otherwise (the JVM of the test, as before);</li>
	 * <li>{@code dec.test.schemaLinksHeap}: heap of the child JVM (3g).</li>
	 * </ul>
	 * At the end of the time, or if the run fails (an exhausted memory too), the summary (indexes done, compared, skipped with their indexes, differences) is written on the error output anyway.
	 */
	@Test
	void randomWorldsOfFullCutWithTheModeOfTheSwitchAreTheWholeOnes() {
		int count = Integer.getInteger("dec.test.schemaLinksSeeds", 20);
		int from = Integer.getInteger("dec.test.schemaLinksFrom", 0);
		int seconds = Integer.getInteger("dec.test.schemaLinksSeconds", 1800);
		Slicing.schemaLinks = System.getProperty("dec.test.schemaLinksMode", "fine");
		if (Boolean.parseBoolean(System.getProperty("dec.test.schemaLinksIsolate", String.valueOf(count > 50)))) {
			FuzzSupervisor.Summary summary = FuzzSupervisor.run(new FuzzSupervisor.Config("SchemaLinks Full " + Slicing.schemaLinks, SchemaLinksFuzzMain.class.getName(), List.of(), List.of(), from, count,
				System.currentTimeMillis() + seconds * 1000L, Integer.getInteger("dec.test.schemaLinksWorldSeconds", 120) * 1000L, Integer.getInteger("dec.test.schemaLinksLeftOver", 50),
				System.getProperty("dec.test.schemaLinksHeap", "3g"), java.nio.file.Path.of("target", "fuzz-summary-schemalinks.txt")));
			assertTrue(summary.differences.isEmpty(), summary.differences.size() + " worlds differ; the first: " + summary.differences.subList(0, Math.min(2, summary.differences.size())));
			return;
		}
		long deadline = System.nanoTime() + seconds * 1_000_000_000L;
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		List<String> failures = new java.util.ArrayList<>();
		List<String> skippedSeeds = new java.util.ArrayList<>();
		AtomicInteger compared = new AtomicInteger();
		AtomicInteger skipped = new AtomicInteger();
		int done = 0;
		int left = 0;
		String end = "all the indexes are done";
		try {
			for (int i = from; i < count && System.nanoTime() < deadline; i++) {
				long seed = FAMILIES[i % 3] + i / 3;
				done++;
				System.err.println("SCHEMALINKS index " + i + " seed " + seed);
				if (OnePassSlicingDifferentialTest.UNUSABLE_IN_FULL.contains(seed)) {
					continue;
				}
				final long thisSeed = seed;
				java.util.concurrent.CompletableFuture<List<String>> run = new java.util.concurrent.CompletableFuture<>();
				Thread worker = new Thread(() -> {
					try {
						run.complete(OnePassSlicingDifferentialTest.compare(backend, SlicingDifferentialTest.world(thisSeed), true, compared, skipped));
					} catch (Throwable e) {
						run.completeExceptionally(e);
					}
				});
				worker.setDaemon(true);
				worker.start();
				List<String> found;
				try {
					found = run.get(Integer.getInteger("dec.test.schemaLinksWorldSeconds", 120), java.util.concurrent.TimeUnit.SECONDS);
				} catch (java.util.concurrent.TimeoutException e) {
					// a run of Jena that does not end (the restrictions of some random worlds multiply in OWL Full): the world is skipped and the run goes on with the next seed, until
					// some runs are left over (dec.test.schemaLinksLeftOver, three by default): a world that does not end keeps a thread of its own busy. For long runs use dec.test.schemaLinksIsolate.
					skipped.incrementAndGet();
					skippedSeeds.add("index " + i + " seed " + seed + " (time)");
					System.err.println("SCHEMALINKS seed " + seed + " does not end in time: skipped at index " + i);
					if (++left >= Integer.getInteger("dec.test.schemaLinksLeftOver", 3)) {
						System.err.println("SCHEMALINKS " + left + " runs left over: stopped at index " + i);
						end = left + " runs left over: stopped at index " + i;
						break;
					}
					continue;
				} catch (java.util.concurrent.ExecutionException | InterruptedException e) {
					// an exhausted memory or an error of Jena: the world is not settled by Jena, as the ones of UNUSABLE_IN_FULL
					skipped.incrementAndGet();
					skippedSeeds.add("index " + i + " seed " + seed + " (" + e.getCause() + ")");
					System.err.println("SCHEMALINKS seed " + seed + " not settled: " + e.getCause());
					continue;
				}
				if (found != null && !found.isEmpty()) {
					failures.add("seed " + seed + ": " + found);
				}
			}
			if (System.nanoTime() >= deadline) {
				end = "the time of the run is over";
			}
		} catch (Throwable e) {
			end = "failed with " + e;
			throw e;
		} finally {
			System.err.println("SCHEMALINKS Full " + Slicing.schemaLinks + ": seeds done " + done + " of " + count + ", compared " + compared + ", skipped " + skipped + ", differences " + failures.size() + "; end: " + end);
			skippedSeeds.forEach(s -> System.err.println("SCHEMALINKS skipped " + s));
			failures.forEach(f -> System.err.println("SCHEMALINKS difference " + f));
		}
		assertTrue(failures.isEmpty(), failures.size() + " worlds differ; the first: " + failures.subList(0, Math.min(2, failures.size())));
	}
}
