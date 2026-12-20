/*
 * SPDX-License-Identifier: MIT
 * IncrementalDifferentialTest.java - what the incremental evaluation answers is what the evaluation from nothing answers.
 */
package org.w3id.conjectures.batteria;

import static org.w3id.conjectures.batteria.CheckDatasets.open;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.apache.jena.query.ReadWrite;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Mix;
import org.w3id.conjectures.batteria.RandomDatasets.Piece;
import org.w3id.conjectures.batteria.RandomUpdates.Operation;
import org.w3id.conjectures.batteria.RandomUpdates.Sequence;

/**
 * The guarantee of the incremental evaluation: after every operation of a random sequence of updates, the dataset
 * that was updated ({@code inc}, which reuses what the occurrences computed before) answers exactly as a dataset that is loaded from nothing with
 * the statements that are left ({@code zero}): the default graph, every named graph, every counterpart, the circles. Five base reasoners, the
 * three values of {@code dec:useCounterparts} and the three kinds of dataset; seeds fixed, so a difference is reproduced by its seed, and the
 * message gives the sequence up to the operation that shows it. The reference computes every world first and the dataset under test only the worlds
 * the answers need (the data without axioms), so the same test says that the worlds that are computed when asked for answer as the others. A difference is a defect of the reuse: nothing that builds on the incremental
 * evaluation is started with this test red. Blank nodes that the base reasoner invents have a different label in every closure, so they are
 * compared as the same node.
 */
