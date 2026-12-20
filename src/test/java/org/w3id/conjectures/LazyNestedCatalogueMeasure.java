/*
 * SPDX-License-Identifier: MIT
 * LazyNestedCatalogueMeasure.java - counters and times of the synthetic catalogue with the levels of the conjectures made when asked for and made at once (runs only with -Ddec.catalogue=<trig>).
 */
package org.w3id.conjectures;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Prints one line per configuration: the occurrences of the tree, the visits, the times of the phases and the answer to a query of the default graph. */
@EnabledIfSystemProperty(named = "dec.catalogue", matches = ".+")
class LazyNestedCatalogueMeasure {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	@Test
	void measure() throws Exception {
		String[] data = System.getProperty("dec.catalogue").split(",");
		String reasoner = System.getProperty("dec.reasoner", "rdfs");
		for (String lazy : System.getProperty("dec.lazy", "false,true").split(",")) {
			System.setProperty(LazyLevel.PROPERTY, lazy);
			Reasoner backend = "mini".equals(reasoner) ? ReasonerRegistry.getOWLMiniReasoner() : ReasonerRegistry.getRDFSReasoner();
			DecDataset dataset = new DecDataset(null, false, false, 1_800_000, backend, "0");
			try {
				DatasetGraph parsed = DatasetGraphFactory.create();
				for (String file : data) {
					RDFParser.create().source(Path.of(file)).lang(Lang.TRIG).parse(parsed);
				}
				dataset.begin(ReadWrite.WRITE);
				parsed.find().forEachRemaining(dataset::add);
				dataset.commit();
				dataset.end();
				dataset.begin(ReadWrite.READ);
				try {
					long start = System.nanoTime();
					Evaluation evaluation = dataset.evaluation();
					long evaluated = (System.nanoTime() - start) / 1_000_000;
					long size = evaluation.defaultView().size();
					Runtime runtime = Runtime.getRuntime();
					System.out.println("MEASURE lazy=" + lazy + " reasoner=" + reasoner + " evaluation_ms=" + evaluated + " occurrences=" + evaluation.stats().occurrences() + " default_triples=" + size
						+ " heap_mb=" + (runtime.totalMemory() - runtime.freeMemory()) / 1_000_000 + " " + evaluation.stats());
				} finally {
					dataset.end();
				}
			} finally {
				dataset.close();
				System.clearProperty(LazyLevel.PROPERTY);
			}
		}
	}
}
