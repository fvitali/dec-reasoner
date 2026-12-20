/*
 * SPDX-License-Identifier: MIT
 * SinglePassDefaultTest.java - by default every world is closed with one run of the backend, as Jena does; the fixed point is the option dec.opt.fixedPoint.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The decision of the user of 2026-12-09 (area "Misure" of {@code docs/invarianti.md}): the goal is efficiency and not completeness, and the constraint is to equal standard Jena in one
 * run, so the answer of a world is what one run of the backend gives, as in Jena and in Fuseki, whether the data call dec or not; the fixed point of the backend (Jena repeated on its own
 * result until a run adds nothing) is the option {@code dec.opt.fixedPoint}, off by default ({@link BackendClosure#FIXED_POINT_PROPERTY}).
 *
 * <p>What is checked, for RDFS, OWL Micro, Mini and Full, on the data of {@link OwlFixedPointTest} (fixed worlds, and random ones with fixed seeds), with the data in the reality (with an inert
 * statement of dec, so that dec is called) and in a world cited by a governing statement:
 * <ul>
 * <li>by default every closure is one run of the backend ({@link EvaluationStats#backendRuns()} is {@link EvaluationStats#closures()}), and what the answer says about the names of the user is
 * what Jena says in one run on the same statements;
 * <li>the optimizations that are built on the fixed point, all switched on, change nothing: with one run they are not applied (the twin of {@code owl:sameAs}, {@code oneOfSameAs},
 * {@code seedCommon}, with worlds that share most of what they hold so that the seed would be used; the slicing acts with one run since E08-T082a, and these worlds are too small to be cut), so the answer is still the one run of Jena;
 * <li>with the option on the answer is the fixed point, as before the decision, and the backend is run more than once for a chain that one run does not close.
 * </ul>
 * What is compared is the statements with a URI of the examples in the subject and in the object, different from each other: the vocabulary of the backend and the blank nodes it invents do not
 * come from the data, and are not comparable.
 */
class SinglePassDefaultTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String EX = "urn:example:owl-fixed-point:";
	private static final String OPTION = BackendClosure.FIXED_POINT_PROPERTY;
	/** The optimizations of the fixed point, with the properties that turn them on. */
	private static final Map<String, String> OPTIMIZATIONS = Map.of("dec.opt.forwardEquality", "true", "dec.opt.oneOfSameAs", "true", "dec.opt.seedCommon", "true",
		"dec.opt.seedCommon.min", "2", "dec.opt.slicing", "true");
	private static final long NOT_SETTLING_IN_FULL = 12;

	@AfterEach
	void restore() {
		System.clearProperty(OPTION);
		OPTIMIZATIONS.keySet().forEach(System::clearProperty);
	}

	/** The reasoners of the comparison. */
	enum Profile {
		RDFS(ReasonerRegistry::getRDFSReasoner), MICRO(ReasonerRegistry::getOWLMicroReasoner), MINI(ReasonerRegistry::getOWLMiniReasoner), FULL(ReasonerRegistry::getOWLReasoner);

		private final Supplier<Reasoner> make;

		Profile(Supplier<Reasoner> make) {
			this.make = make;
		}

		Reasoner reasoner() {
			return make.get();
		}
	}

	/** What an evaluation gave: the statements of the names of the user in the graph asked for, and the counters. */
	private record Answer(Set<String> rows, EvaluationStats stats) {
	}

	// ---- what is compared ----

	private static boolean isUser(Node node) {
		return node.isURI() && node.getURI().startsWith(EX);
	}

	/** The statements of a graph about the names of the user: a URI of the examples in the subject and in the object, different from each other; as sorted text. */
	private static Set<String> rows(Graph graph) {
		Set<String> out = new TreeSet<>();
		graph.find().forEachRemaining(t -> {
			if (isUser(t.getSubject()) && isUser(t.getObject()) && !t.getSubject().equals(t.getObject())) {
				out.add((t.getSubject().getURI() + " " + t.getPredicate().getURI() + " " + t.getObject().getURI()).replace(EX, ":"));
			}
		});
		return out;
	}

	/** One run of the reasoner of Jena on the graph, read whole: what Jena and Fuseki answer. */
	private static Set<String> oneRun(Reasoner reasoner, Graph data) {
		return rows(ModelFactory.createInfModel(reasoner, ModelFactory.createModelForGraph(copy(data))).getGraph());
	}

	/** The fixed point of the reasoner on the graph: Jena repeated on its own result. */
	private static Set<String> fixedPoint(Reasoner reasoner, Graph data) {
		return rows(BackendClosure.close(reasoner, copy(data)));
	}

	private static Graph copy(Graph graph) {
		Graph copy = GraphFactory.createDefaultGraph();
		graph.find().forEachRemaining(copy::add);
		return copy;
	}

	private static String ntriples(Graph graph) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		RDFDataMgr.write(out, graph, Lang.NTRIPLES);
		return out.toString(StandardCharsets.UTF_8);
	}

	// ---- the dataset ----

	private static final String PREFIXES = "PREFIX dec: <http://w3id.org/conjectures/>\n";
	private static final Node WORLD = NodeFactory.createURI("urn:example:single-pass:W");

	/**
	 * Loads the data in a dataset with the reasoner, in the reality (with the declaration of a shared world, which says nothing and calls dec) or in the worlds, one for each graph, each cited
	 * by a belief; reads the answer.
	 */
	private static List<Answer> evaluate(Reasoner backend, List<Graph> data, boolean inWorlds) {
		DecDataset dataset = new DecDataset(null, false, false, 120000, backend, "0");
		try {
			StringBuilder update = new StringBuilder(PREFIXES).append("INSERT DATA {\n<urn:example:single-pass:believes> a dec:doxasticPredicate .\n");
			if (inWorlds) {
				for (int i = 0; i < data.size(); i++) {
					update.append("<urn:example:single-pass:Alice> <urn:example:single-pass:believes> <urn:example:single-pass:W").append(i).append("> .\nGRAPH <urn:example:single-pass:W").append(i)
						.append("> {\n").append(ntriples(data.get(i))).append("}\n");
				}
			} else {
				update.append("<urn:example:single-pass:Comune> a dec:sharedWorld .\n").append(ntriples(data.get(0)));
			}
			update.append("}");
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create(update.toString())).execute();
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				Evaluation evaluation = dataset.evaluation();
				List<Answer> answers = new ArrayList<>();
				if (inWorlds) {
					for (int i = 0; i < data.size(); i++) {
						answers.add(new Answer(rows(evaluation.namedView(NodeFactory.createURI("urn:example:single-pass:W" + i))), evaluation.stats()));
					}
				} else {
					answers.add(new Answer(rows(evaluation.defaultView()), evaluation.stats()));
				}
				return answers;
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
		}
	}

	// ---- the worlds ----

	private static Node ex(String name) {
		return NodeFactory.createURI(EX + name);
	}

	/** The chain of sub-classes whose classes are not typed, that one run of OWL Mini and Full does not chain; the one of the paper on the single pass of Jena. */
	private static Graph chain() {
		Graph graph = GraphFactory.createDefaultGraph();
		Node sub = NodeFactory.createURI("http://www.w3.org/2000/01/rdf-schema#subClassOf");
		graph.add(Triple.create(ex("Cane"), sub, ex("Mammifero")));
		graph.add(Triple.create(ex("Mammifero"), sub, ex("Animale")));
		graph.add(Triple.create(ex("Animale"), sub, ex("Vivente")));
		graph.add(Triple.create(ex("x"), NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type"), ex("Cane")));
		return graph;
	}

	static Stream<Arguments> fixedWorlds() {
		List<Arguments> cases = new ArrayList<>();
		Map<String, Graph> worlds = new java.util.LinkedHashMap<>(OwlFixedPointTest.fixedWorlds());
		worlds.put("chain", chain());
		for (Profile profile : Profile.values()) {
			for (Map.Entry<String, Graph> world : worlds.entrySet()) {
				for (boolean inWorld : new boolean[] { false, true }) {
					cases.add(Arguments.of(profile, world.getKey(), world.getValue(), inWorld));
				}
			}
		}
		return cases.stream();
	}

	@ParameterizedTest(name = "{0} {1} in a world {3}")
	@MethodSource("fixedWorlds")
	void byDefaultAWorldIsClosedWithOneRunAsJenaDoes(Profile profile, String name, Graph data, boolean inWorld) {
		Reasoner reasoner = profile.reasoner();
		Answer answer = evaluate(reasoner, List.of(data), inWorld).get(0);
		assertEquals(oneRun(reasoner, data), answer.rows(), "the answer is what one run of Jena says of the same statements");
		assertTrue(answer.stats().closures() > 0 || profile == Profile.RDFS, "the backend closed something");
		assertEquals(answer.stats().closures(), answer.stats().backendRuns(), "one run of the backend for every closure");
	}

	@ParameterizedTest(name = "{0} {1} in a world {3}")
	@MethodSource("fixedWorlds")
	void withTheOptionTheAnswerIsTheFixedPoint(Profile profile, String name, Graph data, boolean inWorld) {
		System.setProperty(OPTION, "true");
		Reasoner reasoner = profile.reasoner();
		Answer answer = evaluate(reasoner, List.of(data), inWorld).get(0);
		assertEquals(fixedPoint(reasoner, data), answer.rows(), "the answer is Jena repeated until it adds nothing");
	}

	/** One run does not chain the sub-classes of classes that are not typed in OWL Mini and Full, the fixed point does: the two modes are not the same answer, and the runs show which one is on. */
	@ParameterizedTest
	@MethodSource("miniAndFull")
	void theTwoModesDifferWhereOneRunDoesNotChain(Profile profile) {
		Reasoner reasoner = profile.reasoner();
		String chained = ":Cane http://www.w3.org/2000/01/rdf-schema#subClassOf :Animale";
		assertTrue(!oneRun(reasoner, chain()).contains(chained) && fixedPoint(reasoner, chain()).contains(chained), "the chain is the case of the paper: one run lacks Cane subClassOf Animale");
		Answer once = evaluate(reasoner, List.of(chain()), false).get(0);
		System.setProperty(OPTION, "true");
		Answer fixed = evaluate(reasoner, List.of(chain()), false).get(0);
		assertNotEquals(once.rows(), fixed.rows(), "the option changes the answer where one run does not chain");
		assertEquals(once.stats().closures(), once.stats().backendRuns(), "one run for every closure by default");
		assertTrue(fixed.stats().backendRuns() > fixed.stats().closures(), "with the option the backend is run again on its result: " + fixed.stats().backendRuns() + " runs, "
			+ fixed.stats().closures() + " closures");
	}

	static Stream<Arguments> miniAndFull() {
		return Stream.of(Arguments.of(Profile.MINI), Arguments.of(Profile.FULL));
	}

	// ---- random worlds ----

	static Stream<Arguments> randomSeeds() {
		List<Arguments> cases = new ArrayList<>();
		for (Profile profile : Profile.values()) {
			int seeds = profile == Profile.FULL ? 12 : 30;
			for (long seed = 0; seed < seeds; seed++) {
				if (!(profile == Profile.FULL && seed == NOT_SETTLING_IN_FULL)) {
					cases.add(Arguments.of(profile, seed));
				}
			}
		}
		return cases.stream();
	}

	@ParameterizedTest(name = "{0} seed {1}")
	@MethodSource("randomSeeds")
	void randomWorldsAreClosedWithOneRunByDefault(Profile profile, long seed) {
		Reasoner reasoner = profile.reasoner();
		Graph data = OwlFixedPointTest.owlWorld(seed);
		Answer answer = evaluate(reasoner, List.of(data), false).get(0);
		assertEquals(oneRun(reasoner, data), answer.rows(), "the answer is what one run of Jena says");
		assertEquals(answer.stats().closures(), answer.stats().backendRuns(), "one run of the backend for every closure");
	}

	/**
	 * The optimizations of the fixed point all on, worlds that share what they hold (the seed of a common part would be used) and a world with {@code owl:sameAs}: with one run none of them is
	 * applied, so every world has what one run of Jena says of the statements it holds, nothing less and nothing more.
	 */
	@ParameterizedTest
	@MethodSource("miniAndFull")
	void theOptimizationsOfTheFixedPointDoNotChangeOneRun(Profile profile) {
		Reasoner reasoner = profile.reasoner();
		List<Graph> worlds = new ArrayList<>();
		for (long seed = 0; seed < 6; seed++) {
			Graph world = copy(OwlFixedPointTest.fixedWorlds().get("same individuals"));
			OwlFixedPointTest.fixedWorlds().get("restrictions").find().forEachRemaining(world::add);
			OwlFixedPointTest.fixedWorlds().get("sub-classes").find().forEachRemaining(world::add);
			chain().find().forEachRemaining(world::add);
			OwlFixedPointTest.owlWorld(seed == NOT_SETTLING_IN_FULL ? seed + 100 : seed).find().forEachRemaining(world::add);
			worlds.add(world);
		}
		OPTIMIZATIONS.forEach(System::setProperty);
		List<Answer> answers = evaluate(reasoner, worlds, true);
		for (int i = 0; i < worlds.size(); i++) {
			assertEquals(oneRun(reasoner, worlds.get(i)), answers.get(i).rows(), "world " + i + " has what one run of Jena says");
		}
		assertEquals(0, answers.get(0).stats().seeded(), "no world started from the closure of a common part");
		assertEquals(answers.get(0).stats().closures(), answers.get(0).stats().backendRuns(), "one run of the backend for every closure");
	}
}
