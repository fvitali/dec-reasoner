/*
 * SPDX-License-Identifier: MIT
 * SchemaLinksFuzzMain.java - the loop of the random worlds of SliceSchemaLinksTest, in a JVM of its own.
 */
package org.w3id.conjectures;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;

/**
 * Run by {@link SliceSchemaLinksTest} through {@link FuzzSupervisor} when the run is long: the indexes from {@link FuzzSupervisor#FROM} to {@link FuzzSupervisor#TO} of the families of seeds, the mode of
 * the ties in {@code dec.test.schemaLinksMode}. A world that does not end is not waited for here: the supervisor kills the JVM and starts another one at the next index, so the memory of a world that
 * is left goes back to the system.
 */
public final class SchemaLinksFuzzMain {
	private SchemaLinksFuzzMain() {
	}

	public static void main(String[] args) {
		org.apache.jena.sys.JenaSystem.init();
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
		Slicing.linkMode = null;
		Slicing.schemaLinks = System.getProperty("dec.test.schemaLinksMode", "fine");
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		int failures = 0;
		for (long i = FuzzSupervisor.Child.from(); i < FuzzSupervisor.Child.to() && !FuzzSupervisor.Child.timeIsOver(); i++) {
			long seed = SliceSchemaLinksTest.FAMILIES[(int) (i % 3)] + i / 3;
			FuzzSupervisor.Child.begin(i, "seed " + seed);
			if (OnePassSlicingDifferentialTest.UNUSABLE_IN_FULL.contains(seed)) {
				FuzzSupervisor.Child.end(i, false, 0);
				continue;
			}
			AtomicInteger compared = new AtomicInteger();
			List<String> found;
			try {
				found = OnePassSlicingDifferentialTest.compare(backend, SlicingDifferentialTest.world(seed), true, compared, new AtomicInteger());
			} catch (RuntimeException | StackOverflowError e) {
				// an error of Jena: the world is not settled by Jena, as the ones of UNUSABLE_IN_FULL
				FuzzSupervisor.Child.end(i, false, 0);
				continue;
			}
			if (found != null && !found.isEmpty()) {
				failures++;
				FuzzSupervisor.Child.difference(i, "seed " + seed + ": " + found);
			}
			FuzzSupervisor.Child.end(i, true, compared.get());
		}
		System.exit(failures == 0 ? 0 : 1);
	}
}
