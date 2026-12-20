/*
 * SPDX-License-Identifier: MIT
 * SliceSchema.java - what the schema of a world says that the slicing needs, and the constructs that it serves.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_NS;
import static org.w3id.conjectures.DecUtils.RDFS_NS;
import static org.w3id.conjectures.DecUtils.RDF_NS;
import static org.w3id.conjectures.Slicing.TOP_CLASSES;
import static org.w3id.conjectures.Slicing.TYPE;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * The schema of a world read for the slicing ({@link Slicing}): the sub-classes and sub-properties, the domains and ranges, the kinds of properties, the restrictions (the ones on a
 * value, {@code owl:hasValue}, too), the enumerations and the disjoint classes, and what the cut asks of them (the classes that may have the instances of a class, the properties that are tied to one another, what the rules join the
 * statements of a property for, the properties that may give an identity). A schema with a statement that is not of the constructs of {@link #PREDICATES} and {@link #TYPES}, or with
 * a list that is not a list of named individuals, is not served: {@link #of} throws {@link Unserved}.
 *
 * <p>State: the sets and maps read, filled by {@link #of} and not written after. Used by {@link Slicing}.
 */
final class SliceSchema {
	/** The predicates of the vocabularies that the schema of a sliced world may have; with others the constructs of the world are not the ones the cut is proved for. */
	static final Set<String> PREDICATES = Set.of(RDFS_NS + "subClassOf", RDFS_NS + "subPropertyOf", RDFS_NS + "domain", RDFS_NS + "range", OWL_NS + "equivalentClass",
		OWL_NS + "equivalentProperty", OWL_NS + "inverseOf", OWL_NS + "disjointWith", OWL_NS + "oneOf", OWL_NS + "onProperty", OWL_NS + "someValuesFrom", OWL_NS + "allValuesFrom",
		OWL_NS + "minCardinality", OWL_NS + "maxCardinality", OWL_NS + "cardinality", OWL_NS + "hasValue", RDF_NS + "first", RDF_NS + "rest");
	/** The classes of the vocabularies that the schema of a sliced world may type its terms with. */
	static final Set<String> TYPES = Set.of(OWL_NS + "Class", OWL_NS + "Restriction", OWL_NS + "ObjectProperty", OWL_NS + "DatatypeProperty", OWL_NS + "AnnotationProperty",
		OWL_NS + "FunctionalProperty", OWL_NS + "InverseFunctionalProperty", OWL_NS + "TransitiveProperty", OWL_NS + "SymmetricProperty", RDF_NS + "Property", RDF_NS + "List",
		RDFS_NS + "Class");
	/**
	 * {@code owl:Property}, which the backends give to the property of every restriction (the axiom {@code owl:onProperty rdfs:range owl:Property} of Micro, Mini and Full), so that the cores
	 * that they close have it. Served as {@code rdf:Property} is, but no rule reads it: no body or head of the rules of the four backends has it
	 * ({@code SliceOwlPropertyTest}), and {@link Slicing#vocabularyHole} refuses the schema that says something of the class itself, or the backend that has a rule that reads it.
	 */
	static final String OWL_PROPERTY = OWL_NS + "Property";
	/** What a test may set to false to see what the cut did before {@code owl:Property} was served: every union of an OWL profile with a core that has a restriction is refused (true: served). */
	static volatile boolean owlPropertyServed = true;
	private static final String SUB_CLASS = RDFS_NS + "subClassOf";
	private static final String NIL = RDF_NS + "nil";

	/** The schema of a world has a construct that the cut is not proved for. */
	static final class Unserved extends RuntimeException {
		private static final long serialVersionUID = 1L;

		Unserved(String message) {
			super(message, null, false, false);
		}
	}

