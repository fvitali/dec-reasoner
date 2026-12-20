/*
 * SPDX-License-Identifier: MIT
 * NestingRulesAcceptanceTest.java - systematic acceptance battery of nesting, with the oracle taken only from the rules of the user.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Nesting is the keystone of the 2.0 (the user): this battery tries every pair of types, container by nested world, and the
 * significant chains of three levels. The expectations come only from the rules of the user, never from the code:
 * <ul>
 * <li>the permeation stops at the level that defines the world; for a nested world the reality of reference is the
 * effective content of its container;</li>
 * <li>a nested epistemic world gives to its container, and the content goes on up only while the chain is epistemic;</li>
 * <li>a nested conjecture receives its container, with what the container receives, not the reality (F6);</li>
 * <li>a nested belief receives nothing from the container and gives nothing to it, only the shared worlds valid at its point;</li>
 * <li>a nested verbatim world exchanges nothing;</li>
 * <li>a shared world is epistemic: it gives as far as the level that holds it, and to the reality if the chain is
 * epistemic; it is shared by the worlds of that level;</li>
 * <li>the work goes from the inside to the outside: a conjecture inside a piece of knowledge receives from it, reasons
 * and gives nothing back, and the reality receives the knowledge, with the citation of the conjecture, but not the conjecture;</li>
 * <li>the principle of one level (an exchange is always with the container or with what is contained,
 * and goes further only as far as the container itself exchanges);</li>
 * <li>{@code docs/architettura.md}, default graph: a verbatim world does not receive, does not infer and does not give; every
 * other type infers ({@code reasoner/ARCHITETTURA.md}, table of the inference).</li>
 * </ul>
 *
 * <p>The scene of two levels: the reality knows a cat, Felix, and that cats are pets; Alice cites the container, the Gazette
 * (a canary, Tweety, and that animals are living things); in the Gazette Bruno cites the nested world, the Tribune (a dog, Rex,
 * and that dogs are animals, so that the Tribune infers that Rex is an animal). For each pair the table of {@link #TABLE} says
 * where the fact of the nested world and its RDFS inference go, where the fact of the container and of the reality go, and whether
 * the reality stays intact. The pair is written four times: all graphs with a name; both worlds without a name (rdf-star); a
 * container with a name and a nested triple term; a container with a name and a nested reification. The chains of three levels
 * add a parrot, Polly, in the first container.
 *
 * <p>Cases that the rules do not decide, and that the table marks {@code O} (open) and does not test:
 * <ul>
 * <li>whether a conjecture nested in an epistemic or shared container receives the reality through it (what an epistemic or
 * shared world receives is decided: nothing, the permeation goes only from the inside to the outside, tested by
 * {@code PermeationOnlyOutwardsTest}; the column of the reality in the nested world of those rows stays open until the
 * conjecture rule of that column is restated in the same terms);</li>
 * <li>a nested shared world: it has no address of its own, so its content is observed only in the container and in the reality;
 * and whether a belief nested in a shared container receives that container as a "shared valid at that point";</li>
 * <li>whether the content of a nested shared world that rises to the reality is shared by the worlds of the level of the reality;</li>
 * <li>delusion, disagreement and incoherence of the nested worlds: not in this battery.</li>
 * </ul>
 *
 * <p>Decided since the table was written, and no longer open: the verbatim as a container (the user: "verbatim is not
 * to report the text string, but to generate the right RDF triple in correspondence AND THEN NOT GO ON WITH THE INFERENCES"). The
 * citations inside a verbatim world are not followed to infer: the worlds it cites hold what is written, with no deduction, and
 * nothing goes up from them into the verbatim world or down to them from it. The rows of the verbatim container (V in the first
 * column) say it, and {@code VerbatimNoInferenceTest} checks it triple by triple with a belief, a knowledge with a subclass rule
 * and a verbatim nested in a knowledge.
 *
 * <p>The citation that the reality receives with an epistemic container is observed as the plain triple
 * {@code :Bruno <predicate> ?x} in the reality; the rules do not say in which form the answer shows it for a world without a
 * name, so a red of that column in the rdf-star styles is to be read with that doubt (in the named style it is not in doubt).
 *
 * <p>Plain tests through SPARQL on the public interface, with the RDFS profile. Every row is a case; a case checks all its
 * observations and reports all the reds together.
 */
