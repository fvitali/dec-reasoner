/*
 * SPDX-License-Identifier: MIT
 * IdentityReduceRefusalTest.java - the identities that the rules derive are refused as before with the reduction of the identities, and the pairs of a reduced component are what keeps the cut (T6 and T11).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The fixed worlds of {@link SliceDerivedIdentityTest} (the member of an enumeration and the node that Full makes for it, identities stated, two enumerations with the same member): the cut and the verdict
 * of the validation are the same with the reduction as without it, and an identity that only the union derives is refused with it as without. The core of a world in the shape of the dataset has a component
 * of identities that is reduced (the member of the enumeration is read by no environment, only copied): the closure of the schema does not have the pairs of it, and {@link SliceLinks#refuseDerivedIdentities}
 * reads them from {@link SliceLinks.Dropped} (mutant 3: without them the union that is cut is refused). {@link SliceDerivedIdentityTest} and {@link SlicedValidationCounterexamplesTest} run with the reduction on
 * as it is the default (T11).
 */
class IdentityReduceRefusalTest {
	private static final String WITNESSES = Slicing.witnesses;

	@BeforeEach
	void settings() {
		SlicingKit.init();
		Slicing.witnesses = "fine";
	}

	@AfterEach
	void restore() {
		Slicing.witnesses = WITNESSES;
		SliceLinks.identityReduce = true;
		SliceLinks.reduceMutant = 0;
		SlicingKit.reset();
		SlicedValidation.declined = null;
	}

	/** Whether the union was cut, and the verdict of the whole: what must not depend on the reduction. */
	private static String kit(int profile, String a, String b, boolean closed) {
		try {
			String result = SlicingKit.one(SlicingKit.PROFILES[profile], SlicingKit.parse(a), SlicingKit.parse(b), closed);
			if (result.startsWith("agree")) {
				return "cut " + (result.contains("INVALID") ? "INVALID" : "valid");
			}
			return result.startsWith("declined") ? "declined, whole " + result.substring(result.indexOf("whole=") + 6) : result;
		} catch (RuntimeException | StackOverflowError e) {
			return "Jena fails";
		}
	}

	/** T6: the same cut and the same verdict, in Micro, Mini and Full (raw and closed), for the fixed worlds. */
	@ParameterizedTest(name = "{0}")
	@ValueSource(ints = { 0, 1, 2 })
	void theRefusalsAndTheVerdictsAreTheSameWithAndWithoutTheReduction(int index) {
		int compared = 0;
		for (String[] world : SliceDerivedIdentityTest.FIXED) {
			for (int profile = 0; profile < 3; profile++) {
				if (profile != index) {
					continue;
				}
				for (boolean closed : new boolean[] { false, true }) {
					SliceLinks.identityReduce = false;
					String without = kit(profile, world[0], world[1], closed);
					SliceLinks.identityReduce = true;
					String with = kit(profile, world[0], world[1], closed);
					assertEquals(without, with, SlicingKit.NAMES[profile] + (closed ? " closed" : " raw") + ": " + world[0]);
					compared++;
				}
			}
		}
		assertEquals(2 * SliceDerivedIdentityTest.FIXED.size(), compared);
	}

	private static Graph thin(Reasoner backend, String a, String b) {
		return IdentityReduceWorlds.input(backend, List.of(SlicingKit.parse(a), SlicingKit.parse(b)), true);
	}