	/** The nodes that the statements of the schema mention as subject or object (a class that is typed does not count as object of the typing). */
	final Set<Node> mentioned = new HashSet<>();
	/** The classes below a class: its sub-classes and its equivalents, one step. */
	final Map<Node, Set<Node>> below = new HashMap<>();
	/** The classes that are sub-classes of a restriction, by restriction. */
	final Map<Node, Set<Node>> underRestriction = new HashMap<>();
	/** The restrictions, with the property and the filler (null for a cardinality). */
	final Map<Node, Node[]> restrictions = new HashMap<>();
	final Map<Node, Set<Node>> domains = new HashMap<>();
	final Map<Node, Set<Node>> ranges = new HashMap<>();
	/** The members of each enumeration. */
	final Map<Node, List<Node>> enumerations = new HashMap<>();
	/** The value of each restriction on a value ({@code owl:hasValue}): a node of the schema that every instance of the restriction has for the property. */
	final Map<Node, Node> values = new HashMap<>();
	/** The pairs of disjoint classes. */
	final List<Node[]> disjoint = new ArrayList<>();
	/** The properties tied to one another by a sub-property, an equivalence or an inverse, as groups. */
	final Map<Node, Set<Node>> related = new HashMap<>();
	/** The nodes that the schema names as individuals: the members of the enumerations and the values of the restrictions on a value. */
	final Set<Node> members = new HashSet<>();
	/** The properties by what the rules join them for: a chain (transitive), both ways (symmetric, inverse), a value that a restriction or a range reads. */
	final Set<Node> chained = new HashSet<>();
	final Set<Node> functional = new HashSet<>();
	final Set<Node> inverseFunctional = new HashSet<>();
	final Set<Node> inverses = new HashSet<>();

	/** Reads the schema; throws {@link Unserved} if it has a statement that is not of the constructs allowed, or a list that is not well formed. */
	static SliceSchema of(List<Triple> schema) {
		SliceSchema s = new SliceSchema();
		Map<Node, Node> first = new HashMap<>();
		Map<Node, Node> rest = new HashMap<>();
		Map<Node, Node> oneOf = new HashMap<>();
		Set<Node> restrictionNodes = new HashSet<>();
		for (Triple t : schema) {
			String p = t.getPredicate().getURI();
			Node subject = t.getSubject();
			Node object = t.getObject();
			if (p.equals(TYPE)) {
				if (!object.isURI() || !TYPES.contains(object.getURI()) && !(owlPropertyServed && object.getURI().equals(OWL_PROPERTY))) {
					throw new Unserved("the schema types " + subject + " as " + object);
				}
				s.mentioned.add(subject);
				if (object.getURI().equals(OWL_NS + "Restriction")) {
					restrictionNodes.add(subject);
				}
				switch (object.getURI().substring(object.getURI().lastIndexOf('#') + 1)) {
					case "FunctionalProperty" -> s.functional.add(subject);
					case "InverseFunctionalProperty" -> s.inverseFunctional.add(subject);
					case "TransitiveProperty", "SymmetricProperty" -> s.chained.add(subject);
					default -> {
					}
				}
				continue;
			}
			if (!PREDICATES.contains(p) || object.isLiteral() && !p.endsWith("Cardinality") && !p.endsWith("cardinality")) {
				throw new Unserved("the schema has the statement " + t);
			}
			s.mentioned.add(subject);
			s.mentioned.add(object);
			switch (p.substring(p.indexOf('#') + 1)) {
				case "subClassOf" -> s.below.computeIfAbsent(object, k -> new HashSet<>()).add(subject);
				case "equivalentClass" -> {
					s.below.computeIfAbsent(object, k -> new HashSet<>()).add(subject);
					s.below.computeIfAbsent(subject, k -> new HashSet<>()).add(object);
				}
				case "subPropertyOf", "equivalentProperty", "inverseOf" -> {
					s.related.computeIfAbsent(subject, k -> new HashSet<>()).add(object);
					s.related.computeIfAbsent(object, k -> new HashSet<>()).add(subject);
					if (p.endsWith("inverseOf")) {
						s.inverses.add(subject);
						s.inverses.add(object);
					}
				}
				case "domain" -> s.domains.computeIfAbsent(subject, k -> new HashSet<>()).add(object);
				case "range" -> s.ranges.computeIfAbsent(subject, k -> new HashSet<>()).add(object);
				case "disjointWith" -> s.disjoint.add(new Node[] { subject, object });
				case "oneOf" -> oneOf.put(subject, object);
				case "first" -> first.put(subject, object);
				case "rest" -> rest.put(subject, object);
				case "onProperty" -> s.restrictions.computeIfAbsent(subject, k -> new Node[3])[0] = object;
				case "someValuesFrom", "allValuesFrom" -> s.restrictions.computeIfAbsent(subject, k -> new Node[3])[1] = object;
				case "maxCardinality", "cardinality" -> s.restrictions.computeIfAbsent(subject, k -> new Node[3])[2] = object;
				case "hasValue" -> {
					Node other = s.values.put(subject, object);
					if (!object.isURI() || other != null && !other.equals(object)) {
						throw new Unserved("the schema has the statement " + t + " with a value that is not one node with a name");
					}
					s.members.add(object);
				}
				default -> {
				}
			}
		}
		for (Triple t : schema) {
			String p = t.getPredicate().getURI();
			boolean sub = p.equals(SUB_CLASS);
			boolean equivalent = p.equals(OWL_NS + "equivalentClass");
			if (sub && restrictionNodes.contains(t.getObject())) {
				s.underRestriction.computeIfAbsent(t.getObject(), k -> new HashSet<>()).add(t.getSubject());
			}
			// a class that is not named stands for a construct that gives members to a class (an anonymous sub-class, an equivalent restriction, a list): not served
			if ((sub || equivalent) && t.getSubject().isBlank() || equivalent && t.getObject().isBlank() || sub && t.getObject().isBlank() && !restrictionNodes.contains(t.getObject())) {
				throw new Unserved("the schema has the statement " + t + " about a class that is not named");
			}
		}
		if (!s.readEnumerations(oneOf, first, rest)) {
			throw new Unserved("an enumeration or a list of the schema is not a list of named individuals");
		}
		s.relateAsTheRulesDo();
		return s;
	}