@Tag("incrementale")
class IncrementalDifferentialTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final List<String> OPTIONS = List.of("auto", "true", "false");

	static Stream<Arguments> configurations() {
		List<Arguments> all = new ArrayList<>();
		for (BaseReasoner reasoner : BaseReasoner.values()) {
			for (String option : OPTIONS) {
				for (Mix mix : Mix.values()) {
					for (boolean axioms : new boolean[] { true, false }) {
						all.add(Arguments.of(reasoner, option, mix, axioms));
					}
				}
			}
		}
		return all.stream();
	}

	/** The datasets without an axiom of the schema: the inference cannot derive a citation, so the worlds nobody reads are computed when something asks for them. */
	private static Dataset withoutAxioms(Dataset data) {
		return new Dataset(data.seed, data.pieces.stream().filter(piece -> !piece.triple().contains("rdfs:") && !piece.triple().contains("owl:")).toList(), data.worlds);
	}

	/** The datasets per configuration: the closures of OWL cost much more than those of RDFS and of the rules. */
	private static int seedsOf(BaseReasoner reasoner) {
		return switch (reasoner) {
			case RDFS, JENA_RULES -> Integer.getInteger("incremental.seeds", 12);
			case OWL_MICRO -> Integer.getInteger("incremental.seeds", 12) / 2;
			default -> Integer.getInteger("incremental.seeds", 12) / 4;
		};
	}

	@ParameterizedTest(name = "{0} {1} {2} axioms={3}")
	@MethodSource("configurations")
	void incrementalIsTheSameAsFromNothing(BaseReasoner reasoner, String option, Mix mix, boolean axioms) {
		CheckDatasets.forEachSeed(Math.max(1, seedsOf(reasoner)), seed -> check(reasoner, option, mix, axioms, seed), seed -> dataOf(mix, axioms, seed).trig());
	}

	static Dataset dataOf(Mix mix, boolean axioms, long seed) {
		Dataset data = RandomDatasets.generate(seed, mix, true);
		return axioms ? data : withoutAxioms(data);
	}

	private static List<String> check(BaseReasoner reasoner, String option, Mix mix, boolean axioms, long seed) {
		Dataset data = dataOf(mix, axioms, seed);
		Sequence sequence = RandomUpdates.of(seed, data);
		Harness inc = openLazy(reasoner, option);
		Set<Piece> present = new LinkedHashSet<>(sequence.start());
		if (!sequence.start().isEmpty()) {
			inc.load(trig(sequence.start()));
		}
		List<String> problems = new ArrayList<>();
		compare(reasoner, option, inc, present, "start", problems);
		List<String> done = new ArrayList<>();
		for (Operation operation : sequence.operations()) {
			done.add(operation.toString());
			apply(inc, operation, present);
			if (operation.readAfter() || operation == sequence.operations().get(sequence.operations().size() - 1)) {
				compare(reasoner, option, inc, present, "after " + done, problems);
			}
			if (!problems.isEmpty()) {
				break;
			}
		}
		return problems;
	}

	static void apply(Harness inc, Operation operation, Set<Piece> present) {
		switch (operation.kind()) {
			case ADD -> {
				if (!operation.pieces().isEmpty()) {
					inc.load(trig(operation.pieces()));
					present.addAll(operation.pieces());
				}
			}
			case REMOVE -> {
				if (!operation.pieces().isEmpty()) {
					inc.remove(trig(operation.pieces()));
					present.removeAll(operation.pieces());
				}
			}
			case REMOVE_AND_ADD -> {
				if (!operation.pieces().isEmpty()) {
					inc.update("DELETE DATA {\n" + String.join("", Dataset.blocks(operation.pieces())) + "} ;\nINSERT DATA {\n" + String.join("", Dataset.blocks(operation.pieces())) + "}");
				}
			}
			case DROP_GRAPH -> {
				if (operation.graph() != null) {
					inc.update("DROP SILENT GRAPH " + operation.graph());
					present.removeIf(piece -> operation.graph().equals(piece.graph()));
				}
			}
			case CLEAR_DEFAULT -> {
				inc.update("CLEAR DEFAULT");
				present.removeIf(piece -> piece.graph() == null);
			}
			case ABORTED_WRITE -> {
				if (!operation.pieces().isEmpty()) {
					inc.dataset().begin(ReadWrite.WRITE);
					try {
						inc.load(trig(operation.pieces()));
						inc.rows("SELECT * WHERE { ?s ?p ?o } LIMIT 1");
					} finally {
						inc.dataset().abort();
						inc.dataset().end();
					}
				}
			}
		}
	}

	static String trig(List<Piece> pieces) {
		StringBuilder text = new StringBuilder();
		pieces.forEach(piece -> text.append(piece.trig()));
		return text.toString();
	}

	private static void compare(BaseReasoner reasoner, String option, Harness inc, Set<Piece> present, String when, List<String> problems) {
		Harness zero = openEager(reasoner, option);
		if (!present.isEmpty()) {
			zero.load(trig(new ArrayList<>(present)));
		}
		Map<String, Set<String>> expected = everything(zero);
		Map<String, Set<String>> actual = everything(inc);
		if (!expected.equals(actual)) {
			problems.add(when + ": " + difference(expected, actual));
		}
	}

	/** A dataset as it is by default; made under the same lock, so that the switch of another seed is not read by it. */
	private static Harness openLazy(BaseReasoner reasoner, String option) {
		synchronized (IncrementalDifferentialTest.class) {
			return open(reasoner, option);
		}
	}

	/** A dataset that computes every world first (the switch {@code dec.eagerWorlds}, read when the dataset is made), the reference of the lazy one. */
	private static Harness openEager(BaseReasoner reasoner, String option) {
		synchronized (IncrementalDifferentialTest.class) {
			System.setProperty("dec.eagerWorlds", "true");
			try {
				return open(reasoner, option);
			} finally {
				System.clearProperty("dec.eagerWorlds");
			}
		}
	}

	/** Every statement the answers give: the default graph, the named graphs, the counterparts, and the circles. */
	static Map<String, Set<String>> everything(Harness h) {
		Map<String, Set<String>> all = new TreeMap<>();
		h.snapshot().forEach((graph, rows) -> all.put(graph, masked(rows)));
		for (String row : h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?w } }")) {
			String name = row.substring(row.indexOf('=') + 1);
			all.put("counterpart " + name, masked(h.rows("SELECT ?s ?p ?o WHERE { GRAPH <" + name + "> { ?s ?p ?o } }")));
		}
		all.put("circles", new TreeSet<>(h.circles()));
		return all;
	}

	/** The labels of the blank nodes that the reasoner invents are different in every closure. */
	private static Set<String> masked(Set<String> rows) {
		Set<String> masked = new TreeSet<>();
		rows.forEach(row -> masked.add(row.replaceAll("(?<=[= ])[0-9a-fA-F]{8}-[0-9a-fA-F-]{20,}|(?<=[= ])_:[0-9a-fA-F-]{20,}", "_:invented")));
		return masked;
	}

	static String difference(Map<String, Set<String>> expected, Map<String, Set<String>> actual) {
		StringBuilder text = new StringBuilder();
		for (String key : new TreeSet<>(Stream.concat(expected.keySet().stream(), actual.keySet().stream()).toList())) {
			Set<String> missing = new TreeSet<>(expected.getOrDefault(key, Set.of()));
			missing.removeAll(actual.getOrDefault(key, Set.of()));
			Set<String> extra = new TreeSet<>(actual.getOrDefault(key, Set.of()));
			extra.removeAll(expected.getOrDefault(key, Set.of()));
			if (!missing.isEmpty() || !extra.isEmpty()) {
				text.append("\n  in ").append(key).append(": the evaluation from nothing has and the incremental one lacks ").append(missing.stream().limit(4).toList())
					.append("; the incremental one has more ").append(extra.stream().limit(4).toList());
			}
		}
		return text.toString();
	}
}
