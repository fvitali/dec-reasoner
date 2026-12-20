/*
 * SPDX-License-Identifier: MIT
 * RandomDatasets.java - pseudo-random datasets with nested worlds and identities, for the robustness tests of E04.
 */
package org.w3id.conjectures.batteria;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * The datasets of the robustness tests: the same seed always gives the same dataset. A dataset is a set of {@link Piece}s, one
 * triple each, so that a test can load them in any order, in chunks, and delete some of them.
 *
 * <p>What a dataset can hold: worlds cited from the reality and from other worlds (circles and self citations included), with
 * the four governing predicates, direct and inverse citations, shared worlds, triple terms and classic reifications as citations;
 * and, if asked, identities: {@code owl:sameAs} between individuals, between worlds, between a world and an individual, with
 * terms of dec, in chains and cycles, and what the base reasoner derives from functional and inverse functional properties,
 * {@code owl:hasKey} and {@code owl:maxCardinality 1}. The names are fixed: individuals {@code :i0...}, worlds {@code :w0...},
 * reification nodes {@code :r0...}, classes {@code :C0...}, properties {@code :p0 :p1 :f0 :g0}.
 */
final class RandomDatasets {
	/** The kinds of dataset. */
	enum Mix {
		/** No term of dec: the worlds are named graphs like any other, the data of Fuseki, with identities. */
		PLAIN,
		/** Worlds of dec, no construct that gives an identity. */
		NO_IDENTITY,
		/** Worlds of dec and identities. */
		IDENTITY
	}

	/** The governing predicates of the datasets, each of a different type of world. */
	static final List<String> GOVERNING = List.of(":believes", ":knows", ":supposes", ":quotes");
	/** The properties of the individuals: no counterpart is ever the subject or the object of a statement with one of them. */
	static final Set<String> PROPERTIES = Set.of(":p0", ":p1", ":f0", ":g0");
	/** The pattern of the names of the individuals, worlds and reification nodes of the datasets. */
	static final String NAME = ":[iwrkn]\\d+";

	/**
	 * One statement of a dataset.
	 *
	 * @param graph the name of the graph, or null for the default graph (the reality)
	 * @param triple the triple in TriG, without the final period
	 */
	record Piece(String graph, String triple) {
		/**
		 * The piece as TriG.
		 *
		 * @return the text
		 */
		String trig() {
			return graph == null ? triple + " .\n" : graph + " { " + triple + " . }\n";
		}

		/**
		 * The piece as a data block of a SPARQL update.
		 *
		 * @return the text
		 */
		String block() {
			return Fixtures.quadBlocks(trig()).get(0);
		}
	}

	/** A generated dataset. */
	static final class Dataset {
		/** The seed that made it. */
		final long seed;
		/** The pieces, distinct, in the order they were written. */
		final List<Piece> pieces;
		/** The names of the worlds, as written. */
		final Set<String> worlds;

		Dataset(long seed, List<Piece> pieces, Set<String> worlds) {
			this.seed = seed;
			this.pieces = List.copyOf(pieces);
			this.worlds = Set.copyOf(worlds);
		}

		/**
		 * The dataset as TriG, for the messages and for the parsers.
		 *
		 * @return the text
		 */
		String trig() {
			StringBuilder text = new StringBuilder();
			pieces.forEach(piece -> text.append(piece.trig()));
			return text.toString();
		}

		/**
		 * Whether an identity ties the name of a world to something that is not a world: the data then make an individual another name of
		 * a world, and the base reasoner, which rewrites the citations with the equal names, cites the individual as a world.
		 *
		 * @return true if some {@code owl:sameAs} has a world at one end and another thing at the other
		 */
		boolean tiesAWorldToAnIndividual() {
			for (Piece piece : pieces) {
				String[] part = piece.triple().split(" ");
				if (part.length == 3 && part[1].equals("owl:sameAs") && (worlds.contains(part[0]) != worlds.contains(part[2]))) {
					return true;
				}
			}
			return false;
		}

