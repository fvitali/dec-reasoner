/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationReplicateOffTest.java - the cut validation of OWL Micro with the bridges not copied, or too many instances to read one by one (section 4 of progetto-slicing-un-passaggio.md).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The hole that the design found: with {@code dec.opt.slicing.replicate=false} the disjointness of two classes is read by {@code cartesian}, which ties the statements that give the two typings but
 * does not make the statement {@code owl:differentFrom} that the instances have, and does not tie the nodes that are typed by derivation (the range of a property gives {@code h0} its class from
 * a statement of another group). In OWL Micro, which has no reasoning on {@code owl:sameAs}, nothing else joins {@code h0 owl:sameAs i2} to what says that the two are different, so the two parts
 * are both valid and the union is not. The same happens with the bridges copied when the instances of the two classes are more than 40,000 pairs. The verdict and the nodes blamed must be Jena's
 * on the whole union, for Micro, Mini and Full, parts raw and closed.
 */
class SlicedValidationReplicateOffTest {
	/** The two parts of the case: two groups when the bridges are not copied (the sameAs statement apart from what types its ends). */
	private static final String[] BASE = { "ex:i10 ex:p0 ex:h0 . ex:i2 a ex:C0 .", "ex:h0 owl:sameAs ex:i2 . ex:p0 rdfs:range ex:C1 . ex:C0 owl:disjointWith ex:C1 ." };
	/** The range is a sub-class of the disjoint class: the node has its class by a chain. */
	private static final String[] SUB_CLASS = { "ex:i10 ex:p0 ex:h0 . ex:i2 a ex:C0 .", "ex:h0 owl:sameAs ex:i2 . ex:p0 rdfs:range ex:C1x . ex:C1x rdfs:subClassOf ex:C1 . ex:C0 owl:disjointWith ex:C1 ." };

	@AfterEach
	void restore() {
		SlicingKit.reset();
		System.clearProperty(SliceBridges.PROPERTY);
		SlicedValidation.declined = null;
	}

	/** More than 200 instances on each side: the pairs are more than the 40,000 that are read one by one, so the ties are made by tying all the statements of the two classes. */
	private static String[] many() {
		StringBuilder first = new StringBuilder();
		for (int k = 0; k < 201; k++) {
			first.append("ex:i").append(k).append(" a ex:C0 . ex:s").append(k).append(" ex:p0 ex:t").append(k).append(" . ");
		}
		return new String[] { first.toString(), "ex:t0 owl:sameAs ex:i2 . ex:p0 rdfs:range ex:C1 . ex:C0 owl:disjointWith ex:C1 ." };
	}

	private static void check(String name, String[] parts, boolean replicate) {
		System.setProperty(SliceBridges.PROPERTY, String.valueOf(replicate));
		assertEquals(0, SlicingKit.run(name + " replicate=" + replicate, parts[0], parts[1]), name + " with replicate=" + replicate + " differs from Jena on the whole union");
	}

	@Test
	void microGivesTheVerdictOfTheWholeUnionWithTheBridgesNotCopied() {
		SlicingKit.init();
		System.setProperty(SliceBridges.PROPERTY, "false");
		SlicedValidation.declined = reason -> {
		};
		String verdict = SlicingKit.one(SlicingKit.PROFILES[0], SlicingKit.parse(BASE[0]), SlicingKit.parse(BASE[1]), false);
		assertTrue(verdict.startsWith("agree INVALID"), "Micro, replicate=false: " + verdict);
	}

	@Test
	void theCasesAreJenasWithTheBridgesNotCopiedAndCopied() {
		for (boolean replicate : new boolean[] { false, true }) {
			check("C0/C1 disjoint, range", BASE, replicate);
			check("range of a sub-class", SUB_CLASS, replicate);
		}
	}

	@Test
	void moreThanFortyThousandPairsOfInstancesAreTiedWithTheNodesToo() {
		for (boolean replicate : new boolean[] { false, true }) {
			check("201 instances on each side", many(), replicate);
		}
	}

	/** The mutant of the ties of the nodes: without them the cut of the case with more than 40,000 pairs loses the verdict, with the bridges copied or not. */
	@Test
	void withoutTyingTheNodesTheCaseWithManyInstancesIsLost() {
		SliceLinks.tieNodes = false;
		try {
			System.setProperty(SliceBridges.PROPERTY, "false");
			assertTrue(SlicingKit.run("201 instances, no node ties", many()[0], many()[1]) > 0, "the mutant is not noticed");
		} finally {
			SliceLinks.tieNodes = true;
		}
	}

	/** The two corrections together are the old code: the disjointness is tied at once and the nodes are not tied, as before E08-T082a, and the first case is lost again (each one alone is enough for it). */
	@Test
	void readingTheDisjointnessAtOnceAsBeforeLosesTheFirstCase() {
		SliceLinks.instancesAlways = false;
		SliceLinks.tieNodes = false;
		try {
			System.setProperty(SliceBridges.PROPERTY, "false");
			assertTrue(SlicingKit.run("C0/C1 at once", BASE[0], BASE[1]) > 0, "the mutant is not noticed");
		} finally {
			SliceLinks.instancesAlways = true;
			SliceLinks.tieNodes = true;
		}
	}

	/** Each correction alone closes the first case (the instances are read one by one, or the nodes are tied): the two are independent, and the second one is the only one that closes the case of the pairs that are too many. */
	@Test
	void eachCorrectionAloneClosesTheFirstCase() {
		for (boolean instances : new boolean[] { true, false }) {
			SliceLinks.instancesAlways = instances;
			SliceLinks.tieNodes = !instances;
			try {
				check("C0/C1 instances=" + instances, BASE, false);
			} finally {
				SliceLinks.instancesAlways = true;
				SliceLinks.tieNodes = true;
			}
		}
	}
}
