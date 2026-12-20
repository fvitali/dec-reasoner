/*
 * SPDX-License-Identifier: MIT
 * OwlProfileIdempotenceTest.java - the answer of every base reasoner, loaded again as data, gives the same answer.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * One pass of a Jena reasoner is not always a closure: OWL Mini and OWL Full chain {@code rdfs:subClassOf} only through the prototypes of the
 * classes that are typed {@code owl:Class} (the rules {@code prototype1} and {@code prototype2b} of {@code owl-fb-mini.rules} and {@code owl-fb.rules}, which have
 * no {@code rdfs8}), and OWL Micro needs {@code owl:Class} or {@code rdf:Property} on the terms of {@code owl:sameAs} (rules {@code equivalentClass3} and
 * {@code equivalentProperty3} of {@code owl-fb-micro.rules}). The answer of dec, read back and loaded again as data, must be the same answer: a client that
 * keeps the answer and sends it again must not see the dataset grow. The cases are the ones of the probe on Jena alone (chains of sub-properties, domain and range with
 * sub-classes, equivalences, inverse, transitive and symmetric properties, {@code owl:sameAs}, restrictions, intersections and unions, and a sub-class of a class defined
 * by a restriction), each in three places: in the reality, in a world, and in a world that receives the reality and a shared world.
 *
 * <p>The cases of OWL Mini and Full that are red until the data are typed before the reasoning (decision PM-7-390-1: {@code a owl:Class} on every term of a
 * {@code rdfs:subClassOf}) are not hidden: they run as a test of their own, {@link #theAnswerOfOwlMiniAndFullLoadedAgainIsTheSame}, and a failure says in its
 * message what the cause is ({@link #KNOWN_RED}) or that it has no known cause.
 *
 * <p>The repetition of the backend is only for the data that call dec (decision of the user, 2026-12-05, PM-7-401-1: the transparency of the reasoner when it is not
 * involved is more important than the formal correctness). The cases in the reality have an inert dec statement; the cases in a world have the governing predicates.
 * The same data without a dec statement ({@link Place#PLAIN}) are answered as Jena does with one run, as Fuseki does ({@link PlainJenaDifferentialTest}), even where a
 * second run would find more: they are in {@link #theAnswerWithoutDecIsOneRunOfJena}, not in the tests of the fixed point and of the reload.
 */
class OwlProfileIdempotenceTest {
	static {
		CheckDatasets.prepareJena();
	}

	/** The test is about the fixed point of the backend, which is the option {@code dec.opt.fixedPoint} and not the default: it is switched on for the class. */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	/** Where the data of a case are written. */
	enum Place {
		/** The default graph, with an inert dec statement (the declaration of a shared world), so that dec is called and the backend is run until it settles. */
		REALITY,
		/** The default graph, without any dec statement: the backend runs once, as in Jena. */
		PLAIN,
		/** A world cited by an attribution of the reality. */
		WORLD,
		/** A conjectural world that is empty and receives the reality (half of the triples) and a shared world (the other half). */
		RECEIVING_WORLD
	}

	/** A shape of data of the probe: its name and its triples, each one complete (a restriction or a list stays in one triple). */
	private record Shape(String name, String... triples) {
		@Override
		public String toString() {
			return name;
		}
	}

