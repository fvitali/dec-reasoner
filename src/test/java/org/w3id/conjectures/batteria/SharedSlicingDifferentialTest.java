/*
 * SPDX-License-Identifier: MIT
 * SharedSlicingDifferentialTest.java - the occurrences that several contexts share, with the shared worlds among their identity, change no answer.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.IncrementalDifferentialTest.difference;
import static org.w3id.conjectures.batteria.IncrementalDifferentialTest.everything;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Mix;

/**
 * The guarantee of the occurrences that several contexts share when the data declare shared worlds: the dataset that makes one occurrence of a world for all the
 * contexts that give it the same shared worlds answers exactly as the one that makes an occurrence for every path (the system property
 * {@code dec.noSharedSlicing}, which is how it was before E08-T007a): the default graph, every named graph, every counterpart (name, label and content), the circles.
 * Five base reasoners and the three values of {@code dec:useCounterparts}. The data are chains of diamonds of citations with the shared worlds put in different places
 * (in every world, only in the desks, only in the reality, a different one in each branch, a different one at each level, one that cites a world, one that declares another
 * shared world, which makes the tree grow after the worlds that receive it were made), layered graphs of citations drawn from a seed, and the random datasets of the
 * robustness tests. The second test says that what a world receives from a shared world is what it would receive if the statements were written in it
 * ({@code ReceivedEqualsNativeTest}, here on a chain of diamonds).
 */
