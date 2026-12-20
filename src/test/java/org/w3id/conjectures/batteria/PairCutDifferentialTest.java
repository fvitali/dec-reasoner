/*
 * SPDX-License-Identifier: MIT
 * PairCutDifferentialTest.java - the cut of the comparisons between worlds does not change the answers.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.CLOSED_WINGS;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Mix;

/**
 * {@code PairCut} spares the backend the question about the union of two worlds that no rule can join. The system property {@code dec.noPairCut=true} turns it off and is the
 * reference: for every base reasoner and every value of {@code dec:useCounterparts}, the default graph, every named graph, every counterpart, the diagnoses
 * ({@code dec:disagreesWith}, {@code dec:delusionalWorld}, {@code dec:inconsistentWorld}), the report and the circles are the same with the cut and without it, on
 * <ul>
 * <li>cases written so that a hub, a term that several worlds mention, <b>carries</b> a clash that only the union of two worlds has: two disjoint classes for an individual, two
 * values of a functional property, an identity and a difference, a literal that the range of the other world does not accept, a restriction on a value, an inverse functional
 * property, a cardinality, an enumeration, a chain of a transitive property;</li>
 * <li>cases where a hub is mentioned by many worlds and <b>does not</b> carry any (the cut must not change them either, and it happens: {@code PairCutTest} counts it);</li>
 * <li>the random datasets of the batteries, and random worlds that draw their facts and their schema from the same few terms, so that the worlds share them in every way.</li>
 * </ul>
 * The property is read when an evaluation begins, so it is true for the whole time the reference dataset works; the datasets run one after the other, as the property is global
 * (it changes the cost, never an answer, so the other tests do not notice it).
 */
@Tag("incrementale")
class PairCutDifferentialTest {
	static {
		CheckDatasets.prepareJena();
	}

	/**
	 * The comparison is between two loads of the same data, and needs an answer that is the same every time. One run of OWL Micro is not: on the same statements it gives, from one load to the
	 * next, two different answers (the reflexive statements and the type {@code owl:Class} of a class, seed 9 of the random worlds; checked by comparing the statements given to the backend and what
	 * it returns), which is Jena's own, as Fuseki's, and the fixed point does not have it. So the option {@code dec.opt.fixedPoint} is switched on for the class.
	 */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	private static final int SEEDS = Integer.getInteger("paircut.seeds", 40);
	private static final String[] OPTIONS = { "auto", "true", "false" };
	private static final String SHARED = t(":sh a dec:sharedWorld");
	/** The reasoners to try, by name, separated by commas ({@code -Dpaircut.reasoners=OWL_FULL,OWL_MINI}); all of them by default. */
	private static final String ONLY = System.getProperty("paircut.reasoners", "");

	/** A hand-written dataset; the clash is what the union of two of its worlds has and neither has, or nothing. */
	record Case(String data, boolean carriesAClash) {
	}

	private static String believed(int n) {
		StringBuilder text = new StringBuilder();
		for (int i = 1; i <= n; i++) {
			text.append(t(":P" + i + " :believes :W" + i));
		}
		return text.toString();
	}

	private static Case hub(boolean clash, String shared, String... worlds) {
		StringBuilder data = new StringBuilder(GOV).append(CHECK).append(SHARED).append(world(":sh", shared)).append(believed(worlds.length));
		for (int i = 0; i < worlds.length; i++) {
			data.append(world(":W" + (i + 1), worlds[i]));
		}
		return new Case(data.toString(), clash);
	}

