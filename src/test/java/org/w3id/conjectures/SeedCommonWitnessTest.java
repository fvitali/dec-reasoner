/*
 * SPDX-License-Identifier: MIT
 * SeedCommonWitnessTest.java - the seed of the common part and the witnesses of the existential restrictions of OWL Full, the case that puts the premise of docs/paper/progetto-cause-residue.md 7.6 to the test.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Jena OWL Full gives a witness to an existential restriction {@code Z subClassOf some(p, D)} (the rules {@code some1b} and {@code some1b2}, and {@code min1b} for {@code min(p, 1)}): a new blank node
 * {@code _:b} with {@code x p _:b} and {@code _:b type D}. The link {@code x p _:b} is guarded by {@code noValue(x, p)}: it is not made if the closure already says {@code x p y}. The typing
 * {@code _:b type D} is not guarded. The statement of E08-T051a is that the closure of a world with the seed of the common part ({@link CommonSeed}, {@code dec.opt.seedCommon}) and the one without it are
 * <em>equivalent</em> ({@link BlankHomomorphism}: same ground part, each one implied by the other), and its premise is doubtful: if the seed already gives {@code x p y}, the witness may not be born, and
 * unless {@code p} has a range that types {@code y} the information "x has a p of type D" could be lost. The case: three worlds with a common part of seven statements (the restriction, {@code q subPropertyOf p},
 * {@code x q y}, {@code x type Z}) and a statement each of their own, closed in sequence by one {@link BackendClosure} with the seed off and on ({@code dec.opt.seedCommon.min} lowered to three statements,
 * as in {@link SeedCommonDifferentialTest}); the second and the third world are the seeded ones.
 *
 * <p>Result of the run (2026-12-09): with a range that types {@code y} and with {@code min(p, 1)} alone the closures are equivalent; with {@code some(p, D)} and no range they are not, in the seeded
 * worlds: without the seed {@code x p _:b} and {@code _:b type D} are in the closure, with the seed there is {@code x p y} (from the common part) and a {@code _:b type D} that no {@code p} links to {@code x}, and
 * nothing in the closure says that {@code x} has a {@code p} of type {@code D}. That was a failure of the seed, corrected by E08-T053a: the seed checks the existential restrictions of the world
 * ({@link CommonSeed#certified}) and, in the case with no range, is not used, so the answers are equal; the test is a normal one now.
 */
class SeedCommonWitnessTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String EX = "urn:example:seed-witness:";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final int WORLDS = 3;
	/** The blank node of the restriction, declared by the worlds: a constant for the comparison, the same node in every world. */
	private static final Node RESTRICTION = NodeFactory.createBlankNode("restriction-of-Z");

	@BeforeEach
	void lowerTheLeastCommonPart() {
		System.setProperty(CommonSeed.MIN_PROPERTY, "3");
	}

	@AfterEach
	void restore() {
		System.clearProperty(CommonSeed.PROPERTY);
		System.clearProperty(CommonSeed.MIN_PROPERTY);
	}

	private static Node ex(String name) {
		return NodeFactory.createURI(EX + name);
	}

	private static Node uri(String iri) {
		return NodeFactory.createURI(iri);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	/** The common part: {@code Z} is a subclass of a restriction on {@code p} (with the given facet), {@code x} is a {@code Z} and has a {@code q} that is a {@code p}. */
	private static Set<Triple> commonPart(Triple facet, boolean rangeOfP) {
		Set<Triple> common = new HashSet<>();
		common.add(t(ex("Z"), uri(RDFS + "subClassOf"), RESTRICTION));
		common.add(t(RESTRICTION, uri(RDF + "type"), uri(OWL + "Restriction")));
		common.add(t(RESTRICTION, uri(OWL + "onProperty"), ex("p")));
		common.add(facet);
		common.add(t(ex("q"), uri(RDFS + "subPropertyOf"), ex("p")));
		common.add(t(ex("x"), ex("q"), ex("y")));
		common.add(t(ex("x"), uri(RDF + "type"), ex("Z")));
		if (rangeOfP) {
			common.add(t(ex("p"), uri(RDFS + "range"), ex("D")));
		}
		return common;
	}

	private static List<Graph> worlds(Set<Triple> common) {
		List<Graph> worlds = new ArrayList<>();
		for (int i = 0; i < WORLDS; i++) {
			Graph world = GraphFactory.createDefaultGraph();
			common.forEach(world::add);
			world.add(t(ex("own" + i), ex("related"), ex("thing" + i)));
			worlds.add(world);
		}
		return worlds;
	}

	/** The whole closures (with the blank nodes that the backend invents) of the worlds, closed in sequence by one closure, and how many worlds were seeded. */
	private record Closures(List<Set<Triple>> whole, int seeded) {
	}

	private static Closures close(List<Graph> worlds, boolean seed) {
		System.setProperty(CommonSeed.PROPERTY, String.valueOf(seed));
		EvaluationStats stats = EvaluationStats.begin();
		try {
			Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
			BackendClosure closures = new BackendClosure(backend, new ClosureMemo().begin(), stats, true);
			List<Set<Triple>> out = new ArrayList<>();
			for (Graph world : worlds) {
				Graph deduced = closures.deducedByBackend(world);
				assertTrue(deduced != null, "the world settles");
				out.add(new HashSet<>(UnionGraph.of(List.of(world, deduced)).find().toList()));
			}
			return new Closures(out, stats.seeded());
		} finally {
			EvaluationStats.end();
			System.clearProperty(CommonSeed.PROPERTY);
		}
	}

	/** The invented nodes {@code _:b} with {@code x p _:b} in a closure. */
	private static Set<Node> witnessesOfX(Set<Triple> closure) {
		Set<Node> out = new HashSet<>();
		for (Triple t : closure) {
			if (t.getSubject().equals(ex("x")) && t.getPredicate().equals(ex("p")) && t.getObject().isBlank()) {
				out.add(t.getObject());
			}
		}
		return out;
	}

	private static boolean hasWitnessOfType(Set<Triple> closure, Node type) {
		return witnessesOfX(closure).stream().anyMatch(b -> closure.contains(t(b, uri(RDF + "type"), type)));
	}

	/** Compares the closures of every world without and with the seed; the seeded worlds are the ones after the first. Returns the first verdict that is not an equivalence, or null. */
	private static String firstDifference(List<Graph> worlds, Closures without, Closures with) {
		for (int i = 0; i < worlds.size(); i++) {
			Set<Node> declared = new HashSet<>(List.of(RESTRICTION));
			BlankHomomorphism.Verdict verdict = BlankHomomorphism.compare(without.whole().get(i), with.whole().get(i), declared);
			if (!verdict.equivalent()) {
				return "world " + i + ": " + verdict.reason();
			}
		}
		return null;
	}

	/** Control: the common part has the range {@code p range D}, as the renaissance data have: the value {@code y} is a {@code D} and the seeded closure says all that the other does. */
	@Test
	void aRestrictionWhoseRangeTypesTheValueKeepsItsInformationWithTheSeed() {
		List<Graph> worlds = worlds(commonPart(t(RESTRICTION, uri(OWL + "someValuesFrom"), ex("D")), true));
		Closures without = close(worlds, false);
		Closures with = close(worlds, true);
		assertEquals(0, without.seeded(), "nothing is seeded with the switch off");
		assertTrue(with.seeded() >= 2, "the second and the third world are seeded, or the comparison is blind: " + with.seeded());
		assertTrue(hasWitnessOfType(without.whole().get(1), ex("D")), "without the seed the closure has a witness x p _:b with _:b of type D, or the comparison is blind");
		assertEquals(null, firstDifference(worlds, without, with));
	}

	/** {@code min(p, 1)} alone (no class {@code D}): the witness {@code x p _:b} says nothing that {@code x p y} does not, so losing it is not a loss, with or without a range. */
	@Test
	void aMinimumCardinalityAloneIsEquivalentWithTheSeed() {
		List<Graph> worlds = worlds(commonPart(t(RESTRICTION, uri(OWL + "minCardinality"), NodeFactory.createLiteralByValue(1, org.apache.jena.datatypes.xsd.XSDDatatype.XSDnonNegativeInteger)), false));
		Closures without = close(worlds, false);
		Closures with = close(worlds, true);
		assertTrue(with.seeded() >= 2, "the second and the third world are seeded: " + with.seeded());
		assertTrue(!witnessesOfX(without.whole().get(1)).isEmpty(), "without the seed the closure has a witness x p _:b, or the comparison is blind");
		assertEquals(null, firstDifference(worlds, without, with));
	}

	/**
	 * The premise of E08-T051a put to the test: {@code Z subClassOf some(p, D)}, no range of {@code p}, and the common part gives {@code x p y} (from {@code x q y} and {@code q subPropertyOf p}).
	 * Found by E08-T052a (the closure with the seed had no {@code x p _:b}, and the one without it had it with {@code _:b type D}; {@code y} is not a {@code D}) and corrected by E08-T053a: the
	 * certificate of the restrictions ({@link CommonSeed#certified}) does not hold (the value {@code y} of {@code x} is derived and is not a {@code D}), so no world is seeded and the answers are equal.
	 */
	@Test
	void anExistentialRestrictionWithoutARangeKeepsItsInformationWithTheSeed() {
		List<Graph> worlds = worlds(commonPart(t(RESTRICTION, uri(OWL + "someValuesFrom"), ex("D")), false));
		Closures without = close(worlds, false);
		Closures with = close(worlds, true);
		assertEquals(0, without.seeded(), "nothing is seeded with the switch off");
		assertEquals(0, with.seeded(), "the certificate refuses the seed: the value of x is not a D, so a witness of the restriction may be lost");
		assertTrue(hasWitnessOfType(without.whole().get(1), ex("D")), "without the seed the closure has a witness x p _:b with _:b of type D, or the comparison is blind");
		assertEquals(null, firstDifference(worlds, without, with), "the closure with the seed says that x has a p of type D");
	}
}
