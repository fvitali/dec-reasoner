/*
 * SPDX-License-Identifier: MIT
 * WorldIndexNestedDifferentialTest.java - the world index of the levels below the root, the circular counterparts and the worlds that hold the reality give the answers of the cycle of today.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;

/**
 * Compares, for catalogues in miniature (a controversy is some conjectural and some doxastic candidates, and the conjectures see one another as circular counterparts below them), what the evaluation says
 * with the index off (the cycle of today: every pair of every level) and with it on and in {@code verify} (every pair is made, and one that is not listed must write nothing). Each case is one of the rules
 * of {@code reasoner/ARCHITETTURA.md}: the levels below the root are indexed (rule N1); a circular counterpart, which holds only what it declares, is a clean world if it is valid with the schema of
 * its level and has no result of its own with the shapes (rules C1 and C2), and is listed with every world if it is not; two worlds that have the same statements of their own at a node, or one has
 * all that the other has, are not paired there (rule S1); a world that holds the reality through a donor (a dependency) is paired with the worlds that say something else at a node where it holds the
 * reality's statement (the counterexample of E09-T073: the second case below).
 */
class WorldIndexNestedDifferentialTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\nPREFIX sh: <http://www.w3.org/ns/shacl#>\n"
		+ "PREFIX owl: <http://www.w3.org/2002/07/owl#>\nPREFIX xsd: <http://www.w3.org/2001/XMLSchema#>\n";

	/** What a case varies: what is in the schema of the shared world, and which candidates are odd. */
	private record Config(String shapes, boolean contradictsReality, boolean illTyped, boolean selfViolating, boolean dependencies, boolean negations, boolean dependsOnConjecture) {
	}

	private static String shape(String name, String path, String constraint) {
		return ":" + name + " a sh:NodeShape ; sh:targetSubjectsOf :" + path + " ; sh:property [ sh:path :" + path + " ; " + constraint + " ] .\n";
	}

	/** A catalogue of {@code controversies} works, each with three candidates (the first conjectural, the others of the kinds the seed gives), and the plain works the reality has. */
	private static String dataset(long seed, int controversies, Config config) {
		Random random = new Random(seed);
		StringBuilder data = new StringBuilder(PREFIXES);
		data.append("INSERT DATA {\n:believes a dec:doxasticPredicate . :supposes a dec:conjecturalPredicate . :accepts a dec:epistemicPredicate . :rejects a dec:delusionalPredicate . :sh a dec:sharedWorld .\n");
		data.append("[] dec:checkInconsistencies true .\n");
		data.append("GRAPH :sh { :p1 a owl:FunctionalProperty . :p4 rdfs:range xsd:integer . :p5 rdfs:range xsd:integer .\n");
		switch (config.shapes()) {
		case "list" -> data.append(shape("S1", "p1", "sh:maxCount 1") + shape("S3", "p4", "sh:datatype xsd:integer ; sh:minCount 1"));
		case "off" -> data.append(shape("S1", "p1", "sh:maxCount 1") + ":S4 a sh:NodeShape ; sh:targetClass :Bird ; sh:property [ sh:path :p2 ; sh:class :Fish ] .\n");
		default -> {
		}
		}
		data.append("}\n");
		int plain = controversies + 4;
		for (int w = 0; w < plain; w++) {
			data.append(":W").append(w).append(" :p2 :V").append(random.nextInt(4)).append(" . :W").append(w).append(" :p4 ").append(random.nextInt(9)).append(" . :W").append(w).append(" a :Bird .\n");
			if (w >= controversies && random.nextBoolean()) {
				// a work that has a value for the property of the controversies: a candidate that says something else contradicts the reality
				data.append(":W").append(w).append(" :p1 :R").append(w).append(" .\n");
			}
		}
		for (int c = 0; c < controversies; c++) {
			for (int k = 0; k < 3; k++) {
				String world = ":C" + c + "_" + k;
				boolean conjectural = k == 0 || random.nextInt(3) == 0;
				data.append(":S").append(c % 5).append(conjectural ? " :supposes " : " :believes ").append(world).append(" .\nGRAPH ").append(world).append(" { :W").append(c).append(" :p1 :A").append(k).append(" ");
				if (random.nextInt(4) == 0) {
					data.append("; :p4 ").append(random.nextInt(9)).append(' ');
				}
				data.append("}\n");
			}
		}
		if (config.contradictsReality()) {
			// a conjecture and a belief that say something else than the reality at a plain work
			int w = controversies + 3;
			data.append(":W").append(w).append(" :p1 :Rx .\n:S0 :supposes :Cx1 .\nGRAPH :Cx1 { :W").append(w).append(" :p1 :Other }\n:S1 :believes :Cx2 .\nGRAPH :Cx2 { :W").append(w).append(" :p1 :Another }\n");
		}
		if (config.illTyped()) {
			// a conjecture whose statement is not valid with the schema of the shared world (an integer range with a word), and a belief that is not
			data.append(":S2 :supposes :Cy1 .\nGRAPH :Cy1 { :W1 :p5 \"abc\" }\n:S3 :believes :Cy2 .\nGRAPH :Cy2 { :W2 :p5 \"abc\" }\n");
		}
		if (config.selfViolating()) {
			// a conjecture that violates the shape of the shared world by itself (two values of a property with a maximum of one)
			data.append(":S4 :supposes :Cz1 .\nGRAPH :Cz1 { :W3 :p1 :Z1 , :Z2 }\n");
		}
		if (config.dependencies()) {
			for (int d = 0; d < 3; d++) {
				// a dependency: a conjecture that accepts a candidate (conjectural or doxastic) and says something about a work
				String donor = config.dependsOnConjecture() ? ":C" + d + "_0" : ":C" + d + "_" + (1 + random.nextInt(2));
				data.append(":S1 :supposes :D").append(d).append(" .\nGRAPH :D").append(d).append(" { :S1 :accepts ").append(donor).append(" . :W").append(d + 1).append(" :p2 :Vd").append(d).append(" }\n");
			}
		}
		if (config.negations()) {
			for (int t = 0; t < 3; t++) {
				data.append(":S").append(t).append(random.nextBoolean() ? " :believes " : " :supposes ").append(":T").append(t).append(" .\nGRAPH :T").append(t).append(" { :S").append(t).append(" :rejects :C").append(t).append("_0 }\n");
			}
		}
		return data.append("}").toString();
	}

	private record Outcome(String digest, long possible, long candidates, long sliced, long bare) {
	}

	private static Outcome run(String reasoner, String data, String index, String nested, String lazy) {
		String[][] keys = { { WorldIndex.PROPERTY, index }, { WorldIndex.MINIMUM_PROPERTY, "8" }, { WorldIndex.NESTED_PROPERTY, nested }, { LazyLevel.PROPERTY, lazy } };
		String[] before = new String[keys.length];
		for (int i = 0; i < keys.length; i++) {
			before[i] = System.getProperty(keys[i][0]);
			if (keys[i][1] == null) {
				System.clearProperty(keys[i][0]);
			} else {
				System.setProperty(keys[i][0], keys[i][1]);
			}
		}
		DecDataset dataset = new DecDataset(null, false, false, 120000, Measure20.reasoner(reasoner), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create(data)).execute();
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				// a list, not a set: a result that a pair writes twice (two worlds with the same name once told apart) is a result more
				java.util.ArrayList<String> out = new java.util.ArrayList<>();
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
				java.util.Collections.sort(out);
				EvaluationStats stats = dataset.evaluation().stats();
				return new Outcome(String.join("\n", out), stats.total(EvaluationStats.Counter.INDEX_NESTED_POSSIBLE), stats.total(EvaluationStats.Counter.INDEX_NESTED_CANDIDATES),
					stats.total(EvaluationStats.Counter.INDEX_SHACL_SLICED), stats.total(EvaluationStats.Counter.INDEX_BARE));
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
			for (int i = 0; i < keys.length; i++) {
				if (before[i] == null) {
					System.clearProperty(keys[i][0]);
				} else {
					System.setProperty(keys[i][0], before[i]);
				}
			}
		}
	}

	private static final java.util.Map<String, Long> BARE = new java.util.concurrent.ConcurrentHashMap<>();

	private static Outcome same(String reasoner, long seed, int controversies, Config config) {
		String data = dataset(seed, controversies, config);
		String label = reasoner + " " + config + " seed " + seed;
		Outcome today = run(reasoner, data, "false", "false", null);
		Outcome on = run(reasoner, data, "true", "true", null);
		Outcome verify = run(reasoner, data, "verify", "true", null);
		assertEquals(today.digest(), on.digest(), "index on: " + label);
		assertEquals(today.digest(), verify.digest(), "index verify: " + label);
		BARE.merge(reasoner + "/" + config.shapes(), on.bare(), Long::sum);
		System.err.println("CASE " + label + " lines " + today.digest().lines().count() + " disagree " + today.digest().lines().filter(l -> l.contains("disagreesWith")).count() + " report " + today.digest().lines().filter(l -> l.contains("?comp")).count()
			+ " bare " + on.bare() + " candidates " + on.candidates() + " of " + on.possible());
		return on;
	}

	private static void cases(java.util.function.Function<String, Config> config, int seeds) {
		for (String shapes : List.of("list", "off", "none")) {
			for (long seed = 1; seed <= seeds; seed++) {
				same("rdfs", seed, 10, config.apply(shapes));
			}
		}
	}

	/** Rule N1: the levels below the root are indexed; the candidates of a controversy, the circular counterparts of the conjectures and nothing else. */
	@Test
	void theLevelsBelowTheRootAreTheCycleOfToday() {
		cases(shapes -> new Config(shapes, false, false, false, false, false, false), 3);
		System.err.println("BARE " + BARE);
		assertTrue(BARE.getOrDefault("rdfs/list", 0L) > 0, "a circular counterpart was taken for a clean world: " + BARE);
	}

	/** Rule S1 with the context: a candidate and a belief that say something else than the reality at a work are listed with every conjecture that receives it. */
	@Test
	void whatContradictsTheRealityIsListedWithTheWorldsThatReceiveIt() {
		cases(shapes -> new Config(shapes, true, false, false, false, false, false), 3);
	}

	/** Rule C1: a circular counterpart whose statement does not hold with the schema of its level (an integer range with a word) is not a clean world: it is listed with every world. */
	@Test
	void aCircularCounterpartThatDoesNotHoldWithTheSchemaIsListedWithEveryWorld() {
		cases(shapes -> new Config(shapes, false, true, false, false, false, false), 3);
	}

	/** Rule C2: a circular counterpart that violates a shape by itself (it has no shape of its own, the shapes of a pair with it are the other's) is listed with every world. */
	@Test
	void aCircularCounterpartThatViolatesAShapeByItselfIsListedWithEveryWorld() {
		cases(shapes -> new Config(shapes, false, false, true, false, false, false), 3);
	}

	/** Dependencies and negations, with every odd candidate at once: the levels the dependencies and the negations make are indexed too. */
	@Test
	void dependenciesAndNegationsGiveTheAnswersOfTheCycleOfToday() {
		cases(shapes -> new Config(shapes, true, true, true, true, true, true), 2);
		cases(shapes -> new Config(shapes, true, false, false, true, true, false), 2);
	}

	/** The counterexample of E09-T073: a world that holds the reality through the world it accepts, and a belief that says something else than the reality at a node: they are paired, as today. */
	@Test
	void aWorldThatHoldsTheRealityIsPairedWithABeliefThatContradictsIt() {
		for (String reasoner : List.of("rdfs", "mini")) {
			for (boolean conjectural : List.of(true, false)) {
				StringBuilder data = new StringBuilder(PREFIXES).append("INSERT DATA {\n:believes a dec:doxasticPredicate . :supposes a dec:conjecturalPredicate . :accepts a dec:epistemicPredicate . :sh a dec:sharedWorld . [] dec:checkInconsistencies true .\n");
				data.append("GRAPH :sh { :p1 a owl:FunctionalProperty . ").append(shape("S1", "p1", "sh:maxCount 1")).append(" }\n");
				for (int w = 0; w < 14; w++) {
					data.append(":W").append(w).append(" :p2 :V").append(w % 3).append(" .\n");
				}
				data.append(":W0 :p1 :R0 .\n:S :believes :Against .\nGRAPH :Against { :W0 :p1 :Other }\n:S :supposes :Against2 .\nGRAPH :Against2 { :W0 :p1 :Other2 }\n");
				data.append(":S :").append(conjectural ? "supposes" : "believes").append(" :Donor .\nGRAPH :Donor { :W5 :p2 :Vx }\n");
				for (int i = 0; i < 10; i++) {
					data.append(":S :supposes :C").append(i).append(" .\nGRAPH :C").append(i).append(" { :W").append(i + 1).append(" :p1 :A").append(i).append(" }\n");
				}
				data.append(":S :supposes :Dep .\nGRAPH :Dep { :S :accepts :Donor . :W6 :p2 :Vy }\n}");
				Outcome today = run(reasoner, data.toString(), "false", "false", null);
				Outcome on = run(reasoner, data.toString(), "true", "true", null);
				Outcome verify = run(reasoner, data.toString(), "verify", "true", null);
				System.err.println("HOLDER " + reasoner + " " + conjectural + " disagree: " + today.digest().lines().filter(l -> l.contains("disagreesWith")).map(l -> l.replaceAll("urn:example:", ":")).toList());
				if (conjectural) {
					assertTrue(today.digest().lines().anyMatch(l -> l.contains("disagreesWith") && l.contains(":Dep") && l.contains(":Against2")), "the world that holds the reality disagrees with the conjecture against it: " + today.digest());
				}
				assertEquals(today.digest(), on.digest(), reasoner + " " + conjectural);
				assertEquals(today.digest(), verify.digest(), reasoner + " verify " + conjectural);
			}
		}
	}

	/**
	 * Rules R1 and R2: the names of the controls told without the index and the levels made when the qualifications of a graph are written give the answers of the tree made at once with the names of the index
	 * ({@code dec.opt.lazyShape=false} is the cycle of today), with the reasoners that do not use the world index too.
	 */
	@Test
	void theNamesWithoutTheIndexGiveTheAnswersOfTheTreeMadeAtOnce() {
		for (String reasoner : List.of("rdfs", "mini")) {
			for (long seed = 1; seed <= 2; seed++) {
				for (Config config : List.of(new Config("list", true, false, false, true, true, true), new Config("none", false, false, false, true, true, false))) {
					String data = dataset(seed, 12, config);
					String before = System.getProperty(LazyLevel.SHAPE_PROPERTY);
					System.setProperty(LazyLevel.SHAPE_PROPERTY, "false");
					Outcome today;
					try {
						today = run(reasoner, data, "false", "false", "false");
					} finally {
						if (before == null) {
							System.clearProperty(LazyLevel.SHAPE_PROPERTY);
						} else {
							System.setProperty(LazyLevel.SHAPE_PROPERTY, before);
						}
					}
					Outcome lazy = run(reasoner, data, "true", "true", "true");
					assertEquals(today.digest(), lazy.digest(), reasoner + " " + config + " seed " + seed);
				}
			}
		}
	}

	/** The cases that only the lazy levels reach: the levels made when read, with the index. */
	@Test
	void theLevelsMadeWhenReadGiveTheAnswersOfTheTreeMadeAtOnce() {
		for (long seed = 1; seed <= 2; seed++) {
			String data = dataset(seed, 10, new Config("list", true, false, false, true, true, true));
			Outcome tree = run("rdfs", data, "false", "false", "false");
			Outcome lazy = run("rdfs", data, "true", "true", "true");
			assertEquals(tree.digest(), lazy.digest(), "seed " + seed);
		}
	}
}