class NestingRulesAcceptanceTest {
	/** The types of world, with the governing predicate that the {@code GOV} declarations give them (a shared world has none: it is declared by type). */
	enum Kind {
		EPISTEMIC(":knows"), DOXASTIC(":believes"), CONJECTURAL(":supposes"), VERBATIM(":quotes"), SHARED(null);

		/** The governing predicate in the data, or null for the shared world. */
		final String predicate;

		Kind(String predicate) {
			this.predicate = predicate;
		}

		/** The lower case name, for the names of the cases. */
		String label() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** What a rule says about an observation: present, absent, or not decided (not tested). */
	enum Is { YES, NO, OPEN }

	/** The four ways to write the same two levels. */
	enum Style { NAMED, NAMELESS, TRIPLE_TERM_IN_NAMED, REIFICATION_IN_NAMED }

	// the short names of the table below
	private static final Kind E = Kind.EPISTEMIC;
	private static final Kind D = Kind.DOXASTIC;
	private static final Kind C = Kind.CONJECTURAL;
	private static final Kind V = Kind.VERBATIM;
	private static final Kind S = Kind.SHARED;
	private static final Is Y = Is.YES;
	private static final Is N = Is.NO;
	private static final Is O = Is.OPEN;

	// the facts of the scene
	private static final String DOG = ":Rex a :Dog";
	private static final String ANIMAL = ":Rex a :Animal";
	private static final String LIVING = ":Rex a :LivingThing";
	private static final String TWEETY = ":Tweety a :Canary";
	private static final String POLLY = ":Polly a :Parrot";
	private static final String FELIX_CAT = ":Felix a :Cat";
	private static final String FELIX_PET = ":Felix a :Pet";
	private static final String CAT_RULE = ":Cat rdfs:subClassOf :Pet";
	private static final String DOG_RULE = ":Dog rdfs:subClassOf :Animal";
	private static final String ANIMAL_RULE = ":Animal rdfs:subClassOf :LivingThing";
	private static final Map<String, List<String>> FACTS = Map.of("rex", List.of(DOG, ANIMAL), "dog", List.of(DOG), "animal", List.of(ANIMAL),
		"tweety", List.of(TWEETY), "polly", List.of(POLLY), "felix", List.of(FELIX_CAT, FELIX_PET));

	// the rules, for the messages of the reds
	private static final String RULE_INFERS = "verbatim does not infer, the other types do (inference by type)";
	private static final String RULE_TO_CONTAINER = "an epistemic or shared nested world gives to its container; conjectural, doxastic and verbatim give nothing";
	private static final String RULE_TO_REALITY = "what is given goes on up only while the chain is epistemic";
	private static final String RULE_CONTAINER_TO_REALITY = "an epistemic or shared container gives to the reality; doxastic, conjectural and verbatim containers do not";
	private static final String RULE_CITATION = "the reality receives the knowledge together with the citation of the world nested in it; a container that does not give shows nothing";
	private static final String RULE_REALITY_TO_NESTED = "a nested conjecture receives its container and what the container receives, not the reality (F6); a nested belief receives nothing from its container; a verbatim nothing";
	private static final String RULE_CONTAINER_TO_NESTED = "a nested conjecture receives its container; a nested belief nothing from it; a verbatim nothing";
	private static final String RULE_SCHEMA_TO_NESTED = "a nested conjecture receives its container and reasons on what it received; a belief or a verbatim receives nothing, so the schema of the container does not reach the nested world";

	/** One case of two levels: what the rules say about each observation of the pair (container, nested). */
	record Row(Kind container, Kind nested, Is infers, Is toContainer, Is toReality, Is containerToReality, Is citationInReality,
		Is realityToNested, Is containerToNested, Is schemaToNested) {
		@Override
		public String toString() {
			return nested.label() + " inside " + container.label();
		}
	}

