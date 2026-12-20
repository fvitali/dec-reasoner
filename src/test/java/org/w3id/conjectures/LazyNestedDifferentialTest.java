/*
 * SPDX-License-Identifier: MIT
 * LazyNestedDifferentialTest.java - the levels of the conjectural worlds that are made when asked for give the answers of the tree made all at once.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The same data are evaluated with {@code -Ddec.opt.lazyNested=false} (every level made at once, as before) and {@code true}: the answers are compared whole (the default graph, every graph
 * with a name, every counterpart, the circles of {@link DecDataset#getCircles()}), on the cases that the users wrote (a negation, a report of a world nobody cites, a dependence on an epistemic
 * world, a reply to a negation) and on random data with conjectures, beliefs, epistemic and shared worlds, citations among them and circles, with and without the controls. The counters say that
 * the levels were not made when nothing asked for them.
 */
class LazyNestedDifferentialTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = """
		@prefix : <http://example.org/> .
		@prefix dec: <http://w3id.org/conjectures/> .
		@prefix owl: <http://www.w3.org/2002/07/owl#> .
		@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
		@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
		@prefix sh: <http://www.w3.org/ns/shacl#> .
		:believes a dec:doxasticPredicate . :knows a dec:epistemicPredicate . :supposes a dec:conjecturalPredicate .
		:accepts a dec:epistemicPredicate .
		""";

	@AfterEach
	void clear() {
		System.clearProperty(LazyLevel.PROPERTY);
	}

	private record Result(Map<String, Set<String>> answers, Set<String> circles, long occurrences) {
	}

	private static DatasetGraph parse(String trig) {
		DatasetGraph dataset = DatasetGraphFactory.create();
		RDFParser.create().source(new StringReader(PREFIXES + trig)).lang(Lang.TRIG).parse(dataset);
		return dataset;
	}

	private static String mask(String row) {
		return row.replaceAll("_:[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}|_:[0-9a-f]{32}", "_:loaded");
	}

	private static Set<String> rows(Graph graph) {
		Set<String> rows = new TreeSet<>();
		graph.find().forEachRemaining(t -> {
			if (!t.getPredicate().getURI().equals(DecUtils.decPrefix + "buildTime")) {
				rows.add(mask(t.toString()));
			}
		});
		return rows;
	}

	/** The whole answer of the data: asked in the order the clients ask, the default graph first. */
	private static Result evaluate(String data, String lazy, Reasoner reasoner, boolean askEverything) {
		System.setProperty(LazyLevel.PROPERTY, lazy);
		DecDataset dataset = new DecDataset(null, false, false, 120000, reasoner, "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			DatasetGraph parsed = parse(data);
			parsed.find().forEachRemaining(dataset::add);
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				Evaluation evaluation = dataset.evaluation();
				Map<String, Set<String>> answers = new TreeMap<>();
				answers.put("<default>", rows(evaluation.defaultView()));
				long occurrences = evaluation.stats().occurrences();
				if (!askEverything) {
					return new Result(answers, Set.of(), occurrences);
				}
				Set<Node> names = new TreeSet<>((a, b) -> a.toString().compareTo(b.toString()));
				names.addAll(evaluation.graphNames());
				evaluation.defaultView().find(Node.ANY, NodeFactory.createURI(DecUtils.counterpartOf), Node.ANY).forEachRemaining(t -> names.add(t.getSubject()));
				Graph counterparts = evaluation.namedView(NodeFactory.createURI(DecUtils.decPrefix + "counterparts"));
				counterparts.find(Node.ANY, NodeFactory.createURI(DecUtils.counterpartOf), Node.ANY).forEachRemaining(t -> names.add(t.getSubject()));
				answers.put("dec:counterparts", rows(counterparts));
				for (Node name : names) {
					answers.put(name.toString(), rows(evaluation.namedView(name)));
				}
				return new Result(answers, new TreeSet<>(dataset.getCircles()), occurrences);
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
		}
	}

	private static void same(String data, Reasoner reasoner) {
		Result before = evaluate(data, "false", reasoner, true);
		Result after = evaluate(data, "true", reasoner, true);
		String difference = difference(before.answers(), after.answers());
		assertTrue(difference.isEmpty(), "the answers do not change (" + reasoner.getClass().getSimpleName() + "): " + difference);
		assertEquals(before.circles(), after.circles(), "the circles do not change");
		// the mode that builds every level and the tree at once and compares the two trees occurrence by occurrence (identity, types, donors in order)
		Result verified = evaluate(data, "verify", reasoner, false);
		assertEquals(before.answers().get("<default>"), verified.answers().get("<default>"));
	}

	/** What differs between two answers, graph by graph, in a form that can be read. */
	private static String difference(Map<String, Set<String>> expected, Map<String, Set<String>> actual) {
		StringBuilder out = new StringBuilder();
		Set<String> graphs = new TreeSet<>(expected.keySet());
		graphs.addAll(actual.keySet());
		for (String graph : graphs) {
			Set<String> want = expected.getOrDefault(graph, Set.of());
			Set<String> got = actual.getOrDefault(graph, Set.of());
			if (!expected.containsKey(graph) || !actual.containsKey(graph) || !want.equals(got)) {
				out.append("\n  graph ").append(graph).append(expected.containsKey(graph) ? "" : " (not before)").append(actual.containsKey(graph) ? "" : " (not after)");
				want.stream().filter(row -> !got.contains(row)).forEach(row -> out.append("\n    only before: ").append(row));
				got.stream().filter(row -> !want.contains(row)).forEach(row -> out.append("\n    only after:  ").append(row));
			}
		}
		return out.toString();
	}

	private static void sameOnAll(String data) {
		same(data, ReasonerRegistry.getRDFSReasoner());
		same(data, ReasonerRegistry.getOWLMiniReasoner());
	}

	/** Conjectures of one statement each, as the catalogue has them; the reality cites them and some beliefs, and a shared world holds the schema. */
	private static String catalogue(int conjectures, int beliefs, String extra) {
		StringBuilder data = new StringBuilder("[] dec:checkInconsistencies false .\n:S a dec:sharedWorld . :mainAuthor a owl:FunctionalProperty .\n");
		for (int i = 0; i < conjectures; i++) {
			data.append(":Scholar").append(i % 3).append(" :supposes :C").append(i).append(" . :C").append(i).append(" { :Work").append(i % 4).append(" :mainAuthor :Author").append(i).append(" }\n");
		}
		for (int i = 0; i < beliefs; i++) {
			data.append(":Scholar").append(i % 3).append(" :believes :D").append(i).append(" . :D").append(i).append(" { :Work").append(i % 4).append(" :mainAuthor :Painter").append(i).append(" }\n");
		}
		return data + extra;
	}

	@Test
	void conjecturesOfOneStatementGiveTheSameAnswers() {
		sameOnAll(catalogue(4, 4, ""));
	}

	@Test
	void theLevelsAreNotMadeWhenNothingAsksForThem() {
		String data = catalogue(6, 6, "");
		Result before = evaluate(data, "false", ReasonerRegistry.getRDFSReasoner(), false);
		Result after = evaluate(data, "true", ReasonerRegistry.getRDFSReasoner(), false);
		assertEquals(before.answers(), after.answers());
		assertTrue(after.occurrences() < before.occurrences(), "the levels of the conjectures are not made: " + after.occurrences() + " against " + before.occurrences());
	}

	@Test
	void aNegationOfAWorldTheRealityCitesIsTheSame() {
		String data = catalogue(3, 3, ":rejects a dec:doxasticPredicate , dec:delusionalPredicate .\n:Tizio :supposes :T . :T { :Tizio :rejects :D1 }\n");
		sameOnAll(data);
	}

	@Test
	void aReportOfAWorldTheRealityDoesNotCiteIsTheSame() {
		String data = catalogue(3, 3, ":R { :Caio :believes :Hidden } :Hidden { :Work1 :mainAuthor :Other }\n:Tizio :supposes :R .\n");
		sameOnAll(data);
	}

	@Test
	void aDependenceOnAnEpistemicWorldIsTheSame() {
		String data = catalogue(3, 3, ":D { :Tizio :accepts :E . :X :creationYear 1510 }\n:E { :Work1 :mainAuthor :Other }\n:Tizio :supposes :D .\n");
		sameOnAll(data);
	}

	@Test
	void aReplyToANegationIsTheSame() {
		String data = catalogue(3, 3, ":rejects a dec:doxasticPredicate , dec:delusionalPredicate .\n:Tizio :supposes :T . :T { :Tizio :rejects :C1 }\n:Caio :supposes :Y . :Y { :Caio :rejects :T }\n");
		sameOnAll(data);
	}

	/** The worlds the users described, among many conjectures of one statement: none of them makes the levels of the others be made in full. */
	private static final String SPECIAL = ":rejects a dec:doxasticPredicate , dec:delusionalPredicate .\n"
		+ ":Tizio :supposes :T . :T { :Tizio :rejects :D1 }\n"
		+ ":Caio :supposes :Y . :Y { :Caio :rejects :T }\n"
		+ ":Tizio :supposes :R . :R { :Caio :believes :Hidden } :Hidden { :Work1 :mainAuthor :Other }\n"
		+ ":Tizio :supposes :D . :D { :Tizio :accepts :E . :X :creationYear 1510 } :E { :Work1 :mainAuthor :Other }\n";

	@Test
	void theSpecialWorldsAmongManyConjecturesDoNotMakeEveryLevelInFull() {
		String data = catalogue(12, 12, SPECIAL);
		Result before = evaluate(data, "false", ReasonerRegistry.getRDFSReasoner(), false);
		Result after = evaluate(data, "true", ReasonerRegistry.getRDFSReasoner(), false);
		assertEquals(before.answers(), after.answers());
		assertTrue(after.occurrences() * 5 < before.occurrences(), "the levels are not made in full: " + after.occurrences() + " against " + before.occurrences());
		sameOnAll(data);
	}

	/** The worlds that the model of the circles cannot tell apart share one set of statements (CitationCircles#aliasClasses): the answers are the ones of the model that settles each world. */
	@Test
	void theModelOfTheCirclesGivesTheSameAnswersWhenWorldsShareASet() {
		List<String> datasets = new ArrayList<>();
		datasets.add(catalogue(8, 8, SPECIAL));
		datasets.add(catalogue(8, 8, ":Tizio :supposes :T . :T { :Tizio :believes :C1 . :Tizio :supposes :Y } :Y { :Y2 :believes :T }\n"));
		for (int seed = 100; seed < 140; seed++) {
			datasets.add(random(new Random(seed)));
		}
		for (String data : datasets) {
			System.setProperty("dec.noCircleClasses", "true");
			Result before;
			try {
				before = evaluate(data, "false", ReasonerRegistry.getRDFSReasoner(), true);
			} finally {
				System.clearProperty("dec.noCircleClasses");
			}
			Result after = evaluate(data, "false", ReasonerRegistry.getRDFSReasoner(), true);
			assertEquals(before.answers(), after.answers(), data);
			assertEquals(before.circles(), after.circles(), data);
		}
	}

	/** A world that cites nothing and is cited only by the reality joins the group of its twin: the circles of the search before are taken, and the answers are the ones of a search from nothing. */
	@Test
	void theCirclesTakenFromTheLastSearchGiveTheAnswersOfASearchFromNothing() {
		for (String reasoner : new String[] { "rdfs", "mini" }) {
			Reasoner backend = "rdfs".equals(reasoner) ? ReasonerRegistry.getRDFSReasoner() : ReasonerRegistry.getOWLMiniReasoner();
			String base = catalogue(6, 6, SPECIAL);
			String more = base + ":Scholar1 :supposes :C100 . :C100 { :Work2 :mainAuthor :Author100 }\n:Scholar2 :believes :D100 . :D100 { :Work2 :mainAuthor :Painter100 }\n";
			for (int steps = 0; steps < 2; steps++) {
				CitationCircles.forgetPrevious();
				evaluate(base, "true", backend, false);
				int before = CitationCircles.taken();
				Result taken = evaluate(more, "true", backend, true);
				assertTrue(CitationCircles.taken() > before, "the circles were found again");
				CitationCircles.forgetPrevious();
				Result fresh = evaluate(more, "true", backend, true);
				String difference = difference(fresh.answers(), taken.answers());
				assertTrue(difference.isEmpty(), "taken from the last search: " + difference);
				assertEquals(fresh.circles(), taken.circles());
				more = more + ":Scholar1 :supposes :C" + (200 + steps) + " . :C" + (200 + steps) + " { :Work3 :mainAuthor :Author" + (200 + steps) + " }\n";
			}
		}
	}

	@Test
	void theControlsGiveTheSameAnswers() {
		sameOnAll(catalogue(4, 4, "").replace("checkInconsistencies false", "checkInconsistencies true"));
	}

	@Test
	void randomDataGiveTheSameAnswers() {
		for (int seed = 0; seed < 60; seed++) {
			Random random = new Random(seed);
			String data = random(random);
			try {
				sameOnAll(data);
			} catch (AssertionError | RuntimeException error) {
				throw new AssertionError("seed " + seed + "\n" + data + "\n" + error, error);
			}
		}
	}

	/** What a client of the answers reads from them, as the evaluation of the data gives it. */
	private static <T> T reading(String data, String lazy, Reasoner reasoner, java.util.function.Function<Evaluation, T> read) {
		System.setProperty(LazyLevel.PROPERTY, lazy);
		DecDataset dataset = new DecDataset(null, false, false, 120000, reasoner, "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			parse(data).find().forEachRemaining(dataset::add);
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				return read.apply(dataset.evaluation());
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
		}
	}

	private static String localName(Node node) {
		String text = node.isURI() ? node.getURI() : node.toString();
		return text.replaceAll("^.*[/:#]", "");
	}

	/** The rows of the report that compare two worlds in a delusion, as «validated vs compared», each world by the name of the world its counterpart stands for. */
	private static Set<String> contradictions(Evaluation evaluation) {
		Map<Node, String> originals = new java.util.HashMap<>();
		evaluation.namedView(NodeFactory.createURI(DecUtils.decPrefix + "counterparts")).find(Node.ANY, NodeFactory.createURI(DecUtils.counterpartOf), Node.ANY)
			.forEachRemaining(t -> originals.put(t.getSubject(), localName(t.getObject())));
		Graph report = evaluation.namedView(Validation.REPORT_GRAPH);
		Node validated = NodeFactory.createURI(DecUtils.decPrefix + "validatedWorld");
		Node compared = NodeFactory.createURI(DecUtils.decPrefix + "comparedWith");
		Node component = NodeFactory.createURI("http://www.w3.org/ns/shacl#sourceConstraintComponent");
		Node contradiction = NodeFactory.createURI(DecUtils.decPrefix + "DelusionContradiction");
		Set<String> rows = new TreeSet<>();
		report.find(Node.ANY, component, contradiction).forEachRemaining(result -> {
			Node world = report.find(result.getSubject(), validated, Node.ANY).next().getObject();
			Node other = report.find(result.getSubject(), compared, Node.ANY).next().getObject();
			rows.add(originals.getOrDefault(world, localName(world)) + " vs " + originals.getOrDefault(other, localName(other)));
		});
		return rows;
	}

	private static final String DENIAL = ":denies a dec:delusionalPredicate .\n:SalvatorMundi :depicts :Orb .\n";

	/** A conjecture and a world the reality denies, both below a container whose levels are not built unless asked for (the example of the users, DeclaredDelusionReceivedTest). */
	private static String denialBelowAContainer(String denial, String extra) {
		return DENIAL + denial + ":X :supposes :OUT . :OUT { :B :supposes :CJ . :B :supposes :W2 }\n:W2 { :SalvatorMundi :depicts :Orb }\n:CJ { :SalvatorMundi :depicts :Bronze }\n" + extra;
	}

	/**
	 * A negation written in the reality ({@code :Y :denies :W2}) reaches a conjecture that is a level below a container: the report has the row «CJ against W2» (the container has its own, which
	 * does not stand for it), whether the levels are made at once or when they are asked for. The same with a negation that the reality has as a doxastic predicate, and among conjectures that nobody asks for.
	 */
	@Test
	void aNegationWrittenInTheRealityReachesANestedConjecture() {
		for (Reasoner reasoner : List.of(ReasonerRegistry.getRDFSReasoner(), ReasonerRegistry.getOWLMiniReasoner())) {
			for (String data : List.of(denialBelowAContainer(":Y :denies :W2 .\n", ""), denialBelowAContainer(":Y :denies :W2 .\n", catalogue(6, 6, "")),
				denialBelowAContainer(":Y :denies :W2 .\n", ":Z :supposes :OUT2 . :OUT2 { :B :supposes :CJ . :B :supposes :W2 }\n"),
				denialBelowAContainer(":rejects a dec:doxasticPredicate , dec:delusionalPredicate .\n:Y :rejects :W2 .\n", ""))) {
				String name = reasoner.getClass().getSimpleName();
				Set<String> eager = reading(data, "false", reasoner, LazyNestedDifferentialTest::contradictions);
				Set<String> lazy = reading(data, "true", reasoner, LazyNestedDifferentialTest::contradictions);
				assertTrue(eager.contains("CJ vs W2"), name + ": the levels made at once say CJ against W2: " + eager);
				assertTrue(lazy.contains("CJ vs W2"), name + ": the levels made when asked for say CJ against W2: " + lazy);
				assertEquals(eager, lazy, name + ": the same rows");
				sameOnAll(data);
			}
		}
	}

	/**
	 * An epistemic world that is incoherent, cited by several containers (two conjectures, a conjecture inside another one, a conjecture that cites itself), makes every one of them inconsistent, those
	 * whose level is made later than the control of the world as well: every container is of type {@code dec:inconsistentWorld} in its own graph as in the tree made at once.
	 */
	@Test
	void anIncoherentWorldSharedByManyContainersMakesEveryOneInconsistent() {
		String incoherent = ":G { :Bird owl:disjointWith :Fish . :flipper a :Bird . :flipper a :Fish }\n";
		List<String> datasets = List.of(
			"[] dec:checkInconsistencies true .\n:Carl :supposes :K1 . :K1 { :Alice :knows :G }\n:Dan :supposes :K2 . :K2 { :Alice :knows :G . :Eve :supposes :K3 }\n:K3 { :rex a :Dog }\n" + incoherent,
			"[] dec:checkInconsistencies true .\n:Carl :supposes :K1 . :K1 { :Carl :supposes :K1 . :Alice :knows :G }\n" + incoherent,
			"[] dec:checkInconsistencies true .\n:Carl :supposes :K1 . :K1 { :Alice :knows :G . :Eve :supposes :K2 }\n:Dan :supposes :K2 . :K2 { :Alice :knows :G . :Eve :supposes :K1 }\n" + incoherent,
			"[] dec:checkInconsistencies true .\n:Carl :supposes :K1 . :K1 { :Eve :supposes :K2 . :Eve :supposes :K3 }\n:K2 { :Alice :knows :G . :Eve :supposes :K3 }\n:K3 { :Alice :knows :G . :rex a :Dog }\n" + incoherent);
		String inconsistent = "http://w3id.org/conjectures/inconsistentWorld";
		boolean seen = false;
		for (String data : datasets) {
			Map<String, Set<String>> eager = evaluate(data, "false", ReasonerRegistry.getOWLMiniReasoner(), true).answers();
			Map<String, Set<String>> lazy = evaluate(data, "true", ReasonerRegistry.getOWLMiniReasoner(), true).answers();
			assertTrue(difference(eager, lazy).isEmpty(), "the answers do not change (OWL Mini): " + difference(eager, lazy) + "\n" + data);
			for (String container : List.of("K1", "K2", "K3")) {
				Set<String> before = eager.getOrDefault("http://example.org/" + container, Set.of());
				Set<String> after = lazy.getOrDefault("http://example.org/" + container, Set.of());
				boolean wasInconsistent = before.stream().anyMatch(row -> row.contains(inconsistent));
				assertEquals(wasInconsistent, after.stream().anyMatch(row -> row.contains(inconsistent)), container + " is inconsistent as it is when the levels are made at once\n" + data);
				seen |= wasInconsistent;
			}
			sameOnAll(data);
		}
		assertTrue(seen, "the worlds that cite the incoherent one are inconsistent in OWL Mini: the test would compare nothing otherwise");
	}

	/** Random worlds of every type with statements that cite each other, with and without the controls and a schema. */
	private static String random(Random random) {
		int worlds = 3 + random.nextInt(6);
		String[] predicates = { ":believes", ":supposes", ":knows", ":accepts" };
		StringBuilder data = new StringBuilder();
		data.append("[] dec:checkInconsistencies ").append(random.nextBoolean()).append(" .\n");
		if (random.nextInt(3) == 0) {
			data.append(":S a dec:sharedWorld . :S { :mainAuthor a owl:FunctionalProperty }\n");
		}
		if (random.nextInt(3) == 0) {
			data.append(":rejects a dec:doxasticPredicate , dec:delusionalPredicate .\n");
		}
		List<String> names = new ArrayList<>();
		for (int i = 0; i < worlds; i++) {
			names.add(":W" + i);
		}
		for (int i = 0; i < worlds; i++) {
			if (random.nextInt(5) != 0) {
				data.append(":A").append(random.nextInt(3)).append(' ').append(predicates[random.nextInt(random.nextInt(4) == 0 ? 4 : 2)]).append(' ').append(names.get(i)).append(" .\n");
			}
		}
		for (int i = 0; i < worlds; i++) {
			data.append(names.get(i)).append(" { :Work").append(random.nextInt(3)).append(" :mainAuthor :P").append(random.nextInt(3)).append(" . ");
			if (random.nextInt(4) == 0) {
				data.append(":B").append(random.nextInt(2)).append(' ').append(random.nextBoolean() ? predicates[random.nextInt(4)] : ":rejects").append(' ').append(names.get(random.nextInt(worlds))).append(" . ");
			}
			data.append("}\n");
		}
		return data.toString();
	}
}
