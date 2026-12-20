/*
 * SPDX-License-Identifier: MIT
 * PairCutTest.java - the comparisons that no rule can join are not made, and the ones that can be joined are.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Supplier;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;

/**
 * Counts what {@link PairCut} does on small datasets: worlds that mention the same hub, with and without a schema that makes the hub carry a clash. The comparison of the answers
 * with and without the cut, for every reasoner, is {@code PairCutDifferentialTest}; here the cut is shown to happen where it may and not to happen where it may not.
 */
class PairCutTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n"
		+ "PREFIX owl: <http://www.w3.org/2002/07/owl#>\nPREFIX xsd: <http://www.w3.org/2001/XMLSchema#>\n";
	private static final String SCHEMA = ":Bird owl:disjointWith :Fish . :born a owl:FunctionalProperty . :Vinci owl:differentFrom :Florence . :creatorOf a owl:InverseFunctionalProperty .";

	private record Outcome(int toUnite, int cut, int unionRuns, boolean disagree) {
	}

	/** Worlds, each with its triples, believed by one person each; the shared world {@code :sh} holds the schema; the global control is asked for. */
	private static String dataset(String... worlds) {
		StringBuilder data = new StringBuilder(PREFIXES).append("INSERT DATA {\n:believes a dec:doxasticPredicate . [] dec:checkInconsistencies true . :sh a dec:sharedWorld .\n")
			.append("GRAPH :sh { ").append(SCHEMA).append(" }\n");
		for (int i = 0; i < worlds.length; i++) {
			data.append(":P").append(i + 1).append(" :believes :W").append(i + 1).append(" .\n");
			data.append("GRAPH :W").append(i + 1).append(" { ").append(worlds[i]).append(" }\n");
		}
		return data.append("}").toString();
	}

	private static Outcome run(Supplier<Reasoner> backend, String data) {
		DecDataset dataset = new DecDataset(null, false, false, 60000, backend.get(), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create(data)).execute();
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try (QueryExecution ask = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + "ASK { ?a dec:disagreesWith ?b }"), DatasetFactory.wrap(dataset))) {
				boolean disagree = ask.execAsk();
				EvaluationStats stats = dataset.evaluation().stats();
				return new Outcome(stats.pairsToUnite(), stats.pairsCut(), stats.unionRuns(), disagree);
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
		}
	}

	private static Outcome run(String data) {
		return run(ReasonerRegistry::getOWLReasoner, data);
	}

	/** Eight worlds that cite the same artist and a functional property used on different works: nothing joins them, so no pair is asked of the backend. */
	@Test
	void aHubThatManyWorldsMentionTiesNothing() {
		String[] worlds = new String[8];
		for (int i = 0; i < worlds.length; i++) {
			worlds[i] = ":Work" + i + " :by :Leo . :Work" + i + " :born :Town" + i + " . :Work" + i + " a :Bird . :Leo :likes :Art .";
		}
		Outcome outcome = run(dataset(worlds));
		assertTrue(outcome.toUnite() > 0, "the pairs reach the question");
		assertEquals(outcome.toUnite(), outcome.cut(), "every pair is cut");
		assertEquals(0, outcome.unionRuns(), "the backend is not asked about any union");
		assertFalse(outcome.disagree());
	}

	/** The same hub with two disjoint classes in two worlds: that pair is asked, the others are cut, and the disagreement is found. */
	@Test
	void aHubThatCarriesAClashTiesTheTwoWorldsThatHoldIt() {
		Outcome outcome = run(dataset(":Leo a :Bird .", ":Leo a :Fish .", ":Work :by :Leo .", ":Work2 :by :Leo ."));
		assertTrue(outcome.disagree(), "the two worlds that give two disjoint classes to the hub disagree");
		assertTrue(outcome.cut() > 0 && outcome.cut() < outcome.toUnite(), "some pairs are cut and the pair of the clash is not: " + outcome);
		assertTrue(outcome.unionRuns() >= 1);
	}

	/** Two values of a functional property for a subject that two worlds share, and an identity that the shared difference denies. */
	@Test
	void twoValuesOfAFunctionalPropertyAreAskedAbout() {
		Outcome outcome = run(dataset(":Leo :born :Vinci .", ":Leo :born :Florence .", ":Leo :likes :Art ."));
		assertTrue(outcome.disagree());
		assertTrue(outcome.cut() < outcome.toUnite());
	}

	/** The hub as the object of a property that is not inverse functional ties nothing; as the object of one that is, it ties. */
	@Test
	void theHubAsAnObjectTiesOnlyThroughAnInverseFunctionalProperty() {
		Outcome plain = run(dataset(":A :born :Leo .", ":B :born :Leo ."));
		assertEquals(plain.toUnite(), plain.cut());
		Outcome inverse = run(dataset(":A :creatorOf :Leo .", ":B :creatorOf :Leo ."));
		assertTrue(inverse.cut() < inverse.toUnite(), "two subjects of an inverse functional property are asked about: " + inverse);
	}

	/** A schema statement of one world about a property that another world uses: the datatype of a range. */
	@Test
	void aRangeOfOneWorldAndTheValuesOfAnotherTie() {
		Outcome outcome = run(dataset(":year rdfs:range xsd:integer .", ":Mona :year \"unknown\" ."));
		assertTrue(outcome.disagree());
		assertTrue(outcome.cut() < outcome.toUnite(), "the pair of the two worlds is asked about: " + outcome);
	}

	/** The system property turns the cut off: every pair is asked about. */
	@Test
	void theSwitchTurnsTheCutOff() {
		String[] worlds = { ":A :by :Leo .", ":B :by :Leo .", ":C :by :Leo ." };
		String before = System.getProperty(PairCut.PROPERTY);
		System.setProperty(PairCut.PROPERTY, "true");
		try {
			Outcome off = run(dataset(worlds));
			assertEquals(0, off.cut());
			assertTrue(off.unionRuns() > 0);
		} finally {
			if (before == null) {
				System.clearProperty(PairCut.PROPERTY);
			} else {
				System.setProperty(PairCut.PROPERTY, before);
			}
		}
	}

	/** The shortcuts turned off turn the cut off too. */
	@Test
	void withoutTheShortcutsThereIsNoCut() {
		String before = System.getProperty(OwlControl.PROPERTY);
		System.setProperty(OwlControl.PROPERTY, "false");
		try {
			Outcome off = run(dataset(":A :by :Leo .", ":B :by :Leo ."));
			assertEquals(0, off.cut());
		} finally {
			if (before == null) {
				System.clearProperty(OwlControl.PROPERTY);
			} else {
				System.setProperty(OwlControl.PROPERTY, before);
			}
		}
	}

	/** The rules of the user can say anything: no pair is cut. */
	@Test
	void withTheRulesOfTheUserThereIsNoCut() {
		Outcome outcome = run(() -> new GenericRuleReasoner(List.of()), dataset(":A :by :Leo .", ":B :by :Leo .", ":C :by :Leo ."));
		assertEquals(0, outcome.cut());
	}

	/** The reasoners of Jena that the cut serves. */
	@Test
	void theCutServesRdfsMicroMiniAndFull() {
		String data = dataset(":A :by :Leo .", ":B :by :Leo .", ":C :by :Leo .");
		for (Supplier<Reasoner> reasoner : List.<Supplier<Reasoner>>of(ReasonerRegistry::getRDFSReasoner, ReasonerRegistry::getOWLReasoner, ReasonerRegistry::getOWLMiniReasoner,
			ReasonerRegistry::getOWLMicroReasoner)) {
			Outcome outcome = run(reasoner, data);
			assertTrue(outcome.toUnite() == 0 || outcome.cut() == outcome.toUnite(), "cut with " + reasoner.get().getClass().getSimpleName() + ": " + outcome);
		}
	}
}
