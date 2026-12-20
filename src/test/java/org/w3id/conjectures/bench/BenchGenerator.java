/*
 * SPDX-License-Identifier: MIT
 * BenchGenerator.java - documents how the synthetic measurement dataset of the benchmark was generated.
 */
package org.w3id.conjectures.bench;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import org.apache.jena.query.Dataset;
import org.apache.jena.riot.RDFDataMgr;

/**
 * Generates {@code dec-bench.trig} and {@code dec-bench-common.trig}, the two synthetic datasets of the measurements.
 *
 * <p>The generator only documents how the files were born: with the fixed seed it gives the same text every time, but
 * the measurements must load the files that are committed in {@code src/test/resources/bench}, never run this class.
 * Run it with the output folder as the only argument (for example from an IDE or with {@code java -cp} on the test
 * classpath).
 *
 * <p>Every statement is written once, with a flag telling whether the reasoner 1.0 can treat it; the two files come from
 * the same statements, the common one without the flagged-out ones, which the header of the file lists by category.
 */
public final class BenchGenerator {
	/** The fixed seed of the random choices. */
	static final long SEED = 20261127L;
	/** The namespace of the data, the empty prefix of the files. */
	static final String NS = "http://example.org/bench/";

	private static final String[] FIRST = { "Ada", "Alan", "Bruno", "Clara", "Dmitri", "Elena", "Felix", "Grace", "Hugo", "Irene",
		"Jonas", "Katia", "Leo", "Marta", "Nils", "Olga", "Pablo", "Quentin", "Rosa", "Stefan", "Tara", "Ugo", "Vera", "Walter" };
	private static final String[] LAST = { "Adler", "Bernard", "Castell", "Dumont", "Eriksen", "Fontana", "Grimaldi", "Hartmann",
		"Ivanova", "Jansen", "Kovac", "Lindqvist", "Moreau", "Novak", "Okafor", "Petrov", "Quinn", "Rossi", "Santos", "Tanaka",
		"Ullmann", "Varga", "Weber", "Yilmaz" };
	private static final String[] ADJECTIVES = { "Silent", "Golden", "Broken", "Hidden", "Last", "First", "Distant", "Burning",
		"Frozen", "Crimson", "Quiet", "Endless", "Lost", "Wild", "Hollow", "Bright", "Secret", "Forgotten", "Narrow", "Restless" };
	private static final String[] NOUNS = { "Garden", "River", "Letter", "Harbour", "Mirror", "Winter", "Bridge", "Voyage",
		"Orchard", "Tower", "Season", "Island", "Window", "Portrait", "Machine", "Song", "Road", "Empire", "Library", "Storm" };
	private static final String[][] CITIES = { { "France", "Paris", "Lyon", "Marseille" }, { "Italy", "Rome", "Milan", "Bologna", "Turin" },
		{ "Germany", "Berlin", "Munich", "Hamburg" }, { "Spain", "Madrid", "Barcelona", "Seville" }, { "Poland", "Warsaw", "Krakow" },
		{ "Austria", "Vienna", "Graz" }, { "Netherlands", "Amsterdam", "Utrecht" }, { "Sweden", "Stockholm", "Uppsala" },
		{ "Portugal", "Lisbon", "Porto" }, { "Greece", "Athens", "Thessaloniki" }, { "Hungary", "Budapest" },
		{ "Ireland", "Dublin", "Cork" }, { "Norway", "Oslo", "Bergen" }, { "Belgium", "Brussels", "Ghent" }, { "Denmark", "Copenhagen" } };
	private static final String[] CLASSES_OF_PERSON = { "Scientist", "Writer", "Painter", "Director", "Politician" };

	/** A statement of the file, and whether the reasoner 1.0 understands it. */
	private record Line(String text, String removedBecause) {
		boolean common() {
			return removedBecause == null;
		}
	}

	/** One of the worlds: its name, the citing predicate that gives its type, and where it is cited. */
	private record World(String name, String kind, String parent, int index) {}

