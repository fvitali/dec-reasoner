/*
 * SPDX-License-Identifier: MIT
 * DiscoveryTest.java - worlds discovered by inference and declarations true epistemically.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Decisions of the user: a declaration of a predicate holds when it is true epistemically, written or
 * derived, in the reality or in a world that is shared or epistemic there, directly or through the worlds that those receive;
 * inside any other world it is ignored; a world does not become epistemic by what it says itself. A citation (actor, cognitive
 * predicate, world) that the inference derives makes the world as a written one does, in the reality and in the worlds, and the
 * discovery goes on until nothing new is found, with the circles blocked as for the written citations. Plain tests through
 * SPARQL on the public interface.
 */
class DiscoveryTest {
	private static final String PROMOTE = "[promote: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Zed> <urn:example:knows> <urn:example:Gnew>)]";
	/** The cap of passes of {@code Discovery.MAX_ROUNDS}, which is not visible from here. */
	private static final int MAX_ROUNDS = 64;
	private static final String TRUSTS_IS_EPISTEMIC = ":trusts a dec:epistemicPredicate";

	/** A dataset whose backend is only the rules given (forward, no RDFS). */
	private static Harness withRules(String rules) {
		GenericRuleReasoner reasoner = new GenericRuleReasoner(Rule.parseRules(rules));
		reasoner.setMode(GenericRuleReasoner.FORWARD_RETE);
		return Harness.withReasoner(Profile.IR, reasoner, "test rules: " + rules);
	}

	// ---- citations that the inference derives

	/** The reality derives {@code Zed knows Gnew}: Gnew is an epistemic world of the reality and gives its content to it, as if the statement was written. */
	@Test
	void aCitationDerivedInTheRealityMakesTheWorld() {
		Harness h = withRules(PROMOTE).load(GOV + t(":item :p :v") + world(":Gnew", t(":g1 :a :b")));
		assertTrue(h.inRoot(":Zed :knows :Gnew"), "the rule derives the attribution");
		assertTrue(h.askRoot(":Gnew a dec:epistemicWorld"));
		assertFalse(h.askRoot(":Gnew a dec:cognitiveWorld"), "the answers write the most specific type only: no class above it");
		assertTrue(h.inRoot(":g1 :a :b"), "an epistemic world gives its content to the reality");
	}

	/** Without the premise of the rule nothing is derived and the world stays what it was: a verbatim world, which gives nothing. */
	@Test
	void withoutThePremiseTheWorldIsNotDiscovered() {
		Harness h = withRules(PROMOTE).load(GOV + t(":item :q :v") + world(":Gnew", t(":g1 :a :b")));
		assertFalse(h.askRoot(":Gnew a dec:epistemicWorld"));
		assertFalse(h.inRoot(":g1 :a :b"));
	}

	/** A citation derived inside a world is read in that world: the world cited is a counterpart there, and it gives to the world that cites it. */
	@Test
	void aCitationDerivedInAWorldMakesACounterpartThere() {
		Harness h = withRules(PROMOTE).load(GOV + t(":A1 :knows :Gmid") + world(":Gmid", t(":item :p :v")) + world(":Gnew", t(":g1 :a :b")));
		String counterpart = h.citedIn(":Gmid", ":Zed :knows");
		assertEquals("urn:example:Gnew", counterpart, "the counterpart of Gnew in Gmid holds what Gnew holds by itself (the reality reads the citation too): it is Gnew");
		assertTrue(h.askGraph("<" + counterpart + ">", ":g1 :a :b"));
		assertTrue(h.ask("ASK { GRAPH :Gmid { :Gnew a dec:epistemicWorld } }"), "its type in the world that cites it is in the graph of that world");
		assertTrue(h.inWorld(":Gmid", ":g1 :a :b"), "an epistemic counterpart gives to the world that cites it");
		assertTrue(h.inRoot(":g1 :a :b"), "and that one, epistemic, gives to the reality");
	}

