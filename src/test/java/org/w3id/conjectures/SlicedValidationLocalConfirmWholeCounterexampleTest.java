/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationLocalConfirmWholeCounterexampleTest.java - a counter-example to the variant "whole" of the local confirmation.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.SharedBaseKit.Cut;
import org.w3id.conjectures.SharedBaseKit.Whole;

/**
 * The variant {@code whole} takes the report of a piece validated with the whole schema for a piece that is not valid and has a module that is not plain. It is not exact: in OWL Full an enumeration
 * of one member {@code m} that is the range of {@code ex:q}, and a class {@code K} with {@code someValuesFrom ex:A} on {@code ex:q}, make the witness of an instance {@code x} of {@code K} equal to
 * {@code m} (a node invented by the schema, which no tie of the groups sees); {@code A} is disjoint with {@code B} and {@code m} is of {@code B} in another group. Jena blames {@code x} and {@code m};
 * the piece of {@code x} (the whole schema, no datum of {@code m}) is valid, the piece of {@code m} is not, and the variant says {@code m} only. The default and {@code true} (which here validates the
 * union whole, since the module of the piece of {@code m} has an enumeration) say both. Not a bug of the tests: the counter-example to the proof of the variant, which stays off.
 */
class SlicedValidationLocalConfirmWholeCounterexampleTest {
	private static final String SCHEMA = "ex:E a owl:Class ; owl:oneOf (ex:m) . ex:A a owl:Class . ex:B a owl:Class . ex:A owl:disjointWith ex:B . ex:q a owl:ObjectProperty ; rdfs:range ex:E . "
		+ "ex:K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:someValuesFrom ex:A ] .\n";

	private Map<String, String> before;
	private final String witnesses = Slicing.witnesses;

	@AfterEach
	void restore() {
		Slicing.witnesses = witnesses;
		if (before != null) {
			SharedBaseKit.restore(before);
		}
		System.clearProperty(SlicedValidation.LOCAL_CONFIRM_PROPERTY);
	}

	private static String inert(String prefix, int count) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; i++) {
			text.append("ex:").append(prefix).append(i).append(" ex:label \"v").append(i).append("\" ; ex:next ex:").append(prefix).append(i + 1).append(" .\n");
		}
		return text.toString();
	}

	private Cut cut(Reasoner backend, Graph[] graphs, String local) {
		Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
		if (before == null) {
			before = was;
		}
		if (local == null) {
			System.clearProperty(SlicedValidation.LOCAL_CONFIRM_PROPERTY);
		} else {
			System.setProperty(SlicedValidation.LOCAL_CONFIRM_PROPERTY, local);
		}
		return SharedBaseKit.cut(backend, List.of(graphs), false);
	}

	@Test
	void theVariantWholeLosesANodeThatJenaBlames() {
		// the default refuses this schema (a restriction that makes witnesses); the test is about the variant of the confirmation
		Slicing.witnesses = "fine";
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
		Graph[] graphs = { SlicingKit.parse(SCHEMA + "ex:m a ex:B . ex:x a ex:K .\n" + inert("x", 10)), SlicingKit.parse(inert("y", 10)) };
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
		assertFalse(whole.valid());
		assertEquals(java.util.Set.of("urn:ex:x", "urn:ex:m"), whole.blamed().stream().map(Object::toString).collect(java.util.stream.Collectors.toSet()));
		for (String local : new String[] { null, "true" }) {
			Cut cut = cut(backend, graphs, local);
			assertNull(cut.declined());
			assertEquals(whole.blamed(), cut.blamed(), "local=" + local);
			assertEquals(1, cut.confirm(), "local=" + local);
		}
		Cut variant = cut(backend, graphs, "whole");
		assertNull(variant.declined());
		assertFalse(variant.valid());
		assertEquals(0, variant.confirm());
		assertNotEquals(whole.blamed(), variant.blamed(), "the variant loses the node x: " + variant.blamed());
	}
}
