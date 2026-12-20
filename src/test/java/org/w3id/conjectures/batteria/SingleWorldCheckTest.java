/*
 * SPDX-License-Identifier: MIT
 * SingleWorldCheckTest.java - dec:checkInconsistencies for one world, and the global control on the worlds inside others.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.answers;
import static org.w3id.conjectures.batteria.Diagnoses.CLOSED_WINGS;
import static org.w3id.conjectures.batteria.Diagnoses.DISJOINT;
import static org.w3id.conjectures.batteria.Diagnoses.diagnoses;
import static org.w3id.conjectures.batteria.Diagnoses.qualifications;
import static org.w3id.conjectures.batteria.Diagnoses.qualificationsIn;
import static org.w3id.conjectures.batteria.Diagnoses.shortName;
import static org.w3id.conjectures.batteria.Diagnoses.view;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * {@code :W dec:checkInconsistencies true} asks for the control of one world: W by itself, and W against the worlds of its
 * container and the container (for a world cited in the reality, the other such worlds and the reality). The global control,
 * {@code [] dec:checkInconsistencies true}, does the same for every world and, by the principle of one level, also compares the
 * worlds inside other worlds: siblings with each other and each with its container, which does for them what the reality
 * does at the root. A world inside another one is named by its counterpart. Plain tests through SPARQL.
 */
class SingleWorldCheckTest {
	private static final Map<String, String> NO_LABELS = Map.of();
	private static final String NO_REPORT = "ASK { GRAPH dec:validationReport { ?s ?p ?o } }";
	/** Three birds (Lois, Perry, Dora) and two fish (Clark, Jimmy): every bird disagrees with every fish. */
	private static final String FIVE_VIEWS = GOV + t(":Lois :believes :LoisView") + t(":Perry :believes :PerryView") + t(":Dora :believes :DoraView")
		+ t(":Clark :believes :ClarkView") + t(":Jimmy :believes :JimmyView")
		+ view(":LoisView", "Bird") + view(":PerryView", "Bird") + view(":DoraView", "Bird") + view(":ClarkView", "Fish") + view(":JimmyView", "Fish");

	private static Set<String> both(String a, String b) {
		return Set.of(a + " disagreesWith " + b, b + " disagreesWith " + a);
	}

	@SafeVarargs
	private static Set<String> union(Set<String>... sets) {
		Set<String> all = new TreeSet<>();
		for (Set<String> set : sets) {
			all.addAll(set);
		}
		return all;
	}

	/** The global control compares every pair of worlds: six pairs of a bird with a fish. */
	@Test
	void global_comparesEveryPair() {
		Harness h = Harness.fresh(Profile.IO).load(FIVE_VIEWS + CHECK);
		assertEquals(union(both("LoisView", "ClarkView"), both("LoisView", "JimmyView"), both("PerryView", "ClarkView"), both("PerryView", "JimmyView"),
			both("DoraView", "ClarkView"), both("DoraView", "JimmyView")), qualifications(h, NO_LABELS));
	}

	/** One world asked: only the pairs that include it, and the report has only their diagnoses. */
	@Test
	void oneWorld_comparesOnlyThePairsWithIt() {
		Harness h = Harness.fresh(Profile.IO).load(FIVE_VIEWS + t(":LoisView dec:checkInconsistencies true"));
		assertEquals(union(both("LoisView", "ClarkView"), both("LoisView", "JimmyView")), qualifications(h, NO_LABELS));
		assertEquals(Set.of("LoisView -> ClarkView @ flipper on - (OwlInconsistency)", "ClarkView -> LoisView @ flipper on - (OwlInconsistency)",
			"LoisView -> JimmyView @ flipper on - (OwlInconsistency)", "JimmyView -> LoisView @ flipper on - (OwlInconsistency)"), diagnoses(h, NO_LABELS));
	}

	/** The requests for several worlds add up. */
	@Test
	void severalWorlds_addUp() {
		Harness h = Harness.fresh(Profile.IO).load(FIVE_VIEWS + t(":LoisView dec:checkInconsistencies true") + t(":DoraView dec:checkInconsistencies true"));
		assertEquals(union(both("LoisView", "ClarkView"), both("LoisView", "JimmyView"), both("DoraView", "ClarkView"), both("DoraView", "JimmyView")), qualifications(h, NO_LABELS));
	}