	private static final Shape[] SHAPES = {
		new Shape("c01 subClassOf chain of 3", ":Cane rdfs:subClassOf :Mammifero", ":Mammifero rdfs:subClassOf :Animale", ":x a :Cane"),
		new Shape("c02 subClassOf chain of 5", ":A rdfs:subClassOf :B", ":B rdfs:subClassOf :C", ":C rdfs:subClassOf :D", ":D rdfs:subClassOf :E", ":x a :A"),
		new Shape("c03 subPropertyOf chain of 3", ":p rdfs:subPropertyOf :q", ":q rdfs:subPropertyOf :r", ":a :p :b"),
		new Shape("c04 subPropertyOf chain of 5", ":p1 rdfs:subPropertyOf :p2", ":p2 rdfs:subPropertyOf :p3", ":p3 rdfs:subPropertyOf :p4",
			":p4 rdfs:subPropertyOf :p5", ":a :p1 :b"),
		new Shape("c05 domain and range with sub-classes and a sub-property", ":p rdfs:subPropertyOf :q", ":q rdfs:domain :D", ":q rdfs:range :R",
			":D rdfs:subClassOf :E", ":R rdfs:subClassOf :F", ":a :p :b"),
		new Shape("c06 domain and range with chains of classes", ":p rdfs:domain :C", ":p rdfs:range :K", ":C rdfs:subClassOf :D", ":D rdfs:subClassOf :E",
			":K rdfs:subClassOf :L", ":a :p :b"),
		new Shape("c07 domain on a chain of properties", ":p rdfs:subPropertyOf :q", ":q rdfs:subPropertyOf :r", ":r rdfs:domain :C", ":C rdfs:subClassOf :D", ":a :p :b"),
		new Shape("c08 equivalentClass chain", ":A owl:equivalentClass :B", ":B owl:equivalentClass :C", ":x a :A"),
		new Shape("c09 equivalentProperty chain", ":p owl:equivalentProperty :q", ":q owl:equivalentProperty :r", ":a :p :b"),
		new Shape("c10 equivalentClass and subClassOf", ":A owl:equivalentClass :B", ":B rdfs:subClassOf :C", ":C rdfs:subClassOf :D", ":x a :A"),
		new Shape("c11 equivalentProperty and subPropertyOf", ":p owl:equivalentProperty :q", ":q rdfs:subPropertyOf :r", ":r rdfs:subPropertyOf :s", ":a :p :b"),
		new Shape("c12 inverseOf and sub-properties", ":p owl:inverseOf :q", ":r rdfs:subPropertyOf :p", ":s rdfs:subPropertyOf :r", ":a :s :b"),
		new Shape("c13 transitive property and a sub-property", ":p a owl:TransitiveProperty", ":q rdfs:subPropertyOf :p", ":a :q :b", ":b :q :c", ":c :q :d"),
		new Shape("c14 symmetric property and sub-properties", ":p a owl:SymmetricProperty", ":q rdfs:subPropertyOf :p", ":r rdfs:subPropertyOf :q", ":a :r :b"),
		new Shape("c15 transitive property up a chain", ":p a owl:TransitiveProperty", ":q rdfs:subPropertyOf :p", ":r rdfs:subPropertyOf :q", ":a :r :b", ":b :r :c"),
		new Shape("c16 functional property and a sub-property", ":p a owl:FunctionalProperty", ":q rdfs:subPropertyOf :p", ":a :q :b", ":a :q :c"),
		new Shape("c17 inverse functional property and a sub-property", ":p a owl:InverseFunctionalProperty", ":q rdfs:subPropertyOf :p", ":a :q :c", ":b :q :c"),
		new Shape("c18 sameAs of classes", ":A owl:sameAs :B", ":B rdfs:subClassOf :C", ":C rdfs:subClassOf :D", ":x a :A"),
		new Shape("c19 sameAs of properties", ":p owl:sameAs :q", ":q rdfs:subPropertyOf :r", ":r rdfs:subPropertyOf :s", ":a :p :b"),
		new Shape("c20 sameAs of individuals and a chain of classes", ":x owl:sameAs :y", ":Cane rdfs:subClassOf :Mammifero", ":Mammifero rdfs:subClassOf :Animale",
			":x a :Cane", ":y :p :z"),
		new Shape("c21 someValuesFrom and a chain of classes", ":Parent owl:equivalentClass [ a owl:Restriction ; owl:onProperty :hasChild ; owl:someValuesFrom :Person ]",
			":Parent rdfs:subClassOf :Agent", ":Agent rdfs:subClassOf :Entity", ":a :hasChild :b", ":b a :Person"),
		new Shape("c22 allValuesFrom and a chain of classes", ":Q rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ; owl:allValuesFrom :C ]",
			":C rdfs:subClassOf :D", ":D rdfs:subClassOf :E", ":x a :Q", ":x :p :y"),
		new Shape("c23 hasValue and a chain of classes", ":Q owl:equivalentClass [ a owl:Restriction ; owl:onProperty :p ; owl:hasValue :v ]",
			":Q rdfs:subClassOf :Z", ":Z rdfs:subClassOf :W", ":x :p :v"),
		new Shape("c24 intersectionOf", ":AB owl:equivalentClass [ owl:intersectionOf ( :A :B ) ]", ":AB rdfs:subClassOf :C", ":C rdfs:subClassOf :D", ":x a :A", ":x a :B"),
		new Shape("c25 unionOf", ":U owl:equivalentClass [ owl:unionOf ( :A :B ) ]", ":A rdfs:subClassOf :M", ":M rdfs:subClassOf :N", ":x a :A"),
		new Shape("c26 sub-class of a class defined by a restriction", ":Sub rdfs:subClassOf :Parent",
			":Parent owl:equivalentClass [ a owl:Restriction ; owl:onProperty :hasChild ; owl:someValuesFrom :Person ]", ":x a :Sub", ":x :hasChild :y", ":y a :Person"),
		new Shape("c27 sub-class of a sub-class of a hasValue restriction", ":Sub rdfs:subClassOf :Mid",
			":Mid rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ; owl:hasValue :v ]", ":x a :Sub"),
		new Shape("c28 sub-class of a class defined by allValuesFrom", ":Sub rdfs:subClassOf :Mid",
			":Mid owl:equivalentClass [ a owl:Restriction ; owl:onProperty :p ; owl:allValuesFrom :C ]", ":C rdfs:subClassOf :D", ":x a :Sub", ":x :p :y"),
		new Shape("c29 sub-properties and a restriction on the property", ":q rdfs:subPropertyOf :p", ":r rdfs:subPropertyOf :q",
			":H owl:equivalentClass [ a owl:Restriction ; owl:onProperty :p ; owl:someValuesFrom :C ]", ":a :r :b", ":b a :C"),
		new Shape("c30 domain through equivalentProperty and sub-property", ":p owl:equivalentProperty :q", ":q rdfs:subPropertyOf :r", ":r rdfs:domain :C",
			":C owl:equivalentClass :D", ":D rdfs:subClassOf :E", ":a :p :b") };

