/*
 * SPDX-License-Identifier: MIT
 * WitnessMergeRulesTest.java - the shape of the bodies of the rules of OWL Full that the proof of docs/paper/progetto-unione-testimoni.md relies on.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Node;
import org.apache.jena.reasoner.TriplePattern;
import org.apache.jena.reasoner.rulesys.ClauseEntry;
import org.junit.jupiter.api.Test;

/**
 * The proof of the merge needs one fact about the rules: in the body of every rule, any two atoms about the individuals share an individual variable, with the exception of the rules that join the
 * individuals by their classes (the disjointness). The test reads the rules of the backend, flattened as {@link SliceRules#shapes} gives them, and lists the rules that do not have the property; the list is
 * asserted, so that a change of the rules of Jena is noticed.
 */
class WitnessMergeRulesTest {
	private static final String RDF = DecUtils.RDF_NS;
	private static final String RDFS = DecUtils.RDFS_NS;
	private static final String OWL = DecUtils.OWL_NS;

	private static boolean vocabulary(String uri) {
		return uri.startsWith(RDF) || uri.startsWith(RDFS) || uri.startsWith(OWL) || uri.startsWith("urn:x-hp-jena:rubrik/");
	}

	/** An atom about the individuals: not a statement of the schema (a predicate of the vocabularies other than identities, or a typing with a class of the vocabularies other than the top classes). */
	private static boolean ofIndividuals(TriplePattern t) {
		Node p = t.getPredicate();
		if (!p.isURI()) {
			return true;
		}
		String uri = p.getURI();
		if (uri.equals(OWL + "sameAs") || uri.equals(OWL + "differentFrom")) {
			return true;
		}
		if (uri.equals(RDF + "type")) {
			Node o = t.getObject();
			if (!o.isURI()) {
				return true;
			}
			return !vocabulary(o.getURI()) || o.getURI().equals(OWL + "Thing") || o.getURI().equals(RDFS + "Resource") || o.getURI().equals(RDFS + "Literal");
		}
		return !vocabulary(uri) || uri.equals(RDFS + "label") || uri.equals(RDFS + "comment") || uri.equals(RDFS + "seeAlso");
	}

	private static Set<String> individuals(TriplePattern t) {
		Set<String> vars = new HashSet<>();
		if (t.getSubject().isVariable()) {
			vars.add(t.getSubject().toString());
		}
		boolean type = t.getPredicate().isURI() && t.getPredicate().getURI().equals(RDF + "type");
		if (!type && t.getObject().isVariable()) {
			vars.add(t.getObject().toString());
		}
		return vars;
	}

	static List<String> atomsThatDoNotShare() {
		TreeSet<String> out = new TreeSet<>();
		for (SliceRules.Shape shape : SliceRules.shapes(WitnessMergeKit.full())) {
			List<TriplePattern> atoms = new ArrayList<>();
			for (ClauseEntry clause : shape.body()) {
				if (clause instanceof TriplePattern t && ofIndividuals(t) && !SliceRules.isValidationFlag(t)) {
					atoms.add(t);
				}
			}
			for (int i = 0; i < atoms.size(); i++) {
				for (int j = i + 1; j < atoms.size(); j++) {
					Set<String> a = individuals(atoms.get(i));
					Set<String> b = individuals(atoms.get(j));
					if (java.util.Collections.disjoint(a, b)) {
						out.add(shape.name() + ": " + atoms.get(i) + " / " + atoms.get(j));
					}
				}
			}
		}
		return new ArrayList<>(out);
	}

	@Test
	void everyPairOfAtomsAboutIndividualsSharesAVariableButTheOnesOfTheDisjointClassesAndOfMaxCardinality() {
		List<String> found = atomsThatDoNotShare();
		found.forEach(line -> System.out.println("RULES-NOSHARE " + line));
		TreeSet<String> rules = new TreeSet<>();
		found.forEach(line -> rules.add(line.substring(0, line.indexOf(':'))));
		// distinct1: the classes join the atoms (the channel Need/Typ); validationMax1I: the chain (X P V), (X P U) joins them (the extension of the taint to the properties with a maximum)
		assertEquals(Set.of("distinct1", "validationMax1I"), rules, "the rules whose atoms about individuals do not all share a variable: " + found);
	}
}