	private final Random rnd = new Random(SEED);
	/** The statements of every graph, in order; the key {@code ""} is the default graph. */
	private final Map<String, List<Line>> graphs = new LinkedHashMap<>();
	private final List<String> persons = new ArrayList<>();
	private final List<String> works = new ArrayList<>();
	private final List<String> workClass = new ArrayList<>();
	private final List<String> cities = new ArrayList<>();
	private final List<String> countries = new ArrayList<>();
	private final List<String> events = new ArrayList<>();
	private final List<String> organisations = new ArrayList<>();
	private final Map<String, String> isbns = new LinkedHashMap<>();
	private final List<World> worlds = new ArrayList<>();
	private int blank;
	private int tripleTerms;
	private int reifications;
	private int circles;

	/**
	 * Writes the two files into the folder given as the only argument and prints their figures.
	 *
	 * @param args the output folder
	 * @throws IOException if a file cannot be written
	 */
	public static void main(String[] args) throws IOException {
		Path folder = Path.of(args[0]);
		BenchGenerator generator = new BenchGenerator();
		generator.build();
		Files.writeString(folder.resolve("dec-bench.trig"), generator.render(false), StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("dec-bench-common.trig"), generator.render(true), StandardCharsets.UTF_8);
		System.out.println(generator.figures(folder));
	}

	private void add(String graph, String text, String removedBecause) {
		graphs.computeIfAbsent(graph, g -> new ArrayList<>()).add(new Line(text, removedBecause));
	}

	private void add(String graph, String text) {
		add(graph, text, null);
	}

	private static String pick(Random random, List<String> list) {
		return list.get(random.nextInt(list.size()));
	}

	// ---- the universe: persons, works, places, events, schema

	private void build() {
		schema();
		places();
		persons();
		worksAndEvents();
		identity();
		declarations();
		worlds();
	}

	private void schema() {
		String[] lines = {
			":Agent a owl:Class .", ":Person a owl:Class ; rdfs:subClassOf :Agent .", ":Organisation a owl:Class ; rdfs:subClassOf :Agent .",
			":Scientist a owl:Class ; rdfs:subClassOf :Person .", ":Writer a owl:Class ; rdfs:subClassOf :Person .",
			":Painter a owl:Class ; rdfs:subClassOf :Person .", ":Director a owl:Class ; rdfs:subClassOf :Person .",
			":Politician a owl:Class ; rdfs:subClassOf :Person .", ":University a owl:Class ; rdfs:subClassOf :Organisation .",
			":Work a owl:Class .", ":Book a owl:Class ; rdfs:subClassOf :Work .", ":Film a owl:Class ; rdfs:subClassOf :Work .",
			":Painting a owl:Class ; rdfs:subClassOf :Work .", ":Place a owl:Class .", ":City a owl:Class ; rdfs:subClassOf :Place .",
			":Country a owl:Class ; rdfs:subClassOf :Place .", ":Event a owl:Class .", ":Conference a owl:Class ; rdfs:subClassOf :Event .",
			":Festival a owl:Class ; rdfs:subClassOf :Event .", ":Battle a owl:Class ; rdfs:subClassOf :Event .",
			":bornIn a owl:ObjectProperty ; rdfs:domain :Person ; rdfs:range :City .",
			":livesIn a owl:ObjectProperty ; rdfs:domain :Person ; rdfs:range :Place .",
			":creatorOf a owl:ObjectProperty ; rdfs:domain :Person ; rdfs:range :Work ; owl:inverseOf :createdBy .",
			":wrote a owl:ObjectProperty ; rdfs:subPropertyOf :creatorOf ; rdfs:range :Book .",
			":directed a owl:ObjectProperty ; rdfs:subPropertyOf :creatorOf ; rdfs:range :Film .",
			":painted a owl:ObjectProperty ; rdfs:subPropertyOf :creatorOf ; rdfs:range :Painting .",
			":worksFor a owl:ObjectProperty ; rdfs:domain :Person ; rdfs:range :Organisation .",
			":influencedBy a owl:ObjectProperty ; rdfs:domain :Person ; rdfs:range :Person .",
			":participatedIn a owl:ObjectProperty ; rdfs:domain :Person ; rdfs:range :Event .",
			":heldIn a owl:ObjectProperty ; rdfs:domain :Event ; rdfs:range :City .",
			":locatedIn a owl:ObjectProperty ; rdfs:domain :Place ; rdfs:range :Place .",
			":partOf a owl:ObjectProperty, owl:TransitiveProperty ; rdfs:domain :Place ; rdfs:range :Place .",
			":year a owl:DatatypeProperty ; rdfs:range xsd:integer .",
			":isbn a owl:DatatypeProperty, owl:InverseFunctionalProperty ; rdfs:domain :Book .",
			":wikidataId a owl:DatatypeProperty, owl:InverseFunctionalProperty ." };
		for (String line : lines) {
			add("", line);
		}
	}

