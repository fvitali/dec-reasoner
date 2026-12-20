/*
 * SPDX-License-Identifier: MIT
 * SliceRules.java - whether the rules of the inference backend let the content of a world be cut in slices that are closed apart.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_NS;
import static org.w3id.conjectures.DecUtils.RDFS_NS;
import static org.w3id.conjectures.DecUtils.RDF_NS;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import org.apache.jena.graph.Node;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.TriplePattern;
import org.apache.jena.reasoner.rulesys.ClauseEntry;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.reasoner.rulesys.Functor;
import org.apache.jena.reasoner.rulesys.Rule;

/**
 * The static part of the slicing of a world (the guarantee is in {@code docs/paper/slicing-nei-mondi.md}): it reads the rules of the backend, as the reasoner holds them,
 * and says whether every rule is of a shape that {@link Slicing} knows how to keep inside one slice. The slicing cuts the data of a world (what is not schema) in groups and closes
 * each group with the schema; the closure of the world is the union of the closures if no instance of a rule has in its body statements of two groups, and the groups are made so
 * that this holds for the instances that the shapes below allow. A backend with a rule of another shape is not sliced, whatever the data are.
 *
 * <p>The rules are read as a finite Datalog program: the hybrid rules {@code A -> [B <- C]} are flattened to {@code A, C -> B}, the rules of validation
 * ({@code rb:validation}, which the closure never turns on) and the axioms are left out, and the atoms of a body are told apart as <i>schema</i> (a constant predicate of the
 * vocabularies, or a typing with a class of the vocabularies: the guards, which every slice has) and <i>data</i> (a variable predicate, a constant predicate that is not of the
 * vocabularies, a typing with a variable class or with {@code owl:Thing}, {@code owl:sameAs}, {@code owl:differentFrom}, and the {@code noValue} of a variable predicate). A rule
 * is of a known shape if:
 * <ol>
 * <li>its builtins are among the ones that read nothing of the graph, make a node, or read the statements of the one node that the data atoms bind ({@link #BUILTINS});</li>
 * <li>its data atoms are tied by the nodes they share (a variable at the subject, or at the object of a statement that is not a typing): all of them, but for the disjointness of
 * classes ({@code (?X rdf:type ?C) (?Y rdf:type ?D)} with {@code (?C owl:disjointWith ?D)} in the body), which the slicing ties by the instances of the two classes; two atoms that
 * share only a predicate or a class are not tied, and the rule is refused;</li>
 * <li>a node is shared by two atoms only at the subject of both (the slicing puts all the statements of a subject in one group), or at positions that the slicing ties: the object of
 * a statement whose predicate is a variable of the guards (a term that the schema of the world mentions), the subject or object of an identity, a node of the identity of the
 * rule, or an instance of an enumeration (a typing with a class that the guards say has {@code owl:oneOf});</li>
 * <li>the statements that the head makes about individuals have their individuals from the data atoms or from the nodes the rule makes, except the individuals that the schema
 * binds: the members of an enumeration ({@code owl:oneOf}) and the values of {@code owl:hasValue}, which {@link Slicing} ties to the instances of the class.</li>
 * </ol>
 * That the guards bind terms of the schema of the world, and not terms that the data derive, is what the rules do (a guard is anchored to a statement that only the schema can
 * make: a typing as a functional, inverse functional or transitive property, a restriction, an enumeration, a disjointness): the statements that the data derive about their terms
 * (that a predicate is a property, a class a class, a term a sub-term of itself) are not of those kinds.
 *
 * <p>State: the verdict for each backend, kept as long as the backend lives; safe for several threads. Used by {@link Slicing}.
 */
