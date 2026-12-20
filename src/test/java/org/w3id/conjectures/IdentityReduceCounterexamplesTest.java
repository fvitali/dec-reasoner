/*
 * SPDX-License-Identifier: MIT
 * IdentityReduceCounterexamplesTest.java - one world made by hand for each condition of the reduction of the identities, with the mutant that takes the condition away (T4 and T10).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Each condition of the reduction (C1 one term, C2 no literal, C3 no {@code owl:differentFrom}, C4 the term is in no atom of data of an environment, C5 it is not the predicate of a head, C6 it is
 * in no test of the kind of a node or {@code notEqual}, also in the environments that the {@code notEqual} discards, and inside no functor) has a world in which the reduction that does not make the check
 * (the mutants of {@link SliceLinks#reduceMutant}) loses environments of the rules, the ones that the closure of the schema with the identities has: the environments with the reduction as it is are
 * the ones without it. The measure is the one of the lemma (the environments, not the groups: for these worlds no random search found an answer that differs, which is why the conditions are proved, not
 * observed). Mutant 3 (the pairs) and 9 (the identities of the term) are in {@link IdentityReduceRefusalTest}.
 */
class IdentityReduceCounterexamplesTest {
	private static final Triple LITERAL = Triple.create(NodeFactory.createLiteralString("same"), NodeFactory.createURI("http://www.w3.org/2002/07/owl#sameAs"), NodeFactory.createURI("urn:ex:m"));

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	@AfterEach
	void restore() {
		SliceLinks.identityReduce = true;
		SliceLinks.reduceMutant = 0;
	}

	private static Set<String> environments(Graph input, Reasoner backend, boolean reduce, int mutant) {
		List<Triple> schema = new ArrayList<>();
		List<Triple> data = new ArrayList<>();
		input.find().forEachRemaining(t -> (Slicing.isSchema(t) ? schema : data).add(t));
		SliceLinks.identityReduce = reduce;
		SliceLinks.reduceMutant = mutant;
		try {
			return SliceLinks.environmentsOf(data, schema, backend);
		} finally {
			SliceLinks.reduceMutant = 0;
			SliceLinks.identityReduce = true;
		}
	}

	/** How many environments of the closure with all the identities the reduction (as it is, or with the mutant) does not have. */
	private static int lost(String a, String b, int profile, int mutant, boolean literal) {
		Reasoner backend = BaseReasoners.create(IdentityReduceWorlds.PROFILES[profile], null, false);
		Graph input = IdentityReduceWorlds.input(backend, List.of(SlicingKit.parse(a), SlicingKit.parse(b)), false);
		if (literal) {
			input.add(LITERAL);
		}
		Set<String> without = environments(input, backend, false, 0);
		Set<String> with = environments(input, backend, true, mutant);
		Set<String> gone = new TreeSet<>(without);
		gone.removeAll(with);
		return gone.size();
	}

	private static final String ENUM = "ex:E owl:oneOf ( ex:m ) . ex:p rdfs:range ex:E . ";

	/** A world, and the mutant that must lose environments in it. */
	private record Case(String name, String a, String b, int mutant, boolean literal) {
	}

	private static final List<Case> CASES = List.of(
		new Case("C2 a literal in the component", ENUM, "ex:i ex:p ex:b . ex:b owl:sameAs ex:m .", 8, true),
		new Case("C3 a differentFrom at a node of the component", ENUM, "ex:i ex:p ex:b . ex:b owl:sameAs ex:m . ex:b owl:differentFrom ex:z .", 4, false),
		new Case("C4 the term in an atom of data (a restriction on a value)", "ex:R a owl:Restriction ; owl:onProperty ex:p ; owl:hasValue ex:m . ex:K rdfs:subClassOf ex:R .", "ex:x ex:p ex:b . ex:b owl:sameAs ex:m .", 5, false),
		new Case("C5 the term the predicate of a head", "ex:q rdfs:subPropertyOf ex:m .", "ex:x ex:q ex:y . ex:b owl:sameAs ex:m .", 1, false),
		new Case("C6 the term in a notEqual", "ex:K rdfs:subClassOf ex:m .", "ex:a a ex:K . ex:b owl:sameAs ex:m .", 1, false),
		new Case("C6 the term only in the environment that the notEqual discards", "ex:m rdfs:subClassOf ex:m .", "ex:a a ex:m . ex:b owl:sameAs ex:m .", 1, false));