	/** When the global control is asked for too, the global one is what counts. */
	@Test
	void globalAndOneWorld_theGlobalOneCounts() {
		Harness h = Harness.fresh(Profile.IO).load(FIVE_VIEWS + t(":LoisView dec:checkInconsistencies true") + CHECK);
		assertEquals(Harness.fresh(Profile.IO).load(FIVE_VIEWS + CHECK).rows("SELECT ?a ?b WHERE { ?a dec:disagreesWith ?b }"), h.rows("SELECT ?a ?b WHERE { ?a dec:disagreesWith ?b }"));
		assertEquals(12, h.rows("SELECT ?a ?b WHERE { ?a dec:disagreesWith ?b }").size());
	}

	/** A request that says false asks for nothing, and the order of the statements does not matter. */
	@Test
	void falseAsksForNothing() {
		Harness h = Harness.fresh(Profile.IO).load(FIVE_VIEWS + t(":LoisView dec:checkInconsistencies false"));
		assertEquals(Set.of(), qualifications(h, NO_LABELS));
		assertFalse(h.ask(NO_REPORT));
		Harness mixed = Harness.fresh(Profile.IO).load(FIVE_VIEWS + t("[] dec:checkInconsistencies false") + t(":LoisView dec:checkInconsistencies true"));
		assertEquals(union(both("LoisView", "ClarkView"), both("LoisView", "JimmyView")), qualifications(mixed, NO_LABELS));
	}

	/**
	 * The world asked is checked by itself too; a world that is not asked is not, though it is as incoherent. Two worlds that are incoherent by
	 * themselves are not in disagreement for that, with each other or with the reality (B1).
	 */
	@Test
	void oneWorld_isCheckedByItself() {
		String broken = world(":LoisView", DISJOINT, t(":flipper a :Bird"), t(":flipper a :Fish")) + world(":PerryView", DISJOINT, t(":flipper a :Bird"), t(":flipper a :Fish"));
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :LoisView") + t(":Perry :believes :PerryView") + broken + t(":LoisView dec:checkInconsistencies true"));
		assertEquals(Set.of("LoisView type inconsistentWorld"), qualifications(h, NO_LABELS));
		assertEquals(Set.of("LoisView -> - @ flipper on - (OwlInconsistency)"), diagnoses(h, NO_LABELS));
	}

	/** The container of a world cited in the reality is the reality: a world that disagrees with it is delusional. */
	@Test
	void oneWorld_isComparedWithTheReality() {
		String data = GOV + DISJOINT + t(":flipper a :Bird") + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
			+ view(":LoisView", "Fish") + view(":ClarkView", "Fish");
		Harness asked = Harness.fresh(Profile.IO).load(data + t(":LoisView dec:checkInconsistencies true"));
		assertEquals(Set.of("LoisView disagreesWith reality", "LoisView type delusionalWorld"), qualifications(asked, NO_LABELS));
		assertEquals(Set.of("LoisView -> reality @ flipper on - (OwlInconsistency)"), diagnoses(asked, NO_LABELS));
		Harness every = Harness.fresh(Profile.IO).load(data + CHECK);
		assertEquals(Set.of("LoisView disagreesWith reality", "LoisView type delusionalWorld", "ClarkView disagreesWith reality", "ClarkView type delusionalWorld"),
			qualifications(every, NO_LABELS));
	}

	// ---- worlds inside other worlds

	/**
	 * Lois believes Outer, which has its own content and cites three worlds: Clark's (a bird), Dora's (a fish) and Eve's (a fish), and a shared world, whose
	 * content the three receive there (a world cited inside another one is a counterpart only if it holds something other than the graph by itself, decision of
	 * 2026-11-29; the graph of each is a doxastic world of the root level, which does not receive the shared world of Outer).
	 */
	private static final String OUTER = GOV + t(":Lois :believes :Outer")
		+ world(":Outer", DISJOINT, t(":flipper a :Bird"), t(":Clark :believes :Inner1"), t(":Dora :believes :Inner2"), t(":Eve :believes :Inner3"), t(":Sh a dec:sharedWorld"))
		+ view(":Inner1", "Bird") + view(":Inner2", "Fish") + view(":Inner3", "Fish") + world(":Sh", t(":note a :Note"));

