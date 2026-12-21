/*
 * SPDX-License-Identifier: MIT
 * DecDatasetCloseTest.java - what a closed DecDataset leaves behind: the instance, the static memories keyed by its reasoners, and the answers of the datasets that follow.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.query.ResultSet;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.update.UpdateFactory;
import org.apache.jena.sparql.exec.UpdateExec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link DecDataset#close()}: the dataset that was the last one built is forgotten ({@link DecDataset#getInstance()}), the memories that the slicing keeps for the reasoners of the dataset are
 * released ({@code forget} of {@link SliceLinks}, {@link SchemaMemo}, {@link SliceRules}, {@link WitnessMerge} and {@link SlicedValidation}), and a dataset made afterwards answers as before.
 * The memories are private and weak-keyed, so the tests read them by reflection and look for the reasoner by identity.
 */
class DecDatasetCloseTest {
	private static final String PREFIXES = "PREFIX : <urn:example:close:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n"
		+ "PREFIX owl: <http://www.w3.org/2002/07/owl#>\n";

	/** The static maps keyed by a reasoner that {@code DecDataset.close()} must empty for the reasoners of the dataset: class and name of the field. */
	private static final Object[][] MEMORIES = {
		{ SliceLinks.class, "FACTS" }, { SliceIdentities.class, "SHAPES" }, { SchemaMemo.class, "KEPT" },
		{ SliceRules.class, "KNOWN" }, { SliceRules.class, "INVENTS" }, { SliceRules.class, "VALIDATION" }, { SliceRules.class, "CROSS" },
		{ SliceRules.class, "CONSTANTS" }, { SliceRules.class, "TOP_LEVEL" }, { SliceRules.class, "WITNESSES" },
		{ WitnessMerge.class, "MEMORY" }, { WitnessMerge.class, "PREPARED" }, { WitnessMerge.class, "HINTS" },
		{ SlicedValidation.class, "AUDITED" } };

	/** The classes of the data of the worlds: one plain schema and a number of individuals, so that the data are more than the least that the slicing cuts. */
	private static String world(int individuals) {
		StringBuilder data = new StringBuilder(":believes a dec:doxasticPredicate . [] dec:checkInconsistencies true .\n"
			+ ":Alice :believes :W1 . :Bob :believes :W2 .\n"
			+ "GRAPH :W1 { :Person a owl:Class . :Student rdfs:subClassOf :Person . :Teacher rdfs:subClassOf :Person . :Student owl:disjointWith :Teacher . :teaches a owl:ObjectProperty ; rdfs:domain :Teacher ; rdfs:range :Student .\n");
		for (int i = 0; i < individuals; i++) {
			data.append(":t").append(i).append(" :teaches :s").append(i).append(" . :s").append(i).append(" a :Student .\n");
		}
		data.append("}\nGRAPH :W2 { :Student rdfs:subClassOf :Person . ");
		for (int i = 0; i < individuals; i++) {
			data.append(":p").append(i).append(" a :Student . ");
		}
		return data.append("}").toString();
	}

