/*
 * SPDX-License-Identifier: MIT
 * Harness.java - fresh-dataset fixture and observation adapter of the acceptance battery.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ResultSet;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.out.NodeFmtLib;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.w3id.conjectures.DecDataset;

/**
 * One case = one fresh {@link DecDataset} (plan, section 1). Data goes in through SPARQL Update and is read
 * back through SPARQL on the dataset, i.e. through the public interface; nothing here touches the internal
 * worlds. Every update and query is recorded in {@link #log()}.
 *
 * <p>The plan's observations that have no public form in the reasoner under test (COUNT_W, ID(W), ORIGIN,
 * NEG, BAD, SUSPENDED, CALLS, VISITED, completeness state...) are in {@link PlanObservations}, and raise {@link NotObservable}.
 * The fixture files and the TriG text as data blocks are in {@link Fixtures}.
 */
public final class Harness implements HarnessCounterparts {
	static {
		// Jena's own initialisation must run first: starting from the RDFS reasoner alone (a single test class) the vocabulary classes find each other half built
		org.apache.jena.sys.JenaSystem.init();
	}

	/** Prefixes available to every fixture, query and update of the battery. */
	public static final String PREFIXES = """
		PREFIX : <urn:example:>
		PREFIX dec: <http://w3id.org/conjectures/>
		PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
		PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
		PREFIX owl: <http://www.w3.org/2002/07/owl#>
		PREFIX sh: <http://www.w3.org/ns/shacl#>
		PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
		""";

	/** The name of the graph of the SHACL validation report. */
	public static final String REPORT_GRAPH = "http://w3id.org/conjectures/validationReport";

	/** The dataset under test: a DEC dataset, or a plain Jena one for the native reference. */
	private final DatasetGraph dataset;
	/** True for TDB2 storage, where an update outside a transaction must be wrapped in its own write transaction. */
	private final boolean transactionalStorage;
	/** Every update, query and result of this dataset, in order (thread safe: case U07 reads concurrently). */
	private final List<String> log = java.util.Collections.synchronizedList(new ArrayList<>());
	/** The observations the plan needs that a soft check could not make; reported by {@link #finish()}. */
	private final List<String> missing = new ArrayList<>();
	/** The harnesses opened by the current case, for its log. */
	private static final List<Harness> OPENED = new ArrayList<>();

	/**
	 * Opens a dataset and starts its log.
	 *
	 * @param profile the profile, recorded in the log
	 * @param dataset the dataset under test
	 * @param description the backend description for the log
	 * @param transactionalStorage whether the storage is TDB2, where an update outside a transaction needs its own
	 */
	Harness(Profile profile, DatasetGraph dataset, String description, boolean transactionalStorage) {
		this.dataset = dataset;
		this.transactionalStorage = transactionalStorage;
		synchronized (OPENED) {
			OPENED.add(this);
		}
		log.add("# profile " + profile + ": " + description);
		log.add("# Jena " + org.apache.jena.Jena.VERSION);
		if (dataset instanceof DecDataset dec) {
			log.add("# reasoner build " + dec.version + " (" + dec.buildtime + ")");
			log.add("# root view: default graph (unionDefaultGraph=false)");
		}
	}

	/**
	 * A new dataset for the profile; the public root view is the default graph.
	 *
	 * @param profile the profile of the dataset
	 * @return this harness, for chaining
	 */
	public static Harness fresh(Profile profile) {
		return withReasoner(profile, profile.newReasoner(), profile.description());
	}

	/**
	 * A new dataset whose backend is a test-specific reasoner (e.g. RDFS plus an explicit test rule).
	 *
	 * @param profile the profile of the dataset
	 * @param reasoner the backend of the dataset
	 * @param description the description
	 * @return this harness, for chaining
	 */
	public static Harness withReasoner(Profile profile, Reasoner reasoner, String description) {
		return new Harness(profile, new DecDataset(null, false, false, 60000, reasoner, "0"), description, false);
	}

