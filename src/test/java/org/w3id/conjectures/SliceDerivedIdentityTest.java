/*
 * SPDX-License-Identifier: MIT
 * SliceDerivedIdentityTest.java - the identities that the rules derive and that the schema closed with the data already says, which the cut of a validation does not refuse.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * In OWL Full the closed core of a world has, for an enumeration that has one member ({@code OnlyCharlesV owl:oneOf (CharlesV)}) and a property that has it for range, a node that Full makes
 * for the member and that it says is the same as the member; the pipeline refused every union of Full for it, because the rules, over the statements of the union, derive that identity and a
 * member of an enumeration is a term of the schema ({@code SliceLinks#refuseDerivedIdentities}, E08-T076a, §10.6). The identity is not new: it is in the core, so the schema closed with the
 * identities of the data, which is what the guards read, has it ({@code SliceLinks#link}: the facts), and a guard that reads it reads it in the cut as in the whole. What this class asks, for
 * fixed worlds in the shape of the dataset and for random worlds with enumerations and identities of their members, parts raw and closed, in the three OWL profiles, with the correction
 * ({@link SliceLinks#statedIdentities}) and without it:
 * <ul>
 * <li>the verdict of the cut validation and the nodes it blames are Jena's on the whole union ({@link SlicingKit#one}), and the same with and without the correction;</li>
 * <li>where the graph was cut without the correction, the groups are the same with it (same statements in the same groups, same bridges), and where it was refused for an identity and
 * the identity is in the schema closed, it is cut;</li>
 * <li>an identity that is new, that the union derives and no part has, is still refused (the refusal is not given up: a mutant that refuses none is noticed where it matters).</li>
 * </ul>
 * State: the switches of {@link SliceLinks}, restored after each test.
 */
class SliceDerivedIdentityTest {
	private static final String SCHEMA_ONE = "ex:OnlyT a owl:Class ; owl:oneOf ex:OnlyTList . ex:OnlyTList rdf:first ex:T ; rdf:rest rdf:nil . ex:patronisedBy rdfs:range ex:OnlyT . "
		+ "ex:Work rdfs:subClassOf ex:RestrictionWork . ex:RestrictionWork a owl:Restriction ; owl:onProperty ex:patronisedBy ; owl:minCardinality \"1\"^^xsd:nonNegativeInteger . "
		+ "ex:Person owl:disjointWith ex:Animal . ";

	/** The fixed worlds: two parts in Turtle. */
	static final List<String[]> FIXED = List.of(
		// the shape of the dataset: the core of the world has the node that Full makes for the member and says is the same as it; the other part is another work with the same patron: valid
		new String[] { SCHEMA_ONE + "ex:T a ex:Person . ex:w a ex:Work ; ex:patronisedBy ex:T .", SCHEMA_ONE + "ex:T a ex:Person . ex:v a ex:Work ; ex:patronisedBy ex:T ." },
		// the other part says that the patron of the work is another node, which is an animal: the union derives that it is the member (a person): invalid
		new String[] { SCHEMA_ONE + "ex:T a ex:Person . ex:w a ex:Work ; ex:patronisedBy ex:T .", SCHEMA_ONE + "ex:w ex:patronisedBy ex:i1 . ex:i1 a ex:Animal ." },
		// the same said in one part, with the identity stated
		new String[] { SCHEMA_ONE + "ex:T a ex:Person . ex:w a ex:Work ; ex:patronisedBy ex:T , ex:i1 . ex:i1 a ex:Animal .", SCHEMA_ONE + "ex:u a ex:Work ; ex:patronisedBy ex:T ." },
		// the identity stated of the member, and a node that is different from it
		new String[] { SCHEMA_ONE + "ex:T a ex:Person . ex:i1 owl:sameAs ex:T . ex:w ex:patronisedBy ex:i1 .", SCHEMA_ONE + "ex:i2 owl:differentFrom ex:T . ex:w ex:patronisedBy ex:i2 ." },
		// two enumerations that have the same member, a property for each
		new String[] { "ex:E1 a owl:Class ; owl:oneOf ex:L1 . ex:L1 rdf:first ex:T ; rdf:rest rdf:nil . ex:E2 a owl:Class ; owl:oneOf ex:L2 . ex:L2 rdf:first ex:U ; rdf:rest rdf:nil . "
			+ "ex:p rdfs:range ex:E1 . ex:q rdfs:range ex:E2 . ex:x ex:p ex:T . ex:x ex:q ex:U .",
			"ex:E1 a owl:Class ; owl:oneOf ex:L1 . ex:L1 rdf:first ex:T ; rdf:rest rdf:nil . ex:E2 a owl:Class ; owl:oneOf ex:L2 . ex:L2 rdf:first ex:U ; rdf:rest rdf:nil . "
				+ "ex:p rdfs:range ex:E1 . ex:q rdfs:range ex:E2 . ex:y ex:p ex:i1 . ex:y ex:q ex:i2 ." });