		/**
		 * The data blocks of some pieces, in their order.
		 *
		 * @param chosen the pieces
		 * @return the blocks
		 */
		static List<String> blocks(List<Piece> chosen) {
			return chosen.stream().map(Piece::block).toList();
		}

		/**
		 * The pieces in another order, which depends only on the seed given.
		 *
		 * @param shuffleSeed the seed of the shuffle
		 * @return the pieces, shuffled
		 */
		List<Piece> shuffled(long shuffleSeed) {
			List<Piece> order = new ArrayList<>(pieces);
			Collections.shuffle(order, new Random(shuffleSeed));
			return order;
		}

		/**
		 * The dataset with other pieces added at the end.
		 *
		 * @param more the pieces to add
		 * @return a new dataset
		 */
		Dataset with(List<Piece> more) {
			Set<Piece> all = new LinkedHashSet<>(pieces);
			all.addAll(more);
			return new Dataset(seed, new ArrayList<>(all), worlds);
		}
	}

	private final Random random;
	private final Set<Piece> pieces = new LinkedHashSet<>();
	private final int individuals;
	private final int worlds;
	private final Mix mix;
	private final boolean reifications;
	private int nodes;

	private RandomDatasets(long seed, Mix mix, boolean reifications) {
		this.random = new Random(seed);
		this.mix = mix;
		this.reifications = reifications;
		this.individuals = 3 + random.nextInt(4);
		this.worlds = 2 + random.nextInt(4);
	}

	/**
	 * Generates a dataset.
	 *
	 * @param seed the seed
	 * @param mix what the dataset holds
	 * @param reifications whether the worlds can be cited by classic reifications
	 * @return the dataset
	 */
	static Dataset generate(long seed, Mix mix, boolean reifications) {
		return new RandomDatasets(seed, mix, reifications).build(seed);
	}

	private Dataset build(long seed) {
		Set<String> worldNames = new LinkedHashSet<>();
		for (int i = 0; i < worlds; i++) {
			worldNames.add(":w" + i);
		}
		if (mix != Mix.PLAIN) {
			GOVERNING.forEach(predicate -> add(null, predicate + " a dec:" + List.of("doxastic", "epistemic", "conjectural", "verbatim").get(GOVERNING.indexOf(predicate)) + "Predicate"));
			add(null, ":isBelievedBy a dec:doxasticReversePredicate");
			add(null, ":isKnownBy a dec:epistemicReversePredicate");
			add(null, ":i0 :believes :w0");
		}
		add(null, ":C0 rdfs:subClassOf :C1");
		for (int i = 0; i < worlds; i++) {
			for (int n = 1 + random.nextInt(3); n > 0; n--) {
				content(":w" + i);
			}
			if (mix != Mix.PLAIN && random.nextInt(5) == 0) {
				add(null, ":w" + i + " a dec:sharedWorld");
			}
		}
		for (int n = 2 + random.nextInt(3); n > 0; n--) {
			content(null);
		}
		if (mix != Mix.NO_IDENTITY) {
			for (int n = 2 + random.nextInt(4); n > 0; n--) {
				identity(place());
			}
		}
		return new Dataset(seed, new ArrayList<>(pieces), worldNames);
	}

	private void add(String graph, String triple) {
		pieces.add(new Piece(graph, triple));
	}

	private String individual() {
		return ":i" + random.nextInt(individuals);
	}

	private String world() {
		return ":w" + random.nextInt(worlds);
	}

	private String cls() {
		return ":C" + random.nextInt(3);
	}

	private String property() {
		return ":p" + random.nextInt(2);
	}

	/** The graph a statement goes to: the reality or a world. */
	private String place() {
		return random.nextInt(10) < 4 ? null : world();
	}