	private void places() {
		for (String[] row : CITIES) {
			String country = row[0];
			countries.add(country);
			add("", ":" + country + " a :Country ; rdfs:label \"" + country + "\"@en .");
			for (int i = 1; i < row.length; i++) {
				cities.add(row[i]);
				add("", ":" + row[i] + " a :City ; rdfs:label \"" + row[i] + "\"@en ; :locatedIn :" + country + " ; :partOf :" + country + " .");
			}
		}
		for (String country : countries) {
			add("", ":" + country + " :partOf :Europe .");
		}
		add("", ":Europe a :Place ; rdfs:label \"Europe\"@en .");
	}

	private void persons() {
		List<String> names = new ArrayList<>();
		for (String first : FIRST) {
			for (String last : LAST) {
				names.add(first + "_" + last);
			}
		}
		Collections.shuffle(names, rnd);
		for (int i = 0; i < 15; i++) {
			String org = pick(rnd, cities) + "_University_" + i;
			organisations.add(org);
			add("", ":" + org + " a :University ; rdfs:label \"University of " + org.replace('_', ' ') + "\"@en ; :locatedIn :" + pick(rnd, cities) + " .");
		}
		for (int i = 0; i < 140; i++) {
			String name = names.get(i);
			persons.add(name);
			add("", ":" + name + " a :" + CLASSES_OF_PERSON[i % CLASSES_OF_PERSON.length] + " ; rdfs:label \"" + name.replace('_', ' ') + "\"@en ; "
				+ ":bornIn :" + pick(rnd, cities) + " ; :livesIn :" + pick(rnd, cities) + " ; :worksFor :" + pick(rnd, organisations)
				+ " ; :year " + (1700 + rnd.nextInt(280)) + " .");
		}
		for (int i = 0; i < 60; i++) {
			add("", ":" + persons.get(i) + " :influencedBy :" + persons.get(rnd.nextInt(persons.size())) + " .");
		}
	}

	private void worksAndEvents() {
		Set<String> used = new HashSet<>();
		String[] kinds = { "Book", "Film", "Painting" };
		String[] creation = { "wrote", "directed", "painted" };
		for (int i = 0; i < 120; i++) {
			String title;
			do {
				title = "The_" + ADJECTIVES[rnd.nextInt(ADJECTIVES.length)] + "_" + NOUNS[rnd.nextInt(NOUNS.length)];
			} while (!used.add(title));
			int kind = i % 3;
			works.add(title);
			workClass.add(kinds[kind]);
			String isbn = "978-" + (1000 + i) + "-" + (100000 + rnd.nextInt(899999));
			add("", ":" + title + " a :" + kinds[kind] + " ; rdfs:label \"" + title.replace('_', ' ') + "\"@en ; :year " + (1800 + rnd.nextInt(220))
				+ (kind == 0 ? " ; :isbn \"" + isbn + "\"" : "") + " .");
			if (kind == 0) {
				isbns.put(title, isbn);
			}
			add("", ":" + pick(rnd, persons) + " :" + creation[kind] + " :" + title + " .");
		}
		String[] eventKinds = { "Conference", "Festival", "Battle" };
		Set<String> eventNames = new HashSet<>();
		for (int i = 0; i < 40; i++) {
			String city = pick(rnd, cities);
			int year = 1750 + rnd.nextInt(270);
			String event = eventKinds[i % 3] + "_of_" + city + "_" + year;
			if (!eventNames.add(event)) {
				continue;
			}
			events.add(event);
			add("", ":" + event + " a :" + eventKinds[i % 3] + " ; rdfs:label \"" + event.replace('_', ' ') + "\"@en ; :heldIn :" + city + " ; :year " + year + " .");
			for (int k = 0; k < 4; k++) {
				add("", ":" + pick(rnd, persons) + " :participatedIn :" + event + " .");
			}
		}
	}