	/** The discovery is repeated: a world found by inference can derive another citation, down a chain. */
	@Test
	void theDiscoveryGoesOnUntilNothingIsNew() {
		Harness h = withRules("[first: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Zed> <urn:example:knows> <urn:example:G1>)]"
			+ "[second: (?x <urn:example:q> <urn:example:w>) -> (<urn:example:Yan> <urn:example:knows> <urn:example:G2>)]")
			.load(GOV + t(":item :p :v") + world(":G1", t(":x :q :w")) + world(":G2", t(":g2 :a :b")));
		assertTrue(h.askRoot(":G1 a dec:epistemicWorld"));
		assertTrue(h.askRoot(":G2 a dec:epistemicWorld"), "the reality reads what it receives from G1 as written: G2 is one of its epistemic worlds");
		String counterpart = h.citedIn(":G1", ":Yan :knows");
		assertEquals("urn:example:G2", counterpart, "G1 derives the second citation from its own content, and its epistemic counterpart of G2 holds what G2 holds by itself: it is G2");
		assertTrue(h.inWorld(":G1", ":g2 :a :b"));
		assertTrue(h.inRoot(":g2 :a :b"), "and its epistemic counterpart of G2 gives to G1, which gives to the reality");
	}

	/**
	 * Two worlds that derive the citation of each other are a circle like the ones written: the evaluation ends and the
	 * second step into the group is a circular counterpart.
	 */
	@Test
	void citationsDerivedInACircleAreBlocked() {
		Harness h = withRules("[a: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:A> <urn:example:knows> <urn:example:G2>)]"
			+ "[b: (?x <urn:example:q> <urn:example:w>) -> (<urn:example:B> <urn:example:knows> <urn:example:G1>)]")
			.load(GOV + t(":C :knows :G1") + world(":G1", t(":item :p :v")) + world(":G2", t(":item2 :q :w")));
		assertTrue(Circles.count(h) > 0, "the circle that no one wrote is recognised and blocked: the circular counterparts are qualified in the graph of their container");
		assertFalse(h.circles().isEmpty());
		Circles.expectNoAbsoluteCircular(h);
		Circles.expectOnlyCounterparts(h);
		h.assertNoInternalIdentifiers();
	}

	/**
	 * A citation derived in a world and one written in another make a circle together: G1 derives that it cites G2 (from its own
	 * content), G2 writes that it cites G1. The group is recognised on the data with the derived citation in it: the evaluation
	 * ends, the graphs stay absolute and the second step into the group is a circular counterpart, as for two written citations.
	 */
	@Test
	void aDerivedCitationAndAWrittenOneMakeACircle() {
		Harness h = withRules("[a: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:A> <urn:example:knows> <urn:example:G2>)]")
			.load(GOV + t(":C :knows :G1") + world(":G1", t(":item :p :v")) + world(":G2", t(":Dora :knows :G1"), t(":g2 :a :b")));
		assertFalse(h.rows(Circles.CIRCULAR_NAMES).isEmpty());
		Circles.expectNoAbsoluteCircular(h);
		Circles.expectOnlyCounterparts(h);
		assertTrue(h.inWorld(":G2", ":g2 :a :b"), "the graph itself is evaluated normally");
		h.assertNoInternalIdentifiers();
	}

	/** A citation derived with a predicate that is not cognitive makes no world: only a declared predicate cites. */
	@Test
	void aDerivedStatementWithAPredicateThatIsNotCognitiveMakesNoWorld() {
		Harness h = withRules("[r: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Zed> <urn:example:likes> <urn:example:Gnew>)]")
			.load(GOV + t(":item :p :v") + world(":Gnew", t(":g1 :a :b")));
		assertTrue(h.inRoot(":Zed :likes :Gnew"), "the statement is derived, as any other");
		assertFalse(h.askRoot(":Gnew a dec:epistemicWorld"));
		assertFalse(h.inRoot(":g1 :a :b"));
	}

