/*
 * SPDX-License-Identifier: MIT
 * IgnoredAxioms.java - the axioms of the schema that would give the nature of a world or of a predicate indirectly: no effect, and a warning in the report.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_NS;
import static org.w3id.conjectures.DecUtils.OWL_RANGE;
import static org.w3id.conjectures.DecUtils.RDFS_NS;
import static org.w3id.conjectures.DecUtils.RDFS_RANGE;

import java.util.Collection;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * The rule of the nature of worlds and predicates: the nature of a world and of a predicate is read only from the
 * explicit declarations, {@code rdf:type} with a class of the DEC vocabulary ({@code :W a dec:delusionalWorld}, {@code :p a dec:doxasticPredicate},
 * {@code :p a dec:delusionalReversePredicate} and the others). An axiom that would give it indirectly has no effect: a domain or a range with a DEC class of
 * worlds or predicates ({@code :p rdfs:range dec:delusionalWorld}, also written {@code owl:range}), a sub-class, sub-property, equivalence or inverse towards such a class
 * ({@code :Hoax rdfs:subClassOf dec:delusionalWorld}, {@code :MyPred owl:equivalentClass dec:epistemicPredicate}). The same for every base reasoner, and the base reasoner does
 * no step for it: such an axiom is kept apart as a statement with a DEC term of the reality is ({@link Permeation#isKeptApart}), it stays in the answers as written
 * and neither it nor what it would derive reaches the inference (a statement of a term about itself, which the backend adds to the answers, is not one); the report {@code dec:validationReport} has a warning that names it ({@link #report}).
 *
 * <p>State: none (static functions).
 */
final class IgnoredAxioms {
	private static final Set<Node> TOWARDS = Set.of(RDFS_RANGE, OWL_RANGE, NodeFactory.createURI(RDFS_NS + "domain"), NodeFactory.createURI(RDFS_NS + "subClassOf"),
		NodeFactory.createURI(RDFS_NS + "subPropertyOf"), NodeFactory.createURI(OWL_NS + "equivalentClass"), NodeFactory.createURI(OWL_NS + "equivalentProperty"),
		NodeFactory.createURI(OWL_NS + "inverseOf"));
	/** The axioms that say the same both ways: the DEC class can be at either end. */
	private static final Set<Node> BOTH_WAYS = Set.of(NodeFactory.createURI(OWL_NS + "equivalentClass"), NodeFactory.createURI(OWL_NS + "equivalentProperty"),
		NodeFactory.createURI(OWL_NS + "inverseOf"));

	private IgnoredAxioms() {
	}

	/**
	 * Whether a statement is an axiom that would give the nature of a world or of a predicate indirectly, and has no effect.
	 *
	 * @param t any statement
	 * @return true for a domain, range, sub-class, sub-property, equivalence or inverse towards a DEC class of worlds or predicates
	 */
	static boolean isIgnored(Triple t) {
		// a statement of a class about itself (the sub-class of itself that RDFS derives) is what the backend adds to the answers, not an axiom
		if (!TOWARDS.contains(t.getPredicate()) || t.getSubject().equals(t.getObject())) {
			return false;
		}
		return isNature(t.getObject()) || BOTH_WAYS.contains(t.getPredicate()) && isNature(t.getSubject());
	}

	/** The DEC classes that give a nature: the world types, the delusional qualification and the classes of predicates, direct and reverse. */
	private static boolean isNature(Node node) {
		if (!node.isURI()) {
			return false;
		}
		String uri = node.getURI();
		return DecUtils.DECtypes.containsKey(uri) || DecUtils.DECpredicateTypes.containsKey(uri) || DecUtils.DECReversePredicateTypes.containsKey(uri)
			|| uri.equals(DecUtils.delusionalWorld);
	}

	/**
	 * Writes into the report a warning for every axiom of this kind that the data write, about the world that writes it: {@code dec:reality}, or the name of the default
	 * graph when it is not epistemic, for the default graph, the name of the graph for a named one. A warning qualifies nobody and changes no answer.
	 *
	 * @param root the default graph
	 * @param worlds the worlds of the root level, whose declared content is read
	 * @param report receives the warnings
	 */
	static void report(DecWorld root, Collection<DecWorld> worlds, ValidationReport report) {
		warn(root.declared(), root.origins(), report);
		for (DecWorld world : worlds) {
			if (world.kind() == DecWorld.Kind.NAMED && world.declared() != null) {
				warn(world.declared(), world.origins(), report);
			}
		}
	}

	private static void warn(Graph declared, Collection<Node> names, ValidationReport report) {
		for (Node predicate : TOWARDS) {
			declared.find(Node.ANY, predicate, Node.ANY).filterKeep(IgnoredAxioms::isIgnored).forEachRemaining(t -> {
				String message = "The axiom " + DecUtils.replacePrefixes(t.getSubject() + " " + t.getPredicate() + " " + t.getObject())
					+ " is ignored: the nature of worlds and predicates is read only from explicit rdf:type statements with a class of the dec: vocabulary";
				names.forEach(name -> report.add(new ValidationReport.Diagnosis(name, null, ValidationReport.IGNORED_AXIOM, message, t.getSubject().isBlank() ? null : t.getSubject(), t.getPredicate(), false)));
			});
		}
	}
}
