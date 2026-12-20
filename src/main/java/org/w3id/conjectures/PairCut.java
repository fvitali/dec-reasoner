/*
 * SPDX-License-Identifier: MIT
 * PairCut.java - the pairs of worlds whose union cannot be invalid for the backend when each of them is valid.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_NS;
import static org.w3id.conjectures.DecUtils.RDFS_NS;
import static org.w3id.conjectures.DecUtils.RDF_NS;
import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * The cut of the comparisons of a level (differences 1 and 3 of {@code docs/paper/differenze-1.0-2.0.md}): two worlds that have nothing to tell each other cannot be in
 * disagreement for OWL, so the backend is not asked about their union. The 1.0 did it by hand, cutting the data in slices of works that no term ties together; here the
 * reasoner finds out by itself, from the content of the worlds and from what the rules of the backend can join, never from what the data are about.
 *
 * <p><b>The guarantee</b> (for the OWL reasoners of Jena, read from {@code owl-fb.rules}, {@code owl-fb-mini.rules} and {@code owl-fb-micro.rules}; for RDFS, whose only
 * validation is the check of the literals against the datatype ranges, the same analysis is stricter than needed). Let A and B be the closures of two worlds, each valid by
 * itself. A rule that derives something from the union that neither has, or a rule of validation that fires on the union and on neither, has a body with a statement that only A
 * has and one that only B has, and the patterns of a body are joined by the terms they share: the two statements stand at the same node, or at two nodes that a statement of the
 * schema ties. The statements that every world of the level has (the shared worlds, the axioms of the backend), and those that the two worlds have both, are on both sides, so
 * they are the same fact and tie nothing. The closures are closed, so what the rules derive inside a world is already in it; what is left are the joins across the two sides, and
 * they are, for every rule, at a node where each world has a statement that the other has not, and, at that node:
 * <ol>
 * <li>one of the statements is a statement of schema (a predicate of RDFS or OWL other than the annotations, a typing with a class of the vocabularies or with a blank node, an
 * identity of two different terms): the rules read the schema through its terms (the ranges and the datatypes, a restriction on a value, an identity, a disjointness, a
 * subclass);</li>
 * <li>or the node is the subject of the same property in both, when the property is functional or is restricted by a cardinality or a value, or is related to another by an
 * inverse, a sub-property or an equivalence (two values for a subject); or the object of the same property in both, when it is inverse functional, transitive, symmetric or related
 * (two subjects for a value); or the subject in one and the object in the other of a property that is transitive, symmetric or related (a chain);</li>
 * <li>or the node has in the two worlds two different classes that a constraint mentions (a disjointness, an enumeration, a restriction, an union, and the classes below them), or
 * a class that a constraint mentions in one world and a property in the other (the restrictions of the individuals of a class);</li>
 * <li>or it is a blank node, which no rule can be told about.</li>
 * </ol>
 * A hub, such as an artist that thirty works cite, is a node that stands in thirty worlds: it ties two of them only through one of the cases above, and in no other way. The
 * check is a superset of what a rule can join (a property is "related" if it appears at all in a statement of the schema of the level), so it cuts less than it could and never
 * more than it may. It is proved by reading the rules, and tested by comparing the answers of the datasets of the batteries and of constructed cases with and without it
 * ({@code PairCutDifferentialTest}). The engines are taken to compute what their rules say, as {@link OwlControl#mayClash} does.
 *
 * <p>The cut holds only where the backend is one of the standard reasoners and the shortcuts of {@link OwlControl} are on, and it is turned off by the system property
 * {@code dec.noPairCut=true}. The caller also requires that the closure of each of the two worlds is valid: the guarantee is about the join of two valid sides.
 * SHACL is not cut: nothing here is proved for the shapes.
 *
 * <p>State: for one level, the statements that every participant has, the sets of constraints and properties learned from the schema, and the footprint of each world
 * (its statements that not every world has, at each node they mention, and its statements of schema), computed when first needed; one instance per level and evaluation,
 * used by one thread.
 */
final class PairCut {
	/** The system property that, set to true, turns the cut off (the reference of the differential test); read when the control is made. */
	static final String PROPERTY = "dec.noPairCut";