	/**
	 * The oracle of the pairs. Columns, after the two types:
	 * infers = Rex is an animal in the nested world (own subclass rule); toContainer = Rex is a dog and an animal in the container;
	 * toReality = the same in the reality; containerToReality = Tweety is a canary in the reality; citationInReality = the reality
	 * holds the citation of the nested world by Bruno; realityToNested = Felix is a cat and a pet in the nested world;
	 * containerToNested = Tweety is a canary in the nested world; schemaToNested = Rex is a living thing in the nested world
	 * (the rule on animals is written in the container, the animal is inferred in the nested world).
	 * Y = the rules say present, N = the rules say absent, O = not decided.
	 */
	static final List<Row> TABLE = List.of(
		// E in E: the nested knowledge gives to the container, which gives to the reality: the chain is epistemic. What an epistemic world receives is not decided.
		new Row(E, E, Y, Y, Y, Y, Y, O, O, O),
		// D in E: a nested belief gives nothing and receives nothing from its container; the container still gives its own content to the reality.
		new Row(E, D, Y, N, N, Y, Y, N, N, N),
		// C in E: the conjecture receives the knowledge and gives nothing back; the reality receives the knowledge with the citation. Whether the knowledge receives the reality is not decided.
		new Row(E, C, Y, N, N, Y, Y, O, Y, Y),
		// V in E: nothing is exchanged and the verbatim world does not infer; the knowledge gives its own content.
		new Row(E, V, N, N, N, Y, Y, N, N, N),
		// S in E: the shared world gives to the container and, the chain being epistemic, to the reality. Its own occurrence cannot be addressed.
		new Row(E, S, O, Y, Y, Y, O, O, O, O),
		// E in D: a belief receives what its nested knowledge gives (the example N3) and stops there: a doxastic container does not give to the reality.
		new Row(D, E, Y, Y, N, N, N, O, O, O),
		// D in D: nobody gives and nobody receives.
		new Row(D, D, Y, N, N, N, N, N, N, N),
		// C in D: the conjecture receives the belief and not the reality, because the belief does not receive it.
		new Row(D, C, Y, N, N, N, N, N, Y, Y),
		// V in D.
		new Row(D, V, N, N, N, N, N, N, N, N),
		// S in D: the shared world is epistemic, so it gives to the belief that holds it, but the belief does not give to the reality.
		new Row(D, S, O, Y, N, N, O, O, O, O),
		// E in C: a conjecture receives what its nested knowledge gives; it gives nothing to the reality. What the knowledge receives is not decided.
		new Row(C, E, Y, Y, N, N, N, O, O, O),
		// D in C: the nested belief receives nothing, not even from the conjecture that receives the reality.
		new Row(C, D, Y, N, N, N, N, N, N, N),
		// C in C: the nested conjecture receives the container with what the container receives, i.e. the reality (the chain goes back to the reality only through conjectures).
		new Row(C, C, Y, N, N, N, N, Y, Y, Y),
		// V in C.
		new Row(C, V, N, N, N, N, N, N, N, N),
		// S in C: the shared world gives to the conjecture that holds it; the conjecture gives nothing to the reality.
		new Row(C, S, O, Y, N, N, O, O, O, O),
		// the verbatim container: the worlds it cites are as written, with no inference and no exchange with it, with the reality or with each other.
		new Row(V, E, N, N, N, N, N, N, N, N),
		new Row(V, D, N, N, N, N, N, N, N, N),
		new Row(V, C, N, N, N, N, N, N, N, N),
		new Row(V, V, N, N, N, N, N, N, N, N),
		new Row(V, S, O, O, N, N, O, O, O, O),
		// E in S: a shared container is not a cognitive world and receives nothing, so it does not hold what its nested knowledge gives; it is as written.
		// What reaches the reality from the nested knowledge is left as it was observed (the declaration is valid in the reality as written).
		new Row(S, E, Y, N, Y, Y, O, O, O, O),
		// D in S: the nested belief gives nothing; the shared container gives its own content to the reality. Whether the shared container counts as "a shared valid at that point" for the belief is not decided.
		new Row(S, D, Y, N, N, Y, O, N, O, O),
		// C in S: the conjecture receives its container, the shared world; what the shared world receives is not decided.
		new Row(S, C, Y, N, N, Y, O, O, Y, Y),
		// V in S.
		new Row(S, V, N, N, N, Y, O, N, N, N),
		// S in S: a shared world nested in a shared world is a fragment, as written: neither of them receives the other.
		new Row(S, S, O, N, Y, Y, O, O, O, O));

	private static Stream<Arguments> named() {
		return TABLE.stream().map(Arguments::of);
	}

	private static Stream<Arguments> nameless() {
		return TABLE.stream().filter(row -> row.container() != S && row.nested() != S).map(Arguments::of);
	}