	/**
	 * A new empty directory under {@code target/<area>}, which is always writable; {@link TempDirectories} deletes it when the test ends.
	 *
	 * @param area the subdirectory of {@code target}
	 * @param prefix the prefix of the directory name
	 * @return the directory
	 */
	public static Path tempDirectory(String area, String prefix) {
		try {
			Path parent = Path.of("target", area);
			Files.createDirectories(parent);
			Path directory = Files.createTempDirectory(parent, prefix);
			TempDirectories.register(directory);
			return directory;
		} catch (IOException e) {
			throw new IllegalStateException("cannot create a directory under target/" + area, e);
		}
	}

	/**
	 * The reference backend: a plain in-memory Jena dataset, without the DEC wrapper (case A10).
	 *
	 * @return this harness, for chaining
	 */
	public static Harness nativeReference() {
		return new Harness(Profile.I0, DatasetGraphFactory.create(), "native Jena in-memory dataset, no DEC wrapper", false);
	}

	/** Starts a case: forgets the harnesses of the previous one. */
	static void beginCase() {
		synchronized (OPENED) {
			OPENED.clear();
		}
	}

	/**
	 * The logs of every harness opened since {@link #beginCase()}: inputs, queries, sorted results.
	 *
	 * @return the resulting text
	 */
	static String caseLog() {
		synchronized (OPENED) {
			StringBuilder text = new StringBuilder();
			for (int i = 0; i < OPENED.size(); i++) {
				text.append("=== dataset ").append(i + 1).append("\n").append(String.join("\n", OPENED.get(i).log)).append("\n");
			}
			return text.toString();
		}
	}

	/**
	 * Recorded updates, queries and results of this case, in order.
	 *
	 * @return the resulting list
	 */
	public List<String> log() {
		return log;
	}

	// ---- input

	/**
	 * Loads TriG text (default prefixes available) through one SPARQL INSERT DATA.
	 *
	 * @param trig TriG text; the default prefixes are available
	 * @return this harness, for chaining
	 */
	public Harness load(String trig) {
		return update("INSERT DATA {\n" + quadsAsSparql(trig) + "}");
	}

	/**
	 * Loads a fixture file from {@code batteria/fixture}.
	 *
	 * @param name the name
	 * @return this harness, for chaining
	 */
	public Harness loadFixture(String name) {
		return load(Fixtures.readFixture(name));
	}

	/**
	 * Removes the triples of the TriG text through one SPARQL DELETE DATA.
	 *
	 * @param trig TriG text; the default prefixes are available
	 * @return this harness, for chaining
	 */
	public Harness remove(String trig) {
		return update("DELETE DATA {\n" + quadsAsSparql(trig) + "}");
	}

	/**
	 * Runs a SPARQL Update (default prefixes available).
	 *
	 * @param sparqlUpdate the SPARQL update text; the default prefixes are available
	 * @return this harness, for chaining
	 */
	public Harness update(String sparqlUpdate) {
		String text = PREFIXES + sparqlUpdate;
		log.add("UPDATE\n" + sparqlUpdate);
		boolean ownTransaction = transactionalStorage && !dataset.isInTransaction();
		if (ownTransaction) {
			dataset.begin(org.apache.jena.query.ReadWrite.WRITE);
		}
		try {
			UpdateExec.dataset(dataset).update(UpdateFactory.create(text)).execute();
			if (ownTransaction) {
				dataset.commit();
			}
		} catch (RuntimeException e) {
			// what Fuseki does for a failed update: abort, so that the error that caused it is the one the caller sees
			if (ownTransaction) {
				dataset.abort();
			}
			throw e;
		} finally {
			if (ownTransaction) {
				dataset.end();
			}
		}
		return this;
	}

	/**
	 * SPARQL {@code CLEAR ALL}.
	 *
	 * @return this harness, for chaining
	 */
	public Harness clearAll() {
		return update("CLEAR ALL");
	}

	/**
	 * The quads of a TriG text as the body of one SPARQL data block.
	 *
	 * @param trig the TriG text, default prefixes available
	 * @return the SPARQL text
	 */
	private static String quadsAsSparql(String trig) {
		return String.join("", Fixtures.quadBlocks(trig));
	}

