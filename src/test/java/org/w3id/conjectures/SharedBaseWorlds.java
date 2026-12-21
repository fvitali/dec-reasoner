/*
 * SPDX-License-Identifier: MIT
 * SharedBaseWorlds.java - generated unions of two graphs with a plain schema or a schema with restrictions and enumerations, for the independent tests of the shared base.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.apache.jena.graph.Graph;

/**
 * Pairs of graphs (the closures of two worlds) with a schema and clusters of individuals, each cluster with the kind of thing that makes a violation, or none, so that one union has many
 * violations in different pieces. The schema is {@link Flavor#PLAIN} (only sub-classes, sub-properties, domains, ranges, disjointnesses, equivalences, inverses and typings of properties) or
 * {@link Flavor#RESTRICTED} (the same and a restriction on a value, an enumeration, an existential restriction and a cardinality). Written from the description of the schema that the
 * cut calls plain, not from the code.
 */
final class SharedBaseWorlds {
	enum Flavor {
		PLAIN, RESTRICTED
	}

	/** Where the statements of the schema are written: in both graphs, in the first only, or the half of them in each. */
	enum Place {
		BOTH, FIRST, SPLIT
	}

	/** One generated union. */
	record Pair(String name, String first, String second, int clusters, int violating) {
		Graph[] graphs() {
			return new Graph[] { SlicingKit.parse(first), SlicingKit.parse(second) };
		}
	}

	private static final String PLAIN_SCHEMA_ONE = "ex:C1 a owl:Class . ex:C2 a owl:Class . ex:C1 owl:disjointWith ex:C2 . ex:C3 a owl:Class ; rdfs:subClassOf ex:C1 . "
		+ "ex:f a owl:ObjectProperty, owl:FunctionalProperty . ex:d a owl:DatatypeProperty ; rdfs:range xsd:integer . ";
	private static final String PLAIN_SCHEMA_TWO = "ex:p a owl:ObjectProperty ; rdfs:domain ex:C1 ; rdfs:range ex:C3 . ex:q rdfs:subPropertyOf ex:p . ex:inv owl:inverseOf ex:p . "
		+ "ex:E1 owl:equivalentClass ex:C3 . ex:label a owl:AnnotationProperty . ";
	private static final String RESTRICTED_SCHEMA_ONE = "ex:C4 a owl:Class ; rdfs:subClassOf ex:R1 . ex:R1 a owl:Restriction ; owl:onProperty ex:q1 ; owl:hasValue ex:v1 . ex:C4 owl:disjointWith ex:C2 . "
		+ "ex:O a owl:Class ; owl:oneOf ex:l1 . ex:l1 rdf:first ex:e1 ; rdf:rest ex:l2 . ex:l2 rdf:first ex:e2 ; rdf:rest ex:l3 . ex:l3 rdf:first ex:e3 ; rdf:rest rdf:nil . ex:O owl:disjointWith ex:C2 . ";
	private static final String RESTRICTED_SCHEMA_TWO = "ex:C5 a owl:Class ; rdfs:subClassOf ex:R2 . ex:R2 a owl:Restriction ; owl:onProperty ex:r1 ; owl:someValuesFrom ex:C1 . "
		+ "ex:C6 a owl:Class ; rdfs:subClassOf ex:R3 . ex:R3 a owl:Restriction ; owl:onProperty ex:r2 ; owl:maxCardinality 1 . ex:r2 a owl:ObjectProperty . ";

	/** The kinds of cluster. The ones from 0 to 7 need only a plain schema; the others, the restricted one. */
	private static final int PLAIN_KINDS = 8;
	private static final int ALL_KINDS = 13;

	private SharedBaseWorlds() {
	}