	/**
	 * A derived citation of a name that is no graph and no world without a name in the data is as a written one: whatever the written
	 * citation of that name does, the derived one does (the architecture says a discovered world "must have the name of a graph or of
	 * a world without a name already in the data": the two readings differ for a name that is only cited, reported as ambiguous).
	 */
	@Test
	void aDerivedCitationOfAnUnknownNameIsAsAWrittenOne() {
		Harness derived = withRules("[r: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Zed> <urn:example:knows> <urn:example:Nowhere>)]")
			.load(GOV + t(":item :p :v"));
		Harness written = withRules("[r: (?x <urn:example:q> <urn:example:v>) -> (<urn:example:Zed> <urn:example:knows> <urn:example:Elsewhere>)]")
			.load(GOV + t(":Zed :knows :Nowhere"));
		assertTrue(derived.inRoot(":Zed :knows :Nowhere"));
		assertEquals(written.askRoot(":Nowhere a dec:epistemicWorld"), derived.askRoot(":Nowhere a dec:epistemicWorld"));
		assertEquals(written.rows("SELECT ?g WHERE { GRAPH ?g { ?s ?p ?o } }"), derived.rows("SELECT ?g WHERE { GRAPH ?g { ?s ?p ?o } }"),
			"neither of them makes a graph with content");
	}

	/** A derived citation can name a world without a name that the data describe: a reification is a world that the inference found. */
	@Test
	void aDerivedCitationOfAReificationMakesTheWorld() {
		Harness h = withRules(PROMOTE.replace("Gnew", "r"))
			.load(GOV + t(":item :p :v") + t(":r a rdf:Statement") + t(":r rdf:subject :x") + t(":r rdf:predicate rdf:type") + t(":r rdf:object :Cane"));
		assertTrue(h.inRoot(":Zed :knows :r"));
		assertTrue(h.inRoot(":x a :Cane"), "the reification is an epistemic world that the inference found: its content is true");
	}

	/** The citation that is derived with a reverse predicate makes the world as the direct one does, with the world as the subject. */
	@Test
	void aReverseCitationDerivedInTheRealityMakesTheWorld() {
		Harness h = withRules("[r: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Gnew> <urn:example:isKnownBy> <urn:example:Zed>)]")
			.load(GOV + t(":isKnownBy a dec:epistemicReversePredicate") + t(":item :p :v") + world(":Gnew", t(":g1 :a :b")));
		assertTrue(h.askRoot(":Gnew a dec:epistemicWorld"));
		assertTrue(h.inRoot(":g1 :a :b"));
	}

	/** The reverse citation derived inside a world is read there, and the world cited is a counterpart as for the direct form. */
	@Test
	void aReverseCitationDerivedInAWorldMakesACounterpartThere() {
		Harness h = withRules("[r: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Gnew> <urn:example:isKnownBy> <urn:example:Zed>)]")
			.load(GOV + t(":isKnownBy a dec:epistemicReversePredicate") + t(":A1 :knows :Gmid") + world(":Gmid", t(":item :p :v")) + world(":Gnew", t(":g1 :a :b")));
		String counterpart = h.rows("SELECT ?c WHERE { GRAPH :Gmid { ?c :isKnownBy :Zed } }").iterator().next().replace("?c=", "");
		assertEquals("urn:example:Gnew", counterpart, "the counterpart holds what Gnew holds by itself: it is Gnew");
		assertTrue(h.askGraph("<" + counterpart + ">", ":g1 :a :b"));
		assertTrue(h.inRoot(":g1 :a :b"), "epistemic all the way up");
	}