	private static Stream<Arguments> nestedWithoutName() {
		return TABLE.stream().filter(row -> row.nested() != S).map(Arguments::of);
	}

	/** Both worlds are graphs with a name, cited by the governing statements (and the shared ones declared by type). */
	@ParameterizedTest(name = "named: {0}")
	@MethodSource("named")
	void twoNamedWorlds(Row row) {
		verify(Style.NAMED, row);
	}

	/** Both worlds without a name: rdf-star citations, the nested triple terms inside the triple terms of the container. */
	@ParameterizedTest(name = "rdf-star in rdf-star: {0}")
	@MethodSource("nameless")
	void twoWorldsWithoutName(Row row) {
		verify(Style.NAMELESS, row);
	}

	/** The container is a graph with a name, the nested world a triple term cited in it. */
	@ParameterizedTest(name = "triple terms in a graph: {0}")
	@MethodSource("nestedWithoutName")
	void aTripleTermNestedInANamedWorld(Row row) {
		verify(Style.TRIPLE_TERM_IN_NAMED, row);
	}

	/** The container is a graph with a name, the nested world a reification cited and described in it. */
	@ParameterizedTest(name = "reifications in a graph: {0}")
	@MethodSource("nestedWithoutName")
	void aReificationNestedInANamedWorld(Row row) {
		verify(Style.REIFICATION_IN_NAMED, row);
	}

	// ---- the scene of two levels

	/**
	 * The two levels written in one of the four styles. The reality cites the Gazette (a shared container is declared by type
	 * instead); the Gazette cites the Tribune (a shared nested world, again, by type).
	 */
	private static String data(Style style, Kind container, Kind nested) {
		String reality = GOV + t(FELIX_CAT) + t(CAT_RULE);
		if (style == Style.NAMELESS) {
			String alice = ":Alice " + container.predicate + " << ";
			String bruno = ":Bruno " + nested.predicate + " << ";
			return reality + t(alice + TWEETY + " >>") + t(alice + ANIMAL_RULE + " >>") + t(alice + bruno + DOG + " >> >>") + t(alice + bruno + DOG_RULE + " >> >>");
		}
		reality += container == S ? t(":gazetteWorld a dec:sharedWorld") : t(":Alice " + container.predicate + " :gazetteWorld");
		String bruno = ":Bruno " + nested.predicate;
		String inside = switch (style) {
			case NAMED -> nested == S ? t(":tribuneWorld a dec:sharedWorld") : t(bruno + " :tribuneWorld");
			case TRIPLE_TERM_IN_NAMED -> t(bruno + " << " + DOG + " >>") + t(bruno + " << " + DOG_RULE + " >>");
			default -> t(bruno + " :statementOne") + t(":statementOne a rdf:Statement") + t(":statementOne rdf:subject :Rex")
				+ t(":statementOne rdf:predicate rdf:type") + t(":statementOne rdf:object :Dog")
				+ t(bruno + " :statementTwo") + t(":statementTwo a rdf:Statement") + t(":statementTwo rdf:subject :Dog")
				+ t(":statementTwo rdf:predicate rdfs:subClassOf") + t(":statementTwo rdf:object :Animal");
		};
		String gazette = world(":gazetteWorld", t(TWEETY), t(ANIMAL_RULE), inside);
		return style == Style.NAMED ? reality + gazette + world(":tribuneWorld", t(DOG), t(DOG_RULE)) : reality + gazette;
	}

	/**
	 * Where a triple is in the nested world, or an error if the world cannot be found. The nested world is one of the
	 * counterparts, reached the way the contract says: through the attributions, never by its name.
	 */
	private static Predicate<String> nestedObserver(Harness h, Style style, Kind container, Kind nested) {
		if (style == Style.NAMELESS) {
			return triple -> h.ask("ASK { GRAPH dec:counterparts { ?c dec:counterpartOf << " + DOG + " >> } GRAPH ?c { " + triple + " } }");
		}
		if (style == Style.NAMED) {
			String lead = container == S ? "GRAPH :gazetteWorld { :Bruno " + nested.predicate + " ?n }"
				: ":Alice " + container.predicate + " ?c . GRAPH ?c { :Bruno " + nested.predicate + " ?n }";
			return triple -> h.ask("ASK { " + lead + " GRAPH ?n { " + triple + " } }");
		}
		String counterpart = h.citedIn(":gazetteWorld", ":Bruno " + nested.predicate);
		return triple -> h.askGraph("<" + counterpart + ">", triple);
	}

