/*
 * SPDX-License-Identifier: MIT
 * EmptiedDatasetTest.java - what a dataset answers after CLEAR ALL.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Iterator;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3id.conjectures.DecDataset;

/**
 * After {@code CLEAR ALL} the storage holds no quad. The answer of the default graph is that of an empty dataset, the axioms that the base reasoner has on
 * its own vocabulary (RDFS or OWL: hundreds of triples with OWL), as Fuseki without dec answers; none of them is in the DEC namespace, so no version
 * triples and no vocabulary of dec: it is the answer to an empty store, not stored data. Plain tests through the public interface of {@link DecDataset}.
 */
class EmptiedDatasetTest {
	private static final String DEC = "http://w3id.org/conjectures/";

	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void clearAllEmptiesTheStorageAndTheAnswerIsOnlyTheAxiomsOfTheReasoner(Profile profile) {
		DecDataset d = new DecDataset(null, false, false, 60000, profile.newReasoner(), "0");
		update(d, "INSERT DATA {\n" + GOV_DATA + "}");
		update(d, "CLEAR ALL");
		assertTrue(d.getDatasetGraph().isEmpty(), "the storage is empty");
		assertFalse(d.getDatasetGraph().listGraphNodes().hasNext(), "no named graph");
		Graph answer = GraphFactory.createDefaultGraph();
		d.getDefaultGraph().find().forEachRemaining(answer::add);
		Graph axioms = GraphFactory.createDefaultGraph();
		profile.newReasoner().bind(GraphFactory.createDefaultGraph()).find().forEachRemaining(axioms::add);
		assertTrue(answer.isIsomorphicWith(axioms), "the answer is the axioms of the reasoner");
		for (Iterator<Triple> it = answer.find(); it.hasNext();) {
			Triple triple = it.next();
			assertFalse(mentionsDec(triple), "nothing of dec: in the answer of an empty dataset: " + triple);
		}
		assertEquals(profile == Profile.I0, answer.isEmpty(), "only the reasoners that have axioms answer something");
	}

	private static final String GOV_DATA = ":knows a dec:epistemicPredicate . :Alice :knows :E . GRAPH :E { :e :p :v }";

	private static void update(DecDataset d, String update) {
		UpdateExec.dataset(d).update(UpdateFactory.create(Harness.PREFIXES + update)).execute();
	}

	private static boolean mentionsDec(Triple triple) {
		return (triple.getSubject().isURI() && triple.getSubject().getURI().startsWith(DEC))
			|| triple.getPredicate().getURI().startsWith(DEC)
			|| (triple.getObject().isURI() && triple.getObject().getURI().startsWith(DEC));
	}
}
