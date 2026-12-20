/*
 * SPDX-License-Identifier: MIT
 * RunReport.java - writes the machine-readable and human-readable report of a battery run.
 */
package org.w3id.conjectures.batteria;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.ExtensionContext.Store.CloseableResource;
import org.junit.jupiter.api.extension.TestWatcher;

/**
 * Detected automatically ({@code META-INF/services} plus {@code junit.jupiter.extensions.autodetection.enabled}),
 * so no battery class has to register it. It watches every test passively (legacy suite included) and, when the
 * whole run is over, reads {@code target/batteria/esiti.tsv} (written by {@link ExpectedOutcome}) and writes
 * {@code target/batteria/resoconto.json} and {@code target/batteria/resoconto.md}: outcomes per case, per
 * profile and per requirement, the cases of the manifest that did not run, and the legacy suite counts.
 */
public final class RunReport implements BeforeAllCallback, TestWatcher {
	/** Where the report is written; never inside the tracked tree. */
	private static final Path DIR = Path.of("target", "batteria");
	/** Legacy tests that passed in this run. */
	private static final AtomicInteger legacyPassed = new AtomicInteger();
	/** Legacy tests that failed in this run. */
	private static final AtomicInteger legacyFailed = new AtomicInteger();
	/** Legacy tests that were skipped or aborted in this run. */
	private static final AtomicInteger legacySkipped = new AtomicInteger();

	/**
	 * One line of esiti.tsv.
	 *
	 * @param code the case code
	 * @param profile the profile of the dataset
	 * @param status the classification
	 * @param reason the reason
	 * @param requirements the requirements of the case, comma separated
	 * @param millis the duration in milliseconds
	 * @param heapMb the heap in use, in megabytes
	 * @param message the message
	 */
	private record Outcome(String code, String profile, String status, String reason, String requirements, String millis,
			String heapMb, String message) {
	}

	/** Root-store namespace holding the writer that closes at the end of the run. */
	private static final Namespace NAMESPACE = Namespace.create(RunReport.class);

	@Override
	public void beforeAll(ExtensionContext context) {
		context.getRoot().getStore(NAMESPACE).getOrComputeIfAbsent("writer", key -> new Writer());
	}

	@Override
	public void testSuccessful(ExtensionContext context) {
		count(context, legacyPassed);
	}

	@Override
	public void testFailed(ExtensionContext context, Throwable cause) {
		count(context, legacyFailed);
	}

	@Override
	public void testAborted(ExtensionContext context, Throwable cause) {
		count(context, legacySkipped);
	}

	@Override
	public void testDisabled(ExtensionContext context, java.util.Optional<String> reason) {
		count(context, legacySkipped);
	}

	/**
	 * Counts a result when the test class belongs to the legacy DecDataset suite.
	 *
	 * @param context the finished test
	 * @param counter the counter to increment
	 */
	private static void count(ExtensionContext context, AtomicInteger counter) {
		if (context.getRequiredTestClass().getName().startsWith("org.w3id.conjectures.DecDataset")) {
			counter.incrementAndGet();
		}
	}

	/** Runs when the root context closes, i.e. after the last test of the run. */
	private static final class Writer implements CloseableResource {
		@Override
		public void close() throws IOException {
			List<Outcome> outcomes = read();
			Files.createDirectories(DIR);
			Files.writeString(DIR.resolve("resoconto.json"), json(outcomes), StandardCharsets.UTF_8);
			Files.writeString(DIR.resolve("resoconto.md"), markdown(outcomes), StandardCharsets.UTF_8);
			if (Boolean.getBoolean("batteria.pubblica")) {
				publish(outcomes);
			}
		}
	}

