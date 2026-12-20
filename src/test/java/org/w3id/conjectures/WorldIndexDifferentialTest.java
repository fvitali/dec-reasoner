/*
 * SPDX-License-Identifier: MIT
 * WorldIndexDifferentialTest.java - the world index gives the answers of the cycle of today, on random worlds, with the four reasoners and the three controls.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import java.util.TreeSet;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;

/**
 * Compares, for random levels of worlds, what the evaluation says with the index off ({@code false}: the cycle of today), on and in {@code verify} (every pair is made, and one that the index
 * does not list must write nothing): the qualifications of the default graph and the results of the report. The levels have more worlds than the threshold, which the test lowers. Covered: the
 * four reasoners, {@code dec:closedFor}, the OWL control, SHACL (shapes of the list and shapes that are not), shared worlds, opaque (verbatim) worlds, blank nodes, {@code owl:sameAs}, worlds
 * that bring statements of schema of their own, beliefs that contradict the reality, conjectures that receive it.
 */
class WorldIndexDifferentialTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\nPREFIX sh: <http://www.w3.org/ns/shacl#>\n"
		+ "PREFIX owl: <http://www.w3.org/2002/07/owl#>\nPREFIX xsd: <http://www.w3.org/2001/XMLSchema#>\n";
	private static final String[] PROPERTIES = { "p1", "p2", "p3", "p4" };
	/** What the controls of a dataset are: with or without the global check, with or without closedFor, which shapes. */
	private record Config(boolean check, boolean closedFor, String shapes) {
	}

	private static String dataset(long seed, int worlds, Config config, boolean schemaInWorlds) {
		Random random = new Random(seed);
		StringBuilder data = new StringBuilder(PREFIXES);
		data.append("INSERT DATA {\n:believes a dec:doxasticPredicate . :supposes a dec:conjecturalPredicate . :sh a dec:sharedWorld . :hidden a dec:verbatim .\n");
		if (config.check()) {
			data.append("[] dec:checkInconsistencies true .\n");
		}
		if (config.closedFor()) {
			data.append("dec:subject dec:closedFor :p1 , :p2 .\n");
		}
		data.append("GRAPH :sh { :p1 a owl:FunctionalProperty . :p3 rdfs:subPropertyOf :p2 . :Bird owl:disjointWith :Fish . :p4 rdfs:range xsd:integer . :year rdfs:range xsd:integer .\n");
		switch (config.shapes()) {
		case "list" -> data.append(shape("S1", "p1", "sh:maxCount 1") + shape("S2", "p2", "sh:maxCount 1") + shape("S3", "p4", "sh:datatype xsd:integer ; sh:minCount 1"));
		case "off" -> data.append(shape("S1", "p1", "sh:maxCount 1") + ":S4 a sh:NodeShape ; sh:targetClass :Bird ; sh:property [ sh:path :p2 ; sh:class :Fish ] .\n");
		default -> {
		}
		}
		data.append("}\n");
		int works = Math.max(6, worlds);
		for (int w = 0; w < works; w++) {
			data.append(":W").append(w).append(" :p2 :V").append(random.nextInt(5)).append(" . :W").append(w).append(" :p4 ").append(random.nextInt(9)).append(" . :W").append(w).append(" a :Bird .\n");
			if (random.nextInt(3) == 0) {
				data.append(":W").append(w).append(" :p1 :V").append(random.nextInt(5)).append(" .\n");
			}
		}
		if (!config.check()) {
			// an identity of the reality is OWL for the control of the backend: with that control on, the level is not indexed (WorldIndex), so it is tried with closedFor alone
			data.append(":V1 owl:sameAs :V2 .\n");
		}
		for (int i = 0; i < worlds; i++) {
			String predicate = random.nextBoolean() ? ":believes" : ":supposes";
			data.append(":P").append(i % 7).append(' ').append(predicate).append(" :G").append(i).append(" .\n");
			data.append("GRAPH :G").append(i).append(" { ");
			int statements = 1 + random.nextInt(3);
			for (int k = 0; k < statements; k++) {
				int work = random.nextInt(works);
				String property = ":" + PROPERTIES[random.nextInt(PROPERTIES.length)];
				switch (random.nextInt(8)) {
				case 0 -> data.append(":W").append(work).append(" a ").append(random.nextBoolean() ? ":Bird" : ":Fish").append(" . ");
				case 1 -> data.append(":W").append(work).append(' ').append(property).append(" _:b").append(random.nextInt(3)).append(" . ");
				case 2 -> data.append(":W").append(work).append(' ').append(property).append(" \"x").append(random.nextInt(3)).append("\" . ");
				case 3 -> data.append(":W").append(work).append(" :p4 ").append(random.nextInt(9)).append(" . ");
				default -> data.append(":W").append(work).append(' ').append(property).append(" :V").append(random.nextInt(5)).append(" . ");
				}
			}
			if (schemaInWorlds && random.nextInt(12) == 0) {
				data.append(random.nextBoolean() ? ":p2 a owl:FunctionalProperty . " : ":p4 rdfs:range xsd:string . ");
			}
			data.append("}\n");
		}
		data.append(":Q :believes :hidden .\nGRAPH :hidden { :W0 :p1 :V0 . :W0 :p1 :V1 . }\n}");
		return data.toString();
	}

	private static String shape(String name, String path, String constraint) {
		return ":" + name + " a sh:NodeShape ; sh:targetSubjectsOf :" + path + " ; sh:property [ sh:path :" + path + " ; " + constraint + " ] .\n";
	}

	private record Outcome(String digest, long possible, long candidates, long sliced) {
	}

	private static Outcome run(String reasoner, String data, String index) {
		return run(reasoner, data, index, null);
	}

	/** {@code lazy} is the value of {@code dec.opt.lazyNested} (null: the default). */
	private static Outcome run(String reasoner, String data, String index, String lazy) {
		String beforeLazy = System.getProperty(LazyLevel.PROPERTY);
		if (lazy != null) {
			System.setProperty(LazyLevel.PROPERTY, lazy);
		}
		try {
			return runWith(reasoner, data, index);
		} finally {
			restore(LazyLevel.PROPERTY, beforeLazy);
		}
	}

	private static Outcome runWith(String reasoner, String data, String index) {
		String before = System.getProperty(WorldIndex.PROPERTY);
		String beforeMin = System.getProperty(WorldIndex.MINIMUM_PROPERTY);
		System.setProperty(WorldIndex.PROPERTY, index);
		System.setProperty(WorldIndex.MINIMUM_PROPERTY, "8");
		DecDataset dataset = new DecDataset(null, false, false, 120000, Measure20.reasoner(reasoner), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create(data)).execute();
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				TreeSet<String> out = new TreeSet<>();
				String[] queries = {
					PREFIXES + "SELECT ?s ?p ?o WHERE { ?s ?p ?o . FILTER (?p = dec:disagreesWith || (?p = <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> && ?o IN (dec:delusionalWorld, dec:inconsistentWorld))) }",
					PREFIXES + "SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o . FILTER (?p = dec:disagreesWith || (?p = <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> && ?o IN (dec:delusionalWorld, dec:inconsistentWorld))) } }",
					PREFIXES + "SELECT ?w ?cw ?comp ?focus ?path ?msg WHERE { GRAPH dec:validationReport { ?r a sh:ValidationResult ; dec:validatedWorld ?w ; sh:sourceConstraintComponent ?comp . "
						+ "OPTIONAL { ?r sh:focusNode ?focus } OPTIONAL { ?r dec:comparedWith ?cw } OPTIONAL { ?r sh:resultPath ?path } OPTIONAL { ?r sh:resultMessage ?msg } } }" };
				for (String q : queries) {
					try (QueryExecution qe = QueryExecutionFactory.create(QueryFactory.create(q), DatasetFactory.wrap(dataset))) {
						var rs = qe.execSelect();
						while (rs.hasNext()) {
							// a blank node has the label of this evaluation: the focus nodes that are blank are not compared by name
							out.add(rs.next().toString().replaceAll("_:[A-Za-z0-9-]+", "_:b").replaceAll("counterpart/[0-9a-f]+", "counterpart/X").replaceAll("\\?msg = \"[^\"]*b[0-9a-f]{8,}[^\"]*\"", "?msg = m"));
						}
					}
				}
				EvaluationStats stats = dataset.evaluation().stats();
				return new Outcome(String.join("\n", out), stats.total(EvaluationStats.Counter.INDEX_POSSIBLE), stats.total(EvaluationStats.Counter.INDEX_CANDIDATES),
					stats.total(EvaluationStats.Counter.INDEX_SHACL_SLICED));
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
			restore(WorldIndex.PROPERTY, before);
			restore(WorldIndex.MINIMUM_PROPERTY, beforeMin);
		}
	}

	private static void restore(String key, String value) {
		if (value == null) {
			System.clearProperty(key);
		} else {
			System.setProperty(key, value);
		}
	}

	/** How many of the runs of the test had a plan (the level was indexed), by reasoner and shapes: a difference test where the index never acts proves nothing. */
	private static final java.util.Map<String, Long> INDEXED = new java.util.concurrent.ConcurrentHashMap<>();

	private static void same(String reasoner, long seed, int worlds, Config config, boolean schema) {
		String data = dataset(seed, worlds, config, schema);
		Outcome off = run(reasoner, data, "false");
		Outcome on = run(reasoner, data, "true");
		String label = reasoner + " " + config + " seed " + seed + " schema " + schema;
		Outcome verify;
		try {
			verify = run(reasoner, data, "verify");
		} catch (IllegalStateException e) {
			StringBuilder lines = new StringBuilder();
			for (String line : data.split("\n")) {
				if (line.contains("GRAPH :G17") || line.contains("GRAPH :G26") || line.contains("GRAPH :sh") || line.startsWith(":W3 ") || line.startsWith(":V1")) {
					lines.append('\n').append(line);
				}
			}
			throw new IllegalStateException(label + ": " + e.getMessage() + lines, e);
		}
		assertEquals(off.digest(), on.digest(), "index on: " + label);
		assertEquals(off.digest(), verify.digest(), "index verify: " + label);
		assertEquals(0, off.candidates(), "the switch off lists nothing");
		if (on.possible() > 0) {
			INDEXED.merge(reasoner + "/" + config.shapes() + (config.check() ? "/check" : "") + (config.closedFor() ? "/closedFor" : ""), 1L, Long::sum);
		}
	}

	@Test
	void rdfsWithEveryControl() {
		for (boolean check : List.of(false, true)) {
			for (boolean closedFor : List.of(false, true)) {
				for (String shapes : List.of("none", "list", "off")) {
					for (long seed = 1; seed <= 2; seed++) {
						same("rdfs", seed, 28, new Config(check, closedFor, shapes), seed == 2);
					}
				}
			}
		}
		System.err.println("INDEXED " + INDEXED);
		assertTrue(INDEXED.getOrDefault("rdfs/list/check/closedFor", 0L) > 0, "the index acted with the three controls on: " + INDEXED);
		assertTrue(INDEXED.getOrDefault("rdfs/list/closedFor", 0L) > 0, "the index acted with closedFor and SHACL without the global check: " + INDEXED);
	}

	@Test
	void theOwlReasonersAreTheCycleOfToday() {
		for (String reasoner : List.of("micro", "mini")) {
			for (String shapes : List.of("none", "list")) {
				for (long seed = 1; seed <= 2; seed++) {
					same(reasoner, seed, 30, new Config(true, true, shapes), seed == 2);
					same(reasoner, seed, 30, new Config(false, true, shapes), false);
				}
			}
		}
	}

	@Test
	void fullOnASmallLevel() {
		same("full", 1, 14, new Config(true, true, "none"), false);
		same("full", 2, 14, new Config(false, true, "list"), true);
	}

	/** Worlds of the same controversy are the pairs that the index lists; those of other works are not: the count grows with the controversies, not with the square of the worlds. */
	@Test
	void theCandidatesOfASmallCatalogueGrowWithTheControversies() {
		int[] sizes = { 24, 48 };
		long[] candidates = new long[2];
		for (int s = 0; s < sizes.length; s++) {
			StringBuilder data = new StringBuilder(PREFIXES).append("INSERT DATA {\n:believes a dec:doxasticPredicate . :supposes a dec:conjecturalPredicate . :sh a dec:sharedWorld . [] dec:checkInconsistencies true .\n");
			data.append("GRAPH :sh { :p1 a owl:FunctionalProperty . ").append(shape("S1", "p1", "sh:maxCount 1")).append(" }\n");
			for (int c = 0; c < sizes[s] / 3; c++) {
				data.append(":W").append(c).append(" :p2 :V").append(c % 5).append(" .\n");
				for (int k = 0; k < 3; k++) {
					data.append(":P").append(c % 5).append(c % 2 == 0 ? " :believes " : " :supposes ").append(":G").append(c).append('_').append(k).append(" .\nGRAPH :G").append(c).append('_').append(k)
						.append(" { :W").append(c).append(" :p1 :A").append(k).append(" }\n");
				}
			}
			Outcome off = run("rdfs", data.append("}").toString(), "false");
			Outcome on = run("rdfs", data.toString(), "true");
			assertEquals(off.digest(), on.digest());
			assertTrue(on.possible() > 0, "the level is indexed");
			candidates[s] = on.candidates();
			assertTrue(on.digest().contains("disagreesWith"), "the worlds of a controversy disagree");
		}
		assertTrue(candidates[1] < candidates[0] * 2.5, "twice the controversies, twice the candidates, not four times: " + candidates[0] + " -> " + candidates[1]);
	}

	/**
	 * A belief that contradicts the reality, and conjectures that receive it and say nothing about that: the answers are those of today (the index lists the belief with every conjecture), and the digest says
	 * whether the belief disagrees with them.
	 */
	@Test
	void aBeliefThatContradictsTheRealityIsListedWithEveryConjecture() {
		for (String shapes : List.of("shacl", "owl")) {
			StringBuilder data = new StringBuilder(PREFIXES).append("INSERT DATA {\n:believes a dec:doxasticPredicate . :supposes a dec:conjecturalPredicate . :sh a dec:sharedWorld . [] dec:checkInconsistencies true .\n");
			data.append("GRAPH :sh { :p1 a owl:FunctionalProperty . ").append(shapes.equals("shacl") ? shape("S1", "p1", "sh:maxCount 1") : "").append(" }\n");
			data.append(":W0 :p1 :R .\n");
			data.append(":P :believes :Against .\nGRAPH :Against { :W0 :p1 :Other }\n");
			for (int i = 0; i < 12; i++) {
				data.append(":P :supposes :C").append(i).append(" .\nGRAPH :C").append(i).append(" { :W").append(i + 1).append(" :p2 :X").append(i).append(" }\n");
			}
			Outcome off = run("rdfs", data.append("}").toString(), "false");
			Outcome on = run("rdfs", data.toString(), "true");
			assertEquals(off.digest(), on.digest(), shapes);
			System.err.println("CONTRADICTS " + shapes + " disagree lines: " + off.digest().lines().filter(l -> l.contains("disagreesWith")).count() + " candidates " + on.candidates() + " of " + on.possible());
		}
	}

	/** The controls of the levels that are not built are made when the level is: the answers are those of the tree made all at once, with the three controls. */
	@Test
	void theLevelsThatAreNotBuiltGiveTheAnswersOfTheTreeMadeAtOnce() {
		for (String reasoner : List.of("rdfs", "mini")) {
			for (Config config : List.of(new Config(true, true, "list"), new Config(false, true, "none"), new Config(true, false, "off"))) {
				for (long seed = 1; seed <= 2; seed++) {
					String data = dataset(seed, 16, config, seed == 2);
					Outcome tree = run(reasoner, data, "false", "false");
					Outcome lazy = run(reasoner, data, "false", "true");
					Outcome lazyIndexed = run(reasoner, data, "true", "true");
					assertEquals(tree.digest(), lazy.digest(), "lazy levels: " + reasoner + " " + config + " seed " + seed);
					assertEquals(tree.digest(), lazyIndexed.digest(), "lazy levels and the index: " + reasoner + " " + config + " seed " + seed);
				}
			}
		}
	}
}
