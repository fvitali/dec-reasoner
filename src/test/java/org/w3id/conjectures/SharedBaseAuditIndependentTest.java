/*
 * SPDX-License-Identifier: MIT
 * SharedBaseAuditIndependentTest.java - when the cut validation may take the errors of the pieces as the errors of the union: the schema that is plain, the rules that were read, the memory of the pieces.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.SharedBaseKit.Cut;
import org.w3id.conjectures.SharedBaseKit.Whole;

/**
 * The conditions of the contract of {@code docs/paper/studio-base-comune.md} §9.3: the errors of the pieces are the errors of the union for RDFS and OWL Micro always, and for Mini and Full only
 * when the schema is plain (§9.3, L3: only sub-classes, sub-properties, domains, ranges, disjointnesses, equivalences of classes and of properties, inverses, and typings of terms as class or
 * as property of the kinds listed); and only for the rules that were read (§9.3.2: the number of rules and the start of the SHA-256 of their texts), so the rules of a user are confirmed on the
 * whole union. Also the memory of the pieces (§9.2): by content, per instance, safe for threads.
 */
class SharedBaseAuditIndependentTest {
	private Map<String, String> before;

	@AfterEach
	void restore() {
		if (before != null) {
			SharedBaseKit.restore(before);
		}
		EvaluationStats.end();
	}

	private void use(Map<String, String> values) {
		Map<String, String> was = SharedBaseKit.apply(values);
		if (before == null) {
			before = was;
		}
	}

	private static List<Triple> schema(String turtle) {
		return new ArrayList<>(SlicingKit.parse(turtle).find().toList());
	}

	// ---- the schema that is plain

	static Stream<Arguments> plainSchemas() {
		return Stream.of(
			Arguments.of("sub-class", "ex:A rdfs:subClassOf ex:B ."),
			Arguments.of("sub-property", "ex:p rdfs:subPropertyOf ex:q ."),
			Arguments.of("domain", "ex:p rdfs:domain ex:A ."),
			Arguments.of("range", "ex:p rdfs:range ex:A ."),
			Arguments.of("range of a datatype", "ex:p rdfs:range xsd:integer ."),
			Arguments.of("disjointness", "ex:A owl:disjointWith ex:B ."),
			Arguments.of("equivalent classes", "ex:A owl:equivalentClass ex:B ."),
			Arguments.of("equivalent properties", "ex:p owl:equivalentProperty ex:q ."),
			Arguments.of("inverse", "ex:p owl:inverseOf ex:q ."),
			Arguments.of("owl class", "ex:A a owl:Class ."),
			Arguments.of("rdfs class", "ex:A a rdfs:Class ."),
			Arguments.of("rdf property", "ex:p a rdf:Property ."),
			Arguments.of("object property", "ex:p a owl:ObjectProperty ."),
			Arguments.of("datatype property", "ex:p a owl:DatatypeProperty ."),
			Arguments.of("annotation property", "ex:p a owl:AnnotationProperty ."),
			Arguments.of("functional property", "ex:p a owl:FunctionalProperty ."),
			Arguments.of("inverse functional property", "ex:p a owl:InverseFunctionalProperty ."),
			Arguments.of("symmetric property", "ex:p a owl:SymmetricProperty ."),
			Arguments.of("transitive property", "ex:p a owl:TransitiveProperty ."),
			Arguments.of("all of them together", "ex:A a owl:Class ; rdfs:subClassOf ex:B ; owl:disjointWith ex:C . ex:p a owl:ObjectProperty, owl:FunctionalProperty ; rdfs:domain ex:A ; rdfs:range ex:B ; owl:inverseOf ex:q ."));
	}