	/** Aliases with {@code owl:sameAs} and a second edition that shares an ISBN (inverse functional property). */
	private void identity() {
		for (int i = 0; i < 25; i++) {
			String person = persons.get(i);
			add("", ":" + person + "_alt owl:sameAs :" + person + " ; rdfs:label \"" + person.replace('_', ' ') + " (alias)\"@en ; :livesIn :" + pick(rnd, cities) + " .");
		}
		int n = 0;
		for (Map.Entry<String, String> entry : isbns.entrySet()) {
			if (n++ >= 8) {
				break;
			}
			add("", ":" + entry.getKey() + "_second_edition a :Book ; :isbn \"" + entry.getValue() + "\" ; :year " + (1900 + rnd.nextInt(120)) + " .");
		}
		for (int i = 0; i < 10; i++) {
			add("", ":" + persons.get(30 + i) + " :wikidataId \"Q" + (1000 + i) + "\" .");
			add("", ":" + persons.get(30 + i) + "_wd :wikidataId \"Q" + (1000 + i) + "\" .");
		}
	}

	/** The cognitive predicates, in the forms of declaration (direct, reverse) and as sub-properties. */
	private void declarations() {
		String[] lines = { ":believes a dec:doxasticPredicate .", ":claims a dec:doxasticPredicate .", ":believedBy a dec:doxasticReversePredicate .",
			":knows a dec:epistemicPredicate .", ":remembers a dec:epistemicPredicate .", ":knownBy a dec:epistemicReversePredicate .",
			":suspects a dec:conjecturalPredicate .", ":suspectedBy a dec:conjecturalReversePredicate .", ":hypothesizes a dec:conjecturalPredicate .",
			":commonlyHolds a dec:sharedPredicate .", ":quotes a dec:verbatimPredicate .", ":quotedBy a dec:verbatimReversePredicate ." };
		for (String line : lines) {
			add("", line);
		}
		add("", ":trusts rdfs:subPropertyOf :believes .", "derived citation (sub-property of a cognitive predicate)");
		add("", ":believes owl:inverseOf :believedBy .");
		add("", ":knows owl:inverseOf :knownBy .");
	}

	// ---- worlds

	private void worlds() {
		String[][] table = {
			// name, kind, parent
			{ "W01", "epistemic", null }, { "W02", "epistemic", null }, { "W03", "epistemic", null }, { "W04", "epistemic", null },
			{ "W05", "doxastic", null }, { "W06", "doxastic", null }, { "W07", "doxastic", null }, { "W08", "doxastic", null }, { "W09", "doxastic", null },
			{ "W10", "conjectural", null }, { "W11", "conjectural", null }, { "W12", "conjectural", null },
			{ "W13", "shared", null }, { "W14", "shared", null }, { "W15", "shared", null },
			{ "W16", "verbatim", null }, { "W17", "verbatim", null }, { "W18", "verbatim", null },
			{ "W19", "doxastic", null }, { "W20", "doxastic", null }, { "W21", "doxastic", null },
			{ "W22", "conjectural", null }, { "W23", "conjectural", null },
			{ "W24", "doxastic", null }, { "W25", "doxastic", null }, { "W26", "conjectural", null }, { "W27", "conjectural", null },
			{ "W28", "doxastic", "W05" }, { "W29", "conjectural", "W05" }, { "W30", "epistemic", "W06" }, { "W31", "doxastic", "W07" },
			{ "W32", "epistemic", "W01" }, { "W33", "doxastic", "W02" }, { "W34", "conjectural", "W10" }, { "W35", "verbatim", "W08" },
			{ "W36", "doxastic", "W09" },
			{ "W37", "doxastic", "W28" }, { "W38", "conjectural", "W28" }, { "W39", "doxastic", "W30" }, { "W40", "epistemic", "W31" },
			{ "W41", "conjectural", "W33" }, { "W42", "verbatim", "W36" }, { "W43", "doxastic", "W29" },
			{ "W44", "conjectural", "W37" }, { "W45", "doxastic", "W39" }, { "W46", "doxastic", "W40" },
			{ "W47", "doxastic", "W44" }, { "W48", "epistemic", "W45" },
			{ "W49", "shared", "W11" }, { "W50", "epistemic", "W34" } };
		for (int i = 0; i < table.length; i++) {
			worlds.add(new World(table[i][0], table[i][1], table[i][2], i));
		}
		for (World world : worlds) {
			// shared worlds are small: every other world receives them, so their size multiplies into every counterpart
			int facts = world.kind().equals("shared") ? 100 + rnd.nextInt(40) : world.parent() == null ? 300 + rnd.nextInt(60) : 60 + rnd.nextInt(40);
			content(world.name(), facts);
			String reason = world.parent() == null ? null : "nested world (citation inside a world)";
			citation(world.parent() == null ? "" : world.parent(), world, reason);
		}
		circle("W19", "W20", "W21");
		circle("W22", "W23");
		circle("W24", "W25", "W26", "W27");
		add("W24", ":" + pick(rnd, persons) + " :believes :W26 .", "circle (worlds that cite each other)");
		extras();
		nameless();
	}

