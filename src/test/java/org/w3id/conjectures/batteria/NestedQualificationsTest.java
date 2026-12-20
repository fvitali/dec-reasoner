/*
 * SPDX-License-Identifier: MIT
 * NestedQualificationsTest.java - the qualifications of a world inside another one are written in the graph of its container.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.DISJOINT;
import static org.w3id.conjectures.batteria.Diagnoses.view;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * By the principle of one level a world inside another one is qualified only with respect to its container, and what the controls find is written in the
 * graph of the container, as the types of the worlds it cites are: {@code GRAPH <container> { <world> a dec:delusionalWorld }}, {@code GRAPH <container> { <a> dec:disagreesWith <b> }}.
 * The default graph holds only what is about the reality. The world has the name of its graph when it holds what the graph holds, else the name of its counterpart, and the report of
 * the controls names the world validated and the world compared with the same names. Plain tests through SPARQL on the public interface.
 */
class NestedQualificationsTest {
	private static final String ANY_QUALIFICATION = "{ ?a dec:disagreesWith ?b } UNION { ?a a dec:delusionalWorld } UNION { ?a a dec:inconsistentWorld }";

	/** A doxastic world inside the belief of Lois that says what the belief does not allow is delusional in the graph of the belief, and in the default graph it is not. */
	@Test
	void aNestedDoxasticWorldDelusionalAgainstItsContainerIsQualifiedInTheContainer() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :Outer") + world(":Outer", DISJOINT, t(":flipper a :Bird"), t(":Clark :believes :Inner")) + view(":Inner", "Fish") + CHECK);
		assertEquals("urn:example:Inner", h.citedIn(":Outer", ":Clark :believes"), "the occurrence holds what the graph holds: it has the name of the graph");
		assertTrue(h.askGraph(":Outer", ":Inner a dec:delusionalWorld"), "delusional with respect to its container, in the graph of the container");
		assertTrue(h.askGraph(":Outer", ":Inner dec:disagreesWith :Outer"));
		assertFalse(h.askGraph(":Outer", ":Outer a dec:delusionalWorld"), "the container is the reality of its children: it is not delusional there");
		assertFalse(h.askRoot(":Inner a dec:delusionalWorld"), "nothing says that it is delusional with respect to the reality");
		assertFalse(h.askRoot(":Outer a dec:delusionalWorld"));
	}

	/** An occurrence that differs from its graph (it receives a shared world) has the name of its counterpart, in the graph of the container and in the report. */
	@Test
	void aNestedCounterpartIsQualifiedWithItsNameInTheContainerAndInTheReport() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :Outer")
			+ world(":Outer", DISJOINT, t(":flipper a :Bird"), t(":Clark :believes :Inner"), t(":Sh a dec:sharedWorld")) + view(":Inner", "Fish") + world(":Sh", t(":note a :Note")) + CHECK);
		String counterpart = h.citedIn(":Outer", ":Clark :believes");
		assertTrue(counterpart.startsWith(Harness.COUNTERPART_NAMESPACE), "it receives the shared world: it is not the graph: " + counterpart);
		assertTrue(h.askGraph(":Outer", "<" + counterpart + "> a dec:delusionalWorld"));
		assertTrue(h.askGraph(":Outer", "<" + counterpart + "> dec:disagreesWith :Outer"));
		assertFalse(h.askRoot("<" + counterpart + "> a dec:delusionalWorld"), "not in the default graph");
		assertFalse(h.askRoot(":Inner a dec:delusionalWorld"));
		assertTrue(h.ask("ASK { GRAPH dec:counterparts { <" + counterpart + "> dec:counterpartOf :Inner ; rdfs:label ?label } }"), "it says what it stands for, and has a label");
		assertTrue(h.ask("ASK { GRAPH dec:validationReport { ?r dec:validatedWorld <" + counterpart + "> ; dec:comparedWith :Outer } }"), "the report names the same world and the same container");
	}

	/** Two worlds of the same container that clash disagree with each other in the graph of the container, and the default graph holds no qualification. */
	@Test
	void twoNestedWorldsThatDisagreeAreQualifiedInTheGraphOfTheirContainer() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :Outer") + world(":Outer", DISJOINT, t(":Clark :supposes << :flipper a :Bird >>"), t(":Dora :supposes << :flipper a :Fish >>")) + CHECK);
		String clark = h.rows("SELECT ?c WHERE { GRAPH :Outer { :Clark :supposes ?c } }").iterator().next().replace("?c=", "");
		String dora = h.rows("SELECT ?c WHERE { GRAPH :Outer { :Dora :supposes ?c } }").iterator().next().replace("?c=", "");
		assertTrue(h.askGraph(":Outer", "<" + clark + "> dec:disagreesWith <" + dora + ">"));
		assertTrue(h.askGraph(":Outer", "<" + dora + "> dec:disagreesWith <" + clark + ">"));
		assertEquals(Set.of(), h.rows("SELECT ?a ?b WHERE { " + ANY_QUALIFICATION + " }"), "the default graph holds nothing about them");
	}

	/** The same graph cited in two containers is delusional in the one that contradicts it and not in the other: the qualification is of the container. */
	@Test
	void theSameWorldIsDelusionalInOneContainerAndNotInTheOther() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :Outer1") + t(":Perry :believes :Outer2")
			+ world(":Outer1", DISJOINT, t(":flipper a :Bird"), t(":Clark :believes :Inner")) + world(":Outer2", DISJOINT, t(":flipper a :Fish"), t(":Clark :believes :Inner"))
			+ view(":Inner", "Fish") + CHECK);
		assertTrue(h.askGraph(":Outer1", ":Inner a dec:delusionalWorld"), "Outer1 says it is a bird");
		assertFalse(h.askGraph(":Outer2", ":Inner a dec:delusionalWorld"), "Outer2 agrees with it");
		assertFalse(h.askRoot(":Inner a dec:delusionalWorld"));
	}

	/** A world declared delusional inside another one is delusional in the graph of the container, with no control asked for. */
	@Test
	void aDeclaredNestedDelusionIsWrittenInTheContainer() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":dreams a dec:delusionalPredicate") + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :dreams :Inner"), t(":ClarkKent :flewTo :Metropolis"))
			+ world(":Inner", t(":ClarkKent :flewTo :Metropolis")));
		assertTrue(h.askGraph(":Outer", ":Inner a dec:delusionalWorld"));
		assertFalse(h.askRoot(":Inner a dec:delusionalWorld"));
	}

	/** A nested world incoherent by itself is inconsistent in the graph of its container. */
	@Test
	void aNestedWorldInconsistentByItselfIsQualifiedInTheContainer() {
		Harness broken = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :believes :Inner")) + world(":Inner", DISJOINT, t(":flipper a :Bird"), t(":flipper a :Fish")) + CHECK);
		assertTrue(broken.askGraph(":Outer", ":Inner a dec:inconsistentWorld"));
		assertFalse(broken.askGraph(":Outer", ":Outer a dec:inconsistentWorld"), "a doxastic world does not give: its container is not inconsistent");
		assertFalse(broken.askRoot(":Outer a dec:inconsistentWorld"));
	}
}
