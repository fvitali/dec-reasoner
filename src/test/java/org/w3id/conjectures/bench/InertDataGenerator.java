/*
 * SPDX-License-Identifier: MIT
 * InertDataGenerator.java - inert data for the Renaissance dataset of size 5000: new paintings in the reality and copies of the worlds.
 */
package org.w3id.conjectures.bench;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.Dataset;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.ResIterator;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.vocabulary.RDF;

/**
 * Makes the two kinds of growth of the study of the scale of the inert data on the Renaissance dataset of size 5000 ({@code renaissance-wd-5000.trig}, which it never
 * changes): <b>additions to the reality</b>, new paintings that touch no world and give the OWL reasoner as little as possible to infer, and <b>copies of the worlds</b>, with new names
 * and the same content. Deterministic: a fixed seed and no clock, so that the same base gives the same files.
 *
 * <p>The rules of the additions, checked by {@code InertDataGeneratorTest}: everything is in the default graph; the subjects are new names, and the objects are literals or new names
 * that only the new paintings use; the predicates are those the base data already use, minus the ones an axiom of the base talks about (domain, range, sub-property, inverse, equivalent,
 * functional, restriction, {@code dec:closedFor}, the cognitive predicates); no {@code owl:}, no {@code dec:}, no schema term. The new painting is not typed with {@code ex:Painting} unless
 * asked ({@link #addition}), because the type makes the reasoner infer more (the decision is in {@code docs/paper/scala-dati-inerti.md}).
 *
 * <p>The rules of the copies: the copy {@code k} of the world {@code W} is the graph {@code W_ck} with the same quads; the reality says about it what it says about {@code W} (its type, its label),
 * and every group that cites worlds is copied too ({@code G_ck cites W_ck}), so that the structure of citations of the original is repeated and nothing links a copy to another world. The
 * shared world is not copied (it gives to every world: one is enough). The statements the reality makes about the claims ({@code ex:Claim_...}) are not copied: they describe the works, not the worlds.
 *
 * <p>State: none. {@code main} takes the base file and the output folder.
 */
public final class InertDataGenerator {
	/** The namespace of the dataset. */
	public static final String EX = "http://example.org/renaissance/";
	/** The seed of every random choice. */
	public static final long SEED = 20261210L;
	/** The predicates that cite a world, in the base data. */
	public static final Set<String> CITING = Set.of(EX + "believes", EX + "establishes");
	/** The text of the suffix of a copy of a world, as {@code _c2}. */
	public static final Pattern COPY_SUFFIX = Pattern.compile("^(.*)_c(\\d+)$");

	private static final int MEDIA = 12;
	private static final int GENRES = 8;
	private static final int SUBJECTS = 40;
	private static final String[] MEDIUM_NAMES = {"oil on panel", "oil on canvas", "tempera on panel", "fresco", "oil on copper", "oil on wood", "tempera on canvas", "oil on poplar",
		"oil on oak", "oil on walnut", "mixed technique on panel", "oil on slate"};
	private static final String[] GENRE_NAMES = {"religious art", "portrait", "landscape", "allegory", "history painting", "still life", "mythological painting", "genre scene"};
	private static final String[] SUBJECT_NAMES = {"Madonna", "Child", "Saint John", "Saint Jerome", "angel", "donor", "landscape", "river", "castle", "crown", "book", "lamb", "dog",
		"horse", "tree", "garden", "city view", "ship", "mountain", "cloud", "curtain", "table", "fruit", "flowers", "sword", "armour", "cross", "skull", "mirror", "candle", "bridge",
		"tower", "fountain", "shepherd", "king", "queen", "scholar", "musician", "sibyl", "prophet"};
	private static final String[] OPENINGS = {"Madonna and Child", "Portrait of a Young Man", "Portrait of a Lady", "Holy Family", "Adoration of the Shepherds", "Saint Sebastian",
		"Annunciation", "Allegory of Spring", "Lamentation", "Venus and Cupid", "Judith", "Landscape with Ruins", "Saint Catherine", "Crucifixion", "Virgin of the Rocks",
		"Portrait of a Scholar", "Resurrection", "Flight into Egypt", "Last Supper", "Self-portrait"};
	private static final String[] ENDINGS = {"with a donor", "in a landscape", "with two angels", "and Saint Anne", "with a lamb", "at the window", "under a tree", "with a book",
		"and a dog", "in an interior", "with the Baptist", "before a curtain", "and a skull", "with a view of the city"};
	private static final String[] NOTES = {"restored in the nineteenth century", "described in an old inventory", "exhibited in a regional museum", "cleaned and varnished",
		"transferred from a panel", "known from a workshop copy", "recorded in a sale catalogue", "published in a monograph", "photographed before the war", "lent to an exhibition"};