	/** The statement that cites a world with the predicate of its type, in a mix of forms. */
	private void citation(String context, World world, String removedBecause) {
		String actor = world.kind().equals("shared") ? organisations.get(world.index() % organisations.size()) : pick(rnd, persons);
		String text = switch (world.kind()) {
			case "epistemic" -> world.index() % 3 == 0 ? ":" + world.name() + " :knownBy :" + actor + " ." : ":" + actor + " " + (world.index() % 2 == 0 ? ":knows" : ":remembers") + " :" + world.name() + " .";
			case "doxastic" -> world.index() % 4 == 0 ? ":" + world.name() + " :believedBy :" + actor + " ." : ":" + actor + " " + (world.index() % 2 == 0 ? ":believes" : ":claims") + " :" + world.name() + " .";
			case "conjectural" -> world.index() % 4 == 1 ? ":" + world.name() + " :suspectedBy :" + actor + " ." : ":" + actor + " " + (world.index() % 2 == 0 ? ":suspects" : ":hypothesizes") + " :" + world.name() + " .";
			case "shared" -> ":" + actor + " :commonlyHolds :" + world.name() + " .";
			default -> world.index() % 4 == 0 ? ":" + world.name() + " :quotedBy :" + actor + " ." : ":" + actor + " :quotes :" + world.name() + " .";
		};
		add(context, text, removedBecause);
	}

	/** Worlds that cite each other in a ring: the last one cites the first. */
	private void circle(String... names) {
		circles++;
		for (int i = 0; i < names.length; i++) {
			World from = byName(names[i]);
			World to = byName(names[(i + 1) % names.length]);
			citation(from.name(), to, "circle (worlds that cite each other)");
		}
	}

	private World byName(String name) {
		return worlds.stream().filter(w -> w.name().equals(name)).findFirst().orElseThrow();
	}

	/** Worlds cited twice, direct world types, derived citations and identities inside worlds. */
	private void extras() {
		add("", ":" + pick(rnd, persons) + " :believes :W02 .", "world cited by two predicates (two types)");
		add("", ":" + pick(rnd, persons) + " :suspects :W06 .", "world cited by two predicates (two types)");
		add("", ":" + pick(rnd, persons) + " :believes :W13 .", "world cited by two predicates (two types)");
		add("", ":W08 a dec:doxasticWorld .");
		add("", ":W16 a dec:verbatimWorld .");
		add("W08", ":W35 a dec:verbatimWorld .", "direct world type inside a world");
		add("W31", ":W40 a dec:epistemicWorld .", "direct world type inside a world");
		add("", ":" + pick(rnd, persons) + " :trusts :W07 .", "derived citation (sub-property of a cognitive predicate)");
		add("", ":" + pick(rnd, persons) + " :trusts :W20 .", "derived citation (sub-property of a cognitive predicate)");
		for (int i = 0; i < 10; i++) {
			World world = worlds.get(i * 2);
			String person = persons.get(i);
			add(world.name(), ":" + person + "_alt owl:sameAs :" + person + " .", "owl:sameAs inside a world");
		}
		for (int i = 0; i < 4; i++) {
			String title = new ArrayList<>(isbns.keySet()).get(10 + i);
			add(worlds.get(20 + i).name(), ":" + title + "_local_copy :isbn \"" + isbns.get(title) + "\" .", "inverse functional identity inside a world");
		}
	}

