/*
 * SPDX-License-Identifier: MIT
 * Casi20Observations.java - the judge of the cases of the 2.0: asks the observables of expected-c20.tsv of an evaluated dataset and compares them with the expectation of the engine and the mode.
 */
package org.w3id.conjectures;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.ReadWrite;

/**
 * The observables of the cases of {@code reasoner/bench/casi-2.0} ({@code expected-c20.tsv}: one row per observable, with the expectation of each engine and mode, written by the generator from the
 * grade of the construct and never by hand). A verdict of a case is the agreement of all its observables; a case that is known not to be found by Jena, or under diagnosis, is listed in
 * {@code expected-c20-noti.tsv} and counted apart, its disagreement shown but not held against the engine. Kinds of observable: {@code ask} and {@code report} (an ASK on the evaluated dataset),
 * {@code circles} (the registry of {@link DecDataset#getCircles()}, filtered on the graphs of the case: the names as a set, and the phrase of the messages). State: the rows, read once.
 */
final class Casi20Observations {
	private static final String PREFIXES = "PREFIX dec: <http://w3id.org/conjectures/> PREFIX ex: <http://example.org/renaissance/> PREFIX owl: <http://www.w3.org/2002/07/owl#> "
		+ "PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#> PREFIX sh: <http://www.w3.org/ns/shacl#> ";
	private static final Pattern CASE_IN_DATA = Pattern.compile("ex:((?:AN|NE|CI)\\d+)_");

	/** One observable with the expectation of the 12 cells. */
	record Row(String cid, String name, String family, String kind, String genre, String query, Map<String, Integer> expected, String note) {
	}

	/** What one observable gave: the answer, and the verdict ({@code ok}, {@code m} expected and missing, {@code s} found without reason, {@code e} the query failed). */
	record Result(Row row, int expected, int got, String verdict) {
	}

	private final List<Row> rows = new ArrayList<>();
	private final Map<String, String> known = new TreeMap<>();

	/**
	 * Reads the expectations.
	 *
	 * @param tsv {@code expected-c20.tsv} or the {@code .expected.tsv} of a file of a series
	 * @param noti {@code expected-c20-noti.tsv}, or null
	 * @throws IOException if a file cannot be read
	 */
	Casi20Observations(Path tsv, Path noti) throws IOException {
		List<String> lines = Files.readAllLines(tsv);
		List<String> header = List.of(lines.get(0).split("\t", -1));
		for (String line : lines.subList(1, lines.size())) {
			if (line.isBlank()) {
				continue;
			}
			String[] f = line.split("\t", -1);
			Map<String, Integer> expected = new LinkedHashMap<>();
			for (String column : header) {
				if (column.matches("(rdfs|micro|mini|full)_[ABC]")) {
					expected.put(column, Integer.parseInt(f[header.indexOf(column)]));
				}
			}
			rows.add(new Row(f[header.indexOf("id_caso")], f[header.indexOf("osservabile")], f[header.indexOf("famiglia")], f[header.indexOf("tipo")], f[header.indexOf("genere")],
				f[header.indexOf("query")], expected, f[header.indexOf("nota")]));
		}
		if (noti != null && Files.exists(noti)) {
			for (String line : Files.readAllLines(noti).subList(1, Files.readAllLines(noti).size())) {
				if (!line.isBlank()) {
					String[] f = line.split("\t", -1);
					known.put(f[0], f[1]);
				}
			}
		}
	}

	/**
	 * The ids of the cases that a file of data holds.
	 *
	 * @param overlay the overlay of the cases, as written by the generator
	 * @return the ids, sorted
	 * @throws IOException if the file cannot be read
	 */
	static Set<String> casesIn(Path overlay) throws IOException {
		Set<String> ids = new TreeSet<>();
		Matcher m = CASE_IN_DATA.matcher(Files.readString(overlay));
		while (m.find()) {
			ids.add(m.group(1));
		}
		return ids;
	}

	/**
	 * Asks every observable of the cases present.
	 *
	 * @param dataset the dataset, evaluated
	 * @param cases the ids of the cases in the data
	 * @param engine {@code rdfs}, {@code micro}, {@code mini} or {@code full}
	 * @param config {@code A}, {@code B} or {@code C}
	 * @return one result per observable
	 */
	List<Result> judge(DecDataset dataset, Set<String> cases, String engine, String config) {
		List<Result> out = new ArrayList<>();
		List<String> circles = dataset.getCircles();
		dataset.begin(ReadWrite.READ);
		try {
			for (Row row : rows) {
				if (!cases.contains(row.cid())) {
					continue;
				}
				int expected = row.expected().get(engine + "_" + config);
				int got = row.genre().equals("circles") ? circlesAnswer(row, circles) : ask(dataset, row);
				out.add(new Result(row, expected, got, got < 0 ? "e" : got == expected ? "ok" : expected == 1 ? "m" : "s"));
			}
		} finally {
			dataset.end();
		}
		return out;
	}

	/**
	 * Whether a case is known to be a disagreement that is not held against the engine.
	 *
	 * @param cid the case
	 * @return the reason, or null
	 */
	String knownReason(String cid) {
		return known.get(cid);
	}

	private static int ask(DecDataset dataset, Row row) {
		try (QueryExecution execution = QueryExecutionFactory.create(PREFIXES + row.query(), DatasetFactory.wrap(dataset))) {
			return execution.execAsk() ? 1 : 0;
		} catch (RuntimeException e) {
			return -1;
		}
	}

	/** The filter is {@code names=a,b;phrase=text;absent=text}: the graphs of the case named in the messages must be exactly those, every message must hold the phrase and none the absent one. */
	private static int circlesAnswer(Row row, List<String> circles) {
		Map<String, String> filter = new LinkedHashMap<>();
		for (String part : row.query().split(";")) {
			filter.put(part.substring(0, part.indexOf('=')), part.substring(part.indexOf('=') + 1));
		}
		String cid = row.cid();
		Pattern graph = Pattern.compile(cid + "_g\\d+");
		Set<String> seen = new TreeSet<>();
		boolean phrase = true;
		for (String message : circles) {
			Matcher m = graph.matcher(message);
			boolean mine = false;
			while (m.find()) {
				seen.add(m.group());
				mine = true;
			}
			if (mine) {
				phrase &= filter.get("phrase") == null || message.contains(filter.get("phrase"));
				phrase &= filter.get("absent") == null || !message.contains(filter.get("absent"));
			}
		}
		if (row.name().equals("circles.names")) {
			return seen.equals(new TreeSet<>(List.of(filter.get("names").split(",")))) ? 1 : 0;
		}
		return phrase && !seen.isEmpty() ? 1 : 0;
	}
}
