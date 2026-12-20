/*
 * SPDX-License-Identifier: MIT
 * BaseReasonerSelectionTest.java - tests that dec:baseReasoner selects the reasoner the dataset really uses, and the integrity of ragionatori-attesi.tsv.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.rdf.model.InfModel;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.w3id.conjectures.batteria.BaseReasoner.EachReasoner;

/**
 * The configuration side of the choice of reasoner (user decision of 2026-11-26, docs/architettura.md, "ragionatori"):
 * the URI in {@code dec:baseReasoner} selects the reasoner the dataset uses, a URI that is not admitted is a
 * configuration error, and the table of expected failures names only existing cases. The oracle is the Jena registry
 * and Jena itself, used directly, never dec.
 */
@Tag("ragionatori")
@ExtendWith(BaseReasonerOutcome.class)
class BaseReasonerSelectionTest {
	/** The code of a case method: letters and digits, then an underscore. */
	private static final Pattern CASE_METHOD = Pattern.compile("^([A-Z]+\\d\\d)_");
	/** A registered Jena reasoner that the decision of 2026-11-26 does not admit. */
	private static final String NOT_ADMITTED = "http://jena.hpl.hp.com/2003/TransitiveReasoner";
	/** The Jena inferences that tell the five reasoners apart: name, data in Turtle, a pattern that holds exactly when the reasoner derives it. */
	private static final String[][] PROBES = {
		{ "subPropertyOf", ":a rdfs:subPropertyOf :b . :x :a :y .", ":x :b :y" },
		{ "transitive", ":r a owl:TransitiveProperty . :m :r :n . :n :r :o .", ":m :r :o" },
		{ "inverseOf", ":i owl:inverseOf :j . :m :i :n .", ":n :j :m" },
		{ "sameAs", ":m owl:sameAs :n . :m :s :o .", ":n :s :o" },
		{ "functional", ":f a owl:FunctionalProperty . :m :f :n . :m :f :o .", ":n owl:sameAs :o" },
		{ "oneOf", ":O owl:oneOf ( :o1 :o2 ) .", ":o1 a :O" },
		{ "classReflexive", ":A a rdfs:Class .", ":A rdfs:subClassOf :A" },
		{ "minCardinality", ":Mn a owl:Restriction ; owl:onProperty :np ; owl:minCardinality 1 . :c a :Mn .", ":c :np ?z" } };

	/**
	 * The reasoner of the dataset the assembler builds is the one that {@code dec:baseReasoner} names: same class and
	 * same capabilities as the one the Jena registry creates for that URI (for the rule reasoner, the rules of {@code dec:rulesFile}).
	 *
	 * <p>Oracle: the registry, which is independent of dec.
	 * Requirement: R09 (user decision of 2026-11-26, "ragionatori").
	 *
	 * @param reasoner the reasoner named in the configuration
	 */
	@EachReasoner
	void CFG01_theConfiguredUriSelectsTheReasoner(BaseReasoner reasoner) {
		Reasoner used = BaseReasoner.assemble(reasoner.uri()).getBaseReasoner();
		Reasoner named = ReasonerRegistry.theRegistry().create(reasoner.uri(), null);
		assertEquals(named.getClass(), used.getClass(), "the dataset uses the class of the reasoner named by " + reasoner.uri());
		if (reasoner == BaseReasoner.JENA_RULES) {
			assertEquals(Rule.rulesFromURL(BaseReasoner.RULES_FILE).toString(), ((GenericRuleReasoner) used).getRules().toString(),
				"the rule reasoner has the rules of dec:rulesFile");
		} else {
			assertTrue(named.getReasonerCapabilities().isIsomorphicWith(used.getReasonerCapabilities()), "same capabilities as the named reasoner");
		}
	}

	/** The five URIs give five different reasoners: the selection is not constant. */
	@Test
	void CFG02_eachUriGivesADifferentReasoner() {
		Set<Class<?>> classes = new TreeSet<>(Comparator.comparing(Class::getName));
		for (BaseReasoner reasoner : BaseReasoner.values()) {
			classes.add(BaseReasoner.assemble(reasoner.uri()).getBaseReasoner().getClass());
		}
		assertEquals(BaseReasoner.values().length, classes.size(), "five URIs, five reasoner classes: " + classes);
	}

	/**
	 * The reasoner at work is the declared one, not only an object of the right class: what the dataset infers on the
	 * root view equals what that reasoner infers on the same data when used directly, for probes that tell the five
	 * reasoners apart (RDFS, transitivity, inverse, sameAs, functional property, oneOf, minCardinality).
	 *
	 * <p>Oracle: {@code ModelFactory.createInfModel} with the reasoner of the registry, independent of dec.
	 *
	 * @param reasoner the reasoner named in the configuration
	 */
	@EachReasoner
	void CFG03_inferenceMatchesTheDeclaredReasoner(BaseReasoner reasoner) {
		for (String[] probe : PROBES) {
			boolean direct = infers(reasoner, probe[1], probe[2]);
			Harness h = reasoner.fresh().load(probe[1] + "\n");
			assertEquals(direct, h.inRoot(probe[2]), "probe " + probe[0] + ": the dataset must derive " + probe[2] + " exactly when the reasoner used directly does");
		}
	}

