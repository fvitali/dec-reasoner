/*
 * SPDX-License-Identifier: MIT
 * SliceLinksMergedCandidatesTest.java - the branch of SliceLinks#candidates that puts together the entries of a node and the ones that do not know the place (case C35 of the independent tester).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.jena.graph.Graph;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Case C35 of the tester of the invariants (2026-12-10), which is not a violation but a case of coverage: a rule set of the user in which the rule {@code mk} makes a fresh value with
 * {@code makeTemp} for every instance of the domain of a property, so that the pool has a statement {@code (x has ?)} with a node that is not known, and the rule {@code inv} reads
 * {@code (?b ?p ?o)} with {@code ?p} and {@code ?o} known, where the list of the object (with the entry that does not know it) is shorter than the one of the 12 statements of {@code ex:has}. It
 * reaches the one branch that no other test reaches, the one counted by {@link SliceLinks#MERGED}. The whole union and the cut are invalid ({@code u} and {@code w} share the value {@code ex:o} of an
 * inverse functional property, so they are the same, and they are said to be different), the branch is taken (the counter is above 0) and the verdict is the same with the list of the first known place
 * ({@link SliceLinks#shortestCandidates} false, as before E08-T076a).
 */
class SliceLinksMergedCandidatesTest {
	private static final String RULES = "@prefix ex: <urn:ex:>.\n"
		+ "[mk: (?p rdfs:domain ?c), (?x rdf:type ?c), makeTemp(?t) -> (?x ?p ?t)]\n"
		+ "[inv: (?p rdf:type owl:InverseFunctionalProperty), (?a ?p ?o), (?b ?p ?o), notEqual(?a, ?b) -> (?a owl:sameAs ?b)]\n"
		+ "[v: (?v rb:validation on()) -> [vb: (?X rb:violation error('conflict', 'same and different', ?Y)) <- (?X owl:differentFrom ?Y), (?X owl:sameAs ?Y)]]\n";

	@AfterEach
	void restore() {
		SlicingKit.reset();
		SliceLinks.stats = null;
		SliceLinks.shortestCandidates = true;
		SlicedValidation.declined = null;
	}

	@Test
	void theBranchThatMergesTheEntriesWithoutAPlaceIsTakenAndTheVerdictIsJenas() {
		SlicingKit.init();
		Map<String, int[]> stats = new ConcurrentHashMap<>();
		SliceLinks.stats = stats;
		Reasoner backend = new GenericRuleReasoner(Rule.parseRules(RULES));
		StringBuilder many = new StringBuilder();
		for (int i = 0; i < 12; i++) {
			many.append("ex:y" + i + " ex:has ex:z" + i + " . ");
		}
		Graph a = SlicingKit.parse("ex:has a owl:InverseFunctionalProperty . ex:has rdfs:domain ex:C . ex:x a ex:C . " + many + "ex:u ex:has ex:o .");
		Graph b = SlicingKit.parse("ex:w ex:has ex:o . ex:u owl:differentFrom ex:w .");
		Graph whole = GraphFactory.createDefaultGraph();
		a.find().forEachRemaining(whole::add);
		b.find().forEachRemaining(whole::add);
		boolean expected = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(whole)).validate().isValid();
		assertEquals(false, expected, "Jena says the whole union is invalid");
		for (boolean shortest : new boolean[] { true, false }) {
			SliceLinks.shortestCandidates = shortest;
			stats.clear();
			List<String> why = new ArrayList<>();
			SlicedValidation.declined = why::add;
			ValidityReport cut = new SlicedValidation().validate(backend, whole, List.of(a, b), part -> ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(part)).validate().isValid());
			SlicedValidation.declined = null;
			assertNotNull(cut, "the validation is cut, declined: " + why);
			assertEquals(expected, cut.isValid(), "shortestCandidates=" + shortest + ": the cut gives Jena's verdict");
			int merged = stats.getOrDefault(SliceLinks.MERGED, new int[1])[0];
			if (shortest) {
				assertTrue(merged > 0, "the branch of the entries that do not know the place is taken");
			}
		}
	}
}