	/**
	 * Copies the report into docs/materiale/test/ only when asked ({@code -Dbatteria.pubblica=true}); an ordinary
	 * build never touches the tracked tree. A run made only of performance cases gets the suffix -prestazioni.
	  *
	  * @param outcomes the outcomes of the run
	  * @throws java.io.IOException if the file cannot be read
	  */
	private static void publish(List<Outcome> outcomes) throws IOException {
		Path docs = Path.of("..", "docs", "materiale", "test");
		String suffix = !outcomes.isEmpty() && outcomes.stream().allMatch(o -> o.code().startsWith("P")) ? "-prestazioni" : "";
		Files.copy(DIR.resolve("resoconto.md"), docs.resolve("batteria-2026-11-25" + suffix + ".md"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		Files.copy(DIR.resolve("resoconto.json"), docs.resolve("batteria-2026-11-25" + suffix + ".json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	}

	/**
	 * Reads the outcomes of this run.
	 *
	 * @return one outcome per line of esiti.tsv (empty if nothing ran)
	 * @throws IOException if the file cannot be read
	 */
	private static List<Outcome> read() throws IOException {
		List<Outcome> outcomes = new ArrayList<>();
		if (!Files.exists(ExpectedOutcome.OUTCOMES)) {
			return outcomes;
		}
		for (String line : Files.readAllLines(ExpectedOutcome.OUTCOMES, StandardCharsets.UTF_8)) {
			String[] f = line.split("\t", -1);
			outcomes.add(new Outcome(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7]));
		}
		return outcomes;
	}

	/**
	 * Counts outcomes by a key and by category.
	 *
	 * @param outcomes the outcomes
	 * @param key the keys an outcome counts under
	 * @return counts keyed by {@code key | category}
	 */
	private static Map<String, Integer> countBy(List<Outcome> outcomes, java.util.function.Function<Outcome, List<String>> key) {
		Map<String, Integer> counts = new TreeMap<>();
		for (Outcome o : outcomes) {
			for (String k : key.apply(o)) {
				counts.merge(k + " | " + category(o), 1, Integer::sum);
			}
		}
		return counts;
	}

	/**
	 * SUPERATO, ATTESO_FALLITO, BLOCCATO (expected failure for an open decision), INATTESO_*.
	 *
	 * @param o the outcome
	 * @return the resulting text
	 */
	private static String category(Outcome o) {
		return o.status().equals("ATTESO_FALLITO") && o.reason().startsWith("bloccato") ? "BLOCCATO" : o.status();
	}

	/**
	 * The machine-readable report.
	 *
	 * @param outcomes every outcome of the run
	 * @return the JSON text
	 */
	private static String json(List<Outcome> outcomes) {
		StringBuilder out = new StringBuilder("{\n  \"_header\": \"resoconto.json - machine-readable report of the acceptance battery run\",\n");
		out.append("  \"cases_in_manifest\": ").append(Manifest.cases().size()).append(",\n");
		out.append("  \"executions\": ").append(outcomes.size()).append(",\n");
		out.append("  \"legacy_suite\": {\"passed\": ").append(legacyPassed).append(", \"failed\": ").append(legacyFailed)
			.append(", \"skipped\": ").append(legacySkipped).append("},\n");
		out.append("  \"results\": [\n");
		for (int i = 0; i < outcomes.size(); i++) {
			Outcome o = outcomes.get(i);
			out.append("    {\"code\": ").append(q(o.code())).append(", \"profile\": ").append(q(o.profile()))
				.append(", \"category\": ").append(q(category(o))).append(", \"status\": ").append(q(o.status()))
				.append(", \"reason\": ").append(q(o.reason())).append(", \"requirements\": ").append(q(o.requirements()))
				.append(", \"millis\": ").append(o.millis()).append(", \"heap_mb\": ").append(o.heapMb())
				.append(", \"message\": ").append(q(o.message())).append("}").append(i + 1 < outcomes.size() ? ",\n" : "\n");
		}
		return out.append("  ]\n}\n").toString();
	}

	/**
	 * Quotes a JSON string.
	 *
	 * @param text the text
	 * @return the quoted text
	 */
	private static String q(String text) {
		return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	/**
	 * The human-readable report: summary, hand-written notes, state per case, tables, regressions and deletions.
	 *
	 * @param outcomes every outcome of the run
	 * @return the Markdown text
	 */
	private static String markdown(List<Outcome> outcomes) {
		List<Outcome> regressions = outcomes.stream().filter(o -> o.code().startsWith("REG")).toList();
		List<Outcome> deletions = outcomes.stream().filter(o -> o.code().startsWith("DEL-")).toList();
		outcomes = outcomes.stream().filter(o -> !o.code().startsWith("REG") && !o.code().startsWith("DEL-")).toList();
		StringBuilder out = new StringBuilder("# Batteria di accettazione DEC: resoconto dell'esecuzione\n\n");
		out.append("Generato dal runner (`RunReport`) a ogni run; tabelle e conteggi descrivono quella run. ");
		out.append("Dati leggibili da macchina: `resoconto.json`.\n\n## Esito in sintesi\n\n");
		Map<String, Integer> totals = new TreeMap<>();
		outcomes.forEach(o -> totals.merge(category(o), 1, Integer::sum));
		Map<String, List<Outcome>> byCase = new LinkedHashMap<>();
		outcomes.forEach(o -> byCase.computeIfAbsent(o.code(), k -> new ArrayList<>()).add(o));
		out.append("| Voce | Valore |\n|---|---|\n");
		out.append("| Casi nel manifest | ").append(Manifest.cases().size()).append(" |\n");
		out.append("| Casi eseguiti in questa run | ").append(byCase.size()).append(" |\n");
		out.append("| Esecuzioni | ").append(outcomes.size()).append(" |\n");
		for (String category : List.of("SUPERATO", "ATTESO_FALLITO", "BLOCCATO", "INATTESO_FALLITO", "INATTESO_SUPERATO")) {
			List<String> codes = byCase.values().stream().filter(l -> l.stream().anyMatch(o -> category(o).equals(category)))
				.map(l -> l.get(0).code()).toList();
			out.append("| ").append(category).append(" | ").append(totals.getOrDefault(category, 0)).append(" esecuzioni, ")
				.append(codes.size()).append(" casi").append(codes.isEmpty() ? "" : ": " + String.join(", ", codes)).append(" |\n");
		}
		out.append("| Suite legacy (DecDataset*Test) | ").append(legacyPassed).append(" passati, ").append(legacyFailed)
			.append(" falliti, ").append(legacySkipped).append(" saltati |\n\n");
		out.append("Surefire riporta gli attesi falliti e i bloccati come \"saltati\": il conto vero e' in questa tabella. ");
		out.append("Un caso con piu' categorie compare in ciascuna.\n\n");
		out.append(note());
		out.append("\n## Stato per caso\n\n| Caso | Profili eseguiti | Requisiti | Stato | Decisione | Primo errore o primo punto non osservabile |\n|---|---|---|---|---|---|\n");
		Manifest.cases().forEach((code, row) -> {
			List<Outcome> runs = byCase.getOrDefault(code, List.of());
			if (runs.isEmpty()) {
				out.append("| ").append(code).append(" | - | ").append(row.requirements()).append(" | non eseguito in questa run (gruppo escluso o filtro) | | |\n");
				return;
			}
			List<String> states = runs.stream().map(RunReport::category).distinct().toList();
			String decision = runs.stream().filter(o -> o.reason().startsWith("bloccato")).map(o -> o.reason().substring(o.reason().indexOf(':') + 1))
				.findFirst().orElse("");
			Outcome first = runs.stream().filter(o -> !o.status().equals("SUPERATO")).findFirst().orElse(runs.get(0));
			out.append("| ").append(code).append(" | ").append(String.join(",", runs.stream().map(Outcome::profile).sorted().toList()))
				.append(" | ").append(row.requirements()).append(" | ").append(String.join(" + ", states)).append(" | ").append(decision)
				.append(" | ").append(first.message().replace("|", "/")).append(" |\n");
		});
		out.append("\n## Esiti delle esecuzioni, per caso, profilo e requisito\n\n");
		out.append("Per requisito un'esecuzione conta in ogni requisito del suo caso: la somma supera il numero di esecuzioni.\n\n");
		out.append("### Per caso\n\n| Caso | Profilo | Categoria | Motivo atteso | Requisiti | ms | Primo errore |\n|---|---|---|---|---|---|---|\n");
		for (Outcome o : outcomes) {
			out.append("| ").append(String.join(" | ", o.code(), o.profile(), category(o), o.reason(), o.requirements(),
				o.millis(), o.message().replace("|", "/"))).append(" |\n");
		}
		out.append("\n### Per profilo\n\n").append(table(countBy(outcomes, o -> List.of(o.profile()))));
		out.append("\n### Per requisito\n\n").append(table(countBy(outcomes, o -> List.of(o.requirements().split(",")))));
		List<String> notRun = Manifest.cases().keySet().stream().filter(code -> !byCase.containsKey(code)).toList();
		out.append("\n### Regressioni fuori dal piano (REGnn, `regressioni.tsv`)\n\n");
		if (regressions.isEmpty()) {
			out.append("nessuna eseguita in questa run\n");
		} else {
			out.append("| Caso | Profilo | Categoria | Motivo atteso | Requisiti | Primo errore |\n|---|---|---|---|---|---|\n");
			regressions.forEach(o -> out.append("| ").append(String.join(" | ", o.code(), o.profile(), category(o), o.reason(),
				o.requirements(), o.message().replace("|", "/"))).append(" |\n"));
		}
		out.append(deletionSection(deletions));
		out.append("\n### Casi del manifest non eseguiti in questa run\n\n");
		out.append(notRun.isEmpty() ? "nessuno\n" : String.join(", ", notRun) + " (gruppo escluso o filtro; i casi P si lanciano con `-Pprestazioni`)\n");
		return out.toString();
	}

	/**
	 * The hand-written, number-free notes (how to run, structure, choices and limits) kept as a test resource.
	 *
	 * @return the resulting text
	 */
	private static String note() {
		try (java.io.InputStream in = RunReport.class.getResourceAsStream("/batteria/resoconto-note.md")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException("cannot read resoconto-note.md", e);
		}
	}

	/**
	 * Section "Cancellazioni": differential deletion scenarios, by category 1-3 (what is deleted) and 4 (how).
	 *
	 * @param deletions the deletion forms
	 * @return the resulting text
	 */
	private static String deletionSection(List<Outcome> deletions) {
		StringBuilder out = new StringBuilder("\n## Cancellazioni (test differenziale)\n\n");
		if (deletions.isEmpty()) {
			return out.append("nessuna eseguita in questa run\n").toString();
		}
		out.append("Oracolo: dataset A (carica tutto, cancella X) contro dataset B (carica da zero solo cio' che resta). ");
		out.append("`stale` = c'e' ancora dopo la cancellazione ma non in B; `missing` = il contrario; `[DEC]` = qualificazione DEC visibile come tripla.\n\n");
		out.append("### Riepilogo per categoria\n\n| Categoria | Esecuzioni | Superate | Difetto di cancellazione | Bloccate |\n|---|---|---|---|---|\n");
		Map<String, String> names = Map.of("1", "1 triple normali", "2", "2 triple DEC", "3", "3 mondi DEC");
		names.keySet().stream().sorted().forEach(c -> out.append(summaryRow(names.get(c), deletions.stream().filter(o -> o.code().startsWith("DEL-" + c + "-")).toList())));
		out.append("\n### Categoria 4: forma della cancellazione e query intermedia\n\n| Forma | Query intermedia | Esecuzioni | Superate | Difetto di cancellazione | Bloccate |\n|---|---|---|---|---|---|\n");
		Map<String, List<Outcome>> byForm = new TreeMap<>();
		deletions.forEach(o -> {
			String[] parts = o.code().split("\\.");
			byForm.computeIfAbsent(parts[parts.length - 2] + " | " + (parts[parts.length - 1].equals("q") ? "si" : "no"), k -> new ArrayList<>()).add(o);
		});
		byForm.forEach((k, v) -> out.append("| ").append(k).append(" | ").append(summaryCells(v)).append(" |\n"));
		out.append("\n### Scenari\n\n| Scenario | Esecuzioni | Superate | Difetto | Bloccate | Differenza osservata (prima esecuzione che fallisce) |\n|---|---|---|---|---|---|\n");
		Map<String, List<Outcome>> byScenario = new java.util.LinkedHashMap<>();
		deletions.forEach(o -> byScenario.computeIfAbsent(o.code().substring(4, o.code().lastIndexOf('.', o.code().lastIndexOf('.') - 1)), k -> new ArrayList<>()).add(o));
		byScenario.forEach((id, runs) -> {
			Outcome failing = runs.stream().filter(o -> !o.status().equals("SUPERATO")).findFirst().orElse(null);
			out.append("| ").append(id).append(" | ").append(summaryCells(runs)).append(" | ")
				.append(failing == null ? "" : failing.code() + " [" + failing.profile() + "] " + failing.message().replace("|", "/")).append(" |\n");
		});
		return out.toString();
	}

	/**
	 * A table row of counts with a label.
	 *
	 * @param label the first cell
	 * @param runs the outcomes to count
	 * @return the row
	 */
	private static String summaryRow(String label, List<Outcome> runs) {
		return "| " + label + " | " + summaryCells(runs) + " |\n";
	}

	/**
	 * The cells of a count row: executions, passed, defects, blocked.
	 *
	 * @param runs the outcomes to count
	 * @return the cells separated by {@code |}
	 */
	private static String summaryCells(List<Outcome> runs) {
		long passed = runs.stream().filter(o -> o.status().equals("SUPERATO")).count();
		long blocked = runs.stream().filter(o -> category(o).equals("BLOCCATO")).count();
		long defects = runs.stream().filter(o -> o.status().equals("ATTESO_FALLITO")).count() - blocked;
		return runs.size() + " | " + passed + " | " + defects + " | " + blocked;
	}

	/**
	 * A count table.
	 *
	 * @param counts counts keyed by {@code key | category}
	 * @return the Markdown table
	 */
	private static String table(Map<String, Integer> counts) {
		StringBuilder out = new StringBuilder("| Voce | Categoria | Esecuzioni |\n|---|---|---|\n");
		counts.forEach((k, v) -> out.append("| ").append(k).append(" | ").append(v).append(" |\n"));
		return out.toString();
	}
}
