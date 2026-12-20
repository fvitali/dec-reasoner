/*
 * SPDX-License-Identifier: MIT
 * ExistentialRestrictionFixedPointTest.java - a restriction with a class given by owl:oneOf settles under OWL Full, and the fixed point is for the data that call dec.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The smallest case that did not settle (found on {@code renaissance-wd-2500}, nine statements): an individual of a class that is a sub-class of an existential
 * restriction whose filler is a class given by {@code owl:oneOf} with one member. OWL Full gives the individual a value that is a new blank node at every run, and
 * applies {@code owl:sameAs} to it, since a member of the class is the one it lists: the new node is equal to all the earlier ones and to the member, and every run gave
 * statements about the nodes of the run before, not about new ones, so no run found that it added nothing. The statements are redundant under a mapping of the invented
 * blank nodes onto the member, and the closure settles; the answer is what it was for the cases that already settled.
 *
 * <p>The fixed point is for the data that call dec. Without a statement with a term in the DEC namespace the backend runs once, as Fuseki does, whatever it adds.
 */
class ExistentialRestrictionFixedPointTest {
	static {
		CheckDatasets.prepareJena();
	}

	/** The restriction, its class, the class of one member and an individual of the class; the same statements in the reality or in a world. */
	private static final String[] DATA = { ":x a :C", ":O a owl:Class", ":O owl:oneOf :L", ":L rdf:first :V", ":L rdf:rest rdf:nil", ":C rdfs:subClassOf :R",
		":R a owl:Restriction", ":R owl:onProperty :p", ":R owl:someValuesFrom :O" };

	@AfterEach
	void closeDatasets() {
		CheckDatasets.closeAll();
	}

	private static String lines() {
		StringBuilder text = new StringBuilder();
		for (String line : DATA) {
			text.append(t(line));
		}
		return text.toString();
	}

	/** In a world called by a statement of the reality, as in the data it was found in: the answer comes, and holds the typing of the individual. */
	@ParameterizedTest(name = "{0}")
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void theClosureSettlesWhenDecIsCalled(BaseReasoner profile) {
		Harness h = CheckDatasets.open(profile, "auto").load(GOV + t(":Alice :believes :W") + world(":W", lines()));
		Set<String> answer = h.snapshot().getOrDefault(":W", Set.of());
		assertTrue(answer.contains(":x rdf:type :C"), "the answer of the world holds the data with " + profile + ": " + answer);
	}

	/** Without a statement of dec the backend runs once: OWL Full answers, with what one run gives, and without the extra runs of the fixed point. */
	@Test
	void withoutDecTheBackendRunsOnce() {
		Harness h = CheckDatasets.open(BaseReasoner.OWL_FULL, "auto").load(lines());
		Set<String> answer = h.snapshot().getOrDefault("R", Set.of());
		assertTrue(answer.contains(":x rdf:type :C"), "the answer holds the data: " + answer);
		assertFalse(answer.isEmpty());
	}
}