	/**
	 * Every statement visible through SPARQL, grouped by where it is visible: key {@code R} for the root view,
	 * the graph name for a named world. Names are shortened ({@code :} for urn:example:, {@code dec:}...).
	 * Empty worlds do not appear: SPARQL cannot enumerate them.
	  *
	  * @return the resulting map
	  */
	public Map<String, Set<String>> snapshot() {
		Map<String, Set<String>> view = new java.util.TreeMap<>();
		collect("SELECT ?s ?p ?o WHERE { ?s ?p ?o }", view, null);
		collect("SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }", view, "g");
		// the reserved graph of the counterparts is in no list of the graphs: it is asked for by its name
		collect("SELECT ?g ?s ?p ?o WHERE { BIND (dec:counterparts AS ?g) GRAPH dec:counterparts { ?s ?p ?o } }", view, "g");
		log.add("SNAPSHOT " + view.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().size()).toList());
		return view;
	}

	/**
	 * Runs a SELECT and files each row under its graph in the snapshot.
	 *
	 * @param query the SELECT, binding {@code ?s ?p ?o} and optionally the graph variable
	 * @param view the snapshot being built
	 * @param graphVariable the graph variable name, or null for the root view
	 */
	private void collect(String query, Map<String, Set<String>> view, String graphVariable) {
		inRead(() -> {
			try (QueryExecution qx = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + query), asDataset())) {
				ResultSet rs = qx.execSelect();
				while (rs.hasNext()) {
					QuerySolution row = rs.next();
					String key = graphVariable == null ? "R" : shorten(row.get(graphVariable).toString());
					String predicate = shorten(row.get("p").toString());
					// the time of the build is a metadatum read from build-info.properties when the dataset is made: a build that runs
					// in the meantime rewrites it, so two snapshots of the same data may differ only by it; the statement stays, its value does not
					String object = predicate.equals("dec:buildTime") ? "<build time>" : shorten(row.get("o").toString());
					view.computeIfAbsent(key, k -> new TreeSet<>()).add(shorten(row.get("s").toString()) + " " + predicate + " " + object);
				}
			}
			return null;
		});
	}

	/**
	 * Shortens the namespaces used by the battery, for readable messages.
	 *
	 * @param text the text
	 * @return the resulting text
	 */
	public static String shorten(String text) {
		return text.replace("urn:example:", ":").replace("http://w3id.org/conjectures/", "dec:")
			.replace("http://www.w3.org/1999/02/22-rdf-syntax-ns#", "rdf:").replace("http://www.w3.org/2000/01/rdf-schema#", "rdfs:")
			.replace("http://www.w3.org/2002/07/owl#", "owl:");
	}

	/**
	 * Inserts data blocks produced by {@link Fixtures#quadBlocks(String)} through one SPARQL INSERT DATA.
	 *
	 * @param blocks SPARQL data blocks as produced by {@code quadBlocks}
	 * @return this harness, for chaining
	 */
	public Harness insertBlocks(List<String> blocks) {
		return update("INSERT DATA {\n" + String.join("", blocks) + "}");
	}

	// ---- soft observations

	/**
	 * Runs a check where an observation may be missing: a {@link NotObservable} is recorded and the case goes on,
	 * so the checks that are observable still run; {@link #finish()} then fails the case. Any other assertion
	 * error is a real failure and propagates at once.
	  *
	  * @param check the check to run
	  * @return this harness, for chaining
	  */
	public Harness soft(Runnable check) {
		try {
			check.run();
		} catch (NotObservable e) {
			missing.add(e.getMessage().replaceFirst("^NOT_OBSERVABLE ", ""));
		}
		return this;
	}

	/** Fails with {@link NotObservable} if any soft check could not observe what the plan requires. */
	public void finish() {
		if (!missing.isEmpty()) {
			throw new NotObservable(missing.size() + " observation(s) of the plan", String.join(" | ", missing));
		}
	}

	// ---- observations through the public interface

	/**
	 * ASK on the public root view: {@code ASK { pattern }}.
	 *
	 * @param pattern the pattern text
	 * @return whether the condition described above holds
	 */
	public boolean askRoot(String pattern) {
		return ask("ASK { " + pattern + " }");
	}

	/**
	 * ASK on one explicitly named graph: {@code ASK { GRAPH :graph { pattern } }}.
	 *
	 * @param graph the graph name, e.g. {@code :G}
	 * @param pattern the pattern text
	 * @return whether the condition described above holds
	 */
	public boolean askGraph(String graph, String pattern) {
		return ask("ASK { GRAPH " + graph + " { " + pattern + " } }");
	}

	/**
	 * Runs an ASK query (default prefixes available).
	 *
	 * @param query the SPARQL query text; the default prefixes are available
	 * @return whether the condition described above holds
	 */
	public boolean ask(String query) {
		return inRead(() -> {
			try (QueryExecution qx = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + query), asDataset())) {
				boolean answer = qx.execAsk();
				log.add("ASK " + query.replaceAll("\\s+", " ") + " -> " + answer);
				return answer;
			}
		});
	}

	/**
	 * Runs a read, inside its own read transaction when the thread is not in one, on every storage (in memory too):
	 * what Fuseki does for every query.
	 *
	 * @param <T> the result type
	 * @param body the read
	 * @return what the read returns
	 */
	private <T> T inRead(java.util.function.Supplier<T> body) {
		boolean ownTransaction = !dataset.isInTransaction();
		if (ownTransaction) {
			dataset.begin(org.apache.jena.query.ReadWrite.READ);
		}
		try {
			return body.get();
		} finally {
			if (ownTransaction) {
				dataset.end();
			}
		}
	}

	/**
	 * Runs a SELECT and returns the binding rows as sorted strings (order is never compared).
	 *
	 * @param query the SPARQL query text; the default prefixes are available
	 * @return the resulting rows, sorted
	 */
	public Set<String> rows(String query) {
		Set<String> rows = new TreeSet<>();
		inRead(() -> {
			try (QueryExecution qx = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + query), asDataset())) {
				ResultSet rs = qx.execSelect();
				while (rs.hasNext()) {
					QuerySolution row = rs.next();
					StringBuilder text = new StringBuilder();
					row.varNames().forEachRemaining(v -> text.append('?').append(v).append('=').append(row.get(v)).append(' '));
					rows.add(text.toString().trim());
				}
			}
			return null;
		});
		log.add("SELECT " + query.replaceAll("\\s+", " ") + " -> " + rows);
		return rows;
	}

	/**
	 * The dataset exposed to SPARQL, the same way the existing tests and the Fuseki service use it.
	 *
	 * @return the result
	 */
	private Dataset asDataset() {
		return DatasetFactory.wrap(dataset);
	}

	/**
	 * Whether a triple (text of a TriG triple, e.g. {@code ":item :p :v"}) is visible in the root view.
	 *
	 * @param triple the triple text, e.g. {@code :item :p :v}
	 * @return whether the condition described above holds
	 */
	public boolean inRoot(String triple) {
		return askRoot(triple);
	}

	/**
	 * Asserts that a triple is (or is not) visible in the root view R.
	 *
	 * @param triple the triple text, e.g. {@code :item :p :v}
	 * @param present whether the triple must be present
	 * @return this harness, for chaining
	 */
	public Harness expectRoot(String triple, boolean present) {
		assertEquals(present, inRoot(triple), (present ? "expected in R: " : "forbidden in R: ") + triple);
		return this;
	}

	/**
	 * Asserts that a triple is (or is not) visible in the named world {@code graph}.
	 *
	 * @param graph the graph name, e.g. {@code :G}
	 * @param triple the triple text, e.g. {@code :item :p :v}
	 * @param present whether the triple must be present
	 * @return this harness, for chaining
	 */
	public Harness expectWorld(String graph, String triple, boolean present) {
		assertEquals(present, inWorld(graph, triple),
			(present ? "expected in world " : "forbidden in world ") + graph + ": " + triple);
		return this;
	}

	/**
	 * Whether a triple is visible in the named world (named graph) {@code graph}, e.g. {@code ":inner"}.
	 *
	 * @param graph the graph name, e.g. {@code :G}
	 * @param triple the triple text, e.g. {@code :item :p :v}
	 * @return whether the condition described above holds
	 */
	public boolean inWorld(String graph, String triple) {
		return askGraph(graph, triple);
	}

	// ---- observations of the evaluation

	/**
	 * The circular attributions found by the last evaluation, through {@code DecDataset#getCircles()}.
	 *
	 * @return one message per circle; empty when there were none
	 */
	public List<String> circles() {
		return inRead(() -> ((DecDataset) dataset).getCircles());
	}

	/**
	 * The results of the SHACL validation report ({@code GRAPH dec:validationReport}), one row per result with the focus
	 * node, the world it was found in ({@code dec:reality} for the reality alone) and the severity.
	 *
	 * @return the resulting rows, sorted; empty when the data conform
	 */
	public Set<String> validationReport() {
		return rows("SELECT ?focus ?world ?severity WHERE { GRAPH dec:validationReport { ?r a sh:ValidationResult ; sh:focusNode ?focus ; "
			+ "dec:validatedWorld ?world ; sh:resultSeverity ?severity } }");
	}

	/**
	 * The rows that a SELECT binding one variable to worlds of the examples gives: {@code ?variable=urn:example:name}, one per name.
	 *
	 * @param variable the variable of the query, without the question mark
	 * @param names the local names of the worlds in the namespace of the examples
	 * @return the rows
	 */
	public static Set<String> worldRows(String variable, String... names) {
		Set<String> rows = new TreeSet<>();
		for (String name : names) {
			rows.add("?" + variable + "=urn:example:" + name);
		}
		return rows;
	}

	/** Fails when an IRI of the root view, of any world or of the graph of the counterparts is an internal identifier of the dataset: they never come out. */
	public void assertNoInternalIdentifiers() {
		Set<String> iris = rows("SELECT DISTINCT ?x WHERE { { ?x ?p ?o } UNION { ?s ?p ?x } UNION { GRAPH ?g { { ?x ?p ?o } UNION { ?s ?p ?x } } } UNION { GRAPH dec:counterparts { { ?x ?p ?o } UNION { ?s ?p ?x } } } FILTER (isIRI(?x)) }");
		for (String row : iris) {
			String iri = row.replace("?x=", "");
			assertFalse(iri.contains("/g:") || iri.contains("/t:") || iri.contains("rdfstar") || iri.contains("reification/"), "internal identifier in an answer: " + iri);
		}
	}

	/**
	 * The dataset under test as a Jena DatasetGraph (transactions, concurrency cases).
	 *
	 * @return the result
	 */
	public DatasetGraph dataset() {
		return dataset;
	}

	/**
	 * Runs a CONSTRUCT and returns the constructed triples as sorted strings.
	 *
	 * @param query the SPARQL query text; the default prefixes are available
	 * @return the resulting rows, sorted
	 */
	public Set<String> construct(String query) {
		Set<String> triples = new TreeSet<>();
		try (QueryExecution qx = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + query), asDataset())) {
			qx.execConstructTriples().forEachRemaining(t -> triples.add(NodeFmtLib.strNT(t.getSubject()) + " "
				+ NodeFmtLib.strNT(t.getPredicate()) + " " + NodeFmtLib.strNT(t.getObject())));
		}
		log.add("CONSTRUCT " + query.replaceAll("\\s+", " ") + " -> " + triples);
		return triples;
	}

	/**
	 * The statements of the test vocabulary (predicates in {@code urn:example:} plus the three reification
	 * predicates) in the root view and in every named graph: the "service triples" that are ignored are all the
	 * others (RDFS/OWL axioms, DEC bookkeeping). Binding sets, never order.
	  *
	  * @return the resulting rows, sorted
	  */
	public Set<String> vocabularyRows() {
		return rows("""
			SELECT ?g ?s ?p ?o WHERE {
			  { ?s ?p ?o } UNION { GRAPH ?g { ?s ?p ?o } }
			  FILTER (STRSTARTS(STR(?p), "urn:example:") || ?p IN (rdf:subject, rdf:predicate, rdf:object))
			}""");
	}

}