	private static void verify(Style style, Row row) {
		Harness h = Harness.fresh(Profile.IR).load(data(style, row.container(), row.nested()));
		List<Executable> checks = new ArrayList<>();
		Predicate<String> inReality = h::inRoot;
		// the reality is intact: its own facts and their consequences stay
		expectEach(checks, Y, "the reality keeps what it says", inReality, FELIX_CAT, FELIX_PET, CAT_RULE);
		expectEach(checks, row.toReality(), RULE_TO_REALITY, inReality, DOG, ANIMAL);
		if (row.toReality() == N) {
			expectEach(checks, N, RULE_TO_REALITY + "; nothing of the nested world reaches the reality, consequences included", inReality, LIVING);
		}
		expectEach(checks, row.containerToReality(), RULE_CONTAINER_TO_REALITY, inReality, TWEETY);
		if (row.nested().predicate != null) {
			expect(checks, row.citationInReality(), RULE_CITATION, () -> h.askRoot(":Bruno " + row.nested().predicate + " ?x"));
		}
		if (style != Style.NAMELESS) {
			Predicate<String> inContainer = triple -> h.inWorld(":gazetteWorld", triple);
			expectEach(checks, row.toContainer(), RULE_TO_CONTAINER, inContainer, DOG, ANIMAL);
		}
		// a shared container has no counterparts: the worlds cited in it by a triple term or a reification stay as written and none is a world to look at
		boolean counterpartsInContainer = !(row.container() == S && (style == Style.TRIPLE_TERM_IN_NAMED || style == Style.REIFICATION_IN_NAMED));
		if (row.container() != V && row.nested() != S && counterpartsInContainer) {
			try {
				Predicate<String> inNested = nestedObserver(h, style, row.container(), row.nested());
				expectEach(checks, Y, "the nested world holds what it declares", inNested, DOG);
				expectEach(checks, row.infers(), RULE_INFERS, inNested, ANIMAL);
				expectEach(checks, row.realityToNested(), RULE_REALITY_TO_NESTED, inNested, FELIX_CAT, FELIX_PET);
				expectEach(checks, row.containerToNested(), RULE_CONTAINER_TO_NESTED, inNested, TWEETY);
				expectEach(checks, row.schemaToNested(), RULE_SCHEMA_TO_NESTED, inNested, LIVING);
			} catch (AssertionError lookup) {
				checks.add(() -> {
					throw lookup;
				});
			}
		}
		assertAll(style + " " + row, checks);
	}

	/** Adds one check for each triple: present when the rule says {@code YES}, absent when it says {@code NO}, nothing when it is open. */
	private static void expectEach(List<Executable> checks, Is expected, String rule, Predicate<String> world, String... triples) {
		for (String triple : triples) {
			expect(checks, expected, rule + ": " + triple, () -> world.test(triple));
		}
	}

	private static void expect(List<Executable> checks, Is expected, String message, BooleanSupplier observed) {
		if (expected != Is.OPEN) {
			String sentence = (expected == Is.YES ? "must be present. " : "must be absent. ") + message;
			checks.add(() -> assertEquals(expected == Is.YES, observed.getAsBoolean(), sentence));
		}
	}

	// ---- the nested shared world is shared by the worlds of its level

