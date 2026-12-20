/*
 * SPDX-License-Identifier: MIT
 * IdentityDiagnosis.java - measurement tool of E08-T129a: what the schema is closed with in the unions of Full C, and what it would cost with fewer identities.
 */
package org.w3id.conjectures;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.InfGraph;
import org.apache.jena.reasoner.ReasonerException;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * A measurement tool, not a test (no {@code Test} in the name, only a {@code main}); it changes no production code. Two modes:
 * <ul>
 * <li>{@code capture <folder> <size> <config>}: runs the first evaluation of the Renaissance dataset with the Full reasoner and writes, in N-Triples, the graph of every closure that
 * {@code SliceLinks.close} asks the backend for (the schema with the identities that the production filter of E08-T076a keeps), one file for each distinct content, with a line in {@code index.tsv}.
 * Set {@code -Ddec.opt.slicing=true -XX:ActiveProcessorCount=8} as the bench does.</li>
 * <li>{@code analyse <folder> ...}: the analysis of the files (see {@link #analyse}).</li>
 * </ul>
 */
final class IdentityDiagnosis {
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String SAME = OWL + "sameAs";
	private static final String DIFFERENT = OWL + "differentFrom";

	private IdentityDiagnosis() {
	}

	/** The backend of the evaluation, which remembers what {@code SliceLinks.close} gives it. */
	static final class Capturing extends OWLFBRuleReasoner {
		final Map<Set<Triple>, Integer> seen = Collections.synchronizedMap(new HashMap<>());
		final List<List<Triple>> distinct = Collections.synchronizedList(new ArrayList<>());
		final AtomicInteger calls = new AtomicInteger();

		Capturing() {
			super(OWLFBRuleReasonerFactory.theInstance());
		}

		@Override
		public InfGraph bind(Graph graph) throws ReasonerException {
			boolean close = StackWalker.getInstance().walk(s -> s.anyMatch(f -> f.getClassName().endsWith("SliceLinks") && f.getMethodName().equals("close")));
			if (close) {
				calls.incrementAndGet();
				List<Triple> copy = graph.find().toList();
				Set<Triple> key = new HashSet<>(copy);
				synchronized (seen) {
					if (seen.putIfAbsent(key, distinct.size()) == null) {
						distinct.add(copy);
					}
				}
			}
			return super.bind(graph);
		}
	}

	public static void main(String[] args) throws Exception {
		org.apache.jena.sys.JenaSystem.init();
		try {
			switch (args[0]) {
				case "capture" -> capture(Path.of(args[1]), args[2], args[3]);
				case "analyse" -> IdentityAnalysis.analyse(Path.of(args[1]), args);
				default -> throw new IllegalArgumentException(args[0]);
			}
		} catch (Throwable t) {
			t.printStackTrace();
			System.exit(1);
		}
		System.exit(0);
	}

	private static void capture(Path out, String size, String config) throws IOException {
		Files.createDirectories(out);
		Path data = Path.of(System.getProperty("measure.data", "evaluation/data"));
		MeasureScenario.Payload payload = MeasureScenario.renaissance(data, size, config, List.of()).payload();
		Capturing backend = new Capturing();
		new DecDataset(null, false, false, 0, backend, "0").close();
		System.gc();
		System.setProperty("dec.eagerWorlds", "true");
		DecDataset dataset = new DecDataset(null, false, false, Integer.getInteger("grid.cap", 600) * 1000, backend, "0");
		long start = System.nanoTime();
		dataset.begin(ReadWrite.WRITE);
		for (Quad quad : payload.quads()) {
			dataset.add(quad);
		}
		dataset.commit();
		dataset.end();
		dataset.begin(ReadWrite.READ);
		Evaluation evaluation;
		try {
			evaluation = dataset.evaluation();
		} finally {
			dataset.end();
		}
		System.out.println("evaluation " + (System.nanoTime() - start) / 1_000_000 + " ms; closures asked " + backend.calls + ", distinct " + backend.distinct.size());
		System.out.println("links " + SliceLinks.snapshot());
		// the identities of the dataset, by graph (for the counts of what the filter drops)
		List<String> graphs = new ArrayList<>();
		Map<String, int[]> ids = new TreeMap<>();
		for (Quad q : payload.quads()) {
			Node p = q.getPredicate();
			if (p.isURI() && (p.getURI().equals(SAME) || p.getURI().equals(DIFFERENT))) {
				ids.computeIfAbsent(q.getGraph().toString(), k -> new int[2])[p.getURI().equals(SAME) ? 0 : 1]++;
			}
		}
		ids.forEach((g, c) -> graphs.add(g + "\tsameAs=" + c[0] + "\tdifferentFrom=" + c[1]));
		Files.write(out.resolve("dataset-identities.tsv"), graphs);
		List<String> index = new ArrayList<>();
		int n = 0;
		for (List<Triple> triples : backend.distinct) {
			String name = String.format("cap-%03d.nt", n++);
			Graph g = GraphFactory.createDefaultGraph();
			triples.forEach(g::add);
			int functors = 0;
			int blanks = 0;
			for (Triple t : triples) {
				if (t.getObject().isLiteral() && t.getObject().getLiteralDatatypeURI() != null && t.getObject().getLiteralDatatypeURI().contains("Functor")) {
					functors++;
				}
				if (t.getSubject().isBlank() || t.getObject().isBlank()) {
					blanks++;
				}
			}
			try (OutputStream os = Files.newOutputStream(out.resolve(name))) {
				RDFDataMgr.write(os, g, Lang.NTRIPLES);
			}
			index.add(name + "\t" + triples.size() + "\tfunctors=" + functors + "\tblankStatements=" + blanks);
		}
		Files.write(out.resolve("index.tsv"), index);
		dataset.close();
		// the whole dataset's predicates and typings, for the analysis (the data side that the closures do not show)
		System.out.println("written " + n + " closures in " + out);
	}
}