	/** The properties of RDFS that annotate: for the rules they are properties like any other. */
	private static final Set<String> ANNOTATIONS = Set.of(RDFS_NS + "label", RDFS_NS + "comment", RDFS_NS + "seeAlso", RDFS_NS + "isDefinedBy", RDFS_NS + "member");
	/** The classes of the vocabularies that every term can have for what the backend derives from its mere use: typing with them is not a statement of schema. */
	private static final Set<String> TRIVIAL_TYPES = Set.of(RDFS_NS + "Resource", RDFS_NS + "Class", OWL_NS + "Thing", OWL_NS + "Class", RDF_NS + "Property", OWL_NS + "NamedIndividual");
	private static final Set<String> REFLEXIVE = Set.of(RDFS_NS + "subClassOf", RDFS_NS + "subPropertyOf", OWL_NS + "equivalentClass", OWL_NS + "equivalentProperty", OWL_NS + "sameAs");
	private static final Set<String> FUNCTIONAL = Set.of(OWL_NS + "FunctionalProperty");
	private static final Set<String> INVERSE_FUNCTIONAL = Set.of(OWL_NS + "InverseFunctionalProperty");
	private static final Set<String> KINDS_OF_PROPERTIES = Set.of(OWL_NS + "TransitiveProperty", OWL_NS + "SymmetricProperty", OWL_NS + "AsymmetricProperty",
		OWL_NS + "IrreflexiveProperty", OWL_NS + "ReflexiveProperty");
	/** The typings that say nothing the rules join across worlds beyond what the schema statement itself says (its terms are read by the first case). */
	private static final Set<String> PLAIN_TYPES = Set.of(OWL_NS + "ObjectProperty", OWL_NS + "DatatypeProperty", OWL_NS + "AnnotationProperty", OWL_NS + "OntologyProperty");
	private static final Set<String> RELATIONS_OF_PROPERTIES = Set.of(OWL_NS + "inverseOf", RDFS_NS + "subPropertyOf", OWL_NS + "equivalentProperty", OWL_NS + "propertyDisjointWith",
		OWL_NS + "propertyChainAxiom", OWL_NS + "sameAs");

	/** What a node does in some statements of a world: the properties it is the subject or the object of, and its classes. */
	private static final class Roles {
		final Set<Object> subject = new HashSet<>();
		final Set<Object> object = new HashSet<>();
		final Set<Object> types = new HashSet<>();

		boolean hasProperties() {
			return !subject.isEmpty() || !object.isEmpty();
		}
	}

	/** What a world has that not every world of the level has: its statements that say something, found at every node they mention. */
	private static final class Footprint {
		final Map<Object, Set<Triple>> facts = new HashMap<>();
		/** Its statements of schema. */
		final Set<Triple> specials = new HashSet<>();
		/** A term that no analysis can be told about (a statement term, a predicate that is not an IRI): the world is never cut. */
		boolean opaque;
	}

	private final Map<DecWorld, Footprint> footprints = new HashMap<>();
	private final Set<Triple> everyone = new HashSet<>();
	private final Set<Object> constraints = new HashSet<>();
	private final Set<Object> sameSubject = new HashSet<>();
	private final Set<Object> otherPositions = new HashSet<>();
	/** The reflexive statements that some world of the level, or a world that gives to it, has declared: those are not what the backend derives from the mere use of a term. */
	private final Set<Triple> assertedReflexive = new HashSet<>();
	/** The verdicts that {@link PairMemo} keeps for the levels of this signature; null until the memo first asks for it (used by the thread of the controls). */
	private Map<Long, Boolean> shared;

	/**
	 * Analyses a level.
	 *
	 * @param participants the worlds of the level that take part in the comparisons, evaluated; the statements that all of them have are the ones that tie nothing
	 */
	PairCut(List<DecWorld> participants) {
		for (DecWorld world : participants) {
			readReflexive(world.declared());
			world.donors().forEach(donor -> readReflexive(donor.declared()));
			world.sharedDonors().forEach(donor -> readReflexive(donor.declared()));
		}
		for (int i = 0; i < participants.size(); i++) {
			Graph core = participants.get(i).controlled();
			if (i == 0) {
				copy(core, everyone);
			} else {
				everyone.removeIf(triple -> !core.contains(triple));
			}
		}
		List<Triple> schema = new ArrayList<>();
		for (Triple triple : everyone) {
			if (isSpecial(triple)) {
				schema.add(triple);
			}
		}
		participants.forEach(world -> schema.addAll(footprint(world).specials));
		learn(schema);
	}

	/**
	 * Everything the verdict of {@link #cuts} depends on besides the content of the two worlds: two levels with equal signatures give the same verdict for two worlds
	 * of the same content. The sets are never written after the constructor.
	 *
	 * @return the signature of the level
	 */
	PairMemo.Signature signature() {
		return new PairMemo.Signature(everyone, assertedReflexive, constraints, sameSubject, otherPositions);
	}