	static Map<String, Case> handwritten() {
		Map<String, Case> cases = new LinkedHashMap<>();
		String disjoint = t(":Bird owl:disjointWith :Fish");
		String functional = t(":born a owl:FunctionalProperty") + t(":Vinci owl:differentFrom :Florence");
		// the hub carries a clash
		cases.put("a hub with two disjoint classes", hub(true, disjoint, t(":Leo a :Bird"), t(":Leo a :Fish"), t(":Leo :likes :Art"), t(":Mona :by :Leo")));
		cases.put("a hub with two disjoint classes, the disjointness in one world", hub(true, "", t(":Bird owl:disjointWith :Fish") + t(":Leo a :Bird"), t(":Leo a :Fish"), t(":Mona :by :Leo")));
		cases.put("a hub with two values of a functional property", hub(true, functional, t(":Leo :born :Vinci"), t(":Leo :born :Florence"), t(":Leo :likes :Art")));
		cases.put("the same, with literals", hub(true, t(":age a owl:FunctionalProperty") + t(":age a owl:DatatypeProperty"), t(":Leo :age 67"), t(":Leo :age 68"), t(":Leo :likes :Art")));
		cases.put("an identity in one world and a difference in another",
			hub(true, "", t(":Leo owl:sameAs :Leonardo"), t(":Leo owl:differentFrom :Leonardo"), t(":Leonardo :likes :Art")));
		cases.put("an identity that a functional property makes against a difference", hub(true, functional + t(":Leo :born :Vinci"), t(":Leo :born :Florence"), t(":Leo :likes :Art")));
		cases.put("a literal that the range of another world does not accept", hub(true, "", t(":year rdfs:range xsd:integer"), t(":Mona :year \"unknown\""), t(":Mona :year 1503")));
		cases.put("a literal that the datatype property of another world does not accept", hub(true, "", t(":year a owl:DatatypeProperty"), t(":Mona :year :Y1503"), t(":Mona :likes :Art")));
		cases.put("a restriction on a value that an individual of another world meets",
			hub(true, t(":Famous owl:equivalentClass :ByLeo") + t(":Famous owl:disjointWith :Anon"), t(":ByLeo a owl:Restriction") + t(":ByLeo owl:onProperty :by") + t(":ByLeo owl:hasValue :Leo"),
				t(":Mona :by :Leo") + t(":Mona a :Anon"), t(":Last :by :Leo")));
		cases.put("an inverse functional property and two subjects of a hub",
			hub(true, t(":creatorOf a owl:InverseFunctionalProperty") + t(":Mona owl:differentFrom :Lady"), t(":Mona :creatorOf :Leo"), t(":Lady :creatorOf :Leo"), t(":Leo :likes :Art")));
		cases.put("a cardinality of one world against the values of another",
			hub(true, "", t(":Painting rdfs:subClassOf :OneAuthor") + t(":OneAuthor a owl:Restriction") + t(":OneAuthor owl:onProperty :author") + t(":OneAuthor owl:maxCardinality 0"),
				t(":Mona a :Painting") + t(":Mona :author :Leo"), t(":Last :author :Leo")));
		cases.put("an enumeration and a disjointness of one world against a class of another",
			hub(true, "", t(":Colour owl:equivalentClass :Primary") + t(":Primary owl:oneOf :PL0") + t(":PL0 rdf:first :red") + t(":PL0 rdf:rest :PL1") + t(":PL1 rdf:first :blue") + t(":PL1 rdf:rest rdf:nil") + t(":Colour owl:disjointWith :Shape") + t(":green a :Shape"), t(":green a :Colour"),
				t(":red a :Shape")));
		cases.put("a chain of a transitive property that a functional one denies",
			hub(true, t(":partOf a owl:TransitiveProperty") + t(":partOf a owl:FunctionalProperty") + t(":b owl:differentFrom :z"), t(":a :partOf :b"), t(":b :partOf :c"), t(":a :partOf :z")));
		cases.put("two disjoint classes that only a subclass relation joins",
			hub(true, disjoint + t(":Eel rdfs:subClassOf :Fish"), t(":Leo a :Bird"), t(":Leo a :Eel"), t(":Mona :by :Leo")));
		// the cases of the check of E08-T012b: terms of the vocabularies used as individuals, as objects and as subjects of schema, and written reflexive statements
		cases.put("a reflexive identity and a reflexive difference", hub(true, "", t(":b owl:sameAs :b"), t(":b owl:differentFrom :b")));
		cases.put("a reflexive subclass against a disjointness", hub(true, t(":Z owl:disjointWith :Y"), t(":Z rdfs:subClassOf :Z") + t(":a a :Z"), t(":a a :Y")));
		cases.put("schema about a property of the vocabulary", hub(true, t(":Z owl:disjointWith :Y"), t("rdfs:subClassOf rdfs:domain :Z"), t(":A rdfs:subClassOf :B") + t(":A a :Y")));
		for (String thing : List.of("rdfs:Resource", "owl:Thing", "rdf:Property")) {
			cases.put("a term of the vocabulary as the object of an inverse functional property: " + thing,
				hub(true, t(":p a owl:InverseFunctionalProperty") + t(":a owl:differentFrom :b"), t(":a :p " + thing), t(":b :p " + thing)));
		}
		// the hub does not carry any
		cases.put("a hub that many worlds cite", hub(false, disjoint + functional, t(":W1x :by :Leo"), t(":W2x :by :Leo"), t(":W3x :by :Leo"), t(":W4x :by :Leo"), t(":W5x :by :Leo")));
		cases.put("a hub with other properties in every world", hub(false, disjoint + functional, t(":Leo :likes :Art"), t(":Leo :hates :War"), t(":Leo :born :Vinci"), t(":Leo :lives :Milan")));
		cases.put("a hub with the same class in every world", hub(false, disjoint, t(":Leo a :Bird"), t(":Leo a :Bird"), t(":Leo a :Bird") + t(":Leo :likes :Art")));
		cases.put("a functional property on different subjects", hub(false, functional, t(":Leo :born :Vinci"), t(":Raf :born :Urbino"), t(":Mic :born :Caprese")));
		cases.put("the hub is the object of a functional property that is not inverse", hub(false, functional + t(":Raf owl:differentFrom :Leo"), t(":Leo :born :Vinci"), t(":Mona :born :Vinci"), t(":Last :born :Vinci")));
		cases.put("classes of a hub that nothing opposes", hub(false, disjoint, t(":Leo a :Painter"), t(":Leo a :Sculptor"), t(":Leo a :Engineer")));
		cases.put("a literal that its range accepts", hub(false, t(":year rdfs:range xsd:integer"), t(":Mona :year 1503"), t(":Last :year 1498")));
		cases.put("worlds with a schema that no other world uses", hub(false, "", t(":Bird owl:disjointWith :Fish") + t(":a a :Bird"), t(":Fish owl:disjointWith :Tree") + t(":b a :Fish"), t(":c a :Tree")));
		cases.put("closedFor with hubs", new Case(GOV + CHECK + CLOSED_WINGS + SHARED + world(":sh", t(":Leo :likes :Art")) + believed(3) + world(":W1", t(":Leo :wings 2"))
			+ world(":W2", t(":Raf :wings 0")) + world(":W3", t(":Leo :likes :Art")), false));
		cases.put("a conjecture and an epistemic world with a hub", new Case(GOV + CHECK + disjointInReality() + t(":P1 :supposes :W1") + t(":P2 :knows :W2") + t(":P3 :believes :W3")
			+ world(":W1", t(":Leo a :Fish")) + world(":W2", t(":Raf a :Fish")) + world(":W3", t(":Leo a :Bird")), true));
		return cases;
	}