	/** Worlds without a name: triple terms and classic reifications cited by cognitive predicates. */
	private void nameless() {
		String[] forward = { ":believes", ":claims", ":knows", ":suspects", ":quotes", ":remembers" };
		String[] reverse = { ":believedBy", ":knownBy", ":suspectedBy", ":quotedBy" };
		// a conjectural reification in the default graph makes the reasoner 2.0 run out of memory once the reality is this large
		// (finding of E05-T003a, see the README): the conjectural nameless worlds of the dataset are triple terms only
		String[] forwardReified = { ":believes", ":claims", ":knows", ":quotes", ":remembers" };
		String[] reverseReified = { ":believedBy", ":knownBy", ":quotedBy" };
		for (int i = 0; i < 40; i++) {
			addTripleTerm("", i, forward, reverse, null);
		}
		for (int i = 0; i < 30; i++) {
			addReification("", i, forwardReified, reverseReified, null);
		}
		for (World world : worlds) {
			String why = "triple term or reification inside a world";
			if (world.index() % 3 == 0) {
				addTripleTerm(world.name(), world.index(), forward, reverse, why);
				addReification(world.name(), world.index(), forwardReified, reverseReified, why);
			}
		}
		for (int i = 0; i < 6; i++) {
			World inner = worlds.get(30 + i);
			add("", ":" + pick(rnd, persons) + " :believes << :" + pick(rnd, persons) + " :believes :" + inner.name() + " >> .", "nameless world that cites a named world");
		}
	}

	private String fact() {
		return switch (rnd.nextInt(4)) {
			case 0 -> ":" + pick(rnd, persons) + " :bornIn :" + pick(rnd, cities);
			case 1 -> ":" + pick(rnd, persons) + " :livesIn :" + pick(rnd, cities);
			case 2 -> ":" + pick(rnd, persons) + " :worksFor :" + pick(rnd, organisations);
			default -> ":" + pick(rnd, works) + " :year " + (1800 + rnd.nextInt(220));
		};
	}

	private void addTripleTerm(String context, int salt, String[] forward, String[] reverse, String removedBecause) {
		tripleTerms++;
		String actor = ":" + persons.get((salt * 7 + tripleTerms) % persons.size());
		String quoted = "<< " + fact() + " >>";
		if (salt % 5 == 0) {
			add(context, quoted + " " + reverse[salt % reverse.length] + " " + actor + " .", removedBecause);
		} else {
			add(context, actor + " " + forward[salt % forward.length] + " " + quoted + " .", removedBecause);
		}
	}

	private void addReification(String context, int salt, String[] forward, String[] reverse, String removedBecause) {
		reifications++;
		String label = "_:r" + (++blank);
		String[] parts = fact().split(" ", 3);
		String actor = ":" + persons.get((salt * 11 + reifications) % persons.size());
		add(context, label + " a rdf:Statement ; rdf:subject " + parts[0] + " ; rdf:predicate " + parts[1] + " ; rdf:object " + parts[2] + " .", removedBecause);
		if (salt % 6 == 0) {
			add(context, label + " " + reverse[salt % reverse.length] + " " + actor + " .", removedBecause);
		} else {
			add(context, actor + " " + forward[salt % forward.length] + " " + label + " .", removedBecause);
		}
	}

	/** The content of a world: distinct facts of the shapes of the universe, many of which disagree with reality. */
	private void content(String name, int count) {
		Set<String> seen = new HashSet<>();
		while (seen.size() < count) {
			String text = fact() + " .";
			if (seen.add(text)) {
				add(name, text);
			}
		}
	}

