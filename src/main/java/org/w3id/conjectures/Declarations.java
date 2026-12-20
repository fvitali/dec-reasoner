/*
 * SPDX-License-Identifier: MIT
 * Declarations.java - the global declarations of the dataset, read from the declared reality.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_OBJECT;
import static org.w3id.conjectures.DecUtils.RDF_SUBJECT;
import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * What the declared reality (the default graph) fixes for the whole dataset: which predicates are governing, of which
 * DEC type and in which direction, the {@code dec:closedFor} predicates, the {@code dec:checkInconsistencies}
 * switch (global with a blank subject, for one world with a named one) and the options written in the data ({@code [] dec:baseReasoner <uri>}, {@code [] dec:validate true}, which
 * stand in for the configuration). Decision of 2026-11-25: these characterizations are global and only reality can
 * fix them; the same statements inside a world are content of that world and have no operational effect, so this
 * class is never given anything but the reality graph. The reality graph can hold more than the user wrote: the declarations of
 * predicates that are true epistemically (written in an epistemic or shared world) are added to the snapshot of the
 * data of the evaluation by {@link Discovery}, so they are read here as the written ones. Only the explicit {@code rdf:type} statements with a DEC class
 * declare a predicate: an axiom that would give the nature indirectly (a range, a sub-class, an equivalence) has no effect ({@link IgnoredAxioms}). A predicate declared with several types governs worlds that have all of them (the type of a
 * world is a list), so the outcome does not depend on the order of the statements.
 *
 * <p>State: the maps and sets below, built once by {@link #read} and never changed afterwards; nothing static. Used by
 * {@link WorldRegistry} (governing predicates), {@link WorldControls} (closedFor, checkInconsistencies) and
 * {@link Evaluation} (the options). A predicate governs in one direction or in both: a reverse predicate
 * ({@code :p a dec:xReversePredicate}) is cognitive exactly as a direct one, with subject and object exchanged.
 * Realises the decision "dichiarazioni globali e locali" of docs/architettura.md.
 */
final class Declarations {
	private static final Node CLOSED_FOR = NodeFactory.createURI(DecUtils.CLOSED_FOR);
	private static final Node CHECK_INCONSISTENCIES = NodeFactory.createURI(DecUtils.decPrefix + "checkInconsistencies");
	private static final Node BASE_REASONER = NodeFactory.createURI(DecUtils.decPrefix + "baseReasoner");
	private static final Node VALIDATE = NodeFactory.createURI(DecUtils.decPrefix + "validate");
	private static final Node USE_COUNTERPARTS = NodeFactory.createURI(DecUtils.decPrefix + "useCounterparts");

	private final Map<Node, Set<String>> forward = new HashMap<>();
	private final Map<Node, Set<String>> reverse = new HashMap<>();
	private final Set<Node> closedForSubjects = new LinkedHashSet<>();
	private final Set<Node> closedForObjects = new LinkedHashSet<>();
	/** The predicates that cite a delusional world: the object of a forward one, the subject of a reverse one. */
	private final Set<Node> delusionalForward = new LinkedHashSet<>();
	private final Set<Node> delusionalReverse = new LinkedHashSet<>();
	private boolean checkInconsistencies;
	private final Set<Node> checkedWorlds = new LinkedHashSet<>();
	private String baseReasoner;
	private Boolean validate;
	private UseCounterparts useCounterparts;

	/** Use {@link #read}: a declarations object is only ever built from a reality graph. */
	private Declarations() {
	}

	/**
	 * Reads the declarations out of the declared reality graph. Called once per evaluation, with the reality only: a
	 * world's content is never passed here.
	 *
	 * @param reality the declared default graph
	 * @return the declarations it contains
	 */
	static Declarations read(Graph reality) {
		Declarations declarations = new Declarations();
		reality.find().forEachRemaining(declarations::read);
		return declarations;
	}

	/** Takes one reality statement into the declarations, if it declares a governing predicate, closedFor or the consistency switch. */
	private void read(Triple t) {
		Node s = t.getSubject();
		Node p = t.getPredicate();
		Node o = t.getObject();
		if (p.equals(RDF_TYPE) && o.isURI()) {
			put(forward, s, DecUtils.DECpredicateTypes.get(o.getURI()));
			put(reverse, s, DecUtils.DECReversePredicateTypes.get(o.getURI()));
			if (o.getURI().equals(DecUtils.delusionalPredicate)) {
				delusionalForward.add(s);
			} else if (o.getURI().equals(DecUtils.delusionalReversePredicate)) {
				delusionalReverse.add(s);
			}
		} else if (p.equals(CLOSED_FOR)) {
			if (s.equals(RDF_SUBJECT)) {
				closedForSubjects.add(o);
			} else if (s.equals(RDF_OBJECT)) {
				closedForObjects.add(o);
			}
		} else if (p.equals(CHECK_INCONSISTENCIES) && o.isLiteral()) {
			if (Boolean.parseBoolean(o.getLiteralLexicalForm())) {
				// a blank subject asks for the check of every world, a named one for that world only; several requests add up
				if (s.isBlank()) {
					checkInconsistencies = true;
				} else {
					checkedWorlds.add(s);
				}
			}
		} else if (p.equals(BASE_REASONER)) {
			String reasoner = baseReasonerOf(o);
			if (baseReasoner != null && !baseReasoner.equals(reasoner)) {
				throw new IllegalArgumentException("conflicting dec:baseReasoner in the data: " + baseReasoner + " and " + reasoner);
			}
			baseReasoner = reasoner;
		} else if (p.equals(VALIDATE)) {
			Boolean value = validateOf(o);
			if (validate != null && !validate.equals(value)) {
				throw new IllegalArgumentException("conflicting dec:validate in the data: " + validate + " and " + value);
			}
			validate = value;
		} else if (p.equals(USE_COUNTERPARTS)) {
			UseCounterparts value = UseCounterparts.of(o);
			if (useCounterparts != null && useCounterparts != value) {
				throw new IllegalArgumentException("conflicting dec:useCounterparts in the data: " + useCounterparts.text() + " and " + value.text());
			}
			useCounterparts = value;
		}
	}