@Tag("incrementale")
class SharedSlicingDifferentialTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final List<String> OPTIONS = List.of("auto", "true", "false");
	private static final Object LOCK = new Object();
	private static final String GOV = """
		:believes a dec:doxasticPredicate .
		:knows a dec:epistemicPredicate .
		:supposes a dec:conjecturalPredicate .
		:quotes a dec:verbatimPredicate .
		""";

	/** Where the shared worlds of a chain of diamonds are declared. */
	enum Placement {
		/** Every desk and every account declares {@code :sh}: the rhombus of the measure. */
		EVERYWHERE,
		/** Only the desks declare it. */
		DESKS,
		/** Only the reality declares it. */
		REALITY,
		/** Every account of a desk declares a shared world of its own, and the desk another. */
		DIFFERENT_BY_BRANCH,
		/** The levels alternate two shared worlds. */
		ALTERNATING,
		/** The shared world holds a citation, which the worlds that receive it read as if they declared it. */
		CITING,
		/** The shared world declares another shared world: what a world receives declares a shared world in the context above it. */
		DECLARING,
		/** Every desk declares {@code :sh}, and one account of the first desk cites the next desk as epistemic: its desk is not shared by the paths. */
		ANOTHER_TYPE
	}

	/** The chain of diamonds: the publisher believes the first desk, a desk is believed by the editors of the accounts of the desk before it. */
	static String chain(int depth, int width, Placement placement) {
		StringBuilder data = new StringBuilder(GOV);
		data.append(":Publisher :believes :Desk0 .\n");
		switch (placement) {
			case REALITY -> data.append(":sh a dec:sharedWorld .\n");
			case CITING -> data.append(":Extra { :Extra :p :v . :Extra a :Thing . :Thing rdfs:subClassOf :Stuff . }\n");
			default -> {
			}
		}
		if (placement != Placement.DIFFERENT_BY_BRANCH && placement != Placement.ALTERNATING) {
			String content = switch (placement) {
				case CITING -> ":rule :v :shared . :Zed :believes :Extra .";
				case DECLARING -> ":rule :v :shared . :sh2 a dec:sharedWorld .";
				default -> ":rule :v :shared .";
			};
			data.append(":sh { ").append(content).append(" }\n");
			if (placement == Placement.DECLARING) {
				data.append(":sh2 { :rule2 :v :shared2 }\n");
			}
		} else {
			data.append(":shA { :ruleA :v :a }\n:shB { :ruleB :v :b }\n:shC { :ruleC :v :c }\n");
		}
		for (int level = 0; level < depth; level++) {
			StringBuilder desk = new StringBuilder(content("Desk" + level));
			desk.append(declares(placement, level, 0, true));
			for (int r = 1; r <= width; r++) {
				desk.append(":Reporter").append(r).append("OfDesk").append(level).append(" :believes :Account").append(r).append("OfDesk").append(level).append(" .\n");
			}
			data.append(":Desk").append(level).append(" { ").append(desk).append(" }\n");
			for (int r = 1; r <= width; r++) {
				String predicate = placement == Placement.ANOTHER_TYPE && level == 0 && r == 1 ? ":knows" : ":believes";
				String account = "Account" + r + "OfDesk" + level;
				data.append(":").append(account).append(" { ").append(content(account)).append(declares(placement, level, r, false)).append(":Editor").append(r).append("OfDesk")
					.append(level).append(' ').append(predicate).append(" :Desk").append(level + 1).append(" . }\n");
			}
		}
		data.append(":Desk").append(depth).append(" { ").append(content("Desk" + depth)).append(":Desk").append(depth).append(" a :Newspaper . }\n");
		return data.toString();
	}

	private static String declares(Placement placement, int level, int account, boolean desk) {
		return switch (placement) {
			case EVERYWHERE, CITING, DECLARING, ANOTHER_TYPE -> ":sh a dec:sharedWorld .\n";
			case DESKS -> desk ? ":sh a dec:sharedWorld .\n" : "";
			case REALITY -> "";
			case DIFFERENT_BY_BRANCH -> desk ? ":shC a dec:sharedWorld .\n" : (account % 2 == 1 ? ":shA a dec:sharedWorld .\n" : ":shB a dec:sharedWorld .\n");
			case ALTERNATING -> level % 2 == 0 ? ":shA a dec:sharedWorld .\n" : ":shB a dec:sharedWorld .\n";
		};
	}

	/** What every world holds for the backend to work on: a class, an axiom and an individual. */
	private static String content(String name) {
		return ":Reporter rdfs:subClassOf :Person .\n:Person owl:disjointWith :Machine .\n:Author" + name + " a :Reporter .\n";
	}

	/** The answers of a dataset loaded with the data, with the occurrences shared or one for every path. */
	private static Map<String, Set<String>> answers(BaseReasoner reasoner, String option, String trig, boolean onePerPath) {
		synchronized (LOCK) {
			if (onePerPath) {
				System.setProperty("dec.noSharedSlicing", "true");
			}
			try {
				Harness h = CheckDatasets.open(reasoner, option);
				h.load(trig);
				return everything(h);
			} finally {
				System.clearProperty("dec.noSharedSlicing");
				CheckDatasets.closeAll();
			}
		}
	}

	private static void same(BaseReasoner reasoner, String option, String trig, String what) {
		Map<String, Set<String>> expected = answers(reasoner, option, trig, true);
		Map<String, Set<String>> actual = answers(reasoner, option, trig, false);
		assertTrue(expected.size() > 3, what + ": the answers hold something to compare");
		assertEquals(expected, actual, what + " with " + reasoner + " " + option + ": the sliced answers differ from the answers of one occurrence per path:" + difference(expected, actual));
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(BaseReasoner.class)
	void chainsOfDiamondsAnswerTheSameWithTheOccurrencesShared(BaseReasoner reasoner) {
		for (String option : OPTIONS) {
			for (Placement placement : Placement.values()) {
				int[][] sizes = reasoner == BaseReasoner.RDFS || reasoner == BaseReasoner.JENA_RULES ? new int[][] { { 1, 2 }, { 2, 2 }, { 3, 2 }, { 3, 3 } } : new int[][] { { 2, 2 } };
				for (int[] size : sizes) {
					same(reasoner, option, chain(size[0], size[1], placement), placement + " depth " + size[0] + " width " + size[1]);
				}
			}
		}
	}

	/**
	 * A layered graph of citations drawn from a seed: worlds in layers, each citing some worlds of the next layer with one of the governing predicates, some declaring one
	 * of two shared worlds (which hold statements and, for one, a citation), some of them an axiom; the reality cites the first layer and may declare a shared world.
	 */
	static String layered(long seed, int layers, int perLayer) {
		Random random = new Random(seed);
		StringBuilder data = new StringBuilder(GOV);
		data.append(":S0 { :s0 :p :v . :C0 rdfs:subClassOf :C1 . }\n:S1 { :s1 :p :w . :Zed :believes :W_").append(layers - 1).append("_0 . }\n");
		if (random.nextInt(4) == 0) {
			data.append(":S0 a dec:sharedWorld .\n");
		}
		for (int i = 0; i < perLayer; i++) {
			if (random.nextBoolean()) {
				data.append(":Boss").append(i).append(' ').append(random.nextInt(5) == 0 ? ":knows" : ":believes").append(" :W_0_").append(i).append(" .\n");
			}
		}
		data.append(":Boss :believes :W_0_0 .\n");
		for (int layer = 0; layer < layers; layer++) {
			for (int i = 0; i < perLayer; i++) {
				StringBuilder world = new StringBuilder(":a").append(layer).append('_').append(i).append(" a :C0 .\n");
				if (random.nextInt(3) == 0) {
					world.append(":C1 owl:disjointWith :C2 .\n");
				}
				if (random.nextInt(3) == 0) {
					world.append(":S0 a dec:sharedWorld .\n");
				}
				if (random.nextInt(5) == 0) {
					world.append(":S1 a dec:sharedWorld .\n");
				}
				if (layer + 1 < layers) {
					int cited = 1 + random.nextInt(3);
					for (int c = 0; c < cited; c++) {
						String predicate = random.nextInt(8) == 0 ? ":knows" : random.nextInt(8) == 0 ? ":supposes" : random.nextInt(10) == 0 ? ":quotes" : ":believes";
						world.append(":actor").append(layer).append('_').append(i).append('_').append(c).append(' ').append(predicate).append(" :W_").append(layer + 1).append('_')
							.append(random.nextInt(perLayer)).append(" .\n");
					}
				}
				data.append(":W_").append(layer).append('_').append(i).append(" { ").append(world).append("}\n");
			}
		}
		return data.toString();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(BaseReasoner.class)
	void layeredGraphsOfCitationsAnswerTheSameWithTheOccurrencesShared(BaseReasoner reasoner) {
		int seeds = reasoner == BaseReasoner.RDFS || reasoner == BaseReasoner.JENA_RULES ? Integer.getInteger("slicing.seeds", 10) : Integer.getInteger("slicing.seeds", 10) / 4;
		for (int seed = 0; seed < seeds; seed++) {
			String trig = layered(seed, 3 + seed % 3, 2 + seed % 3);
			Map<String, Set<String>> expected = answers(reasoner, "true", trig, true);
			Map<String, Set<String>> actual = answers(reasoner, "true", trig, false);
			assertEquals(expected, actual, "seed " + seed + " with " + reasoner + ": the sliced answers differ:" + difference(expected, actual) + "\n" + trig);
		}
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(BaseReasoner.class)
	void randomDatasetsAnswerTheSameWithTheOccurrencesShared(BaseReasoner reasoner) {
		int seeds = reasoner == BaseReasoner.RDFS || reasoner == BaseReasoner.JENA_RULES ? Integer.getInteger("slicing.seeds", 10) : Integer.getInteger("slicing.seeds", 10) / 4;
		for (String option : OPTIONS) {
			for (int seed = 0; seed < seeds; seed++) {
				Dataset data = RandomDatasets.generate(seed, Mix.NO_IDENTITY, true);
				Map<String, Set<String>> expected = answers(reasoner, option, data.trig(), true);
				Map<String, Set<String>> actual = answers(reasoner, option, data.trig(), false);
				assertEquals(expected, actual, "seed " + seed + " with " + reasoner + " " + option + ": the sliced answers differ:" + difference(expected, actual) + "\n" + data.trig());
			}
		}
	}

	/** The rows of a graph about the individuals and the classes of the example, with the names of the blank nodes that the backend invents masked. */
	private static Set<String> contentOf(Harness h, String graph) {
		Set<String> rows = new TreeSet<>();
		for (String row : h.rows("SELECT ?s ?p ?o WHERE { GRAPH " + graph + " { ?s ?p ?o } }")) {
			// the statements about the individuals and the classes of the worlds; the names of the worlds, the types they get and the shared world are what the two data differ in
			if (row.startsWith("?s=urn:example:") && !row.contains("believes") && !row.contains("conjectures/") && !row.startsWith("?s=urn:example:sh ")) {
				rows.add(row.replaceAll("(?<=[= ])[0-9a-fA-F]{8}-[0-9a-fA-F-]{20,}|(?<=[= ])_:[0-9a-fA-F-]{20,}", "_:invented"));
			}
		}
		return rows;
	}

	/** The chain of diamonds with the shared statements written in every world that receives them, and no shared world: every account, and every desk below the first. */
	private static String written(int depth, int width) {
		String data = chain(depth, width, Placement.EVERYWHERE);
		StringBuilder text = new StringBuilder();
		for (String line : data.split("\n")) {
			if (line.startsWith(":sh {")) {
				continue;
			}
			String withoutDeclaration = line.replace(":sh a dec:sharedWorld .", "");
			boolean receives = line.startsWith(":Account") || line.startsWith(":Desk") && !line.startsWith(":Desk0 ");
			text.append(receives ? withoutDeclaration.replaceFirst("\\{ ", "{ :rule :v :shared . ") : withoutDeclaration).append('\n');
		}
		return text.toString();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(BaseReasoner.class)
	void aCounterpartHoldsWhatTheGraphWouldHoldWithTheSharedStatementsWrittenInIt(BaseReasoner reasoner) {
		int depth = 3;
		int width = 2;
		Harness shared = CheckDatasets.open(reasoner, "true");
		shared.load(chain(depth, width, Placement.EVERYWHERE));
		Harness writtenIn = CheckDatasets.open(reasoner, "true");
		writtenIn.load(written(depth, width));
		try {
			int checked = 0;
			for (String row : shared.rows("SELECT ?c ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }")) {
				String counterpart = row.replaceAll(".*\\?c=(\\S+).*", "$1");
				String graph = row.replaceAll(".*\\?g=(\\S+).*", "$1");
				if (graph.endsWith("Desk0")) {
					continue;
				}
				Set<String> expected = contentOf(writtenIn, "<" + graph + ">");
				Set<String> actual = contentOf(shared, "<" + counterpart + ">");
				Set<String> missing = new TreeSet<>(expected);
				missing.removeAll(actual);
				Set<String> extra = new TreeSet<>(actual);
				extra.removeAll(expected);
				assertTrue(missing.isEmpty() && extra.isEmpty(), "the counterpart of " + graph + " holds what the graph holds with the shared statements written in it, with " + reasoner
					+ ": it lacks " + missing + " and has more " + extra);
				checked++;
			}
			assertTrue(checked >= depth * width, "the counterparts were compared: " + checked);
		} finally {
			CheckDatasets.closeAll();
		}
	}
}