	@BeforeEach
	void cutEverything() {
		System.setProperty(Slicing.MIN_PROPERTY, "1");
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.MIN_PROPERTY);
	}

	private static Reasoner full() {
		return WitnessMergeKit.full();
	}

	private static DecDataset load(Reasoner reasoner, int individuals) {
		DecDataset dataset = new DecDataset(null, false, false, 60000, reasoner, "0");
		dataset.begin(ReadWrite.WRITE);
		try {
			UpdateExec.dataset(dataset).update(UpdateFactory.create(PREFIXES + "INSERT DATA { " + world(individuals) + " }")).execute();
			dataset.commit();
		} finally {
			dataset.end();
		}
		return dataset;
	}

	/** What the dataset answers to the same question about every world, as sorted lines of names (no blank node: their labels change from a run to another). */
	private static List<String> answers(DecDataset dataset) {
		TreeSet<String> lines = new TreeSet<>();
		String query = PREFIXES + "SELECT ?g ?s ?p ?o WHERE { { ?s ?p ?o BIND(\"default\" AS ?g) } UNION { GRAPH ?g { ?s ?p ?o } } FILTER(isIRI(?s) && isIRI(?o)) }";
		dataset.begin(ReadWrite.READ);
		try (QueryExecution execution = QueryExecutionFactory.create(query, org.apache.jena.query.DatasetFactory.wrap(dataset))) {
			ResultSet rows = execution.execSelect();
			while (rows.hasNext()) {
				QuerySolution row = rows.next();
				lines.add(row.get("g") + " " + row.get("s") + " " + row.get("p") + " " + row.get("o"));
			}
		} finally {
			dataset.end();
		}
		return new ArrayList<>(lines);
	}

	/** The names of the static memories that have an entry for this reasoner (by identity: a reasoner of the registry is an object of its own). */
	private static List<String> holding(Reasoner reasoner) throws ReflectiveOperationException {
		List<String> names = new ArrayList<>();
		for (Object[] memory : MEMORIES) {
			Field field = ((Class<?>) memory[0]).getDeclaredField((String) memory[1]);
			field.setAccessible(true);
			Map<?, ?> map = (Map<?, ?>) field.get(null);
			boolean present;
			synchronized (map) {
				present = map.keySet().stream().anyMatch(key -> key == reasoner);
			}
			if (present) {
				names.add(((Class<?>) memory[0]).getSimpleName() + "." + memory[1]);
			}
		}
		return names;
	}

	@Test
	void theInstanceIsTheDatasetThatWasBuiltLast() {
		DecDataset first = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		assertSame(first, DecDataset.getInstance());
		DecDataset second = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		assertSame(second, DecDataset.getInstance());
		second.close();
		first.close();
	}

	@Test
	void afterCloseThereIsNoInstance() {
		DecDataset dataset = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		assertNotNull(DecDataset.getInstance());
		dataset.close();
		assertNull(DecDataset.getInstance());
	}

	@Test
	void closingAnOlderDatasetKeepsTheNewerInstance() {
		DecDataset older = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		DecDataset newer = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		older.close();
		assertSame(newer, DecDataset.getInstance(), "the instance is the newer dataset, still open");
		newer.close();
		assertNull(DecDataset.getInstance());
	}

	@Test
	void closingTwiceIsHarmless() {
		DecDataset dataset = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		dataset.close();
		dataset.close();
		assertNull(DecDataset.getInstance());
	}

	@Test
	void aClosedDatasetLeavesNoEntryForItsReasoner() throws ReflectiveOperationException {
		Reasoner reasoner = full();
		DecDataset dataset = load(reasoner, 40);
		answers(dataset);
		assertFalse(holding(reasoner).isEmpty(), "the evaluation left something in the static memories (else this test would prove nothing)");
		dataset.close();
		assertEquals(List.of(), holding(reasoner), "memories that still hold the reasoner of a closed dataset");
	}

	@Test
	void closingOneDatasetDoesNotTakeTheMemoriesOfAnotherOpenOne() throws ReflectiveOperationException {
		Reasoner closing = full();
		Reasoner staying = full();
		DecDataset gone = load(closing, 40);
		DecDataset kept = load(staying, 40);
		answers(gone);
		answers(kept);
		List<String> before = holding(staying);
		assertFalse(before.isEmpty(), "the evaluation left something in the static memories (else this test would prove nothing)");
		gone.close();
		assertEquals(List.of(), holding(closing));
		assertEquals(before, holding(staying), "what the open dataset had is still there");
		kept.close();
		assertEquals(List.of(), holding(staying));
	}

	@Test
	void aDatasetMadeAfterACloseGivesTheSameAnswers() {
		DecDataset first = load(full(), 40);
		List<String> expected = answers(first);
		assertFalse(expected.isEmpty());
		first.close();
		DecDataset second = load(full(), 40);
		try {
			assertEquals(expected, answers(second));
		} finally {
			second.close();
		}
	}

	@Test
	void aDatasetKeptOpenAnswersTheSameAfterAnotherIsClosed() {
		DecDataset kept = load(full(), 40);
		List<String> expected = answers(kept);
		DecDataset other = load(full(), 25);
		answers(other);
		other.close();
		DecDataset after = load(full(), 40);
		try {
			assertEquals(expected, answers(kept), "the dataset that stayed open");
			assertEquals(expected, answers(after), "the dataset made after the close");
		} finally {
			after.close();
			kept.close();
		}
	}

	@Test
	void theSameReasonerServesAnotherDatasetAfterTheClose() {
		Reasoner shared = full();
		DecDataset first = load(shared, 40);
		List<String> expected = answers(first);
		first.close();
		DecDataset second = load(shared, 40);
		try {
			assertEquals(expected, answers(second), "the memories were forgotten, so the second dataset computes them again, with the same result");
		} finally {
			second.close();
		}
	}

	@Test
	void forgetOfAReasonerNeverSeenIsHarmless() {
		Reasoner never = full();
		SliceLinks.forget(never);
		SchemaMemo.forget(never);
		SliceRules.forget(never);
		WitnessMerge.forget(never);
		SlicedValidation.forget(never);
		assertDoesNotThrow(() -> SchemaMemo.forget(never), "forgetting twice");
	}
}
