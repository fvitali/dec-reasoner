/*
 * SPDX-License-Identifier: MIT
 * DefaultGraphTypeTest.java - the type of the default graph: epistemic (default), doxastic or verbatim.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.DecDataset;

/**
 * The parameter {@code dec:defaultGraphType}: the default graph is an epistemic world, the
 * default, so it is part of dec:reality and receives the epistemic worlds; or a doxastic world (it receives shared worlds,
 * infers locally and gives nothing); or a verbatim world (it only holds what was asserted). With the last two dec:reality
 * is the union of the epistemic worlds alone, never shown as a graph: the conjectural worlds receive it and the
 * disagreements are with it. Plain tests through SPARQL on the public interface.
 */
class DefaultGraphTypeTest {
	private static final String DATA = """
		:knows a dec:epistemicPredicate . :supposes a dec:conjecturalPredicate .
		:Cane rdfs:subClassOf :Animale . :x a :Cane . :a :p :b .
		:Alice :knows :E . :Bob :supposes :C . :S a dec:sharedWorld .
		GRAPH :E { :e :p :v } GRAPH :C { :c :p :v } GRAPH :S { :s :p :v }
		""";

	private static DecDataset dataset(Profile profile, String type, String data) {
		DecDataset d = new DecDataset(null, false, false, 60000, profile.newReasoner(), "0", type);
		UpdateExec.dataset(d).update(UpdateFactory.create(Harness.PREFIXES + "INSERT DATA {\n" + data + "}")).execute();
		return d;
	}

	private static boolean ask(DecDataset d, String pattern) {
		try (QueryExecution qx = QueryExecutionFactory.create(QueryFactory.create(Harness.PREFIXES + "ASK { " + pattern + " }"), DatasetFactory.wrap(d))) {
			return qx.execAsk();
		}
	}

	/** Epistemic, the default: the default graph is dec:reality, so it holds the epistemic and shared worlds, and the conjectures receive it. */
	@Test
	void epistemic_defaultGraphIsTheReality() {
		DecDataset d = dataset(Profile.IR, "epistemic", DATA);
		assertEquals("epistemic", d.getDefaultGraphType());
		assertTrue(ask(d, ":e :p :v"), "the epistemic world is in the default graph");
		assertTrue(ask(d, ":s :p :v"), "the shared world is in the default graph");
		assertTrue(ask(d, ":x a :Animale"), "the default graph infers");
		assertTrue(ask(d, "GRAPH :C { :a :p :b . :e :p :v }"), "the conjecture receives the default graph");
	}

	/** Doxastic: the default graph receives shared, infers locally and gives nothing; the conjectures receive the epistemic worlds only. */
	@Test
	void doxastic_defaultGraphIsABelief() {
		DecDataset d = dataset(Profile.IR, "doxastic", DATA);
		assertFalse(ask(d, ":e :p :v"), "the epistemic world is not in the default graph");
		assertTrue(ask(d, ":s :p :v"), "the default graph receives the shared world");
		assertTrue(ask(d, ":x a :Animale"), "the default graph infers locally");
		assertTrue(ask(d, ":a :p :b"), "and keeps what was asserted");
		assertTrue(ask(d, "GRAPH :C { :e :p :v . :s :p :v }"), "the conjecture receives dec:reality, the union of the epistemic worlds, and shared");
		assertFalse(ask(d, "GRAPH :C { :a :p :b }"), "the default graph gives nothing to the conjecture");
		assertFalse(ask(d, "GRAPH :C { :x a :Animale }"), "nor its inferences");
		assertFalse(ask(d, "GRAPH ?g { ?s ?p ?o } FILTER (STR(?g) = 'http://w3id.org/conjectures/reality')"), "dec:reality is not a graph");
	}

	/** Verbatim: the default graph holds what was asserted, with no inference and no shared world. */
	@Test
	void verbatim_defaultGraphHoldsOnlyWhatWasAsserted() {
		DecDataset d = dataset(Profile.IR, "verbatim", DATA);
		assertTrue(ask(d, ":x a :Cane . :a :p :b"), "what was asserted is there");
		assertFalse(ask(d, ":x a :Animale"), "no inference");
		assertFalse(ask(d, ":s :p :v"), "not even shared worlds");
		assertFalse(ask(d, ":e :p :v"), "nor the epistemic worlds");
		assertTrue(ask(d, "GRAPH :C { :e :p :v }"), "the conjecture receives the union of the epistemic worlds");
		assertFalse(ask(d, "GRAPH :C { :a :p :b }"), "but not the default graph");
	}