	/**
	 * The discovery has a cap of passes: a chain of worlds that the inference finds one at a time (each world says where the next one
	 * is, and the rule makes the reality know it once it knows the one before) is followed for {@code MAX_ROUNDS} passes; then the evaluation warns and goes on
	 * with what it found, it neither fails nor hangs.
	 */
	@Test
	void aChainLongerThanTheCapIsFollowedUpToTheCapAndTheEvaluationGoesOn() {
		int length = MAX_ROUNDS + 3;
		StringBuilder data = new StringBuilder(GOV + t(":Zed :knows :G1"));
		for (int i = 1; i <= length; i++) {
			data.append(world(":G" + i, t(":G" + i + " :link :G" + (i + 1))));
		}
		Harness h = withRules("[next: (<urn:example:Zed> <urn:example:knows> ?g) (?g <urn:example:link> ?h) -> (<urn:example:Zed> <urn:example:knows> ?h)]").load(data.toString());
		assertTrue(h.askRoot(":G1 a dec:epistemicWorld"));
		assertTrue(h.askRoot(":G10 a dec:epistemicWorld"), "the first worlds of the chain are found");
		assertTrue(h.inRoot(":G10 :link :G11"));
		assertFalse(h.askRoot(":G" + length + " a dec:epistemicWorld"), "the end of the chain is beyond the cap");
	}

	// ---- declarations true epistemically