	/** The counterparts, by the label they get in the rows. */
	private static Map<String, String> counterparts(Harness h) {
		return Map.of(shortName(h.citedIn(":Outer", ":Clark :believes")), "cp1", shortName(h.citedIn(":Outer", ":Dora :believes")), "cp2",
			shortName(h.citedIn(":Outer", ":Eve :believes")), "cp3");
	}

	/** What the controls say, in the graph of Outer, about the worlds it contains: the qualifications of a world inside another one are not in the default graph. */
	private static Set<String> inOuter(Harness h, Map<String, String> labels) {
		return qualificationsIn(h, labels, ":Outer");
	}

	private static Set<String> nested(Set<String> rows) {
		Set<String> kept = new TreeSet<>();
		rows.stream().filter(row -> row.contains("cp")).forEach(kept::add);
		return kept;
	}

	/** The global control compares the siblings of a world and each of them with it; a counterpart that disagrees with its container is delusional. */
	@Test
	void global_comparesTheWorldsInsideOthers() {
		Harness h = Harness.fresh(Profile.IO).load(OUTER + CHECK);
		Map<String, String> labels = counterparts(h);
		assertEquals(union(both("cp1", "cp2"), both("cp1", "cp3"), Set.of("cp2 disagreesWith Outer", "cp2 type delusionalWorld", "cp3 disagreesWith Outer", "cp3 type delusionalWorld")),
			inOuter(h, labels));
		assertEquals(Set.of(), nested(qualifications(h, labels)), "none of them in the default graph");
		assertEquals(Set.of("cp1 -> cp2 @ flipper on - (OwlInconsistency)", "cp2 -> cp1 @ flipper on - (OwlInconsistency)", "cp1 -> cp3 @ flipper on - (OwlInconsistency)",
			"cp3 -> cp1 @ flipper on - (OwlInconsistency)", "cp2 -> Outer @ flipper on - (OwlInconsistency)", "cp3 -> Outer @ flipper on - (OwlInconsistency)"),
			nested(diagnoses(h, labels)));
	}

	/** Without the global control nothing below the reality's context is compared. */
	@Test
	void withoutTheControl_theWorldsInsideOthersAreNotCompared() {
		Harness h = Harness.fresh(Profile.IO).load(OUTER);
		assertEquals(Set.of(), inOuter(h, counterparts(h)));
		assertEquals(Set.of(), nested(qualifications(h, counterparts(h))));
	}

