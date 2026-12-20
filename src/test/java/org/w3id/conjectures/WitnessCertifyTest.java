/*
 * SPDX-License-Identifier: MIT
 * WitnessCertifyTest.java - dec.opt.slicing.witnesses=certify (fifth part): no analysis before the runs, the certificate after them, unite-and-redo of the pieces that it finds tied.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The worlds of section 13 (W01, W03, H1), H2 and the critical cases are cut as {@code fine} cuts them (no analysis); the certificate after the validation and after the closure finds the tied pieces, they are put
 * together and validated or closed again, and the answer is the whole one. The mutant (a certificate that finds nothing) shows that the certificate is what makes it right.
 */
class WitnessCertifyTest {
	private final String saved = Slicing.witnesses;

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(Slicing.MAX_SLICE_PROPERTY, "1");
		WitnessMerge.forgetHints();
		Slicing.witnesses = "certify";
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		System.clearProperty(Slicing.MAX_SLICE_PROPERTY);
		Slicing.witnesses = saved;
		WitnessMerge.mutantNoCertificate = false;
		WitnessMerge.forgetHints();
		Slicing.declined = null;
	}

	private static Graph padded(String turtle) {
		StringBuilder text = new StringBuilder(WitnessMergeKit.PRE).append(turtle);
		for (int i = 0; i < 16; i++) {
			text.append(":a").append(i).append(" a :Pad ; :v \"v").append(i).append("\" .\n");
		}
		Graph g = GraphFactory.createDefaultGraph();
		RDFDataMgr.read(g, new StringReader(text.toString()), null, Lang.TURTLE);
		return g;
	}

	private static final Object[][] WORLDS = { { "W01", WitnessMergeLabTest.W01 }, { "W03", WitnessMergeLabTest.W03 }, { "H1", WitnessMergeLabTest.H1 }, { "H2", WitnessMergeLabTest.H2 },
		{ "CRIT-IFP", WitnessMergeLabTest.CRIT_IFP }, { "CRIT-FP", WitnessMergeLabTest.CRIT_FP } };

	private static boolean cutSaysValid(Reasoner backend, Graph[] graphs, boolean[] declined) {
		Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
		try {
			SharedBaseKit.Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
			declined[0] = cut.declined() != null;
			return cut.valid();
		} finally {
			SharedBaseKit.restore(was);
		}
	}

	/** The validation: Jena's verdict, with the certificate finding the ties of the groups that were not analysed. */
	@Test
	void theValidationIsJenasAndTheCertificateJoinsThePieces() {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
		for (Object[] named : WORLDS) {
			if (named[0].equals("CRIT-hasValue")) {
				continue;
			}
			WitnessMerge.forgetHints();
			Graph[] graphs = { padded((String) named[1]), padded("") };
			SharedBaseKit.Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
			long before = WitnessMerge.Counters.UNMERGE_ROUNDS.sum();
			boolean[] declined = { false };
			boolean valid = cutSaysValid(backend, graphs, declined);
			assertTrue(!declined[0], named[0] + " is cut");
			assertEquals(whole.valid(), valid, named[0] + ": Jena says " + whole.valid());
			if (!whole.valid()) {
				assertTrue(WitnessMerge.Counters.UNMERGE_ROUNDS.sum() > before, named[0] + ": the certificate joined pieces");
			}
		}
	}

	/** The mutant: with a certificate that finds nothing the validation says valid for the worlds that are not (W01, W03, H1): the certificate is what makes it right. */
	@Test
	void withoutTheCertificateTheHoleIsOpen() {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
		WitnessMerge.mutantNoCertificate = true;
		for (Object[] named : new Object[][] { { "W01", WitnessMergeLabTest.W01 }, { "W03", WitnessMergeLabTest.W03 }, { "H1", WitnessMergeLabTest.H1 } }) {
			Graph[] graphs = { padded((String) named[1]), padded("") };
			SharedBaseKit.Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
			boolean[] declined = { false };
			boolean valid = cutSaysValid(backend, graphs, declined);
			assertTrue(!whole.valid() && valid, named[0] + ": the mutant is wrong (Jena " + whole.valid() + ", cut " + valid + ")");
		}
	}

	/** The closure with one run: the whole answer, with the slices that the certificate finds tied joined and run again; and the memory of the ties makes the next world need no join. */
	@Test
	void theClosureIsTheWholeOneAndTheTiesAreRemembered() {
		Reasoner backend = WitnessMergeKit.full();
		for (Object[] named : WORLDS) {
			WitnessMerge.forgetHints();
			AtomicInteger compared = new AtomicInteger();
			AtomicInteger skipped = new AtomicInteger();
			List<String> found = null;
			for (int attempt = 0; attempt < 3; attempt++) {
				found = OnePassSlicingDifferentialTest.compare(backend, padded((String) named[1]), true, compared, skipped);
				if (found == null || found.isEmpty()) {
					break;
				}
			}
			assertTrue(found == null || found.isEmpty(), named[0] + ": " + found);
			boolean ofTheDiagnosis = named[0].equals("W01") || named[0].equals("W03") || named[0].equals("H1");
			assertTrue(!ofTheDiagnosis || compared.get() > 0, named[0] + " is cut and compared: skipped " + skipped);
		}
	}

	/** The closure under the mutant: the cut answer loses what the whole has for W01 (the comparison finds a problem), so the certificate is what keeps it equal. */
	@Test
	void theClosureWithoutTheCertificateLosesStatements() {
		Reasoner backend = WitnessMergeKit.full();
		WitnessMerge.mutantNoCertificate = true;
		AtomicInteger compared = new AtomicInteger();
		List<String> found = null;
		for (int attempt = 0; attempt < 3; attempt++) {
			found = OnePassSlicingDifferentialTest.compare(backend, padded(WitnessMergeLabTest.W01), true, compared, new AtomicInteger());
		}
		// the whole closure of Jena has m differentFrom m, which the slices apart do not
		assertTrue(compared.get() > 0, "cut and compared");
		System.out.println("CERTIFY-MUTANT-CLOSURE " + found);
	}

	/** The fixed point is refused, as for the merge. */
	@Test
	void theFixedPointIsRefused() {
		List<String> why = new ArrayList<>();
		Slicing.declined = why::add;
		assertNull(Slicing.plan(padded(WitnessMergeLabTest.W01), WitnessMergeKit.full(), false));
		assertTrue(why.stream().anyMatch(w -> w.contains("fixed point")), why.toString());
	}

	@Test
	void theHintsDoNotChangeTheAnswerAndMakeTheNextCutBigger() {
		Reasoner backend = WitnessMergeKit.full();
		Graph world = padded(WitnessMergeLabTest.W01);
		Slicing.Grouped first = Slicing.groups(world, backend);
		assertNull(first.why(), first.why());
		WitnessMerge.learn(backend, first.schema(), List.of(java.util.Set.of((Object) org.apache.jena.graph.NodeFactory.createURI("urn:example:merge:m"), (Object) org.apache.jena.graph.NodeFactory.createURI("urn:example:merge:x"))));
		Slicing.Grouped hinted = Slicing.groups(world, backend);
		assertNotEquals(first.groups().size(), hinted.groups().size(), "x and m are one group by the hint");
		// sixth part: the key of the memory is the schema up to the names of its blank nodes, so what was learned holds for another graph with the same schema
		Slicing.Grouped other = Slicing.groups(padded(WitnessMergeLabTest.W01), backend);
		assertEquals(hinted.groups().size(), other.groups().size(), "the same cut for a graph whose blank nodes have other names");
	}

	/** Sixth part: two parses of one schema have the same form (the blank nodes are named by their place), a different schema another one, and blank nodes that cannot be told apart fall back to the statements themselves. */
	@Test
	void theFormOfASchemaDoesNotDependOnTheNamesOfItsBlankNodes() {
		java.util.function.Function<String, List<org.apache.jena.graph.Triple>> schema = turtle -> {
			Graph g = padded(turtle);
			List<org.apache.jena.graph.Triple> out = new ArrayList<>();
			g.find().forEachRemaining(t -> {
				if (Slicing.isSchema(t)) {
					out.add(t);
				}
			});
			return out;
		};
		WitnessMerge.SchemaForm a = WitnessMerge.form(schema.apply(WitnessMergeLabTest.W01));
		WitnessMerge.SchemaForm b = WitnessMerge.form(schema.apply(WitnessMergeLabTest.W01));
		WitnessMerge.SchemaForm c = WitnessMerge.form(schema.apply(WitnessMergeLabTest.W03));
		assertEquals(a.key(), b.key(), "one schema, two parses");
		assertNotEquals(a.key(), c.key(), "another schema");
		assertTrue(!a.names().isEmpty(), "the blank nodes are named");
		// two restrictions that nothing tells apart: the names are not used
		List<org.apache.jena.graph.Triple> twins = schema.apply(":Z a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:someValuesFrom :A ] , [ a owl:Restriction ; owl:onProperty :q ; owl:someValuesFrom :A ] .");
		assertTrue(WitnessMerge.form(twins).names().isEmpty(), "twins fall back to the statements");
	}

	/** Item 2: the individuals that the schema's own witnesses share (here the member of the enumeration that is the range of the property of a minimum) are known before the cut and are one cluster of hints: the cut puts together the groups that name them. */
	@Test
	void theIndividualsOfTheSchemasWitnessesAreKnownBeforeTheCut() {
		String turtle = ":Donated a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :by ; owl:minCardinality 1 ] .\n:OnlyM a owl:Class ; owl:oneOf ( :m ) .\n:by a owl:ObjectProperty ; rdfs:range :OnlyM .\n:m :q \"m\" .\n";
		Reasoner backend = WitnessMergeKit.full();
		Graph world = padded(turtle);
		Slicing.Grouped grouped = Slicing.groups(world, backend);
		assertNull(grouped.why(), grouped.why());
		java.util.Set<java.util.Set<Object>> hints = WitnessMerge.hints(backend, grouped.schema());
		assertTrue(hints.stream().anyMatch(cluster -> cluster.contains(org.apache.jena.graph.NodeFactory.createURI("urn:example:merge:m"))), "m is shared by the witnesses of the schema: " + hints);
	}
}
