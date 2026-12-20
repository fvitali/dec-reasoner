/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationGateTest.java - the cost gate of the cut validations gives the verdict of the whole graph on either path, the counters of the identification and of the validations count.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Two things. The cost gate chooses, before the partition, between the cut and the whole validation, from the times; the two give the verdict of the whole graph (and, for a graph that is not
 * valid, Jena's own report), so a series of unions validated through one {@link SlicedValidation} with the gate on, which goes through both paths (the trial of a class validates three whole
 * and then three cut, whatever the clock says), must say for each what the whole union says, as with the gate off and as with the cut forced. And the counters of {@link EvaluationStats}
 * for the identification of the slices and for the validations by kind count what the cut and the whole path do.
 */
class SlicedValidationGateTest {
	private static final String EX = "urn:example:gate:";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final Node TYPE = NodeFactory.createURI(RDF + "type");

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	static Stream<String> profiles() {
		return Stream.of(RDFSRuleReasonerFactory.URI, OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI);
	}

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(Slicing.MIN_PROPERTY, "10");
		System.setProperty(Slicing.MAX_SLICE_PROPERTY, "1");
		EvaluationStats.begin();
	}

	@AfterEach
	void restore() {
		for (String property : List.of(Slicing.PROPERTY, Slicing.MIN_PROPERTY, Slicing.MAX_SLICE_PROPERTY, SlicedValidation.AUTO_PROPERTY, ValidationCostGate.PROPERTY)) {
			System.clearProperty(property);
		}
		SlicedValidation.declined = null;
		SlicedValidation.observer = null;
		EvaluationStats.end();
	}

	private static Node ex(String name) {
		return NodeFactory.createURI(EX + name);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static ValidityReport whole(Reasoner backend, Graph graph) {
		return ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(graph)).validate();
	}

	private static Graph union(Graph... parts) {
		Graph out = GraphFactory.createDefaultGraph();
		for (Graph part : parts) {
			part.find().forEachRemaining(out::add);
		}
		return out;
	}

	/**
	 * The two holders of a work (a functional property with two values that are different) and {@code others} independent statements: the union is not valid when {@code conflict}, else the
	 * second holder is the same as the first and the union is valid.
	 */
	private static Graph[] holders(int others, boolean conflict) {
		Node holder = ex("holder");
		Graph reality = GraphFactory.createDefaultGraph();
		Graph world = GraphFactory.createDefaultGraph();
		for (Graph g : List.of(reality, world)) {
			g.add(t(holder, TYPE, NodeFactory.createURI(OWL + "FunctionalProperty")));
			g.add(t(holder, TYPE, NodeFactory.createURI(OWL + "ObjectProperty")));
		}
		reality.add(t(ex("work"), holder, ex("museumA")));
		reality.add(t(ex("museumA"), NodeFactory.createURI(OWL + "differentFrom"), ex("museumB")));
		for (int i = 0; i < others; i++) {
			reality.add(t(ex("other" + i), ex("link"), ex("thing" + i)));
		}
		world.add(t(ex("work"), holder, conflict ? ex("museumB") : ex("museumA")));
		return new Graph[] { reality, world };
	}

	/** What a series of unions of different sizes says through one {@link SlicedValidation}, against what the whole union says: null when they agree. */
	private static String differences(Reasoner backend, int unions) {
		SlicedValidation sliced = new SlicedValidation();
		for (int i = 0; i < unions; i++) {
			Graph[] parts = holders(12 + 3 * (i % 5), i % 3 == 0);
			Graph thin = union(parts);
			ValidityReport expected = whole(backend, thin);
			ValidityReport actual = sliced.validate(backend, thin, List.of(parts), part -> whole(backend, part).isValid());
			if (actual == null) {
				// not cut and not for the cost: the caller validates it whole
				continue;
			}
			if (expected.isValid() != actual.isValid()) {
				return "union " + i + " is " + (expected.isValid() ? "valid" : "not valid") + " and the answer says " + (actual.isValid() ? "valid" : "not valid");
			}
			Set<Node> blamed = OwlControl.focuses(expected);
			if (!expected.isValid() && !blamed.equals(OwlControl.focuses(actual))) {
				return "union " + i + ": the nodes blamed differ: " + blamed + " against " + OwlControl.focuses(actual);
			}
		}
		return null;
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void withTheGateOnTheVerdictsAreThoseOfTheWholeUnions(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		assertNull(differences(backend, 40));
		EvaluationStats stats = EvaluationStats.current();
		assertTrue(stats.gateWholes() >= 3, "the trial validated whole: " + stats.gateWholes());
		assertTrue(stats.gateCuts() >= 3, "and cut: " + stats.gateCuts());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void withTheGateOffAndWithTheCutForcedTheVerdictsAreThoseOfTheWholeUnions(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		System.setProperty(ValidationCostGate.PROPERTY, "false");
		assertNull(differences(backend, 20));
		assertEquals(0, EvaluationStats.current().gateCuts() + EvaluationStats.current().gateWholes(), "no choice is counted with the gate off");
		System.clearProperty(ValidationCostGate.PROPERTY);
		System.setProperty(SlicedValidation.AUTO_PROPERTY, "false");
		assertNull(differences(backend, 20));
		assertEquals(0, EvaluationStats.current().gateWholes(), "the switch of the cost gates forces the cut");
	}

	@Test
	void theCutCountsTheIdentificationAndThePiecesAndTheConfirmation() {
		// nothing is said to be valid by itself, so that no group is left out, and the share of the pieces that would decline the cut is off: every group is validated
		// (sharedBase off: the confirmation on the whole graph that this test counts is the mechanism of before E08-T101a, §9.3 of docs/paper/studio-base-comune.md)
		System.setProperty(SlicedValidation.SHARED_PROPERTY, "false");
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		System.setProperty(SlicedValidation.AUTO_PROPERTY, "false");
		EvaluationStats stats = EvaluationStats.current();
		SlicedValidation sliced = new SlicedValidation();
		Graph[] valid = holders(20, false);
		ValidityReport report = sliced.validate(backend, union(valid), List.of(valid), null);
		assertNotNull(report);
		assertTrue(report.isValid());
		assertEquals(1, stats.identifications(EvaluationStats.Identification.GROUPING), "one partition: the groups");
		assertEquals(1, stats.identifications(EvaluationStats.Identification.CHOICE), "one partition: the choice");
		assertTrue(stats.validations(EvaluationStats.Validation.PIECE) > 0, "the pieces were validated");
		assertEquals(0, stats.validations(EvaluationStats.Validation.CONFIRM));
		assertEquals(0, stats.validations(EvaluationStats.Validation.UNION), "the cut validated no whole union");
		long pieces = stats.validations(EvaluationStats.Validation.PIECE);
		Graph[] conflict = holders(20, true);
		ValidityReport invalid = sliced.validate(backend, union(conflict), List.of(conflict), null);
		assertNotNull(invalid);
		assertFalse(invalid.isValid());
		assertEquals(1, stats.validations(EvaluationStats.Validation.CONFIRM), "a piece that is not valid: the whole graph is validated again");
		assertEquals(2, stats.identifications(EvaluationStats.Identification.GROUPING));
		assertTrue(stats.validations(EvaluationStats.Validation.PIECE) >= pieces);
		assertTrue(stats.identificationMillis(EvaluationStats.Identification.GROUPING) >= 0);
	}

	@Test
	void theWholePathCountsTheValidationsByKind() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		EvaluationStats stats = EvaluationStats.current();
		SlicedValidation sliced = new SlicedValidation();
		// the first graphs of a class are validated whole, by the gate: a union (two parts), then a graph of one part
		Graph[] parts = holders(20, false);
		ValidityReport union = sliced.validate(backend, union(parts), List.of(parts), part -> whole(backend, part).isValid());
		assertNotNull(union, "the gate validated the union whole and gave the report");
		assertTrue(union.isValid());
		assertEquals(1, stats.validations(EvaluationStats.Validation.UNION));
		Graph alone = union(parts);
		ValidityReport one = sliced.validate(backend, alone, List.of(alone), null);
		assertNotNull(one);
		assertEquals(1, stats.validations(EvaluationStats.Validation.ALONE));
		assertEquals(0, stats.identifications(EvaluationStats.Identification.GROUPING), "nothing was partitioned");
		assertEquals(2, stats.gateWholes());
		assertEquals(0, stats.gateCuts());
	}

	@Test
	void theValidationsOfThePartsThatTheChoiceAsksForAreNotIdentification() throws InterruptedException {
		// the choice of the pieces asks whether each part is valid by itself: that is the backend's work, here a second each; the time of the identification must not have it
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		System.setProperty(ValidationCostGate.PROPERTY, "false");
		EvaluationStats stats = EvaluationStats.current();
		Graph[] parts = holders(30, false);
		AtomicInteger asked = new AtomicInteger();
		ValidityReport report = new SlicedValidation().validate(backend, union(parts), List.of(parts), part -> {
			asked.incrementAndGet();
			try {
				Thread.sleep(1000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return whole(backend, part).isValid();
		});
		assertNotNull(report);
		assertEquals(2, asked.get(), "the two parts were asked about");
		long identification = stats.identificationMillis(EvaluationStats.Identification.GROUPING) + stats.identificationMillis(EvaluationStats.Identification.CHOICE);
		assertTrue(identification < 1500, "the two seconds of the validations of the parts are not identification: " + identification + " ms");
	}

	@Test
	void theClosureCountsItsIdentification() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		EvaluationStats stats = EvaluationStats.current();
		Graph world = holders(30, false)[0];
		new BackendClosure(backend, new ClosureMemo().begin(), stats, true).deducedByBackend(world);
		assertTrue(stats.identifications(EvaluationStats.Identification.CLOSURE) >= 1, "the plan of the slices of the closure was timed");
		assertEquals(0, stats.identifications(EvaluationStats.Identification.GROUPING), "no validation was asked");
	}

	@Test
	void aGraphWithFewerDataStatementsThanTheMinimumIsDeclinedBeforeTheSchemaIsRead() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Graph graph = GraphFactory.createDefaultGraph();
		// a schema that the cut does not serve (a type of the OWL namespace that it does not know) and few data
		graph.add(t(ex("ontology"), TYPE, NodeFactory.createURI(OWL + "Ontology")));
		for (int i = 0; i < 5; i++) {
			graph.add(t(ex("s" + i), ex("p"), ex("o" + i)));
		}
		assertEquals("only 5 data statements", Slicing.groups(graph, backend, 100).why(), "the least number of data statements is looked at first");
		assertTrue(Slicing.groups(graph, backend).why().contains("Ontology"), "with no least the schema is read, and it is not served");
		assertEquals("only 5 data statements", Slicing.groups(graph, backend, 6).why());
		assertTrue(Slicing.groups(graph, backend, 5).why().contains("Ontology"), "five are enough: the schema is read");
		List<String> reasons = new ArrayList<>();
		SlicedValidation.declined = reasons::add;
		System.setProperty(Slicing.MIN_PROPERTY, "100");
		System.setProperty(ValidationCostGate.PROPERTY, "false");
		assertNull(new SlicedValidation().validate(backend, graph, List.of(graph), null));
		assertEquals(List.of("only 5 data statements"), reasons);
	}
}