	/** The cause of the cases of OWL Mini and Full that one subClassOf typing cures: no {@code rdfs8}, the chain goes through the prototypes of the classes typed {@code owl:Class}. */
	private static final String PROTOTYPES = "rdfs:subClassOf is chained only by prototype1/prototype2b (owl-fb-mini.rules, owl-fb.rules: rdfs8 is omitted), which start from"
		+ " '?c a owl:Class' as a fact: the terms are typed owl:Class only in the second pass (rdfs7, equivalentClass, domain of owl:equivalentClass), the chain in the third";
	/** The cause of the cases of OWL Mini and Full that the typing of the terms of a subClassOf does not cure. */
	private static final String PROTOTYPES_OUTSIDE = PROTOTYPES + "; some terms are not in a subClassOf (equivalentClass, unionOf, domain, sameAs), so they need owl:Class too";

	/**
	 * Why a case is red in a reasoner, by the number of the case and the family of the reasoner, from the probe on Jena alone and the rules of Jena 5.1.0: the
	 * data as the client sends them lack a typing that the rules of the profile need before they chain. The data typed before the reasoning are not a variable of the
	 * test: it runs on what a client sends, and the cases turn green when dec types them.
	 */
	private static final Map<String, String> KNOWN_RED = Map.ofEntries(
		Map.entry("c01 owl", PROTOTYPES), Map.entry("c02 owl", PROTOTYPES), Map.entry("c06 owl", PROTOTYPES), Map.entry("c18 owl", PROTOTYPES),
		Map.entry("c20 owl", PROTOTYPES), Map.entry("c21 owl", PROTOTYPES), Map.entry("c22 owl", PROTOTYPES), Map.entry("c23 owl", PROTOTYPES),
		Map.entry("c24 owl", PROTOTYPES), Map.entry("c10 owl", PROTOTYPES_OUTSIDE), Map.entry("c25 owl", PROTOTYPES_OUTSIDE), Map.entry("c30 owl", PROTOTYPES_OUTSIDE),
		Map.entry("c09 micro", "equivalentProperty2 (owl-fb-micro.rules) is forward and does not see the subPropertyOf that the transitive cache derives: p equivalentProperty r comes in the second pass"),
		Map.entry("c18 micro", "equivalentClass3 (owl-fb-micro.rules) needs '?P a owl:Class' and '?Q a owl:Class' as facts for both terms of owl:sameAs"),
		Map.entry("c19 micro", "equivalentProperty3 (owl-fb-micro.rules) needs '?P a rdf:Property' and '?Q a rdf:Property' as facts for both terms of owl:sameAs (owl:ObjectProperty is not enough in one pass)"));

