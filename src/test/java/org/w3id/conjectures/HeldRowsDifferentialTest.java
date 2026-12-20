/*
 * SPDX-License-Identifier: MIT
 * HeldRowsDifferentialTest.java - what a named world serves for a pattern without making its view is what the view says.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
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
 * {@link Counterparts#heldRows} serves some patterns of a named world from what the world holds, so that the view of the world (which makes the level of the world) is not made. The
 * mode {@code verify} of {@code -Ddec.opt.heldRows} ({@link LazyView}) compares, when the view is made, what was served with the view for every term of the world and of its view and for
 * every pair of terms of a statement. Here every named graph of cases that write what the view adds to the statements (types and qualifications of the worlds cited, disagreements of
 * a world with its container, circular counterparts, attributions that point to counterparts, reverse predicates, received statements) and of random data is read in the mode {@code verify},
 * and the patterns that the cases found wrong are asked first, as a client does, in the default mode.
 */
class HeldRowsDifferentialTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = """
		@prefix : <http://example.org/> .
		@prefix dec: <http://w3id.org/conjectures/> .
		@prefix owl: <http://www.w3.org/2002/07/owl#> .
		@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
		@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
		:believes a dec:doxasticPredicate . :knows a dec:epistemicPredicate . :supposes a dec:conjecturalPredicate .
		:accepts a dec:epistemicPredicate .
		""";
	private static final String CHECK = "[] dec:checkInconsistencies true .\n";
	private static final String EXCLUSION = ":Reporter owl:disjointWith :Superhero . ";
	private static final String CLOSED = "[] dec:checkInconsistencies true .\nrdf:subject dec:closedFor :attributedTo .\n";

	@AfterEach
	void clear() {
		System.clearProperty("dec.opt.heldRows");
	}

	private static DatasetGraph parse(String trig) {
		DatasetGraph dataset = DatasetGraphFactory.create();
		RDFParser.create().source(new StringReader(PREFIXES + trig)).lang(Lang.TRIG).parse(dataset);
		return dataset;
	}

	/** Evaluates the data and gives what the evaluation does with them to a function, inside a read transaction. */
	private static void with(String data, Reasoner reasoner, java.util.function.Consumer<Evaluation> action) {
		DecDataset dataset = new DecDataset(null, false, false, 120000, reasoner, "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			parse(data).find().forEachRemaining(dataset::add);
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				action.accept(dataset.evaluation());
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
		}
	}

	/** Reads every graph with a name of the answers whole: the first read of a view makes it and, in the mode verify, compares it with what the world serves. */
	private static int readAll(String data, Reasoner reasoner) {
		int[] read = { 0 };
		with(data, reasoner, evaluation -> {
			Set<Node> names = new TreeSet<>((a, b) -> a.toString().compareTo(b.toString()));
			names.addAll(evaluation.graphNames());
			evaluation.defaultView().find(Node.ANY, NodeFactory.createURI(DecUtils.counterpartOf), Node.ANY).forEachRemaining(t -> names.add(t.getSubject()));
			for (Node name : names) {
				Graph view = evaluation.namedView(name);
				if (view != null) {
					view.find().toList();
					read[0]++;
				}
			}
		});
		return read[0];
	}

	private static void verified(String data) {
		System.setProperty("dec.opt.heldRows", "verify");
		for (Reasoner reasoner : List.of(ReasonerRegistry.getOWLMiniReasoner(), ReasonerRegistry.getRDFSReasoner())) {
			assertTrue(readAll(data, reasoner) > 0, data);
		}
	}

	private static String owlReasonerCases(String data) {
		return CHECK + data;
	}

	private static final String NAMED_CHILD = ":Perry :believes :perryView .\n:perryView { " + EXCLUSION + ":ClarkKent a :Reporter . :Jimmy :supposes :jimmyClaim }\n:jimmyClaim { :ClarkKent a :Superhero }\n";
	private static final String TERM_CHILD = ":Perry :believes :perryView .\n:perryView { " + EXCLUSION + ":ClarkKent a :Reporter . :Jimmy :supposes << :ClarkKent a :Superhero >> }\n";
	private static final String BROTHERS = ":Perry :believes :perryView .\n:perryView { " + EXCLUSION + ":Lois :supposes << :ClarkKent a :Reporter >> . :Jimmy :supposes << :ClarkKent a :Superhero >> }\n";
	private static final String DEEP = ":Perry :believes :perryView .\n:perryView { " + EXCLUSION + ":ClarkKent a :Reporter . :Lois :believes :loisView }\n"
		+ ":loisView { " + EXCLUSION + ":Jimmy :supposes << :ClarkKent a :Superhero >> . :Cat :supposes << :ClarkKent a :Reporter >> }\n";
	private static final String CONTESTED = ":Perry :believes :perryView .\n:perryView { :Kemp :believes << :SalvatorMundi :attributedTo :Leonardo >> . "
		+ ":Berger :believes << :SalvatorMundi :attributedTo :Boltraffio >> . :Hoeniger :believes << :MonaLisa :attributedTo :Leonardo >> }\n";
	private static final String NEGATION = ":rejects a dec:doxasticPredicate , dec:delusionalPredicate .\n:Tizio :supposes :T . :T { :Tizio :rejects :D1 }\n:Caio :believes :D1 . :D1 { :Work1 :mainAuthor :Other }\n";
	private static final String CIRCLE = ":Tizio :supposes :T . :T { :Caio :believes :Y . :Work :mainAuthor :A }\n:Y { :Tizio :supposes :T . :Work :mainAuthor :B }\n";
	private static final String SELF = ":Tizio :believes :T . :T { :Caio :believes :T . :Work :mainAuthor :A }\n";
	private static final String RECEIVED = ":S a dec:sharedWorld . :S { :mainAuthor a owl:FunctionalProperty }\n:Tizio :believes :T . :T { :Tizio :accepts :E . :Work :mainAuthor :A }\n:E { :Work :mainAuthor :B . :Caio :supposes :F }\n:F { :Work :mainAuthor :C }\n";
	private static final String REVERSE = ":citedBy a dec:doxasticReversePredicate .\n:Perry :believes :perryView .\n:perryView { " + EXCLUSION + ":ClarkKent a :Reporter . :jimmyClaim :citedBy :Jimmy . :Jimmy :supposes :jimmyClaim }\n:jimmyClaim { :ClarkKent a :Superhero }\n";

	@Test
	void aWorldInDisagreementWithItsContainerIsServedAsItsViewSaysIt() {
		verified(owlReasonerCases(NAMED_CHILD));
		verified(owlReasonerCases(TERM_CHILD));
		verified(owlReasonerCases(BROTHERS));
		verified(owlReasonerCases(DEEP));
	}

	@Test
	void theAttributionsThatPointToCounterpartsAreServedAsTheViewSaysThem() {
		verified(CLOSED + CONTESTED);
		verified(CLOSED + NAMED_CHILD.replace("ClarkKent a :Reporter", ":SalvatorMundi :attributedTo :Leonardo").replace("ClarkKent a :Superhero", ":SalvatorMundi :attributedTo :Boltraffio"));
	}

	@Test
	void circlesNegationsReceivedStatementsAndReversePredicatesAreServedAsTheViewSaysThem() {
		for (String data : List.of(NEGATION, CIRCLE, SELF, RECEIVED, REVERSE)) {
			verified(CHECK + data);
			verified("[] dec:checkInconsistencies false .\n" + data);
		}
	}

	@Test
	void randomDataAreServedAsTheirViewsSayThem() {
		for (int seed = 0; seed < 60; seed++) {
			String data = random(new Random(seed));
			try {
				verified(data);
			} catch (AssertionError | RuntimeException error) {
				throw new AssertionError("seed " + seed + "\n" + data + "\n" + error, error);
			}
		}
	}

	/**
	 * The pattern of the report E09-T070: the first thing asked of the graph of the belief of Perry is what cites the belief; the answer is what the view says (the disagreement of the
	 * world it cites with it), not nothing. Every pattern with the name of the world, of the counterpart or of the cited world, asked first of a view that is not made.
	 */
	@Test
	void whatCitesAWorldIsServedWhenItIsTheFirstThingAsked() {
		String data = owlReasonerCases(NAMED_CHILD);
		Set<Triple>[] whole = newHolder();
		with(data, ReasonerRegistry.getOWLReasoner(), evaluation -> whole[0] = evaluation.namedView(NodeFactory.createURI("http://example.org/perryView")).find().toSet());
		assertTrue(whole[0].stream().anyMatch(t -> t.getPredicate().getURI().equals(DecUtils.disagreesWith)), whole[0].toString());
		Set<Node> terms = new TreeSet<>((a, b) -> a.toString().compareTo(b.toString()));
		whole[0].forEach(t -> {
			terms.add(t.getSubject());
			terms.add(t.getObject());
		});
		terms.add(NodeFactory.createURI("http://example.org/perryView"));
		terms.add(NodeFactory.createURI("http://example.org/jimmyClaim"));
		assertTrue(terms.size() >= 4, terms.toString());
		for (Node term : terms) {
			for (Triple pattern : List.of(Triple.create(Node.ANY, Node.ANY, term), Triple.create(term, Node.ANY, Node.ANY))) {
				with(data, ReasonerRegistry.getOWLReasoner(), evaluation -> {
					Set<Triple> asked = evaluation.namedView(NodeFactory.createURI("http://example.org/perryView")).find(pattern).toSet();
					Set<Triple> expected = new java.util.HashSet<>();
					whole[0].forEach(t -> {
						if (pattern.matches(t)) {
							expected.add(t);
						}
					});
					assertEquals(expected, asked, "the first thing asked: " + pattern);
				});
			}
		}
		assertFalse(whole[0].isEmpty());
	}

	@SuppressWarnings("unchecked")
	private static Set<Triple>[] newHolder() {
		return new Set[1];
	}

	/** Random worlds of every type that cite each other, with attributions to reconcile, with and without the controls and a schema. */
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
		if (random.nextInt(3) == 0) {
			data.append("rdf:subject dec:closedFor :mainAuthor .\n");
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
			if (random.nextInt(3) == 0) {
				data.append(":B").append(random.nextInt(2)).append(' ').append(predicates[random.nextInt(4)]).append(" << :Work").append(random.nextInt(3)).append(" :mainAuthor :P").append(random.nextInt(3)).append(" >> . ");
			}
			if (random.nextInt(4) == 0) {
				data.append(":B").append(random.nextInt(2)).append(' ').append(random.nextBoolean() ? predicates[random.nextInt(4)] : ":rejects").append(' ').append(names.get(random.nextInt(worlds))).append(" . ");
			}
			data.append("}\n");
		}
		return data.toString();
	}
}