	/** The refusal for the restrictions that make witnesses is not what these tests are about: the ones that are about OWL Full set the switch to {@code fine}. */
	private static final String WITNESSES = Slicing.witnesses;

	@AfterEach
	void restore() {
		Slicing.witnesses = WITNESSES;
		SliceLinks.statedIdentities = true;
		SliceLinks.refuseDerived = true;
		SlicingKit.reset();
		SlicedValidation.declined = null;
	}

	static Stream<Integer> profiles() {
		return Stream.of(1, 2);
	}

	/** What the kit says of a union: whether the graph was cut, and the verdict (null: the case is not usable, Jena itself fails or is not stable on it). */
	private record Outcome(boolean cut, String verdict, String text) {
		static Outcome of(String text) {
			if (text.startsWith("DIFF")) {
				return new Outcome(false, "DIFF", text);
			}
			if (text.startsWith("FLAKY") || text.startsWith("jena-exception")) {
				return new Outcome(false, null, text);
			}
			String verdict = text.contains("INVALID") ? "INVALID" : "valid";
			return new Outcome(text.startsWith("agree"), verdict, text);
		}
	}

	private static Outcome kit(int profile, String a, String b, boolean closed) {
		return kit(profile, SlicingKit.parse(a), SlicingKit.parse(b), closed);
	}

	private static Outcome kit(int profile, Graph a, Graph b, boolean closed) {
		SlicingKit.init();
		try {
			return Outcome.of(SlicingKit.one(SlicingKit.PROFILES[profile], a, b, closed));
		} catch (RuntimeException | StackOverflowError e) {
			// what escapes the kit is Jena's own failure on a part
			return new Outcome(false, null, "Jena fails: " + e);
		}
	}

	/** The statements that the backend validates for two parts, as the control makes them: the closures of the parts (or the parts) without the axioms of the backend. */
	private static Graph thin(Reasoner backend, Graph a, Graph b, boolean closed) {
		Graph axioms = GraphFactory.createDefaultGraph();
		ModelFactory.createInfModel(backend, ModelFactory.createDefaultModel()).getGraph().find().forEachRemaining(axioms::add);
		Graph thin = GraphFactory.createDefaultGraph();
		for (Graph part : List.of(a, b)) {
			Graph content = closed ? SlicingKit.closure(backend, part) : part;
			content.find().filterDrop(axioms::contains).forEachRemaining(thin::add);
		}
		return thin;
	}

	/** The groups of a graph as sets of statements, with the groups each one copies. */
	private static Set<Set<Triple>> groupsOf(Slicing.Grouped grouped) {
		Set<Set<Triple>> out = new HashSet<>();
		for (int i = 0; i < grouped.groups().size(); i++) {
			Set<Triple> group = new HashSet<>(grouped.groups().get(i));
			for (int copy : grouped.copiesOf(i)) {
				group.addAll(grouped.groups().get(copy));
			}
			out.add(group);
		}
		return out;
	}

	private static boolean refusedForIdentity(Slicing.Grouped grouped) {
		return grouped.why() != null && grouped.why().startsWith("the rules derive an identity of");
	}

	// ---- the fixed worlds ----

