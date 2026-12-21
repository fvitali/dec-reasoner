/*
 * SPDX-License-Identifier: MIT
 * MeasureObservations.java - the seeded cases of the evaluation of the 1.0, asked of the 2.0 and compared with the expected outcome.
 */
package org.w3id.conjectures;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.ReadWrite;

/**
 * The seeded cases of {@code docs/paper/evaluation-dec-1.0} ({@code data/expected-e06-t005f.tsv} and the ASK queries of {@code queries/observation}), as the fifth measure of the 1.0
 * used them. A case of kind T1 is observed with two queries (in its world, and in the reality), the others with one. The expected outcome of a case depends on the base
 * reasoner: "found" ("trovato" in the source tables) means the observed fact or disagreement is there; for T1 the reality has it too when the text says "and also in the reality". The verdict is the one of the 1.0
 * ({@code observe.py}): found as expected, and for T1 in the reality as expected. A case that should not be found and is found counts as found without reason ("s"), one that should
 * be found and is not as missed ("m"). State: the cases, read once.
 */
final class MeasureObservations {
	/**
	 * One seeded case.
	 *
	 * @param id the case, {@code F01}...
	 * @param kind {@code T1} to {@code T4}
	 * @param presentIn the sizes the case exists in ({@code 1250}, {@code 2500}, {@code 5000}, {@code 10k})
	 * @param expected the expected text for each reasoner ({@code rdfs}, {@code micro}, {@code mini}, {@code full})
	 * @param queries the ASK queries by role: {@code world} and {@code reality} for T1, {@code x} for the others
	 */
	record Case(String id, String kind, List<String> presentIn, Map<String, String> expected, Map<String, String> queries) {
	}

	/**
	 * What a run found for one kind of case.
	 *
	 * @param found cases found as expected (including those expected not to be found and not found)
	 * @param expectedFound cases that should be found
	 * @param missed cases that should be found and are not
	 * @param without cases found that should not be
	 * @param agree cases with the expected outcome
	 * @param total cases asked
	 */
	record Tally(int found, int expectedFound, int missed, int without, int agree, int total) {
	}

	/** The reasoner of the engine "RDFS + SHACL + sameAs": its expected outcomes are in {@code data/expected-rdfs-shacl-sameas.tsv}, not in the columns of the file of the 1.0. */
	static final String RDFSX = "rdfsx";
	/** The key of the tally of the cases that engine can judge (the compatible ones, {@code data/compatibilita-rdfs-shacl.tsv}). */
	static final String COMPATIBLE = "COMPAT";

	private final List<Case> cases = new ArrayList<>();
	private final java.util.Set<String> compatible = new java.util.HashSet<>();

	/**
	 * Reads the cases.
	 *
	 * @param data the folder {@code data} of {@code docs/paper/evaluation-dec-1.0}
	 * @throws IOException if a file cannot be read
	 */
	MeasureObservations(Path data) throws IOException {
		Path queries = data.resolveSibling("queries").resolve("observation");
		List<String> lines = Files.readAllLines(data.resolve("expected-e06-t005f.tsv"));
		List<String> header = List.of(lines.get(0).split("\t", -1));
		for (String line : lines.subList(1, lines.size())) {
			if (line.isBlank()) {
				continue;
			}
			String[] f = line.split("\t", -1);
			String id = f[header.indexOf("id")];
			String kind = f[header.indexOf("tipo")];
			List<String> sizes = new ArrayList<>();
			for (String size : List.of("1250", "2500", "5000", "10k")) {
				if (header.contains("in_" + size) && f[header.indexOf("in_" + size)].equals("si")) {
					sizes.add(size);
				}
			}
			Map<String, String> expected = new LinkedHashMap<>();
			for (String reasoner : List.of("rdfs", "micro", "mini", "full")) {
				expected.put(reasoner, f[header.indexOf(reasoner)]);
			}
			Map<String, String> asks = new LinkedHashMap<>();
			if (kind.equals("T1")) {
				asks.put("world", query(queries.resolve(id + "-T1-world.rq")));
				asks.put("reality", query(queries.resolve(id + "-T1-reality.rq")));
			} else {
				asks.put("x", query(queries.resolve(id + "-" + kind + ".rq")));
			}
			cases.add(new Case(id, kind, sizes, expected, asks));
		}
		Path own = data.resolve("expected-rdfs-shacl-sameas.tsv");
		if (Files.exists(own)) {
			Map<String, String[]> byId = new LinkedHashMap<>();
			for (String line : Files.readAllLines(own).subList(1, Files.readAllLines(own).size())) {
				if (!line.isBlank()) {
					String[] f = line.split("\t", -1);
					byId.put(f[0], f);
				}
			}
			for (Case c : cases) {
				String[] f = byId.get(c.id());
				c.expected().put(RDFSX, f[2]);
				if (f[1].equals("si")) {
					compatible.add(c.id());
				}
			}
		}
	}

