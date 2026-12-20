/*
 * SPDX-License-Identifier: MIT
 * SimilarWorldsGenerator.java - new worlds that look like the ones of the Renaissance dataset of size 5000 but have other content.
 */
package org.w3id.conjectures.bench;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.Dataset;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.vocabulary.RDF;

/**
 * Makes the third arm of the study of the scale: worlds that are similar to those of {@code renaissance-wd-5000.trig} (same form, same predicates, same schema) and not
 * identical. Each new world is born from one existing world used as a model: every individual in it (a name that the reality types with a class of the dataset: a painting, a painter, a
 * collection...) is replaced by another individual of the reality with <b>the same classes</b>, and every value of a predicate of the dataset (a year, a catalogue number) by another
 * value of the same predicate; the classes, the properties, the axioms and the shape of the statements stay. The choices are at random with a fixed seed. A world is made again with other
 * choices until its content is different from that of every world before it.
 *
 * <p>The models are the worlds that a group {@code believes} (doxastic): a world that gives to the reality (cited with {@code ex:establishes}) could make the reality inconsistent and change the
 * outcome of the original worlds, which this arm must not do. A model with nothing to replace (only axioms) is not used. The shared world is not a model. Some of the new worlds may be
 * inconsistent or in disagreement with the reality or with other worlds: it is what a database of opinions has, and the measure counts them.
 *
 * <p>The set {@code k} (2 or more) of new worlds has one world for each model, named {@code W_vk}, cited by the copy of the group of the model ({@code G_vk}); the reality says about
 * them what it says about the models (type and label), as for the copies of {@link InertDataGenerator}. The choices of a set depend only on {@code k} and the model, so that the file for a
 * factor has the sets of the smaller factors. State: none.
 */
public final class SimilarWorldsGenerator {
	/** The seed of every random choice. */
	public static final long SEED = 20261211L;
	/** The suffix of a new world is {@code _v<k>}. */
	public static final java.util.regex.Pattern NEW_SUFFIX = java.util.regex.Pattern.compile("^(.*)_v(\\d+)$");
	private static final int ATTEMPTS = 60;
	private static final String XSD_INTEGER = "http://www.w3.org/2001/XMLSchema#integer";

	/**
	 * One new world.
	 *
	 * @param name the name of the graph
	 * @param model the world it was born from
	 * @param replaced for each individual or value of the model what replaced it (a value is written as its literal node)
	 * @param content the statements
	 * @param attempts how many times the choices were made again because the content was not new
	 */
	public record Made(Node name, Node model, Map<Node, Node> replaced, Set<Triple> content, int attempts) {
	}

	/**
	 * What was made.
	 *
	 * @param data the new graphs, and in the default graph what the reality says about them
	 * @param made the new worlds in order
	 * @param models the models used
	 */
	public record Result(DatasetGraph data, List<Made> made, List<Node> models) {
	}

	private SimilarWorldsGenerator() {
	}

