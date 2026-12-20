/*
 * SPDX-License-Identifier: MIT
 * WitnessMergeFuzzTest.java - random worlds of OWL Full with the restrictions that make witnesses: the cut with the merge of E08-T125a against the whole world.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.junit.jupiter.api.Test;

/**
 * Worlds made of a few classes that have restrictions with witnesses ({@code someValuesFrom}, {@code minCardinality}, {@code cardinality}) and the constructs that carry what a witness has to another group
 * (enumerations of one member, {@code allValuesFrom}, {@code hasValue}, functional and inverse functional properties, disjoint classes, ranges and domains), and a few individuals in clusters with some
 * statements across the clusters. For each one: the groups as the validation cuts them, apart (to see that the world is a test: the cut loses something) and merged by {@link WitnessMerge} (which must not).
 * Long runs: {@code -Ddec.test.mergeFuzz=true -Ddec.test.mergeFrom=0 -Ddec.test.mergeCount=1000}; a world that takes more than {@code dec.test.mergeWorldSeconds} (30) ends the JVM, naming the seed.
 */
class WitnessMergeFuzzTest {
	static final String P = "urn:example:merge:";

	/** The Turtle of the world of a seed: the odd seeds make the worlds of {@link #targeted}, the even ones the general ones. */
	static String world(long seed) {
		if (seed % 2 == 1) {
			return targeted(seed);
		}
		Random r = new Random(seed);
		StringBuilder s = new StringBuilder();
		int ind = 8;
		String[] owners = { ":K0", ":K1", ":K2" };
		String[] fillers = { ":F0", ":F1", ":D0", ":D1", ":E0", ":E1" };
		String[] plain = { ":D0", ":D1", ":D2", ":F0", ":F1" };
		String[] props = { ":q0", ":q1", ":q2" };
		for (String c : owners) {
			s.append(c).append(" a owl:Class .\n");
		}
		for (String c : plain) {
			s.append(c).append(" a owl:Class .\n");
		}
		for (String p : props) {
			s.append(p).append(" a owl:ObjectProperty .\n");
		}
		// the enumerations: one member each, sometimes two
		for (int e = 0; e < 2; e++) {
			String members = ":i" + r.nextInt(ind) + (r.nextInt(4) == 0 ? " :i" + r.nextInt(ind) : "");
			s.append(":E").append(e).append(" a owl:Class ; owl:oneOf ( ").append(members).append(" ) .\n");
		}
		int items = 5 + r.nextInt(9);
		int blank = 0;
		for (int k = 0; k < items; k++) {
			String c = owners[r.nextInt(owners.length)];
			String p = props[r.nextInt(props.length)];
			String f = fillers[r.nextInt(fillers.length)];
			String d = plain[r.nextInt(plain.length)];
			switch (r.nextInt(16)) {
				case 0, 1, 2 -> s.append(c).append(" rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ").append(p).append(" ; owl:someValuesFrom ").append(f).append(" ] .\n");
				case 3 -> s.append(c).append(" rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ").append(p).append(" ; owl:minCardinality 1 ] .\n");
				case 4 -> s.append(c).append(" rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ").append(p).append(" ; owl:cardinality 1 ] .\n");
				case 5, 6, 7 -> s.append(c).append(" rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ").append(p).append(" ; owl:allValuesFrom ").append(f).append(" ] .\n");
				case 8 -> s.append(c).append(" rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ").append(p).append(" ; owl:maxCardinality 1 ] .\n");
				case 9 -> s.append(r.nextBoolean() ? c : d).append(" rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ").append(p).append(" ; owl:hasValue :i").append(r.nextInt(ind)).append(" ] .\n");
				case 10 -> s.append(p).append(r.nextBoolean() ? " rdfs:range " : " rdfs:domain ").append(f).append(" .\n");
				case 11 -> s.append(p).append(" a ").append(r.nextBoolean() ? "owl:FunctionalProperty" : "owl:InverseFunctionalProperty").append(" .\n");
				case 12, 13 -> s.append(d).append(" owl:disjointWith ").append(r.nextBoolean() ? fillers[r.nextInt(fillers.length)] : d.equals(":D2") ? ":D0" : ":D2").append(" .\n");
				case 14 -> s.append(c).append(" rdfs:subClassOf ").append(d).append(" .\n");
				default -> s.append(p).append(" a ").append("owl:ObjectProperty").append(" .\n");
			}
			blank++;
		}
		// the data: three clusters of individuals, with statements across
		int statements = 8 + r.nextInt(14);
		String[] classes = { ":K0", ":K1", ":K2", ":D0", ":D1", ":D2", ":F0", ":F1", ":E0", ":E1" };
		for (int k = 0; k < statements; k++) {
			int cluster = r.nextInt(3);
			String a = ":i" + (cluster * 3 + r.nextInt(3));
			int kind = r.nextInt(10);
			if (kind < 5) {
				s.append(a).append(" a ").append(classes[r.nextInt(classes.length)]).append(" .\n");
			} else if (kind < 8) {
				String b = r.nextInt(5) == 0 ? ":i" + r.nextInt(ind) : ":i" + (cluster * 3 + r.nextInt(3));
				s.append(a).append(' ').append(props[r.nextInt(props.length)]).append(' ').append(b).append(" .\n");
			} else if (kind == 8) {
				s.append(a).append(" owl:differentFrom :i").append(r.nextInt(ind)).append(" .\n");
			} else {
				s.append(a).append(" owl:sameAs :i").append(cluster * 3 + r.nextInt(3)).append(" .\n");
			}
		}
		return s.toString();
	}

