/*
 * SPDX-License-Identifier: MIT
 * MeasureScenario.java - the scenarios of the measurement bench of the reasoner 2.0: what is loaded before an evaluation is measured.
 */
package org.w3id.conjectures;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.system.StreamRDFBase;
import org.apache.jena.sparql.core.Quad;

/**
 * One scenario of {@link Measure20}: a name, the family it belongs to and the quads to load in a fresh dataset. The quads are read once and kept, so that every run of the
 * scenario loads exactly the same statements (and with the same blank node labels).
 *
 * <p>The families: the Renaissance paintings of the evaluation of the 1.0 in the sizes that exist (only these are used to compare the 1.0 and the 2.0), the dataset of
 * {@code ControlCostTest}, and the diamonds of citations of {@code CounterpartsDiamondMeasure} with and without a shared world. The generators of the last two repeat those
 * of the tests, which keep theirs private, so a change there is not followed here: the data of the scenario are the ones of the day the bench was written.
 *
 * <p>State: the quads, read the first time {@link #payload()} is called. Used by {@link Measure20} and {@link MeasureRunner}.
 */
final class MeasureScenario {
	/**
	 * What a scenario loads.
	 *
	 * @param quads the declared statements, the default graph ones with the generated default graph node
	 * @param triples how many statements there are
	 * @param graphs how many named graphs hold some
	 */
	record Payload(List<Quad> quads, long triples, int graphs) {
	}

	private static final String PREFIXES = """
		@prefix : <urn:example:> .
		@prefix dec: <http://w3id.org/conjectures/> .
		@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
		@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
		@prefix owl: <http://www.w3.org/2002/07/owl#> .
		@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
		""";

	/** The four governing predicates, as in the battery ({@code Data.GOV}). */
	private static final String GOV = """
		:believes a dec:doxasticPredicate .
		:knows a dec:epistemicPredicate .
		:supposes a dec:conjecturalPredicate .
		:quotes a dec:verbatimPredicate .
		""";

	private final String family;
	private final String name;
	private final Supplier<Payload> source;
	private Payload payload;

	private MeasureScenario(String family, String name, Supplier<Payload> source) {
		this.family = family;
		this.name = name;
		this.source = source;
	}

	/** @return the family: {@code renaissance}, {@code cost} or {@code diamonds} */
	String family() {
		return family;
	}

	/** @return the name of the scenario, unique in a bench */
	String name() {
		return name;
	}

	/** @return the statements to load, read the first time */
	synchronized Payload payload() {
		if (payload == null) {
			payload = source.get();
		}
		return payload;
	}

	/**
	 * The Renaissance paintings of the evaluation of the 1.0 in one size, with the controls of one configuration. The configurations are those of that evaluation, declared in
	 * the data as the 2.0 reads them: A the data as they are, B with {@code dec:closedFor} for the three predicates the evaluation closes, C with also {@code dec:checkInconsistencies}
	 * (the fifth measure of the 1.0). The 1.0 keeps a single {@code rdf:subject dec:closedFor} for each load, so it loaded the dataset once for each predicate; the 2.0 has
	 * no such limit and the declarations are all in one load.
	 *
	 * @param data the folder {@code data} of {@code docs/paper/evaluation-dec-1.0}
	 * @param size {@code 2500}, {@code 5000} or {@code 10k}
	 * @param config {@code A}, {@code B} or {@code C}
	 * @return the scenario
	 */
	static MeasureScenario renaissance(Path data, String size, String config) {
		return renaissance(data, size, config, List.of());
	}

	/**
	 * The same, with more files of data loaded after the ones of the size and before the controls (the inert data and the copies of the worlds).
	 *
	 * @param data the folder {@code data} of {@code docs/paper/evaluation-dec-1.0}
	 * @param size {@code 2500}, {@code 5000} or {@code 10k}
	 * @param config {@code A}, {@code B} or {@code C}
	 * @param extra the files of TriG added to the dataset of the size
	 * @return the scenario
	 */
	static MeasureScenario renaissance(Path data, String size, String config, List<Path> extra) {
		List<Path> files = new ArrayList<>();
		files.add(data.resolve("renaissance-wd-" + size + ".trig"));
		files.addAll(extra);
		if (!config.equals("A")) {
			for (String closed : List.of("mainAuthor", "commissionedBy", "conservationState")) {
				files.add(data.resolve("controls").resolve("closed-" + closed + ".trig"));
			}
		}
		if (config.equals("C")) {
			files.add(data.resolve("controls").resolve("check.trig"));
		}
		return new MeasureScenario("renaissance", "wd-" + size + "/" + config, () -> {
			List<String> texts = new ArrayList<>();
			for (Path file : files) {
				try {
					texts.add(Files.readString(file));
				} catch (java.io.IOException e) {
					throw new IllegalStateException("cannot read " + file + ": " + e.getMessage(), e);
				}
			}
			return parse(texts);
		});
	}