	private static String disjointInReality() {
		return t(":Bird owl:disjointWith :Fish") + t(":Leo a :Bird");
	}

	/** A few terms, drawn again and again by the worlds: that is what makes the worlds share their individuals, properties and classes in every way. */
	static String random(long seed) {
		Random random = new Random(seed);
		List<String> schema = List.of(t(":C0 owl:disjointWith :C1"), t(":f0 a owl:FunctionalProperty"), t(":g0 a owl:InverseFunctionalProperty"), t(":t0 a owl:TransitiveProperty"),
			t(":inv0 owl:inverseOf :inv1"), t(":p0 rdfs:domain :C0"), t(":p1 rdfs:range :C1"), t(":C2 rdfs:subClassOf :C0"), t(":p0 rdfs:subPropertyOf :f0"), t(":year rdfs:range xsd:integer"),
			t(":i0 owl:differentFrom :i1"), t(":i2 owl:differentFrom :i3"), t(":C3 owl:equivalentClass :R0") + t(":R0 a owl:Restriction") + t(":R0 owl:onProperty :p1") + t(":R0 owl:hasValue :i0"),
			t(":C3 rdfs:subClassOf :R1") + t(":R1 a owl:Restriction") + t(":R1 owl:onProperty :p0") + t(":R1 owl:maxCardinality 1"), t(":C1 owl:oneOf :L0") + t(":L0 rdf:first :i0") + t(":L0 rdf:rest :L1") + t(":L1 rdf:first :i1") + t(":L1 rdf:rest rdf:nil"),
			t(":dp a owl:DatatypeProperty"), t(":C0 rdfs:subClassOf :R2") + t(":R2 a owl:Restriction") + t(":R2 owl:onProperty :p1") + t(":R2 owl:allValuesFrom :C1"));
		List<String> facts = List.of("J owl:sameAs J", "J owl:differentFrom J", "K rdfs:subClassOf K", "rdfs:subClassOf rdfs:domain C", "rdf:type rdfs:range C", "I :p0 R", "I :g0 R", "R :p1 I", "R owl:sameAs I",
			"I a C", "I :f0 I", "I :g0 I", "I :p0 I", "I :p1 I", "I :t0 I", "I :inv0 I", "I :inv1 I", "I owl:sameAs I", "I owl:differentFrom I", "I :f0 V",
			"I :year V", "I :dp V", "I :likes I");
		int worlds = 3 + random.nextInt(4);
		boolean sharedSchema = random.nextBoolean();
		StringBuilder data = new StringBuilder(GOV).append(CHECK).append(SHARED);
		StringBuilder shared = new StringBuilder();
		StringBuilder reality = new StringBuilder();
		StringBuilder cited = new StringBuilder();
		String[] predicates = { ":believes", ":believes", ":supposes", ":knows" };
		for (int i = 1; i <= worlds; i++) {
			cited.append(t(":P" + i + " " + predicates[random.nextInt(predicates.length)] + " :W" + i));
		}
		StringBuilder bodies = new StringBuilder();
		for (int i = 1; i <= worlds; i++) {
			StringBuilder body = new StringBuilder();
			int count = 1 + random.nextInt(4);
			for (int k = 0; k < count; k++) {
				body.append(t(fact(random, facts.get(random.nextInt(facts.size())))));
			}
			if (random.nextInt(3) == 0) {
				body.append(schema.get(random.nextInt(schema.size())));
			}
			bodies.append(world(":W" + i, body.toString()));
		}
		for (String piece : schema) {
			if (sharedSchema && random.nextInt(3) == 0) {
				shared.append(piece);
			}
		}
		for (int k = random.nextInt(4); k > 0; k--) {
			reality.append(t(fact(random, facts.get(random.nextInt(facts.size())))));
		}
		return data.append(world(":sh", shared.toString())).append(reality).append(cited).append(bodies).toString();
	}

