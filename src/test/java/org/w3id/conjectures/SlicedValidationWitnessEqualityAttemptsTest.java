/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationWitnessEqualityAttemptsTest.java - attempts at a counter-example to the cut of the validation with the default options: a witness invented by the schema made equal to a node of another group.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.SharedBaseKit.Cut;
import org.w3id.conjectures.SharedBaseKit.Whole;

/**
 * Each case is a schema plus two worlds; the cut (default options, and {@code localConfirm=true}) is compared with Jena on the whole union, for Mini and Full.
 *
 * <p>An independent review found the defect of OWL Full that these cases show (an existential, or {@code minCardinality 1}, restriction whose witness {@code oneOf3} gives the member {@code m} of an enumeration as value, and a universal restriction
 * that only the data of {@code x} apply: {@code m} gets a class that is disjoint from one of its own in another group); a later change closes it with the refusal of {@code docs/paper/diagnosi-gruppo-full.md} section 13, and every case agrees with Jena.
 */
class SlicedValidationWitnessEqualityAttemptsTest {
	private static final String ENUM = "ex:E a owl:Class ; owl:oneOf (ex:m) . ex:q a owl:ObjectProperty ; rdfs:range ex:E . ex:A a owl:Class . ex:B a owl:Class . ex:C a owl:Class . ";
	private static final String SOME = "ex:K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:someValuesFrom ex:A ] . ";
	private static final String ALL = "ex:K1 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:allValuesFrom ex:C ] . ";

	/** Name, then the two worlds (the schema is in the first). */
	static final Map<String, String[]> CASES = new LinkedHashMap<>();

	static {
		// the schema of the witness, a universal restriction that only the data of x apply, a class that the data of m reach by disjointness
		CASES.put("W01-some-all", new String[] { ENUM + SOME + ALL + "ex:B owl:disjointWith ex:C . ex:m a ex:B .", "ex:x a ex:K , ex:K1 ." });
		CASES.put("W02-some-all-same-world", new String[] { ENUM + SOME + ALL + "ex:B owl:disjointWith ex:C . ex:m a ex:B . ex:x a ex:K , ex:K1 .", "ex:z ex:p ex:y ." });
		// a minimum of one in place of the existential
		CASES.put("W03-min-all", new String[] { ENUM + "ex:K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:minCardinality \"1\"^^xsd:nonNegativeInteger ] . " + ALL
			+ "ex:B owl:disjointWith ex:C . ex:m a ex:B .", "ex:x a ex:K , ex:K1 ." });
		// the witness is typed by the range of a second property, the universal restriction reaches the identity through the range of q
		CASES.put("W04-some-domain", new String[] { ENUM + SOME + "ex:q rdfs:domain ex:D . ex:D a owl:Class . ex:B owl:disjointWith ex:D . ex:m ex:q ex:m .", "ex:x a ex:K ." });
		// a datum of x that is a q-value of x equal to m by the range (the node is not a constant of the schema)
		CASES.put("W05-range-node", new String[] { ENUM + "ex:A owl:disjointWith ex:B . ex:m a ex:B .", "ex:x ex:q ex:n . ex:n a ex:A ." });
		CASES.put("W06-range-node-all", new String[] { ENUM + ALL + "ex:B owl:disjointWith ex:C . ex:m a ex:B .", "ex:x a ex:K1 . ex:x ex:q ex:n ." });
		// functional q declared, two witnesses of different existentials
		CASES.put("W07-two-some", new String[] { ENUM + SOME + "ex:K2 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:someValuesFrom ex:C ] . ex:B owl:disjointWith ex:C . ex:m a ex:B , ex:A .",
			"ex:x a ex:K , ex:K2 ." });
		// maxCardinality 1 on q (not declared functional); the witness and a data value of x are the same node
		CASES.put("W08-max1", new String[] { ENUM + SOME + "ex:K rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:maxCardinality \"1\"^^xsd:nonNegativeInteger ] . ex:A owl:disjointWith ex:B . ex:m a ex:B .",
			"ex:x a ex:K ." });
		// inverse functional q: two subjects with the same witness are the same
		CASES.put("W09-ifp", new String[] { ENUM + SOME + "ex:q a owl:InverseFunctionalProperty . ex:Z a owl:Class . ex:K owl:disjointWith ex:Z . ex:y ex:q ex:m . ex:y a ex:Z .", "ex:x a ex:K ." });
		CASES.put("W10-ifp-two-classes", new String[] { ENUM + SOME + "ex:K2 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:someValuesFrom ex:A ] . ex:q a owl:InverseFunctionalProperty . "
			+ "ex:KK a owl:Class ; owl:intersectionOf (ex:K ex:K2) . ex:KK owl:disjointWith ex:Z . ex:y ex:q ex:m . ex:y a ex:Z .", "ex:x a ex:K , ex:K2 ." });
		// hasValue on q: the value is a constant of the schema
		CASES.put("W11-hasValue", new String[] { ENUM + "ex:K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:hasValue ex:m ] . " + ALL + "ex:B owl:disjointWith ex:C . ex:m a ex:B .", "ex:x a ex:K , ex:K1 ." });
		// an enumeration of two members, a witness equal to one of them
		CASES.put("W12-two-members", new String[] { "ex:E a owl:Class ; owl:oneOf (ex:m ex:m2) . ex:q a owl:FunctionalProperty , owl:ObjectProperty ; rdfs:range ex:E . ex:A a owl:Class . ex:B a owl:Class . ex:C a owl:Class . "
			+ SOME + ALL + "ex:B owl:disjointWith ex:C . ex:m a ex:B . ex:m2 a ex:B .", "ex:x a ex:K , ex:K1 ." });
		// a chain: the universal restriction on the witness reaches a second step
		CASES.put("W13-chain", new String[] { ENUM + SOME + "ex:K1 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:allValuesFrom ex:C1 ] . ex:C1 rdfs:subClassOf ex:C . ex:B owl:disjointWith ex:C . ex:m a ex:B .", "ex:x a ex:K , ex:K1 ." });
	}