	/**
	 * One union.
	 *
	 * @param seed what decides everything about it
	 * @param flavor the schema
	 * @param place where the schema is written
	 * @param clusters how many clusters of individuals
	 * @param density the percent of the clusters that carry a violation
	 */
	static Pair pair(long seed, Flavor flavor, Place place, int clusters, int density) {
		Random random = new Random(seed * 31 + flavor.ordinal() * 7 + place.ordinal());
		StringBuilder first = new StringBuilder();
		StringBuilder second = new StringBuilder();
		List<String> schema = new ArrayList<>(List.of(PLAIN_SCHEMA_ONE, PLAIN_SCHEMA_TWO));
		if (flavor == Flavor.RESTRICTED) {
			schema.add(RESTRICTED_SCHEMA_ONE);
			schema.add(RESTRICTED_SCHEMA_TWO);
		}
		for (int i = 0; i < schema.size(); i++) {
			switch (place) {
				case BOTH -> {
					first.append(schema.get(i)).append('\n');
					second.append(schema.get(i)).append('\n');
				}
				case FIRST -> first.append(schema.get(i)).append('\n');
				case SPLIT -> (i % 2 == 0 ? first : second).append(schema.get(i)).append('\n');
			}
		}
		int violating = 0;
		int kinds = flavor == Flavor.PLAIN ? PLAIN_KINDS : ALL_KINDS;
		for (int i = 0; i < clusters; i++) {
			boolean violate = random.nextInt(100) < density;
			int kind = violate ? 1 + random.nextInt(kinds - 1) : 0;
			violating += violate ? 1 : 0;
			cluster(kind, i, random, first, second);
		}
		return new Pair(flavor + "/" + place + "/seed " + seed, first.toString(), second.toString(), clusters, violating);
	}

	/** A cluster of statements: kind 0 is benign, the others are a violation (alone in a graph, or only when the two are together) or something close to it. */
	private static void cluster(int kind, int i, Random random, StringBuilder a, StringBuilder b) {
		String n = Integer.toString(i);
		switch (kind) {
			case 0 -> {
				a.append("ex:s").append(n).append(" ex:label \"v").append(n).append("\" ; ex:near ex:s").append(i + 1000).append(" .\n");
				if (random.nextBoolean()) {
					b.append("ex:s").append(n).append(" ex:label \"v").append(n).append("\" .\n");
				}
				if (random.nextInt(3) == 0) {
					b.append("ex:h").append(n).append(" ex:f ex:m").append(n).append(" .\n");
					a.append("ex:h").append(n).append(" ex:f ex:m").append(n).append(" .\n");
				}
			}
			case 1 -> {
				// a violation that only the union has: two disjoint classes, one in each
				a.append("ex:a").append(n).append(" a ex:C1 .\n");
				b.append("ex:a").append(n).append(" a ex:C2 .\n");
			}
			case 2 -> a.append("ex:a").append(n).append(" a ex:C1, ex:C2 .\n");
			case 3 -> {
				a.append("ex:h").append(n).append(" ex:f ex:m").append(n).append(" . ex:m").append(n).append(" owl:differentFrom ex:n").append(n).append(" .\n");
				b.append("ex:h").append(n).append(" ex:f ex:n").append(n).append(" .\n");
			}
			case 4 -> b.append("ex:z").append(n).append(" ex:d \"abc").append(n).append("\" .\n");
			case 5 -> {
				a.append("ex:u").append(n).append(" ex:p ex:w").append(n).append(" .\n");
				b.append("ex:w").append(n).append(" a ex:C2 .\n");
			}
			case 6 -> {
				a.append("ex:u").append(n).append(" ex:q ex:w").append(n).append(" .\n");
				b.append("ex:u").append(n).append(" a ex:C2 .\n");
			}
			case 7 -> {
				a.append("ex:z").append(n).append(" ex:d 12 .\n");
				b.append("ex:z").append(n).append(" ex:d \"x").append(n).append("\"^^xsd:integer .\n");
			}
			case 8 -> {
				a.append("ex:a").append(n).append(" a ex:C4 .\n");
				b.append("ex:a").append(n).append(" a ex:C2 .\n");
			}
			case 9 -> {
				// a member of the enumeration is also of a class that the enumeration is disjoint from
				a.append("ex:e").append(1 + random.nextInt(3)).append(" a ex:C2 .\n");
			}
			case 10 -> {
				a.append("ex:x").append(n).append(" a ex:O ; owl:differentFrom ex:e1, ex:e2, ex:e3 .\n");
			}
			case 11 -> {
				a.append("ex:c").append(n).append(" a ex:C6 ; ex:r2 ex:y").append(n).append(" . ex:y").append(n).append(" owl:differentFrom ex:y2").append(n).append(" .\n");
				b.append("ex:c").append(n).append(" ex:r2 ex:y2").append(n).append(" .\n");
			}
			default -> {
				a.append("ex:k").append(n).append(" a ex:C4 .\n");
				b.append("ex:k").append(n).append(" a ex:C1, ex:C2 .\n");
			}
		}
	}
}