	/**
	 * Whether two readings of the reality say the same: the same governing predicates in the same directions, the same {@code dec:closedFor},
	 * the same switches and options. The tree of the worlds of an evaluation is a function of them (and of the citing statements), so the tree of
	 * the evaluation before can be used again when they are the same ({@link WorldRegistry#reuse}).
	 *
	 * @param other the declarations of another evaluation
	 * @return true if the two give the same answer to every question
	 */
	boolean sameAs(Declarations other) {
		return forward.equals(other.forward) && reverse.equals(other.reverse) && closedForSubjects.equals(other.closedForSubjects)
			&& closedForObjects.equals(other.closedForObjects) && delusionalForward.equals(other.delusionalForward)
			&& delusionalReverse.equals(other.delusionalReverse) && checkInconsistencies == other.checkInconsistencies && checkedWorlds.equals(other.checkedWorlds)
			&& Objects.equals(baseReasoner, other.baseReasoner) && Objects.equals(validate, other.validate)
			&& useCounterparts == other.useCounterparts;
	}

	/**
	 * Whether a statement of the default graph sets one of the options that the data can give in place of the
	 * configuration ({@code dec:baseReasoner}, {@code dec:validate}, {@code dec:useCounterparts}).
	 *
	 * @param predicate the predicate of the statement
	 * @return true for those two predicates
	 */
	static boolean isOption(Node predicate) {
		return predicate.equals(BASE_REASONER) || predicate.equals(VALIDATE) || predicate.equals(USE_COUNTERPARTS);
	}

	/**
	 * The value of an option of the data, checked with the rule that every evaluation applies: the reasoner must be an IRI
	 * of one of the admitted base reasoners, the validation a boolean. The dataset calls it when such a statement is
	 * written, so an update with a value that is not admitted fails and stores nothing.
	 *
	 * @param predicate {@code dec:baseReasoner}, {@code dec:validate} or {@code dec:useCounterparts}
	 * @param object the value
	 * @return the value in canonical form: the URI of the reasoner as a string, a boolean, or a {@link UseCounterparts}
	 * @throws IllegalArgumentException if the value is not admitted
	 */
	static Object optionValue(Node predicate, Node object) {
		if (predicate.equals(USE_COUNTERPARTS)) {
			return UseCounterparts.of(object);
		}
		return predicate.equals(BASE_REASONER) ? baseReasonerOf(object) : validateOf(object);
	}

	/** The URI of the reasoner a statement of the data names; the value must be the IRI of an admitted reasoner. */
	private static String baseReasonerOf(Node object) {
		if (!object.isURI()) {
			throw new IllegalArgumentException("dec:baseReasoner in the data must be the IRI of an admitted reasoner, not " + object + "; the admitted ones are " + BaseReasoners.ADMITTED);
		}
		BaseReasoners.check(object.getURI());
		return object.getURI();
	}

	/** The value of {@code dec:validate} in the data: a boolean. */
	private static Boolean validateOf(Node object) {
		String text = object.isLiteral() ? object.getLiteralLexicalForm() : null;
		if ("true".equals(text) || "1".equals(text)) {
			return Boolean.TRUE;
		}
		if ("false".equals(text) || "0".equals(text)) {
			return Boolean.FALSE;
		}
		throw new IllegalArgumentException("dec:validate in the data must be true or false, not " + object);
	}

	/** Declares a type of a predicate; a predicate declared with several types governs worlds that have all of them. */
	private static void put(Map<Node, Set<String>> map, Node predicate, String type) {
		if (type != null) {
			map.computeIfAbsent(predicate, k -> new LinkedHashSet<>()).add(type);
		}
	}

	/**
	 * DEC type of the world that a predicate governs when the world is its object.
	 *
	 * @param predicate a predicate
	 * @return the types, empty if the predicate is not governing in this direction
	 */
	Set<String> forwardTypes(Node predicate) {
		return forward.getOrDefault(predicate, Set.of());
	}