	/**
	 * a shared world nested in a container gives to it and is shared by the worlds of that
	 * level: a belief and a conjecture of the container receive it, a verbatim does not (it exchanges nothing); a belief of
	 * the reality, a level above, does not, because the shared world lives in the container. With a doxastic container nothing
	 * goes up to the reality; with an epistemic one the content of the shared world rises to the reality.
	 */
	@ParameterizedTest(name = "shared world in a {0} container")
	@MethodSource("containersOfTheSharedWorld")
	void aNestedSharedWorldIsSharedByTheSiblingsOfItsLevel(Kind container) {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Alice " + container.predicate + " :gazetteWorld") + t(":Dora :believes :outsideWorld")
			+ world(":gazetteWorld", t(TWEETY), t(":tribuneWorld a dec:sharedWorld"), t(":Bruno :believes :bystanderWorld"),
				t(":Carla :supposes :guessWorld"), t(":Erik :quotes :quoteWorld"))
			+ world(":tribuneWorld", t(DOG), t(DOG_RULE))
			+ world(":bystanderWorld", t(":Spot a :Terrier")) + world(":guessWorld", t(":Fido a :Poodle"))
			+ world(":quoteWorld", t(":Lassie a :Collie")) + world(":outsideWorld", t(":Buddy a :Beagle")));
		String inGazette = ":Alice " + container.predicate + " ?c . GRAPH ?c { ";
		Predicate<String> belief = triple -> h.ask("ASK { " + inGazette + ":Bruno :believes ?b } GRAPH ?b { " + triple + " } }");
		Predicate<String> conjecture = triple -> h.ask("ASK { " + inGazette + ":Carla :supposes ?b } GRAPH ?b { " + triple + " } }");
		Predicate<String> quotation = triple -> h.ask("ASK { " + inGazette + ":Erik :quotes ?b } GRAPH ?b { " + triple + " } }");
		Predicate<String> outside = triple -> h.ask("ASK { :Dora :believes ?b . GRAPH ?b { " + triple + " } }");
		List<Executable> checks = new ArrayList<>();
		expectEach(checks, Y, "the sibling belief holds what it declares", belief, ":Spot a :Terrier");
		expectEach(checks, Y, "a belief of the level receives the shared world", belief, DOG, ANIMAL);
		expectEach(checks, Y, "a conjecture of the level receives the shared world", conjecture, DOG, ANIMAL);
		expectEach(checks, N, "a verbatim world receives nothing", quotation, DOG, ANIMAL);
		expectEach(checks, Y, "the container holds the shared world, with its consequences", triple -> h.inWorld(":gazetteWorld", triple), DOG, ANIMAL);
		expectEach(checks, container == E ? Y : N, RULE_TO_REALITY, h::inRoot, DOG, ANIMAL);
		if (container == D) {
			expectEach(checks, N, "the shared world is shared by the worlds of its level, and a belief of the reality is a level above", outside, DOG, ANIMAL);
		}
		assertAll(container.label() + " container", checks);
	}

	private static Stream<Arguments> containersOfTheSharedWorld() {
		return Stream.of(Arguments.of(D), Arguments.of(E));
	}

	// ---- the example N3, with the data of the viewer