	/** T6 and T11: the core of the world has the identity of the member, which the refusal reads from the pairs of the reduced component; without them (mutant 3) the union is refused. */
	@Test
	void thePairsOfAReducedComponentKeepTheCutAndTheMutantThatDoesNotReadThemIsNoticed() {
		Reasoner backend = BaseReasoners.create(SlicingKit.PROFILES[2], null, false);
		String[] world = SliceDerivedIdentityTest.FIXED.get(0);
		Graph thin = thin(backend, world[0], world[1]);
		long dropped = SliceLinks.REDUCE_DROPPED.get();
		Slicing.Grouped with = Slicing.groups(thin, backend);
		assertNull(with.why(), "cut with the reduction");
		assertTrue(SliceLinks.REDUCE_DROPPED.get() > dropped, "the component of the member of the enumeration is reduced");
		SliceLinks.reduceMutant = 3;
		Slicing.Grouped mutant = Slicing.groups(thin, backend);
		SliceLinks.reduceMutant = 0;
		assertTrue(mutant.why() != null && mutant.why().contains("the rules derive an identity of"), "without the pairs the union is refused: " + mutant.why());
		SliceLinks.identityReduce = false;
		assertNull(Slicing.groups(thin, backend).why(), "and without the reduction it is cut, as with it");
	}

	/** An identity that only the union derives is not in the closure of the schema, reduced or not: refused with the reduction too, and the verdict is Jena's. */
	@Test
	void anIdentityThatOnlyTheUnionDerivesIsStillRefusedWithTheReduction() {
		Reasoner backend = BaseReasoners.create(SlicingKit.PROFILES[2], null, false);
		String[] world = SliceDerivedIdentityTest.FIXED.get(1);
		for (boolean reduce : new boolean[] { false, true }) {
			SliceLinks.identityReduce = reduce;
			Slicing.Grouped grouped = Slicing.groups(IdentityReduceWorlds.input(backend, List.of(SlicingKit.parse(world[0]), SlicingKit.parse(world[1])), false), backend);
			assertTrue(grouped.why() != null && grouped.why().contains("the rules derive an identity of"), "reduce " + reduce + ": " + grouped.why());
		}
		SliceLinks.identityReduce = true;
		assertTrue(kit(2, world[0], world[1], false).endsWith("INVALID"), "the verdict is Jena's: " + kit(2, world[0], world[1], false));
	}

	/**
	 * W4 of the review: the schema has two members in one enumeration and says by its range that the values of a property are members, so the union derives that the node of the data that is the same
	 * as {@code m} is also {@code m2}: an identity that the closure of the schema with the identities of the data has (the pair of the reduced component with the identity that its term has in the
	 * facts), so it is read and not refused. Without the pairs that the term has in the facts (mutant 9) the union is refused with the reduction.
	 */
	@ParameterizedTest(name = "{0}")
	@ValueSource(ints = { 1, 2 })
	void theIdentityThatTheTermOfAReducedComponentHasInTheFactsIsReadAndTheMutantIsNoticed(int profile) {
		String schema = "ex:L rdf:first ex:m ; rdf:first ex:m2 ; rdf:rest rdf:nil . ex:E owl:oneOf ex:L . ex:pat rdfs:range ex:E . ";
		String a = schema + "ex:w1 ex:pat ex:m2 .";
		String b = schema + "ex:n owl:sameAs ex:m . ex:w2 ex:pat ex:n .";
		Reasoner backend = BaseReasoners.create(SlicingKit.PROFILES[profile], null, false);
		Graph input = IdentityReduceWorlds.input(backend, List.of(SlicingKit.parse(a), SlicingKit.parse(b)), false);
		SliceLinks.identityReduce = false;
		Slicing.Grouped without = Slicing.groups(input, backend);
		SliceLinks.identityReduce = true;
		long dropped = SliceLinks.REDUCE_DROPPED.get();
		Slicing.Grouped with = Slicing.groups(input, backend);
		assertEquals(null, without.why(), "cut without the reduction");
		assertNull(with.why(), "cut with the reduction");
		assertTrue(SliceLinks.REDUCE_DROPPED.get() > dropped, "the component of m is reduced");
		assertNull(IdentityReduceWorlds.notFiner(without, with));
		SliceLinks.reduceMutant = 9;
		Slicing.Grouped mutant = Slicing.groups(input, backend);
		SliceLinks.reduceMutant = 0;
		assertTrue(mutant.why() != null && mutant.why().contains("the rules derive an identity of"), "without them the union is refused: " + mutant.why());
		assertEquals("cut valid", kit(profile, a, b, false));
	}
}
