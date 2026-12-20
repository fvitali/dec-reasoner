/*
 * SPDX-License-Identifier: MIT
 * ShaclValidationTest.java - the SHACL validation of the worlds: a phase after the inference, the provisional criterion for the delusion, the report.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.t;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.DecDataset;

/**
 * SHACL validation on the Guernica scenario (fixture {@code guernica.trig}): the world that introduces a violation is
 * delusional, what the reality already violates is incompleteness, warnings and infos are only reported, the
 * validation works with any base reasoner and does nothing when it is off.
 */
@Tag("gruppo-V")
class ShaclValidationTest {
	private static final String PREFIXES = "@prefix : <urn:example:> . @prefix sh: <http://www.w3.org/ns/shacl#> . ";
	private static final String DELUSIONAL = ":brunoView a dec:delusionalWorld";
	/** The chronology shape with a chosen severity; the default severity is sh:Violation. */
	private static final String CHRONOLOGY = Fixtures.readFixture("F5-union.ttl");
	/** A second shape the reality violates by itself: the painting has no title. */
	private static final String TITLE = PREFIXES + ":RequiredTitle a sh:NodeShape ; sh:targetNode :Guernica ; sh:property [ sh:path :title ; sh:minCount 1 ] .";

	private static Harness guernica(Profile profile, String shapes) {
		return HarnessFactories.withShapes(profile, shapes).load(Fixtures.readFixture("guernica.trig"));
	}

	private static String withSeverity(String severity) {
		return CHRONOLOGY.replace("sh:targetSubjectsOf :wrote ;", "sh:targetSubjectsOf :wrote ; sh:severity sh:" + severity + " ;");
	}

	@Test
	void worldThatIntroducesTheViolationIsDelusional() {
		Harness h = guernica(Profile.SR, CHRONOLOGY);
		h.expectRoot(DELUSIONAL, true).expectRoot(":brunoView dec:disagreesWith dec:reality", true);
		h.expectRoot(":aliceView a dec:delusionalWorld", false).expectRoot(":p a dec:delusionalWorld", false);
		assertEquals(1, h.validationReport().size());
		// the content of the delusional world is kept: no belief is removed
		String content = h.citedIn(":brunoView", ":Vasari :wrote");
		h.expectWorld("<" + content + ">", ":Picasso :painted :Guernica", true);
	}

	@Test
	void incompletenessOfTheRealityIsReportedAndQualifiesNoWorld() {
		Harness h = guernica(Profile.SR, TITLE);
		assertEquals(Set.of("?focus=urn:example:Guernica ?world=http://w3id.org/conjectures/reality ?severity=http://www.w3.org/ns/shacl#Violation"),
			h.validationReport());
		assertFalse(h.askRoot("?w a dec:delusionalWorld"), "the reality has the violation by itself: no world introduces it");
		assertFalse(h.askRoot("?w dec:disagreesWith ?x"));
	}

	@Test
	void incompletenessAndAnIntroducedViolationAreTold() {
		Harness h = guernica(Profile.SR, CHRONOLOGY + TITLE.substring(PREFIXES.length()).replace(":RequiredTitle", ":RequiredTitle2"));
		h.expectRoot(DELUSIONAL, true);
		assertEquals(Set.of(
			"?focus=urn:example:Guernica ?world=http://w3id.org/conjectures/reality ?severity=http://www.w3.org/ns/shacl#Violation",
			"?focus=urn:example:Vasari ?world=urn:example:brunoView ?severity=http://www.w3.org/ns/shacl#Violation"), h.validationReport());
		// the incompleteness of the reality is not repeated for the worlds united with it, and no other world is qualified
		assertEquals(Set.of("?w=urn:example:brunoView"), h.rows("SELECT ?w WHERE { ?w a dec:delusionalWorld }"));
	}

	@Test
	void warningAndInfoAreReportedAndQualifyNoWorld() {
		for (String severity : new String[] { "Warning", "Info" }) {
			Harness h = guernica(Profile.SR, withSeverity(severity));
			assertFalse(h.askRoot("?w a dec:delusionalWorld"), severity + " does not make a world delusional");
			assertEquals(Set.of("?focus=urn:example:Vasari ?world=urn:example:brunoView ?severity=http://www.w3.org/ns/shacl#" + severity),
				h.validationReport(), severity + " is in the report");
		}
	}

	@Test
	void worksWithRdfsOwlMicroAndOwl() {
		Reasoner[] backends = { ReasonerRegistry.getRDFSReasoner(), ReasonerRegistry.getOWLMicroReasoner(), ReasonerRegistry.getOWLReasoner() };
		for (Reasoner backend : backends) {
			Harness h = HarnessFactories.withShapes(Profile.SR, backend, CHRONOLOGY).load(Fixtures.readFixture("guernica.trig"));
			h.expectRoot(DELUSIONAL, true).expectRoot(":aliceView a dec:delusionalWorld", false);
			assertEquals(1, h.validationReport().size(), backend.getClass().getSimpleName());
		}
	}