	/**
	 * A variant of the growth of the reality.
	 *
	 * @param name the name, also the one of the file
	 * @param triples the triples added to the reality
	 * @param paintingFactor the new paintings, as a multiple of the paintings of the base
	 */
	public record Variant(String name, int triples, int paintingFactor) {
	}

	/** The variants of the first arm: the reality grows, the worlds stay. */
	public static final List<Variant> REALITY = List.of(new Variant("base", 0, 0), new Variant("plus5k", 5_000, 2), new Variant("plus25k", 25_000, 5), new Variant("plus125k", 125_000, 25));
	/** The variants of the second arm: the worlds grow, as a multiple of the worlds of the base; the reality stays. */
	public static final List<Integer> WORLD_FACTORS = List.of(1, 2, 5, 10);

	/**
	 * What the base has.
	 *
	 * @param paintings the paintings (M): the names typed {@code ex:Painting} in the default graph
	 * @param paintingsWithSize the names with a {@code ex:heightCm}, for comparison
	 * @param worlds the named graphs (N), the shared one included
	 * @param shared the shared worlds among them
	 * @param realityTriples the triples of the default graph
	 * @param worldTriples the triples of the named graphs
	 */
	public record BaseCounts(int paintings, int paintingsWithSize, int worlds, int shared, long realityTriples, long worldTriples) {
	}

	private InertDataGenerator() {
	}

	/**
	 * Counts what the base has.
	 *
	 * @param base the file {@code renaissance-wd-5000.trig}
	 * @return the counts
	 */
	public static BaseCounts count(Path base) {
		Dataset dataset = RDFDataMgr.loadDataset(base.toString());
		return count(dataset);
	}

	/**
	 * Counts what a dataset in the form of the base has.
	 *
	 * @param dataset the dataset
	 * @return the counts
	 */
	public static BaseCounts count(Dataset dataset) {
		Model reality = dataset.getDefaultModel();
		Resource painting = reality.createResource(EX + "Painting");
		int paintings = reality.listSubjectsWithProperty(RDF.type, painting).toList().size();
		int sized = reality.listSubjectsWithProperty(reality.createProperty(EX + "heightCm")).toList().size();
		int worlds = 0;
		long worldTriples = 0;
		for (var names = dataset.listNames(); names.hasNext();) {
			worldTriples += dataset.getNamedModel(names.next()).size();
			worlds++;
		}
		int shared = reality.listSubjectsWithProperty(RDF.type, reality.createResource("http://w3id.org/conjectures/sharedWorld")).toList().size();
		return new BaseCounts(paintings, sized, worlds, shared, reality.size(), worldTriples);
	}

	/**
	 * The text of the additions to the reality: the pools of nodes the new paintings share (labels only), then the paintings, so that the total is exactly {@code triples}.
	 *
	 * @param paintings the new paintings
	 * @param triples the triples to write, all of them
	 * @param typed whether each new painting is also typed {@code ex:Painting}
	 * @return TriG text in the default graph, with its prefixes
	 */
	public static String addition(int paintings, int triples, boolean typed) {
		StringBuilder text = new StringBuilder("@prefix ex:   <" + EX + "> .\n@prefix rdf:  <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n"
			+ "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n@prefix wd:   <http://www.wikidata.org/entity/> .\n@prefix xsd:  <http://www.w3.org/2001/XMLSchema#> .\n\n");
		if (triples == 0) {
			return text.toString();
		}
		int pool = MEDIA + GENRES + SUBJECTS;
		for (int i = 0; i < MEDIA; i++) {
			text.append("  ex:InertMedium").append(i).append(" rdfs:label \"").append(MEDIUM_NAMES[i]).append("\"@en .\n");
		}
		for (int i = 0; i < GENRES; i++) {
			text.append("  ex:InertGenre").append(i).append(" rdfs:label \"").append(GENRE_NAMES[i]).append("\"@en .\n");
		}
		for (int i = 0; i < SUBJECTS; i++) {
			text.append("  ex:InertSubject").append(i).append(" rdfs:label \"").append(SUBJECT_NAMES[i]).append("\"@en .\n");
		}
		int remaining = triples - pool;
		for (int i = 0; i < paintings; i++) {
			int budget = remaining / paintings + (i < remaining % paintings ? 1 : 0);
			List<String> slots = slots(i, budget, typed);
			for (int s = 0; s < budget; s++) {
				text.append("  ").append(slots.get(s)).append(" .\n");
			}
		}
		return text.toString();
	}