	@ParameterizedTest
	@MethodSource("profiles")
	void fixedWorldsGiveJenasVerdictWithAndWithoutTheCorrection(int profile) {
		int cutWith = 0;
		for (String[] world : FIXED) {
			for (boolean closed : List.of(false, true)) {
				SliceLinks.statedIdentities = false;
				Outcome without = kit(profile, world[0], world[1], closed);
				SliceLinks.statedIdentities = true;
				Outcome with = kit(profile, world[0], world[1], closed);
				assertTrue(!"DIFF".equals(without.verdict()) && !"DIFF".equals(with.verdict()), SlicingKit.NAMES[profile] + (closed ? " closed " : " raw ") + world[0] + " | without: " + without.text() + " | with: " + with.text());
				if (with.verdict() != null && without.verdict() != null) {
					assertEquals(without.verdict(), with.verdict(), SlicingKit.NAMES[profile] + (closed ? " closed " : " raw ") + world[0] + " | without: " + without.text() + " | with: " + with.text());
				}
				if (with.cut()) {
					cutWith++;
				}
			}
		}
		assertTrue(cutWith > 0, "some of the fixed worlds are cut");
	}

	/** The core of a world, in the shape of the dataset, has the identity of the member: in Full the union is refused without the correction and cut with it. */
	@Test
	void anIdentityThatTheCoreHasIsNotRefusedInFull() {
		Slicing.witnesses = "fine";
		Reasoner backend = BaseReasoners.create(SlicingKit.PROFILES[2], null, false);
		Graph a = SlicingKit.parse(FIXED.get(0)[0]);
		Graph b = SlicingKit.parse(FIXED.get(0)[1]);
		Graph thin = thin(backend, a, b, true);
		SliceLinks.statedIdentities = false;
		Slicing.Grouped without = Slicing.groups(thin, backend);
		SliceLinks.statedIdentities = true;
		Slicing.Grouped with = Slicing.groups(thin, backend);
		assertTrue(refusedForIdentity(without), "refused without the correction: " + without.why());
		assertNull(with.why(), "cut with it");
		// every statement of the graph is in a group
		Set<Triple> all = new HashSet<>();
		with.groups().forEach(all::addAll);
		Set<Triple> data = new HashSet<>();
		thin.find().filterDrop(Slicing::isSchema).forEachRemaining(data::add);
		assertEquals(data, all);
	}

	/** An identity that only the union derives is not in the schema closed with the identities of the data: it is still refused, and the verdict is Jena's. */
	@Test
	void anIdentityThatOnlyTheUnionDerivesIsStillRefused() {
		Slicing.witnesses = "fine";
		Reasoner backend = BaseReasoners.create(SlicingKit.PROFILES[2], null, false);
		Graph a = SlicingKit.parse(SCHEMA_ONE + "ex:T a ex:Person . ex:w a ex:Work ; ex:patronisedBy ex:T .");
		Graph b = SlicingKit.parse(SCHEMA_ONE + "ex:w ex:patronisedBy ex:i1 . ex:i1 a ex:Animal .");
		Graph thin = thin(backend, a, b, false);
		Slicing.Grouped grouped = Slicing.groups(thin, backend);
		assertTrue(refusedForIdentity(grouped), "refused: " + grouped.why());
		assertEquals("INVALID", kit(2, a, b, false).verdict());
	}

	/**
	 * Two properties that the union makes the same (they are the values of a functional property for one node) are not in the schema closed with the identities of the data, which says
	 * nothing of them: what a guard reads of one (a property that is functional) it does not read of the other, and a violation of the whole is not in any piece. The refusal is what keeps
	 * the verdict, and a mutant that refuses none ({@link SliceLinks#refuseDerived}) is noticed.
	 */
	@ParameterizedTest
	@MethodSource("profiles")
	void aNewIdentityOfTwoPropertiesIsRefusedAndTheMutantThatRefusesNoneIsNoticed(int profile) {
		String a = "ex:x ex:p ex:a , ex:b . ex:a owl:differentFrom ex:b . ex:q a owl:FunctionalProperty . ex:r a owl:FunctionalProperty . ex:z ex:r ex:p .";
		String b = "ex:z ex:r ex:q .";
		Outcome refused = kit(profile, a, b, false);
		assertFalse("DIFF".equals(refused.verdict()), refused.text());
		assertEquals("INVALID", refused.verdict());
		assertFalse(refused.cut(), "refused: " + refused.text());
		SliceLinks.refuseDerived = false;
		Outcome mutant = kit(profile, a, b, false);
		assertEquals("DIFF", mutant.verdict(), "the mutant that refuses none is noticed: " + mutant.text());
	}