	/** A statement from a template: {@code I} is an individual, {@code C} a class, {@code V} an individual or a literal, {@code R} a term of the vocabularies, {@code J} and {@code K} an
	 * individual or a class (or a term of the vocabularies) that stands again where the letter does, for the reflexive statements. */
	private static String fact(Random random, String template) {
		List<String> values = List.of(":i0", ":i1", ":i2", ":i3", "1500", "1498", "\"unknown\"");
		StringBuilder text = new StringBuilder();
		Map<String, String> same = new java.util.HashMap<>();
		for (String word : template.split(" ")) {
			text.append(switch (word) {
				case "I" -> ":i" + random.nextInt(4);
				case "C" -> ":C" + random.nextInt(4);
				case "V" -> values.get(random.nextInt(values.size()));
				case "R" -> List.of("rdfs:Resource", "owl:Thing", "rdf:Property", "rdfs:Class").get(random.nextInt(4));
				case "J" -> same.computeIfAbsent("J", k -> random.nextInt(3) == 0 ? "rdfs:Resource" : ":i" + random.nextInt(4));
				case "K" -> same.computeIfAbsent("K", k -> random.nextInt(3) == 0 ? "owl:Thing" : ":C" + random.nextInt(4));
				default -> word;
			}).append(' ');
		}
		return text.toString().trim();
	}

	static Stream<Arguments> configurations() {
		List<Arguments> all = new ArrayList<>();
		for (BaseReasoner reasoner : BaseReasoner.values()) {
			if (!ONLY.isEmpty() && !List.of(ONLY.split(",")).contains(reasoner.name())) {
				continue;
			}
			for (String option : OPTIONS) {
				for (String name : handwritten().keySet()) {
					all.add(Arguments.of(reasoner, option, name));
				}
			}
			all.add(Arguments.of(reasoner, "auto", "random worlds"));
			all.add(Arguments.of(reasoner, "true", "random worlds"));
			for (Mix mix : Mix.values()) {
				all.add(Arguments.of(reasoner, "auto", "random " + mix));
			}
		}
		return all.stream();
	}

	@ParameterizedTest(name = "{0} counterparts {1}: {2}")
	@MethodSource("configurations")
	void theCutDoesNotChangeTheAnswers(BaseReasoner reasoner, String option, String name) {
		synchronized (PairCutDifferentialTest.class) {
			List<String> problems = new ArrayList<>();
			if (name.equals("random worlds")) {
				int found = 0;
				for (long seed = 0; seed < SEEDS; seed++) {
					found += compare(reasoner, option, "seed " + seed, random(seed), problems) ? 1 : 0;
				}
				log(reasoner + " " + option + ": " + found + " of " + SEEDS + " random datasets have a disagreement or an inconsistency");
				if ((reasoner == BaseReasoner.OWL_FULL || reasoner == BaseReasoner.OWL_MINI || reasoner == BaseReasoner.OWL_MICRO) && SEEDS >= 20) {
					assertTrue(found >= 3, "the random datasets are too tame to compare anything: " + found + " of " + SEEDS);
				}
			} else if (name.startsWith("random ")) {
				Mix mix = Mix.valueOf(name.substring("random ".length()));
				for (long seed = 0; seed < SEEDS / 4; seed++) {
					Dataset dataset = IncrementalDifferentialTest.dataOf(mix, true, seed);
					compare(reasoner, option, "seed " + seed, GOV + CHECK + t(":C0 owl:disjointWith :C1") + t(":i0 a :C0") + IncrementalDifferentialTest.trig(dataset.pieces), problems);
				}
			} else {
				Case written = handwritten().get(name);
				compare(reasoner, option, name, written.data(), problems);
			}
			org.junit.jupiter.api.Assertions.assertTrue(problems.isEmpty(), problems.size() + " difference(s): " + problems.stream().limit(3).toList());
		}
	}

