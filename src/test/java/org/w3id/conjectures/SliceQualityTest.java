/*
 * SPDX-License-Identifier: MIT
 * SliceQualityTest.java - the quality of the partition of the reality at 10,000 with one run of the backend: the biggest group (test 9 of the design).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Only the partition, no closure: the default graph of {@code renaissance-wd-10k.trig} (the reality, without the statements with a term of dec), cut by {@link Slicing#plan} for a closure with one run. The
 * criterion of {@code docs/paper/confronto-slice.md}: the biggest group of OWL Mini with the ties of the rules is at most 1,023 statements (90% of the 1,137 of the hand-made slices); OWL Micro, which has
 * them already, is at most as much; OWL Full has the ties of the rules and by hand only the ones of the nodes that the schema makes ({@link Slicing#schemaLinks}, {@code fine}, E08-T102a and E08-T105a: the same ties as {@code tight} and no cut for a
 * witness of the schema that they do not cover, which the paintings do not have): the biggest group is 947 (measured at 10,000 with {@code fine}, 7,172 with {@code both}, the mode before) and is asserted at most, so that the test says if it grows. It costs some ten seconds for each profile: only with {@code -Ddec.test.quality=true} (for the night, with the measures). The input is rebuilt from the file as the document of the comparison
 * says (the reality without the declarations of dec); the input includes the shared world and the epistemic worlds (before, only the default graph, and the measure was empty of schema).
 */
class SliceQualityTest {
	private static final Path FILE = Path.of("evaluation", "data", "renaissance-wd-10k.trig");

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
	}

	private static final String DEC = "http://w3id.org/conjectures/";
	private static final String EX = "http://example.org/renaissance/";

	private static boolean dec(Node node) {
		return node.isURI() && node.getURI().startsWith(DEC);
	}

	/**
	 * The input of the closure as the document of the comparison builds it: the default graph without the statements with a term of dec and without the rows of the epistemic predicates (belief,
	 * attestation), plus the shared world {@code ex:S_Shared} (the schema) and the epistemic worlds, that is the graphs that the attestation points to.
	 */
	private static Graph reality() throws Exception {
		DatasetGraph dataset = DatasetGraphFactory.create();
		RDFDataMgr.read(dataset, Files.newInputStream(FILE), Lang.TRIG);
		Set<Node> epistemicWorlds = new HashSet<>();
		dataset.getDefaultGraph().find(Node.ANY, NodeFactory.createURI(EX + "establishes"), Node.ANY).forEachRemaining(t -> epistemicWorlds.add(t.getObject()));
		Graph reality = org.apache.jena.sparql.graph.GraphFactory.createDefaultGraph();
		dataset.getDefaultGraph().find().filterDrop(t -> dec(t.getSubject()) || dec(t.getPredicate()) || dec(t.getObject())
			|| t.getPredicate().isURI() && (t.getPredicate().getURI().equals(EX + "believes") || t.getPredicate().getURI().equals(EX + "establishes"))).forEachRemaining(reality::add);
		epistemicWorlds.add(NodeFactory.createURI(EX + "S_Shared"));
		for (Node world : epistemicWorlds)
			dataset.getGraph(world).find().forEachRemaining(reality::add);
		return reality;
	}

	private static Slicing.Plan plan(String profile) throws Exception {
		return plan(profile, "refuse");
	}

	/** The plan with the switch of the refusal for the witnesses as given: {@code refuse} is the default, {@code fine} measures the partition that the criterion of E08-T105a had. */
	private static Slicing.Plan plan(String profile, String witnesses) throws Exception {
		String was = Slicing.witnesses;
		Slicing.witnesses = witnesses;
		try {
			return planWith(profile);
		} finally {
			Slicing.witnesses = was;
		}
	}

	private static Slicing.Plan planWith(String profile) throws Exception {
		System.setProperty(Slicing.PROPERTY, "true");
		Reasoner backend = BaseReasoners.create(profile, null, false);
		java.util.List<String> why = new java.util.ArrayList<>();
		Slicing.declined = why::add;
		Slicing.Plan plan;
		try {
			plan = Slicing.plan(reality(), backend, true);
		} finally {
			Slicing.declined = null;
		}
		assertNotNull(plan, "the reality is cut: " + why);
		return plan;
	}

	private static String describe(String name, Slicing.Plan plan) {
		int[] sizes = plan.slices().stream().mapToInt(Graph::size).sorted().toArray();
		return name + ": slices " + sizes.length + ", groups " + plan.groups() + ", biggest group " + plan.biggest() + ", biggest slice " + sizes[sizes.length - 1] + ", median slice "
			+ sizes[sizes.length / 2] + ", schema statements " + plan.schema().size();
	}

	@Test
	void theBiggestGroupOfTheRealityAt10000IsBelowTheHandMadeSlices() throws Exception {
		assumeTrue(Boolean.getBoolean("dec.test.quality") && Files.exists(FILE), "a test of the night: -Ddec.test.quality=true");
		Slicing.Plan rdfs = plan(RDFSRuleReasonerFactory.URI);
		Slicing.Plan micro = plan(OWLMicroReasonerFactory.URI);
		Slicing.Plan mini = plan(OWLMiniReasonerFactory.URI);
		// the default does not cut Full here (the schema has min(donatedBy, 1): a restriction that makes witnesses); the partition of the criterion of E08-T105a is measured with witnesses=fine
		java.util.List<String> why = new java.util.ArrayList<>();
		Slicing.declined = why::add;
		try {
			Slicing.Plan byDefault = Slicing.plan(reality(), BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false), true);
			System.setProperty(Slicing.PROPERTY, "true");
			assertTrue(byDefault == null && why.stream().anyMatch(w -> w.contains("makes witnesses")), "Full is refused by default: " + why);
		} finally {
			Slicing.declined = null;
		}
		Slicing.Plan full = plan(OWLFBRuleReasonerFactory.URI, "fine");
		System.err.println("QUALITY at 10,000, one run, reality of " + reality().size() + " statements");
		for (var entry : java.util.Map.of("RDFS", rdfs, "Micro", micro, "Mini", mini, "Full", full).entrySet())
			System.err.println("QUALITY " + describe(entry.getKey(), entry.getValue()));
		assertTrue(micro.biggest() <= 1023, "Micro: " + micro.biggest());
		assertTrue(mini.biggest() <= 1023, "Mini with the ties of the rules: " + mini.biggest());
		assertTrue(full.biggest() <= 947, "Full with the ties of the nodes of the schema only (tight; 7,172 with both): " + full.biggest());
	}
}
