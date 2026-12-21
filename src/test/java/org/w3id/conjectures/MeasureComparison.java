/*
 * SPDX-License-Identifier: MIT
 * MeasureComparison.java - the paintings of the 2.0 next to the 1.0, whole and cut by hand, and the seeded cases found.
 */
package org.w3id.conjectures;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Two sections of the report, in the terms of the fifth measure of the 1.0: for every size, reasoner and variant (A inference only,
 * B with {@code closedFor}, C with also {@code checkInconsistencies}) the time of the 2.0 on the whole dataset beside the load time of the 1.0 on the whole dataset (its Table 1)
 * and on the slices cut by hand (its Table 2); and the seeded cases found against those expected, by kind. The figures of the 1.0 are read from that file as they are written there
 * ("over 2 min", "yesterday, dataset without a declaration of establishes"), and are left out when the file is not found. The load of the 1.0 holds the permeation, the inference and the
 * controls, as the evaluation of the 2.0 does, so the two are the time before the first answer. State: none.
 */
final class MeasureComparison {
	/** The sizes of the tables of the 1.0, which are the columns of its tables. */
	private static final List<String> SIZES = List.of("2500", "5000", "10k");
	/** The sizes of the 2.0 in the order of size: 1250 has no column in the 1.0. */
	private static final List<String> ALL_SIZES = List.of("1250", "2500", "5000", "10k");
	private static final Map<String, String> NAMES = Map.of("rdfs", "RDFS", "micro", "OWL Micro", "mini", "OWL Mini", "full", "OWL Full");

	private MeasureComparison() {
	}

	/**
	 * The loading times of one of the tables of the 1.0.
	 *
	 * @param file {@code misure-1.0.md}
	 * @param title the heading of the table
	 * @return the text of the cell, by {@code motore|variante|size}; empty when the file is missing
	 */
	private static Map<String, String> table(Path file, String title) {
		Map<String, String> cells = new HashMap<>();
		if (!Files.exists(file)) {
			return cells;
		}
		try {
			boolean inside = false;
			for (String line : Files.readAllLines(file)) {
				if (line.startsWith("## ")) {
					inside = line.startsWith(title);
				}
				if (inside && line.startsWith("|") && line.contains("| caricamento (s) |")) {
					String[] f = line.split("\\|");
					for (int i = 0; i < SIZES.size(); i++) {
						cells.put(f[1].trim() + "|" + f[2].trim() + "|" + SIZES.get(i), f[4 + i].trim());
					}
				}
			}
		} catch (IOException e) {
			throw new IllegalStateException("cannot read " + file + ": " + e.getMessage(), e);
		}
		return cells;
	}

	/** What the 2.0 gave in one cell, in the words of the 1.0 tables. */
	private static String cell(MeasureResult r) {
		if (r == null) {
			return "non misurata";
		}
		if (r.hasTimes()) {
			return String.format("%.2f", r.median(MeasureRunner.Sample::wallMillis) / 1000.0) + (r.timed.size() > 1 ? " (mediana di " + r.timed.size() + ")" : "");
		}
		String note = r.note == null ? "" : r.note;
		if (note.startsWith("over the cap of ")) {
			int seconds = Integer.parseInt(note.substring("over the cap of ".length()).split(" ")[0]);
			String limit = seconds % 60 == 0 ? seconds / 60 + " min" : seconds + " s";
			return "oltre " + limit + (note.contains("extrapolated") ? " (estrapolato dalla taglia prima)" : "");
		}
		return "non misurata (" + (note.startsWith("skipped: a smaller") ? "la taglia prima non ha finito" : "tempo del banco") + ")";
	}

	/** The sizes of the 1.0 tables, and 1250 when something was measured in it. */
	private static List<String> sizesIn(List<MeasureResult> results) {
		return ALL_SIZES.stream().filter(size -> SIZES.contains(size) || results.stream().anyMatch(r -> size.equals(r.size))).toList();
	}

	private static MeasureResult find(List<MeasureResult> results, String size, String config, String reasoner) {
		return results.stream().filter(r -> reasoner.equals(r.reasoner) && size.equals(r.size) && r.scenario.name().endsWith("/" + config)).findFirst().orElse(null);
	}

	/**
	 * The time of the 2.0 beside the two tables of the 1.0.
	 *
	 * @param results what was measured
	 * @param misure10 the file {@code misure-1.0.md}
	 * @return the Markdown table
	 */
	static String times(List<MeasureResult> results, Path misure10) {
		Map<String, String> whole = table(misure10, "## Tabella 1");
		Map<String, String> sliced = table(misure10, "## Tabella 2");
		StringBuilder t = new StringBuilder("| motore | variante | taglia | 2.0 intera (s) | 1.0 intera, Tabella 1 (s) | 1.0 a tagli a mano, Tabella 2 (s) |\n|---|---|---|---|---|---|\n");
		for (String reasoner : List.of("rdfs", "micro", "mini", "full")) {
			for (String config : List.of("A", "B", "C")) {
				for (String size : sizesIn(results)) {
					String key = NAMES.get(reasoner) + "|" + config + "|" + size;
					t.append("| ").append(NAMES.get(reasoner)).append(" | ").append(config).append(" | ").append(size).append(" | ").append(cell(find(results, size, config, reasoner)))
						.append(" | ").append(whole.getOrDefault(key, "-")).append(" | ").append(sliced.getOrDefault(key, "-")).append(" |\n");
				}
			}
		}
		return t.toString();
	}

	/**
	 * The seeded cases found, by kind, for every cell of the 2.0 that ended.
	 *
	 * @param results what was measured
	 * @param observations the seeded cases
	 * @return the Markdown table
	 */
	static String correctness(List<MeasureResult> results, MeasureObservations observations) {
		StringBuilder t = new StringBuilder("| motore | variante | taglia | T1 trov/att (m, s) | T2 | T3 | T4 | casi in accordo |\n|---|---|---|---|---|---|---|---|\n");
		for (String reasoner : List.of("rdfs", "micro", "mini", "full")) {
			for (String config : List.of("A", "B", "C")) {
				for (String size : sizesIn(results)) {
					MeasureResult r = find(results, size, config, reasoner);
					if (r == null || r.answers == null) {
						continue;
					}
					Map<String, MeasureObservations.Tally> tally = observations.tally(r.answers, reasoner);
					int agree = 0;
					int total = 0;
					t.append("| ").append(NAMES.get(reasoner)).append(" | ").append(config).append(" | ").append(size);
					for (MeasureObservations.Tally k : tally.values()) {
						t.append(" | ").append(k.found()).append("/").append(k.expectedFound()).append(" (m ").append(k.missed()).append(", s ").append(k.without()).append(")");
						agree += k.agree();
						total += k.total();
					}
					t.append(" | ").append(agree).append(" / ").append(total).append(" |\n");
				}
			}
		}
		return t.toString();
	}
}
