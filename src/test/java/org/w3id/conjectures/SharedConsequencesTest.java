/*
 * SPDX-License-Identifier: MIT
 * SharedConsequencesTest.java - the graph of a shared world in the answer holds what is written and what the base reasoner derives from it alone.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3id.conjectures.batteria.Harness;
import org.w3id.conjectures.batteria.Profile;

/**
 * Requirement (the user, 2026-12-15: "if it is shared that Mammal is disjoint with Fish, it should be shared that Fish is disjoint with Mammal"): in the answer the graph
 * of a shared world shows the content written and what the base reasoner derives from that content alone; what a world derives by joining the shared content with other statements stays
 * in that world. Nothing else changes: the worlds receive the content as written and reason once on it and on what they have; the shared world gets nothing from the reality or from the
 * other worlds; two shared worlds do not meet; the answer after an update is the one of the data loaded from scratch; an evaluation that does not read the graph does no closure for it.
 * Plain tests through SPARQL on the public interface, with RDFS, OWL Micro, Mini and Full; the counters are those of {@link EvaluationStats}.
 */
class SharedConsequencesTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	/** The base reasoners of the dec, with the profile of the harness that wraps them. */
	enum Backend {
		RDFS(Profile.IR, ReasonerRegistry::getRDFSReasoner, false, true),
		MICRO(Profile.IO, ReasonerRegistry::getOWLMicroReasoner, true, true),
		MINI(Profile.IO, ReasonerRegistry::getOWLMiniReasoner, true, false),
		FULL(Profile.IO, ReasonerRegistry::getOWLReasoner, true, false);

		private final Profile profile;
		private final Supplier<Reasoner> reasoner;
		final boolean owl;
		/** Whether one run of the backend writes the transitive {@code rdfs:subClassOf} (OWL Mini and Full of Jena keep it in a cache that a listing does not give: the typing it makes is there). */
		final boolean transitiveSubclasses;

		Backend(Profile profile, Supplier<Reasoner> reasoner, boolean owl, boolean transitiveSubclasses) {
			this.profile = profile;
			this.reasoner = reasoner;
			this.owl = owl;
			this.transitiveSubclasses = transitiveSubclasses;
		}

		Harness harness() {
			return Harness.withReasoner(profile, reasoner.get(), name());
		}
	}

	private static String t(String triple) {
		return triple + " .\n";
	}

	private static String world(String name, String... lines) {
		return name + " {\n" + String.join("", lines) + "}\n";
	}

	private static final String DISJOINT = t(":S a dec:sharedWorld") + world(":S", t(":Mammal owl:disjointWith :Fish"));
	private static final String TREE = t(":S a dec:sharedWorld")
		+ world(":S", t(":rex a :Dog"), t(":Dog rdfs:subClassOf :Mammal"), t(":Mammal rdfs:subClassOf :Animal"), t(":Animal rdfs:subClassOf :Being"));

	private static boolean in(Harness h, String graph, String triple) {
		return h.inWorld(graph, triple);
	}

	/** The disjointness is symmetric in the shared world, in the profiles that have it; the written statement stays. */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void disjointnessIsSymmetric(Backend backend) {
		Harness h = backend.harness().load(DISJOINT);
		assertTrue(in(h, ":S", ":Mammal owl:disjointWith :Fish"), "as written");
		assertEquals(backend.owl, in(h, ":S", ":Fish owl:disjointWith :Mammal"), "the symmetric statement is a consequence of the content, in the profiles that have it");
	}

	/** What the content implies is in the shared world, with every reasoner, and the backend's own vocabulary is not written. */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void theTypesFollowTheSubclasses(Backend backend) {
		Harness h = backend.harness().load(TREE);
		assertTrue(in(h, ":S", ":rex a :Mammal"));
		assertTrue(in(h, ":S", ":rex a :Animal"));
		assertTrue(in(h, ":S", ":rex a :Being"));
		assertTrue(in(h, ":S", ":rex a :Dog"), "as written");
		assertTrue(in(h, ":S", ":Dog rdfs:subClassOf :Mammal"), "as written");
		assertEquals(backend.transitiveSubclasses, in(h, ":S", ":Dog rdfs:subClassOf :Being"), "the transitive subclass, where one run of the backend writes it");
		assertFalse(in(h, ":S", ":Dog rdfs:subClassOf :Dog"), "a tautology is the backend's, not a consequence of the content");
		assertFalse(in(h, ":S", ":rex a rdfs:Resource"));
		assertEquals(Set.of(), h.rows("SELECT ?s ?p ?o WHERE { GRAPH :S { ?s ?p ?o FILTER (STRSTARTS(STR(?s), 'http://www.w3.org/') || isBlank(?s) || isBlank(?o)) } }"), "nothing of the vocabulary of the backend");
	}

	/**
	 * What the reality or another world says does not enter the closure of the shared world: the shared graph holds the consequences of its content alone, while the world that receives
	 * it and the reality, which receives that world, derive from the join.
	 */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void nothingFromTheReality(Backend backend) {
		Harness h = backend.harness().load(t(":sa a dec:epistemicPredicate") + t(":Ugo :sa :E") + t(":Vertebrate rdfs:subClassOf :Animal") + t(":S a dec:sharedWorld")
			+ world(":S", t(":rex a :Dog"), t(":Dog rdfs:subClassOf :Mammal"), t(":Mammal rdfs:subClassOf :Vertebrate"), t(":Vertebrate rdfs:subClassOf :Being")) + world(":E", t(":Vertebrate rdfs:subClassOf :Chordate")));
		assertTrue(in(h, ":S", ":rex a :Vertebrate"), "its own consequence");
		assertTrue(in(h, ":S", ":rex a :Being"));
		assertFalse(in(h, ":S", ":rex a :Animal"), "the reality says Animal: it stays out of the shared world");
		assertFalse(in(h, ":S", ":rex a :Chordate"), "what a world says stays out of it");
		assertFalse(in(h, ":S", ":Vertebrate rdfs:subClassOf :Chordate"));
		assertTrue(in(h, ":E", ":rex a :Chordate"), "the world joins what it receives and what it says");
		h.expectRoot(":rex a :Animal", true);
		h.expectRoot(":rex a :Chordate", true);
	}

	/** Two shared worlds of the same context do not meet: each shows the consequences of its own content, and the world that receives both joins them. */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void twoSharedWorldsDoNotMeet(Backend backend) {
		Harness h = backend.harness().load(t(":crede a dec:doxasticPredicate") + t(":Ugo :crede :W") + t(":S1 a dec:sharedWorld") + t(":S2 a dec:sharedWorld")
			+ world(":S1", t(":x a :A"), t(":A rdfs:subClassOf :B"), t(":B rdfs:subClassOf :C")) + world(":S2", t(":z a :C"), t(":C rdfs:subClassOf :D"), t(":D rdfs:subClassOf :E")) + world(":W", t(":w a :A")));
		assertTrue(in(h, ":S1", ":x a :C"));
		assertTrue(in(h, ":S2", ":z a :E"));
		assertFalse(in(h, ":S1", ":x a :D"));
		assertFalse(in(h, ":S2", ":x a :E"));
		assertFalse(in(h, ":S2", ":z a :A"));
		assertTrue(in(h, ":W", ":x a :E"), "the world joins both shared worlds");
		assertTrue(in(h, ":W", ":w a :E"));
	}

	/** A shared world whose content derives nothing is the one that was written, with every reasoner. */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void noConsequencesNothingChanges(Backend backend) {
		Harness h = backend.harness().load(t(":S a dec:sharedWorld") + world(":S", t(":Dog :likes :Bone"), t(":Bone :hardness :High")));
		assertEquals(Set.of("?s=urn:example:Dog ?p=urn:example:likes ?o=urn:example:Bone", "?s=urn:example:Bone ?p=urn:example:hardness ?o=urn:example:High"),
			h.rows("SELECT ?s ?p ?o WHERE { GRAPH :S { ?s ?p ?o } }"));
	}

	private static final String WORLDS = t(":sa a dec:epistemicPredicate") + t(":crede a dec:doxasticPredicate") + t(":Ugo :sa :E") + t(":Ugo :crede :D") + t(":Mammal rdfs:subClassOf :Animal")
		+ t(":S a dec:sharedWorld") + world(":S", t(":fido a :Dog"), t(":Dog rdfs:subClassOf :Mammal"), t(":Mammal rdfs:subClassOf :Vertebrate"), t(":Mammal owl:disjointWith :Fish"))
		+ world(":E", t(":rex a :Dog")) + world(":D", t(":tom a :Dog"));

	private static final String READ_WORLDS = "SELECT ?g ?s ?p ?o WHERE { { GRAPH :E { ?s ?p ?o } BIND (:E AS ?g) } UNION { GRAPH :D { ?s ?p ?o } BIND (:D AS ?g) } }";
	private static final String READ_REALITY = "SELECT ?s ?p ?o WHERE { ?s ?p ?o }";

	/** The worlds and the reality are the same whether or not the graph of the shared world is read, and the same as when the consequences are written in the shared world (the round trip). */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void theWorldsDoNotChange(Backend backend) {
		Harness h = backend.harness().load(WORLDS);
		Set<String> worlds = h.rows(READ_WORLDS);
		Set<String> reality = h.rows(READ_REALITY);
		Set<String> shared = h.rows("SELECT ?s ?p ?o WHERE { GRAPH :S { ?s ?p ?o } }");
		assertTrue(shared.contains("?s=urn:example:fido ?p=http://www.w3.org/1999/02/22-rdf-syntax-ns#type ?o=urn:example:Vertebrate"), "the consequence is in the shared world");
		assertEquals(worlds, h.rows(READ_WORLDS), "the worlds after reading the shared world");
		assertEquals(reality, h.rows(READ_REALITY), "the reality after reading the shared world");
		// the shared world as the answer gives it, loaded in a new dataset: the consequences are now written, and every world is the same
		Harness again = backend.harness().load(t(":sa a dec:epistemicPredicate") + t(":crede a dec:doxasticPredicate") + t(":Ugo :sa :E") + t(":Ugo :crede :D") + t(":Mammal rdfs:subClassOf :Animal")
			+ t(":S a dec:sharedWorld") + world(":S", shared.stream().map(SharedConsequencesTest::asTriple).toArray(String[]::new)) + world(":E", t(":rex a :Dog")) + world(":D", t(":tom a :Dog")));
		assertEquals(worlds, again.rows(READ_WORLDS), "the worlds when the shared world is loaded as it was answered");
		assertEquals(reality, again.rows(READ_REALITY), "the reality when the shared world is loaded as it was answered");
		assertEquals(shared, again.rows("SELECT ?s ?p ?o WHERE { GRAPH :S { ?s ?p ?o } }"), "the shared world as answered is a fixed point");
	}

	/** A row of {@code ?s ?p ?o} as a triple of full IRIs. */
	private static String asTriple(String row) {
		String[] parts = row.split(" ");
		return "<" + parts[0].substring(3) + "> <" + parts[1].substring(3) + "> <" + parts[2].substring(3) + "> .\n";
	}

	/** An update of the shared world gives the answer of the data loaded from scratch, with the graph read before and after. */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void incremental(Backend backend) {
		Harness h = backend.harness().load(TREE);
		assertTrue(in(h, ":S", ":rex a :Being"));
		h.load(world(":S", t(":Being rdfs:subClassOf :Thing")));
		assertTrue(in(h, ":S", ":rex a :Thing"), "an added statement gives its consequences");
		h.remove(world(":S", t(":Animal rdfs:subClassOf :Being")));
		assertFalse(in(h, ":S", ":rex a :Being"), "a deleted statement takes its consequences with it");
		assertFalse(in(h, ":S", ":rex a :Thing"));
		assertTrue(in(h, ":S", ":rex a :Animal"));
		Harness scratch = backend.harness().load(t(":S a dec:sharedWorld") + world(":S", t(":rex a :Dog"), t(":Dog rdfs:subClassOf :Mammal"), t(":Mammal rdfs:subClassOf :Animal"), t(":Being rdfs:subClassOf :Thing")));
		assertEquals(scratch.rows("SELECT ?s ?p ?o WHERE { GRAPH :S { ?s ?p ?o } }"), h.rows("SELECT ?s ?p ?o WHERE { GRAPH :S { ?s ?p ?o } }"), "as loaded from scratch");
	}

	/** The counters of the closures of an evaluation of {@code data}, after a read of {@code query}, and after the graph of the shared world was read too. */
	private record Counts(long closures, long runs, long shared, long visits) {
		static Counts of(DecDataset dataset) {
			EvaluationStats stats = stats(dataset);
			return new Counts(stats.total(EvaluationStats.Counter.CLOSURES), stats.total(EvaluationStats.Counter.BACKEND_RUNS), stats.total(EvaluationStats.Counter.SHARED_CLOSURES),
				stats.total(EvaluationStats.Counter.VISITS));
		}
	}

	static EvaluationStats stats(DecDataset dataset) {
		dataset.begin(ReadWrite.READ);
		try {
			return dataset.evaluation().stats();
		} finally {
			dataset.end();
		}
	}

	/** An evaluation that does not read the graph does what it did: no closure for the shared world; the read of the graph makes one, once, whoever and however many times reads it. */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void aReadThatDoesNotReadTheSharedWorldDoesNoClosureForIt(Backend backend) {
		Harness h = backend.harness().load(WORLDS);
		DecDataset dataset = (DecDataset) h.dataset();
		// the reality, a world, and a list of the graph names that does not read their content
		h.rows(READ_REALITY);
		h.rows(READ_WORLDS);
		h.rows("SELECT ?g WHERE { GRAPH ?g { } }");
		h.ask("ASK { GRAPH :S { } }");
		h.askGraph(":E", ":rex a :Dog");
		Counts before = Counts.of(dataset);
		assertEquals(0, before.shared, "no closure for the shared world while nobody reads it");
		h.askGraph(":S", ":fido a :Vertebrate");
		Counts once = Counts.of(dataset);
		assertEquals(1, once.shared, "one closure for the shared world");
		assertTrue(once.closures >= before.closures + 1 || backend == Backend.RDFS, "the closure of the content is a closure of the backend");
		assertEquals(before.visits, once.visits, "no world was visited more for it");
		h.rows("SELECT ?s ?p ?o WHERE { GRAPH :S { ?s ?p ?o } }");
		h.rows("SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }");
		assertEquals(once, Counts.of(dataset), "read again, by name or in the list that goes through it: nothing more is made");
	}

	/** A list of the graphs that goes through the shared graph reads it. */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void aListThatGoesThroughItReadsIt(Backend backend) {
		Harness h = backend.harness().load(WORLDS);
		DecDataset dataset = (DecDataset) h.dataset();
		Set<String> rows = h.rows("SELECT ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } FILTER (?g = :S) }");
		assertTrue(rows.contains("?s=urn:example:fido ?p=http://www.w3.org/1999/02/22-rdf-syntax-ns#type ?o=urn:example:Vertebrate"));
		assertEquals(1, Counts.of(dataset).shared);
	}

	/** Many readers at once: one closure, and every reader sees the same graph. */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void manyReadersAtOnce(Backend backend) throws Exception {
		Harness h = backend.harness().load(WORLDS);
		DecDataset dataset = (DecDataset) h.dataset();
		int readers = 8;
		ExecutorService pool = Executors.newFixedThreadPool(readers);
		try {
			List<Future<Set<String>>> answers = new ArrayList<>();
			for (int i = 0; i < readers; i++) {
				answers.add(pool.submit(() -> h.rows("SELECT ?s ?p ?o WHERE { GRAPH :S { ?s ?p ?o } }")));
			}
			Set<String> first = answers.get(0).get(120, TimeUnit.SECONDS);
			for (Future<Set<String>> answer : answers) {
				assertEquals(first, answer.get(120, TimeUnit.SECONDS));
			}
			assertTrue(first.contains("?s=urn:example:fido ?p=http://www.w3.org/1999/02/22-rdf-syntax-ns#type ?o=urn:example:Vertebrate"));
		} finally {
			pool.shutdownNow();
		}
		assertEquals(1, Counts.of(dataset).shared, "one closure for eight readers");
	}

	/** A shared world declared in a context other than the reality is not a graph of the reality's context: the graph of that name is as before, with no consequences. */
	@ParameterizedTest
	@EnumSource(Backend.class)
	void aWorldThatIsNotSharedHasNoConsequencesInItsGraph(Backend backend) {
		Harness h = backend.harness().load(t(":crede a dec:doxasticPredicate") + t(":Ugo :crede :W") + world(":W", t(":rex a :Dog"), t(":Dog rdfs:subClassOf :Mammal"), t(":Mammal rdfs:subClassOf :Animal")));
		assertTrue(in(h, ":W", ":rex a :Animal"), "a world infers, as before");
		assertEquals(0, Counts.of((DecDataset) h.dataset()).shared, "no closure for a graph that is not a shared world");
	}
}
