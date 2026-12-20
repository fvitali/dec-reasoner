/*
 * SPDX-License-Identifier: MIT
 * RealityBaseTest.java - a world that receives the reality is validated as the reality (validated once) and what it adds (C3 of E09-T141): the same verdict as the validation of the whole graph, with the switch on and off.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@code dec.opt.realityBase} ({@link OwlControl#REALITY_BASE_PROPERTY}), {@code docs/paper/diagnosi-full-annidati-10k.md} section 11.3: a world whose closure holds the closure of the reality (5,000 statements or more) is
 * validated as two parts, the reality, which is valid and validated once for every evaluation, and what the world adds to it. The world holds the reality with the blank nodes that OWL Full invented for it under
 * other names (every closure of the backend has its own), so the reality is found in the world under a match of the blank nodes; where it is not found the validation is the one of the whole graph. Every test asks the
 * same of the switch on and off and of Jena on the whole graph: the verdict, and the nodes with a name that the report blames, are the same; the counter of the evaluation says whether the reality was a part.
 */
class RealityBaseTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PRE = WitnessMergeKit.PRE;
	/** The schema, individuals of OWL Full that need witnesses, and what the cases add; {@code m} is a {@code C}, which a {@code B} may not be. */
	private static final String SEED = ":K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:someValuesFrom :A ] .\n:A a owl:Class .\n:q a owl:ObjectProperty .\n"
		+ ":B a owl:Class ; owl:disjointWith :C .\n:C a owl:Class .\n:x a :K .\n:y a :K .\n:m a :C .\n";
	private static final String EX = "urn:example:merge:";
	private static final int ENOUGH = 5200;

	private Map<String, String> was;

	@AfterEach
	void restore() {
		if (was != null) {
			SharedBaseKit.restore(was);
		}
		System.clearProperty(OwlControl.REALITY_BASE_PROPERTY);
		WitnessMerge.forgetHints();
	}

	private static Graph parse(String turtle) {
		Graph g = GraphFactory.createDefaultGraph();
		RDFDataMgr.read(g, new StringReader(PRE + turtle), null, Lang.TURTLE);
		return g;
	}

	/** The statements of the padding that bring a graph to the size of a reality that is validated once for all. */
	private static void pad(Graph g) {
		Node type = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type");
		for (int i = 0; g.size() < ENOUGH; i++) {
			g.add(Triple.create(NodeFactory.createURI(EX + "pad" + i), type, NodeFactory.createURI(EX + "Pad")));
			g.add(Triple.create(NodeFactory.createURI(EX + "pad" + i), NodeFactory.createURI(EX + "v"), NodeFactory.createLiteralString("v" + i)));
		}
	}

	private static Graph copy(Graph source) {
		Graph out = GraphFactory.createDefaultGraph();
		source.find().forEachRemaining(out::add);
		return out;
	}

	private static Graph closure(Reasoner backend, String seed) {
		return SharedBaseKit.closure(backend, parse(seed));
	}

	/** What the control says of a world by itself, with the switch as given: whether it is valid, the nodes with a name that it blames, and the times that the reality was a part. */
	private record Said(boolean valid, Set<Node> blamed, long realityAsPart) {
	}

	private static DecWorld world(String name, DecWorld.Kind kind, Graph core) {
		DecWorld world = new DecWorld(name, kind, null, null, core);
		world.setGraphs(core, GraphFactory.createDefaultGraph());
		return world;
	}

	private Said say(Reasoner backend, Graph reality, Graph core, boolean on) {
		was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
		System.setProperty(OwlControl.REALITY_BASE_PROPERTY, Boolean.toString(on));
		DecWorld realityWorld = world("reality", DecWorld.Kind.REALITY, reality);
		OwlControl control = new OwlControl(backend, realityWorld, Declarations.read(GraphFactory.createDefaultGraph()));
		EvaluationStats stats = EvaluationStats.begin();
		try {
			var report = control.ofSelf(world("world", DecWorld.Kind.NAMED, core));
			return new Said(report.isValid(), report.isValid() ? Set.of() : OwlControl.focuses(report), stats.total(EvaluationStats.Counter.REALITY_BASE));
		} finally {
			EvaluationStats.end();
		}
	}

	/** What Jena says of the graph whole, with the statements that the controls do not give to the validation (the axioms of the backend) left out. */
	private static Said jena(Reasoner backend, Graph core) {
		SharedBaseKit.Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, core));
		return new Said(whole.valid(), whole.blamed(), 0);
	}

	/** The answer of the control with the switch on and off against the one of Jena on the whole: the same verdict and the same nodes blamed, and the counters of the part that the reality was. */
	private void sameVerdict(String name, Reasoner backend, Graph reality, Graph core, boolean expectedValid, long partsOn) {
		Said on = say(backend, copy(reality), copy(core), true);
		Said off = say(backend, copy(reality), copy(core), false);
		Said whole = jena(backend, core);
		assertEquals(expectedValid, whole.valid(), name + ": Jena on the whole graph");
		assertEquals(whole.valid(), on.valid(), name + ": the switch on says what Jena says");
		assertEquals(whole.valid(), off.valid(), name + ": the switch off says what Jena says");
		assertEquals(whole.blamed(), on.blamed(), name + ": the nodes blamed with the switch on");
		assertEquals(whole.blamed(), off.blamed(), name + ": the nodes blamed with the switch off");
		if (partsOn >= 0) {
			assertEquals(partsOn, on.realityAsPart(), name + ": the times that the reality was a part, switch on");
		} else {
			assertTrue(on.realityAsPart() <= 1, name + ": at most once");
		}
		assertEquals(0, off.realityAsPart(), name + ": off, the graph is validated whole");
	}

	/** The reality: the closure of the seed in OWL Full with the witnesses that it invents, and the padding. The world: the closure of the same seed again, with other witnesses, the padding, and what is added. */
	private static Graph[] pair(Reasoner backend, String added) {
		Graph reality = closure(backend, SEED);
		pad(reality);
		Graph core = closure(backend, SEED);
		pad(core);
		if (!added.isEmpty()) {
			parse(added).find().forEachRemaining(core::add);
		}
		return new Graph[] { reality, core };
	}

	private static boolean blankNodesAreOtherNodes(Graph a, Graph b) {
		Set<Node> blanks = new HashSet<>();
		a.find().forEachRemaining(t -> {
			if (t.getSubject().isBlank()) {
				blanks.add(t.getSubject());
			}
			if (t.getObject().isBlank()) {
				blanks.add(t.getObject());
			}
		});
		boolean[] shared = { false };
		b.find().forEachRemaining(t -> shared[0] |= blanks.contains(t.getSubject()) || blanks.contains(t.getObject()));
		return !blanks.isEmpty() && !shared[0];
	}

	// the cases: the reality is found in the world, whatever the world adds

	/** A world that adds nothing valid: the reality is found under the match of the witnesses; the verdict is valid. */
	@Test
	void aWorldThatAddsAValidStatementIsValidAsTheReality() {
		Reasoner backend = WitnessMergeKit.full();
		Graph[] graphs = pair(backend, ":n1 a :C .\n:n1 :v \"added\" .\n");
		assertTrue(blankNodesAreOtherNodes(graphs[0], graphs[1]), "the premise: the witnesses of the world are not the ones of the reality");
		sameVerdict("valid", backend, graphs[0], graphs[1], true, 1);
	}

	/** What the world adds is in conflict with a statement of the reality (the individual {@code m} is a {@code C} there): not valid, and the node blamed is the same as in the validation of the whole graph. */
	@Test
	void aWorldThatAddsAConflictWithTheRealityIsNotValid() {
		Reasoner backend = WitnessMergeKit.full();
		Graph[] graphs = pair(backend, ":m a :B .\n");
		sameVerdict("clash with the reality", backend, graphs[0], graphs[1], false, 1);
	}

	/** What the world adds is in conflict with itself, and the reality has nothing to do with it. */
	@Test
	void aWorldThatAddsAConflictOfItsOwnIsNotValid() {
		Reasoner backend = WitnessMergeKit.full();
		Graph[] graphs = pair(backend, ":z a :B , :C .\n");
		sameVerdict("clash of its own", backend, graphs[0], graphs[1], false, 1);
	}

	/** What the world adds is a statement about a witness' individual: a new class for {@code x}, which the witness of {@code x} has by the restriction. */
	@Test
	void aWorldThatAddsToAnIndividualThatHasAWitnessIsAsTheWholeSaysIt() {
		Reasoner backend = WitnessMergeKit.full();
		Graph[] valid = pair(backend, ":x :v \"more\" .\n");
		sameVerdict("a value for x", backend, valid[0], valid[1], true, 1);
		Graph[] invalid = pair(backend, ":x a :B , :C .\n");
		sameVerdict("x in two disjoint classes", backend, invalid[0], invalid[1], false, 1);
	}

	/** The world that is the reality up to the names and adds nothing: there is nothing to validate besides the reality, and the graph is validated whole (no part is made of nothing). */
	@Test
	void aWorldThatAddsNothingIsValidatedAsAWholeGraph() {
		Reasoner backend = WitnessMergeKit.full();
		Graph[] graphs = pair(backend, "");
		sameVerdict("nothing added", backend, graphs[0], graphs[1], true, 0);
	}

	// the cases of doubt: the reality is not found in the world, the answer is the one of the whole graph

	/** A statement of the reality that the world does not have (and that the backend reads): the world does not hold the reality, so the graph is validated whole. */
	@Test
	void aWorldThatLacksAStatementOfTheRealityIsValidatedWhole() {
		Reasoner backend = WitnessMergeKit.full();
		Graph[] graphs = pair(backend, ":m a :B .\n");
		// without "m a C" the addition "m a B" is not a clash any more: the verdict says what the whole graph says, valid
		graphs[1].delete(Triple.create(NodeFactory.createURI(EX + "m"), NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type"), NodeFactory.createURI(EX + "C")));
		sameVerdict("a statement of the reality is missing", backend, graphs[0], graphs[1], true, 0);
	}

	/** The world has the statements of the reality that have no blank node and not the ones with the witnesses (it lacks them): the nodes of the reality cannot be matched, and the whole graph is validated. */
	@Test
	void aWorldWithoutTheWitnessesOfTheRealityIsValidatedWhole() {
		Reasoner backend = WitnessMergeKit.full();
		Graph[] graphs = pair(backend, ":m a :B .\n");
		Graph withoutWitnesses = GraphFactory.createDefaultGraph();
		graphs[1].find().filterDrop(t -> t.getSubject().isBlank() || t.getObject().isBlank()).forEachRemaining(withoutWitnesses::add);
		sameVerdict("no witness in the world", backend, graphs[0], withoutWitnesses, false, 0);
	}

	/** A world that holds less than the reality by far: it does not hold it, and is validated whole. */
	@Test
	void aWorldMuchSmallerThanTheRealityIsValidatedWhole() {
		Reasoner backend = WitnessMergeKit.full();
		Graph[] graphs = pair(backend, "");
		Graph small = parse(SEED + ":m a :B .\n");
		sameVerdict("a small world", backend, graphs[0], small, false, 0);
	}

	/**
	 * The statements among blank nodes under the match: the reality has {@code u1 r u2} between two anonymous individuals that differ by a statement of their own ({@code tag}); a world with the two under other
	 * names and the statement is found, a world with the two and not the statement is not (the match is made of the statements with terms that are not blank, and the one among blank nodes is looked for
	 * under it), and is validated whole.
	 */
	@Test
	void aStatementBetweenBlankNodesIsLookedForUnderTheMatch() {
		Reasoner backend = WitnessMergeKit.full();
		String anonymous = ":r a owl:ObjectProperty .\n_:u1 a :C ; :tag \"one\" ; :r _:u2 .\n_:u2 a :A ; :tag \"two\" .\n";
		String anonymousWithout = ":r a owl:ObjectProperty .\n_:u1 a :C ; :tag \"one\" .\n_:u2 a :A ; :tag \"two\" .\n";
		Graph reality = closure(backend, SEED + anonymous);
		pad(reality);
		Graph found = closure(backend, SEED + anonymous);
		pad(found);
		parse(":m a :B .\n").find().forEachRemaining(found::add);
		sameVerdict("the statement is found", backend, reality, found, false, 1);
		Graph lacking = closure(backend, SEED + anonymousWithout);
		pad(lacking);
		parse(":m a :B .\n").find().forEachRemaining(lacking::add);
		sameVerdict("the statement is not found", backend, reality, lacking, false, 0);
	}

	/**
	 * Anonymous individuals that nothing tells apart (the same classes, no statement of their own), joined by a statement among them: the match may give one the place of the other, and then the statement
	 * is not found under it and the graph is validated whole. Either way the verdict is the one of the whole graph; whether the reality was a part is not fixed by the match, only that it was at most once.
	 */
	@Test
	void anonymousTwinsJoinedByAStatementGiveTheVerdictOfTheWholeWhicheverTheMatch() {
		Reasoner backend = WitnessMergeKit.full();
		String twins = ":r a owl:ObjectProperty .\n_:u1 a :C ; :r _:u2 .\n_:u2 a :C .\n";
		for (int attempt = 0; attempt < 3; attempt++) {
			Graph reality = closure(backend, SEED + twins);
			pad(reality);
			Graph core = closure(backend, SEED + twins);
			pad(core);
			parse(":m a :B .\n").find().forEachRemaining(core::add);
			sameVerdict("twins, attempt " + attempt, backend, reality, core, false, -1);
		}
	}

	/** Without a blank node at all (a reality of the backends that invent none, here the same seed without the restriction): the reality is found by the statements, and the answers are the same. */
	@Test
	void aRealityWithoutBlankNodesIsFoundByItsStatements() {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
		String plain = ":B a owl:Class ; owl:disjointWith :C .\n:C a owl:Class .\n:m a :C .\n";
		Graph reality = closure(backend, plain);
		pad(reality);
		for (String added : new String[] { ":n a :C .\n", ":m a :B .\n" }) {
			Graph core = closure(backend, plain);
			pad(core);
			parse(added).find().forEachRemaining(core::add);
			sameVerdict("no blank node, " + added.trim(), backend, reality, core, added.contains(":C"), 1);
		}
		assertFalse(reality.isEmpty());
	}
}