	/** The triples of one painting, in the order they are written: what a painting has first, then notes without end; at least {@code needed} of them, all different. */
	private static List<String> slots(int i, int needed, boolean typed) {
		Random random = new Random(SEED * 31 + i);
		String name = "ex:InertPainting" + String.format(Locale.ROOT, "%05d", i);
		List<String> slots = new ArrayList<>();
		if (typed) {
			slots.add(name + " rdf:type ex:Painting");
		}
		String title = OPENINGS[random.nextInt(OPENINGS.length)] + " " + ENDINGS[random.nextInt(ENDINGS.length)];
		int year = 1400 + random.nextInt(200);
		slots.add(name + " rdfs:label \"" + title + "\"@en");
		slots.add(name + " ex:inventoryNumber \"INV-" + (10000 + i) + "\"");
		slots.add(name + " ex:heightCm " + String.format(Locale.ROOT, "%.1f", 30 + random.nextInt(2000) / 10.0));
		slots.add(name + " ex:widthCm " + String.format(Locale.ROOT, "%.1f", 25 + random.nextInt(1500) / 10.0));
		slots.add(name + " rdfs:comment \"Painted in " + year + ", " + MEDIUM_NAMES[random.nextInt(MEDIA)] + ".\"@en");
		for (int pick : distinct(random, MEDIA, 2)) {
			slots.add(name + " ex:medium ex:InertMedium" + pick);
		}
		for (int pick : distinct(random, GENRES, 2)) {
			slots.add(name + " ex:genre ex:InertGenre" + pick);
		}
		for (int pick : distinct(random, SUBJECTS, 4)) {
			slots.add(name + " ex:depicts ex:InertSubject" + pick);
		}
		slots.add(name + " rdfs:seeAlso wd:Q" + (9_000_000 + i));
		for (int n = 1; slots.size() < needed; n++) {
			slots.add(name + " rdfs:comment \"Note " + n + ": " + NOTES[random.nextInt(NOTES.length)] + ".\"@en");
		}
		return slots;
	}

	private static List<Integer> distinct(Random random, int bound, int count) {
		List<Integer> all = new ArrayList<>();
		for (int i = 0; i < bound; i++) {
			all.add(i);
		}
		Collections.shuffle(all, random);
		return all.subList(0, count);
	}

	/**
	 * The name of the copy {@code k} of a name.
	 *
	 * @param iri the name of a world or of a group of the base
	 * @param k the copy, 2 or more
	 * @return the name with {@code _c<k>} at the end
	 */
	public static String copyName(String iri, int k) {
		return iri + "_c" + k;
	}

	/**
	 * The name a copy stands for.
	 *
	 * @param iri a name
	 * @return the name of the base when {@code iri} ends with {@code _c<k>}, else {@code iri} itself
	 */
	public static String originalName(String iri) {
		Matcher match = COPY_SUFFIX.matcher(iri);
		return match.matches() ? match.group(1) : iri;
	}