	private static final String DISAGREEMENT = """
		:believes a dec:doxasticPredicate . :knows a dec:epistemicPredicate .
		[] dec:checkInconsistencies true .
		:Alice :believes :G . :Bob :knows :E .
		GRAPH :G { :i a :B }
		""";

	/** The disagreement is with dec:reality: the union of the epistemic worlds when the default graph is not epistemic. */
	@Test
	void disagreements_areWithTheUnionOfTheEpistemicWorlds() {
		String axiomsInEpistemic = ":E_ignored :q :r . GRAPH :E { :A owl:disjointWith :B . :i a :A }";
		String axiomsInDefault = ":A owl:disjointWith :B . :i a :A . GRAPH :E { :e :p :v }";
		for (String type : new String[] { "doxastic", "verbatim" }) {
			DecDataset inEpistemic = dataset(Profile.IO, type, DISAGREEMENT + axiomsInEpistemic);
			assertTrue(ask(inEpistemic, ":G dec:disagreesWith dec:reality . :G a dec:delusionalWorld"), type + ": the world disagrees with the epistemic worlds");
			assertFalse(ask(inEpistemic, "dec:reality dec:disagreesWith ?x"), "dec:reality is only an object");
			DecDataset inDefault = dataset(Profile.IO, type, DISAGREEMENT + axiomsInDefault);
			assertFalse(ask(inDefault, ":G dec:disagreesWith dec:reality"), type + ": the default graph is not part of dec:reality");
		}
		DecDataset epistemic = dataset(Profile.IO, "epistemic", DISAGREEMENT + axiomsInDefault);
		assertTrue(ask(epistemic, ":G dec:disagreesWith dec:reality"), "epistemic default: the default graph is part of dec:reality");
	}

	/** A default graph that is not epistemic is a world of its own type for the controls: a doxastic one can disagree with dec:reality and be delusional, a verbatim one is not considered. */
	@Test
	void disagreements_theDefaultGraphIsAWorldLikeAnyOther() {
		String epistemicAxioms = ":knows a dec:epistemicPredicate . [] dec:checkInconsistencies true . :Bob :knows :E . GRAPH :E { :A owl:disjointWith :B . :i a :A } :i a :B .";
		DecDataset d = dataset(Profile.IO, "doxastic", epistemicAxioms);
		assertTrue(ask(d, "dec:defaultGraph dec:disagreesWith dec:reality . dec:defaultGraph a dec:delusionalWorld"),
			"the default graph disagrees with the union of the epistemic worlds and is delusional");
		assertFalse(ask(d, "dec:reality dec:disagreesWith ?x"), "dec:reality is only an object");
		// a verbatim default graph asserts nothing: no control considers it, so it disagrees with no one and is never delusional (D2)
		DecDataset verbatim = dataset(Profile.IO, "verbatim", epistemicAxioms);
		assertFalse(ask(verbatim, "dec:defaultGraph dec:disagreesWith ?x"));
		assertFalse(ask(verbatim, "dec:defaultGraph a dec:delusionalWorld"));
		DecDataset agreeing = dataset(Profile.IO, "doxastic", ":knows a dec:epistemicPredicate . [] dec:checkInconsistencies true . :Bob :knows :E . GRAPH :E { :e :p :v } :i a :B .");
		assertFalse(ask(agreeing, "dec:defaultGraph dec:disagreesWith dec:reality"), "no disagreement without a contradiction");
		DecDataset epistemic = dataset(Profile.IO, "epistemic", epistemicAxioms);
		assertFalse(ask(epistemic, "dec:defaultGraph dec:disagreesWith ?x"), "an epistemic default graph is dec:reality itself, not a world to compare");
	}

	/** The parameter takes the three values and nothing else. */
	@Test
	void unknownTypesAreRejected() {
		for (String type : new String[] { "conjectural", "shared", "reality", "nirvana", "x" }) {
			IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
				() -> new DecDataset(null, false, false, 60000, Profile.I0.newReasoner(), "0", type));
			assertTrue(e.getMessage().contains("dec:defaultGraphType"), e.getMessage());
		}
	}
}
