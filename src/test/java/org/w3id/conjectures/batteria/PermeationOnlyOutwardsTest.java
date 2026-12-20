/*
 * SPDX-License-Identifier: MIT
 * PermeationOnlyOutwardsTest.java - the permeation of an epistemic world goes only from inside to outside (decision of the user).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * "The permeation of an epistemic world is only from the inside to the outside. What Alice knows does not permeate into what Bruce knows".
 * The chain is the reality, Alice's knowledge, Bruce's knowledge inside it, Carla's knowledge inside that. What a world holds goes up to the worlds that contain it, with
 * what they derive from it; nothing goes down: neither the statements of the container, nor those of the reality, nor what is derived from them. Every container declares
 * a subclass rule on the classes of the world below (the Pet of the reality, the Songbird of Alice, the Bird of Bruce), so that a deduction that used the content of the
 * container would show in the nested world. Plain tests through SPARQL on the public interface, with the RDFS and the OWL profiles.
 */
class PermeationOnlyOutwardsTest {
	private static final String DATA = """
		:knows a dec:epistemicPredicate .
		:Sun a :Star . :Star rdfs:subClassOf :Body . :Canary rdfs:subClassOf :Pet . :Dog rdfs:subClassOf :Pet .
		:Alice :knows :aliceK .
		:aliceK { :Bruce :knows :bruceK . :Polly a :Parrot . :Parrot rdfs:subClassOf :Bird . :Canary rdfs:subClassOf :Songbird . :Dog rdfs:subClassOf :Mammal . }
		:bruceK { :Carla :knows :carlaK . :Tweety a :Canary . :Canary rdfs:subClassOf :Bird . }
		:carlaK { :Rex a :Dog . :Dog rdfs:subClassOf :Animal . }
		""";

	/** The worlds as the reality reaches them: following the citations, so that each one is the occurrence nested in the one before (its counterpart when it differs). */
	private static final String ALICE = ":Alice :knows ?a . GRAPH ?a";
	private static final String BRUCE = ":Alice :knows ?a . GRAPH ?a { :Bruce :knows ?b } GRAPH ?b";
	private static final String CARLA = ":Alice :knows ?a . GRAPH ?a { :Bruce :knows ?b } GRAPH ?b { :Carla :knows ?c } GRAPH ?c";

	private static void in(Harness h, String path, String triple, boolean present) {
		assertEquals(present, h.askRoot(path + " { " + triple + " }"), (present ? "expected in " : "forbidden in ") + path + ": " + triple);
	}

	/** What stays where it is declared, or goes up, and what each world must not hold. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void contentGoesUpAndNeverDown(Profile profile) {
		Harness h = Harness.fresh(profile).load(DATA);
		List<Executable> checks = new ArrayList<>();
		// up: the content of Carla is in Bruce, in Alice and in the reality, with what each of them derives from it
		for (String triple : new String[] { ":Rex a :Dog", ":Rex a :Animal" }) {
			checks.add(() -> in(h, BRUCE, triple, true));
			checks.add(() -> in(h, ALICE, triple, true));
			checks.add(() -> h.expectRoot(triple, true));
		}
		// up: the content of Bruce is in Alice and in the reality, and Alice's rule works on it there
		for (String triple : new String[] { ":Tweety a :Canary", ":Tweety a :Bird", ":Tweety a :Songbird" }) {
			checks.add(() -> in(h, ALICE, triple, true));
			checks.add(() -> h.expectRoot(triple, true));
		}
		checks.add(() -> h.expectRoot(":Tweety a :Pet", true));
		checks.add(() -> h.expectRoot(":Rex a :Pet", true));
		checks.add(() -> h.expectRoot(":Polly a :Bird", true));
		// not down, to Bruce: what Alice knows, what the reality holds, and what they would derive on Bruce's own content
		for (String triple : new String[] { ":Polly a :Parrot", ":Polly a :Bird", ":Parrot rdfs:subClassOf :Bird", ":Canary rdfs:subClassOf :Songbird", ":Tweety a :Songbird",
			":Dog rdfs:subClassOf :Mammal", ":Rex a :Mammal", ":Sun a :Star", ":Sun a :Body", ":Star rdfs:subClassOf :Body", ":Canary rdfs:subClassOf :Pet", ":Tweety a :Pet", ":Rex a :Pet" }) {
			checks.add(() -> in(h, BRUCE, triple, false));
		}
		// not down, to Carla: what Bruce knows and what Alice and the reality hold, over a chain of three knowledges
		for (String triple : new String[] { ":Tweety a :Canary", ":Tweety a :Bird", ":Canary rdfs:subClassOf :Bird", ":Polly a :Parrot", ":Polly a :Bird", ":Canary rdfs:subClassOf :Songbird",
			":Dog rdfs:subClassOf :Mammal", ":Rex a :Mammal", ":Sun a :Star", ":Sun a :Body", ":Dog rdfs:subClassOf :Pet", ":Rex a :Pet" }) {
			checks.add(() -> in(h, CARLA, triple, false));
		}
		assertAll(checks);
	}
}