	/**
	 * Tells whether a predicate is cognitive: it governs a world, the object of its statements (declared with a DEC
	 * predicate class, {@code :p a dec:epistemicPredicate}) or, for a reverse predicate
	 * ({@code :p a dec:epistemicReversePredicate}), their subject.
	 *
	 * @param predicate a predicate
	 * @return true if some DEC type is attributed to a term of the statements that use it
	 */
	boolean isCognitive(Node predicate) {
		return forward.containsKey(predicate) || reverse.containsKey(predicate);
	}

	/**
	 * The cognitive predicates ({@link #isCognitive}), which the answers type {@code dec:cognitivePredicate}.
	 *
	 * @return the predicates declared with a DEC predicate class (direct or reverse)
	 */
	Set<Node> cognitivePredicates() {
		Set<Node> all = new LinkedHashSet<>(forward.keySet());
		all.addAll(reverse.keySet());
		return all;
	}

	/**
	 * Tells whether a statement cites a world without a name: a triple term as the object of a direct governing predicate,
	 * or as the subject of a reverse one. Such a statement is the citation, not data, and stays out of the inference of
	 * the reality; a triple term in any other statement is data like the rest.
	 *
	 * @param t a statement of the reality
	 * @return true if it is such a citation
	 */
	boolean citesTripleTerm(Triple t) {
		return (t.getObject().isNodeTriple() && forward.containsKey(t.getPredicate()))
			|| (t.getSubject().isNodeTriple() && reverse.containsKey(t.getPredicate()));
	}

	/**
	 * The base reasoner the data choose ({@code [] dec:baseReasoner <uri>}), in place of the configured one.
	 *
	 * @return the URI of an admitted reasoner, or null when the data do not say
	 */
	String baseReasoner() {
		return baseReasoner;
	}

	/**
	 * Whether the data switch SHACL on or off ({@code [] dec:validate true|false}), in place of the configured switch.
	 *
	 * @return the value, or null when the data do not say
	 */
	Boolean validate() {
		return validate;
	}

	/**
	 * Whether the data switch the counterparts on or off ({@code [] dec:useCounterparts auto|true|false}), in place of the configured value.
	 *
	 * @return the value, or null when the data do not say
	 */
	UseCounterparts useCounterparts() {
		return useCounterparts;
	}

	/**
	 * DEC type of the world that a predicate governs when the world is its subject (a reverse governing predicate).
	 *
	 * @param predicate a predicate
	 * @return the types, empty if the predicate is not governing in this direction
	 */
	Set<String> reverseTypes(Node predicate) {
		return reverse.getOrDefault(predicate, Set.of());
	}

	/**
	 * The DEC type a statement declares for its subject: {@code ?world rdf:type dec:xWorld}. Unlike the predicate
	 * declarations this is read in any context, because the type of a world is local to the context it is found in.
	 *
	 * @param t any statement
	 * @return the type name, or null if the statement is not a world type declaration
	 */
	static String declaredWorldType(Triple t) {
		return t.getPredicate().equals(RDF_TYPE) && t.getObject().isURI() ? DecUtils.DECtypes.get(t.getObject().getURI()) : null;
	}

	/**
	 * The predicates declared {@code rdf:Subject dec:closedFor p}: worlds must agree on the objects of p for a subject.
	 *
	 * @return the predicates, in declaration order
	 */
	Set<Node> closedForSubjects() {
		return closedForSubjects;
	}

	/**
	 * The predicates declared {@code rdf:Object dec:closedFor p}: worlds must agree on the subjects of p for an object.
	 *
	 * @return the predicates, in declaration order
	 */
	Set<Node> closedForObjects() {
		return closedForObjects;
	}

	/**
	 * The predicates declared {@code :denies a dec:delusionalPredicate}: the object of
	 * {@code :LoisLane :denies :W} is a world declared delusional. Each is also a doxastic governing predicate.
	 *
	 * @return the predicates, in declaration order
	 */
	Set<Node> delusionalForward() {
		return delusionalForward;
	}

	/**
	 * The predicates declared {@code :deniedBy a dec:delusionalReversePredicate}: the subject of {@code :W :deniedBy :LoisLane} is a world
	 * declared delusional.
	 *
	 * @return the predicates, in declaration order
	 */
	Set<Node> delusionalReverse() {
		return delusionalReverse;
	}

	/**
	 * Tells whether the closedFor control has anything to check.
	 *
	 * @return true if some {@code dec:closedFor} declaration exists
	 */
	boolean hasClosedFor() {
		return !closedForSubjects.isEmpty() || !closedForObjects.isEmpty();
	}

	/**
	 * Tells whether the consistency control of every world was switched on.
	 *
	 * @return true if {@code [] dec:checkInconsistencies true} was declared
	 */
	boolean checkInconsistencies() {
		return checkInconsistencies;
	}

	/**
	 * The worlds whose consistency control was asked for one by one: {@code :W dec:checkInconsistencies true} with a subject
	 * that is not a blank node. The way to ask for it is provisional: it will be replaced by a more elegant one.
	 * Each is a name the answers give a world: a graph name, a form of a world without a name, or the name of a counterpart.
	 *
	 * @return the requested names, none when only the global control, or no control, was asked for
	 */
	Set<Node> checkedWorlds() {
		return checkedWorlds;
	}
}
