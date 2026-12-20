/*
 * SPDX-License-Identifier: MIT
 * WitnessMergeCountsTest.java - how many groups of the paintings the merge of E08-T125a puts together (counts, no times).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.junit.jupiter.api.Test;

/**
 * The reality of the paintings at 5,000 and 10,000 (as {@link SliceQualityTest} builds it), cut as the validation cuts it ({@code witnesses=fine}, so that the refusal does not hide the groups), and the units
 * that {@link WitnessMerge} makes of the groups: how many groups, how many units, how many merges and why, the biggest unit. Only with {@code -Ddec.test.mergeCounts=true}. It counts; it does not time.
 */
class WitnessMergeCountsTest {
	private static final String DEC = "http://w3id.org/conjectures/";
	private static final String EX = "http://example.org/renaissance/";

	private static boolean dec(Node node) {
		return node.isURI() && node.getURI().startsWith(DEC);
	}

	static Graph reality(Path file) throws Exception {
		DatasetGraph dataset = DatasetGraphFactory.create();
		RDFDataMgr.read(dataset, Files.newInputStream(file), Lang.TRIG);
		Set<Node> epistemicWorlds = new HashSet<>();
		dataset.getDefaultGraph().find(Node.ANY, NodeFactory.createURI(EX + "establishes"), Node.ANY).forEachRemaining(t -> epistemicWorlds.add(t.getObject()));
		Graph reality = org.apache.jena.sparql.graph.GraphFactory.createDefaultGraph();
		dataset.getDefaultGraph().find().filterDrop(t -> dec(t.getSubject()) || dec(t.getPredicate()) || dec(t.getObject())
			|| t.getPredicate().isURI() && (t.getPredicate().getURI().equals(EX + "believes") || t.getPredicate().getURI().equals(EX + "establishes"))).forEachRemaining(reality::add);
		epistemicWorlds.add(NodeFactory.createURI(EX + "S_Shared"));
		for (Node world : epistemicWorlds) {
			dataset.getGraph(world).find().forEachRemaining(reality::add);
		}
		return reality;
	}

	@Test
	void theMergeOfThePaintings() throws Exception {
		assumeTrue(Boolean.getBoolean("dec.test.mergeCounts"), "counts of the night: -Ddec.test.mergeCounts=true");
		Reasoner backend = WitnessMergeKit.full();
		for (String size : System.getProperty("dec.test.mergeSizes", "5000,10000").split(",")) {
			Path file = Path.of("evaluation", "data", size.equals("10000") ? "renaissance-wd-10k.trig" : "renaissance-wd-" + size + ".trig");
			Graph reality = reality(file);
			long started = System.nanoTime();
			Slicing.Grouped grouped = WitnessMergeKit.grouped(reality, backend);
			if (grouped.why() != null) {
				System.out.println("MERGECOUNT " + size + " declined " + grouped.why());
				continue;
			}
			Map<String, AtomicInteger> reasons = new TreeMap<>();
			WitnessMerge.observer = line -> reasons.computeIfAbsent(line.replaceAll(" \\(units.*", ""), k -> new AtomicInteger()).incrementAndGet();
			WitnessMerge.Outcome outcome;
			try {
				outcome = WitnessMerge.merge(backend, grouped.schema(), grouped.groups(), WitnessMergeKit.copiesOf(grouped));
			} finally {
				WitnessMerge.observer = null;
			}
			int[] statements = new int[outcome.units()];
			int[] groupsIn = new int[outcome.units()];
			for (int g = 0; g < grouped.groups().size(); g++) {
				Set<Object> copies = new HashSet<>();
				statements[outcome.unitOf()[g]] += grouped.groups().get(g).size();
				groupsIn[outcome.unitOf()[g]]++;
			}
			int biggest = 0;
			int biggestGroups = 0;
			int multi = 0;
			int mergedGroups = 0;
			for (int u = 0; u < outcome.units(); u++) {
				biggest = Math.max(biggest, statements[u]);
				biggestGroups = Math.max(biggestGroups, groupsIn[u]);
				if (groupsIn[u] > 1) {
					multi++;
					mergedGroups += groupsIn[u];
				}
			}
			int biggestGroup = grouped.groups().stream().mapToInt(List::size).max().orElse(0);
			System.out.println("MERGECOUNT " + size + ": groups " + grouped.groups().size() + " (biggest " + biggestGroup + " statements), units " + outcome.units() + ", units of more than one group " + multi
				+ " (" + mergedGroups + " groups), biggest unit " + biggest + " statements in " + biggestGroups + " groups, rounds " + outcome.rounds() + ", merges by individual " + outcome.byIndividual() + " by class "
				+ outcome.byClass() + ", by schema witness " + outcome.bySchemaWitness() + ", closures " + outcome.analysed() + ", witnesses seen " + outcome.witnesses() + ", seconds " + (System.nanoTime() - started) / 1_000_000_000L);
			reasons.forEach((reason, n) -> System.out.println("MERGECOUNT   " + n + " x " + reason));
			// the closure with one run: the groups and the biggest group of the plan, with the merge and with the criterion of E08-T105a alone
			System.setProperty(Slicing.PROPERTY, "true");
			String was = Slicing.witnesses;
			try {
				for (String mode : new String[] { "fine", "merge" }) {
					Slicing.witnesses = mode;
					List<String> why = new ArrayList<>();
					Slicing.declined = why::add;
					Map<String, AtomicInteger> byReason = new TreeMap<>();
					WitnessMerge.observer = line -> byReason.computeIfAbsent(line.replaceAll(" \\(units.*", ""), k -> new AtomicInteger()).incrementAndGet();
					long begun = System.nanoTime();
					Slicing.Plan plan = Slicing.plan(reality, backend, true);
					System.out.println("MERGECOUNT " + size + " closure " + mode + ": " + (plan == null ? "not cut: " + why : "groups " + plan.groups() + ", biggest group " + plan.biggest() + " statements, slices " + plan.slices().size())
						+ ", merges " + byReason.values().stream().mapToInt(AtomicInteger::get).sum() + ", seconds " + (System.nanoTime() - begun) / 1_000_000_000L);
					byReason.forEach((reason, n) -> System.out.println("MERGECOUNT   closure " + n + " x " + reason));
				}
			} finally {
				Slicing.witnesses = was;
				Slicing.declined = null;
				WitnessMerge.observer = null;
				System.clearProperty(Slicing.PROPERTY);
			}
		}
	}
}