	/** A random statement of the content of a graph. */
	private void content(String graph) {
		switch (random.nextInt(10)) {
			case 0, 1 -> add(graph, individual() + " a " + cls());
			case 2, 3 -> add(graph, individual() + " " + property() + " " + individual());
			case 4 -> add(graph, cls() + " rdfs:subClassOf " + cls());
			case 5, 6 -> citation(graph, world());
			case 7 -> citation(graph, "<< " + believed() + " >>");
			case 8 -> {
				if (reifications) {
					citation(graph, reification(graph));
				} else {
					add(graph, individual() + " " + property() + " " + individual());
				}
			}
			default -> add(graph, world() + " :isBelievedBy " + individual());
		}
	}

	/** An actor cites something, with a governing predicate; without dec the citation is a statement like any other. */
	private void citation(String graph, String cited) {
		add(graph, individual() + " " + GOVERNING.get(random.nextInt(GOVERNING.size())) + " " + cited);
	}

	private String believed() {
		return random.nextBoolean() ? individual() + " a " + cls() : individual() + " " + property() + " " + individual();
	}

	/** The four triples of a classic reification, in a graph; returns its node. */
	private String reification(String graph) {
		String node = ":r" + nodes++;
		boolean typed = random.nextBoolean();
		add(graph, node + " a rdf:Statement");
		add(graph, node + " rdf:subject " + individual());
		add(graph, node + " rdf:predicate " + (typed ? "rdf:type" : property()));
		add(graph, node + " rdf:object " + (typed ? cls() : individual()));
		return node;
	}

	/** Some of what makes two names one, in a graph. */
	private void identity(String graph) {
		switch (random.nextInt(9)) {
			case 0 -> add(graph, individual() + " owl:sameAs " + individual());
			case 1 -> add(graph, world() + " owl:sameAs " + world());
			case 2 -> add(graph, world() + " owl:sameAs " + individual());
			case 3 -> add(graph, mix == Mix.PLAIN ? ":believes owl:sameAs :knows" : new String[] { ":i0 owl:sameAs dec:reality", "dec:epistemicWorld owl:sameAs :i1",
				":believes owl:sameAs dec:doxasticPredicate", ":w0 owl:sameAs dec:doxasticWorld", ":i2 owl:sameAs dec:cognitiveWorld" }[random.nextInt(5)]);
			case 4 -> chain(graph);
			case 5 -> {
				add(graph, ":f0 a owl:FunctionalProperty");
				add(graph, individual() + " :f0 :i0");
				add(graph, ":i1 :f0 :i" + random.nextInt(individuals));
				add(graph, ":i1 :f0 :i2");
			}
			case 6 -> {
				add(graph, ":g0 a owl:InverseFunctionalProperty");
				add(graph, individual() + " :g0 :i0");
				add(graph, individual() + " :g0 :i0");
			}
			case 7 -> {
				add(graph, ":C0 owl:hasKey :n1");
				add(graph, ":n1 rdf:first :p0");
				add(graph, ":n1 rdf:rest rdf:nil");
				add(graph, individual() + " a :C0");
				add(graph, individual() + " :p0 :i0");
				add(graph, individual() + " a :C0");
				add(graph, individual() + " :p0 :i0");
			}
			default -> {
				add(graph, ":C1 rdfs:subClassOf :n0");
				add(graph, ":n0 a owl:Restriction");
				add(graph, ":n0 owl:onProperty :p1");
				add(graph, ":n0 owl:maxCardinality \"1\"^^xsd:nonNegativeInteger");
				add(graph, individual() + " a :C1");
				add(graph, ":i1 :p1 :i0");
				add(graph, ":i1 :p1 :i2");
			}
		}
	}

	/** A chain of identities between new names that the data speak of, closed into a cycle half of the times. */
	private void chain(String graph) {
		int length = 3 + random.nextInt(6);
		for (int i = 0; i < length - 1; i++) {
			add(graph, ":k" + i + " owl:sameAs :k" + (i + 1));
		}
		if (random.nextBoolean()) {
			add(graph, ":k" + (length - 1) + " owl:sameAs :k0");
		}
		add(place(), ":k" + random.nextInt(length) + " a " + cls());
		add(place(), individual() + " " + property() + " :k" + random.nextInt(length));
	}
}