	static Stream<Arguments> notPlainSchemas() {
		return Stream.of(
			Arguments.of("a restriction", "ex:A rdfs:subClassOf ex:R . ex:R a owl:Restriction ; owl:onProperty ex:p ; owl:hasValue ex:v ."),
			Arguments.of("only the typing of a restriction", "ex:R a owl:Restriction ."),
			Arguments.of("an existential restriction", "ex:R owl:onProperty ex:p ; owl:someValuesFrom ex:C ."),
			Arguments.of("a universal restriction", "ex:R owl:onProperty ex:p ; owl:allValuesFrom ex:C ."),
			Arguments.of("a cardinality", "ex:R owl:maxCardinality 1 ."),
			Arguments.of("a minimum cardinality", "ex:R owl:minCardinality 2 ."),
			Arguments.of("a value", "ex:R owl:hasValue ex:v ."),
			Arguments.of("an enumeration", "ex:O owl:oneOf ex:l . ex:l rdf:first ex:e ; rdf:rest rdf:nil ."),
			Arguments.of("a list", "ex:l rdf:first ex:e ; rdf:rest rdf:nil ."),
			Arguments.of("a union of classes", "ex:U owl:unionOf ex:l ."),
			Arguments.of("an intersection of classes", "ex:U owl:intersectionOf ex:l ."),
			Arguments.of("a complement", "ex:U owl:complementOf ex:A ."),
			Arguments.of("an identity", "ex:a owl:sameAs ex:b ."),
			Arguments.of("a difference", "ex:a owl:differentFrom ex:b ."),
			Arguments.of("a literal for object", "ex:A rdfs:label \"a\" ."),
			Arguments.of("a literal for object of a plain predicate", "ex:p rdfs:domain \"a\" ."),
			Arguments.of("a comment", "ex:A rdfs:comment ex:B ."),
			Arguments.of("an ontology", "ex:o a owl:Ontology ."),
			Arguments.of("an import", "ex:o owl:imports ex:other ."),
			Arguments.of("a deprecated class", "ex:A a owl:DeprecatedClass ."),
			Arguments.of("a datatype", "ex:D a rdfs:Datatype ."),
			Arguments.of("a typing with a class of the data", "ex:A a ex:SomeKind ."),
			Arguments.of("a plain schema and one construct that is not", "ex:A a owl:Class ; rdfs:subClassOf ex:B . ex:p a owl:FunctionalProperty ; rdfs:domain ex:A . ex:R owl:hasValue ex:v ."),
			Arguments.of("the construct that is not among many that are", "ex:A a owl:Class . ex:B a owl:Class . ex:C a owl:Class . ex:A owl:disjointWith ex:B . ex:B owl:disjointWith ex:C . ex:O owl:oneOf ex:l ."));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("plainSchemas")
	void aSchemaOfTheKindsOfTheContractIsPlain(String name, String turtle) {
		assertTrue(SlicedValidation.plain(schema(turtle)), name);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("notPlainSchemas")
	void aSchemaWithAnythingElseIsNotPlain(String name, String turtle) {
		assertFalse(SlicedValidation.plain(schema(turtle)), name);
	}

	@Test
	void aSchemaWithNoStatementIsPlain() {
		assertTrue(SlicedValidation.plain(List.of()));
	}

	// ---- the rules that were read

	@ParameterizedTest(name = "{0}")
	@MethodSource("profileIndexes")
	void theRulesOfJenaThatWereReadAreRecognised(int profile) {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		String[] fingerprints = { "45:3a7903914b33066e", "228:be5a9271c9b33b9b", "258:a5f841480165fbf4", "263:6b76d165e426b473" };
		assertEquals(fingerprints[profile], SlicedValidation.fingerprint(((FBRuleReasoner) backend).getRules()), SharedBaseKit.NAMES[profile]);
		SlicedValidation.Audit expected = profile <= 1 ? SlicedValidation.Audit.MONOTONE : SlicedValidation.Audit.PROTOTYPES;
		assertEquals(expected, SlicedValidation.audit(backend), SharedBaseKit.NAMES[profile]);
	}

	static Stream<Arguments> profileIndexes() {
		return Stream.of(0, 1, 2, 3).map(Arguments::of);
	}

	@Test
	void theFingerprintChangesWithAnyRuleOfTheUser() {
		FBRuleReasoner micro = (FBRuleReasoner) SharedBaseKit.backend(SharedBaseKit.PROFILES[1]);
		List<Rule> rules = new ArrayList<>(micro.getRules());
		String original = SlicedValidation.fingerprint(rules);
		List<Rule> more = new ArrayList<>(rules);
		more.addAll(Rule.parseRules("[extra: (?a <urn:ex:foo> ?b) -> (?b <urn:ex:bar> ?a)]"));
		assertNotEquals(original, SlicedValidation.fingerprint(more));
		assertTrue(SlicedValidation.fingerprint(more).startsWith((rules.size() + 1) + ":"), "the number of rules is the start of it");
		List<Rule> fewer = new ArrayList<>(rules.subList(1, rules.size()));
		assertNotEquals(original, SlicedValidation.fingerprint(fewer));
		assertEquals(original, SlicedValidation.fingerprint(new ArrayList<>(rules)), "the same rules, the same fingerprint");
	}

	private static Reasoner withUserRule(String rule) {
		FBRuleReasoner micro = (FBRuleReasoner) SharedBaseKit.backend(SharedBaseKit.PROFILES[1]);
		List<Rule> rules = new ArrayList<>(micro.getRules());
		rules.addAll(Rule.parseRules(rule));
		GenericRuleReasoner user = new GenericRuleReasoner(rules);
		user.setMode(GenericRuleReasoner.HYBRID);
		return user;
	}

	private static final String SCHEMA = "ex:C1 a owl:Class . ex:C2 a owl:Class . ex:C1 owl:disjointWith ex:C2 . ";

	private static String inert(String prefix, int count) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; i++) {
			text.append("ex:").append(prefix).append(i).append(" ex:label \"v").append(i).append("\" ; ex:next ex:").append(prefix).append(i + 1).append(" .\n");
		}
		return text.toString();
	}