	/** The known cause of a red case, or the statement that there is none. */
	private static String causeOf(Shape shape, BaseReasoner reasoner) {
		return KNOWN_RED.getOrDefault(shape.name().substring(0, 3) + (reasoner == BaseReasoner.OWL_MICRO ? " micro" : " owl"), "no known cause");
	}

	/** The namespace of XSD, which the harness does not shorten: what the backend says of its datatypes is its own vocabulary, like what it says of RDF, RDFS and OWL. */
	private static final String XSD = "http://www.w3.org/2001/XMLSchema#";

	@AfterEach
	void closeDatasets() {
		CheckDatasets.closeAll();
	}

	/** The data of a shape in a place, as TriG (the reasoners of Jena see them as the dataset gives them to the reasoning). */
	private static String written(Shape shape, Place place) {
		List<String> lines = List.of(shape.triples());
		return switch (place) {
			case PLAIN -> lines.stream().map(Data::t).reduce("", String::concat);
			case REALITY -> t(":Dichiarato a dec:sharedWorld") + lines.stream().map(Data::t).reduce("", String::concat);
			case WORLD -> GOV + t(":Alice :believes :W") + world(":W", lines.stream().map(Data::t).toArray(String[]::new));
			case RECEIVING_WORLD -> {
				List<String> shared = new ArrayList<>();
				List<String> reality = new ArrayList<>();
				for (int i = 0; i < lines.size(); i++) {
					(i % 2 == 0 ? shared : reality).add(lines.get(i));
				}
				yield GOV + reality.stream().map(Data::t).reduce("", String::concat) + t(":Comune a dec:sharedWorld") + t(":Alice :supposes :Ipotesi")
					+ world(":Comune", shared.stream().map(Data::t).toArray(String[]::new)) + world(":Ipotesi");
			}
		};
	}

	/** The cases of the reasoners, each one in the three places. */
	private static Stream<Arguments> cases(List<BaseReasoner> reasoners) {
		return Stream.of(SHAPES).flatMap(shape -> reasoners.stream().flatMap(reasoner -> Stream.of(Place.values()).filter(place -> place != Place.PLAIN)
			.map(place -> Arguments.of(shape, reasoner, place))));
	}