	/**
	 * Makes the new worlds.
	 *
	 * @param base the dataset of size 5000
	 * @param factor the multiple of the worlds: the sets are numbered from 2 to {@code factor}
	 * @return the new worlds and what the reality says about them
	 * @throws IllegalStateException if a world has a blank node, or no content different from the others can be found for a new world
	 */
	public static Result generate(Dataset base, int factor) {
		Model reality = base.getDefaultModel();
		Map<Node, TreeSet<String>> types = new HashMap<>();
		reality.listStatements(null, RDF.type, (org.apache.jena.rdf.model.RDFNode) null).forEachRemaining(s -> {
			if (s.getObject().isURIResource()) {
				types.computeIfAbsent(s.getSubject().asNode(), k -> new TreeSet<>()).add(s.getObject().asNode().getURI());
			}
		});
		Map<String, List<Node>> pools = new TreeMap<>();
		types.forEach((node, classes) -> {
			if (node.isURI() && classes.stream().allMatch(c -> c.startsWith(InertDataGenerator.EX))) {
				pools.computeIfAbsent(String.join(" ", classes), k -> new ArrayList<>()).add(node);
			}
		});
		pools.values().forEach(list -> list.sort((a, b) -> a.getURI().compareTo(b.getURI())));
		Map<String, TreeSet<Node>> stringsOf = new TreeMap<>();
		Map<String, long[]> rangeOf = new TreeMap<>();
		Map<Node, Set<Triple>> contents = new LinkedHashMap<>();
		for (var names = base.listNames(); names.hasNext();) {
			Node name = NodeFactory.createURI(names.next());
			Set<Triple> content = new HashSet<>(base.getNamedModel(name.getURI()).getGraph().find().toList());
			contents.put(name, content);
			for (Triple t : content) {
				if (t.getSubject().isBlank() || t.getObject().isBlank()) {
					throw new IllegalStateException("the world " + name + " has a blank node: " + t);
				}
			}
		}
		List<Set<Triple>> everyContent = new ArrayList<>(contents.values());
		Set<Set<Triple>> seen = new HashSet<>(everyContent);
		reality.listStatements().forEachRemaining(s -> collectValues(s.asTriple(), stringsOf, rangeOf));
		contents.values().forEach(content -> content.forEach(t -> collectValues(t, stringsOf, rangeOf)));
		Map<Node, Node> groupOf = new HashMap<>();
		List<Node> models = new ArrayList<>();
		reality.listStatements().forEachRemaining(s -> {
			if (s.getPredicate().getURI().equals(InertDataGenerator.EX + "believes")) {
				groupOf.put(s.getObject().asNode(), s.getSubject().asNode());
			}
		});
		groupOf.keySet().stream().sorted((a, b) -> a.getURI().compareTo(b.getURI())).forEach(world -> {
			Set<Triple> content = contents.get(world);
			if (content != null && substitutable(content, types, pools, stringsOf, rangeOf)) {
				models.add(world);
			}
		});
		DatasetGraph out = DatasetGraphFactory.create();
		List<Made> made = new ArrayList<>();
		for (int k = 2; k <= factor; k++) {
			Set<Node> groups = new HashSet<>();
			for (int m = 0; m < models.size(); m++) {
				Node model = models.get(m);
				Node name = NodeFactory.createURI(suffixed(model.getURI(), k));
				Made world = null;
				for (int attempt = 0; attempt < ATTEMPTS && world == null; attempt++) {
					Random random = new Random(SEED + k * 100_003L + m * 1_009L + attempt * 7_919L);
					Map<Node, Node> replaced = new LinkedHashMap<>();
					Set<Triple> content = replace(contents.get(model), types, pools, stringsOf, rangeOf, random, replaced);
					if (seen.add(content)) {
						world = new Made(name, model, replaced, content, attempt);
					}
				}
				if (world == null) {
					throw new IllegalStateException("no new content for " + name + " in " + ATTEMPTS + " attempts");
				}
				made.add(world);
				world.content().forEach(t -> out.add(Quad.create(name, t)));
				Node group = groupOf.get(model);
				Node groupCopy = NodeFactory.createURI(suffixed(group.getURI(), k));
				reality.listStatements(reality.createResource(model.getURI()), null, (org.apache.jena.rdf.model.RDFNode) null)
					.forEachRemaining(s -> out.getDefaultGraph().add(Triple.create(name, s.getPredicate().asNode(), s.getObject().asNode())));
				out.getDefaultGraph().add(Triple.create(groupCopy, NodeFactory.createURI(InertDataGenerator.EX + "believes"), name));
				if (groups.add(group)) {
					reality.listStatements(reality.createResource(group.getURI()), null, (org.apache.jena.rdf.model.RDFNode) null).forEachRemaining(s -> {
						if (!InertDataGenerator.CITING.contains(s.getPredicate().getURI())) {
							out.getDefaultGraph().add(Triple.create(groupCopy, s.getPredicate().asNode(), s.getObject().asNode()));
						}
					});
				}
			}
		}
		return new Result(out, made, models);
	}

	private static String suffixed(String iri, int k) {
		return iri + "_v" + k;
	}

	/** The name a new world or group stands for, or the name itself. */
	public static String originalName(String iri) {
		java.util.regex.Matcher match = NEW_SUFFIX.matcher(iri);
		return match.matches() ? match.group(1) : iri;
	}

	private static boolean isDatasetPredicate(Node predicate) {
		return predicate.getURI().startsWith(InertDataGenerator.EX);
	}

	private static void collectValues(Triple t, Map<String, TreeSet<Node>> strings, Map<String, long[]> ranges) {
		if (!t.getObject().isLiteral() || !isDatasetPredicate(t.getPredicate())) {
			return;
		}
		String predicate = t.getPredicate().getURI();
		if (XSD_INTEGER.equals(t.getObject().getLiteralDatatypeURI())) {
			long value = new BigInteger(t.getObject().getLiteralLexicalForm()).longValueExact();
			long[] range = ranges.computeIfAbsent(predicate, k -> new long[] {value, value});
			range[0] = Math.min(range[0], value);
			range[1] = Math.max(range[1], value);
		} else if (t.getObject().getLiteralDatatypeURI().endsWith("#string")) {
			strings.computeIfAbsent(predicate, k -> new TreeSet<>((a, b) -> a.getLiteralLexicalForm().compareTo(b.getLiteralLexicalForm()))).add(t.getObject());
		}
	}

	private static boolean isIndividual(Node node, Map<Node, TreeSet<String>> types) {
		return node.isURI() && types.containsKey(node) && types.get(node).stream().allMatch(c -> c.startsWith(InertDataGenerator.EX));
	}

	private static boolean hasAlternative(Node node, Map<Node, TreeSet<String>> types, Map<String, List<Node>> pools) {
		return isIndividual(node, types) && pools.get(String.join(" ", types.get(node))).size() > 1;
	}