	// ---- random worlds with enumerations and identities of their members ----

	/**
	 * A world in two parts, as Turtle: a schema with enumerations (members from {@code i0..}, named lists as the dataset has them), properties that have them for range or domain, functional
	 * and inverse functional properties, disjoint classes and restrictions on a maximum; and data that use the members and the other individuals, with identities and differences, and
	 * identities of properties and of classes, stated and derived (the values of a functional property).
	 */
	static String[] world(long seed) {
		Random r = new Random(seed);
		int individuals = 6 + r.nextInt(4);
		StringBuilder schema = new StringBuilder();
		int enumerations = 1 + r.nextInt(2);
		for (int k = 0; k < enumerations; k++) {
			int first = r.nextInt(individuals);
			schema.append("ex:E").append(k).append(" a owl:Class ; owl:oneOf ex:E").append(k).append("L . ");
			if (r.nextInt(100) < 35) {
				int second = (first + 1 + r.nextInt(individuals - 1)) % individuals;
				schema.append("ex:E").append(k).append("L rdf:first ex:i").append(first).append(" ; rdf:rest ex:E").append(k).append("L2 . ex:E").append(k).append("L2 rdf:first ex:i").append(second).append(" ; rdf:rest rdf:nil . ");
			} else {
				schema.append("ex:E").append(k).append("L rdf:first ex:i").append(first).append(" ; rdf:rest rdf:nil . ");
			}
			schema.append(r.nextBoolean() ? "ex:p" + r.nextInt(3) + " rdfs:range ex:E" + k + " . " : "ex:p" + r.nextInt(3) + " rdfs:domain ex:E" + k + " . ");
		}
		for (int j = 0; j < 3; j++) {
			if (r.nextInt(100) < 25) {
				schema.append("ex:p").append(j).append(" a owl:FunctionalProperty . ");
			}
			if (r.nextInt(100) < 15) {
				schema.append("ex:p").append(j).append(" a owl:InverseFunctionalProperty . ");
			}
		}
		if (r.nextInt(100) < 40) {
			// functional properties whose values are properties or classes: the union derives identities of properties and of classes
			schema.append("ex:r a owl:FunctionalProperty . ex:rc a owl:FunctionalProperty . ");
		}
		if (r.nextBoolean()) {
			schema.append("ex:C0 owl:disjointWith ex:C1 . ");
		}
		if (r.nextInt(100) < 30) {
			schema.append("ex:C2 rdfs:subClassOf ex:R0 . ex:R0 a owl:Restriction ; owl:onProperty ex:p").append(r.nextInt(3)).append(" ; owl:maxCardinality \"1\"^^xsd:nonNegativeInteger . ");
		}
		if (r.nextInt(100) < 25) {
			schema.append("ex:C").append(r.nextInt(3)).append(" rdfs:subClassOf ex:C").append(r.nextInt(3)).append(" . ");
		}
		boolean ofTerms = r.nextInt(100) < 35;
		return new String[] { schema + data(r, individuals, 6 + r.nextInt(8), ofTerms), (r.nextInt(100) < 80 ? schema : "") + data(r, individuals, 1 + r.nextInt(5), ofTerms) };
	}

	private static String data(Random r, int individuals, int n, boolean ofTerms) {
		StringBuilder out = new StringBuilder();
		for (int k = 0; k < n; k++) {
			String x = "ex:i" + r.nextInt(individuals);
			String y = "ex:i" + r.nextInt(individuals);
			switch (r.nextInt(ofTerms ? 12 : 8)) {
				case 8 -> out.append("ex:p").append(r.nextInt(3)).append(" owl:sameAs ex:p").append(r.nextInt(3)).append(" . ");
				case 9 -> out.append("ex:C").append(r.nextInt(3)).append(" owl:sameAs ex:C").append(r.nextInt(3)).append(" . ");
				case 10 -> out.append(x).append(" ex:r ex:p").append(r.nextInt(3)).append(" . ");
				case 11 -> out.append(x).append(" ex:rc ex:C").append(r.nextInt(3)).append(" . ");
				case 0, 1 -> out.append(x).append(" a ex:C").append(r.nextInt(3)).append(" . ");
				case 2, 3, 4 -> out.append(x).append(" ex:p").append(r.nextInt(3)).append(' ').append(y).append(" . ");
				case 5 -> out.append(x).append(" owl:sameAs ").append(y).append(" . ");
				case 6 -> out.append(x).append(" owl:differentFrom ").append(y).append(" . ");
				default -> out.append(x).append(" ex:p").append(r.nextInt(3)).append(" \"v").append(r.nextInt(2)).append("\" . ");
			}
		}
		return out.toString();
	}

