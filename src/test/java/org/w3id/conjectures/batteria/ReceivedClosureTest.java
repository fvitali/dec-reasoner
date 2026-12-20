/*
 * SPDX-License-Identifier: MIT
 * ReceivedClosureTest.java - what a world receives, from its container or from a shared world, takes part in its closure as if it were written.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.vocabulary.RDFS;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * "No temporal order": a conjecture receives {@code Cane subClassOf Mammifero} from the reality and {@code Mammifero subClassOf Animale} from the shared world (seed 10 of
 * IdentityRobustnessTest). Its closure is the closure of the two as if they were written in it: with RDFS and OWL Micro that has {@code Cane subClassOf Animale}; with OWL
 * Mini and Full a single pass has not, because one pass of those Jena reasoners does not chain the sub-classes of classes that are not typed yet (they type them in the same pass);
 * with the option {@code dec.opt.fixedPoint} on dec runs the backend until a run adds nothing, so it has it with every reasoner. The oracle is the reasoner run on the written triples,
 * once as Jena does (the default) or until the fixed point (the option on), and the answer must be the same for the reality, the shared world and the conjecture, in any order of
 * loading: what a world receives is what it would have if written, in both modes (the permeation hands on what a world starts from, and the receiver runs the backend once on all of it).
 */
class ReceivedClosureTest {
	private static final String EX = "urn:example:";

	/**
	 * Whether the reasoner, applied to the written triples once or until a pass adds nothing, has {@code Cane subClassOf Animale}. The answer is always what follows after all the
	 * inferences, there is no first and second answer (decision of the user, 2026-12-05): one pass of OWL Mini and Full does not chain the sub-classes of
	 * classes that are not typed yet, the third pass does, and dec runs the backend until the fixed point. So it is true for every reasoner.
	 */
	private static boolean writtenTogetherChains(BaseReasoner reasoner, boolean fixedPoint) {
		Model current = ModelFactory.createDefaultModel();
		current.add(current.createResource(EX + "Cane"), RDFS.subClassOf, current.createResource(EX + "Mammifero"));
		current.add(current.createResource(EX + "Mammifero"), RDFS.subClassOf, current.createResource(EX + "Animale"));
		for (int pass = 0; pass < (fixedPoint ? 8 : 1); pass++) {
			Model next = ModelFactory.createDefaultModel().add(ModelFactory.createInfModel(reasoner.direct(), current));
			boolean settled = next.size() == current.size();
			current = next;
			if (settled) {
				break;
			}
		}
		return current.contains(current.createResource(EX + "Cane"), RDFS.subClassOf, current.createResource(EX + "Animale"));
	}

	private static final String CONTAINER = t(":Cane rdfs:subClassOf :Mammifero") + t(":Comune a dec:sharedWorld") + t(":Alice :supposes :Ipotesi")
		+ t(":supposes a dec:conjecturalPredicate");

	static Stream<Arguments> modes() {
		return Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL).flatMap(reasoner -> Stream.of(false, true).map(fixedPoint -> Arguments.of(reasoner, fixedPoint)));
	}

	@AfterEach
	void restore() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	@ParameterizedTest(name = "{0}, fixed point {1}")
	@MethodSource("modes")
	void whatAWorldReceivesIsClosedAsIfItWereWritten(BaseReasoner reasoner, boolean fixedPoint) {
		System.setProperty("dec.opt.fixedPoint", String.valueOf(fixedPoint));
		boolean chains = writtenTogetherChains(reasoner, fixedPoint);
		String shared = world(":Comune", t(":Mammifero rdfs:subClassOf :Animale")) + world(":Ipotesi");
		String written = world(":Ipotesi", t(":Cane rdfs:subClassOf :Mammifero"), t(":Mammifero rdfs:subClassOf :Animale"));
		Harness received = Harness.withReasoner(Profile.IO, reasoner.direct(), "received").load(CONTAINER + shared);
		Harness sharedFirst = Harness.withReasoner(Profile.IO, reasoner.direct(), "shared first").load(shared).load(CONTAINER);
		Harness asWritten = Harness.withReasoner(Profile.IO, reasoner.direct(), "written").load(t(":Alice :supposes :Ipotesi") + t(":supposes a dec:conjecturalPredicate") + written);
		String chained = ":Cane rdfs:subClassOf :Animale";
		assertEquals(chains, asWritten.inWorld(":Ipotesi", chained), "the oracle: what the reasoner gives on the written triples");
		assertEquals(chains, received.inWorld(":Ipotesi", chained), "received from the container and the shared world");
		assertEquals(chains, sharedFirst.inWorld(":Ipotesi", chained), "in the other order of loading");
		received.expectWorld(":Ipotesi", ":Cane rdfs:subClassOf :Mammifero", true).expectWorld(":Ipotesi", ":Mammifero rdfs:subClassOf :Animale", true);
	}
}
