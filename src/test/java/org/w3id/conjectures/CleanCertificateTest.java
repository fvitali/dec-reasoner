/*
 * SPDX-License-Identifier: MIT
 * CleanCertificateTest.java - the certificate of the witnesses that is not made when no witness can be in the piece (C1 of E09-T141): when it is skipped, and the same verdict and facets with the switch on and off.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.InfGraph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@code dec.opt.cleanCertificate} ({@link WitnessMerge#CLEAN_PROPERTY}), {@code docs/paper/diagnosi-full-annidati-10k.md} section 11.4: the analysis of a piece does not make the two closures without the restrictions
 * that make witnesses when no statement from which the facets are read names a blank node that the piece does not have (a witness of the data), and the piece does not touch the individuals that the witnesses of the
 * schema share. Then nothing is tainted, and the other facets (the individuals named, the classes, the witnesses, the touch) are the ones of the analysis that makes them. The tests are made on pieces built for the
 * purpose, with and without witnesses and with individuals that the witnesses of the schema share ({@code m}, the enumeration of the range of {@code q}), and each asks the same of the switch on and off: the same
 * facets where the analysis is made, the same except for what is not tainted where it is skipped, the same ties at most fewer, and, through the production entries, the verdict and the closure of the cut as the whole
 * world says them. The counters tell whether the closures were made.
 */
class CleanCertificateTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String SOME = ":K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:someValuesFrom :A ] .\n:A a owl:Class .\n:q a owl:ObjectProperty .\n";
	private static final String ALL_C = ":K1 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:allValuesFrom :C ] .\n:C a owl:Class .\n";
	private static final String BC = ":B a owl:Class ; owl:disjointWith :C .\n";
	private static final String ENUMERATION = ":E a owl:Class ; owl:oneOf ( :m ) .\n:q rdfs:range :E .\n";
	/** A class that a restriction gives to what has a value of {@code A} by {@code r}, with no witness made (the restriction is under the class, not over it). */
	private static final String BELOW = ":E3 a owl:Class .\n[ a owl:Restriction ; owl:onProperty :r ; owl:someValuesFrom :A ] rdfs:subClassOf :E3 .\n:r a owl:ObjectProperty .\n";
	private static final String SCHEMA = SOME + ALL_C + BC + ENUMERATION;
	/** A schema with a restriction under a class: OWL Full makes a prototype with a witness for the class of the restriction. */
	private static final String SCHEMA_BELOW = ":A a owl:Class .\n" + BELOW;
	/** A schema with no restriction that makes witnesses at all: nothing in the closure of a piece is a node that the piece does not have. */
	private static final String SCHEMA_PLAIN = ALL_C + BC + ":A a owl:Class .\n:r a owl:ObjectProperty .\n";

	/** The world with the padding that the cut needs to be made, as in the tests of the certificate. */
	private static Graph padded(String turtle) {
		StringBuilder text = new StringBuilder(WitnessMergeKit.PRE).append(turtle);
		for (int i = 0; i < 16; i++) {
			text.append(":a").append(i).append(" a :Pad ; :v \"v").append(i).append("\" .\n");
		}
		Graph g = GraphFactory.createDefaultGraph();
		RDFDataMgr.read(g, new StringReader(text.toString()), null, Lang.TURTLE);
		return g;
	}

	private final String saved = Slicing.witnesses;

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(Slicing.MAX_SLICE_PROPERTY, "1");
		WitnessMerge.forgetHints();
		Slicing.witnesses = "certify";
	}

	@AfterEach
	void restore() {
		System.clearProperty(WitnessMerge.CLEAN_PROPERTY);
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		System.clearProperty(Slicing.MAX_SLICE_PROPERTY);
		Slicing.witnesses = saved;
		WitnessMerge.forgetHints();
		Slicing.declined = null;
	}

	private static void switchTo(boolean on) {
		System.setProperty(WitnessMerge.CLEAN_PROPERTY, Boolean.toString(on));
	}

	/** The statements of a text, read once: the blank nodes of a text are the same nodes in every analysis of it. */
	private static final Map<String, List<Triple>> PARSED = new java.util.concurrent.ConcurrentHashMap<>();

	private static List<Triple> triples(String turtle) {
		return PARSED.computeIfAbsent(turtle, text -> padlessGraph(text).find().toList());
	}

	private static Graph padlessGraph(String turtle) {
		Graph g = GraphFactory.createDefaultGraph();
		RDFDataMgr.read(g, new StringReader(WitnessMergeKit.PRE + turtle), null, Lang.TURTLE);
		return g;
	}

	/** What the analysis of a piece (the schema and some data) gave, with the counters of what it did. */
	private record Analysed(WitnessMerge.Facets facets, long clean, long closures) {
	}

	/** The facets of the content of a piece as the validation closes it, the schema given to the merge, with the switch as asked. */
	private static Analysed analyse(Reasoner backend, boolean on, String data) {
		return analyse(backend, on, SCHEMA, data);
	}

	private static Analysed analyse(Reasoner backend, boolean on, String schemaText, String data) {
		switchTo(on);
		List<Triple> schema = triples(schemaText);
		Set<Triple> content = new LinkedHashSet<>(schema);
		content.addAll(triples(data));
		Graph given = GraphFactory.createDefaultGraph();
		content.forEach(given::add);
		InfGraph closed = backend.bind(given);
		long clean = WitnessMerge.Counters.CLEAN_ANALYSES.sum();
		long closures = WitnessMerge.Counters.CLOSURES.sum();
		WitnessMerge.Facets facets = WitnessMerge.prepared(backend, schema).facetsOfClosed(content, closed);
		assertTrue(facets != null, "the facets can be read");
		return new Analysed(facets, WitnessMerge.Counters.CLEAN_ANALYSES.sum() - clean, WitnessMerge.Counters.CLOSURES.sum() - closures);
	}

	/** What the facets say that is not about the taint: the same with the switch on and off. */
	private static void sameButTheTaint(String name, WitnessMerge.Facets on, WitnessMerge.Facets off) {
		assertEquals(off.occurrences(), on.occurrences(), name + ": the individuals named");
		assertEquals(off.typed(), on.typed(), name + ": the classes");
		assertEquals(off.witnesses(), on.witnesses(), name + ": the witnesses");
		assertEquals(off.touchesSchemaWitness(), on.touchesSchemaWitness(), name + ": the touch of the witnesses of the schema");
	}

	// the pieces

	private static final String CLEAN_PLAIN = ":y a :B .\n:y :v \"1\" .\n";
	private static final String CLEAN_BLANK_OF_THE_DATA = ":z :p _:d .\n_:d a :B .\n";
	private static final String CLEAN_BY_THE_RESTRICTION = ":y :r :a .\n:a a :A .\n";
	private static final String CLEAN_VALUE_EXISTS = ":x a :K , :K1 .\n:x :q :a .\n:a a :A , :B .\n";
	private static final String WITNESS_OF_THE_DATA = ":x a :K , :K1 .\n";
	private static final String TOUCHES_THE_SHARED = ":m a :B .\n";
	private static final String WITNESS_AND_TOUCH = ":x a :K , :K1 .\n:m a :B .\n";

	/**
	 * The analysis of a piece with the switch on and off, and what must hold whichever the condition says: off, never skipped; where skipped, the two closures are not made, nothing is tainted, and the facets
	 * are the same except for the taint, which is at most the taint of the analysis that makes it; where not skipped, the same closures and the same facets, taint included.
	 *
	 * @return whether the analysis was skipped with the switch on
	 */
	private static boolean bothWays(String name, String data) {
		return bothWays(name, SCHEMA, data);
	}

	private static boolean bothWays(String name, String schemaText, String data) {
		Reasoner backend = WitnessMergeKit.full();
		Analysed on = analyse(backend, true, schemaText, data);
		Analysed off = analyse(backend, false, schemaText, data);
		assertEquals(0, off.clean(), name + ": never skipped with the switch off");
		sameButTheTaint(name, on.facets(), off.facets());
		if (on.clean() == 0) {
			assertEquals(off.closures(), on.closures(), name + ": the closures are the same");
			assertEquals(off.facets(), on.facets(), name + ": the facets are the same, taint included");
			return false;
		}
		assertEquals(1, on.clean(), name);
		assertEquals(off.closures() - 2, on.closures(), name + ": the two closures without the restrictions are the ones that are not made");
		assertTrue(on.facets().taint().isEmpty() && on.facets().needs().isEmpty() && on.facets().anchors().isEmpty(), name + ": nothing is tainted: " + on.facets());
		assertTrue(off.facets().taint().containsAll(on.facets().taint()), name + ": the taint that is not made is the approximation by excess of the other");
		return true;
	}

	/** A piece with nothing that a witness could have made: the two closures are not made, nothing is tainted, and the other facets are the ones of the analysis that makes them. */
	@Test
	void aPieceWithNoWitnessIsAnalysedWithoutTheClosuresThatMakeThem() {
		for (Object[] named : new Object[][] { { "plain", CLEAN_PLAIN }, { "blank node of the data", CLEAN_BLANK_OF_THE_DATA }, { "the shared individuals are not named", ":y a :B .\n:y :v \"2\" .\n" } }) {
			assertTrue(bothWays((String) named[0], (String) named[1]), named[0] + " is skipped");
		}
		assertTrue(bothWays("a schema with no restriction that makes witnesses", SCHEMA_PLAIN, CLEAN_BY_THE_RESTRICTION), "skipped");
	}

	/**
	 * A restriction that is under a class (a {@code someValuesFrom} that gives {@code y} the class {@code E3}) is a class of the schema, and OWL Full gives every such class a prototype with a witness of its own,
	 * which the piece sees named in the closure: the piece is not skipped, and the taint of {@code y}, which only the restriction derives, is the one of the analysis that makes the closures.
	 */
	@Test
	void aRestrictionClassHasAWitnessOfItsOwnThatKeepsThePieceFromBeingSkipped() {
		Reasoner backend = WitnessMergeKit.full();
		Analysed on = analyse(backend, true, SCHEMA_BELOW, CLEAN_BY_THE_RESTRICTION);
		Analysed off = analyse(backend, false, SCHEMA_BELOW, CLEAN_BY_THE_RESTRICTION);
		assertEquals(0, on.clean(), "not skipped: " + on.facets());
		assertTrue(on.facets().witnesses() > 0, "the premise: the closure has a witness: " + on.facets());
		assertTrue(!on.facets().taint().isEmpty(), "and what only the restriction derives is tainted: " + on.facets());
		assertEquals(off.facets(), on.facets(), "the same facets");
	}

	/** A restriction over the class makes a witness even where a value exists: the piece is not skipped and the facets are the same. */
	@Test
	void aRestrictionOverTheClassMakesAWitnessEvenWhereAValueExists() {
		assertTrue(!bothWays("the value already exists", CLEAN_VALUE_EXISTS), "not skipped: the closure holds a node of the restriction");
	}

	/** A piece with a witness of the data (a restriction made a node that the piece did not have): the analysis is the whole one, and the facets are the same with the switch on and off. */
	@Test
	void aPieceWithAWitnessOfTheDataIsAnalysedAsBefore() {
		Reasoner backend = WitnessMergeKit.full();
		Analysed on = analyse(backend, true, WITNESS_OF_THE_DATA);
		Analysed off = analyse(backend, false, WITNESS_OF_THE_DATA);
		assertEquals(0, on.clean());
		assertEquals(off.closures(), on.closures(), "the closures are the same");
		assertEquals(off.facets(), on.facets(), "the facets are the same, taint included");
		assertTrue(on.facets().witnesses() > 0, "the premise: the piece has a witness: " + on.facets());
		assertTrue(!on.facets().taint().isEmpty(), "and what it makes is tainted: " + on.facets());
	}

	/** A piece that names an individual that the witnesses of the schema share ({@code m}, the enumeration of the range): not skipped, the same facets. */
	@Test
	void aPieceThatTouchesTheIndividualsThatTheWitnessesOfTheSchemaShareIsAnalysedAsBefore() {
		Reasoner backend = WitnessMergeKit.full();
		for (String data : new String[] { TOUCHES_THE_SHARED, WITNESS_AND_TOUCH }) {
			Analysed on = analyse(backend, true, data);
			Analysed off = analyse(backend, false, data);
			assertEquals(0, on.clean(), data);
			assertEquals(off.closures(), on.closures(), data);
			assertTrue(off.facets().touchesSchemaWitness(), "the premise: it touches the witnesses of the schema: " + off.facets());
			assertEquals(off.facets(), on.facets(), data);
		}
	}

	/** Skipping is made by the condition and by nothing else: the same piece with the switch on is skipped or not as the condition says, in either order of the two runs and on a backend that is new each time. */
	@Test
	void theConditionDoesNotDependOnWhatWasAnalysedBefore() {
		String[] order = { WITNESS_OF_THE_DATA, CLEAN_PLAIN, TOUCHES_THE_SHARED, CLEAN_BLANK_OF_THE_DATA, WITNESS_AND_TOUCH, CLEAN_PLAIN };
		boolean[] skipped = { false, true, false, true, false, true };
		Reasoner backend = WitnessMergeKit.full();
		for (int round = 0; round < 2; round++) {
			for (int i = 0; i < order.length; i++) {
				int at = round == 0 ? i : order.length - 1 - i;
				assertEquals(skipped[at] ? 1 : 0, analyse(backend, true, order[at]).clean(), "round " + round + " piece " + at);
			}
		}
	}

	/** The ties of a set of pieces: with the switch on they are at most the ones that the analysis made as before finds (no tie is made that the other does not make), and the pieces that are tied by a witness are tied. */
	@Test
	void theTiesOfThePiecesAreNeverMoreThanBefore() {
		String[][] sets = { { CLEAN_PLAIN, WITNESS_OF_THE_DATA, TOUCHES_THE_SHARED }, { CLEAN_BY_THE_RESTRICTION, CLEAN_PLAIN }, { WITNESS_AND_TOUCH, CLEAN_VALUE_EXISTS, CLEAN_BLANK_OF_THE_DATA },
			{ WITNESS_OF_THE_DATA, WITNESS_AND_TOUCH } };
		for (String[] set : sets) {
			Reasoner backend = WitnessMergeKit.full();
			WitnessMerge.Facets[] on = new WitnessMerge.Facets[set.length];
			WitnessMerge.Facets[] off = new WitnessMerge.Facets[set.length];
			for (int i = 0; i < set.length; i++) {
				on[i] = analyse(backend, true, set[i]).facets();
				off[i] = analyse(backend, false, set[i]).facets();
			}
			assertTrue(WitnessMerge.ties(on).none() || !WitnessMerge.ties(off).none(), "a tie found with the switch on is found with it off: " + List.of(set));
		}
	}

	// the production entries: the verdict of the cut and the closure of the cut are the ones of the whole world

	private static final String HAS_NO_WITNESS_VALID = SOME + ALL_C + BC + ENUMERATION + ":y a :B .\n:x a :K1 .\n";
	private static final String HAS_NO_WITNESS_INVALID = SOME + ALL_C + BC + ENUMERATION + ":y a :B , :C .\n:x a :K1 .\n";
	/** The restriction has the value that it asks for in the data: no witness is made, and the clash of {@code a} with the class that {@code K1} gives to the values of {@code q} is in the data. */
	private static final String VALUE_EXISTS_INVALID = SOME + ALL_C + BC + ":x a :K , :K1 ; :q :a .\n:a a :A , :B .\n";
	private static final String VALUE_EXISTS_VALID = SOME + ALL_C + BC + ":x a :K , :K1 ; :q :a .\n:a a :A , :C .\n";
	private static final String SHARED_THROUGH_THE_SCHEMA = SOME + ALL_C + BC + ENUMERATION + ":m a :B .\n:z a :K1 ; :q :m .\n";

	private static final Object[][] WORLDS = { { "W01", WitnessMergeLabTest.W01 }, { "W03", WitnessMergeLabTest.W03 }, { "H1", WitnessMergeLabTest.H1 }, { "H2", WitnessMergeLabTest.H2 },
		{ "CRIT-IFP", WitnessMergeLabTest.CRIT_IFP }, { "CRIT-FP", WitnessMergeLabTest.CRIT_FP }, { "no witness, valid", HAS_NO_WITNESS_VALID }, { "no witness, not valid", HAS_NO_WITNESS_INVALID },
		{ "value exists, not valid", VALUE_EXISTS_INVALID }, { "value exists, valid", VALUE_EXISTS_VALID }, { "shared through the schema", SHARED_THROUGH_THE_SCHEMA } };

	private record Cut(boolean declined, boolean valid, Set<org.apache.jena.graph.Node> blamed) {
	}

	private static Cut cut(Reasoner backend, Graph[] graphs) {
		Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
		try {
			SharedBaseKit.Cut made = SharedBaseKit.cut(backend, List.of(graphs), false);
			return new Cut(made.declined() != null, made.valid(), made.blamed());
		} finally {
			SharedBaseKit.restore(was);
		}
	}

	/** The validation of the cut: the same verdict with the switch on and off, and it is the verdict of Jena on the whole world (a world that is not valid in either is not valid in the other). */
	@Test
	void theVerdictOfTheValidationIsTheSameWithTheSwitchOnAndOff() {
		for (Object[] named : WORLDS) {
			String name = (String) named[0];
			Graph[] graphs = { padded((String) named[1]), padded("") };
			Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
			SharedBaseKit.Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
			Cut[] cuts = new Cut[2];
			for (int mode = 0; mode < 2; mode++) {
				WitnessMerge.forgetHints();
				switchTo(mode == 0);
				cuts[mode] = cut(SharedBaseKit.backend(SharedBaseKit.PROFILES[3]), graphs);
			}
			assertEquals(cuts[1].declined(), cuts[0].declined(), name + ": declined with the switch on as with it off");
			if (cuts[1].declined()) {
				continue;
			}
			assertEquals(whole.valid(), cuts[1].valid(), name + ": off, as Jena on the whole");
			assertEquals(whole.valid(), cuts[0].valid(), name + ": on, as Jena on the whole");
			assertEquals(cuts[1].blamed(), cuts[0].blamed(), name + ": the nodes blamed");
		}
	}

	/** The closure with one run: the answer of the cut, compared with the whole closure, has no difference with the switch on, and none with it off. */
	@Test
	void theClosureOfTheCutIsTheWholeOneWithTheSwitchOnAndOff() {
		for (Object[] named : WORLDS) {
			for (boolean on : new boolean[] { true, false }) {
				WitnessMerge.forgetHints();
				switchTo(on);
				Reasoner backend = WitnessMergeKit.full();
				AtomicInteger compared = new AtomicInteger();
				AtomicInteger skipped = new AtomicInteger();
				List<String> found = new ArrayList<>();
				for (int attempt = 0; attempt < 3; attempt++) {
					found = OnePassSlicingDifferentialTest.compare(backend, padded((String) named[1]), true, compared, skipped);
					if (found == null || found.isEmpty()) {
						break;
					}
				}
				assertTrue(found == null || found.isEmpty(), named[0] + " with the switch " + (on ? "on" : "off") + ": " + found);
			}
		}
	}
}