	/** The query of a file without its comment lines. */
	private static String query(Path file) throws IOException {
		StringBuilder text = new StringBuilder();
		for (String line : Files.readAllLines(file)) {
			if (!line.startsWith("#")) {
				text.append(line).append('\n');
			}
		}
		return text.toString();
	}

	/**
	 * Asks the queries of the cases of a size of a dataset whose evaluation is done.
	 *
	 * @param dataset the dataset
	 * @param size the size, {@code 2500}, {@code 5000} or {@code 10k}
	 * @return the answer of every query, by {@code id/role}
	 */
	Map<String, Boolean> ask(DecDataset dataset, String size) {
		Map<String, Boolean> answers = new LinkedHashMap<>();
		dataset.begin(ReadWrite.READ);
		try {
			for (Case c : cases) {
				if (!c.presentIn().contains(size)) {
					continue;
				}
				for (Map.Entry<String, String> q : c.queries().entrySet()) {
					try (QueryExecution execution = QueryExecutionFactory.create(q.getValue(), DatasetFactory.wrap(dataset))) {
						answers.put(c.id() + "/" + q.getKey(), execution.execAsk());
					} catch (RuntimeException e) {
						answers.put(c.id() + "/" + q.getKey(), Boolean.FALSE);
					}
				}
			}
		} finally {
			dataset.end();
		}
		return answers;
	}

	/**
	 * The verdicts of a run, by kind of case.
	 *
	 * @param answers what {@link #ask} gave
	 * @param reasoner the base reasoner
	 * @return the tally of each kind, {@code T1} to {@code T4}
	 */
	Map<String, Tally> tally(Map<String, Boolean> answers, String reasoner) {
		Map<String, int[]> counts = new LinkedHashMap<>();
		for (String kind : List.of("T1", "T2", "T3", "T4")) {
			counts.put(kind, new int[6]);
		}
		int[] ofCompatible = new int[6];
		for (Case c : cases) {
			if (!answers.containsKey(c.id() + "/" + (c.kind().equals("T1") ? "world" : "x"))) {
				continue;
			}
			String text = c.expected().get(reasoner);
			boolean expectFound = text.startsWith("trovato");
			boolean got = answers.get(c.id() + "/" + (c.kind().equals("T1") ? "world" : "x"));
			boolean agree = got == expectFound;
			if (c.kind().equals("T1") && expectFound) {
				agree &= answers.get(c.id() + "/reality") == text.contains("e anche nella realta");
			}
			int[] verdict = {got && expectFound ? 1 : 0, expectFound ? 1 : 0, expectFound && !got ? 1 : 0, !expectFound && got ? 1 : 0, agree ? 1 : 0, 1};
			for (int i = 0; i < 6; i++) {
				counts.get(c.kind())[i] += verdict[i];
				ofCompatible[i] += compatible.contains(c.id()) ? verdict[i] : 0;
			}
		}
		Map<String, Tally> out = new LinkedHashMap<>();
		counts.forEach((kind, n) -> out.put(kind, new Tally(n[0], n[1], n[2], n[3], n[4], n[5])));
		if (reasoner.equals(RDFSX)) {
			out.put(COMPATIBLE, new Tally(ofCompatible[0], ofCompatible[1], ofCompatible[2], ofCompatible[3], ofCompatible[4], ofCompatible[5]));
		}
		return out;
	}
}