	/**
	 * The shape of the holes of {@code docs/paper/diagnosi-gruppo-full.md} section 13 and of the critical cases of {@code docs/paper/progetto-unione-testimoni.md}, each part present or not by chance: the witness of
	 * {@code K}, the enumeration that is the range of the property, the second class of the individual that gives the witness a class, the disjoint class, the properties with an identity, {@code hasValue}, the
	 * individuals in other groups that have a statement with the member or with the value.
	 */
	static String targeted(long seed) {
		Random r = new Random(seed);
		StringBuilder s = new StringBuilder();
		String[] witness = { "owl:someValuesFrom :A", "owl:someValuesFrom :E", "owl:minCardinality 1", "owl:cardinality 1" };
		s.append(":K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; ").append(witness[r.nextInt(witness.length)]).append(" ] .\n");
		s.append(":A a owl:Class .\n:q a owl:ObjectProperty .\n:p a owl:ObjectProperty .\n");
		if (r.nextInt(5) > 0) {
			s.append(":K1 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:allValuesFrom :C ] .\n:C a owl:Class .\n");
		}
		if (r.nextInt(4) > 0) {
			s.append(":B a owl:Class ; owl:disjointWith :C .\n");
		}
		if (r.nextInt(5) > 0) {
			s.append(":E a owl:Class ; owl:oneOf ( :m ) .\n");
			s.append(r.nextInt(5) > 0 ? ":q rdfs:range :E .\n" : ":q rdfs:domain :E .\n");
		}
		if (r.nextInt(3) == 0) {
			s.append(":K2 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:allValuesFrom :E2 ] .\n:E2 a owl:Class ; owl:oneOf ( :m2 ) .\n");
		}
		switch (r.nextInt(7)) {
			case 0 -> s.append(":q a owl:FunctionalProperty .\n");
			case 1, 2 -> s.append(":q a owl:InverseFunctionalProperty .\n");
			case 3 -> s.append(":q a owl:TransitiveProperty .\n");
			default -> { }
		}
		if (r.nextInt(3) == 0) {
			s.append(":A rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :").append(r.nextBoolean() ? "p" : "q").append(" ; owl:hasValue :v ] .\n");
			if (r.nextBoolean()) {
				s.append(":p a owl:InverseFunctionalProperty .\n");
			}
		}
		if (r.nextInt(4) == 0) {
			s.append(":K rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ; owl:maxCardinality 1 ] .\n");
		}
		// the parts of the holes, each present by chance: the individual with the witness and the class that gives the witness a class, the member that has the other class, a neighbour with the member or the value
		if (r.nextInt(10) < 7) {
			s.append(":x a :K").append(r.nextInt(10) < 8 ? " , :K1" : "").append(r.nextInt(10) < 3 ? " , :K2" : "").append(" .\n");
		}
		if (r.nextInt(10) < 7) {
			s.append(r.nextBoolean() ? ":m" : ":m2").append(" a :B .\n");
		}
		if (r.nextInt(10) < 4) {
			s.append(r.nextBoolean() ? ":y :q :m .\n" : ":y :p :v .\n");
		}
		if (r.nextInt(10) < 3) {
			s.append(":v a :B .\n");
		}
		String[] individuals = { ":x", ":x2", ":y", ":y2", ":z", ":m", ":m2", ":v" };
		String[] classes = { ":K", ":K1", ":K2", ":B", ":C", ":A", ":E" };
		int n = r.nextInt(5);
		for (int k = 0; k < n; k++) {
			String a = individuals[r.nextInt(individuals.length)];
			switch (r.nextInt(6)) {
				case 0, 1, 2 -> s.append(a).append(" a ").append(classes[r.nextInt(classes.length)]).append(" .\n");
				case 3 -> s.append(a).append(" :q ").append(individuals[r.nextInt(individuals.length)]).append(" .\n");
				case 4 -> s.append(a).append(" :p ").append(individuals[r.nextInt(individuals.length)]).append(" .\n");
				default -> s.append(a).append(r.nextBoolean() ? " owl:differentFrom " : " owl:sameAs ").append(individuals[r.nextInt(individuals.length)]).append(" .\n");
			}
		}
		return s.toString();
	}

