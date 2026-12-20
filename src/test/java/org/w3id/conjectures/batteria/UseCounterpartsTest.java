/*
 * SPDX-License-Identifier: MIT
 * UseCounterpartsTest.java - dec:useCounterparts: configuration, option in the data, validation, propagation.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Map;
import java.util.Set;

import org.apache.jena.assembler.Assembler;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.assembler.Mode;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3id.conjectures.DecDataset;
import org.w3id.conjectures.DecDatasetAssembler;

/**
 * Decision of the user of 2026-11-27 (E04): the parameter {@code dec:useCounterparts}, with the values {@code auto},
 * {@code true} and {@code false}, is optional (absent it is {@code auto}), is read from the configuration like the other options
 * and can be changed in the data with {@code [] dec:useCounterparts false}; a value that is not admitted keeps the dataset from
 * opening, or the update from being applied, with no silent fallback. What each value does to the identity of the individuals is in
 * {@link IdentityOfIndividualsTest}; here none is ever an error, and data without an identity that crosses the contexts
 * answer in the same way with every value. Plain tests through the assembler and SPARQL.
 */
class UseCounterpartsTest {
	private static final String NS = "http://w3id.org/conjectures/";

	/** A dataset built as Fuseki builds it, with the value of the parameter as a plain literal, or without it when null. */
	private static DecDataset configured(Object value) {
		Model config = ModelFactory.createDefaultModel();
		Resource root = config.createResource("urn:example:dataset");
		root.addProperty(config.createProperty(NS + "baseReasoner"), "http://jena.hpl.hp.com/2003/RDFSExptRuleReasoner");
		if (value instanceof Boolean flag) {
			root.addLiteral(config.createProperty(NS + "useCounterparts"), flag);
		} else if (value instanceof RDFNode node) {
			root.addProperty(config.createProperty(NS + "useCounterparts"), node);
		} else if (value != null) {
			root.addProperty(config.createProperty(NS + "useCounterparts"), value.toString());
		}
		Dataset dataset = (Dataset) new DecDatasetAssembler().open(Assembler.general, root, Mode.DEFAULT);
		return (DecDataset) dataset.asDatasetGraph();
	}

	/** What applies to the data now. */
	private static String effective(DecDataset d) {
		d.begin(ReadWrite.READ);
		try {
			return d.getUseCounterparts();
		} finally {
			d.end();
		}
	}

	// ---- the configuration

	@Test
	void withoutTheParameterItIsAuto() {
		assertEquals("auto", effective(configured(null)));
	}

	@ParameterizedTest
	@ValueSource(strings = { "auto", "true", "false" })
	void theConfigurationGivesTheValue(String value) {
		assertEquals(value, effective(configured(value)));
	}

	@Test
	void aBooleanLiteralIsAdmitted() {
		assertEquals("true", effective(configured(Boolean.TRUE)));
		assertEquals("false", effective(configured(Boolean.FALSE)));
	}

	/** A value that is not admitted does not open the dataset: no fallback to auto. */
	@ParameterizedTest
	@ValueSource(strings = { "maybe", "", "TRUE", "yes", "1" })
	void aValueNotAdmittedDoesNotOpen(String value) {
		RuntimeException error = assertThrows(RuntimeException.class, () -> configured(value), value);
		assertTrue(messageOf(error).contains("dec:useCounterparts"), messageOf(error));
	}

	/** Only a simple literal or an xsd:boolean is admitted: the same text with another datatype or a language tag is not. */
	@Test
	void aLiteralOfAnotherDatatypeOrWithALanguageIsNotAdmitted() {
		Model model = ModelFactory.createDefaultModel();
		for (RDFNode value : new RDFNode[] { model.createTypedLiteral("true", XSDDatatype.XSDinteger), model.createLiteral("true", "en"),
			model.createTypedLiteral("false", XSDDatatype.XSDtoken), model.createTypedLiteral("auto", XSDDatatype.XSDboolean) }) {
			RuntimeException error = assertThrows(RuntimeException.class, () -> configured(value), value.toString());
			assertTrue(messageOf(error).contains("dec:useCounterparts"), messageOf(error));
		}
	}

	/** More than one value for an option is an ambiguous configuration: the dataset does not open and the message names the option. */
	@ParameterizedTest
	@ValueSource(strings = { "useCounterparts \"true\", \"false\"", "useCounterparts \"true\", true", "baseReasoner \"http://jena.hpl.hp.com/2003/RDFSExptRuleReasoner\", \"http://jena.hpl.hp.com/2003/OWLFBRuleReasoner\"",
		"rulesFile \"a.rules\", \"b.rules\"", "shapesFile \"a.ttl\", \"b.ttl\"", "defaultGraphType dec:epistemicWorld, dec:doxasticWorld", "validate true, false",
		"queryTimeout 10, 20", "location \"a\", \"b\"", "useTDB2 true, false", "unionDefaultGraph true, false", "loggingLevels \"1\", \"2\"" })
	void moreThanOneValueOfAnOptionDoesNotOpen(String option) {
		String name = option.substring(0, option.indexOf(' '));
		String configuration = "@prefix dec: <" + NS + "> .\n<urn:example:dataset> dec:" + option.replaceAll(", ", " ; dec:" + name + " ") + " .\n";
		Model model = ModelFactory.createDefaultModel();
		model.read(new java.io.StringReader(configuration), null, "TTL");
		RuntimeException error = assertThrows(RuntimeException.class,
			() -> new DecDatasetAssembler().open(Assembler.general, model.getResource("urn:example:dataset"), Mode.DEFAULT), option);
		assertTrue(messageOf(error).contains("dec:" + name) && messageOf(error).contains("conflicting"), messageOf(error));
	}

