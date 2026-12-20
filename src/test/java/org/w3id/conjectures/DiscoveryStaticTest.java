/*
 * SPDX-License-Identifier: MIT
 * DiscoveryStaticTest.java - when the extra round of an evaluation can be skipped.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;

/**
 * The extra round that finds the declarations and the citations that nobody wrote is skipped when no rule can have produced
 * them: the standard reasoners derive nothing cognitive from plain data, so the cost of an evaluation stays what it was; they can
 * when the data hold an axiom of the schema, and a set of rules of the user can always.
 */
class DiscoveryStaticTest {
	private static final String EX = "urn:example:";

	private static Triple triple(String s, String p, String o) {
		return Triple.create(NodeFactory.createURI(s), NodeFactory.createURI(p), NodeFactory.createURI(o));
	}

	private static Evaluation.Snapshot snapshot(Triple realityTriple, Triple worldTriple) {
		Graph reality = GraphFactory.createDefaultGraph();
		reality.add(realityTriple);
		Graph world = GraphFactory.createDefaultGraph();
		world.add(worldTriple);
		return new Evaluation.Snapshot(reality, Map.of(NodeFactory.createURI(EX + "g"), world));
	}

	/** Plain data, labels and comments, and typings against the vocabulary give the standard reasoners nothing to derive. */
	@Test
	void plainDataNeverNeedTheRound() {
		Evaluation.Snapshot plain = snapshot(triple(EX + "Alice", EX + "believes", EX + "g"), triple(EX + "x", DecUtils.RDF_TYPE.getURI(), EX + "Cane"));
		assertFalse(Discovery.mayDerive(ReasonerRegistry.getRDFSReasoner(), plain));
		assertFalse(Discovery.mayDerive(ReasonerRegistry.getOWLReasoner(), plain));
		Evaluation.Snapshot annotated = snapshot(triple(EX + "Alice", DecUtils.RDFS_NS + "label", EX + "Alice"), triple(EX + "x", DecUtils.RDFS_NS + "comment", EX + "c"));
		assertFalse(Discovery.mayDerive(ReasonerRegistry.getRDFSReasoner(), annotated));
	}

	/** An axiom of the schema in the reality or in any graph, and a reasoner that runs the rules of the user, may derive anything. */
	@Test
	void anAxiomOrRulesNeedTheRound() {
		Evaluation.Snapshot plain = snapshot(triple(EX + "Alice", EX + "believes", EX + "g"), triple(EX + "x", DecUtils.RDF_TYPE.getURI(), EX + "Cane"));
		Evaluation.Snapshot inReality = snapshot(triple(EX + "thinks", DecUtils.RDFS_NS + "subPropertyOf", EX + "believes"), triple(EX + "x", EX + "p", EX + "y"));
		Evaluation.Snapshot inWorld = snapshot(triple(EX + "Alice", EX + "believes", EX + "g"), triple(EX + "Cane", DecUtils.RDFS_NS + "subClassOf", EX + "Animale"));
		Evaluation.Snapshot functional = snapshot(triple(EX + "Alice", EX + "believes", EX + "g"), triple(EX + "believes", DecUtils.RDF_TYPE.getURI(), DecUtils.OWL_NS + "FunctionalProperty"));
		assertTrue(Discovery.mayDerive(ReasonerRegistry.getRDFSReasoner(), inReality));
		assertTrue(Discovery.mayDerive(ReasonerRegistry.getOWLReasoner(), inWorld));
		assertTrue(Discovery.mayDerive(ReasonerRegistry.getOWLReasoner(), functional));
		GenericRuleReasoner rules = new GenericRuleReasoner(Rule.parseRules("[r: (?x <" + EX + "p> ?y) -> (?x <" + EX + "q> ?y)]"));
		assertTrue(Discovery.mayDerive(rules, plain));
	}

	/** The reasoner with no rules at all (the profile without inference) and the micro and mini OWL ones give nothing to derive from plain data. */
	@Test
	void otherStandardReasonersNeedNoRoundOnPlainData() {
		Evaluation.Snapshot plain = snapshot(triple(EX + "Alice", EX + "believes", EX + "g"), triple(EX + "x", DecUtils.RDF_TYPE.getURI(), EX + "Cane"));
		assertFalse(Discovery.mayDerive(new org.apache.jena.reasoner.rulesys.FBRuleReasoner(new java.util.ArrayList<>()), plain));
		assertFalse(Discovery.mayDerive(ReasonerRegistry.getOWLMiniReasoner(), plain));
		assertFalse(Discovery.mayDerive(ReasonerRegistry.getOWLMicroReasoner(), plain));
	}

	/** An axiom is an axiom whatever the reasoner and whatever the place: an equivalent class or an inverse in a graph makes the round necessary. */
	@Test
	void anyAxiomOfTheSchemaNeedsTheRound() {
		for (String axiom : new String[] { "equivalentClass", "inverseOf", "sameAs", "subClassOf", "domain", "range" }) {
			String namespace = axiom.equals("sameAs") || axiom.equals("equivalentClass") || axiom.equals("inverseOf") ? DecUtils.OWL_NS : DecUtils.RDFS_NS;
			Evaluation.Snapshot inWorld = snapshot(triple(EX + "Alice", EX + "believes", EX + "g"), triple(EX + "a", namespace + axiom, EX + "b"));
			assertTrue(Discovery.mayDerive(ReasonerRegistry.getOWLMiniReasoner(), inWorld), axiom);
		}
	}
}