	/** The rules of a user are not the ones that were read: audited as {@code NONE}, and a union that is not valid is confirmed on the whole union even with a plain schema. */
	@Test
	void theRulesOfAUserAreConfirmedOnTheWholeUnion() {
		Reasoner user = withUserRule("[extra: (?a <urn:ex:foo> ?b) -> (?b <urn:ex:bar> ?a)]");
		assertEquals(SlicedValidation.Audit.NONE, SlicedValidation.audit(user));
		Graph first = SlicingKit.parse(SCHEMA + "ex:a a ex:C1 ." + inert("x", 12));
		Graph second = SlicingKit.parse(SCHEMA + "ex:a a ex:C2 ." + inert("y", 12));
		Whole whole = SharedBaseKit.whole(user, SharedBaseKit.thin(user, first, second));
		assertFalse(whole.valid(), "the rules of the user validate as the rules of Micro do");
		use(SharedBaseKit.cutting(true));
		Cut cut = SharedBaseKit.cut(user, List.of(first, second), true);
		if (cut.declined() != null) {
			// the cut does not serve these rules at all: the caller validates the union whole, which is the same thing
			return;
		}
		assertFalse(cut.valid());
		assertEquals(whole.blamed(), cut.blamed());
		assertEquals(1, cut.confirm(), "the rules were not read: the union is validated again, whole");
		// the same graphs with the rules of Micro: nothing is validated again
		Reasoner micro = SharedBaseKit.backend(SharedBaseKit.PROFILES[1]);
		Cut standard = SharedBaseKit.cut(micro, List.of(first, second), true);
		assertEquals(0, standard.confirm());
		assertFalse(standard.valid());
	}

	/**
	 * A rule of the user that reads the absence of a statement: a world that has an object marked and no approval is not valid by itself, and the union with the world that has the approval is. The
	 * violation of the piece must not appear in the answer, with the switch on and with it off.
	 */
	@Test
	void aViolationOfAPieceThatTheWholeUnionDoesNotHaveDoesNotAppearWithRulesOfAUser() {
		String rule = "[unapproved: (?v rb:validation on()) -> [unapprovedBack: (?x rb:violation error('unapproved', 'marked and not approved', ?x)) "
			+ "<- (?x <urn:ex:status> <urn:ex:marked>) noValue(?x <urn:ex:approved>) ] ]";
		Reasoner user = withUserRule(rule);
		Graph first = SlicingKit.parse(SCHEMA + "ex:m1 ex:status ex:marked ." + inert("x", 12));
		Graph second = SlicingKit.parse(SCHEMA + "ex:m1 ex:approved ex:yes ." + inert("y", 12));
		Whole alone = SharedBaseKit.whole(user, SharedBaseKit.thin(user, first));
		Whole whole = SharedBaseKit.whole(user, SharedBaseKit.thin(user, first, second));
		assertFalse(alone.valid(), "the first world is not valid by itself");
		assertTrue(whole.valid(), "the union has the approval");
		for (boolean sharedBase : new boolean[] { true, false }) {
			for (boolean asked : new boolean[] { true, false }) {
				use(SharedBaseKit.cutting(sharedBase));
				Cut cut = SharedBaseKit.cut(user, List.of(first, second), asked);
				if (cut.declined() == null) {
					assertTrue(cut.valid(), "the violation of the first world is not one of the union (sharedBase " + sharedBase + ", asked " + asked + ")");
				}
			}
		}
	}

