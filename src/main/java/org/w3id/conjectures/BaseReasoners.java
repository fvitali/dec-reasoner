/*
 * SPDX-License-Identifier: MIT
 * BaseReasoners.java - the base reasoners dec admits, and how one is created from its URI.
 */
package org.w3id.conjectures;

import java.util.List;

import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.Rule;

/**
 * The base reasoners dec admits: RDFS, OWL Micro, Mini and Full, and the Jena rules. One check
 * serves the two places that choose a reasoner: the configuration ({@code dec:baseReasoner} of the dataset, read when it
 * opens) and the data ({@code [] dec:baseReasoner <uri>} in the default graph, read at every evaluation), so a value is
 * accepted or refused in the same way in both.
 *
 * <p>State: none (constants and static functions). Used by {@link DecDatasetAssembler} and {@link DecDataset}.
 */
final class BaseReasoners {
	/** The Jena generic rule reasoner: the only admitted one that needs a rule set ({@code dec:rulesFile}). */
	static final String RULES_REASONER = GenericRuleReasonerFactory.URI;
	/** The reasoners dec admits as {@code dec:baseReasoner}. */
	static final List<String> ADMITTED = List.of(RDFSRuleReasonerFactory.URI,
		OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI, RULES_REASONER);

	/** Not instantiable: the class only holds constants and static functions. */
	private BaseReasoners() {
	}

	/**
	 * Creates the base reasoner: OWL Mini when no URI is given, else the one the URI names. The URI must be one of the
	 * admitted; the generic rule reasoner takes its rules from the rules file (a path or URL of a Jena rules file), which
	 * is required for it.
	 *
	 * @param reasonerURI the URI of the reasoner, or null for the default (OWL Mini)
	 * @param rulesFile the rules file, or null when there is none
	 * @param refuseUnusedRules whether a rules file given to a reasoner that does not use rules is an error (the
	 *        configuration says so; the data do not, because they may choose another reasoner than the configured one)
	 * @return the reasoner
	 * @throws IllegalArgumentException if the URI is not admitted or cannot be created, the rules are missing, unreadable,
	 *         invalid or none, or (when asked) a rules file is given to a reasoner that does not use rules
	 */
	static Reasoner create(String reasonerURI, String rulesFile, boolean refuseUnusedRules) {
		if (reasonerURI == null) {
			if (rulesFile != null && refuseUnusedRules) {
				throw new IllegalArgumentException("dec:rulesFile needs dec:baseReasoner " + RULES_REASONER);
			}
			return ReasonerRegistry.getOWLMiniReasoner();
		}
		check(reasonerURI);
		if (!reasonerURI.equals(RULES_REASONER)) {
			if (rulesFile != null && refuseUnusedRules) {
				throw new IllegalArgumentException("dec:rulesFile is for dec:baseReasoner " + RULES_REASONER + ", not for " + reasonerURI);
			}
			try {
				return ReasonerRegistry.theRegistry().create(reasonerURI, null);
			} catch (RuntimeException e) {
				throw new IllegalArgumentException("dec:baseReasoner " + reasonerURI + " cannot be created: " + e.getMessage(), e);
			}
		}
		if (rulesFile == null) {
			throw new IllegalArgumentException("dec:baseReasoner " + RULES_REASONER + " needs dec:rulesFile, the path or URL of a Jena rules file");
		}
		try {
			List<Rule> rules = Rule.rulesFromURL(rulesFile);
			if (rules.isEmpty()) {
				throw new IllegalArgumentException("the file holds no rule");
			}
			return new GenericRuleReasoner(rules);
		} catch (RuntimeException e) {
			throw new IllegalArgumentException("dec:rulesFile " + rulesFile + " cannot be read as Jena rules: " + e.getMessage(), e);
		}
	}

	/**
	 * Checks that a URI is one of the admitted base reasoners, without creating it.
	 *
	 * @param reasonerURI the URI of the reasoner
	 * @throws IllegalArgumentException if it is not admitted
	 */
	static void check(String reasonerURI) {
		if (!ADMITTED.contains(reasonerURI)) {
			throw new IllegalArgumentException("dec:baseReasoner " + reasonerURI + " is not admitted; the admitted ones are " + ADMITTED);
		}
	}
}
