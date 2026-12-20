/*
 * SPDX-License-Identifier: MIT
 * DiagnosticsTest.java - the diagnostics option of the dataset: read from the configuration, and the lines it writes.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.apache.jena.assembler.Assembler;
import org.apache.jena.assembler.Mode;
import org.apache.jena.query.Dataset;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.DecDataset;
import org.w3id.conjectures.DecDatasetAssembler;

/**
 * {@code dec:diagnostics} is off unless the configuration turns it on, and then every evaluation writes its lines to the log, with a
 * summary when a threshold is passed. Thresholds without the option, or negative, are a configuration error: the dataset does not open.
 */
class DiagnosticsTest {
	private static final String DEC = "http://w3id.org/conjectures/";
	private static final String DATA = GOV + t(":Alice :knows :W") + world(":W", t(":w :p :o"), t(":Carla :believes << :x a :Cane >>"));

	private static Resource configuration(Model config) {
		Resource root = config.createResource("urn:example:dataset");
		root.addProperty(config.createProperty(DEC + "baseReasoner"), "http://jena.hpl.hp.com/2003/RDFSExptRuleReasoner");
		return root;
	}

	/** Opens a dataset from the configuration, loads the data and returns what the evaluation wrote to the console. */
	private static String logOf(Model config, Resource root) {
		PrintStream old = System.out;
		ByteArrayOutputStream captured = new ByteArrayOutputStream();
		System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
		try {
			Dataset dataset = (Dataset) new DecDatasetAssembler().open(Assembler.general, root, Mode.DEFAULT);
			Harness h = HarnessFactories.wrap((DecDataset) dataset.asDatasetGraph()).load(DATA);
			h.rows("SELECT DISTINCT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }");
		} finally {
			System.setOut(old);
		}
		return captured.toString(StandardCharsets.UTF_8);
	}

	@Test
	void offByDefaultItWritesNothing() {
		Model config = ModelFactory.createDefaultModel();
		assertFalse(logOf(config, configuration(config)).contains("DIAGNOSTICS"));
	}

	@Test
	void onItWritesStepsPassesAndSummary() {
		Model config = ModelFactory.createDefaultModel();
		Resource root = configuration(config);
		root.addLiteral(config.createProperty(DEC + "diagnostics"), true);
		String log = logOf(config, root);
		assertTrue(log.contains("DIAGNOSTICS evaluation starts"), log);
		assertTrue(log.contains("DIAGNOSTICS step worlds:") && log.contains("DIAGNOSTICS step permeation:"), log);
		assertTrue(log.contains("DIAGNOSTICS pass 1") && log.contains("counterparts by type"), log);
		assertTrue(log.contains("closures of the backend") && log.contains("copies of a context"), log);
		assertTrue(log.contains("largest occurrence") && log.contains("citation chain"), log);
		assertFalse(log.contains("threshold of"), "no threshold passed: " + log);
	}

	@Test
	void aThresholdPassedWritesTheStateOnce() {
		Model config = ModelFactory.createDefaultModel();
		Resource root = configuration(config);
		root.addLiteral(config.createProperty(DEC + "diagnostics"), true);
		root.addLiteral(config.createProperty(DEC + "diagnosticsMemoryMegabytes"), 1L);
		String log = logOf(config, root);
		assertTrue(log.contains("memory threshold of 1 MB exceeded"), log);
		assertTrue(log.indexOf("exceeded") == log.lastIndexOf("exceeded"), "once: " + log);
	}

	@Test
	void thresholdsWithoutTheOptionOrNegativeDoNotOpen() {
		Model config = ModelFactory.createDefaultModel();
		Resource root = configuration(config);
		root.addLiteral(config.createProperty(DEC + "diagnosticsMilliseconds"), 100L);
		assertThrows(RuntimeException.class, () -> new DecDatasetAssembler().open(Assembler.general, root, Mode.DEFAULT));
		Model other = ModelFactory.createDefaultModel();
		Resource negative = configuration(other);
		negative.addLiteral(other.createProperty(DEC + "diagnostics"), true);
		negative.addLiteral(other.createProperty(DEC + "diagnosticsMemoryMegabytes"), -5L);
		assertThrows(RuntimeException.class, () -> new DecDatasetAssembler().open(Assembler.general, negative, Mode.DEFAULT));
	}
}