	/** The cases of the data without dec: every shape with every reasoner. */
	static Stream<Arguments> plainCases() {
		return Stream.of(SHAPES).flatMap(shape -> Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL).map(reasoner -> Arguments.of(shape, reasoner)));
	}

	static Stream<Arguments> rdfsAndMicro() {
		return cases(List.of(BaseReasoner.RDFS, BaseReasoner.OWL_MICRO));
	}

	static Stream<Arguments> miniAndFull() {
		return cases(List.of(BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL));
	}

	/**
	 * Whether a row is what the backend says of its own vocabulary and {@link RoundTripTest#answer} does not recognise: a statement about a datatype of XSD (the harness
	 * does not shorten that namespace), or a domain or a range that is a term of the standard vocabulary ({@code owl:Thing}, {@code rdfs:Resource}), which the
	 * larger profiles add to every property whatever the data say.
	 */
	private static boolean isBackendVocabulary(String row) {
		String[] term = row.split(" ", 3);
		boolean againstTheVocabulary = Stream.of("rdf:", "rdfs:", "owl:", XSD).anyMatch(term[2]::startsWith);
		return term[0].startsWith(XSD) || (againstTheVocabulary && (term[1].equals("rdfs:domain") || term[1].equals("rdfs:range")));
	}

	/** The answer without what the backend says of its own vocabulary: the rows of {@link RoundTripTest#answer} that are not {@link #isBackendVocabulary}. */
	private static Map<String, Set<String>> answer(Harness h, boolean counterparts, Harness... earlier) {
		Map<String, Set<String>> view = new TreeMap<>();
		RoundTripTest.answer(h, counterparts, earlier).forEach((graph, rows) -> view.put(graph,
			rows.stream().filter(row -> !isBackendVocabulary(row)).collect(Collectors.toCollection(TreeSet::new))));
		return view;
	}

	/** The answer of a dataset loaded with the data, read back and loaded in an empty dataset of the same reasoner, compared with the first one. */
	private void assertTheSameAnswerWhenLoadedAgain(Shape shape, BaseReasoner reasoner, Place place) {
		Harness first = CheckDatasets.open(reasoner, "auto").load(written(shape, place));
		boolean counterparts = !first.rows("SELECT DISTINCT ?c ?form WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?form } }").isEmpty();
		Harness again = CheckDatasets.open(reasoner, "auto").insertBlocks(Fixtures.blocksOf(first.dataset()));
		Set<String> differences = RoundTripTest.differences(answer(first, counterparts), answer(again, counterparts, first));
		String cause = causeOf(shape, reasoner);
		assertEquals(Set.of(), differences, shape.name() + " in " + place + " with " + reasoner + " (cause: " + cause + ")");
	}

	/** RDFS and OWL Micro: the answer loaded again is the same answer. */
	@ParameterizedTest(name = "{0}, {1}, {2}")
	@MethodSource("rdfsAndMicro")
	void theAnswerOfRdfsAndMicroLoadedAgainIsTheSame(Shape shape, BaseReasoner reasoner, Place place) {
		assertTheSameAnswerWhenLoadedAgain(shape, reasoner, place);
	}

	/** OWL Mini and OWL Full: the answer loaded again is the same answer (red where one pass of Jena does not close, until the data are typed before the reasoning). */
	@ParameterizedTest(name = "{0}, {1}, {2}")
	@MethodSource("miniAndFull")
	void theAnswerOfOwlMiniAndFullLoadedAgainIsTheSame(Shape shape, BaseReasoner reasoner, Place place) {
		assertTheSameAnswerWhenLoadedAgain(shape, reasoner, place);
	}

	// ---- the answer holds what the reasoner finds at its fixed point

	/**
	 * The statements of a model that a second reasoning must not add (the criterion of the probe): a statement whose subject, predicate and object are names of the user,
	 * and a typing or a subsumption between two different names of the user. The rows have the form of the snapshots of the harness.
	 */
	private static Set<String> userRows(Model model) {
		Set<String> rows = new TreeSet<>();
		for (Statement statement : model.listStatements().toList()) {
			String row = Harness.shorten(statement.getSubject() + " " + statement.getPredicate() + " " + statement.getObject());
			if (isUserRow(row)) {
				rows.add(row);
			}
		}
		return rows;
	}

	/** Whether a row of a snapshot is of the criterion of {@link #userRows}: names of the user are the ones of {@code urn:example:}, shortened to {@code :}. */
	private static boolean isUserRow(String row) {
		String[] term = row.split(" ", 3);
		boolean names = term[0].startsWith(":") && term[2].startsWith(":");
		boolean schema = Set.of("rdf:type", "rdfs:subClassOf", "rdfs:subPropertyOf").contains(term[1]);
		return names && (term[1].startsWith(":") || (schema && !term[0].equals(term[2])));
	}

	/** What the base reasoner of Jena, applied again and again to the data and to its own result, finds about the names of the user, until a pass adds nothing (at most six passes: OWL Full never stops adding blank nodes for restrictions). */
	private static Set<String> fixedPoint(Shape shape, BaseReasoner reasoner) {
		return passes(shape, reasoner, 6);
	}

	/** What the base reasoner of Jena finds about the names of the user in at most a number of passes, each one on the result of the one before, stopping when a pass adds nothing. */
	private static Set<String> passes(Shape shape, BaseReasoner reasoner, int most) {
		Model data = ModelFactory.createDefaultModel();
		data.read(new StringReader(Harness.PREFIXES.replace("PREFIX ", "@prefix ").replace(">\n", "> .\n") + String.join(" .\n", shape.triples()) + " .\n"), null, "TTL");
		Model current = data;
		for (int pass = 0; pass < most; pass++) {
			Model next = ModelFactory.createDefaultModel().add(ModelFactory.createInfModel(reasoner.direct(), current));
			boolean settled = next.size() == current.size();
			current = next;
			if (settled) {
				break;
			}
		}
		Set<String> found = userRows(current);
		return found;
	}

	/** The cases where the data are in the reality or in a world: the ones whose closure is that of the data alone. */
	private static Stream<Arguments> casesWithoutSharing(List<BaseReasoner> reasoners) {
		return cases(reasoners).filter(arguments -> arguments.get()[2] != Place.RECEIVING_WORLD);
	}

	static Stream<Arguments> rdfsAndMicroWithoutSharing() {
		return casesWithoutSharing(List.of(BaseReasoner.RDFS, BaseReasoner.OWL_MICRO));
	}

	static Stream<Arguments> miniAndFullWithoutSharing() {
		return casesWithoutSharing(List.of(BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL));
	}

	/**
	 * The answer of dec about the names of the user is what the reasoner finds applied until nothing is added: a client that asks once has the closure, and does not need to
	 * ask again about its own answer (the reload of the other tests does not see what the answer lacks if the typings that the chaining needs are not in the answer).
	 */
	private void assertTheAnswerIsTheFixedPoint(Shape shape, BaseReasoner reasoner, Place place) {
		Harness answered = CheckDatasets.open(reasoner, "auto").load(written(shape, place));
		String graph = place == Place.REALITY ? "R" : ":W";
		Set<String> rows = answered.snapshot().getOrDefault(graph, Set.of()).stream().filter(OwlProfileIdempotenceTest::isUserRow).collect(Collectors.toCollection(TreeSet::new));
		Set<String> expected = fixedPoint(shape, reasoner);
		Set<String> missing = new TreeSet<>(expected);
		missing.removeAll(rows);
		Set<String> extra = new TreeSet<>(rows);
		extra.removeAll(expected);
		String cause = causeOf(shape, reasoner);
		assertEquals(Map.of("missing", Set.of(), "extra", Set.of()), Map.of("missing", missing, "extra", extra),
			shape.name() + " in " + place + " with " + reasoner + " (cause: " + cause + "), the answer against the fixed point of Jena");
	}

	/** RDFS and OWL Micro: the answer about the names of the user is the fixed point of the reasoner. */
	@ParameterizedTest(name = "{0}, {1}, {2}")
	@MethodSource("rdfsAndMicroWithoutSharing")
	void theAnswerOfRdfsAndMicroIsTheFixedPoint(Shape shape, BaseReasoner reasoner, Place place) {
		assertTheAnswerIsTheFixedPoint(shape, reasoner, place);
	}

	/** OWL Mini and OWL Full: the answer about the names of the user is the fixed point of the reasoner (red where one pass of Jena does not close the data as they are). */
	@ParameterizedTest(name = "{0}, {1}, {2}")
	@MethodSource("miniAndFullWithoutSharing")
	void theAnswerOfOwlMiniAndFullIsTheFixedPoint(Shape shape, BaseReasoner reasoner, Place place) {
		assertTheAnswerIsTheFixedPoint(shape, reasoner, place);
	}

	/**
	 * Without a dec statement the backend runs once, as in Jena: the answer about the names of the user is what one pass of the reasoner finds on the data,
	 * the same as {@code ModelFactory.createInfModel} on them, even where a second pass would find more.
	 */
	@ParameterizedTest(name = "{0}, {1}")
	@MethodSource("plainCases")
	void theAnswerWithoutDecIsOneRunOfJena(Shape shape, BaseReasoner reasoner) {
		Harness answered = CheckDatasets.open(reasoner, "auto").load(written(shape, Place.PLAIN));
		Set<String> rows = answered.snapshot().getOrDefault("R", Set.of()).stream().filter(OwlProfileIdempotenceTest::isUserRow).collect(Collectors.toCollection(TreeSet::new));
		Set<String> expected = passes(shape, reasoner, 1);
		Set<String> missing = new TreeSet<>(expected);
		missing.removeAll(rows);
		Set<String> extra = new TreeSet<>(rows);
		extra.removeAll(expected);
		assertEquals(Map.of("missing", Set.of(), "extra", Set.of()), Map.of("missing", missing, "extra", extra),
			shape.name() + " with " + reasoner + " without dec, the answer against one run of Jena");
	}
}