	/**
	 * The copies of the worlds as a dataset: the graphs of the copies, and in the default graph what the reality says about each copied world and its groups.
	 *
	 * @param baseData the base, as loaded
	 * @param factor the multiple of the worlds: the copies are numbered from 2 to {@code factor}
	 * @return the dataset with only the copies, empty for a factor of 1
	 * @throws IllegalStateException if a world has a blank node or a citation inside, which a copy by renaming would not keep apart
	 */
	public static DatasetGraph copies(Dataset baseData, int factor) {
		DatasetGraph out = DatasetGraphFactory.create();
		Model reality = baseData.getDefaultModel();
		Set<Node> worlds = new LinkedHashSet<>();
		Set<Node> groups = new LinkedHashSet<>();
		for (var statements = reality.listStatements(); statements.hasNext();) {
			var statement = statements.next();
			if (CITING.contains(statement.getPredicate().getURI())) {
				groups.add(statement.getSubject().asNode());
				worlds.add(statement.getObject().asNode());
			}
		}
		Set<Node> shared = new LinkedHashSet<>();
		for (ResIterator names = reality.listSubjectsWithProperty(RDF.type, reality.createResource("http://w3id.org/conjectures/sharedWorld")); names.hasNext();) {
			shared.add(names.next().asNode());
		}
		for (var names = baseData.listNames(); names.hasNext();) {
			Node graph = NodeFactory.createURI(names.next());
			Model content = baseData.getNamedModel(graph.getURI());
			if (shared.contains(graph)) {
				continue;
			}
			if (!worlds.contains(graph)) {
				throw new IllegalStateException("the world " + graph + " is not cited by the reality: a copy would have nobody to cite it");
			}
			for (var statements = content.listStatements(); statements.hasNext();) {
				var statement = statements.next();
				if (statement.getSubject().isAnon() || statement.getObject().isAnon() || CITING.contains(statement.getPredicate().getURI())) {
					throw new IllegalStateException("the world " + graph + " has a blank node or a citation inside: " + statement);
				}
			}
		}
		List<Triple> own = new ArrayList<>();
		for (var statements = reality.listStatements(); statements.hasNext();) {
			Triple triple = statements.next().asTriple();
			if (worlds.contains(triple.getSubject()) || groups.contains(triple.getSubject())) {
				if (triple.getSubject().isBlank() || triple.getObject().isBlank()) {
					throw new IllegalStateException("a world or a group has a blank node in the reality: " + triple);
				}
				own.add(triple);
			}
		}
		own.sort((a, b) -> a.toString().compareTo(b.toString()));
		for (int k = 2; k <= factor; k++) {
			for (Triple triple : own) {
				out.getDefaultGraph().add(Triple.create(renamed(triple.getSubject(), worlds, groups, k), triple.getPredicate(), renamed(triple.getObject(), worlds, groups, k)));
			}
			for (Node world : worlds) {
				if (!baseData.containsNamedModel(world.getURI())) {
					continue;
				}
				Node copy = NodeFactory.createURI(copyName(world.getURI(), k));
				baseData.getNamedModel(world.getURI()).listStatements().forEachRemaining(s -> out.add(Quad.create(copy, s.asTriple())));
			}
		}
		return out;
	}

	private static Node renamed(Node node, Set<Node> worlds, Set<Node> groups, int k) {
		return worlds.contains(node) || groups.contains(node) ? NodeFactory.createURI(copyName(node.getURI(), k)) : node;
	}

	/**
	 * Writes the files of both arms next to the base.
	 *
	 * @param args the base file and the folder of the output
	 * @throws IOException if a file cannot be written
	 */
	public static void main(String[] args) throws IOException {
		Path base = Path.of(args[0]);
		Path out = Path.of(args[1]);
		boolean typed = args.length > 2 && args[2].equals("typed");
		Files.createDirectories(out);
		BaseCounts counts = count(base);
		for (Variant variant : REALITY) {
			if (variant.triples() > 0) {
				Files.writeString(out.resolve("renaissance-wd-5000-inert-" + variant.name() + ".trig"), addition(variant.paintingFactor() * counts.paintings(), variant.triples(), typed),
					StandardCharsets.UTF_8);
			}
		}
		Dataset data = RDFDataMgr.loadDataset(base.toString());
		for (int factor : WORLD_FACTORS) {
			if (factor > 1) {
				try (OutputStream stream = Files.newOutputStream(out.resolve("renaissance-wd-5000-worlds-x" + factor + ".trig"))) {
					RDFDataMgr.write(stream, copies(data, factor), Lang.TRIG);
				}
			}
		}
		System.out.println("written in " + out + ": " + counts);
	}
}
