/*
 * SPDX-License-Identifier: MIT
 * SimilarWorldsGeneratorTest.java - the new worlds are similar to the models and different from every other world, and the generator is deterministic.
 */
package org.w3id.conjectures.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.Dataset;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The rules of {@link SimilarWorldsGenerator}, one test for each.
 */
class SimilarWorldsGeneratorTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final Path DATA = Path.of(System.getProperty("measure.data", "evaluation/data"));
	private static Dataset base;
	private static SimilarWorldsGenerator.Result ten;
	private static Map<Node, Set<String>> types;
	private static Set<Node> baseNodes;
	private static Set<String> basePredicates;

	@BeforeAll
	static void load() {
		base = RDFDataMgr.loadDataset(DATA.resolve("renaissance-wd-5000.trig").toString());
		ten = SimilarWorldsGenerator.generate(base, 10);
		types = new HashMap<>();
		base.getDefaultModel().listStatements(null, RDF.type, (org.apache.jena.rdf.model.RDFNode) null)
			.forEachRemaining(s -> types.computeIfAbsent(s.getSubject().asNode(), k -> new TreeSet<>()).add(s.getObject().toString()));
		baseNodes = new HashSet<>();
		basePredicates = new HashSet<>();
		base.asDatasetGraph().find().forEachRemaining(q -> {
			baseNodes.add(q.getSubject());
			baseNodes.add(q.getObject());
			basePredicates.add(q.getPredicate().getURI());
		});
	}

	private static List<String> sorted(DatasetGraph graph) {
		List<String> lines = new ArrayList<>();
		graph.find().forEachRemaining(q -> lines.add(q.toString()));
		Collections.sort(lines);
		return lines;
	}

	@Test
	void theTextIsTheSameEveryTime() {
		assertEquals(sorted(ten.data()), sorted(SimilarWorldsGenerator.generate(base, 10).data()));
	}

	@Test
	void everyNewWorldHasContentThatNoOtherWorldHas() {
		Set<Set<Triple>> contents = new HashSet<>();
		for (var names = base.listNames(); names.hasNext();) {
			contents.add(new HashSet<>(base.getNamedModel(names.next()).getGraph().find().toList()));
		}
		int original = contents.size();
		assertTrue(original > 0);
		for (SimilarWorldsGenerator.Made world : ten.made()) {
			assertFalse(world.content().isEmpty());
			assertTrue(contents.add(world.content()), "the content of " + world.name() + " is not new");
		}
		assertEquals(original + ten.made().size(), contents.size());
		assertEquals(9 * ten.models().size(), ten.made().size(), "one new world for each model in each set");
	}

	@Test
	void theFormIsThatOfTheModelAndTheValuesComeFromTheDataset() {
		long[] years = {Long.MAX_VALUE, Long.MIN_VALUE};
		base.asDatasetGraph().find().forEachRemaining(q -> {
			if (q.getPredicate().getURI().endsWith("creationYear")) {
				long year = Long.parseLong(q.getObject().getLiteralLexicalForm());
				years[0] = Math.min(years[0], year);
				years[1] = Math.max(years[1], year);
			}
		});
		for (SimilarWorldsGenerator.Made world : ten.made()) {
			Set<Triple> model = new HashSet<>(base.getNamedModel(world.model().getURI()).getGraph().find().toList());
			assertEquals(model.size(), world.content().size(), world.name() + ": a statement for each statement of the model");
			assertEquals(predicates(model), predicates(world.content()), world.name() + ": the predicates of the model");
			assertFalse(world.replaced().isEmpty(), world.name() + ": something was replaced");
			for (Triple t : world.content()) {
				assertFalse(t.getSubject().isBlank() || t.getObject().isBlank(), "no blank node");
				assertTrue(baseNodes.contains(t.getSubject()) && baseNodes.contains(t.getObject()) || t.getObject().isLiteral(), "a name that the dataset does not have: " + t);
				if (t.getPredicate().getURI().endsWith("creationYear")) {
					long year = Long.parseLong(t.getObject().getLiteralLexicalForm());
					assertTrue(year >= years[0] && year <= years[1], "a year outside the ones of the dataset: " + year);
				}
			}
			world.replaced().forEach((from, to) -> {
				if (from.isURI()) {
					assertEquals(types.get(from), types.get(to), world.name() + ": " + to + " must have the classes of " + from);
					long sameClasses = types.values().stream().filter(c -> c.equals(types.get(from))).count();
					if (sameClasses > 1) {
						// an individual stays only when its classes have no other individual (or the others were taken by the world)
						assertTrue(!from.equals(to) || sameClasses <= world.replaced().size() + 1, world.name() + ": " + from + " was not replaced");
					} else {
						assertEquals(from, to);
					}
				}
			});
		}
	}

	private static List<String> predicates(Set<Triple> content) {
		List<String> list = new ArrayList<>();
		content.forEach(t -> list.add(t.getPredicate().getURI()));
		Collections.sort(list);
		return list;
	}

	@Test
	void theRealityOnlyGainsTheDescriptionOfTheNewWorlds() {
		Set<Node> newNames = new HashSet<>();
		ten.made().forEach(w -> newNames.add(w.name()));
		int cited = 0;
		for (var triples = ten.data().getDefaultGraph().find(); triples.hasNext();) {
			Triple t = triples.next();
			assertTrue(SimilarWorldsGenerator.NEW_SUFFIX.matcher(t.getSubject().getURI()).matches(), "the subject is a new name: " + t);
			assertFalse(baseNodes.contains(t.getSubject()));
			assertTrue(basePredicates.contains(t.getPredicate().getURI()), "a predicate the base does not have: " + t);
			if (InertDataGenerator.CITING.contains(t.getPredicate().getURI())) {
				assertTrue(newNames.contains(t.getObject()), "a group cites only new worlds");
				cited++;
			}
		}
		assertEquals(ten.made().size(), cited);
	}

	@Test
	void aSmallerFactorHasTheSetsOfTheLarger() {
		SimilarWorldsGenerator.Result two = SimilarWorldsGenerator.generate(base, 2);
		SimilarWorldsGenerator.Result five = SimilarWorldsGenerator.generate(base, 5);
		Map<Node, Set<Triple>> inFive = new HashMap<>();
		five.made().forEach(w -> inFive.put(w.name(), w.content()));
		for (SimilarWorldsGenerator.Made world : two.made()) {
			assertEquals(inFive.get(world.name()), world.content());
		}
		assertEquals(4 * two.models().size(), five.made().size());
	}

	@Test
	void theModelsAreDoxasticAndTheSharedWorldIsNotOne() {
		Set<Node> establishes = new HashSet<>();
		base.getDefaultModel().listStatements().forEachRemaining(s -> {
			if (s.getPredicate().getURI().endsWith("establishes")) {
				establishes.add(s.getObject().asNode());
			}
		});
		assertEquals(4, establishes.size());
		for (Node model : ten.models()) {
			assertFalse(establishes.contains(model), "an epistemic world as a model: " + model);
			assertFalse(model.getURI().endsWith("S_Shared"));
		}
		for (Quad quad : (Iterable<Quad>) () -> ten.data().find()) {
			assertFalse(quad.getGraph().getURI().endsWith("S_Shared_v2"));
		}
	}
}