	/**
	 * The probes tell the five reasoners apart: no two give the same pattern of derivations (so CFG03 can discriminate).
	 * The probe {@code classReflexive} is what separates RDFS from the rule reasoner with {@code rdfs-like.rules}; if that
	 * file gains rules (for instance the reflexivity of classes), this test must be reviewed with a new probe.
	 */
	@Test
	void CFG04_probesTellTheReasonersApart() {
		Map<String, List<Boolean>> patterns = new TreeMap<>();
		for (BaseReasoner reasoner : BaseReasoner.values()) {
			patterns.put(reasoner.name(), Arrays.stream(PROBES).map(probe -> infers(reasoner, probe[1], probe[2])).toList());
		}
		assertEquals(BaseReasoner.values().length, new TreeSet<>(patterns.values().stream().map(Object::toString).toList()).size(),
			"every reasoner needs its own pattern: " + patterns);
	}

	/** A URI that no reasoner has gives a configuration error that names it, never a silent choice of another reasoner. */
	@Test
	void CFG05_unknownUriIsAConfigurationError() {
		String unknown = "urn:example:not-a-reasoner";
		RuntimeException error = assertThrows(RuntimeException.class, () -> BaseReasoner.assemble(unknown),
			"an unknown dec:baseReasoner must be refused");
		assertTrue(String.valueOf(error.getMessage()).contains(unknown) || String.valueOf(error.getCause()).contains(unknown),
			"the error names the URI: " + error);
	}

	/** A reasoner that Jena registers but dec does not admit (Transitive) is a configuration error, not accepted. */
	@Test
	void CFG06_registeredButNotAdmittedUriIsAConfigurationError() {
		assertThrows(RuntimeException.class, () -> BaseReasoner.assemble(NOT_ADMITTED), "only the five admitted reasoners can be selected");
	}

	/** Without the parameter the dataset uses OWL Mini, the reasoner of config.ttl. */
	@Test
	void CFG07_withoutTheParameterTheDatasetUsesOwlMini() {
		Reasoner used = BaseReasoner.assemble(null).getBaseReasoner();
		assertEquals(BaseReasoner.assemble(BaseReasoner.OWL_MINI.uri()).getBaseReasoner().getClass(), used.getClass());
	}

	/**
	 * Whether a reasoner, used directly on the data, derives a pattern.
	 *
	 * @param reasoner the reasoner
	 * @param data the triples of the probe, in Turtle (the prefixes of the battery are added)
	 * @param pattern the pattern that must match
	 * @return whether the condition described above holds
	 */
	private static boolean infers(BaseReasoner reasoner, String data, String pattern) {
		Model model = ModelFactory.createDefaultModel();
		model.read(new StringReader(prefixes() + data), null, "TTL");
		InfModel inferred = ModelFactory.createInfModel(reasoner.direct(), model);
		try (QueryExecution query = QueryExecutionFactory.create(QueryFactory.create(Harness.PREFIXES + "ASK { " + pattern + " }"), inferred)) {
			return query.execAsk();
		}
	}

	/**
	 * The prefixes of the battery as Turtle declarations.
	 *
	 * @return the resulting text
	 */
	private static String prefixes() {
		return Harness.PREFIXES.replaceAll("(?m)^PREFIX (\\S+) (<[^>]+>)$", "@prefix $1 $2 .");
	}

	// ---- integrity of the table

	/** Every line of ragionatori-attesi.tsv names an existing case (or deletion run) and a reasoner it runs on, with a valid reason. */
	@Test
	void expectedFailuresRefertoExistingCases() {
		Set<String> codes = new TreeSet<>();
		for (Class<?> suite : List.of(BaseReasonerBatteryTest.class, BaseReasonerNestingTest.class, BaseReasonerCounterpartsTest.class, BaseReasonerSelectionTest.class)) {
			for (Method method : suite.getDeclaredMethods()) {
				Matcher m = CASE_METHOD.matcher(method.getName());
				if (m.find()) {
					codes.add(m.group(1));
				}
			}
		}
		Set<String> deletions = new TreeSet<>();
		BaseReasonerDeletionTest.deletionRuns().forEach(run -> deletions.add(run.code() + "/" + run.profile()));
		BaseReasonerOutcome.expected().values().forEach(e -> {
			boolean known = e.code().startsWith("DEL-") ? deletions.contains(e.code() + "/" + e.reasoner()) : codes.contains(e.code());
			assertTrue(known, "ragionatori-attesi.tsv: unknown case " + e.code() + "/" + e.reasoner());
			assertTrue(e.reasoner().equals("-") || Arrays.stream(BaseReasoner.values()).anyMatch(r -> r.name().equals(e.reasoner())),
				"ragionatori-attesi.tsv: bad reasoner " + e.reasoner());
			assertTrue(e.reason().matches("limite-del-ragionatore|difetto-noto|non-realizzato"), "ragionatori-attesi.tsv: bad reason " + e.reason());
			assertNotEquals("", e.note().trim(), "ragionatori-attesi.tsv: " + e.code() + "/" + e.reasoner() + " has no note");
		});
	}
}