	/** Every case that carries a clash is found by at least one reasoner: the comparison above is not made on two answers without a diagnosis. */
	@org.junit.jupiter.api.Test
	void theCasesThatCarryAClashHaveOne() {
		synchronized (PairCutDifferentialTest.class) {
			List<String> silent = new ArrayList<>();
			for (Map.Entry<String, Case> entry : handwritten().entrySet()) {
				if (entry.getValue().carriesAClash() && !disagreement(BaseReasoner.OWL_FULL, entry.getKey()) && !disagreement(BaseReasoner.OWL_MINI, entry.getKey())
					&& !disagreement(BaseReasoner.OWL_MICRO, entry.getKey())) {
					silent.add(entry.getKey());
				}
			}
			assertTrue(silent.isEmpty(), "no OWL reasoner finds the clash of " + silent);
		}
	}

	private static boolean disagreement(BaseReasoner reasoner, String name) {
		try {
			Harness h = CheckDatasets.open(reasoner, "auto");
			h.load(handwritten().get(name).data());
			return flagged(h);
		} finally {
			CheckDatasets.closeAll();
		}
	}

	private static boolean flagged(Harness h) {
		return !h.rows("SELECT ?a ?b WHERE { ?a dec:disagreesWith ?b }").isEmpty() || !h.rows("SELECT ?a WHERE { ?a a dec:inconsistentWorld }").isEmpty()
			|| !h.rows("SELECT ?a WHERE { ?a a dec:delusionalWorld }").isEmpty();
	}

	/** Compares the answers with the cut and without it; returns whether the reference found a disagreement or an inconsistency. */
	private static boolean compare(BaseReasoner reasoner, String option, String name, String data, List<String> problems) {
		boolean[] found = new boolean[1];
		Map<String, Set<String>> reference = answers(reasoner, option, data, false, found);
		Map<String, Set<String>> normal = answers(reasoner, option, data, true, new boolean[1]);
		if (!reference.equals(normal)) {
			problems.add(name + ":" + IncrementalDifferentialTest.difference(reference, normal) + "\n" + data);
		}
		return found[0];
	}

	/** The counts go to the console and, if {@code -Dpaircut.log} names a file, to it. */
	private static void log(String line) {
		System.out.println(line);
		String file = System.getProperty("paircut.log");
		if (file != null) {
			try {
				java.nio.file.Files.writeString(java.nio.file.Path.of(file), line + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		}
	}

	/** The label of the blank node that a load makes of {@code [] dec:checkInconsistencies true} is new at every load: two loads of the same data are never equal with it. */
	private static Map<String, Set<String>> withoutLoadLabels(Map<String, Set<String>> answers) {
		Map<String, Set<String>> kept = new TreeMap<>();
		answers.forEach((graph, rows) -> {
			Set<String> shown = new TreeSet<>();
			rows.forEach(row -> shown.add(row.replaceAll("_:[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}", "_:loaded")));
			kept.put(graph, shown);
		});
		return kept;
	}

	/** Everything the dataset answers, with the cut as it is by default or off; an exception is an answer too. */
	private static Map<String, Set<String>> answers(BaseReasoner reasoner, String option, String data, boolean cut, boolean[] found) {
		if (!cut) {
			System.setProperty("dec.noPairCut", "true");
		}
		try {
			Harness h = CheckDatasets.open(reasoner, option);
			h.load(data);
			found[0] = flagged(h);
			return withoutLoadLabels(IncrementalDifferentialTest.everything(h));
		} catch (RuntimeException e) {
			Map<String, Set<String>> failed = new TreeMap<>();
			failed.put("exception", Set.of(e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replaceAll("\\s+", " ")));
			return failed;
		} finally {
			System.clearProperty("dec.noPairCut");
			CheckDatasets.closeAll();
		}
	}
}