	/** @return the verdicts shared with the levels of the same signature, or null if {@link PairMemo} has not set them */
	Map<Long, Boolean> sharedVerdicts() {
		return shared;
	}

	/** @param verdicts the verdicts shared with the levels of the same signature ({@link PairMemo}) */
	void shareVerdicts(Map<Long, Boolean> verdicts) {
		this.shared = verdicts;
	}

	private void readReflexive(Graph declared) {
		ExtendedIterator<Triple> found = declared.find();
		try {
			found.forEachRemaining(triple -> {
				if (triple.getSubject().equals(triple.getObject()) && triple.getPredicate().isURI() && REFLEXIVE.contains(triple.getPredicate().getURI())) {
					assertedReflexive.add(triple);
				}
			});
		} finally {
			found.close();
		}
	}

	private static void copy(Graph graph, Set<Triple> into) {
		ExtendedIterator<Triple> found = graph.find();
		try {
			found.forEachRemaining(into::add);
		} finally {
			found.close();
		}
	}

	/**
	 * Whether the union of the closures of two worlds that are valid each cannot be invalid.
	 *
	 * @param a one world of the level
	 * @param b the other
	 * @return true if no rule of the backend can join a statement of one that the other has not with a statement of the other that the one has not (the union is then valid, and
	 *         the backend need not be asked)
	 */
	boolean cuts(DecWorld a, DecWorld b) {
		return tie(a, b) == null;
	}

	/**
	 * What ties two worlds, for the tests and the logs.
	 *
	 * @param a one world of the level
	 * @param b the other
	 * @return null if {@link #cuts} holds; else the node that ties them and the statements that the rules can join there
	 */
	String tie(DecWorld a, DecWorld b) {
		Footprint fa = footprint(a);
		Footprint fb = footprint(b);
		if (fa.opaque || fb.opaque) {
			return "a term that no analysis can be told about";
		}
		Map<Object, Set<Triple>> small = fa.facts.size() <= fb.facts.size() ? fa.facts : fb.facts;
		boolean smallIsA = small == fa.facts;
		for (Map.Entry<Object, Set<Triple>> entry : small.entrySet()) {
			Set<Triple> other = (smallIsA ? fb : fa).facts.get(entry.getKey());
			if (other != null) {
				Set<Triple> onlyA = without(entry.getValue(), other);
				Set<Triple> onlyB = without(other, entry.getValue());
				if (!smallIsA) {
					Set<Triple> swap = onlyA;
					onlyA = onlyB;
					onlyB = swap;
				}
				if (!onlyA.isEmpty() && !onlyB.isEmpty() && tied(entry.getKey(), fa, onlyA, fb, onlyB)) {
					return entry.getKey() + ": " + onlyA.stream().limit(3).toList() + " against " + onlyB.stream().limit(3).toList();
				}
			}
		}
		return null;
	}

	private static Set<Triple> without(Set<Triple> from, Set<Triple> taken) {
		Set<Triple> left = new HashSet<>();
		for (Triple triple : from) {
			if (!taken.contains(triple)) {
				left.add(triple);
			}
		}
		return left;
	}

	/**
	 * Whether the statements that each of two worlds has at a node and the other has not can be joined by a rule: the cases of the guarantee. A blank node always ties.
	 *
	 * @param node the node
	 * @param a the footprint of one world
	 * @param onlyA its statements at the node that the other world has not
	 * @param b the footprint of the other
	 * @param onlyB its statements at the node that the first has not
	 * @return true if they may be joined
	 */
	private boolean tied(Object node, Footprint a, Set<Triple> onlyA, Footprint b, Set<Triple> onlyB) {
		if (node instanceof Node n && n.isBlank()) {
			return true;
		}
		if (onlyA.stream().anyMatch(a.specials::contains) || onlyB.stream().anyMatch(b.specials::contains)) {
			return true;
		}
		return joined(rolesOf(node, onlyA, a), rolesOf(node, onlyB, b));
	}

	/** The roles of a node in some plain statements of a world. */
	private static Roles rolesOf(Object node, Set<Triple> facts, Footprint footprint) {
		Roles roles = new Roles();
		for (Triple triple : facts) {
			if (footprint.specials.contains(triple)) {
				continue;
			}
			Object p = key(triple.getPredicate());
			if (triple.getPredicate().equals(RDF_TYPE)) {
				if (node.equals(key(triple.getSubject()))) {
					roles.types.add(key(triple.getObject()));
				}
				continue;
			}
			if (node.equals(key(triple.getSubject()))) {
				roles.subject.add(p);
			}
			if (node.equals(key(triple.getObject()))) {
				roles.object.add(p);
			}
		}
		return roles;
	}

