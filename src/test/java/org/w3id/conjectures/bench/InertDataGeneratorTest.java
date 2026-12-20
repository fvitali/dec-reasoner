/*
 * SPDX-License-Identifier: MIT
 * InertDataGeneratorTest.java - the generator of inert data keeps its rules: default graph only, nothing shared with the worlds, no axiom touched, exact counts, same text every time.
 */
package org.w3id.conjectures.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The rules of {@link InertDataGenerator}, one test for each: the additions of the three sizes of the first arm and the copies of the second.
 */
class InertDataGeneratorTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final Path DATA = Path.of(System.getProperty("measure.data", "evaluation/data"));
	private static final String EX = InertDataGenerator.EX;
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String DEC = "http://w3id.org/conjectures/";
	/** The only predicate of the additions that the base does not use: a standard annotation, like the label, that no rule of the reasoners reads. */
	private static final String COMMENT = RDFS + "comment";

	private static Dataset base;
	private static InertDataGenerator.BaseCounts counts;
	private static Set<String> allowedPredicates;
	private static Set<Node> baseNodes;
	private static Set<Node> worldNodes;

	@BeforeAll
	static void load() throws Exception {
		base = RDFDataMgr.loadDataset(DATA.resolve("renaissance-wd-5000.trig").toString());
		counts = InertDataGenerator.count(DATA.resolve("renaissance-wd-5000.trig"));
		Set<String> used = new HashSet<>();
		Set<String> axiomatic = new HashSet<>();
		baseNodes = new HashSet<>();
		worldNodes = new HashSet<>();
		Set<String> axiomPredicates = Set.of(RDFS + "domain", RDFS + "range", RDFS + "subPropertyOf", OWL + "inverseOf", OWL + "equivalentProperty", OWL + "onProperty");
		base.asDatasetGraph().find().forEachRemaining(quad -> {
			Triple t = quad.asTriple();
			baseNodes.add(t.getSubject());
			baseNodes.add(t.getPredicate());
			baseNodes.add(t.getObject());
			if (!quad.isDefaultGraph()) {
				worldNodes.add(t.getSubject());
				worldNodes.add(t.getObject());
			}
			used.add(t.getPredicate().getURI());
			String p = t.getPredicate().getURI();
			if (axiomPredicates.contains(p)) {
				addIri(axiomatic, t.getSubject());
				addIri(axiomatic, t.getObject());
			}
			if (p.equals(OWL + "sameAs") || p.equals(OWL + "differentFrom")) {
				addIri(axiomatic, t.getPredicate());
			}
			if (p.equals(org.apache.jena.vocabulary.RDF.type.getURI()) && t.getObject().isURI() && t.getObject().getURI().startsWith(OWL)) {
				addIri(axiomatic, t.getSubject());
			}
		});
		for (Path controls : Files.list(DATA.resolve("controls")).toList()) {
			// the predicates closed for the comparison of the worlds (dec:closedFor), in the controls of the configurations B and C
			for (String line : Files.readAllLines(controls)) {
				if (line.contains("dec:closedFor")) {
					axiomatic.add(EX + line.substring(line.indexOf("ex:") + 3).replace(" .", "").trim());
				}
			}
		}
		axiomatic.add(EX + "believes");
		axiomatic.add(EX + "establishes");
		allowedPredicates = new HashSet<>(used);
		allowedPredicates.removeAll(axiomatic);
		allowedPredicates.removeIf(p -> p.startsWith(OWL) || p.startsWith(DEC) || p.equals(RDFS + "domain") || p.equals(RDFS + "range") || p.startsWith(RDFS + "sub"));
		allowedPredicates.remove(org.apache.jena.vocabulary.RDF.type.getURI());
		allowedPredicates.add(COMMENT);
	}

	private static void addIri(Set<String> into, Node node) {
		if (node.isURI()) {
			into.add(node.getURI());
		}
	}

	private static Dataset parse(String text) {
		Dataset dataset = DatasetFactory.create();
		RDFParser.create().source(new StringReader(text)).lang(Lang.TRIG).parse(dataset.asDatasetGraph());
		return dataset;
	}

	@Test
	void theBaseHasTheCountsTheReportGives() {
		assertEquals(97, counts.worlds());
		assertEquals(1, counts.shared());
		assertTrue(counts.paintings() > 100, "paintings " + counts.paintings());
	}

	@Test
	void everyAdditionObeysTheRules() {
		for (InertDataGenerator.Variant variant : InertDataGenerator.REALITY) {
			if (variant.triples() == 0) {
				continue;
			}
			int paintings = variant.paintingFactor() * counts.paintings();
			for (boolean typed : List.of(false, true)) {
				String text = InertDataGenerator.addition(paintings, variant.triples(), typed);
				Dataset added = parse(text);
				assertEquals(0, countNamed(added), variant.name() + ": everything is in the default graph");
				assertEquals(variant.triples(), added.getDefaultModel().size(), variant.name() + ": the exact number of triples, all different");
				Set<Node> newPaintings = new HashSet<>();
				for (var statements = added.getDefaultModel().listStatements(); statements.hasNext();) {
					Triple t = statements.next().asTriple();
					String predicate = t.getPredicate().getURI();
					assertTrue(allowedPredicates.contains(predicate) || (typed && t.getPredicate().equals(org.apache.jena.vocabulary.RDF.type.asNode())),
						variant.name() + ": a predicate that the rules do not allow: " + predicate);
					assertFalse(t.getSubject().isBlank() || t.getObject().isBlank(), "no blank node");
					assertFalse(baseNodes.contains(t.getSubject()), "the subject is a new name: " + t.getSubject());
					assertTrue(t.getObject().isLiteral() || !baseNodes.contains(t.getObject()) || (typed && t.getObject().equals(NodeFactory.createURI(EX + "Painting"))),
						"the object is a literal or a new name: " + t.getObject());
					// the class of the paintings is the one name of the base the typed variant uses, and the worlds use it too: it is a class, not an entity of a world
					assertFalse(worldNodes.contains(t.getSubject()) || (t.getObject().isURI() && worldNodes.contains(t.getObject()) && !t.getObject().getURI().equals(EX + "Painting")),
						"nothing shared with a world: " + t);
					if (t.getSubject().getURI().contains("InertPainting")) {
						newPaintings.add(t.getSubject());
					}
				}
				assertEquals(paintings, newPaintings.size(), variant.name() + ": the new paintings are " + variant.paintingFactor() + " times the paintings of the base");
			}
		}
	}

	@Test
	void theTextIsTheSameEveryTime() {
		int paintings = 2 * counts.paintings();
		assertEquals(InertDataGenerator.addition(paintings, 5_000, false), InertDataGenerator.addition(paintings, 5_000, false));
		DatasetGraph first = InertDataGenerator.copies(base, 3);
		DatasetGraph second = InertDataGenerator.copies(base, 3);
		assertEquals(sorted(first), sorted(second));
	}

	@Test
	void theCopiesRepeatTheWorldsAndTouchNothingOfTheBase() {
		long baseRealityBefore = base.getDefaultModel().size();
		for (int factor : List.of(2, 5, 10)) {
			DatasetGraph copies = InertDataGenerator.copies(base, factor);
			int cited = counts.worlds() - counts.shared();
			int copied = 0;
			for (var names = copies.listGraphNodes(); names.hasNext();) {
				Node name = names.next();
				copied++;
				String original = InertDataGenerator.originalName(name.getURI());
				assertFalse(original.equals(name.getURI()), "a copy is named with a suffix: " + name);
				assertFalse(baseNodes.contains(name), "the name of a copy is new: " + name);
				Set<Triple> content = new HashSet<>(copies.getGraph(name).find().toList());
				Set<Triple> originalContent = new HashSet<>(base.getNamedModel(original).getGraph().find().toList());
				assertEquals(originalContent, content, "the content of " + name + " is the one of " + original);
			}
			assertEquals((factor - 1) * cited, copied, "factor " + factor + ": the copies of the cited worlds, not of the shared one");
			Set<Node> citingGroups = new HashSet<>();
			Set<Node> citedCopies = new HashSet<>();
			copies.getDefaultGraph().find().forEachRemaining(t -> {
				assertFalse(baseNodes.contains(t.getSubject()), "the reality of the copies speaks only of new names: " + t);
				if (InertDataGenerator.CITING.contains(t.getPredicate().getURI())) {
					citingGroups.add(t.getSubject());
					citedCopies.add(t.getObject());
					assertTrue(InertDataGenerator.COPY_SUFFIX.matcher(t.getSubject().getURI()).matches() && InertDataGenerator.COPY_SUFFIX.matcher(t.getObject().getURI()).matches());
				}
			});
			assertEquals((factor - 1) * cited, citedCopies.size(), "every copy of a world is cited");
			Set<Node> baseGroups = new HashSet<>();
			base.getDefaultModel().listStatements().forEachRemaining(s -> {
				if (InertDataGenerator.CITING.contains(s.getPredicate().getURI())) {
					baseGroups.add(s.getSubject().asNode());
				}
			});
			assertEquals((factor - 1) * baseGroups.size(), citingGroups.size(), "the groups are repeated once for each copy");
		}
		assertEquals(baseRealityBefore, base.getDefaultModel().size(), "the base is read, never changed");
	}

	@Test
	void noNameOfTheBaseLooksLikeACopy() {
		baseNodes.stream().filter(Node::isURI).forEach(n -> assertEquals(n.getURI(), InertDataGenerator.originalName(n.getURI()), "a name of the base that ends as a copy: " + n));
	}

	private static int countNamed(Dataset dataset) {
		int n = 0;
		for (var names = dataset.listNames(); names.hasNext(); names.next()) {
			n++;
		}
		return n;
	}

	private static List<String> sorted(DatasetGraph graph) {
		List<String> lines = new java.util.ArrayList<>();
		graph.find().forEachRemaining(q -> lines.add(Quad.isDefaultGraph(q.getGraph()) ? "D " + q.asTriple() : q.toString()));
		java.util.Collections.sort(lines);
		return lines;
	}
}