	@Test
	void everyConditionHasAWorldInWhichTheReductionWithoutItLosesEnvironmentsAndTheReductionAsItIsLosesNone() {
		for (Case c : CASES) {
			for (int profile = 2; profile <= 3; profile++) {
				String key = c.name() + " " + IdentityReduceWorlds.NAMES[profile];
				assertEquals(0, lost(c.a(), c.b(), profile, 0, c.literal()), key + ": the reduction as it is loses environments");
				assertTrue(lost(c.a(), c.b(), profile, c.mutant(), c.literal()) > 0, key + ": the mutant " + c.mutant() + " is not noticed");
			}
		}
	}

	/** C1: two terms in the component. The worlds are the ones of the random search of {@link SliceLinksCostDifferentialTest}: one in which the mutant has other environments than the reduction. */
	@Test
	void twoTermsInAComponentLoseEnvironmentsOnlyWithTheMutant() {
		boolean noticed = false;
		for (long seed = 7_830_000L; seed < 7_830_040L && !noticed; seed++) {
			List<Graph> parts = SliceLinksCostDifferentialTest.identityWorld(seed);
			Reasoner backend = BaseReasoners.create(IdentityReduceWorlds.PROFILES[3], null, false);
			Graph input = IdentityReduceWorlds.input(backend, parts, false);
			noticed = !environments(input, backend, true, 0).equals(environments(input, backend, true, 2));
		}
		assertTrue(noticed, "no world of the search has the mutant of C1 lose an environment");
	}

	/** A component that the reduction takes away loses only environments that have a shadow: the control that the mutants above are the difference. */
	@Test
	void theComponentOfTheMemberOfAnEnumerationIsReduced() {
		assertTrue(lost(ENUM, "ex:i ex:p ex:b . ex:b owl:sameAs ex:m .", 3, 0, false) > 0, "the environment of the enumeration with the node of the identity is not in the reduction");
		assertFalse(lost(ENUM, "ex:i ex:p ex:b .", 3, 0, false) > 0);
	}

	/**
	 * Mutants 6 (the predicate of a head not looked at), 7 (the tests of the kind and the {@code notEqual}), 10 (the environments that the {@code notEqual} discards), 11 (a head with the term as
	 * subject and nothing else known) and 12 (the term inside a functor) change nothing for the rules of Jena 5.1.0, in the worlds above: a term that is the predicate of a head, or in a {@code notEqual}, is a class or a property
	 * ({@code rdfs9}, {@code rdfs6}), and the rules of the equivalence of classes and properties read it in an atom of data ({@code equivalentClass3}, {@code (?P owl:sameAs ?Q)}), which C4 already blocks. The checks
	 * are in the code for the rules that will not be like that, and the worlds are lost only when all of C4, C5 and C6 are taken away (mutant 1, above); this test says that they are equivalent today.
	 */
	@Test
	void theMutantsOfC5AndC6ThatNoRuleOfJenaCanTellAreEquivalentToday() {
		for (Case c : CASES) {
			if (c.mutant() != 1) {
				continue;
			}
			for (int mutant : new int[] { 6, 7, 10, 11 }) {
				assertEquals(lost(c.a(), c.b(), 3, 0, false), lost(c.a(), c.b(), 3, mutant, false), c.name() + ", mutant " + mutant);
			}
		}
	}

	/** The term inside the functor of a restriction (W9: {@code owl:onProperty ex:m}): read, in Full, as an atom of data; the check of the functor alone (mutant 12) is equivalent today for the reason above. */
	@Test
	void theTermInsideTheFunctorOfARestrictionIsReadAndItsCheckIsEquivalentToday() {
		String a = "ex:R owl:onProperty ex:m ; owl:maxCardinality \"1\"^^xsd:nonNegativeInteger . ex:C rdfs:subClassOf ex:R .";
		String b = "ex:x a ex:C . ex:n owl:sameAs ex:m .";
		assertEquals(0, lost(a, b, 3, 0, false));
		assertEquals(0, lost(a, b, 3, 12, false));
	}
}