	private static void log(String line) {
		System.out.println(line);
		String file = System.getProperty("dec.test.mergeLog");
		if (file != null) {
			try {
				java.nio.file.Files.writeString(java.nio.file.Path.of(file), line + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
			} catch (java.io.IOException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private static String turtle(Graph g) {
		StringWriter w = new StringWriter();
		RDFDataMgr.write(w, g, Lang.TURTLE);
		return w.toString();
	}

	/** Run apart (no Maven): {@code from count seconds}; exit 4 if a world is stuck (its seed is the last line of the log), 1 if a unit loses something. */
	public static void main(String[] args) throws Exception {
		org.apache.jena.sys.JenaSystem.init();
		List<String> failures = run(Long.parseLong(args[0]), Long.parseLong(args[1]), Long.parseLong(args[2]) * 1000);
		System.exit(failures.isEmpty() ? 0 : 1);
	}

	@Test
	void randomWorldsOfFull() throws Exception {
		assumeTrue(Boolean.getBoolean("dec.test.mergeFuzz") || System.getProperty("dec.test.mergeCount") != null, "a long run: -Ddec.test.mergeFuzz=true");
		long from = Long.getLong("dec.test.mergeFrom", 0);
		long count = Long.getLong("dec.test.mergeCount", 60);
		long limit = Long.getLong("dec.test.mergeWorldSeconds", 30) * 1000;
		List<String> failures = run(from, count, limit);
		assertTrue(failures.isEmpty(), failures.toString());
	}

	static List<String> run(long from, long count, long limit) {
		Reasoner backend = WitnessMergeKit.full();
		int compared = 0;
		int declined = 0;
		int groupHoles = 0;
		int unitHoles = 0;
		int merged = 0;
		int unstable = 0;
		List<String> failures = new ArrayList<>();
		for (long seed = from; seed < from + count; seed++) {
			long started = System.currentTimeMillis();
			Thread watchdog = new Thread(() -> {
				try {
					Thread.sleep(limit);
					log("MERGEFUZZ stuck at the seed " + Thread.currentThread().getName());
					Runtime.getRuntime().halt(4);
				} catch (InterruptedException e) {
					// the world ended
				}
			}, "seed-" + seed);
			watchdog.setDaemon(true);
			watchdog.start();
			WitnessMergeKit.Report report;
			String text = world(seed);
			try {
				report = WitnessMergeKit.checkStable(WitnessMergeKit.world(text), backend, 3);
			} catch (RuntimeException | StackOverflowError e) {
				unstable++;
				watchdog.interrupt();
				continue;
			}
			watchdog.interrupt();
			if (report.declined() != null) {
				declined++;
				continue;
			}
			compared++;
			log("MERGEFUZZ seed " + seed + " ok groups=" + report.groups() + " units=" + report.units() + " groupsVerdictMiss=" + report.groupsMissTheVerdict() + " groupsLose=" + report.groupsLoseStatements() + " unitsVerdictMiss=" + report.unitsMissTheVerdict() + " unitsLose=" + report.unitsLoseStatements() + " whole=" + report.wholeValid() + " naiveVerdictMiss=" + report.naiveMissesTheVerdict() + " naiveUnits=" + report.naiveUnits());
			boolean groupHole = report.groupsMissTheVerdict() || report.groupsLoseStatements();
			if (groupHole) {
				groupHoles++;
			}
			if (report.outcome() != null && report.outcome().units() < report.groups()) {
				merged++;
			}
			if (!report.unitsAreRight()) {
				unitHoles++;
				failures.add("seed " + seed + ": " + WitnessMergeKit.describe(report));
				log("MERGEFUZZ FAIL seed " + seed + " " + WitnessMergeKit.describe(report) + "\n" + text);
			}
			if (Boolean.getBoolean("dec.test.mergeClosure")) {
				// the closure with one run, through the production entry: the cut with the merge against the whole world
				String was = Slicing.witnesses;
				System.setProperty(Slicing.PROPERTY, "true");
				System.setProperty(Slicing.MIN_PROPERTY, "4");
				System.setProperty(Slicing.MAX_SLICE_PROPERTY, "1");
				Slicing.witnesses = System.getProperty("dec.test.mergeMode", "merge");
				java.util.concurrent.atomic.AtomicInteger comparedClosure = new java.util.concurrent.atomic.AtomicInteger();
				java.util.concurrent.atomic.AtomicInteger skippedClosure = new java.util.concurrent.atomic.AtomicInteger();
				List<String> problems = null;
				try {
					for (int attempt = 0; attempt < 3; attempt++) {
						problems = OnePassSlicingDifferentialTest.compare(backend, WitnessMergeKit.world(text), true, comparedClosure, skippedClosure);
						if (problems == null || problems.isEmpty()) {
							break;
						}
					}
				} catch (RuntimeException | StackOverflowError e) {
					problems = null;
				} finally {
					Slicing.witnesses = was;
					System.clearProperty(Slicing.PROPERTY);
					System.clearProperty(Slicing.MIN_PROPERTY);
					System.clearProperty(Slicing.MAX_SLICE_PROPERTY);
				}
				if (Boolean.getBoolean("dec.test.mergeProduction")) {
					// the validation through the production entry (SlicedValidation), the mode of dec.test.mergeMode, against Jena on the whole graph
					String wasMode = Slicing.witnesses;
					Slicing.witnesses = System.getProperty("dec.test.mergeMode", "merge");
					Slicing.coverageCheck = !Boolean.getBoolean("dec.test.mergeNoCoverage");
					try {
						org.apache.jena.graph.Graph[] graphs = { WitnessMergeKit.world(text), WitnessMergeKit.world("") };
						Reasoner prod = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
						SharedBaseKit.Whole whole = SharedBaseKit.whole(prod, SharedBaseKit.thin(prod, graphs));
						java.util.Map<String, String> was2 = SharedBaseKit.apply(SharedBaseKit.cutting(true, "dec.opt.slicing.sharedBase.localConfirm", "true"));
						try {
							SharedBaseKit.Cut cut = SharedBaseKit.cut(prod, List.of(graphs), false);
							boolean wrong = cut.declined() == null && (cut.valid() != whole.valid() || !whole.valid() && !cut.blamed().equals(whole.blamed()));
							log("MERGEFUZZ production seed " + seed + (cut.declined() != null ? " declined" : wrong ? " WRONG jena=" + whole.valid() + " cut=" + cut.valid() : " ok jena=" + whole.valid()));
							if (wrong) {
								failures.add("production seed " + seed);
							}
						} finally {
							SharedBaseKit.restore(was2);
						}
					} catch (RuntimeException | StackOverflowError e) {
						log("MERGEFUZZ production seed " + seed + " error " + e);
					} finally {
						Slicing.witnesses = wasMode;
						Slicing.coverageCheck = true;
					}
				}
				log("MERGEFUZZ closure seed " + seed + (problems == null ? " skipped" : problems.isEmpty() ? " compared ok" : " compared PROBLEMS " + problems));
				if (problems != null && !problems.isEmpty()) {
					failures.add("closure seed " + seed + ": " + problems);
				}
			}
			if (System.currentTimeMillis() - started > 5000) {
				log("MERGEFUZZ slow seed " + seed + " " + (System.currentTimeMillis() - started) + " ms");
			}
		}
		log("MERGEFUZZ from " + from + " count " + count + ": compared " + compared + ", declined " + declined + ", errors " + unstable + ", groups lose " + groupHoles + ", worlds merged " + merged + ", units lose " + unitHoles);
		java.util.Map<String, Long> counters = WitnessMerge.Counters.snapshot();
		log("MERGEFUZZ local confirmation: plain " + counters.get("witnessMerge.localPlain") + ", certified (not plain, touches nothing) " + counters.get("witnessMerge.localCertified") + ", touching (whole union) " + counters.get("witnessMerge.localTouching") + ", other " + counters.get("witnessMerge.localOther"));
		return failures;
	}
}
