/*
 * SPDX-License-Identifier: MIT
 * BackendAxioms.java - what the inference backend says by itself, to the fixed point, and the part of it that is given to every run of the backend.
 */
package org.w3id.conjectures;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasoner;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The axioms of the inference backend: what a run gives for any graph, even the empty one ({@link #axioms}), and what the backend gives for the empty graph run again on its
 * own result until it adds nothing ({@link #closed}, which for the OWL reasoners of Jena is some thousand statements about the vocabulary). The closure of a world holds
 * them: the answer is Jena repeated on its own result, axioms included (invariant «Il punto fisso del backend…»).
 *
 * <p>Giving the closed axioms to every run is exact and costs ten times a run on the data alone (OWL Mini: 12 ms against 150 ms for a world of a dozen statements;
 * {@code ControlCostTest} from 8 s to more than 60 s). What the data need of them is little: a run on the data and the axioms the backend adds by itself
 * does not type a class or a property {@code owl:Thing} (and, for Mini and Full, {@code owl:sameAs} itself), because the statements that do it say that {@code owl:Thing} and
 * {@code rdfs:Resource} are the same class and are the domain and the range of the vocabulary, and the rules meet them in the data only. {@link #typing} is this part of the
 * closed axioms: the statements that make {@code owl:Thing} the domain or the range of a property, and the ones between {@code owl:Thing} and {@code rdfs:Resource}. It is
 * what the notes of E08 call the pretyping of the top class: not {@code owl:Class}, as the first guess was, since a run on the data types the classes by itself. The pretyping is exact
 * because the statements are in the closure of the empty graph, so the closure of the data with them is the closure of the data (Jena's rules are monotonic for them); that they
 * are all the data need is not proved by a theorem but by {@code OwlFixedPointTest}, which compares the closure with the full repetition of Jena on a large set of worlds,
 * with the pretyping on and off. The system property {@value #PRETYPE_PROPERTY} set to false gives every run all the closed axioms (the full repetition) and turns the
 * optimization off.
 *
 * <p>State: the axioms of each backend, kept as long as the backend lives; safe for several threads. Used by {@link BackendClosure} and {@link OriginForms}.
 */
final class BackendAxioms {
	/**
	 * The system property that, set to false, gives every run of the backend all the closed axioms instead of the pretyping: the first of the optimizations of the cost of the
	 * exact fixed point, on by default, read at each run so that a test or the bench can change it. The answers are the same either way.
	 */
	static final String PRETYPE_PROPERTY = "dec.opt.pretype";
	/**
	 * The system property that, set to true, gives back the fixed point as it was before the exactness (E07): for the OWL reasoners the runs are not given the closed axioms and the
	 * closure does not hold them, so the answers lack the vocabulary and the {@code owl:Thing} and {@code owl:sameAs} of the classes and properties of the data. <b>It gives wrong
	 * answers.</b> It exists only so that the bench can measure the cost of the exactness against the state before it; it is never on by default and nobody else should set it.
	 */
	static final String INEXACT_PROPERTY = "dec.measure.inexactFixedPoint";
	/**
	 * The system property that, set to false, gives the runs after the first the graph without only the axioms that the backend adds by itself, as before E08-T018a, and not without all the closed
	 * axioms: the fifth of the optimizations of the cost of the exact fixed point, on by default, read at each closure. The answers are the same either way; with it on the closures of OWL Mini and
	 * Full take one run less on average, and every run after the first is given less.
	 */
	static final String FEWER_RUNS_PROPERTY = "dec.opt.fewerRuns";
	/** The graph that stands for the axioms that the inexact fixed point does not use. */
	private static final Graph NONE = new SetGraph();

	/** The axioms of a backend: the statements it gives for the empty graph in one run, and in the repetition to the fixed point, the two together, and the part that is given to the runs. */
	private record Axioms(Set<Triple> once, Set<Triple> closed, Set<Triple> either, Graph closedGraph, Graph typing) {
	}

	/** The axioms of the backends, by backend, so they are not kept longer than it. */
	private static final Map<Reasoner, Axioms> KNOWN = new WeakHashMap<>();

	private static final Node OWL_THING = NodeFactory.createURI(DecUtils.OWL_NS + "Thing");
	private static final Node RDFS_RESOURCE = NodeFactory.createURI(DecUtils.RDFS_NS + "Resource");

	private static final Node RDFS_DOMAIN = NodeFactory.createURI(DecUtils.RDFS_NS + "domain");
	private static final Node RDFS_RANGE = NodeFactory.createURI(DecUtils.RDFS_NS + "range");

	private BackendAxioms() {
	}

	/**
	 * The statements that a backend gives for any graph, even the empty one, as ground statements.
	 *
	 * @param backend the domain inference backend
	 * @return the statements of one run on the empty graph
	 */
	static Set<Triple> axioms(Reasoner backend) {
		return of(backend).once();
	}

	/**
	 * What the axioms of the backend derive among themselves, to the fixed point, as ground statements. It is what every world holds whatever it says, and it is not a consequence of
	 * what a world says (it is noise for what a world hands on, {@link OriginForms#isBackendNoise}).
	 *
	 * @param backend the domain inference backend
	 * @return the statements of the backend run again on its own result, from the empty graph, until it adds nothing
	 * @throws IllegalStateException if the axioms do not settle in the runs the cap allows ({@value BackendClosure#RUNS_PROPERTY})
	 */
	static Set<Triple> closed(Reasoner backend) {
		return inexactFor(backend) ? Set.of() : of(backend).closed();
	}

	/** Whether the closed axioms are left out, as before the exactness ({@value #INEXACT_PROPERTY}): only for the reasoners other than RDFS, whose closure held them already. */
	private static boolean inexactFor(Reasoner backend) {
		return Boolean.getBoolean(INEXACT_PROPERTY) && !(backend instanceof RDFSRuleReasoner);
	}

	/**
	 * The statements taken out of what is known before a run after the first is given it (the first run is given the input as it is). A run gives back the axioms of the backend whatever it is
	 * given, and the closure holds the closed axioms whatever the runs say ({@link BackendClosure}, {@link #closedGraph}), so a run after the first is not given them, apart from the pretyping it is given
	 * on its own ({@link #typing}): the statements that the backend adds by itself and, unless {@value #FEWER_RUNS_PROPERTY} is false, all the closed axioms. What a run adds about the vocabulary was
	 * given to the next one, which added more about it (the reflexive statements of the terms of the vocabulary that the earlier run had typed), and so the closures of OWL Mini and Full ran
	 * one more time for statements that the closure holds anyway; and each of those runs was given the thousand statements of the closed axioms that the first one had returned.
	 *
	 * @param backend the domain inference backend
	 * @return the statements of the axioms that the backend adds by itself and of the closed axioms
	 */
	static Set<Triple> notGivenAgain(Reasoner backend) {
		return "false".equalsIgnoreCase(System.getProperty(FEWER_RUNS_PROPERTY)) || inexactFor(backend) ? axioms(backend) : of(backend).either();
	}

	/**
	 * The closed axioms as a graph that nobody writes, shared by every world of the backend.
	 *
	 * @param backend the domain inference backend
	 * @return the statements of {@link #closed}, empty for a backend that has none
	 */
	static Graph closedGraph(Reasoner backend) {
		return inexactFor(backend) ? NONE : of(backend).closedGraph();
	}

	/**
	 * The statements that every run of the backend is given besides the data, when the answer is the fixed point: the pretyping of the top class, or all the closed axioms
	 * if {@value #PRETYPE_PROPERTY} is false; nothing for the inexact fixed point ({@value #INEXACT_PROPERTY}), for the reasoners other than RDFS.
	 *
	 * @param backend the domain inference backend
	 * @return a graph nobody writes, empty for a backend that needs nothing
	 */
	static Graph typing(Reasoner backend) {
		if (inexactFor(backend)) {
			return NONE;
		}
		Axioms axioms = of(backend);
		return "false".equalsIgnoreCase(System.getProperty(PRETYPE_PROPERTY)) ? axioms.closedGraph() : axioms.typing();
	}

	private static Axioms of(Reasoner backend) {
		synchronized (KNOWN) {
			Axioms known = KNOWN.get(backend);
			if (known == null) {
				known = compute(backend);
				KNOWN.put(backend, known);
			}
			return known;
		}
	}

	private static Axioms compute(Reasoner backend) {
		Set<Triple> once = new HashSet<>();
		ground(BackendClosure.run(backend, GraphFactory.createDefaultGraph()), once);
		Graph known = GraphFactory.createDefaultGraph();
		Set<Triple> closed = new HashSet<>();
		for (int runs = 1;; runs++) {
			Set<Triple> more = new HashSet<>();
			ground(BackendClosure.run(backend, known), more);
			more.removeAll(closed);
			if (more.isEmpty()) {
				break;
			}
			closed.addAll(more);
			more.forEach(known::add);
			if (runs >= BackendClosure.maxRuns()) {
				throw new IllegalStateException("the axioms of the inference backend did not settle after " + runs + " runs; the cap is set with the system property " + BackendClosure.RUNS_PROPERTY);
			}
		}
		Graph closedGraph = new SetGraph();
		Graph typing = new SetGraph();
		closed.forEach(t -> {
			closedGraph.add(t);
			if (isTopTyping(t)) {
				typing.add(t);
			}
		});
		Set<Triple> either = new HashSet<>(once);
		either.addAll(closed);
		return new Axioms(once, closed, either, closedGraph, typing);
	}

	private static void ground(Graph graph, Set<Triple> into) {
		graph.find().forEachRemaining(t -> {
			if (!t.getSubject().isBlank() && !t.getObject().isBlank()) {
				into.add(t);
			}
		});
	}

	/** Whether a statement of the closed axioms is of the pretyping: {@code owl:Thing} as the domain or the range of a property, or a statement between {@code owl:Thing} and {@code rdfs:Resource}. */
	private static boolean isTopTyping(Triple t) {
		Node thing = OWL_THING;
		Node resource = RDFS_RESOURCE;
		if (t.getObject().equals(thing) && (t.getPredicate().equals(RDFS_DOMAIN) || t.getPredicate().equals(RDFS_RANGE))) {
			return true;
		}
		return (t.getSubject().equals(thing) || t.getObject().equals(thing)) && (t.getSubject().equals(thing) || t.getSubject().equals(resource))
			&& (t.getObject().equals(thing) || t.getObject().equals(resource));
	}
}