	/** The same shape with the rules of Micro and a piece that cannot be said invalid by anything but its own content: a valid union stays valid whatever order the parts come in. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profileIndexes")
	void theOrderOfThePartsDoesNotChangeTheAnswer(int profile) {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[profile]);
		String one = SCHEMA + "ex:a a ex:C1 ; ex:p ex:b ." + inert("x", 10);
		String two = SCHEMA + "ex:b a ex:C2 . ex:c a ex:C1 ." + inert("y", 10);
		for (String[] order : new String[][] { { one, two }, { two, one } }) {
			Graph first = SlicingKit.parse(order[0]);
			Graph second = SlicingKit.parse(order[1]);
			Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, first, second));
			use(SharedBaseKit.cutting(true));
			Cut cut = SharedBaseKit.cut(backend, List.of(first, second), true);
			assertEquals(whole.valid(), cut.valid());
		}
	}

	// ---- the memory of the pieces and the threads

	/** Validating the same union twice with the same instance finds the pieces in the memory the second time, and with the memory off, or with another instance, it does not. */
	@Test
	void theMemoryOfThePiecesIsByContentAndPerInstance() {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[2]);
		Graph first = SlicingKit.parse(SCHEMA + "ex:a a ex:C1 ." + inert("x", 12));
		Graph second = SlicingKit.parse(SCHEMA + "ex:b a ex:C2 ." + inert("y", 12));
		Graph thin = SharedBaseKit.thin(backend, first, second);
		use(SharedBaseKit.cutting(true));
		EvaluationStats stats = EvaluationStats.begin();
		SlicedValidation instance = new SlicedValidation();
		ValidityReport one = instance.validate(backend, thin, List.of(first, second), null);
		assertTrue(one != null && one.isValid());
		assertEquals(0, stats.memoryHits(), "the first time nothing is known");
		long pieces = stats.validations(EvaluationStats.Validation.PIECE);
		assertTrue(pieces > 1, "the union is cut in several pieces: " + pieces);
		ValidityReport two = instance.validate(backend, thin, List.of(first, second), null);
		assertTrue(two.isValid());
		assertEquals(pieces, stats.memoryHits(), "every piece of the second validation is in the memory");
		assertEquals(pieces, stats.validations(EvaluationStats.Validation.PIECE), "and none is validated again");
		SlicedValidation other = new SlicedValidation();
		other.validate(backend, thin, List.of(first, second), null);
		assertEquals(pieces, stats.memoryHits(), "another instance has its own memory");
		use(SharedBaseKit.cutting(true, "dec.opt.slicing.sharedBase.memo", "false"));
		instance.validate(backend, thin, List.of(first, second), null);
		assertEquals(pieces, stats.memoryHits(), "with the memory off no piece is found in it");
		use(SharedBaseKit.cutting(false));
		instance.validate(backend, thin, List.of(first, second), null);
		assertEquals(pieces, stats.memoryHits(), "with sharedBase off neither");
	}

	/** The same content gives the same verdict, but a different content is never taken for the same one: the memory does not answer for a union with another statement. */
	@Test
	void theMemoryNeverAnswersForAnotherContent() {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[2]);
		use(SharedBaseKit.cutting(true));
		SlicedValidation instance = new SlicedValidation();
		EvaluationStats.begin();
		for (int round = 0; round < 6; round++) {
			boolean clash = round % 2 == 1;
			Graph first = SlicingKit.parse(SCHEMA + "ex:a a ex:C1 ." + inert("x", 12));
			Graph second = SlicingKit.parse(SCHEMA + (clash ? "ex:a a ex:C2 ." : "ex:a a ex:C1 .") + inert("y", 12));
			Graph thin = SharedBaseKit.thin(backend, first, second);
			ValidityReport report = instance.validate(backend, thin, List.of(first, second), null);
			assertTrue(report != null);
			assertEquals(!clash, report.isValid(), "round " + round);
			assertEquals(SharedBaseKit.whole(backend, thin).blamed(), report.isValid() ? java.util.Set.of() : OwlControl.focuses(report), "round " + round);
		}
	}

	/** One instance, several threads, valid and invalid unions: each gets the answer of its own union. */
	@Test
	void oneInstanceOnSeveralThreadsAnswersForEachUnion() throws Exception {
		Reasoner backend = SharedBaseKit.backend(SharedBaseKit.PROFILES[1]);
		use(SharedBaseKit.cutting(true));
		SlicedValidation instance = new SlicedValidation();
		ExecutorService pool = Executors.newFixedThreadPool(4);
		try {
			List<Future<String>> results = new ArrayList<>();
			for (int i = 0; i < 24; i++) {
				int n = i;
				results.add(pool.submit(() -> {
					boolean clash = n % 3 == 0;
					Graph first = SlicingKit.parse(SCHEMA + "ex:a" + n % 4 + " a ex:C1 ." + inert("x", 10));
					Graph second = SlicingKit.parse(SCHEMA + (clash ? "ex:a" + n % 4 + " a ex:C2 ." : "ex:b a ex:C2 .") + inert("y", 10));
					Graph thin = SharedBaseKit.thin(backend, first, second);
					EvaluationStats.begin();
					try {
						ValidityReport report = instance.validate(backend, thin, List.of(first, second), null);
						if (report == null) {
							return "declined";
						}
						if (report.isValid() == clash) {
							return "union " + n + " says " + report.isValid();
						}
						return !clash || OwlControl.focuses(report).equals(java.util.Set.of(org.apache.jena.graph.NodeFactory.createURI("urn:ex:a" + n % 4))) ? "ok" : "union " + n + " blames " + OwlControl.focuses(report);
					} finally {
						EvaluationStats.end();
					}
				}));
			}
			List<String> problems = new ArrayList<>();
			for (Future<String> result : results) {
				String said = result.get();
				if (!said.equals("ok")) {
					problems.add(said);
				}
			}
			assertTrue(problems.isEmpty(), problems.toString());
		} finally {
			pool.shutdownNow();
		}
	}
}