	/** The cases 2 and 3 of the guarantee, for the roles a node has in the two worlds. */
	private boolean joined(Roles a, Roles b) {
		if (shared(a.subject, b.subject, sameSubject) || shared(a.object, b.object, otherPositions) || shared(a.subject, b.object, otherPositions)
			|| shared(a.object, b.subject, otherPositions)) {
			return true;
		}
		Set<Object> constrainedA = among(a.types, constraints);
		Set<Object> constrainedB = among(b.types, constraints);
		if (!constrainedA.isEmpty() && !constrainedB.isEmpty() && !(constrainedA.size() == 1 && constrainedA.equals(constrainedB))) {
			return true;
		}
		return !constrainedA.isEmpty() && b.hasProperties() || !constrainedB.isEmpty() && a.hasProperties();
	}

	private static boolean shared(Set<Object> a, Set<Object> b, Set<Object> among) {
		Set<Object> small = a.size() <= b.size() ? a : b;
		Set<Object> large = small == a ? b : a;
		for (Object each : small) {
			if (large.contains(each) && among.contains(each)) {
				return true;
			}
		}
		return false;
	}

	private static Set<Object> among(Set<Object> nodes, Set<Object> of) {
		Set<Object> found = new HashSet<>();
		for (Object node : nodes) {
			if (of.contains(node)) {
				found.add(node);
			}
		}
		return found;
	}

	private Footprint footprint(DecWorld world) {
		return footprints.computeIfAbsent(world, this::read);
	}

	/** Reads the statements of a world that not every world has, once. */
	private Footprint read(DecWorld world) {
		Footprint footprint = new Footprint();
		ExtendedIterator<Triple> found = world.controlled().find();
		try {
			found.forEachRemaining(triple -> {
				if (!everyone.contains(triple) && !isTrivial(triple)) {
					classify(triple, footprint);
				}
			});
		} finally {
			found.close();
		}
		return footprint;
	}

	private void classify(Triple triple, Footprint footprint) {
		Node s = triple.getSubject();
		Node p = triple.getPredicate();
		Node o = triple.getObject();
		if (!p.isURI() || !isTerm(s) || !isTerm(o)) {
			footprint.opaque = true;
			return;
		}
		if (usesVocabularyAsAThing(triple)) {
			footprint.opaque = true;
		}
		if (isSpecial(triple)) {
			footprint.specials.add(triple);
		}
		addFact(footprint, s, triple);
		addFact(footprint, p, triple);
		addFact(footprint, o, triple);
	}

	private static void addFact(Footprint footprint, Node node, Triple triple) {
		Object key = key(node);
		if (key != null) {
			footprint.facts.computeIfAbsent(key, k -> new HashSet<>()).add(triple);
		}
	}

	/**
	 * A term of the vocabularies that is not where the rules expect it: as the subject of any statement, or as the object of a property that does not say that it is a class
	 * ({@code rdf:type}, {@code rdfs:subClassOf}, {@code rdfs:domain}, {@code rdfs:range}). Schema about a vocabulary property, or a vocabulary class used as an individual, can be
	 * joined by the rules in ways that the terms of the statements do not show: the world is then never cut.
	 */
	private static boolean usesVocabularyAsAThing(Triple triple) {
		if (isVocabulary(triple.getSubject())) {
			return true;
		}
		String p = triple.getPredicate().getURI();
		if (p.equals(RDF_NS + "rest") && triple.getObject().isURI() && triple.getObject().getURI().equals(RDF_NS + "nil")) {
			return false;
		}
		boolean asClass = p.equals(RDF_TYPE.getURI()) || p.equals(RDFS_NS + "subClassOf") || p.equals(RDFS_NS + "domain") || p.equals(RDFS_NS + "range");
		return isVocabulary(triple.getObject()) && !asClass;
	}

	private static boolean isTerm(Node node) {
		return node.isURI() || node.isBlank() || node.isLiteral();
	}

	/** A term that no statement can be about for the rules: the IRIs of the vocabularies, but for the annotations. */
	private static boolean isVocabulary(Node node) {
		return node.isURI() && DecUtils.isStandardVocabulary(node.getURI()) && !ANNOTATIONS.contains(node.getURI());
	}

	/** The key of a node that counts: an IRI, a blank node or a literal (by its value, as the graphs index it); null for a term of the vocabularies. */
	private static Object key(Node node) {
		if (node.isLiteral()) {
			return node.getLiteral().getIndexingValue();
		}
		return isVocabulary(node) ? null : node;
	}