	/**
	 * The global control checks the worlds inside others by themselves too (E2). The counterpart of a graph starts from its declared content, so
	 * the counterpart of an incoherent graph is incoherent: the cause of the counterparts that the control of E06-T006a found inconsistent when
	 * it was tried, which is correct. The graph itself, cited only inside another world, is a doxastic world of the root level: the control
	 * looks at it as at the others, and it is inconsistent as the counterpart is.
	 */
	@Test
	void global_checksTheWorldsInsideOthersByThemselvesToo() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + CHECK + t(":Lois :believes :Outer") + world(":Outer", t(":Frank :believes :Inner4"))
			+ world(":Inner4", DISJOINT, t(":flipper a :Bird"), t(":flipper a :Fish")));
		// the occurrence of Inner4 in Outer holds what the graph holds, so it has the name of the graph: one name in the default graph, in the graph of Outer and in the report
		assertEquals("urn:example:Inner4", h.citedIn(":Outer", ":Frank :believes"));
		assertEquals(Set.of("?w=urn:example:Inner4"), h.rows("SELECT ?w WHERE { ?w a dec:inconsistentWorld }"));
		assertEquals(Set.of("Inner4 type inconsistentWorld"), inOuter(h, NO_LABELS));
		assertEquals(Set.of("Inner4 -> - @ flipper on - (OwlInconsistency)"), diagnoses(h, NO_LABELS));
	}

	/** The control of a world inside another one: the pairs that include it, with its siblings and its container, and nothing else. */
	@Test
	void oneWorldInside_comparesItWithItsSiblingsAndItsContainer() {
		Harness first = Harness.fresh(Profile.IO).load(OUTER);
		String cp2 = first.citedIn(":Outer", ":Dora :believes");
		Harness h = Harness.fresh(Profile.IO).load(OUTER + t("<" + cp2 + "> dec:checkInconsistencies true"));
		Map<String, String> labels = counterparts(h);
		assertEquals(union(both("cp1", "cp2"), Set.of("cp2 disagreesWith Outer", "cp2 type delusionalWorld")), inOuter(h, labels));
		assertEquals(Set.of("cp1 -> cp2 @ flipper on - (OwlInconsistency)", "cp2 -> cp1 @ flipper on - (OwlInconsistency)", "cp2 -> Outer @ flipper on - (OwlInconsistency)"),
			nested(diagnoses(h, labels)));
		assertEquals(Set.of(), qualifications(h, labels).stream().filter(row -> row.contains("Inner")).collect(java.util.stream.Collectors.toSet()),
			"the worlds of the root level are not compared: the control was asked for a world inside another one");
	}

	/** A world inside another one is checked by itself when its control is asked for. */
	@Test
	void oneWorldInside_isCheckedByItself() {
		String data = GOV + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :believes :Inner1"), t(":Dora :believes :Inner2"), t(":Sh a dec:sharedWorld"))
			+ world(":Inner1", DISJOINT, t(":flipper a :Bird"), t(":flipper a :Fish")) + world(":Inner2", DISJOINT, t(":flipper a :Bird"), t(":flipper a :Fish")) + world(":Sh", t(":note a :Note"));
		Harness first = Harness.fresh(Profile.IO).load(data);
		String cp1 = first.citedIn(":Outer", ":Clark :believes");
		String cp2 = first.citedIn(":Outer", ":Dora :believes");
		Harness h = Harness.fresh(Profile.IO).load(data + t("<" + cp1 + "> dec:checkInconsistencies true"));
		// the counterpart that the control qualifies keeps its name: the qualification is in the graph of its container
		Map<String, String> labels = Map.of(shortName(h.citedIn(":Outer", ":Clark :believes")), "cp1", shortName(cp2), "cp2");
		// both are incoherent by themselves: inconsistent the asked one, in disagreement with no one (B1)
		assertEquals(Set.of("cp1 type inconsistentWorld"), inOuter(h, labels));
		assertEquals(Set.of("cp1 -> - @ flipper on - (OwlInconsistency)"), nested(diagnoses(h, labels)));
	}

	/** closedFor is declared for the dataset and asks for the global control (D1): it reaches the worlds inside others without dec:checkInconsistencies. */
	@Test
	void closedFor_reachesTheWorldsInsideOthersWithoutTheGlobalControl() {
		String data = GOV + CLOSED_WINGS + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :believes :Inner1"), t(":Dora :believes :Inner2"))
			+ world(":Inner1", t(":Superman :wings 2")) + world(":Inner2", t(":Superman :wings 0"));
		Harness without = Harness.fresh(Profile.IO).load(data);
		// the two worlds inside Outer hold what their graphs hold, so they have the names of the graphs: in the graph of Outer, and in the report together with the graphs themselves
		assertEquals(both("Inner1", "Inner2"), inOuter(without, NO_LABELS));
		assertEquals(Set.of("Inner1 -> Inner2 @ Superman on wings (ClosedForViolation)", "Inner2 -> Inner1 @ Superman on wings (ClosedForViolation)"), diagnoses(without, NO_LABELS));
		Harness with = Harness.fresh(Profile.IO).load(data + CHECK);
		assertEquals(answers(without), answers(with), "the same as with the global control");
	}

	/** Deleting a world inside another one equals never having loaded it, with the global control on. */
	@Test
	void nested_deletingEqualsNotHavingLoaded() {
		String rest = GOV + CHECK + t(":Lois :believes :Outer") + world(":Outer", DISJOINT, t(":flipper a :Bird"), t(":Clark :believes :Inner1"), t(":Dora :believes :Inner2"))
			+ view(":Inner1", "Bird") + view(":Inner2", "Fish");
		String extraCitation = world(":Outer", t(":Eve :believes :Inner3"));
		String extraWorld = view(":Inner3", "Fish");
		Harness deleted = Harness.fresh(Profile.IO).load(rest + extraCitation + extraWorld);
		// each holds what its graph holds, so it has the name of the graph, in the graph of Outer
		assertEquals(Set.of("Inner2 type delusionalWorld", "Inner3 type delusionalWorld"), inOuter(deleted, NO_LABELS).stream().filter(row -> row.contains("delusionalWorld")).collect(java.util.stream.Collectors.toSet()),
			"the extra world is compared: three worlds inside Outer, two of them delusional");
		deleted.remove(extraCitation).remove(extraWorld);
		assertEquals(answers(Harness.fresh(Profile.IO).load(rest)), answers(deleted));
	}
}
