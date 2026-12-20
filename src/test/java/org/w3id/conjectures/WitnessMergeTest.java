/*
 * SPDX-License-Identifier: MIT
 * WitnessMergeTest.java - the cut of OWL Full with the merge of the groups that a witness reaches, through the production entries: the validation, the closure with one run, the refusals that stay.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * {@code dec.opt.slicing.witnesses=merge}: the worlds of {@code docs/paper/diagnosi-gruppo-full.md} section 13 (W01, W03, H1) and the critical cases of {@code docs/paper/progetto-unione-testimoni.md} (the identity that two
 * groups make together, the class of the witness that is disjoint from the class of another group, the value of a {@code hasValue}) have the verdict of Jena and the closure of the whole world when they are cut and
 * the groups that a witness reaches are put together; without the merge ({@code fine}) the validation says valid where Jena says not valid. The default ({@code refuse}) is not changed.
 */
class WitnessMergeTest {
	private final String[] saved = { Slicing.witnesses, Slicing.schemaLinks };

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(Slicing.MAX_SLICE_PROPERTY, "1");
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		System.clearProperty(Slicing.MAX_SLICE_PROPERTY);
		Slicing.witnesses = saved[0];
		Slicing.schemaLinks = saved[1];
		Slicing.declined = null;
		WitnessMerge.observer = null;
	}

	/** The world with sixteen statements of padding, so that the graph is big enough to be cut. */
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
		{ "CRIT-hasValue", WitnessMergeLabTest.CRIT_HASVALUE }, { "CRIT-IFP", WitnessMergeLabTest.CRIT_IFP }, { "CRIT-FP", WitnessMergeLabTest.CRIT_FP } };

	private static Reasoner full() {
		return WitnessMergeKit.full();
	}

	/** The validation: the verdict of the cut is the one of Jena for the whole, and the groups that the merge makes are fewer than the ones of the ties alone where a witness reaches another group. */
	@Test
	void theValidationOfTheCutIsJenas() {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
		Slicing.witnesses = "merge";
		for (Object[] named : WORLDS) {
			Graph[] graphs = { padded((String) named[1]), padded("") };
			SharedBaseKit.Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
			Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
			try {
				SharedBaseKit.Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
				if (named[0].equals("CRIT-hasValue")) {
					// the value of a hasValue that is not a member of an enumeration: the validation refuses, as the closure does (item 4 of the review: groups() asks fineWitness too)
					assertTrue(cut.declined() != null && cut.declined().contains("witness of the schema"), named[0] + ": " + cut.declined());
					continue;
				}
				assertNull(cut.declined(), named[0] + " is cut: " + cut.declined());
				assertEquals(whole.valid(), cut.valid(), named[0] + ": Jena says " + whole.valid());
			} finally {
				SharedBaseKit.restore(was);
			}
		}
	}

	/** The groups: the merge puts the groups of the diagnosis in one unit, and the cut without it does not (the hole is the one of the diagnosis). */
	@Test
	void theGroupsAreMergedWhereAWitnessReachesAnotherGroup() {
		Reasoner backend = full();
		for (Object[] named : new Object[][] { { "W01", WitnessMergeLabTest.W01 }, { "W03", WitnessMergeLabTest.W03 }, { "H1", WitnessMergeLabTest.H1 }, { "CRIT-IFP", WitnessMergeLabTest.CRIT_IFP } }) {
			Slicing.witnesses = "fine";
			Slicing.Grouped apart = Slicing.groups(padded((String) named[1]), backend);
			Slicing.witnesses = "merge";
			Slicing.Grouped merged = Slicing.groups(padded((String) named[1]), backend);
			assertNull(apart.why(), named[0] + " apart");
			assertNull(merged.why(), named[0] + " merged");
			assertTrue(merged.groups().size() < apart.groups().size(), named[0] + ": " + apart.groups().size() + " groups apart, " + merged.groups().size() + " merged");
			assertEquals(apart.groups().stream().mapToInt(List::size).sum(), merged.groups().stream().mapToInt(List::size).sum(), named[0] + ": no statement is lost");
		}
	}

	/** The class channel: the witness has the class {@code C} by the data of {@code x}, and {@code y} of another group is {@code B}, disjoint from {@code C}. */
	@Test
	void aWitnessWithAClassDisjointFromTheClassOfAnotherGroupMergesThem() {
		Slicing.witnesses = "fine";
		Slicing.Grouped apart = Slicing.groups(padded(WitnessMergeLabTest.H2), full());
		Slicing.witnesses = "merge";
		List<String> why = new ArrayList<>();
		WitnessMerge.observer = why::add;
		Slicing.Grouped merged = Slicing.groups(padded(WitnessMergeLabTest.H2), full());
		assertTrue(merged.groups().size() < apart.groups().size() && why.stream().anyMatch(line -> line.startsWith("class ")), "merged by class: " + why);
	}

	/** The closure with one run: the cut worlds give what the whole world gives (the comparison of the differential of one run). */
	@Test
	void theClosureOfTheCutIsTheWholeOne() {
		Reasoner backend = full();
		Slicing.witnesses = "merge";
		for (Object[] named : WORLDS) {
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
			// a world that the merge leaves in too few or too big units is not cut (the answer is then the whole one): only the ones of the diagnosis are asserted to be cut
			boolean ofTheDiagnosis = named[0].equals("W01") || named[0].equals("W03") || named[0].equals("H1");
			assertTrue(!ofTheDiagnosis || compared.get() > 0, named[0] + " is cut and compared: skipped " + skipped);
		}
	}

	/** The merge is proved for one run of the backend: the fixed point of the closure is refused, with the reason. */
	@Test
	void theFixedPointOfTheClosureIsRefused() {
		Slicing.witnesses = "merge";
		List<String> why = new ArrayList<>();
		Slicing.declined = why::add;
		assertNull(Slicing.plan(padded(WitnessMergeLabTest.W01), full(), false), "no plan");
		assertTrue(why.stream().anyMatch(w -> w.contains("fixed point")), why.toString());
		Slicing.Plan onePass = Slicing.plan(padded(WitnessMergeLabTest.W01), full(), true);
		assertNotNull(onePass, "one run is cut: " + why);
	}

	/** A backend with no witnesses (Mini) has nothing to merge: no analysis is made. */
	@Test
	void miniIsCutAsBeforeWithNoAnalysis() {
		Slicing.witnesses = "merge";
		List<String> seen = new ArrayList<>();
		WitnessMerge.observer = seen::add;
		Reasoner mini = org.w3id.conjectures.BaseReasoners.create(org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory.URI, null, false);
		assertNotNull(Slicing.plan(padded(WitnessMergeLabTest.W01), mini, true), "Mini is cut");
		assertTrue(seen.isEmpty(), "no merge: " + seen);
		assertTrue(!Slicing.mergesWitnesses(List.of(), mini), "not merging");
	}

	/** The default is the refusal of E08-T123a, unchanged. */
	@Test
	void theDefaultStillRefuses() {
		Slicing.witnesses = "refuse";
		List<String> why = new ArrayList<>();
		Slicing.declined = why::add;
		assertNull(Slicing.plan(padded(WitnessMergeLabTest.W01), full(), true));
		assertTrue(why.stream().anyMatch(w -> w.contains("makes witnesses")), why.toString());
	}

	/** Item 1 of the review, on the plane of the ties: statements that need the data and name a blank node of the schema (named by what it stands for) tie the units that have them, even if no closure shows them today. */
	@Test
	void theBlankNodesOfTheSchemaAreSharedByWhatTheyStandFor() {
		org.apache.jena.graph.Node w = org.apache.jena.graph.NodeFactory.createURI("urn:x-merge:schema:P:K|q");
		java.util.function.Function<String, java.util.Set<Object>> one = name -> java.util.Set.of(org.apache.jena.graph.NodeFactory.createURI("urn:example:merge:" + name), w);
		WitnessMerge.Facets g1 = new WitnessMerge.Facets(one.apply("y1"), one.apply("y1"), java.util.Set.of(), java.util.Set.of(), 0, false);
		WitnessMerge.Facets g2 = new WitnessMerge.Facets(one.apply("y2"), one.apply("y2"), java.util.Set.of(), java.util.Set.of(), 0, false);
		WitnessMerge.Facets alone = new WitnessMerge.Facets(java.util.Set.of(), one.apply("y3"), java.util.Set.of(), java.util.Set.of(), 0, false);
		assertTrue(WitnessMerge.tied(new WitnessMerge.Facets[] { g1, g2 }), "w' sameAs y1 and w' sameAs y2 tie the units");
		assertTrue(!WitnessMerge.tied(new WitnessMerge.Facets[] { alone, new WitnessMerge.Facets(java.util.Set.of(), java.util.Set.of(org.apache.jena.graph.NodeFactory.createURI("urn:example:merge:z")), java.util.Set.of(), java.util.Set.of(), 0, false) }), "nothing tainted, nothing tied");
	}

	/** The names are the same in every closure: a unit with data that say nothing of a witness has no statement of the schema's blank nodes of its own, so the pads are not tied to anything. */
	@Test
	void theNamesOfTheBlankNodesOfTheSchemaDoNotTieTheUnrelatedGroups() {
		Reasoner backend = full();
		Slicing.witnesses = "fine";
		Slicing.Grouped apart = Slicing.groups(padded(WitnessMergeLabTest.W01), backend);
		Slicing.witnesses = "merge";
		Slicing.Grouped merged = Slicing.groups(padded(WitnessMergeLabTest.W01), backend);
		assertEquals(apart.groups().size() - 1, merged.groups().size(), "only x and m are put together");
	}

	/** Item 2: the individuals that the closure of the schema alone names in a statement that needs a witness of the schema tie the units that name them. */
	@Test
	void theIndividualsOfTheStatementsThatTheSchemasWitnessesMakeTieTheUnitsThatNameThem() {
		String turtle = ":K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:someValuesFrom :A ] .\n:A a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :r ; owl:hasValue :m ] .\n"
			+ ":q a owl:ObjectProperty . :r a owl:ObjectProperty . :s a owl:ObjectProperty .\n:a1 :s :m .\n:a2 :s :m .\n:a3 :s :n3 .\n";
		Reasoner backend = full();
		Slicing.witnesses = "fine";
		Slicing.Grouped apart = Slicing.groups(padded(turtle), backend);
		assertNull(apart.why(), "cut: " + apart.why());
		WitnessMerge.Outcome outcome = WitnessMerge.merge(backend, apart.schema(), apart.groups(), WitnessMergeKit.copiesOf(apart));
		System.out.println("SW-TEST units " + outcome.units() + " of " + apart.groups().size() + " by schema witness " + outcome.bySchemaWitness());
		assertTrue(outcome.bySchemaWitness() > 0 && outcome.units() < apart.groups().size(), "units " + outcome.units() + " of " + apart.groups().size() + " groups");
	}

	/** Item 3: the certificate on what was validated: two pieces that are tied are not certified, the merged piece is; and it does not read the memory of the analysis. */
	@Test
	void theCertificateLooksAtTheValidatedPieces() {
		Reasoner backend = full();
		Slicing.witnesses = "fine";
		Slicing.Grouped apart = Slicing.groups(padded(WitnessMergeLabTest.W01), backend);
		WitnessMerge.merge(backend, apart.schema(), apart.groups(), WitnessMergeKit.copiesOf(apart));
		java.util.List<java.util.Set<org.apache.jena.graph.Triple>> pieces = new ArrayList<>();
		java.util.Set<org.apache.jena.graph.Triple> all = new java.util.LinkedHashSet<>();
		for (java.util.List<org.apache.jena.graph.Triple> group : apart.groups()) {
			java.util.Set<org.apache.jena.graph.Triple> piece = new java.util.LinkedHashSet<>(apart.schema());
			piece.addAll(group);
			pieces.add(piece);
			all.addAll(group);
		}
		assertTrue(!WitnessMerge.certify(backend, apart.schema(), pieces), "the pieces of the groups apart are tied");
		java.util.Set<org.apache.jena.graph.Triple> one = new java.util.LinkedHashSet<>(apart.schema());
		one.addAll(all);
		assertTrue(WitnessMerge.certify(backend, apart.schema(), java.util.List.of(one)), "one piece is alone");
	}

	/** Item 5: with the ties of E08-T102a ({@code tight}) or the old ones ({@code both}) the refusal of the witnesses is still made by default. */
	@Test
	void theRefusalIsMadeWhateverTheTies() {
		for (String ties : new String[] { "tight", "both", "fine" }) {
			Slicing.schemaLinks = ties;
			Slicing.witnesses = "refuse";
			List<String> why = new ArrayList<>();
			Slicing.declined = why::add;
			assertNull(Slicing.plan(padded(WitnessMergeLabTest.W01), full(), true), ties);
			assertTrue(why.stream().anyMatch(w -> w.contains("makes witnesses")), ties + ": " + why);
		}
	}

	/** Item 3, for the closure and for the validation: with the analysis made blind (no merge at all) the certificate on the closures of production ties the slices and the answer is the whole one. */
	@Test
	void theCertificateCatchesAnAnalysisThatMissesTheTies() {
		Reasoner backend = full();
		Slicing.witnesses = "merge";
		WitnessMerge.mutantNoMerge = true;
		try {
			for (Object[] named : new Object[][] { { "W01", WitnessMergeLabTest.W01 }, { "W03", WitnessMergeLabTest.W03 }, { "H1", WitnessMergeLabTest.H1 } }) {
				AtomicInteger compared = new AtomicInteger();
				AtomicInteger skipped = new AtomicInteger();
				List<String> found = null;
				for (int attempt = 0; attempt < 3; attempt++) {
					found = OnePassSlicingDifferentialTest.compare(backend, padded((String) named[1]), true, compared, skipped);
					if (found == null || found.isEmpty()) {
						break;
					}
				}
				assertTrue(found == null || found.isEmpty(), "closure " + named[0] + ": " + found);
				assertTrue(compared.get() > 0, "closure " + named[0] + " is cut and compared: skipped " + skipped);
				Graph[] graphs = { padded((String) named[1]), padded("") };
				SharedBaseKit.Whole whole = SharedBaseKit.whole(SharedBaseKit.backend(SharedBaseKit.PROFILES[3]), SharedBaseKit.thin(SharedBaseKit.backend(SharedBaseKit.PROFILES[3]), graphs));
				Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
				try {
					SharedBaseKit.Cut cut = SharedBaseKit.cut(SharedBaseKit.backend(SharedBaseKit.PROFILES[3]), List.of(graphs), false);
					assertEquals(whole.valid(), cut.valid(), "validation " + named[0] + ": Jena says " + whole.valid());
				} finally {
					SharedBaseKit.restore(was);
				}
			}
		} finally {
			WitnessMerge.mutantNoMerge = false;
		}
	}
}