	/**
	 * N3 of the viewer, the doubt that started this battery: Bruno believes that Carla knows K. K must reach Bruno's world and stop
	 * there, not reach the reality. The graph of K is also a graph of the reality, where nobody cites it.
	 */
	@Test
	void whatCarlaKnowsInsideBrunosBeliefReachesBrunoAndStopsThere() {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Bruno :believes :brunoBelief")
			+ world(":brunoBelief", t(":Carla :knows :carlaKnowledge"))
			+ world(":carlaKnowledge", t(DOG), t(DOG_RULE)));
		List<Executable> checks = new ArrayList<>();
		expectEach(checks, Y, "Bruno believes what Carla knows, with its consequences", triple -> h.inWorld(":brunoBelief", triple), DOG, DOG_RULE, ANIMAL);
		expectEach(checks, N, "the belief does not give, so K stops at the belief", h::inRoot, DOG, DOG_RULE, ANIMAL);
		expect(checks, N, "the citation of Carla is inside the belief, which does not give to the reality", () -> h.askRoot(":Carla :knows ?k"));
		expect(checks, Y, "the reality knows that Bruno believes something", () -> h.askRoot(":Bruno :believes :brunoBelief"));
		assertAll("N3", checks);
	}

	// ---- the chains of three levels

	/** A chain of three levels: the type of each level, the rule that decides, and the expectations ({@code <level><+|-><fact>}). */
	record Chain(Kind first, Kind second, Kind third, String rule, List<String> expected) {
		@Override
		public String toString() {
			return third.label() + " in " + second.label() + " in " + first.label();
		}
	}

	private static Chain chain(Kind first, Kind second, Kind third, String rule, String... expected) {
		return new Chain(first, second, third, rule, List.of(expected));
	}

	/**
	 * The chains. Levels: R is the reality, L1 the container cited by the reality (the Gazette, with Polly), L2 the world cited
	 * in it (the Tribune, with Tweety), L3 the world cited in that (the Chronicle, with Rex and its rule). Facts: rex (a dog and an
	 * animal), dog, animal, tweety, polly, felix (a cat and a pet). Each line follows the rules level by level, from the inside
	 * to the outside: who gives to whom, and who receives from whom.
	 */
	private static Stream<Arguments> chains() {
		return Stream.of(
			// the knowledge of a knowledge inside a belief: the first two give, the belief receives and stops
			chain(D, E, E, "Rex and Tweety rise to the belief, which gives nothing",
				"L3+rex", "L2+rex", "L2+tweety", "L1+rex", "L1+tweety", "L1+polly", "R-rex", "R-tweety", "R-polly", "R+felix"),
			// a belief inside a knowledge inside a knowledge: the belief gives nothing and receives nothing, the knowledges rise to the reality
			chain(E, E, D, "the belief gives and receives nothing; Tweety and Polly rise to the reality",
				"L3+rex", "L3-tweety", "L3-polly", "L3-felix", "L2-rex", "L1-rex", "R-rex", "L2+tweety", "L1+tweety", "L1+polly", "R+tweety", "R+polly"),
			// everything epistemic: everything rises to the reality
			chain(E, E, E, "the chain is epistemic, everything rises to the reality",
				"L3+rex", "L2+rex", "L2+tweety", "L1+rex", "L1+tweety", "L1+polly", "R+rex", "R+tweety", "R+polly", "R+felix"),
			// conjectures all the way: each receives its container, which received the reality, and nothing goes up
			chain(C, C, C, "the reality goes down through the chain of conjectures, nothing goes up",
				"L3+rex", "L3+tweety", "L3+polly", "L3+felix", "L2+tweety", "L2+polly", "L2+felix", "L2-rex", "L1+polly", "L1+felix", "L1-rex", "L1-tweety",
				"R+felix", "R-rex", "R-tweety", "R-polly"),
			// a conjecture in a belief in a knowledge: the conjecture receives the belief only; the belief receives nothing; the knowledge gives to the reality (4, 2)
			chain(E, D, C, "the belief receives nothing from the knowledge; the conjecture receives the belief only",
				"L3+rex", "L3+tweety", "L3-polly", "L3-felix", "L2-polly", "L2-felix", "L2-rex", "L1-tweety", "L1-rex", "R+polly", "R-tweety", "R-rex", "R+felix"),
			// a knowledge in a belief in a knowledge: the knowledge gives to the belief, which stops it
			chain(E, D, E, "the knowledge gives to the belief; the belief gives nothing to the first knowledge",
				"L3+rex", "L2+rex", "L2-polly", "L2-felix", "L1-rex", "L1-tweety", "R-rex", "R-tweety", "R+polly", "R+felix"),
			// a knowledge in a conjecture in a knowledge: the conjecture receives the knowledge inside it and from the knowledge outside it, and gives nothing
			chain(E, C, E, "the nested knowledge gives to the conjecture; the conjecture receives its container and gives nothing",
				"L3+rex", "L2+rex", "L2+polly", "L1-rex", "L1-tweety", "R-rex", "R-tweety", "R+polly", "R+felix"),
			// beliefs all the way: no exchange at all
			chain(D, D, D, "nothing is given and nothing is received",
				"L3+rex", "L3-tweety", "L3-polly", "L3-felix", "L2-rex", "L2-polly", "L2-felix", "L1-rex", "L1-tweety", "R-rex", "R-tweety", "R-polly", "R+felix"),
			// knowledges inside a conjecture: they rise to the conjecture and no further; the conjecture receives the reality
			chain(C, E, E, "the content rises through the knowledges to the conjecture; the conjecture does not give to the reality",
				"L3+rex", "L2+rex", "L2+tweety", "L1+rex", "L1+tweety", "L1+polly", "L1+felix", "R-rex", "R-tweety", "R-polly", "R+felix"),
			// a verbatim inside two knowledges: it exchanges nothing and does not infer
			chain(E, E, V, "the verbatim world exchanges nothing and does not infer; the knowledges rise to the reality",
				"L3+dog", "L3-animal", "L3-tweety", "L3-polly", "L3-felix", "L2-dog", "L2-animal", "L1-dog", "R-dog", "R-animal", "R+tweety", "R+polly"),
			// a shared world inside two knowledges: it rises to the reality
			chain(E, E, S, "the shared world is epistemic and the chain is epistemic, so it reaches the reality",
				"L2+rex", "L1+rex", "R+rex", "R+tweety", "R+polly"),
			// a shared world inside a knowledge inside a belief: it rises as far as the belief and no further
			chain(D, E, S, "the shared world rises through the knowledge to the belief; the belief gives nothing",
				"L2+rex", "L1+rex", "R-rex", "R-tweety", "R-polly", "R+felix"),
			// a shared world inside a belief inside a knowledge: it rises to the belief and stops
			chain(E, D, S, "the shared world rises to the belief that holds it; the belief gives nothing",
				"L2+rex", "L1-rex", "R-rex", "L1-tweety", "R+polly"),
			// a conjecture in two knowledges: it receives the knowledge that holds it and gives nothing
			chain(E, E, C, "the conjecture receives the knowledge that holds it and gives nothing back; the knowledges rise",
				"L3+rex", "L3+tweety", "L2-rex", "L1-rex", "R-rex", "R+tweety", "R+polly"),
			// a knowledge in two conjectures: it gives to the conjecture that holds it, which receives the chain above and gives nothing
			chain(C, C, E, "the knowledge gives to its conjecture; the conjecture gives nothing and receives the chain above",
				"L3+rex", "L2+rex", "L2+polly", "L2+felix", "L1-rex", "R-rex", "R-tweety", "R-polly", "L1+felix"),
			// two conjectures under a belief: the first receives the belief only, the second receives the first; the reality does not come down
			chain(D, C, C, "the belief receives nothing from the reality; the conjectures receive down the chain, so nothing of the reality",
				"L2+polly", "L2-felix", "L3+tweety", "L3+polly", "L3-felix", "L3+rex", "L2-rex", "L1-rex", "L1-tweety", "R-polly", "R-tweety", "R+felix"),
			// a conjecture in a belief in a conjecture: the conjecture receives the belief only
			chain(C, D, C, "the conjecture receives the belief; the belief receives nothing from the first conjecture",
				"L3+rex", "L3+tweety", "L3-polly", "L3-felix", "L2-polly", "L2-felix", "L2-rex", "L1-tweety", "L1-rex", "L1+felix", "R-polly", "R-tweety", "R-rex"))
			.map(Arguments::of);
	}

	/** The three levels written with names, observed at each level through the attributions. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("chains")
	void aChainOfThreeLevels(Chain chain) {
		check(chain);
	}

	private void check(Chain chain) {
		String third = chain.third() == S ? t(":chronicleWorld a dec:sharedWorld") : t(":Carla " + chain.third().predicate + " :chronicleWorld");
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(FELIX_CAT) + t(CAT_RULE) + t(":Alice " + chain.first().predicate + " :gazetteWorld")
			+ world(":gazetteWorld", t(POLLY), t(":Bruno " + chain.second().predicate + " :tribuneWorld"))
			+ world(":tribuneWorld", t(TWEETY), third)
			+ world(":chronicleWorld", t(DOG), t(DOG_RULE)));
		String firstStep = ":Alice " + chain.first().predicate + " ?w1 . GRAPH ?w1 { :Bruno " + chain.second().predicate + " ?w2 } ";
		List<Executable> checks = new ArrayList<>();
		for (String expectation : chain.expected()) {
			int sign = Math.max(expectation.indexOf('+'), expectation.indexOf('-'));
			String level = expectation.substring(0, sign);
			boolean present = expectation.charAt(sign) == '+';
			Predicate<String> world = switch (level) {
				case "R" -> h::inRoot;
				case "L1" -> triple -> h.inWorld(":gazetteWorld", triple);
				case "L2" -> triple -> h.ask("ASK { " + firstStep + "GRAPH ?w2 { " + triple + " } }");
				default -> triple -> h.ask("ASK { " + firstStep + "GRAPH ?w2 { :Carla " + chain.third().predicate + " ?w3 } GRAPH ?w3 { " + triple + " } }");
			};
			expectEach(checks, present ? Y : N, expectation + " (" + chain.rule() + ")", world, FACTS.get(expectation.substring(sign + 1)).toArray(String[]::new));
		}
		assertAll(chain.toString(), checks);
	}
}
