/*
 * SPDX-License-Identifier: MIT
 * ControlledCostTest.java - what the controls read beyond the core costs nothing where there is nothing to read, and the depth is the same in every branch.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.List;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.batteria.Harness;
import org.w3id.conjectures.batteria.Profile;

/**
 * Requirement: {@link DecWorld#controlled()} is the core itself, with no donor visited, when no statement of the evaluation has a triple term; with some, every world is visited once
 * and no lock is held while another is taken; the closedFor content of a world reads the statements kept apart by the donors of its donors as the other branch does.
 * Counts, not times: the visits of {@code controlled()} say what it costs.
 */
class ControlledCostTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static String t(String triple) {
		return triple + " .\n";
	}

	/** N epistemic children of the reality, each with its own content, and a triple term in one of them when asked. */
	private static String children(int n, boolean tripleTerm) {
		StringBuilder data = new StringBuilder(t(":knows a dec:epistemicPredicate") + t("[] dec:checkInconsistencies true") + t("rdf:subject dec:closedFor :saw"));
		for (int i = 0; i < n; i++) {
			data.append(t(":P" + i + " :knows :W" + i)).append(":W").append(i).append(" {\n").append(t(":s" + i + " :saw :o" + i));
			if (tripleTerm && i == 0) {
				data.append(t(":s :saw << :a :p :b >>"));
			}
			data.append("}\n");
		}
		return data.toString();
	}

	private static long visits(int n, boolean tripleTerm) {
		long before = DecWorld.CONTROLLED_VISITS.get();
		Harness h = Harness.fresh(Profile.IR).load(children(n, tripleTerm));
		h.rows("SELECT ?a WHERE { ?a a dec:inconsistentWorld }");
		return DecWorld.CONTROLLED_VISITS.get() - before;
	}

	/** With no triple term the controls take the core of every world and no donor is visited, however many children the reality has. */
	@Test
	void noTripleTermVisitsNoDonor() {
		assertEquals(0, visits(10, false), "10 children");
		assertEquals(0, visits(40, false), "40 children");
	}

	/** With a triple term the visits are there (the count measures something), and each world visits each world once: quadratic at most, and not repeated within a call. */
	@Test
	void aTripleTermVisitsTheDonorsOnce() {
		long few = visits(10, true);
		assertTrue(few > 0, "the count sees the visits");
		assertTrue(few <= 12L * 12L, "at most once for every pair of worlds: " + few);
	}

	private static DecWorld world(String id, DecWorld context, Graph core, Graph extras) {
		DecWorld w = new DecWorld(id, DecWorld.Kind.NAMED, context, NodeFactory.createURI("urn:example:" + id), GraphFactory.createDefaultGraph());
		w.setGraphs(core, extras);
		return w;
	}

	/** Without the indication the world reads what the donors keep apart; told that nothing is, it is the core itself and takes no donor. */
	@Test
	void theIndicationShortensTheReading() {
		Graph core = GraphFactory.createDefaultGraph();
		Graph extras = GraphFactory.createDefaultGraph();
		extras.add(Triple.create(NodeFactory.createURI("urn:example:s"), NodeFactory.createURI("urn:example:saw"), NodeFactory.createTripleNode(
			Triple.create(NodeFactory.createURI("urn:example:a"), NodeFactory.createURI("urn:example:p"), NodeFactory.createURI("urn:example:b")))));
		DecWorld donor = world("donor", null, GraphFactory.createDefaultGraph(), extras);
		DecWorld w = world("w", null, core, GraphFactory.createDefaultGraph());
		w.addDonor(donor);
		assertFalse(w.controlled() == core, "the donor keeps apart a statement with a triple term");
		assertEquals(1, w.controlled().size());
		w.tripleTermsPossible(false);
		long before = DecWorld.CONTROLLED_VISITS.get();
		assertSame(core, w.controlled());
		assertEquals(before, DecWorld.CONTROLLED_VISITS.get(), "no donor visited");
	}

	/** The reality and a child that give to one another, read by many threads at once: no lock is waited for in a circle. */
	@Test
	void donorsThatGiveToOneAnotherAreReadWithoutDeadlock() throws Exception {
		for (int round = 0; round < 200; round++) {
			DecWorld a = world("a" + round, null, GraphFactory.createDefaultGraph(), GraphFactory.createDefaultGraph());
			DecWorld b = world("b" + round, null, GraphFactory.createDefaultGraph(), GraphFactory.createDefaultGraph());
			a.addDonor(b);
			b.addDonor(a);
			ExecutorService pool = Executors.newFixedThreadPool(8);
			try {
				List<Future<Graph>> reads = new ArrayList<>();
				for (int i = 0; i < 8; i++) {
					DecWorld mine = i % 2 == 0 ? a : b;
					reads.add(pool.submit(mine::controlled));
				}
				for (Future<Graph> read : reads) {
					read.get(20, TimeUnit.SECONDS);
				}
			} finally {
				pool.shutdownNow();
			}
		}
	}

	/** A world inside another reads, for closedFor, what the donors of its donors keep apart, as the world without that structure does through {@code controlled()}. */
	@Test
	void theDonorsOfTheDonorsAreReadInTheTwoBranches() {
		Graph extras = GraphFactory.createDefaultGraph();
		Triple apart = Triple.create(NodeFactory.createURI("urn:example:s"), NodeFactory.createURI("urn:example:saw"), NodeFactory.createTripleNode(
			Triple.create(NodeFactory.createURI("urn:example:a"), NodeFactory.createURI("urn:example:p"), NodeFactory.createURI("urn:example:b"))));
		extras.add(apart);
		DecWorld reality = new DecWorld("reality", DecWorld.Kind.REALITY, null, null, GraphFactory.createDefaultGraph());
		reality.setGraphs(GraphFactory.createDefaultGraph(), GraphFactory.createDefaultGraph());
		DecWorld container = world("container", reality, GraphFactory.createDefaultGraph(), GraphFactory.createDefaultGraph());
		DecWorld inner = world("inner", container, GraphFactory.createDefaultGraph(), GraphFactory.createDefaultGraph());
		DecWorld donor = world("donor", reality, GraphFactory.createDefaultGraph(), GraphFactory.createDefaultGraph());
		DecWorld far = world("far", reality, GraphFactory.createDefaultGraph(), extras);
		inner.addDonor(container);
		inner.addDonor(donor);
		donor.addDonor(far);
		OwlControl owl = new OwlControl(org.apache.jena.reasoner.ReasonerRegistry.getOWLMiniReasoner(), reality, Declarations.read(GraphFactory.createDefaultGraph()));
		assertTrue(owl.selfControlled(inner).contains(apart), "two donors away, kept apart");
		assertFalse(owl.selfContent(inner).contains(apart), "the core never has it");
	}
}