	/** A declaration written in an epistemic world holds for the whole dataset: the predicate governs in the reality. */
	@Test
	void aDeclarationInAnEpistemicWorldHolds() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":Bob :trusts :V") + world(":W", t(TRUSTS_IS_EPISTEMIC))
			+ world(":V", t(":v1 :a :b")));
		assertTrue(h.askRoot(":V a dec:epistemicWorld"));
		assertTrue(h.inRoot(":v1 :a :b"));
		assertTrue(h.askRoot(":trusts a dec:cognitivePredicate"));
	}

	/** The same in a shared world. */
	@Test
	void aDeclarationInASharedWorldHolds() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":S a dec:sharedWorld") + t(":Bob :trusts :V")
			+ world(":S", t(TRUSTS_IS_EPISTEMIC)) + world(":V", t(":v1 :a :b")));
		assertTrue(h.askRoot(":V a dec:epistemicWorld"));
		assertTrue(h.inRoot(":v1 :a :b"));
	}

	/** Inside a world that is not epistemic or shared a declaration has no effect: it is content of that world. */
	@Test
	void aDeclarationInAWorldThatIsNotEpistemicIsIgnored() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :W") + t(":Bob :trusts :V") + world(":W", t(TRUSTS_IS_EPISTEMIC))
			+ world(":V", t(":v1 :a :b")));
		assertFalse(h.askRoot(":V a dec:epistemicWorld"));
		assertFalse(h.inRoot(":v1 :a :b"));
		assertTrue(h.inWorld(":W", TRUSTS_IS_EPISTEMIC), "it stays in the world as content");
	}

	/** A world does not become epistemic by what it says itself: its own declaration of the predicate that cites it does not count. */
	@Test
	void aWorldDoesNotBecomeEpistemicByWhatItSaysItself() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :trusts :W") + world(":W", t(TRUSTS_IS_EPISTEMIC), t(":w1 :a :b")));
		assertFalse(h.askRoot(":W a dec:epistemicWorld"));
		assertFalse(h.inRoot(":w1 :a :b"));
		assertFalse(h.askRoot(":trusts a dec:cognitivePredicate"));
	}

	/** Indirectly: a world epistemic inside an epistemic world declares, and what it says reaches the reality through the worlds that receive it. */
	@Test
	void aDeclarationReachesTheRealityThroughTheWorldsThatReceiveIt() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W1") + t(":Bob :trusts :V") + world(":W1", t(":Carl :knows :W2"))
			+ world(":W2", t(TRUSTS_IS_EPISTEMIC)) + world(":V", t(":v1 :a :b")));
		assertTrue(h.askRoot(":V a dec:epistemicWorld"));
		assertTrue(h.inRoot(":v1 :a :b"));
	}

	/** A declaration that the inference would derive inside an epistemic world has no effect (the nature is read only from the explicit declarations; the axiom is ignored). */
	@Test
	void aDeclarationDerivedInAnEpistemicWorldHasNoEffect() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":Bob :trusts :V")
			+ world(":W", t(":trusts a :Trusting"), t(":Trusting rdfs:subClassOf dec:epistemicPredicate")) + world(":V", t(":v1 :a :b")));
		assertFalse(h.askRoot(":V a dec:epistemicWorld"));
		assertFalse(h.inRoot(":v1 :a :b"));
		assertFalse(h.askRoot(":trusts a dec:cognitivePredicate"));
	}

	/** A predicate has the same type in the whole dataset: what the reality declares for it holds inside the worlds too. */
	@Test
	void aDeclaredPredicateHoldsInsideTheWorlds() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":Bob :trusts :V") + world(":W", t(":Carl :trusts :V"), t(":w1 :a :b"))
			+ world(":V", t(":v1 :a :b")) + t(TRUSTS_IS_EPISTEMIC));
		String counterpart = h.citedIn(":W", ":Carl :trusts");
		assertEquals("urn:example:V", counterpart, "the counterpart of V in W holds what V holds by itself: it is V");
		assertTrue(h.ask("ASK { GRAPH :W { :V a dec:epistemicWorld } }"), "its type in W is in the graph of W");
		assertEquals(true, h.askGraph("<" + counterpart + ">", ":v1 :a :b"));
	}

	/** The declaration in a world that is not epistemic or shared is ignored whatever the type of that world: doxastic, conjectural or verbatim. */
	@ParameterizedTest
	@ValueSource(strings = { "believes", "supposes", "quotes" })
	void aDeclarationInAnyWorldThatIsNotEpistemicIsIgnored(String governing) {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :" + governing + " :W") + t(":Bob :trusts :V") + world(":W", t(TRUSTS_IS_EPISTEMIC))
			+ world(":V", t(":v1 :a :b")));
		assertFalse(h.askRoot(":V a dec:epistemicWorld"));
		assertFalse(h.inRoot(":v1 :a :b"));
		assertFalse(h.askRoot(":trusts a dec:cognitivePredicate"));
	}

	/** The same for a declaration that the inference derives inside a world that is not epistemic: it is ignored too. */
	@Test
	void aDeclarationDerivedInAWorldThatIsNotEpistemicIsIgnored() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :W") + t(":Bob :trusts :V")
			+ world(":W", t(":trusts a :Trusting"), t(":Trusting rdfs:subClassOf dec:epistemicPredicate")) + world(":V", t(":v1 :a :b")));
		assertFalse(h.askRoot(":V a dec:epistemicWorld"));
		assertFalse(h.inRoot(":v1 :a :b"));
	}

	/** The range forms, {@code rdfs:range} and {@code owl:range}, declare nothing, in an epistemic world as anywhere. */
	@ParameterizedTest
	@ValueSource(strings = { "rdfs:range", "owl:range" })
	void aRangeDeclarationInAnEpistemicWorldHasNoEffect(String range) {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":Bob :trusts :V") + world(":W", t(":trusts " + range + " dec:epistemicWorld"))
			+ world(":V", t(":v1 :a :b")));
		assertFalse(h.askRoot(":V a dec:epistemicWorld"));
		assertFalse(h.inRoot(":v1 :a :b"));
	}

	/** The range form in a world that is not epistemic is ignored. */
	@Test
	void aRangeDeclarationInAWorldThatIsNotEpistemicIsIgnored() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :W") + t(":Bob :trusts :V") + world(":W", t(":trusts rdfs:range dec:epistemicWorld"))
			+ world(":V", t(":v1 :a :b")));
		assertFalse(h.askRoot(":V a dec:epistemicWorld"));
		assertFalse(h.inRoot(":v1 :a :b"));
	}

	/** A reverse declaration written in an epistemic world holds, and reads the citation with the world as the subject: the direct direction does not cite. */
	@Test
	void aReverseDeclarationInAnEpistemicWorldHolds() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":V :isTrustedBy :Bob") + world(":W", t(":isTrustedBy a dec:epistemicReversePredicate"))
			+ world(":V", t(":v1 :a :b")));
		assertTrue(h.askRoot(":V a dec:epistemicWorld"));
		assertTrue(h.inRoot(":v1 :a :b"));
		Harness wrongWay = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":Bob :isTrustedBy :V") + world(":W", t(":isTrustedBy a dec:epistemicReversePredicate"))
			+ world(":V", t(":v1 :a :b")));
		assertFalse(wrongWay.askRoot(":V a dec:epistemicWorld"), "the subject of a reverse citation is the world: here it is the actor");
		assertFalse(wrongWay.inRoot(":v1 :a :b"));
	}

	/** A reverse declaration in a world that is not epistemic is ignored. */
	@Test
	void aReverseDeclarationInAWorldThatIsNotEpistemicIsIgnored() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :W") + t(":V :isTrustedBy :Bob") + world(":W", t(":isTrustedBy a dec:epistemicReversePredicate"))
			+ world(":V", t(":v1 :a :b")));
		assertFalse(h.askRoot(":V a dec:epistemicWorld"));
		assertFalse(h.inRoot(":v1 :a :b"));
	}

	/**
	 * Two worlds that would make each other epistemic make neither: the declaration of the predicate that cites W1 is in
	 * W2 and the declaration of the one that cites W2 is in W1, and nothing in the reality declares either. There is no start.
	 */
	@Test
	void twoWorldsThatWouldMakeEachOtherEpistemicMakeNeither() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :t1 :W1") + t(":Bob :t2 :W2") + world(":W1", t(":t2 a dec:epistemicPredicate"), t(":w1 :a :b"))
			+ world(":W2", t(":t1 a dec:epistemicPredicate"), t(":w2 :a :b")));
		assertFalse(h.askRoot(":W1 a dec:epistemicWorld"));
		assertFalse(h.askRoot(":W2 a dec:epistemicWorld"));
		assertFalse(h.inRoot(":w1 :a :b"));
		assertFalse(h.inRoot(":w2 :a :b"));
	}

	/** A world cannot change the type of the predicate that cites it: a doxastic world that redeclares it epistemic stays doxastic and gives nothing. */
	@Test
	void aWorldCannotRedeclareThePredicateThatCitesIt() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :W") + world(":W", t(":believes a dec:epistemicPredicate"), t(":w1 :a :b")));
		assertTrue(h.askRoot(":W a dec:doxasticWorld"));
		assertFalse(h.askRoot(":W a dec:epistemicWorld"));
		assertFalse(h.inRoot(":w1 :a :b"));
	}

	/**
	 * A world made epistemic by a declaration of the reality can in turn declare for the others: the chain starts in the reality
	 * and goes on through the worlds that hold (A declares what makes B epistemic, and B what makes C epistemic).
	 */
	@Test
	void aChainOfDeclarationsStartingInTheReality() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :A") + t(":Bob :t2 :B") + t(":Carl :t3 :C")
			+ world(":A", t(":t2 a dec:epistemicPredicate")) + world(":B", t(":t3 a dec:epistemicPredicate")) + world(":C", t(":c1 :a :b")));
		assertTrue(h.askRoot(":B a dec:epistemicWorld"));
		assertTrue(h.askRoot(":C a dec:epistemicWorld"), "B is epistemic by what A says, and what B says is true too");
		assertTrue(h.inRoot(":c1 :a :b"));
	}

	/** The type of a predicate is the same inside the worlds: the declaration of the reality holds in a counterpart too, and a type declared only inside a non-epistemic world does not exist there. */
	@Test
	void aDeclarationOfAWorldThatIsNotEpistemicDoesNotReachTheOtherWorlds() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":Bob :believes :Q") + world(":W", t(":Carl :trusts :V"), t(":w1 :a :b"))
			+ world(":Q", t(TRUSTS_IS_EPISTEMIC)) + world(":V", t(":v1 :a :b")));
		assertFalse(h.askRoot(":trusts a dec:cognitivePredicate"));
		assertFalse(h.askGraph(":W", ":Carl :trusts :V") && h.rows("SELECT ?c WHERE { GRAPH :W { :Carl :trusts ?c } FILTER (STRSTARTS(STR(?c), \"" + Harness.COUNTERPART_NAMESPACE + "\")) }").size() > 0,
			"inside W the citation is not read: nothing in an epistemic place declares :trusts");
	}

	// ---- declarations derived in the reality from an axiom about the DEC vocabulary

	/** The declaration of the predicate that would follow in the reality from an axiom about the DEC vocabulary is not made: the predicate governs nothing. */
	@Test
	void aDeclarationDerivedInTheRealityFromASubclassOfADecClassHasNoEffect() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":trusts a :MyPred") + t(":MyPred rdfs:subClassOf dec:epistemicPredicate") + t(":Bob :trusts :G")
			+ world(":G", t(":g1 :a :b")));
		assertFalse(h.askRoot(":G a dec:epistemicWorld"));
		assertFalse(h.inRoot(":g1 :a :b"));
		assertFalse(h.askRoot(":trusts a dec:cognitivePredicate"));
	}

	/** The same with an equivalent class, in a profile with OWL. */
	@Test
	void aDeclarationDerivedInTheRealityFromAnEquivalentClassOfADecClassHasNoEffect() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":trusts a :MyPred") + t(":MyPred owl:equivalentClass dec:epistemicPredicate")
			+ t(":Bob :trusts :G") + world(":G", t(":g1 :a :b")));
		assertFalse(h.askRoot(":G a dec:epistemicWorld"));
		assertFalse(h.inRoot(":g1 :a :b"));
	}

	/** A sub-property of a predicate with a DEC range inherits nothing: the range has no effect. */
	@Test
	void aRangeDerivedInTheRealityFromASubPropertyHasNoEffect() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":wonders rdfs:subPropertyOf :wants") + t(":wants rdfs:range dec:epistemicWorld") + t(":Bob :wonders :G")
			+ world(":G", t(":g1 :a :b")));
		assertFalse(h.askRoot(":G a dec:epistemicWorld"));
		assertFalse(h.inRoot(":g1 :a :b"));
	}

	/** Where the axiom does not apply nothing is declared: a predicate that is not of the class governs nothing, and the answers carry no new declaration. */
	@Test
	void anAxiomAboutTheDecVocabularyThatAppliesToNothingChangesNothing() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":trusts a :Other") + t(":MyPred rdfs:subClassOf dec:epistemicPredicate") + t(":Bob :trusts :G")
			+ world(":G", t(":g1 :a :b")));
		assertFalse(h.askRoot(":G a dec:epistemicWorld"));
		assertFalse(h.inRoot(":g1 :a :b"));
		assertFalse(h.askRoot(":trusts a dec:epistemicPredicate"));
		assertEquals(Harness.fresh(Profile.IR).load(GOV + t(":trusts a :Other") + t(":Bob :trusts :G") + world(":G", t(":g1 :a :b")))
			.rows("SELECT ?s WHERE { ?s a dec:epistemicPredicate }"), h.rows("SELECT ?s WHERE { ?s a dec:epistemicPredicate }"));
	}

	/** The axiom written inside a world that is not the reality is content of that world and declares nothing for the reality. */
	@Test
	void anAxiomAboutTheDecVocabularyInAWorldThatIsNotEpistemicDeclaresNothing() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :W") + t(":trusts a :MyPred") + t(":Bob :trusts :G")
			+ world(":W", t(":MyPred rdfs:subClassOf dec:epistemicPredicate")) + world(":G", t(":g1 :a :b")));
		assertFalse(h.askRoot(":G a dec:epistemicWorld"));
	}
}