	/**
	 * Ties the properties that the rules may make equivalent although the schema does not say so: two properties with a restriction on the same value (a rule makes them equivalent if both
	 * are functional and have the same domain); taken as tied whatever they are, which only ties more.
	 */
	private void relateAsTheRulesDo() {
		Map<Node, Node> first = new HashMap<>();
		values.forEach((restriction, value) -> {
			Node property = propertyOf(restriction);
			Node other = property == null ? null : first.putIfAbsent(value, property);
			if (other != null) {
				related.computeIfAbsent(property, k -> new HashSet<>()).add(other);
				related.computeIfAbsent(other, k -> new HashSet<>()).add(property);
			}
		});
	}

	/** The property that a restriction is on, or null. */
	Node propertyOf(Node restriction) {
		Node[] parts = restrictions.get(restriction);
		return parts == null ? null : parts[0];
	}

	/** Reads the lists of the enumerations; false if one is not a well formed list of named individuals. */
	private boolean readEnumerations(Map<Node, Node> oneOf, Map<Node, Node> first, Map<Node, Node> rest) {
		for (Map.Entry<Node, Node> e : oneOf.entrySet()) {
			List<Node> list = new ArrayList<>();
			Node at = e.getValue();
			Set<Node> seen = new HashSet<>();
			while (!(at.isURI() && at.getURI().equals(NIL))) {
				Node member = first.get(at);
				if (member == null || !rest.containsKey(at) || !seen.add(at) || !member.isURI()) {
					return false;
				}
				list.add(member);
				at = rest.get(at);
			}
			enumerations.put(e.getKey(), list);
			members.addAll(list);
		}
		Set<Node> listed = new HashSet<>();
		for (Node start : oneOf.values()) {
			for (Node at = start; first.containsKey(at); at = rest.get(at)) {
				listed.add(at);
			}
		}
		return first.keySet().equals(listed) && rest.keySet().equals(listed);
	}

	/** The classes that make a node an instance of the class: it, and the classes below it, and the classes whose restrictions give it its members. */
	Set<Node> classesOf(Node start) {
		Set<Node> classes = new HashSet<>();
		List<Node> work = new ArrayList<>(List.of(start));
		while (!work.isEmpty()) {
			Node next = work.remove(work.size() - 1);
			if (!classes.add(next)) {
				continue;
			}
			work.addAll(below.getOrDefault(next, Set.of()));
			// what a restriction makes for the individuals of its sub-classes is a member of its filler (someValuesFrom, allValuesFrom) or of the range of its property (a minimum
			// cardinality makes a value, which the range makes a member of the class)
			restrictions.forEach((restriction, parts) -> {
				if (next.equals(parts[1]) || parts[0] != null && hasRange(parts[0], next)) {
					work.addAll(underRestriction.getOrDefault(restriction, Set.of()));
				}
			});
			work.addAll(sameValueAs(next));
		}
		return classes;
	}