	private static void add(Set<Object> nodes, Node node) {
		Object key = key(node);
		if (key != null) {
			nodes.add(key);
		}
	}

	/** What the backend says from the mere use of a term, or of the vocabularies alone: it is the same in every world that uses the term and ties nothing. */
	private boolean isTrivial(Triple triple) {
		Node s = triple.getSubject();
		Node p = triple.getPredicate();
		Node o = triple.getObject();
		if (!p.isURI() || !isTerm(s) || !isTerm(o)) {
			return false;
		}
		if (key(s) == null && key(p) == null && key(o) == null) {
			return true;
		}
		String uri = p.getURI();
		if (p.equals(RDF_TYPE)) {
			return o.isURI() && TRIVIAL_TYPES.contains(o.getURI());
		}
		if (REFLEXIVE.contains(uri) && s.equals(o)) {
			// derived from the use of the term, unless somebody wrote it: a written one can be the other half of an identity or a difference
			return !assertedReflexive.contains(triple);
		}
		// every class is below the top and above the empty one, whatever the data say
		return uri.equals(RDFS_NS + "subClassOf") && (o.isURI() && (o.getURI().equals(OWL_NS + "Thing") || o.getURI().equals(RDFS_NS + "Resource")) || s.isURI() && s.getURI().equals(OWL_NS + "Nothing"));
	}

	/** A statement of schema: it says something that the rules read through its terms (the first case of the guarantee). */
	private boolean isSpecial(Triple triple) {
		Node p = triple.getPredicate();
		Node o = triple.getObject();
		if (!p.isURI() || isTrivial(triple)) {
			return false;
		}
		if (p.equals(RDF_TYPE)) {
			return !triple.getSubject().isLiteral() && (!o.isURI() || DecUtils.isStandardVocabulary(o.getURI()) || isVocabulary(triple.getSubject()));
		}
		if (DecUtils.isStandardVocabulary(p.getURI())) {
			return !ANNOTATIONS.contains(p.getURI());
		}
		return isVocabulary(triple.getSubject());
	}

	/** Learns, from the statements of schema of the level, which classes constrain and which properties the rules can join in more than one statement. */
	private void learn(List<Triple> schema) {
		List<Node[]> below = new ArrayList<>();
		for (Triple triple : schema) {
			Node s = triple.getSubject();
			Node o = triple.getObject();
			String p = triple.getPredicate().getURI();
			if (p.equals(RDF_TYPE.getURI())) {
				learnType(s, o);
			} else if (p.equals(OWL_NS + "onProperty")) {
				addTo(constraints, s);
				addTo(sameSubject, o);
			} else if (p.equals(RDFS_NS + "subClassOf")) {
				below.add(new Node[] { s, o });
				if (!s.isURI() || !o.isURI()) {
					addTo(constraints, s, o);
				}
			} else if (p.equals(RDFS_NS + "domain") || p.equals(RDFS_NS + "range")) {
				if (!o.isURI()) {
					addTo(constraints, o);
				}
			} else if (RELATIONS_OF_PROPERTIES.contains(p)) {
				addTo(sameSubject, s, o);
				addTo(otherPositions, s, o);
			} else {
				addTo(constraints, s, o);
				addTo(sameSubject, s, o);
				addTo(otherPositions, s, o);
			}
		}
		boolean grown = true;
		while (grown) {
			grown = false;
			for (Node[] edge : below) {
				Object sub = key(edge[0]);
				if (sub != null && !constraints.contains(sub) && constraints.contains(key(edge[1]))) {
					constraints.add(sub);
					grown = true;
				}
			}
		}
	}

	private void learnType(Node s, Node o) {
		if (!o.isURI()) {
			addTo(constraints, s, o);
			addTo(sameSubject, s, o);
			addTo(otherPositions, s, o);
			return;
		}
		String type = o.getURI();
		if (FUNCTIONAL.contains(type)) {
			addTo(sameSubject, s);
		} else if (INVERSE_FUNCTIONAL.contains(type)) {
			addTo(otherPositions, s);
		} else if (KINDS_OF_PROPERTIES.contains(type)) {
			addTo(sameSubject, s);
			addTo(otherPositions, s);
		} else if (!PLAIN_TYPES.contains(type)) {
			addTo(constraints, s);
		}
	}

	private static void addTo(Set<Object> into, Node... nodes) {
		for (Node node : nodes) {
			add(into, node);
		}
	}
}