	private Map<String, String> before;

	private final String witnessesBefore = Slicing.witnesses;

	@AfterEach
	void restore() {
		Slicing.witnesses = witnessesBefore;
		if (before != null) {
			SharedBaseKit.restore(before);
		}
		System.clearProperty(SlicedValidation.LOCAL_CONFIRM_PROPERTY);
	}

	private static String inert(String prefix, int count) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; i++) {
			text.append("ex:").append(prefix).append(i).append(" ex:label \"v").append(i).append("\" ; ex:next ex:").append(prefix).append(i + 1).append(" .\n");
		}
		return text.toString();
	}

	static Set<String> names(Set<org.apache.jena.graph.Node> nodes) {
		return nodes.stream().map(Object::toString).collect(Collectors.toCollection(java.util.TreeSet::new));
	}

	@Test
	void theCutSaysWhatJenaSays() {
		List<String> differences = differences();
		assertTrue(differences.isEmpty(), "differences:\n" + String.join("\n", differences));
	}

	/** the cases are not cut in Full (a schema with a restriction that has witnesses), and Mini, which makes none, is cut as before: the agreement with Jena is not only a refusal of everything. */
	@Test
	void fullDeclinesTheWitnessesAndMiniIsStillCut() {
		boolean miniCut = false;
		for (int profile : new int[] { 2, 3 }) {
			Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
			for (var entry : CASES.entrySet()) {
				if (!entry.getKey().startsWith("W01") && !entry.getKey().startsWith("W03") && !entry.getKey().startsWith("W13")) {
					continue;
				}
				Graph[] graphs = { SlicingKit.parse(entry.getValue()[0] + "\n" + inert("x", 10)), SlicingKit.parse(entry.getValue()[1] + "\n" + inert("y", 10)) };
				Slicing.witnesses = "refuse";
				Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
				if (before == null) {
					before = was;
				}
				Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
				if (profile == 3) {
					assertTrue(cut.declined() != null && cut.declined().contains("makes witnesses"), entry.getKey() + " Full: " + cut.declined());
				} else {
					miniCut |= cut.declined() == null;
				}
			}
		}
		assertTrue(miniCut, "Mini is cut: the refusal does not depend on the engine's name but on its rules");
	}

	private List<String> differences() {
		List<String> differences = new ArrayList<>();
		for (int profile : new int[] { 2, 3 }) {
			Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
			for (var entry : CASES.entrySet()) {
				for (int swap = 0; swap < 2; swap++) {
					String first = entry.getValue()[swap];
					String second = entry.getValue()[1 - swap];
					Graph[] graphs = { SlicingKit.parse(first + "\n" + inert("x", 10)), SlicingKit.parse(second + "\n" + inert("y", 10)) };
					Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
					for (String local : new String[] { null, "true" }) {
						Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true));
						if (before == null) {
							before = was;
						}
						if (local == null) {
							System.clearProperty(SlicedValidation.LOCAL_CONFIRM_PROPERTY);
						} else {
							System.setProperty(SlicedValidation.LOCAL_CONFIRM_PROPERTY, local);
						}
						Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
						String line = entry.getKey() + " " + SharedBaseKit.NAMES[profile] + " swap=" + swap + " local=" + local + " jena=" + whole.valid() + names(whole.blamed()) + " cut=" + (cut.declined() != null ? "declined:" + cut.declined()
							: cut.valid() + "" + names(cut.blamed()) + " confirm=" + cut.confirm() + " union=" + cut.union());
						System.out.println("ATTEMPT " + line);
						if (cut.declined() == null && (cut.valid() != whole.valid() || !names(cut.blamed()).equals(names(whole.blamed())))) {
							differences.add(line);
						}
					}
				}
			}
		}
		return differences;
	}
}