	@Test
	void validationFollowsTheData() {
		Harness h = guernica(Profile.SR, CHRONOLOGY);
		h.expectRoot(DELUSIONAL, true);
		h.remove(":brunoView { :Vasari :wrote :p }");
		h.expectRoot(DELUSIONAL, false);
		assertEquals(Set.of(), h.validationReport());
	}

	@Test
	void reportIsTheSameAsInAFreshDataset() {
		Harness first = guernica(Profile.SR, CHRONOLOGY);
		Harness second = HarnessFactories.withShapes(Profile.SR, CHRONOLOGY).load(t(":Vasari :diedIn 1574"));
		second.load(Fixtures.readFixture("guernica.trig"));
		String query = "SELECT * WHERE { GRAPH dec:validationReport { ?s ?p ?o } }";
		assertFalse(first.rows(query).isEmpty());
		assertEquals(first.rows(query), second.rows(query), "same data, same report, same blank node labels");
		assertTrue(first.rows(query).stream().anyMatch(row -> row.contains("http://www.w3.org/ns/shacl#conforms")), "the report says whether the data conform");
	}

	/** A dataset without shapes has no report graph and qualifies no world as delusional; for the validation switched off see {@link #shapesFileIsNotReadWhenValidationIsOff}. */
	@Test
	void withoutShapesThereIsNoReportAndNoQualification() {
		Harness plain = Harness.fresh(Profile.SR).load(Fixtures.readFixture("guernica.trig"));
		assertEquals(Set.of(), plain.rows("SELECT * WHERE { GRAPH dec:validationReport { ?s ?p ?o } }"));
		assertFalse(plain.askRoot("?w a dec:delusionalWorld"));
		assertFalse(plain.snapshot().containsKey("dec:validationReport"));
	}

	@Test
	void configurationInTheDatasetDescription() throws IOException {
		Path directory = Harness.tempDirectory("shacl", "config-");
		Path shapes = directory.resolve("shapes.ttl");
		Files.writeString(shapes, CHRONOLOGY, StandardCharsets.UTF_8);
		String guernica = Fixtures.readFixture("guernica.trig");
		assertTrue(hasReportGraph(HarnessFactories.configured(shapes.toString(), null), guernica), "shapes and nothing else: validation is on");
		assertTrue(hasReportGraph(HarnessFactories.configured(shapes.toString(), true), guernica));
		assertFalse(hasReportGraph(HarnessFactories.configured(shapes.toString(), false), guernica), "dec:validate false: as without shapes");
		assertFalse(hasReportGraph(HarnessFactories.configured(null, true), guernica), "no shapes: nothing to validate with");
		Files.writeString(directory.resolve("bad.ttl"), "@prefix sh: <http://www.w3.org/ns/shacl#> . :x a sh:NodeShape ; sh:property [ sh:path", StandardCharsets.UTF_8);
		assertThrows(RuntimeException.class, () -> HarnessFactories.configured(directory.resolve("bad.ttl").toString(), null), "an unreadable shapes file is an error, not a skipped validation");
		assertThrows(RuntimeException.class, () -> HarnessFactories.configured(directory.resolve("missing.ttl").toString(), null));
	}

	@Test
	void defaultGraphThatIsNotEpistemicIsValidatedAsAWorld() {
		DecDataset doxastic = new DecDataset(null, false, false, 60000, ReasonerRegistry.getRDFSReasoner(), "0", "doxastic",
			HarnessFactories.shapesGraph(CHRONOLOGY));
		Harness h = HarnessFactories.wrap(doxastic);
		h.load(":knows a dec:epistemicPredicate . :Alice :knows :w . :w { :Zervos :wrote :p . :Zervos :diedIn 1970 . :Picasso :painted :Guernica . :Guernica :createdIn 1937 }");
		h.load(":Vasari :wrote :p . :Vasari :diedIn 1574");
		assertNotNull(h.validationReport());
		h.expectRoot(":w a dec:delusionalWorld", false);
		assertTrue(h.askRoot("dec:defaultGraph a dec:delusionalWorld"), "the default graph is a doxastic world and introduces the violation");
	}

