/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationStoppedCutTest.java - the whole validation that follows a cut that stopped is told to the cost gate as a measure of the whole.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** In a class whose whole is estimated the gate measures the whole only from the validations that it is told; the one that the caller makes after a cut that stopped is the one it has. */
class SlicedValidationStoppedCutTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	@AfterEach
	void restore() {
		System.clearProperty(ValidationCostGate.TRIAL_BELOW_PROPERTY);
		System.clearProperty(ValidationCostGate.PROPERTY);
	}

	private static Graph graph(int statements) {
		Graph graph = GraphFactory.createDefaultGraph();
		for (int i = 0; i < statements; i++) {
			graph.add(Triple.create(NodeFactory.createURI("urn:example:s" + i), NodeFactory.createURI("urn:example:p"), NodeFactory.createURI("urn:example:o" + i)));
		}
		return graph;
	}

	@Test
	void theWholeValidationAfterAStoppedCutIsAMeasureOfTheWholeForTheGate() {
		System.setProperty(ValidationCostGate.TRIAL_BELOW_PROPERTY, "1");
		Reasoner backend = RDFSRuleReasonerFactory.theInstance().create(null);
		SlicedValidation validation = new SlicedValidation();
		Graph thin = graph(300);
		assertEquals(0, validation.gate().wholeCost(thin.size()), "nothing is known of the class");
		EvaluationStats.begin();
		try {
			assertTrue(validation.validateWholeAfterCut(backend, thin, 2).isValid());
		} finally {
			EvaluationStats.end();
		}
		assertTrue(validation.gate().wholeCost(thin.size()) > 0, "the class has a measure of the whole now");
	}

	@Test
	void withTheGateOffNothingIsTold() {
		System.setProperty(ValidationCostGate.TRIAL_BELOW_PROPERTY, "1");
		System.setProperty(ValidationCostGate.PROPERTY, "false");
		Reasoner backend = RDFSRuleReasonerFactory.theInstance().create(null);
		SlicedValidation validation = new SlicedValidation();
		Graph thin = graph(300);
		EvaluationStats.begin();
		try {
			validation.validateWholeAfterCut(backend, thin, 1);
		} finally {
			EvaluationStats.end();
		}
		assertEquals(0, validation.gate().wholeCost(thin.size()));
	}
}