	@Test
	void anIriIsNotAdmitted() {
		assertThrows(RuntimeException.class, () -> configured(ModelFactory.createDefaultModel().createResource("urn:example:auto")));
	}

	/** The configuration we ship says true explicitly. */
	@Test
	void theShippedConfigurationSaysTrue() throws Exception {
		String config = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/config.ttl"));
		assertTrue(config.contains("dec:useCounterparts \"true\""), "config.ttl must write dec:useCounterparts true");
	}

	// ---- the option in the data

	@Test
	void theDataOverrideTheConfiguration() {
		DecDataset d = configured("true");
		Harness h = HarnessFactories.wrap(d);
		h.load(t("[] dec:useCounterparts false"));
		assertEquals("false", effective(d));
		h.update("DELETE WHERE { ?s <" + NS + "useCounterparts> ?o }");
		assertEquals("true", effective(d), "taken away, the configuration holds again");
	}

	@Test
	void theDataOverrideTheDefault() {
		DecDataset d = configured(null);
		HarnessFactories.wrap(d).load(t("[] dec:useCounterparts true"));
		assertEquals("true", effective(d));
	}

	/** A value not admitted in the data refuses the update; the same value twice, or a different one, as for the other options. */
	@ParameterizedTest
	@ValueSource(strings = { "\"maybe\"", "<urn:example:x>", "\"\"", "\"yes\"", "\"true\"^^<http://www.w3.org/2001/XMLSchema#integer>", "\"true\"@en",
		"\"auto\"^^<http://www.w3.org/2001/XMLSchema#boolean>" })
	void aValueNotAdmittedInTheDataRefusesTheUpdate(String value) {
		DecDataset d = configured("true");
		Harness h = HarnessFactories.wrap(d);
		RuntimeException error = assertThrows(RuntimeException.class, () -> h.load(t(":a :p :b") + t("[] dec:useCounterparts " + value)), value);
		assertTrue(messageOf(error).contains("dec:useCounterparts"), messageOf(error));
		assertEquals("true", effective(d), "no ripiego silenzioso, the configuration is untouched");
	}

	@Test
	void twoDifferentValuesAreAConflict() {
		DecDataset d = configured("auto");
		Harness h = HarnessFactories.wrap(d).load(t("[] dec:useCounterparts false"));
		RuntimeException error = assertThrows(RuntimeException.class, () -> h.load(t("[] dec:useCounterparts true")));
		assertTrue(messageOf(error).contains("conflicting dec:useCounterparts"), messageOf(error));
		assertEquals("false", effective(d));
	}

	// ---- data with no identity between the contexts answer in the same way with every value

	private static final String NESTED = GOV + t(":Alice :believes :g") + world(":g", t(":Superman owl:sameAs :ClarkKent"), t(":Superman :flies :yes"),
		t(":Lois :believes :h")) + world(":h", t(":h1 :p :q"));

	private static Map<String, Set<String>> answers(Object configuredValue, boolean inData) {
		DecDataset d = configured(configuredValue);
		Harness h = HarnessFactories.wrap(d).load(NESTED + (inData ? t("[] dec:useCounterparts \"" + configuredValue + "\"") : ""));
		Map<String, Set<String>> masked = new java.util.TreeMap<>();
		h.snapshot().forEach((graph, triples) -> {
			Set<String> rows = new java.util.TreeSet<>();
			triples.forEach(row -> rows.add(row.replaceAll("_:[0-9a-fA-F-]{20,}", "_:option")));
			masked.put(graph, rows);
		});
		return masked;
	}

	/** The identity of NESTED is inside one world, which no value changes: auto, true and false answer the same, and never fail. */
	@ParameterizedTest
	@ValueSource(strings = { "auto", "false" })
	void withoutAnIdentityBetweenContextsEveryValueAnswersAsTrue(String value) {
		Map<String, Set<String>> asTrue = answers("true", false);
		Map<String, Set<String>> viaConfig = answers(value, false);
		// the option written in the data is one more statement of the default graph: the rest is identical
		Map<String, Set<String>> viaData = answers(value, true);
		for (Map.Entry<String, Set<String>> graph : asTrue.entrySet()) {
			Set<String> expected = graph.getValue();
			assertEquals(expected, viaConfig.get(graph.getKey()), graph.getKey());
			Set<String> actual = new java.util.TreeSet<>(viaData.get(graph.getKey()));
			actual.removeIf(row -> row.contains("useCounterparts"));
			assertEquals(expected, actual, graph.getKey());
		}
		assertEquals(asTrue.keySet(), viaConfig.keySet());
	}

	private static String messageOf(Throwable error) {
		StringBuilder text = new StringBuilder();
		for (Throwable e = error; e != null; e = e.getCause()) {
			text.append(e.getMessage()).append(" | ");
		}
		return text.toString();
	}
}