	/**
	 * The restrictions on a value that have the same members as a restriction on a value, or some of them: the ones with the same value for a property tied to its property (a rule
	 * makes two restrictions with the same property and value equivalent, and what a sub-property has the value of has the value of the property). Empty if the class is not one.
	 */
	private List<Node> sameValueAs(Node restriction) {
		Node value = values.get(restriction);
		Node property = propertyOf(restriction);
		List<Node> same = new ArrayList<>();
		if (value != null && property != null) {
			Set<Node> group = relatedTo(property);
			values.forEach((other, otherValue) -> {
				if (otherValue.equals(value) && group.contains(propertyOf(other))) {
					same.add(other);
				}
			});
		}
		return same;
	}

	/** The restrictions on a property that has the class for domain, or one tied to it does: what has such a restriction has the property, so it is an instance of the class. */
	Set<Node> restrictionsOnDomain(Node cls) {
		Set<Node> found = new HashSet<>();
		restrictions.forEach((restriction, parts) -> {
			if (parts[0] != null && relatedTo(parts[0]).stream().anyMatch(q -> domains.getOrDefault(q, Set.of()).contains(cls))) {
				found.add(restriction);
			}
		});
		return found;
	}

	/**
	 * What the rules join the statements of a property for, as the statements of a group are tied: whether a subject and its object (the object of a chain, of a symmetry or an
	 * inverse, of a restriction on a value or a range, of whatever a sub-property or an inverse says of it), and whether the subjects that have the same object (inverse functional).
	 */
	boolean[] needs(Node property) {
		boolean subjectObject = false;
		boolean sameObject = false;
		for (Node q : relatedTo(property)) {
			subjectObject |= chained.contains(q) || inverses.contains(q) || restrictions.values().stream().anyMatch(parts -> q.equals(parts[0]) && parts[1] != null)
				|| ranges.getOrDefault(q, Set.of()).stream().anyMatch(c -> !c.isURI() || !TOP_CLASSES.contains(c.getURI()));
			sameObject |= inverseFunctional.contains(q) || domains.getOrDefault(q, Set.of()).stream().anyMatch(enumerations::containsKey);
		}
		return new boolean[] { subjectObject, sameObject };
	}

	/** The properties that may give an identity: functional, inverse functional, with a cardinality, or with an enumeration for range or domain. */
	Set<Node> identityProperties() {
		Set<Node> properties = new HashSet<>(functional);
		properties.addAll(inverseFunctional);
		restrictions.forEach((restriction, parts) -> {
			if (parts[2] != null && parts[0] != null) {
				properties.add(parts[0]);
			}
		});
		ranges.forEach((property, classes) -> {
			if (classes.stream().anyMatch(enumerations::containsKey)) {
				properties.add(property);
			}
		});
		domains.forEach((property, classes) -> {
			if (classes.stream().anyMatch(enumerations::containsKey)) {
				properties.add(property);
			}
		});
		return properties;
	}

	/** Whether a property gives an identity to the objects of the statements that have a subject: functional, with a cardinality, or with an enumeration for range. */
	boolean forward(Node property) {
		return functional.contains(property) || restrictions.values().stream().anyMatch(parts -> property.equals(parts[0]) && parts[2] != null)
			|| ranges.getOrDefault(property, Set.of()).stream().anyMatch(enumerations::containsKey);
	}

	/** Whether a property gives an identity to the subjects of the statements that have an object: inverse functional, or with an enumeration for domain. */
	boolean backward(Node property) {
		return inverseFunctional.contains(property) || domains.getOrDefault(property, Set.of()).stream().anyMatch(enumerations::containsKey);
	}

	/** Whether a property, or one tied to it, has the class for range. */
	private boolean hasRange(Node property, Node cls) {
		return relatedTo(property).stream().anyMatch(q -> ranges.getOrDefault(q, Set.of()).contains(cls));
	}

	/** The properties tied to a property: itself and the ones it is a sub-property, an equivalent or an inverse of, and so on. */
	Set<Node> relatedTo(Node property) {
		Set<Node> group = new HashSet<>();
		List<Node> work = new ArrayList<>(List.of(property));
		while (!work.isEmpty()) {
			Node next = work.remove(work.size() - 1);
			if (group.add(next)) {
				work.addAll(related.getOrDefault(next, Set.of()));
			}
		}
		return group;
	}
}