	/**
	 * The dataset of {@code ControlCostTest}: worlds that cite each other, odd ones believed and even ones supposed, each holding an axiom of OWL and an individual, with
	 * {@code dec:checkInconsistencies}.
	 *
	 * @param n the number of worlds (the test uses 12)
	 * @return the scenario
	 */
	static MeasureScenario worldsThatCiteEachOther(int n) {
		return new MeasureScenario("cost", "control-cost-" + n, () -> {
			StringBuilder data = new StringBuilder(PREFIXES).append(GOV).append("[] dec:checkInconsistencies true .\n");
			for (int i = 1; i <= n; i++) {
				data.append(":Reporter").append(i).append(i % 2 == 0 ? " :supposes " : " :believes ").append(":Note").append(i).append(" .\n");
			}
			for (int i = 1; i <= n; i++) {
				data.append(":Note").append(i).append(" {\n:Thing").append(i).append(" a :Clue .\n:Reporter owl:disjointWith :Superhero .\n:Person").append(i).append(" a :Reporter .\n");
				for (int j = 1; j <= n; j++) {
					if (j != i) {
						data.append(":Editor").append(i).append(j % 2 == 0 ? " :supposes " : " :believes ").append(":Note").append(j).append(" .\n");
					}
				}
				data.append("}\n");
			}
			return parse(List.of(data.toString()));
		});
	}

	/**
	 * A chain of diamonds of citations: the publisher believes {@code :Desk0}; each desk is cited by {@code width} accounts, each of which cites the next desk. With
	 * {@code shared} every desk and account declares the shared world {@code :sh}, so that each citation receives something and the counterparts exist.
	 *
	 * @param depth the number of diamonds in series
	 * @param width the number of accounts between a desk and the next
	 * @param shared whether a shared world is declared in every desk and account
	 * @return the scenario, with {@code dec:useCounterparts true} as {@code CounterpartsDiamondMeasure}
	 */
	static MeasureScenario diamonds(int depth, int width, boolean shared) {
		return new MeasureScenario("diamonds", "diamonds-d" + depth + "-w" + width + (shared ? "-shared" : "-noshared"), () -> {
			StringBuilder data = new StringBuilder(PREFIXES).append(GOV).append("[] dec:useCounterparts true .\n");
			String shares = shared ? ":sh a dec:sharedWorld .\n" : "";
			data.append(":Publisher :believes :Desk0 .\n");
			if (shared) {
				data.append(":sh {\n:rule :v :shared .\n}\n");
			}
			for (int level = 0; level < depth; level++) {
				data.append(":Desk").append(level).append(" {\n").append(content("Desk" + level)).append(shares);
				for (int reporter = 1; reporter <= width; reporter++) {
					data.append(":Reporter").append(reporter).append("OfDesk").append(level).append(" :believes :Account").append(reporter).append("OfDesk").append(level).append(" .\n");
				}
				data.append("}\n");
				for (int reporter = 1; reporter <= width; reporter++) {
					String account = "Account" + reporter + "OfDesk" + level;
					data.append(":").append(account).append(" {\n").append(content(account)).append(shares).append(":Editor").append(reporter).append("OfDesk").append(level)
						.append(" :believes :Desk").append(level + 1).append(" .\n}\n");
				}
			}
			data.append(":Desk").append(depth).append(" {\n").append(content("Desk" + depth)).append(":Desk").append(depth).append(" a :Newspaper .\n}\n");
			return parse(List.of(data.toString()));
		});
	}

	/** What every world holds for the backend to work on: a class, an axiom and an individual. */
	private static String content(String name) {
		return ":Reporter rdfs:subClassOf :Person .\n:Person owl:disjointWith :Machine .\n:Author" + name + " a :Reporter .\n";
	}

	/** Reads TriG texts (the ones of a file carry their own prefixes) into one list of quads. */
	private static Payload parse(List<String> texts) {
		List<Quad> quads = new ArrayList<>();
		for (String text : texts) {
			RDFParser.create().fromString(text).lang(Lang.TRIG).parse(new StreamRDFBase() {
				@Override
				public void triple(Triple triple) {
					quads.add(Quad.create(Quad.defaultGraphNodeGenerated, triple));
				}

				@Override
				public void quad(Quad quad) {
					quads.add(quad.isDefaultGraph() ? Quad.create(Quad.defaultGraphNodeGenerated, quad.asTriple()) : quad);
				}
			});
		}
		Set<Node> graphs = new HashSet<>();
		for (Quad quad : quads) {
			if (!Quad.isDefaultGraph(quad.getGraph())) {
				graphs.add(quad.getGraph());
			}
		}
		return new Payload(quads, quads.size(), graphs.size());
	}

	@Override
	public String toString() {
		return name;
	}
}