	// ---- output

	private String render(boolean common) {
		StringBuilder out = new StringBuilder();
		out.append("# dec-bench").append(common ? "-common" : "").append(".trig - synthetic dataset of the DEC measurements.\n");
		out.append("# Generated once by org.w3id.conjectures.bench.BenchGenerator (seed ").append(SEED).append("); the measurements load this file, never regenerate it.\n");
		if (common) {
			out.append("#\n# Reduced to what the reasoner 1.0 also understands. Removed from dec-bench.trig, and why:\n");
			Map<String, Integer> removed = new TreeMap<>();
			for (Map.Entry<String, List<Line>> graph : graphs.entrySet()) {
				if (!graph.getKey().isEmpty() && byName(graph.getKey()).parent() != null) {
					continue;
				}
				for (Line line : graph.getValue()) {
					if (!line.common()) {
						removed.merge(line.removedBecause(), 1, Integer::sum);
					}
				}
			}
			removed.forEach((reason, n) -> out.append("#   ").append(n).append(" statements: ").append(reason).append("\n"));
			out.append("#   the 23 worlds that are only reachable through a citation inside another world (W28 to W50) with all their content:\n");
			out.append("#     the 1.0 recognises governing triples only in the default graph, so they would be unnamed uncited graphs\n");
			out.append("#   the worlds are cited once each, since the 1.0 promotes the type of a world cited by several actors without a trace\n");
			out.append("# Kept: named graphs cited from the default graph, direct world types, direct and reverse predicates, rdfs:range declarations,\n");
			out.append("#   triple terms and classic reifications in the default graph, owl:sameAs and the inverse functional properties in the default graph.\n");
			out.append("# No options (useCounterparts, baseReasoner, validate) in either file: the measurement sets them.\n");
		} else {
			out.append("# No options (useCounterparts, baseReasoner, validate) in the data: the measurement sets them.\n");
		}
		out.append("\n@prefix : <").append(NS).append("> .\n@prefix dec: <http://w3id.org/conjectures/> .\n");
		out.append("@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n");
		out.append("@prefix owl: <http://www.w3.org/2002/07/owl#> .\n@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n\n");
		for (Map.Entry<String, List<Line>> graph : graphs.entrySet()) {
			String name = graph.getKey();
			List<Line> lines = graph.getValue().stream().filter(l -> !common || l.common()).toList();
			if (common && !name.isEmpty() && byName(name).parent() != null) {
				continue;
			}
			if (lines.isEmpty()) {
				continue;
			}
			String indent = name.isEmpty() ? "" : "\t";
			if (!name.isEmpty()) {
				out.append("GRAPH :").append(name).append(" {  # ").append(describe(name)).append("\n");
			}
			lines.forEach(l -> out.append(indent).append(l.text()).append("\n"));
			if (!name.isEmpty()) {
				out.append("}\n\n");
			}
		}
		return out.toString();
	}

	private String describe(String name) {
		World world = byName(name);
		return world.kind() + " world" + (world.parent() == null ? ", cited from the default graph" : ", cited inside " + world.parent());
	}

	private String figures(Path folder) {
		StringBuilder out = new StringBuilder();
		Map<String, Integer> kinds = new TreeMap<>();
		worlds.forEach(w -> kinds.merge(w.kind(), 1, Integer::sum));
		out.append("worlds ").append(worlds.size()).append(" ").append(kinds).append(", circles ").append(circles)
			.append(", triple terms ").append(tripleTerms).append(", reifications ").append(reifications).append("\n");
		for (String file : new String[] { "dec-bench.trig", "dec-bench-common.trig" }) {
			Dataset dataset = RDFDataMgr.loadDataset(folder.resolve(file).toString());
			long defaultTriples = dataset.getDefaultModel().size();
			long total = defaultTriples;
			int named = 0;
			for (java.util.Iterator<String> it = dataset.listNames(); it.hasNext();) {
				total += dataset.getNamedModel(it.next()).size();
				named++;
			}
			out.append(file).append(": ").append(total).append(" triples, default graph ").append(defaultTriples).append(", named graphs ").append(named).append("\n");
		}
		return out.toString();
	}
}
