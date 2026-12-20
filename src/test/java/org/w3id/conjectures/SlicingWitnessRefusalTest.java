/*
 * SPDX-License-Identifier: MIT
 * SlicingWitnessRefusalTest.java - the refusal of the cut for a backend that makes witnesses and a schema with a restriction that has them, for the closure and the validation.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The witness of a data node {@code x} ({@code some1b}, {@code min1b} of OWL Full) is a node that no statement of the data has: the ties do not see it, and what the data of {@code x} give it reaches the
 * other groups through the constants of the schema. The worlds here are the ones that the criterion of E08-T105a ({@code witnesses=fine}) lets through and that
 * lose a statement of the closure, and the default ({@code refuse}) does not cut them. Each is a data node with two classes, and a node of another group.
 */
class SlicingWitnessRefusalTest {
	private static final String PRE = "@prefix : <urn:example:slicing:> . @prefix owl: <http://www.w3.org/2002/07/owl#> . @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> . @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n";
	private static final String SOME = ":K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:someValuesFrom :A ] .\n:A a owl:Class .\n:q a owl:ObjectProperty .\n";
	private static final String MIN = ":K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:minCardinality \"1\"^^<http://www.w3.org/2001/XMLSchema#nonNegativeInteger> ] .\n:q a owl:ObjectProperty .\n";
	private static final String ALL_C = ":K1 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:allValuesFrom :C ] .\n:C a owl:Class .\n";
	private static final String BC = ":B a owl:Class ; owl:disjointWith :C .\n";
	/** A member of an enumeration that no schema statement ties to the other nodes: its data are in a group of their own. */
	private static final String ENUMERATION = ":E a owl:Class ; owl:oneOf ( :m ) .\n:q rdfs:range :E .\n";
	/** The witness of {@code x} is typed with the enumeration only by the data of {@code x}: the class of the second restriction. */
	private static final String ALL_E2 = ":K2 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:allValuesFrom :E2 ] .\n:E2 a owl:Class ; owl:oneOf ( :m2 ) .\n";

	private static final String W01 = SOME + ALL_C + BC + ENUMERATION + ":m a :B .\n:x a :K , :K1 .\n";
	private static final String W03 = MIN + ALL_C + BC + ENUMERATION + ":m a :B .\n:x a :K , :K1 .\n";
	/** No constant in the witness of the prototype of {@code K}: the criterion of E08-T105a does not see the enumeration that only the data of {@code x} give to the witness. */
	private static final String DATA_CONDITIONAL = SOME + ALL_C + ALL_E2 + BC + ":m2 a :B .\n:x a :K , :K1 , :K2 .\n";
	/** The witness has the class {@code C} by the data of {@code x}, and the rule of disjoint classes gives it a difference with every node {@code B} of any group: no instance of {@code C} among the data. */
	private static final String DIFFERENCES = SOME + ALL_C + BC + ":y a :B .\n:x a :K , :K1 .\n";

