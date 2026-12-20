/*
 * SPDX-License-Identifier: MIT
 * OptionsInDataTest.java - [] dec:baseReasoner and [] dec:validate written in the data take the place of the configuration.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.NodeFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.rulesys.GenericRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.tdb2.TDB2Factory;
import org.apache.jena.query.ReadWrite;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3id.conjectures.DecDataset;

/**
 * Decision of the user of 2026-11-26 (realised on 2026-11-27): the base reasoner and the validation
 * can be chosen by the data, with {@code [] dec:baseReasoner <uri>} and {@code [] dec:validate true|false} in the default
 * graph, in place of the configuration; where the data say nothing the configuration holds. A value that is not admitted,
 * or two values that disagree, is an error with a message, and the update that brought it stores nothing. Plain tests
 * through SPARQL on the public interface of {@link DecDataset}.
 *
 * <p>The reasoner that answers is told apart by its consequences: RDFS derives {@code :x a :Animal} from a subclass, and
 * only OWL Mini and Full derive what {@code owl:sameAs} entails; a reasoner with no rules derives nothing.
 */
class OptionsInDataTest {
	static {
		// Jena's own initialisation must run before a reasoner is created (as in Harness)
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String RDFS = RDFSRuleReasonerFactory.URI;
	private static final String MICRO = OWLMicroReasonerFactory.URI;
	private static final String MINI = OWLMiniReasonerFactory.URI;
	private static final String FULL = OWLFBRuleReasonerFactory.URI;
	private static final String RULES = GenericRuleReasonerFactory.URI;
	private static final String RULES_FILE = "src/test/resources/batteria/fixture/rdfs-like.rules";

	/** A subclass and an instance: RDFS and every OWL reasoner derive that the instance is an animal. */
	private static final String SUBCLASS = t(":Dog rdfs:subClassOf :Animal") + t(":rex a :Dog");
	/** Two names of one thing: OWL Mini and Full derive that the second has the property of the first; RDFS and Micro do not. */
	private static final String SAME_AS = t(":a owl:sameAs :b") + t(":a :likes :c");
	private static final String ANIMAL = ":rex a :Animal";
	private static final String SHARED_PROPERTY = ":b :likes :c";

	private static Reasoner reasoner(String name) {
		return switch (name) {
			case "none" -> Profile.I0.newReasoner();
			case "rdfs" -> ReasonerRegistry.getRDFSReasoner();
			case "full" -> ReasonerRegistry.getOWLReasoner();
			default -> throw new IllegalArgumentException(name);
		};
	}

	/** A dataset in memory, with the reasoner of the configuration and, if given, its validation and shapes. */
	private static DecDataset dataset(String configured, boolean validate) {
		return new DecDataset(null, false, false, 60000, reasoner(configured), "0", "epistemic", null, validate, RULES_FILE);
	}

	/** A dataset on TDB2 storage, the one of Fuseki, which can abort an update: the errors below leave nothing behind. */
	private static DecDataset tdb2(String configured) {
		return new DecDataset(Harness.tempDirectory("options", "tdb2-").toString(), true, false, 60000, reasoner(configured), "0", "epistemic", null, true, RULES_FILE);
	}

	private static Harness harness(String configured) {
		return HarnessFactories.wrap(dataset(configured, true));
	}

	private static String option(String property, String value) {
		return t("[] dec:" + property + " " + value);
	}

	/** The messages of an exception and of its causes, as one text. */
	private static String messageOf(Throwable error) {
		StringBuilder text = new StringBuilder();
		for (Throwable e = error; e != null; e = e.getCause()) {
			text.append(e.getMessage()).append(" | ");
		}
		return text.toString();
	}

	/**
	 * Loads data in one write transaction of their own, as Fuseki runs every update: if the update fails the transaction is
	 * aborted, which is what makes "nothing is stored" true of the statements that came before the one that failed.
	 */
	private static void loadAtomically(Harness h, DecDataset d, String trig) {
		d.begin(ReadWrite.WRITE);
		try {
			h.load(trig);
			d.commit();
		} catch (RuntimeException e) {
			d.abort();
			throw e;
		} finally {
			d.end();
		}
	}

	/** A snapshot of the answers with the labels of the blank nodes of the options masked: each load of {@code []} makes a new one. */
	private static Map<String, Set<String>> snapshot(Harness h) {
		Map<String, Set<String>> masked = new java.util.TreeMap<>();
		h.snapshot().forEach((graph, triples) -> {
			Set<String> rows = new java.util.TreeSet<>();
			triples.forEach(row -> rows.add(row.replaceAll("_:[0-9a-fA-F-]{20,}", "_:option")));
			masked.put(graph, rows);
		});
		return masked;
	}

	/** What differs between two snapshots, for the failure message. */
	private static String difference(Map<String, Set<String>> expected, Map<String, Set<String>> actual) {
		StringBuilder text = new StringBuilder();
		for (String key : new java.util.TreeSet<>(java.util.stream.Stream.concat(expected.keySet().stream(), actual.keySet().stream()).toList())) {
			Set<String> onlyExpected = new java.util.TreeSet<>(expected.getOrDefault(key, Set.of()));
			onlyExpected.removeAll(actual.getOrDefault(key, Set.of()));
			Set<String> onlyActual = new java.util.TreeSet<>(actual.getOrDefault(key, Set.of()));
			onlyActual.removeAll(expected.getOrDefault(key, Set.of()));
			if (!onlyExpected.isEmpty() || !onlyActual.isEmpty()) {
				text.append(key).append(" only expected ").append(onlyExpected).append(" only actual ").append(onlyActual).append("; ");
			}
		}
		return text.toString();
	}

	/** The quads of the storage, as sorted text. */
	private static List<String> stored(DecDataset d) {
		List<String> quads = new ArrayList<>();
		DatasetGraph storage = d.getDatasetGraph();
		storage.begin(ReadWrite.READ);
		try {
			storage.find().forEachRemaining(q -> quads.add(q.toString()));
		} finally {
			storage.end();
		}
		quads.sort(null);
		return quads;
	}

	// ---- the reasoner

	/** Where the data say nothing the reasoner of the configuration answers. */
	@Test
	void withoutTheOptionTheConfigurationHolds() {
		Harness none = harness("none").load(SUBCLASS);
		none.expectRoot(ANIMAL, false);
		Harness rdfs = harness("rdfs").load(SUBCLASS + SAME_AS);
		rdfs.expectRoot(ANIMAL, true).expectRoot(SHARED_PROPERTY, false);
		Harness full = harness("full").load(SUBCLASS + SAME_AS);
		full.expectRoot(ANIMAL, true).expectRoot(SHARED_PROPERTY, true);
	}

	/** The data choose a reasoner richer than the configured one, and a poorer one. */
	@Test
	void theDataOverrideTheConfiguredReasoner() {
		harness("none").load(SUBCLASS + option("baseReasoner", "<" + RDFS + ">")).expectRoot(ANIMAL, true);
		harness("rdfs").load(SAME_AS + option("baseReasoner", "<" + FULL + ">")).expectRoot(SHARED_PROPERTY, true);
		harness("rdfs").load(SAME_AS + option("baseReasoner", "<" + MINI + ">")).expectRoot(SHARED_PROPERTY, true);
		// poorer: OWL Full is configured, the data ask for RDFS, which does not know owl:sameAs; and for OWL Micro
		harness("full").load(SAME_AS + option("baseReasoner", "<" + RDFS + ">")).expectRoot(SHARED_PROPERTY, false);
		harness("full").load(SAME_AS + option("baseReasoner", "<" + MICRO + ">")).expectRoot(SHARED_PROPERTY, false);
	}

	/**
	 * The answer with the option equals the answer of a dataset configured with that reasoner and the same data: the option
	 * is exactly a change of reasoner, in the reality and inside the worlds.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "none", "rdfs", "full" })
	void theOptionIsExactlyAChangeOfTheConfiguredReasoner(String configured) {
		String worlds = GOV + t(":Alice :knows :g") + world(":g", SUBCLASS + SAME_AS) + t(":Bruno :believes :h") + world(":h", t(":h1 :p :q"));
		for (String chosen : new String[] { RDFS, MICRO, MINI, FULL }) {
			String data = worlds + SUBCLASS + SAME_AS + option("baseReasoner", "<" + chosen + ">");
			Map<String, Set<String>> viaTheData = snapshot(harness(configured).load(data));
			Map<String, Set<String>> viaTheConfiguration = snapshot(HarnessFactories.wrap(new DecDataset(null, false, false, 60000, switch (chosen) {
				case RDFS -> ReasonerRegistry.getRDFSReasoner();
				case MICRO -> ReasonerRegistry.getOWLMicroReasoner();
				case MINI -> ReasonerRegistry.getOWLMiniReasoner();
				default -> ReasonerRegistry.getOWLReasoner();
			}, "0")).load(data));
			assertEquals(viaTheConfiguration, viaTheData, "configured " + configured + ", chosen by the data " + chosen + ": " + difference(viaTheConfiguration, viaTheData));
		}
	}

	/** The option follows the data: deleted, the configuration holds again, as in a dataset loaded without it. */
	@Test
	void deletingTheOptionRestoresTheConfiguration() {
		Harness h = harness("rdfs").load(SAME_AS + option("baseReasoner", "<" + FULL + ">"));
		h.expectRoot(SHARED_PROPERTY, true);
		h.update("DELETE WHERE { ?option dec:baseReasoner <" + FULL + "> }");
		h.expectRoot(SHARED_PROPERTY, false);
		assertEquals(harness("rdfs").load(SAME_AS).snapshot(), h.snapshot(), "as if the option had never been written");
		// and written again, it is back
		h.load(option("baseReasoner", "<" + FULL + ">"));
		h.expectRoot(SHARED_PROPERTY, true);
	}

	/** The option is read in the default graph: written in a world it is content, and it neither changes the reasoner nor is checked. */
	@Test
	void anOptionInANamedGraphIsOnlyContent() {
		Harness h = harness("rdfs").load(SAME_AS + world(":g", option("baseReasoner", "<" + FULL + ">")));
		h.expectRoot(SHARED_PROPERTY, false);
		harness("rdfs").load(world(":g", option("baseReasoner", "<urn:example:NotAReasoner>")));
	}

	/** The Jena rule reasoner can be chosen by the data when the configuration has the rules file; its rules are those of the file. */
	@Test
	void theDataCanChooseTheRuleReasonerWhenTheConfigurationHasTheRules() {
		Harness h = harness("none").load(t(":a :p :b") + t(":p rdfs:subPropertyOf :q") + option("baseReasoner", "<" + RULES + ">"));
		h.expectRoot(":a :q :b", true);
		harness("none").load(t(":a :p :b") + t(":p rdfs:subPropertyOf :q")).expectRoot(":a :q :b", false);
	}

	/** Without the rules file of the configuration, naming the rule reasoner in the data is an error that says what is missing. */
	@Test
	void theRuleReasonerWithoutTheRulesFileIsAnError() {
		DecDataset d = new DecDataset(Harness.tempDirectory("options", "tdb2-").toString(), true, false, 60000, reasoner("none"), "0");
		Harness h = HarnessFactories.wrapTdb2(d);
		RuntimeException error = assertThrows(RuntimeException.class, () -> loadAtomically(h, d, t(":a :p :b") + option("baseReasoner", "<" + RULES + ">")));
		assertTrue(messageOf(error).contains("dec:rulesFile"), messageOf(error));
		assertEquals(List.of(), stored(d), "nothing is stored, the plain data included");
	}

	// ---- the validation

	/** The Guernica data with a shape in an epistemic world: Bruno's belief is delusional and the report has a result. */
	private static final String GUERNICA = Fixtures.readFixture("guernica.trig") + t(":Curator :knows :chronologyRules")
		+ world(":chronologyRules", WorldFragmentsTest.CHRONOLOGY_SHAPE);
	private static final String DELUSIONAL = ":brunoView a dec:delusionalWorld";

	/** With validation on by the configuration, the data can switch it off: no report, no delusion, the answer of a dataset without SHACL. */
	@Test
	void theDataSwitchTheValidationOff() {
		Harness on = HarnessFactories.wrap(dataset("rdfs", true)).load(GUERNICA);
		on.expectRoot(DELUSIONAL, true);
		assertEquals(1, on.validationReport().size());
		Harness off = HarnessFactories.wrap(dataset("rdfs", true)).load(GUERNICA + option("validate", "false"));
		off.expectRoot(DELUSIONAL, false);
		assertEquals(Set.of(), off.validationReport(), "no report");
		assertFalse(off.snapshot().containsKey("dec:validationReport"), "no report graph");
		// the same as a dataset whose configuration has validation off, with the same data
		assertEquals(snapshot(HarnessFactories.wrap(dataset("rdfs", false)).load(GUERNICA + option("validate", "false"))), snapshot(off));
	}

	/** With validation off in the configuration, the data can switch it on, with the shapes written in the data. */
	@Test
	void theDataSwitchTheValidationOn() {
		Harness offByConfiguration = HarnessFactories.wrap(dataset("rdfs", false)).load(GUERNICA);
		offByConfiguration.expectRoot(DELUSIONAL, false);
		assertEquals(Set.of(), offByConfiguration.validationReport());
		Harness onByTheData = HarnessFactories.wrap(dataset("rdfs", false)).load(GUERNICA + option("validate", "true"));
		onByTheData.expectRoot(DELUSIONAL, true);
		assertEquals(1, onByTheData.validationReport().size());
		// as a dataset whose configuration has validation on (without a shapes file the shapes are those of the data)
		assertEquals(snapshot(HarnessFactories.wrap(dataset("rdfs", true)).load(GUERNICA + option("validate", "true"))), snapshot(onByTheData));
	}

	/** The option follows the data: deleted, the configuration holds again. */
	@Test
	void deletingTheValidateOptionRestoresTheConfiguration() {
		Harness h = HarnessFactories.wrap(dataset("rdfs", true)).load(GUERNICA + option("validate", "false"));
		h.expectRoot(DELUSIONAL, false);
		h.update("DELETE WHERE { ?option dec:validate false }");
		h.expectRoot(DELUSIONAL, true);
	}

	/** Both options together, each its own way. */
	@Test
	void bothOptionsTogether() {
		Harness h = HarnessFactories.wrap(dataset("none", false)).load(GUERNICA + SAME_AS + option("validate", "true") + option("baseReasoner", "<" + FULL + ">"));
		h.expectRoot(DELUSIONAL, true).expectRoot(SHARED_PROPERTY, true);
	}

	// ---- errors

	/** A value that is not admitted is an error that names the option; nothing is stored, the data of the same update included; the dataset still works. */
	@ParameterizedTest
	@ValueSource(strings = { "<urn:example:NotAReasoner>", "\"RDFS\"", "_:b", "<http://jena.hpl.hp.com/2003/OWLFBRuleReasonerX>" })
	void aReasonerThatIsNotAdmittedIsAnErrorAndStoresNothing(String value) {
		DecDataset d = tdb2("rdfs");
		Harness h = HarnessFactories.wrapTdb2(d);
		RuntimeException error = assertThrows(RuntimeException.class, () -> loadAtomically(h, d, t(":a :p :b") + option("baseReasoner", value)), value);
		assertTrue(messageOf(error).contains("dec:baseReasoner"), "the message names the option: " + messageOf(error));
		assertEquals(List.of(), stored(d), "nothing is stored: " + value);
		h.load(SUBCLASS);
		h.expectRoot(ANIMAL, true);
	}

	/** The message of an unadmitted reasoner lists the admitted ones. */
	@Test
	void theMessageListsTheAdmittedReasoners() {
		DecDataset d = tdb2("rdfs");
		Harness h = HarnessFactories.wrapTdb2(d);
		RuntimeException error = assertThrows(RuntimeException.class, () -> loadAtomically(h, d, option("baseReasoner", "<urn:example:NotAReasoner>")));
		String message = messageOf(error);
		for (String admitted : new String[] { RDFS, MICRO, MINI, FULL, RULES }) {
			assertTrue(message.contains(admitted), "the message lists " + admitted + ": " + message);
		}
	}

	/** A value of dec:validate that is not true or false is an error that names the option; nothing is stored. */
	@ParameterizedTest
	@ValueSource(strings = { "\"maybe\"", "\"yes\"", "<urn:example:true>", "_:b", "2" })
	void aValidateThatIsNotABooleanIsAnErrorAndStoresNothing(String value) {
		DecDataset d = tdb2("rdfs");
		Harness h = HarnessFactories.wrapTdb2(d);
		RuntimeException error = assertThrows(RuntimeException.class, () -> loadAtomically(h, d, t(":a :p :b") + option("validate", value)), value);
		assertTrue(messageOf(error).contains("dec:validate"), "the message names the option: " + messageOf(error));
		assertEquals(List.of(), stored(d), "nothing is stored: " + value);
	}

	/** Two reasoners that disagree, in one update or in two, are a conflict; the second statement is not stored. */
	@Test
	void twoDifferentReasonersAreAConflict() {
		DecDataset d = tdb2("rdfs");
		Harness h = HarnessFactories.wrapTdb2(d);
		RuntimeException inOne = assertThrows(RuntimeException.class,
			() -> loadAtomically(h, d, option("baseReasoner", "<" + RDFS + ">") + option("baseReasoner", "<" + FULL + ">")));
		assertTrue(messageOf(inOne).contains("conflicting dec:baseReasoner"), messageOf(inOne));
		assertEquals(List.of(), stored(d), "nothing of the first update is stored");
		h.load(option("baseReasoner", "<" + RDFS + ">"));
		List<String> before = stored(d);
		RuntimeException inTwo = assertThrows(RuntimeException.class, () -> loadAtomically(h, d, t(":a :p :b") + option("baseReasoner", "<" + FULL + ">")));
		assertTrue(messageOf(inTwo).contains("conflicting dec:baseReasoner"), messageOf(inTwo));
		assertEquals(before, stored(d), "the second update stores nothing");
		// the same value again is no conflict
		h.load(option("baseReasoner", "<" + RDFS + ">"));
	}

	/** Two validations that disagree are a conflict, like two reasoners. */
	@Test
	void trueAndFalseAreAConflict() {
		DecDataset d = tdb2("rdfs");
		Harness h = HarnessFactories.wrapTdb2(d);
		RuntimeException inOne = assertThrows(RuntimeException.class, () -> loadAtomically(h, d, option("validate", "true") + option("validate", "false")));
		assertTrue(messageOf(inOne).contains("conflicting dec:validate"), messageOf(inOne));
		assertEquals(List.of(), stored(d));
		h.load(option("validate", "true"));
		RuntimeException inTwo = assertThrows(RuntimeException.class, () -> loadAtomically(h, d, option("validate", "false")));
		assertTrue(messageOf(inTwo).contains("conflicting dec:validate"), messageOf(inTwo));
		assertEquals(1, stored(d).size(), "only the first statement is stored");
	}

	/**
	 * The in-memory storage of the local instance is transactional like TDB2: an update that fails inside the
	 * write transaction Fuseki gives it, aborted, stores nothing of its earlier statements either. The same cases as above,
	 * in memory; {@code AtomicUpdatesTest} has the requests of several operations.
	 */
	@Test
	void inMemoryTheUpdateThatFailsStoresNothing() {
		DecDataset d = dataset("rdfs", true);
		Harness h = HarnessFactories.wrap(d);
		assertThrows(RuntimeException.class, () -> loadAtomically(h, d, t(":a :p :b") + option("baseReasoner", "<urn:example:NotAReasoner>")));
		assertEquals(List.of(), stored(d));
		assertThrows(RuntimeException.class, () -> loadAtomically(h, d, t(":a :p :b") + option("baseReasoner", "<" + RDFS + ">") + option("baseReasoner", "<" + FULL + ">")));
		assertEquals(List.of(), stored(d), "of two conflicting statements none is stored, nor the data before them");
		assertThrows(RuntimeException.class, () -> loadAtomically(h, d, t(":a :p :b") + option("validate", "\"maybe\"")));
		assertEquals(List.of(), stored(d));
		h.load(t(":z :p :q"));
		assertThrows(RuntimeException.class, () -> loadAtomically(h, d, t(":a :p :b") + option("validate", "\"maybe\"")));
		assertEquals(1, stored(d).size(), "what was stored before is untouched");
		h.clearAll();
		assertEquals(List.of(), stored(d), "CLEAR ALL empties the storage");
		h.load(SUBCLASS).expectRoot(ANIMAL, true);
	}

	/**
	 * Options already in the storage (written before this dataset was opened over it, so that nothing checked them) are
	 * checked again by every evaluation: a value that is not admitted, or a conflict, is an error of the query with the
	 * same messages, and nothing is changed.
	 */
	@Test
	void everyEvaluationChecksTheOptionsAgain() {
		java.nio.file.Path directory = Harness.tempDirectory("options", "tdb2-");
		org.apache.jena.query.Dataset raw = TDB2Factory.connectDataset(directory.toString());
		raw.begin(ReadWrite.WRITE);
		try {
			raw.asDatasetGraph().add(Quad.defaultGraphIRI, NodeFactory.createBlankNode("o1"), NodeFactory.createURI("http://w3id.org/conjectures/baseReasoner"),
				NodeFactory.createURI("urn:example:NotAReasoner"));
			raw.asDatasetGraph().add(Quad.defaultGraphIRI, NodeFactory.createURI("urn:example:a"), NodeFactory.createURI("urn:example:p"),
				NodeFactory.createURI("urn:example:b"));
			raw.commit();
		} finally {
			raw.end();
		}
		DecDataset d = new DecDataset(directory.toString(), true, false, 60000, reasoner("rdfs"), "0");
		Harness h = HarnessFactories.wrapTdb2(d);
		RuntimeException error = assertThrows(RuntimeException.class, () -> h.ask("ASK { ?s ?p ?o }"));
		assertTrue(messageOf(error).contains("dec:baseReasoner"), messageOf(error));
		// the same through a conflict of two admitted values
		raw.begin(ReadWrite.WRITE);
		try {
			DatasetGraph storage = raw.asDatasetGraph();
			storage.delete(Quad.defaultGraphIRI, NodeFactory.createBlankNode("o1"), NodeFactory.createURI("http://w3id.org/conjectures/baseReasoner"), NodeFactory.createURI("urn:example:NotAReasoner"));
			storage.add(Quad.defaultGraphIRI, NodeFactory.createBlankNode("o2"), NodeFactory.createURI("http://w3id.org/conjectures/baseReasoner"), NodeFactory.createURI(RDFS));
			storage.add(Quad.defaultGraphIRI, NodeFactory.createBlankNode("o3"), NodeFactory.createURI("http://w3id.org/conjectures/baseReasoner"), NodeFactory.createURI(FULL));
			raw.commit();
		} finally {
			raw.end();
		}
		RuntimeException conflict = assertThrows(RuntimeException.class, () -> h.ask("ASK { ?s ?p ?o }"));
		assertTrue(messageOf(conflict).contains("conflicting dec:baseReasoner"), messageOf(conflict));
		// once the data are right again, the dataset answers
		raw.begin(ReadWrite.WRITE);
		try {
			raw.asDatasetGraph().delete(Quad.defaultGraphIRI, NodeFactory.createBlankNode("o3"), NodeFactory.createURI("http://w3id.org/conjectures/baseReasoner"), NodeFactory.createURI(FULL));
			raw.commit();
		} finally {
			raw.end();
		}
		assertTrue(h.ask("ASK { :a :p :b }"));
	}

	/** An option is a dec: statement: the data call dec: and the version triples are in the answer. */
	@Test
	void anOptionCallsDec() {
		DecDataset d = dataset("rdfs", true);
		Harness h = HarnessFactories.wrap(d).load(t(":a :p :b") + option("validate", "true"));
		assertTrue(h.ask("ASK { ?s dec:buildVersion ?v }"));
		assertFalse(HarnessFactories.wrap(dataset("rdfs", true)).load(t(":a :p :b")).ask("ASK { ?s dec:buildVersion ?v }"));
	}
}