	private static boolean replaceable(Triple t, Map<String, TreeSet<Node>> strings, Map<String, long[]> ranges) {
		if (!t.getObject().isLiteral() || !isDatasetPredicate(t.getPredicate())) {
			return false;
		}
		String predicate = t.getPredicate().getURI();
		long[] range = ranges.get(predicate);
		return XSD_INTEGER.equals(t.getObject().getLiteralDatatypeURI()) ? range != null && range[1] > range[0] : strings.getOrDefault(predicate, new TreeSet<>(java.util.Comparator.comparing(Node::toString))).size() > 1;
	}

	/** Whether something in the content can be replaced: an individual of a class that has another individual, or a value of a predicate that has another value. */
	private static boolean substitutable(Set<Triple> content, Map<Node, TreeSet<String>> types, Map<String, List<Node>> pools, Map<String, TreeSet<Node>> strings, Map<String, long[]> ranges) {
		for (Triple t : content) {
			if (hasAlternative(t.getSubject(), types, pools) || hasAlternative(t.getObject(), types, pools) || replaceable(t, strings, ranges)) {
				return true;
			}
		}
		return false;
	}

	private static Set<Triple> replace(Set<Triple> model, Map<Node, TreeSet<String>> types, Map<String, List<Node>> pools, Map<String, TreeSet<Node>> strings, Map<String, long[]> ranges,
		Random random, Map<Node, Node> replaced) {
		List<Triple> ordered = new ArrayList<>(model);
		ordered.sort((a, b) -> a.toString().compareTo(b.toString()));
		Set<Node> taken = new HashSet<>();
		Map<String, Node> values = new HashMap<>();
		Set<Triple> content = new HashSet<>();
		for (Triple t : ordered) {
			Node subject = individual(t.getSubject(), types, pools, random, replaced, taken);
			Node object = t.getObject();
			if (isIndividual(object, types)) {
				object = individual(object, types, pools, random, replaced, taken);
			} else if (replaceable(t, strings, ranges)) {
				String key = t.getPredicate().getURI() + " " + object;
				Node original = object;
				Node predicateValue = values.computeIfAbsent(key, k -> otherValue(t.getPredicate().getURI(), original, strings, ranges, random));
				replaced.put(original, predicateValue);
				object = predicateValue;
			}
			content.add(Triple.create(subject, t.getPredicate(), object));
		}
		return content;
	}

	private static Node individual(Node node, Map<Node, TreeSet<String>> types, Map<String, List<Node>> pools, Random random, Map<Node, Node> replaced, Set<Node> taken) {
		if (!isIndividual(node, types)) {
			return node;
		}
		Node known = replaced.get(node);
		if (known != null) {
			return known;
		}
		List<Node> pool = pools.get(String.join(" ", types.get(node)));
		List<Node> others = new ArrayList<>();
		for (Node candidate : pool) {
			if (!candidate.equals(node) && !taken.contains(candidate)) {
				others.add(candidate);
			}
		}
		Node chosen = others.isEmpty() ? node : others.get(random.nextInt(others.size()));
		taken.add(chosen);
		replaced.put(node, chosen);
		return chosen;
	}

	private static Node otherValue(String predicate, Node original, Map<String, TreeSet<Node>> strings, Map<String, long[]> ranges, Random random) {
		if (XSD_INTEGER.equals(original.getLiteralDatatypeURI())) {
			long[] range = ranges.get(predicate);
			long current = new BigInteger(original.getLiteralLexicalForm()).longValueExact();
			long value;
			do {
				value = range[0] + (long) random.nextInt((int) (range[1] - range[0] + 1));
			} while (value == current);
			return NodeFactory.createLiteralDT(Long.toString(value), org.apache.jena.datatypes.xsd.XSDDatatype.XSDinteger);
		}
		List<Node> others = new ArrayList<>(strings.get(predicate));
		others.removeIf(n -> n.getLiteralLexicalForm().equals(original.getLiteralLexicalForm()));
		return others.get(random.nextInt(others.size()));
	}

	/**
	 * Writes the files of the third arm next to the base: {@code renaissance-wd-5000-worlds-similar-x2.trig}, {@code -x5}, {@code -x10}.
	 *
	 * @param args the base file and the folder of the output
	 * @throws IOException if a file cannot be written
	 */
	public static void main(String[] args) throws IOException {
		Dataset base = RDFDataMgr.loadDataset(Path.of(args[0]).toString());
		Path out = Path.of(args[1]);
		Files.createDirectories(out);
		for (int factor : List.of(2, 5, 10)) {
			Result result = generate(base, factor);
			try (OutputStream stream = Files.newOutputStream(out.resolve("renaissance-wd-5000-worlds-similar-x" + factor + ".trig"))) {
				RDFDataMgr.write(stream, result.data(), Lang.TRIG);
			}
			int redraws = result.made().stream().mapToInt(Made::attempts).sum();
			System.out.println("x" + factor + ": " + result.made().size() + " new worlds from " + result.models().size() + " models, " + redraws + " redraws");
		}
	}
}