	private final String[] saved = { Slicing.witnesses, Slicing.schemaLinks };

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(Slicing.MAX_SLICE_PROPERTY, "1");
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		System.clearProperty(Slicing.MAX_SLICE_PROPERTY);
		Slicing.witnesses = saved[0];
		Slicing.schemaLinks = saved[1];
		Slicing.declined = null;
	}

	private static Graph world(String turtle) {
		StringBuilder text = new StringBuilder(PRE).append(turtle);
		for (int i = 0; i < 16; i++) {
			text.append(":a").append(i).append(" a :Pad ; :v \"v").append(i).append("\" .\n");
		}
		Graph g = GraphFactory.createDefaultGraph();
		RDFDataMgr.read(g, new StringReader(text.toString()), null, Lang.TURTLE);
		return g;
	}

	private static Reasoner full() {
		return BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
	}

	private static String declinedWith(String turtle, Reasoner backend) {
		List<String> why = new ArrayList<>();
		Slicing.declined = why::add;
		try {
			return Slicing.plan(world(turtle), backend, true) == null ? String.join("; ", why) : null;
		} finally {
			Slicing.declined = null;
		}
	}

	/** What the last {@link #problems} compared and skipped (a world that is not cut is skipped by the comparison). */
	private static final AtomicInteger COMPARED = new AtomicInteger();
	private static final AtomicInteger SKIPPED = new AtomicInteger();

	private static List<String> problems(String turtle) {
		Reasoner backend = full();
		COMPARED.set(0);
		SKIPPED.set(0);
		List<String> last = List.of();
		for (int attempt = 0; attempt < 3; attempt++) {
			List<String> found = OnePassSlicingDifferentialTest.compare(backend, world(turtle), true, COMPARED, SKIPPED);
			last = found == null ? List.of() : found;
			if (!last.isEmpty()) {
				return last;
			}
		}
		return last;
	}

	/** The closure: with the default the worlds are not cut, so the answer is the whole one; the reason names the restriction. */
	@Test
	void theClosureOfFullIsNotCutAndIsTheWholeOne() {
		for (String[] named : new String[][] { { "W01", W01 }, { "W03", W03 }, { "data-conditional", DATA_CONDITIONAL }, { "differences", DIFFERENCES } }) {
			Slicing.witnesses = "refuse";
			String why = declinedWith(named[1], full());
			assertTrue(why != null && why.contains("makes witnesses"), named[0] + ": " + why);
			assertTrue(problems(named[1]).isEmpty(), named[0] + ": " + problems(named[1]));
			assertTrue(COMPARED.get() == 0, named[0] + " is not cut, so the comparison has nothing to compare: " + COMPARED + " compared");
		}
	}

	/** The refusal does not look at the name of the engine: Mini makes no witnesses and the same schemas are cut. */
	@Test
	void miniMakesNoWitnessesAndIsCut() {
		Reasoner mini = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		for (String turtle : new String[] { W01, DATA_CONDITIONAL, DIFFERENCES }) {
			assertNull(declinedWith(turtle, mini), "Mini is cut");
		}
	}

	/** A schema with no restriction that makes witnesses is still cut in Full (the refusal is not a refusal of Full). */
	@Test
	void fullWithoutAnExistentialOrAMinimumIsCut() {
		String turtle = ALL_C.replace(":C a owl:Class .", ":C a owl:Class .\n:q a owl:ObjectProperty .") + BC + ":y a :B .\n:x a :K1 .\n";
		assertNull(declinedWith(turtle, full()), "no witness is made");
		assertTrue(problems(turtle).isEmpty(), () -> String.valueOf(problems(turtle)));
		assertTrue(COMPARED.get() > 0, "the world is cut and compared: skipped " + SKIPPED);
	}

	/**
	 * validation: with {@code witnesses=fine} the cut says "valid" where Jena says "not valid" (W01, W03: E08-T121a; the data-conditional one, where the criterion of E08-T105a sees no constant in the witness of the
	 * schema alone: a hole that is not the one of E08-T121a). The test says what the refusal is for: if it fails, the refusal may be narrower.
	 */
	@Test
	void withFineTheValidationSaysValidWhereJenaDoesNot() {
		Slicing.witnesses = "fine";
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
		for (String[] named : new String[][] { { "W01", SOME + ALL_C + BC + ENUMERATION, ":x a :K , :K1 .", ":m a :B ." }, { "W03", MIN + ALL_C + BC + ENUMERATION, ":x a :K , :K1 .", ":m a :B ." },
			{ "data-conditional", SOME + ALL_C + ALL_E2 + BC, ":x a :K , :K1 , :K2 .", ":m2 a :B ." } }) {
			Graph[] graphs = { world(named[1] + named[2]), world(named[3]) };
			SharedBaseKit.Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
			Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
			try {
				SharedBaseKit.Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
				System.out.println("FINE-VALIDATION " + named[0] + " jena=" + whole.valid() + " cut=" + (cut.declined() != null ? "declined:" + cut.declined() : String.valueOf(cut.valid())));
				assertTrue(cut.declined() == null && !whole.valid() && cut.valid(), named[0] + ": jena " + whole.valid() + ", cut " + (cut.declined() != null ? cut.declined() : cut.valid()));
			} finally {
				SharedBaseKit.restore(was);
			}
		}
	}

	/** And with the default the same worlds are refused and so validated whole: the verdict is Jena's. */
	@Test
	void withTheDefaultTheValidationIsJenas() {
		Slicing.witnesses = "refuse";
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
		for (String[] named : new String[][] { { "W01", SOME + ALL_C + BC + ENUMERATION, ":x a :K , :K1 .", ":m a :B ." }, { "data-conditional", SOME + ALL_C + ALL_E2 + BC, ":x a :K , :K1 , :K2 .", ":m2 a :B ." } }) {
			Graph[] graphs = { world(named[1] + named[2]), world(named[3]) };
			SharedBaseKit.Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
			Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
			try {
				SharedBaseKit.Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
				assertTrue(!whole.valid(), named[0] + ": Jena says not valid");
				assertTrue(cut.declined() != null && cut.declined().contains("makes witnesses"), named[0] + ": " + cut.declined());
			} finally {
				SharedBaseKit.restore(was);
			}
		}
	}

	/**
	 * The closure, with the refusal for the validation only: the hole of the validation has not been shown for the closure (the worlds are cut in 17 slices and the answer is the whole one, constants and
	 * blank nodes); a test that documents it, not a proof: the default refuses the closure too (section 13.7 of the diagnosis).
	 */
	@Test
	void theClosureOfTheSameWorldsHasNotBeenShownToLoseAnything() {
		Slicing.witnesses = "validation";
		for (String[] named : new String[][] { { "W01", W01 }, { "W03", W03 }, { "data-conditional", DATA_CONDITIONAL }, { "differences", DIFFERENCES } }) {
			List<String> found = problems(named[1]);
			System.out.println("CLOSURE " + named[0] + " " + found + " compared " + COMPARED + " skipped " + SKIPPED);
			assertTrue(COMPARED.get() > 0, named[0] + " is cut and compared: skipped " + SKIPPED);
			assertTrue(found.isEmpty(), named[0] + ": " + found);
		}
	}

	/** The reason is the one of the restriction, for the closure and for the validation (one reason, both entries). */
	@Test
	void theValidationGroupsAreRefusedForTheSameReason() {
		Slicing.witnesses = "refuse";
		Slicing.Grouped grouped = Slicing.groups(world(W01), full());
		assertNotNull(grouped.why(), "the groups of the validation");
		assertTrue(grouped.why().contains("makes witnesses"), grouped.why());
		assertNull(Slicing.groups(world(W01), BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false)).why(), "Mini");
		Slicing.witnesses = "fine";
		assertNull(Slicing.groups(world(W01), full()).why(), "the switch fine does not refuse");
	}
}