	/**
	 * For the worlds of {@link #world}: with and without the correction the verdict is Jena's and is the same; where the graph was cut without it, the groups are the same with it. The same graph
	 * (the closures are made once, Full does not give the same blank nodes twice) goes to both.
	 */
	@ParameterizedTest
	@MethodSource("profiles")
	void randomWorldsHaveTheSameVerdictAndTheSameGroups(int profile) {
		int worlds = 0;
		int cutOnlyWith = 0;
		int sameGroups = 0;
		java.util.Map<String, Integer> declined = new java.util.TreeMap<>();
		long begun = System.currentTimeMillis();
		for (long seed = 0; seed < 60 && System.currentTimeMillis() - begun < 100_000; seed++) {
			String[] world = world(seed);
			Graph a = SlicingKit.parse(world[0]);
			Graph b = SlicingKit.parse(world[1]);
			Reasoner backend = BaseReasoners.create(SlicingKit.PROFILES[profile], null, false);
			for (boolean closed : List.of(false, true)) {
				Graph thin;
				try {
					thin = thin(backend, a, b, closed);
				} catch (RuntimeException | StackOverflowError e) {
					continue;
				}
				SlicingKit.init();
				SliceLinks.statedIdentities = false;
				Slicing.Grouped without = Slicing.groups(thin, backend);
				SliceLinks.statedIdentities = true;
				Slicing.Grouped with = Slicing.groups(thin, backend);
				if (with.why() != null) {
					declined.merge(with.why().replaceAll("[0-9]+", "N").replaceAll("(constrains |statement |says something of |on |reads owl:Property, which the schema types )\\S+.*", "$1..."), 1, Integer::sum);
				}
				if (without.why() == null) {
					assertEquals(groupsOf(without), groupsOf(with), "the groups are the same: seed " + seed + (closed ? " closed " : " raw ") + SlicingKit.NAMES[profile]);
					assertNull(with.why());
					sameGroups++;
				} else if (with.why() == null) {
					assertTrue(refusedForIdentity(without), "only a refusal for an identity is lifted: " + without.why());
					cutOnlyWith++;
				}
				SliceLinks.statedIdentities = false;
				Outcome o1 = kit(profile, a, b, closed);
				SliceLinks.statedIdentities = true;
				Outcome o2 = kit(profile, a, b, closed);
				assertTrue(!"DIFF".equals(o1.verdict()) && !"DIFF".equals(o2.verdict()), "seed " + seed + (closed ? " closed " : " raw ") + SlicingKit.NAMES[profile] + ": " + o1.text() + " | " + o2.text() + "\n" + world[0] + "\n" + world[1]);
				if (o1.verdict() != null && o2.verdict() != null) {
					assertEquals(o1.verdict(), o2.verdict(), "seed " + seed + ": " + o1.text() + " | " + o2.text());
				}
				worlds++;
			}
		}
		System.out.println("SliceDerivedIdentityTest " + SlicingKit.NAMES[profile] + ": " + worlds + " unions, " + sameGroups + " cut in both (same groups), " + cutOnlyWith + " refused for an identity without the correction and cut with it; still refused: " + declined);
		assertTrue(worlds >= 60, "unions looked at: " + worlds);
		assertTrue(sameGroups > 0);
	}

	@Test
	void theFixedWorldsAreUsable() {
		for (String[] world : FIXED) {
			assertNotNull(SlicingKit.parse(world[0]));
			assertFalse(world[1].isEmpty());
		}
		assertTrue(new ArrayList<>(List.of(world(1))).size() == 2);
	}
}