final class SliceRules {
	/** The builtins that a rule of a known shape may use: they test nodes, make nodes or read the statements of the node that the data atoms bind. */
	private static final Set<String> BUILTINS = Set.of("notEqual", "equal", "bound", "unbound", "hide", "table", "tableAll", "isBNode", "notBNode", "isLiteral", "notLiteral", "isDType",
		"notDType", "isFunctor", "notFunctor", "lessThan", "greaterThan", "le", "ge", "noValue", "makeTemp", "makeInstance", "listMapAsSubject", "listMapAsObject", "assertDisjointPairs", "listEqual",
		"listNotContains", "listContains", "countLiteralValues", "min", "max");
	private static final Set<String> MAKERS = Set.of("makeTemp", "makeInstance");
	/** The properties of the vocabularies that are data for the rules: no rule reads them, but one that has a variable predicate does. */
	private static final Set<String> ANNOTATIONS = Set.of(RDFS_NS + "label", RDFS_NS + "comment", RDFS_NS + "seeAlso", RDFS_NS + "isDefinedBy", OWL_NS + "versionInfo");
	private static final Set<String> TOP_CLASSES = Set.of(OWL_NS + "Thing", RDFS_NS + "Resource", RDFS_NS + "Literal");
	private static final String DISJOINT = OWL_NS + "disjointWith";
	private static final String ONE_OF = OWL_NS + "oneOf";
	private static final String FIRST = RDF_NS + "first";
	private static final String TYPE = RDF_NS + "type";
	private static final String RUBRIK = "urn:x-hp-jena:rubrik/";

	/** The verdicts by backend, so they are not kept longer than it. */
	private static final Map<Reasoner, String> KNOWN = new WeakHashMap<>();
	private static final Map<Reasoner, Boolean> INVENTS = new WeakHashMap<>();
	private static final Map<Reasoner, String> VALIDATION = new WeakHashMap<>();
	private static final Map<Reasoner, Set<String>> CROSS = new WeakHashMap<>();
	private static final Map<Reasoner, Set<Node>> CONSTANTS = new WeakHashMap<>();
	private static final Map<Reasoner, Set<Node>> TOP_LEVEL = new WeakHashMap<>();
	private static final Map<Reasoner, Boolean> WITNESSES = new WeakHashMap<>();

	private SliceRules() {
	}

	/**
	 * Forgets the verdicts about a backend (a dataset that is closing; see {@link SliceLinks#forget}).
	 *
	 * @param backend the backend of the dataset
	 */
	static void forget(Reasoner backend) {
		for (Map<Reasoner, ?> memory : List.of(KNOWN, INVENTS, VALIDATION, CROSS, CONSTANTS, TOP_LEVEL, WITNESSES)) {
			synchronized (memory) {
				memory.remove(backend);
			}
		}
	}

	/**
	 * Whether the content of a world can be cut for this backend.
	 *
	 * @param backend the domain inference backend
	 * @return true if every rule of the backend is of a shape that the slicing keeps inside one slice
	 */
	static boolean sliceable(Reasoner backend) {
		return why(backend) == null;
	}

	/**
	 * Why a backend is not sliced.
	 *
	 * @param backend the domain inference backend
	 * @return null if it is sliced, else the first rule of a shape that is not known, and what is not
	 */
	static String why(Reasoner backend) {
		synchronized (KNOWN) {
			if (KNOWN.containsKey(backend)) {
				return KNOWN.get(backend);
			}
		}
		String verdict = backend instanceof FBRuleReasoner rules ? check(rules.getRules()) : "the backend does not run rules";
		synchronized (KNOWN) {
			KNOWN.put(backend, verdict);
		}
		return verdict;
	}

	/**
	 * Whether the backend has a rule that makes nodes from the schema alone, with no statement of the data in its body (OWL Full gives a prototype to every class): every slice makes
	 * them, and the world has one set ({@link SlicedRounds}).
	 *
	 * @param backend the domain inference backend
	 * @return true if some rule makes a node and has no data atom
	 */
	static boolean inventsFromSchema(Reasoner backend) {
		synchronized (INVENTS) {
			Boolean known = INVENTS.get(backend);
			if (known != null) {
				return known;
			}
		}
		boolean invents = backend instanceof FBRuleReasoner rules && inventsFromSchema(rules.getRules());
		synchronized (INVENTS) {
			INVENTS.put(backend, invents);
		}
		return invents;
	}

