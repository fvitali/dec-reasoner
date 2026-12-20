/*
 * SPDX-License-Identifier: MIT
 * OnePassSlicingJena30Test.java - what a run of Jena does not give (the visibility of the forward rules, JENA-30) is not given by the cut world either.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.util.List;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The world of section 2.3 of the design: {@code Cane rdfs:subClassOf Mammifero}, {@code Mammifero rdfs:subClassOf Animale}, {@code rex a Cane}, {@code zed a Pesce}, with no declaration of a class, and
 * data enough to be cut. One run of Jena does not give, in OWL Mini and Full, {@code Cane rdfs:subClassOf Animale} (the transitivity is not a rule there and the prototypes of the classes, which would chain,
 * need the class to be a fact that the forward rules see: JENA-30), and gives {@code rex a Animale}; no profile gives {@code Pesce a owl:Class} in one run (a class that only the data use). The cut world
 * has what the run on the whole world has of these statements, and no more: the cut adds nothing of its own (neither the typing of the classes that the fixed point gives at its second run, nor the
 * closure of the schema), which is what makes the answer of a cut world the stable part of Jena's and not another thing.
 */
class OnePassSlicingJena30Test {
	private static final String EX = "urn:example:slicing:";
	private static final Node TYPE = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type");
	private static final Node SUB_CLASS = NodeFactory.createURI("http://www.w3.org/2000/01/rdf-schema#subClassOf");
	private static final Node OWL_CLASS = NodeFactory.createURI("http://www.w3.org/2002/07/owl#Class");

	static Stream<String> profiles() {
		return SlicingDifferentialTest.profiles();
	}

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		Slicing.observer = null;
	}

	private static Node ex(String name) {
		return NodeFactory.createURI(EX + name);
	}

	private static Graph world() {
		Graph graph = org.apache.jena.sparql.graph.GraphFactory.createDefaultGraph();
		graph.add(Triple.create(ex("Cane"), SUB_CLASS, ex("Mammifero")));
		graph.add(Triple.create(ex("Mammifero"), SUB_CLASS, ex("Animale")));
		graph.add(Triple.create(ex("rex"), TYPE, ex("Cane")));
		graph.add(Triple.create(ex("zed"), TYPE, ex("Pesce")));
		for (int i = 0; i < 40; i++) {
			graph.add(Triple.create(ex("w" + i), ex("link"), ex("v" + i)));
		}
		return graph;
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theCutWorldHasWhatOneRunOfJenaHasOfTheStatementsThatTheFixedPointAddsAndNoMore(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Graph world = world();
		Graph single = OnePassKit.closure(backend, world, false, false);
		int[] cuts = { 0 };
		Slicing.observer = plan -> cuts[0]++;
		Graph cut = OnePassKit.closure(backend, world, true, false);
		assertNotNull(single);
		assertNotNull(cut);
		assertTrue(cuts[0] > 0, "the world is cut");
		List<Triple> statements = List.of(Triple.create(ex("Cane"), SUB_CLASS, ex("Animale")), Triple.create(ex("rex"), TYPE, ex("Animale")), Triple.create(ex("Cane"), TYPE, OWL_CLASS),
			Triple.create(ex("Pesce"), TYPE, OWL_CLASS));
		for (Triple t : statements) {
			assertEquals(single.contains(t), cut.contains(t), profile + ": " + t + " is in the run of the whole world: " + single.contains(t));
		}
		assertTrue(cut.contains(statements.get(1)), "rex is an Animale in one run");
		assertFalse(cut.contains(statements.get(3)), "Pesce is not typed as a class in one run: the cut does not add what the second run of the fixed point gives");
		boolean chained = profile.equals(OWLMiniReasonerFactory.URI) || profile.equals(OWLFBRuleReasonerFactory.URI);
		if (chained) {
			assumeFalse(single.contains(statements.get(0)), "Jena changed: the transitivity of the sub-classes is given in one run");
			assertFalse(cut.contains(statements.get(0)), "the cut does not chain the sub-classes that one run does not chain (the schema is not closed by the cut)");
		}
	}
}
