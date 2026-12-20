/*
 * SPDX-License-Identifier: MIT
 * BenchUpdateMeasure.java - time of the first query after each update of the measurement dataset.
 */
package org.w3id.conjectures;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Not a test of correctness: a measurement, run by hand with {@code -Dbench.measure=true} (the other properties are
 * {@code bench.file}, default {@code dec-bench.trig}; {@code bench.updates}, a comma-separated list, default {@code u01…u06}; {@code bench.query},
 * default {@code q01-reality}; {@code bench.prime}, whether the first query is run before the update, default {@code true}; {@code bench.reasoner}, {@code rdfs} for the RDFS reasoner, {@code micro} for OWL Micro, {@code owl} for OWL Full, default none (no rules); {@code bench.noAxioms}, to take the axioms of the schema out of the data first; {@code bench.out}, a file the lines are appended to) and a heap as large as
 * the file needs ({@code -DargLine=-Xmx12g}). For each update it loads the file in a new dataset, answers the query once (the cold
 * evaluation), applies the update, answers the query again and prints the time of that first query after the update with the counters and
 * the time of each phase of its evaluation ({@link EvaluationStats}). Ignored unless the property is set, so the suite does not run it.
 */
@EnabledIfSystemProperty(named = "bench.measure", matches = "true")
class BenchUpdateMeasure {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final Path FOLDER = Path.of("src/test/resources/bench");
	private static final String PREFIXES = "PREFIX : <http://example.org/bench/>\nPREFIX dec: <http://w3id.org/conjectures/>\n";

	@Test
	void measure() throws Exception {
		String file = System.getProperty("bench.file", "dec-bench.trig");
		String query = Files.readString(FOLDER.resolve("queries").resolve(System.getProperty("bench.query", "q01-reality") + ".rq"));
		boolean prime = Boolean.parseBoolean(System.getProperty("bench.prime", "true"));
		java.util.List<String> updates = Arrays.asList(System.getProperty("bench.updates", "u01-add-content-deep,u02-delete-content-deep,u03-add-citation,u04-delete-nested-citation,u05-delete-identity,u06-change-schema").split(","));
		for (String update : updates) {
			DecDataset dataset = new DecDataset(null, false, false, 0, "rdfs".equals(System.getProperty("bench.reasoner")) ? org.apache.jena.reasoner.ReasonerRegistry.getRDFSReasoner() : "micro".equals(System.getProperty("bench.reasoner")) ? new org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory().create(null) : "owl".equals(System.getProperty("bench.reasoner")) ? org.apache.jena.reasoner.ReasonerRegistry.getOWLReasoner() : new FBRuleReasoner(new ArrayList<>()), "0");
			dataset.begin(ReadWrite.WRITE);
			RDFDataMgr.read(dataset, FOLDER.resolve(file).toString());
			if (Boolean.getBoolean("bench.noAxioms")) {
				// without an axiom of the schema the inference cannot derive a citation, and the worlds nobody reads need not be computed
				UpdateExec.dataset(dataset).update(UpdateFactory.create("PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#> PREFIX owl: <http://www.w3.org/2002/07/owl#>\n"
					+ "DELETE { ?s ?p ?o } WHERE { ?s ?p ?o FILTER (STRSTARTS(STR(?p), STR(rdfs:)) && ?p != rdfs:label || STRSTARTS(STR(?p), STR(owl:)) || (?p = <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> && STRSTARTS(STR(?o), STR(owl:)))) } ;\n"
					+ "DELETE { GRAPH ?g { ?s ?p ?o } } WHERE { GRAPH ?g { ?s ?p ?o FILTER (STRSTARTS(STR(?p), STR(rdfs:)) && ?p != rdfs:label || STRSTARTS(STR(?p), STR(owl:)) || (?p = <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> && STRSTARTS(STR(?o), STR(owl:)))) } }")).execute();
			}
			dataset.commit();
			dataset.end();
			if (prime) {
				report(update + " cold: " + ask(dataset, query));
			}
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create(Files.readString(FOLDER.resolve("updates").resolve(update + ".ru")))).execute();
			dataset.commit();
			dataset.end();
			report(update + " after the update: " + profiled(() -> ask(dataset, query)));
			report(update + " after the update, again: " + ask(dataset, query));
		}
	}

	/** Prints a line and, when {@code bench.out} names a file (surefire does not always show the output), appends it there. */
	private static void report(String line) throws java.io.IOException {
		System.out.println("MEASURE " + line);
		String out = System.getProperty("bench.out");
		if (out != null) {
			Files.writeString(Path.of(out), line + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		}
	}

	/** With {@code -Dbench.profile=true}: a sampler of the stack of the measuring thread (inclusive and own time by method), where Java Flight Recorder is not available. */
	private static String profiled(java.util.function.Supplier<String> work) throws InterruptedException {
		if (!Boolean.getBoolean("bench.profile")) {
			return work.get();
		}
		Thread target = Thread.currentThread();
		java.util.Map<String, Integer> inclusive = new java.util.HashMap<>();
		java.util.Map<String, Integer> own = new java.util.HashMap<>();
		int[] samples = { 0 };
		boolean[] running = { true };
		Thread sampler = new Thread(() -> {
			while (running[0]) {
				StackTraceElement[] stack = target.getStackTrace();
				if (stack.length > 0) {
					samples[0]++;
					own.merge(stack[0].getClassName().replaceFirst(".*\\.", "") + "." + stack[0].getMethodName(), 1, Integer::sum);
					java.util.Set<String> seen = new java.util.HashSet<>();
					for (StackTraceElement frame : stack) {
						if (frame.getClassName().startsWith("org.w3id.conjectures.") && seen.add(frame.getClassName() + "." + frame.getMethodName())) {
							inclusive.merge(frame.getClassName().replaceFirst(".*\\.", "") + "." + frame.getMethodName() + ":" + frame.getLineNumber(), 1, Integer::sum);
						}
					}
				}
				try {
					Thread.sleep(10);
				} catch (InterruptedException e) {
					return;
				}
			}
		});
		sampler.start();
		String result = work.get();
		running[0] = false;
		sampler.join();
		StringBuilder text = new StringBuilder(result).append("\nPROFILE ").append(samples[0]).append(" samples; own time:");
		own.entrySet().stream().sorted(java.util.Map.Entry.<String, Integer>comparingByValue().reversed()).limit(25).forEach(e -> text.append("\n  ").append(e.getValue()).append(' ').append(e.getKey()));
		text.append("\nPROFILE inclusive (method:line of the first frame seen):");
		inclusive.entrySet().stream().sorted(java.util.Map.Entry.<String, Integer>comparingByValue().reversed()).limit(45).forEach(e -> text.append("\n  ").append(e.getValue()).append(' ').append(e.getKey()));
		return text.toString();
	}

	private static String ask(DecDataset dataset, String query) {
		long start = System.nanoTime();
		dataset.begin(ReadWrite.READ);
		try (QueryExecution execution = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + query), DatasetFactory.wrap(dataset))) {
			int rows = 0;
			for (var results = execution.execSelect(); results.hasNext(); results.next()) {
				rows++;
			}
			long millis = (System.nanoTime() - start) / 1_000_000;
			return millis + " ms, " + rows + " rows; " + dataset.evaluation().stats();
		} finally {
			dataset.end();
		}
	}
}