	/** Whether a list of rules has one that makes nodes with no data atom in its body. */
	static boolean inventsFromSchema(List<Rule> rules) {
		for (Rule rule : rules) {
			for (Flat flat : flatten(rule)) {
				if (!flat.skipped() && flat.makesNodes() && flat.dataAtoms() == 0) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * The first rule of a list that is not of a known shape.
	 *
	 * @param rules the rules of a backend
	 * @return null if every rule is of a known shape, else a message with the rule and what is not known
	 */
	static String check(List<Rule> rules) {
		for (Rule rule : rules) {
			for (Flat flat : flatten(rule)) {
				String problem = flat.problem();
				if (problem != null) {
					return "rule " + rule.getName() + ": " + problem;
				}
			}
		}
		return null;
	}

	/**
	 * Why the validation of a backend is not cut: the first rule of validation, the ones the closure never turns on, whose data atoms the cut does not keep in one group.
	 * The rules of validation are read as the others are (the guard {@code (?v rb:validation on())} is an atom of the vocabulary); a violation is an instance of such a rule, and the cut is
	 * exact for it under the lemma of locality of validation of {@code docs/paper/progetto-slicing-completo.md} §5.2.
	 *
	 * @param backend the backend that validates
	 * @return null if every rule of validation is of a known shape, else the first that is not
	 */
	static String validationWhy(Reasoner backend) {
		synchronized (VALIDATION) {
			if (VALIDATION.containsKey(backend)) {
				return VALIDATION.get(backend);
			}
		}
		String verdict = null;
		if (!(backend instanceof FBRuleReasoner rules)) {
			verdict = "the backend does not run rules";
		} else {
			for (Rule rule : rules.getRules()) {
				for (Flat flat : flatten(rule)) {
					String problem = flat.isValidation() && !flat.body().isEmpty() ? flat.examine() : null;
					if (verdict == null && problem != null) {
						verdict = "rule of validation " + rule.getName() + ": " + problem;
					}
				}
			}
		}
		synchronized (VALIDATION) {
			VALIDATION.put(backend, verdict);
		}
		return verdict;
	}

	/**
	 * Whether a rule of validation of the backend reads the prototypes that the backend makes for the classes ({@code noValue(?T rb:prototype ?X)}, OWL Full): the guard is anti-monotone and
	 * reads nodes that no statement of the data has, and the lemma of locality of validation is not closed for it.
	 *
	 * @param backend the backend that validates
	 * @return true if some rule of validation has such a guard
	 */
	static boolean validationReadsPrototypes(Reasoner backend) {
		if (!(backend instanceof FBRuleReasoner rules)) {
			return false;
		}
		for (Rule rule : rules.getRules()) {
			for (Flat flat : flatten(rule)) {
				if (flat.isValidation()) {
					for (ClauseEntry clause : flat.body()) {
						if (clause instanceof Functor f && f.getName().equals("noValue") && java.util.Arrays.stream(f.getArgs()).anyMatch(n -> n.isURI() && n.getURI().equals(RUBRIK + "prototype"))) {
							return true;
						}
					}
				}
			}
		}
		return false;
	}

	/**
	 * The classes of the vocabularies that a rule of the closure gives to a node that is not the subject of any statement of its data atoms: a rule whose head is
	 * {@code (?h rdf:type V)} with {@code V} a class of RDF, RDFS or OWL and {@code ?h} bound in the body by a statement of the data only as predicate or object (for the RDFS and OWL rules:
	 * a term used as a predicate is a property, a node typed or used as an object is a resource, a class that has an instance is a class). What such a rule derives is a statement about
	 * {@code ?h} in the group of the statement that uses it, and the statements about {@code ?h} itself are in another group: a rule that reads both, through the schema (a disjointness or a
	 * restriction on {@code V}), would have its data in two groups, and the cut is not proved for it. {@link Slicing} declines a schema that has a statement of that kind about such a class.
	 *
	 * @param backend the backend
	 * @return the classes, as IRIs (empty for a backend that is not read)
	 */
	static Set<String> crossDerivedVocabulary(Reasoner backend) {
		synchronized (CROSS) {
			Set<String> known = CROSS.get(backend);
			if (known != null) {
				return known;
			}
		}
		Set<String> found = new HashSet<>();
		if (backend instanceof FBRuleReasoner rules) {
			for (Rule rule : rules.getRules()) {
				for (Flat flat : flatten(rule)) {
					if (flat.skipped()) {
						continue;
					}
					Set<String> subjects = new HashSet<>();
					Set<String> used = new HashSet<>();
					for (ClauseEntry clause : flat.body()) {
						if (clause instanceof TriplePattern t && Atom.of(t).kind != Kind.SCHEMA) {
							Atom atom = Atom.of(t);
							atom.bindInto(used);
							if (isVar(t.getSubject())) {
								subjects.add(t.getSubject().toString());
							}
						} else if (clause instanceof Functor f && f.getName().equals("noValue") && f.getArgs().length > 0 && isVar(f.getArgs()[0])) {
							subjects.add(f.getArgs()[0].toString());
						}
					}
					for (ClauseEntry clause : flat.head()) {
						if (clause instanceof TriplePattern t && t.getPredicate().isURI() && t.getPredicate().getURI().equals(TYPE) && t.getObject().isURI() && isOfVocabularies(t.getObject().getURI())
							&& isVar(t.getSubject()) && used.contains(t.getSubject().toString()) && !subjects.contains(t.getSubject().toString())) {
							found.add(t.getObject().getURI());
						}
					}
				}
			}
		}
		synchronized (CROSS) {
			CROSS.put(backend, found);
		}
		return found;
	}

	private static boolean isOfVocabularies(String uri) {
		return uri.startsWith(RDF_NS) || uri.startsWith(RDFS_NS) || uri.startsWith(OWL_NS);
	}

	/** What a test may set to false to see what {@link #ruleConstants} did before E08-T082a (a mutant that must be noticed): the backward rules in the heads of the forward ones are not read. Read when the constants of a backend are first asked. */
	static volatile boolean readNested = true;

	/**
	 * The nodes that the rules of a backend have as constants, in their bodies, heads and built-ins (the axioms, rules with no body, are left out): the language the rules are written in ({@code rdf:type}, {@code owl:FunctionalProperty},
	 * {@code owl:Thing}, {@code rdfs:subClassOf},...), the ones of the backward rules that the head of a forward rule has too. {@link Slicing#vocabularyHole} refuses the cut of a schema that says
	 * something of one of them; more constants are only more refusals, so the change is conservative ({@link #topLevelConstants} is what {@link SlicedValidation} keeps for the nodes that tie nothing).
	 *
	 * @param backend the backend
	 * @return the constants (empty for a backend that does not run rules)
	 */
	static Set<Node> ruleConstants(Reasoner backend) {
		return constants(backend, CONSTANTS, readNested);
	}

	/**
	 * The same without the rules that a forward rule has in its head: what {@link #ruleConstants} was before the backward rules nested in the heads were read. {@link SlicedValidation} keeps
	 * to it for the nodes that tie nothing, since a node that is a constant of a nested rule only ties statements of the schema that the nested rule reads: tying them is the safe side, and the module
	 * of the schema (the partitions of the measures of E08-T078a) does not change.
	 *
	 * @param backend the backend
	 * @return the constants of the rules that are not nested (empty for a backend that does not run rules)
	 */
	static Set<Node> topLevelConstants(Reasoner backend) {
		return constants(backend, TOP_LEVEL, false);
	}

	private static Set<Node> constants(Reasoner backend, Map<Reasoner, Set<Node>> memory, boolean nested) {
		synchronized (memory) {
			Set<Node> known = memory.get(backend);
			if (known != null) {
				return known;
			}
		}
		Set<Node> found = new HashSet<>();
		if (backend instanceof FBRuleReasoner rules) {
			for (Rule rule : rules.getRules()) {
				constantsOf(rule, nested, found);
			}
		}
		synchronized (memory) {
			memory.put(backend, found);
		}
		return found;
	}

	/**
	 * The constants of a rule; with {@code nested} also the ones of the backward rules that its head has ({@code [v: (...) -> [vb: (...) <- (...)]]}: the way the validation rules of the OWL backends and of
	 * the rule sets of the users are written, in which the nested rule reads the data as the others do). A rule with no body is an axiom and is left out.
	 */
	private static void constantsOf(Rule rule, boolean nested, Set<Node> found) {
		if (rule.bodyLength() == 0) {
			// an axiom (a rule with no body) names the vocabulary it declares, not the language it reads: rdfs:label, rdfs:seeAlso and the like are in the axioms and are data
			return;
		}
		for (ClauseEntry[] clauses : new ClauseEntry[][] { rule.getBody(), rule.getHead() }) {
			for (ClauseEntry clause : clauses) {
				if (clause instanceof TriplePattern t) {
					for (Node node : new Node[] { t.getSubject(), t.getPredicate(), t.getObject() }) {
						constant(node, found);
					}
				} else if (clause instanceof Functor f) {
					for (Node node : f.getArgs()) {
						constant(node, found);
					}
				} else if (nested && clause instanceof Rule inner) {
					constantsOf(inner, true, found);
				}
			}
		}
	}

	/**
	 * Whether a backend has a rule that makes a witness for the individuals of a restriction ({@code makeInstance}, OWL Full: {@code some1b} and {@code min1b}), a node that is born of the statements of
	 * the data and is a blank node of the answer, as the prototypes are of the schema (the ties of the rules are enough for a backend that makes none of the first kind, in one run).
	 *
	 * @param backend the backend
	 * @return true if some rule, nested ones included, has the built-in {@code makeInstance}
	 */
	static boolean makesWitnesses(Reasoner backend) {
		synchronized (WITNESSES) {
			Boolean known = WITNESSES.get(backend);
			if (known != null) {
				return known;
			}
		}
		boolean makes = backend instanceof FBRuleReasoner rules && rules.getRules().stream().anyMatch(rule -> usesBuiltin(rule, "makeInstance"));
		synchronized (WITNESSES) {
			WITNESSES.put(backend, makes);
		}
		return makes;
	}

	private static boolean usesBuiltin(Rule rule, String name) {
		for (ClauseEntry[] clauses : new ClauseEntry[][] { rule.getBody(), rule.getHead() }) {
			for (ClauseEntry clause : clauses) {
				if (clause instanceof Functor f && f.getName().equals(name) || clause instanceof Rule inner && usesBuiltin(inner, name)) {
					return true;
				}
			}
		}
		return false;
	}

	private static void constant(Node node, Set<Node> into) {
		if (node.isURI()) {
			into.add(node);
		}
	}

	/**
	 * A rule of a backend with the hybrid parts flattened, for {@link SliceLinks}: the body (forward and backward parts) and the head, the rules of validation included, the axioms not.
	 *
	 * @param name the name of the rule
	 * @param body the clauses of the body
	 * @param head the clauses of the head
	 */
	record Shape(String name, List<ClauseEntry> body, List<ClauseEntry> head) {
	}

	/**
	 * The rules of a backend as {@link SliceLinks} reads them.
	 *
	 * @param backend the backend
	 * @return the rules with a body, hybrid ones flattened; empty for a backend that does not run rules
	 */
	static List<Shape> shapes(Reasoner backend) {
		List<Shape> shapes = new ArrayList<>();
		if (backend instanceof FBRuleReasoner rules) {
			for (Rule rule : rules.getRules()) {
				for (Flat flat : flatten(rule)) {
					if (!flat.body().isEmpty()) {
						shapes.add(new Shape(rule.getName() == null ? "?" : rule.getName(), flat.body(), flat.head()));
					}
				}
			}
		}
		return shapes;
	}

	/** Whether an atom of a body is about the schema (a term of the vocabularies as predicate, or a typing with a class of the vocabularies, or a term of the rules' own vocabulary). */
	static boolean isSchemaAtom(TriplePattern t) {
		return Atom.of(t).kind == Kind.SCHEMA;
	}

	/** Whether a predicate is the rules' own vocabulary (validation flags, violations, prototypes). */
	static boolean isRubrik(Node predicate) {
		return predicate != null && predicate.isURI() && predicate.getURI().startsWith(RUBRIK);
	}

	static boolean isVariable(Node node) {
		return isVar(node);
	}

	/** Whether an atom is the flag that turns the rules of validation on. */
	static boolean isValidationFlag(TriplePattern t) {
		return t.getPredicate().isURI() && t.getPredicate().getURI().startsWith(RUBRIK + "validation");
	}

	/** The kinds of atoms of a body. */
	private enum Kind { SCHEMA, PREDICATE, TYPE, TOP_TYPE, IDENTITY, NO_VALUE }

	/** An atom of a body: its nodes and its kind. */
	private record Atom(Kind kind, Node subject, Node predicate, Node object) {
		static Atom of(TriplePattern t) {
			Node p = t.getPredicate();
			Node o = t.getObject();
			if (!p.isURI()) {
				return new Atom(Kind.PREDICATE, t.getSubject(), p, o);
			}
			String uri = p.getURI();
			if (uri.equals(OWL_NS + "sameAs") || uri.equals(OWL_NS + "differentFrom")) {
				return new Atom(Kind.IDENTITY, t.getSubject(), p, o);
			}
			if (uri.equals(TYPE)) {
				if (isVar(o)) {
					return new Atom(Kind.TYPE, t.getSubject(), p, o);
				}
				if (o.isURI() && TOP_CLASSES.contains(o.getURI())) {
					return new Atom(Kind.TOP_TYPE, t.getSubject(), p, o);
				}
				// a typing with a class of the vocabularies is about the schema; with another class, a restriction (a functor) among them, it is about the data
				boolean vocabulary = o.isURI() && (o.getURI().startsWith(RDF_NS) || o.getURI().startsWith(RDFS_NS) || o.getURI().startsWith(OWL_NS));
				return new Atom(vocabulary ? Kind.SCHEMA : Kind.TYPE, t.getSubject(), p, o);
			}
			boolean ofSchema = uri.startsWith(RDF_NS) || uri.startsWith(RDFS_NS) || uri.startsWith(OWL_NS) || uri.startsWith(RUBRIK);
			return new Atom(ofSchema && !ANNOTATIONS.contains(uri) ? Kind.SCHEMA : Kind.PREDICATE, t.getSubject(), p, o);
		}

		/** Whether the node is bound by the data when this atom is matched. */
		void bindInto(Set<String> bound) {
			for (Node node : new Node[] { subject, predicate, object }) {
				if (isVar(node)) {
					bound.add(node.toString());
				}
			}
		}
	}

	/** A rule with the hybrid parts flattened: the body in forward and the body of the backward rule, and the head of one of them. */
	private record Flat(List<ClauseEntry> body, List<ClauseEntry> head) {
		/** Whether this rule is of validation (the closure never turns it on) or a statement without a body (an axiom). */
		boolean skipped() {
			if (body.isEmpty()) {
				return true;
			}
			for (ClauseEntry clause : body) {
				if (clause instanceof TriplePattern t && t.getPredicate().isURI() && t.getPredicate().getURI().startsWith(RUBRIK + "validation")) {
					return true;
				}
			}
			return false;
		}

		/** Whether the body makes a node ({@code makeTemp}, {@code makeInstance}). */
		boolean makesNodes() {
			return body.stream().anyMatch(clause -> clause instanceof Functor f && MAKERS.contains(f.getName()));
		}

		/** How many atoms of the body are about the data: the statements of a variable predicate, a typing with a variable class and the like, and what {@code noValue} reads of a node. */
		int dataAtoms() {
			int count = 0;
			for (ClauseEntry clause : body) {
				if (clause instanceof TriplePattern t && Atom.of(t).kind != Kind.SCHEMA
					|| clause instanceof Functor f && f.getName().equals("noValue") && f.getArgs().length > 1 && isVar(f.getArgs()[1])) {
					count++;
				}
			}
			return count;
		}

		/** Whether this rule is of validation: the closure never turns it on, the validation does. */
		boolean isValidation() {
			for (ClauseEntry clause : body) {
				if (clause instanceof TriplePattern t && t.getPredicate().isURI() && t.getPredicate().getURI().startsWith(RUBRIK + "validation")) {
					return true;
				}
			}
			return false;
		}

		/** The first thing of the rule that is not of a known shape, or null; the rules of validation and the axioms are not looked at. */
		String problem() {
			if (skipped()) {
				return null;
			}
			return examine();
		}

		/** The first thing of the rule that is not of a known shape, or null: what the slicing needs of a rule that it keeps in one slice, of validation or not. */
		String examine() {
			List<Atom> data = new ArrayList<>();
			Set<String> guards = new HashSet<>();
			Set<String> bound = new HashSet<>();
			Set<String> schemaIndividuals = new HashSet<>();
			Set<String> enumerations = new HashSet<>();
			for (ClauseEntry clause : body) {
				if (clause instanceof Functor f) {
					if (!BUILTINS.contains(f.getName())) {
						return "the builtin " + f.getName() + " is not known";
					}
					Node[] args = f.getArgs();
					if (f.getName().equals("noValue") && args.length > 1 && isVar(args[1])) {
						data.add(new Atom(Kind.NO_VALUE, args[0], args[1], args.length > 2 ? args[2] : null));
					} else if (f.getName().equals("noValue")) {
						for (Node arg : args) {
							variablesInto(arg, guards);
						}
					} else if (MAKERS.contains(f.getName())) {
						bindVar(args[args.length - 1], bound);
					}
				} else if (clause instanceof TriplePattern t) {
					Atom atom = Atom.of(t);
					if (atom.kind == Kind.SCHEMA) {
						for (Node node : new Node[] { t.getSubject(), t.getPredicate(), t.getObject() }) {
							variablesInto(node, guards);
						}
						individualsInto(t, schemaIndividuals);
						if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(ONE_OF)) {
							bindVar(t.getSubject(), enumerations);
						}
					} else {
						data.add(atom);
					}
				}
			}
			data.forEach(atom -> atom.bindInto(bound));
			for (ClauseEntry clause : head) {
				if (clause instanceof Functor f && !BUILTINS.contains(f.getName())) {
					return "the head builtin " + f.getName() + " is not known";
				}
				if (clause instanceof TriplePattern t && Atom.of(t).kind != Kind.SCHEMA) {
					boolean typing = t.getPredicate().isURI() && t.getPredicate().getURI().equals(TYPE);
					for (Node node : new Node[] { t.getSubject(), typing ? null : t.getObject() }) {
						if (node != null && isVar(node) && !bound.contains(node.toString()) && !schemaIndividuals.contains(node.toString())) {
							return "the head says something of " + node + ", which no data atom binds";
						}
					}
				}
			}
			return tying(data, guards, enumerations);
		}

		/** The tying of the data atoms by the nodes they share, or the message about the first tie that the slicing does not make. */
		private String tying(List<Atom> data, Set<String> guards, Set<String> enumerations) {
			Map<String, List<int[]>> places = new HashMap<>();
			for (int i = 0; i < data.size(); i++) {
				Atom atom = data.get(i);
				if (isVar(atom.subject)) {
					places.computeIfAbsent(atom.subject.toString(), k -> new ArrayList<>()).add(new int[] { i, 0 });
				}
				if (atom.kind != Kind.TYPE && atom.kind != Kind.TOP_TYPE && isVar(atom.object)) {
					places.computeIfAbsent(atom.object.toString(), k -> new ArrayList<>()).add(new int[] { i, 2 });
				}
			}
			int[] group = new int[data.size()];
			Arrays.setAll(group, i -> i);
			for (Map.Entry<String, List<int[]>> entry : places.entrySet()) {
				List<int[]> at = entry.getValue();
				boolean shared = at.stream().map(place -> place[0]).distinct().count() > 1;
				for (int[] place : at) {
					group[root(group, place[0])] = root(group, at.get(0)[0]);
					if (shared && !ties(data, data.get(place[0]), place[1], guards, enumerations, entry.getKey())) {
						return "two statements share " + entry.getKey() + " by a predicate that the schema does not bind";
					}
				}
			}
			Set<Integer> groups = new HashSet<>();
			for (int i = 0; i < group.length; i++) {
				groups.add(root(group, i));
			}
			return groups.size() > 1 && !isDisjointness(data, groups.size()) ? "data atoms that share no node, and are not the disjointness of two classes" : null;
		}

		/** Whether the slicing ties a node that an atom has at a position (0 subject, 2 object) with the other statements that have it. */
		private static boolean ties(List<Atom> data, Atom atom, int position, Set<String> guards, Set<String> enumerations, String variable) {
			if (position == 0 || atom.kind == Kind.IDENTITY || atom.kind == Kind.NO_VALUE) {
				return true;
			}
			if (isVar(atom.predicate) && guards.contains(atom.predicate.toString())) {
				return true;
			}
			// a statement of any predicate at a node that an identity of the rule is about, or at an instance of an enumeration: the slicing puts every statement at such nodes in one group
			return data.stream().anyMatch(other -> other.kind == Kind.IDENTITY && (variable.equals(other.subject.toString()) || variable.equals(other.object.toString()))
				|| other.kind == Kind.TYPE && variable.equals(other.subject.toString()) && isVar(other.object) && enumerations.contains(other.object.toString()));
		}

		/** The disjointness of classes: two typings with a variable class, nothing else, and the body has the disjointness of the two classes. */
		private boolean isDisjointness(List<Atom> data, int groups) {
			if (groups != 2 || data.size() != 2 || data.get(0).kind != Kind.TYPE || data.get(1).kind != Kind.TYPE) {
				return false;
			}
			Set<String> classes = Set.of(data.get(0).object.toString(), data.get(1).object.toString());
			for (ClauseEntry clause : body) {
				if (clause instanceof TriplePattern t && t.getPredicate().isURI() && t.getPredicate().getURI().equals(DISJOINT) && isVar(t.getSubject()) && isVar(t.getObject())
					&& Set.of(t.getSubject().toString(), t.getObject().toString()).equals(classes)) {
					return true;
				}
			}
			return false;
		}
	}

	/**
	 * The bodies of the rules of a backend as the slicing reads them: the hybrid rules flattened, the rules of validation and the axioms left out. {@link CommonSeed} reads the guards
	 * ({@code noValue}) in them.
	 *
	 * @param rules the rules of a backend
	 * @return the body of each rule that the closure can use
	 */
	static List<List<ClauseEntry>> activeBodies(List<Rule> rules) {
		List<List<ClauseEntry>> bodies = new ArrayList<>();
		for (Rule rule : rules) {
			for (Flat flat : flatten(rule)) {
				if (!flat.skipped()) {
					bodies.add(flat.body());
				}
			}
		}
		return bodies;
	}

	private static List<Flat> flatten(Rule rule) {
		List<ClauseEntry> body = Arrays.asList(rule.getBody());
		List<ClauseEntry> plain = new ArrayList<>();
		List<Flat> flat = new ArrayList<>();
		for (ClauseEntry head : rule.getHead()) {
			if (head instanceof Rule backward) {
				List<ClauseEntry> both = new ArrayList<>(body);
				both.addAll(Arrays.asList(backward.getBody()));
				flat.add(new Flat(both, Arrays.asList(backward.getHead())));
			} else {
				plain.add(head);
			}
		}
		if (!plain.isEmpty() || flat.isEmpty()) {
			flat.add(new Flat(body, plain));
		}
		return flat;
	}

	private static int root(int[] group, int i) {
		int at = i;
		while (group[at] != at) {
			group[at] = group[group[at]];
			at = group[at];
		}
		return at;
	}

	private static boolean isVar(Node node) {
		return node != null && node.isVariable();
	}

	private static void bindVar(Node node, Set<String> into) {
		if (isVar(node)) {
			into.add(node.toString());
		}
	}

	/** The variables of a node of a schema atom, those inside a functor ({@code some(?P ?D)}) too. */
	private static void variablesInto(Node node, Set<String> into) {
		if (isVar(node)) {
			into.add(node.toString());
		} else if (node != null && node.isLiteral() && node.getLiteralValue() instanceof Functor f) {
			for (Node arg : f.getArgs()) {
				variablesInto(arg, into);
			}
		}
	}

	/** The variables that a schema atom binds to individuals: the member of an enumeration ({@code rdf:first}) and the value of a restriction ({@code hasValue(?P ?V)}). */
	private static void individualsInto(TriplePattern t, Set<String> into) {
		if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(FIRST)) {
			bindVar(t.getObject(), into);
		}
		if (t.getObject().isLiteral() && t.getObject().getLiteralValue() instanceof Functor f && f.getName().equals("hasValue") && f.getArgs().length > 1) {
			bindVar(f.getArgs()[1], into);
		}
	}
}
