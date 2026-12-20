/*
 * SPDX-License-Identifier: MIT
 * Profile.java - inference/validation profiles of the acceptance battery.
 */
package org.w3id.conjectures.batteria;

import java.util.ArrayList;

import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;

/**
 * The five profiles of the plan. SR and SO add SHACL validation: {@code Profile} only selects the inference part
 * (RDFS, OWL); the cases that validate configure their shapes with {@link Harness#withShapes}.
 */
public enum Profile {
	/** No domain inference. */
	I0("no domain inference (Jena FBRuleReasoner with an empty rule set)"),
	/** RDFS inference. */
	IR("Jena RDFS reasoner"),
	/** OWL inference with the Jena OWL FB reasoner (the one used by the legacy tests). */
	IO("Jena OWL FB reasoner (ReasonerRegistry.getOWLReasoner)"),
	/** RDFS inference plus SHACL on the declared comparison graph. */
	SR("Jena RDFS reasoner + SHACL (shapes configured by the case)"),
	/** OWL inference plus SHACL on the declared comparison graph. */
	SO("Jena OWL FB reasoner + SHACL (shapes configured by the case)");

	/** Human-readable backend description, recorded in every case log. */
	private final String description;

	/**
	 * Creates a profile.
	 *
	 * @param description the backend description recorded in the case log
	 */
	Profile(String description) {
		this.description = description;
	}

	/**
	 * Backend description recorded in the case log.
	 *
	 * @return the resulting text
	 */
	public String description() {
		return description;
	}

	/**
	 * A fresh reasoner instance for a new dataset.
	 *
	 * @return the result
	 */
	public Reasoner newReasoner() {
		return switch (this) {
			case I0 -> new FBRuleReasoner(new ArrayList<>());
			case IR, SR -> ReasonerRegistry.getRDFSReasoner();
			case IO, SO -> ReasonerRegistry.getOWLReasoner();
		};
	}
}