	@Test
	void theReportGraphNameIsReservedWithOrWithoutShapes() {
		String insert = "INSERT DATA { GRAPH dec:validationReport { :a :b :c } }";
		for (Harness h : new Harness[] { Harness.fresh(Profile.SR), HarnessFactories.withShapes(Profile.SR, CHRONOLOGY) }) {
			RuntimeException error = assertThrows(RuntimeException.class, () -> h.update(insert));
			assertTrue(error.toString().contains("reserved"), "the error says why: " + error);
			Graph graph = GraphFactory.createDefaultGraph();
			graph.add(Triple.create(NodeFactory.createURI("urn:example:a"), NodeFactory.createURI("urn:example:b"), NodeFactory.createURI("urn:example:c")));
			assertThrows(RuntimeException.class, () -> h.dataset().addGraph(NodeFactory.createURI(Harness.REPORT_GRAPH), graph),
				"a Graph Store write to the report graph is refused too");
			h.load(t(":a :b :c"));
			assertFalse(h.askGraph("dec:validationReport", ":a :b :c"), "nothing was written to the report graph");
		}
	}

	@Test
	void shapesFileWithoutAnyShapeIsAConfigurationError() {
		assertThrows(IllegalArgumentException.class, () -> HarnessFactories.withShapes(Profile.SR, PREFIXES + ":x :y :z ."));
		assertThrows(IllegalArgumentException.class, () -> HarnessFactories.withShapes(Profile.SR, PREFIXES));
	}

	@Test
	void referenceToAMissingShapeIsAConfigurationError() {
		String shape = PREFIXES + ":S a sh:NodeShape ; sh:targetNode :a ; ";
		for (String reference : new String[] { "sh:node :Missing .", "sh:not :Missing .", "sh:and ( :Missing ) .", "sh:or ( :Missing ) .",
				"sh:xone ( :Missing ) .", "sh:property :Missing ." }) {
			assertThrows(IllegalArgumentException.class, () -> HarnessFactories.withShapes(Profile.SR, shape + reference), reference);
		}
		HarnessFactories.withShapes(Profile.SR, shape + "sh:node :T . :T a sh:NodeShape ; sh:class :C .");
	}

	@Test
	void shapesFileIsNotReadWhenValidationIsOff() {
		assertFalse(hasReportGraph(HarnessFactories.configured("target/shacl/does-not-exist.ttl", false), Fixtures.readFixture("guernica.trig")));
	}

	@Test
	void clearAllAndDropAllEmptyTheDatasetWhileValidating() {
		Graph shapes = HarnessFactories.shapesGraph(CHRONOLOGY);
		for (String command : new String[] { "CLEAR ALL", "DROP ALL" }) {
			for (boolean tdb2 : new boolean[] { false, true }) {
				String where = command + (tdb2 ? " on TDB2" : " in memory");
				DecDataset dataset = new DecDataset(tdb2 ? Harness.tempDirectory("shacl", "clear-").toString() : null, tdb2, false, 60000,
					ReasonerRegistry.getRDFSReasoner(), "0", "epistemic", shapes);
				Harness h = tdb2 ? HarnessFactories.wrapTdb2(dataset) : HarnessFactories.wrap(dataset);
				Set<String> emptyDefaultGraph = h.rows("SELECT * WHERE { ?s ?p ?o }");
				h.load(Fixtures.readFixture("guernica.trig"));
				h.expectRoot(DELUSIONAL, true);
				h.update(command);
				assertTrue(storageIsEmpty(dataset), where + ": the storage is empty");
				assertEquals(emptyDefaultGraph, h.rows("SELECT * WHERE { ?s ?p ?o }"), where + ": the default graph answers as an empty dataset, with the axioms of the reasoner only");
				assertEquals(Set.of(), h.rows("SELECT * WHERE { GRAPH ?g { ?s ?p ?o } }"), where + ": no graph is left, the report included");
				// the dataset works again after being emptied, and the report is back with the data
				h.load(Fixtures.readFixture("guernica.trig"));
				h.expectRoot(DELUSIONAL, true);
				assertEquals(1, h.validationReport().size(), where);
			}
		}
	}

	/**
	 * Tells whether the storage of the dataset holds nothing, in a read transaction when the storage is transactional.
	 *
	 * @param dataset the dataset
	 * @return whether the storage is empty
	 */
	private static boolean storageIsEmpty(DecDataset dataset) {
		DatasetGraph storage = dataset.getDatasetGraph();
		if (!storage.supportsTransactions()) {
			return storage.isEmpty();
		}
		storage.begin(ReadWrite.READ);
		try {
			return storage.isEmpty();
		} finally {
			storage.end();
		}
	}

	/**
	 * Loads the data and tells whether the report graph is among the graphs of the answers.
	 *
	 * @param h the harness
	 * @param trig the TriG text to load
	 * @return whether the graph exists
	 */
	private static boolean hasReportGraph(Harness h, String trig) {
		return h.load(trig).rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }").contains("?g=" + Harness.REPORT_GRAPH);
	}
}
