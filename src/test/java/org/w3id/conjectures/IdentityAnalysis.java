/*
 * SPDX-License-Identifier: MIT
 * IdentityAnalysis.java - the analysis half of IdentityDiagnosis: what the identities of a closure of Full C are, why the production filter keeps them, and what the closure
 * of the schema costs and gives with fewer of them. Not a test; changes no production code.
 */
package org.w3id.conjectures;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * {@code analyse <folder> [dataset.trig] [--time] [--facts] [--only a,b,c] [--variants v1,v2]}: for each {@code cap-NNN.nt} of the folder (the schema and the identities that one closure of
 * {@code SliceLinks} was given), the components of the identities and their roles; with {@code --time} the closure with each variant of the identities (the environments of the rules and the time),
 * with {@code --facts} also the facts that the identities add.
 */
final class IdentityAnalysis {
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String SAME = OWL + "sameAs";
	private static final String DIFFERENT = OWL + "differentFrom";

	private IdentityAnalysis() {
	}

	/** One closure: its schema and its identities. */
	record Cap(String name, List<Triple> schema, List<Triple> identities) {
		List<Triple> all() {
			List<Triple> all = new ArrayList<>(schema);
			all.addAll(identities);
			return all;
		}
	}

	static boolean isIdentity(Triple t) {
		return t.getPredicate().isURI() && (t.getPredicate().getURI().equals(SAME) || t.getPredicate().getURI().equals(DIFFERENT));
	}

	static boolean isSame(Triple t) {
		return t.getPredicate().isURI() && t.getPredicate().getURI().equals(SAME);
	}

	static List<Cap> load(Path folder) throws IOException {
		List<Cap> caps = new ArrayList<>();
		for (String line : Files.readAllLines(folder.resolve("index.tsv"))) {
			String name = line.split("\t")[0];
			Graph g = RDFDataMgr.loadGraph(folder.resolve(name).toString());
			List<Triple> schema = new ArrayList<>();
			List<Triple> ids = new ArrayList<>();
			g.find().forEachRemaining(t -> (isIdentity(t) ? ids : schema).add(t));
			caps.add(new Cap(name, schema, ids));
		}
		return caps;
	}

	// ---- union-find over nodes ----
	static Object root(Map<Object, Object> parent, Object node) {
		Object at = node;
		while (true) {
			Object up = parent.putIfAbsent(at, at);
			if (up == null || up.equals(at)) {
				break;
			}
			at = up;
		}
		return at;
	}

	static Map<Object, List<Node>> components(List<Triple> ids, boolean sameOnly) {
		Map<Object, Object> parent = new HashMap<>();
		for (Triple t : ids) {
			if (sameOnly && !isSame(t)) {
				continue;
			}
			Object a = root(parent, key(t.getSubject()));
			Object b = root(parent, key(t.getObject()));
			if (!a.equals(b)) {
				parent.put(a, b);
			}
		}
		Map<Object, List<Node>> out = new LinkedHashMap<>();
		for (Object n : new ArrayList<>(parent.keySet())) {
			out.computeIfAbsent(root(parent, n), k -> new ArrayList<>()).add((Node) n);
		}
		return out;
	}

	static Object key(Node n) {
		return n;
	}

	/** The nodes that the schema mentions as subject or object. */
	static Set<Node> schemaTerms(List<Triple> schema) {
		Set<Node> out = new HashSet<>();
		for (Triple t : schema) {
			out.add(t.getSubject());
			out.add(t.getObject());
		}
		return out;
	}

	static boolean vocab(Node n) {
		return n.isURI() && (n.getURI().startsWith(RDF) || n.getURI().startsWith(RDFS) || n.getURI().startsWith(OWL));
	}

	/** The way the schema names a node: a summary of the statements of the schema that have it as subject or object. */
	static String role(Node n, List<Triple> schema) {
		Set<String> roles = new TreeSet<>();
		for (Triple t : schema) {
			String p = t.getPredicate().isURI() ? t.getPredicate().getURI() : "?";
			String shortP = p.substring(Math.max(p.lastIndexOf('#'), p.lastIndexOf('/')) + 1);
			if (t.getObject().equals(n)) {
				if (shortP.equals("first")) {
					roles.add("enumMember");
				} else if (shortP.equals("hasValue")) {
					roles.add("hasValue");
				} else if (shortP.equals("type")) {
					roles.add("typeObject");
				} else {
					roles.add("obj:" + shortP);
				}
			}
			if (t.getSubject().equals(n)) {
				roles.add("subj:" + shortP);
			}
		}
		return roles.toString();
	}

	static void analyse(Path folder, String[] args) throws Exception {
		List<String> rest = List.of(args).subList(2, args.length);
		boolean time = rest.contains("--time");
		boolean facts = rest.contains("--facts");
		Set<String> only = new HashSet<>();
		Set<String> variantsWanted = new HashSet<>();
		Path dataset = null;
		for (int i = 0; i < rest.size(); i++) {
			if (rest.get(i).equals("--only")) {
				only.addAll(List.of(rest.get(++i).split(",")));
			} else if (rest.get(i).equals("--variants")) {
				variantsWanted.addAll(List.of(rest.get(++i).split(",")));
			} else if (!rest.get(i).startsWith("--")) {
				dataset = Path.of(rest.get(i));
			}
		}
		Set<Node> usedAll = new HashSet<>();
		Set<Node> typedAll = new HashSet<>();
		if (dataset != null) {
			DatasetGraph ds = RDFDataMgr.loadDatasetGraph(dataset.toString());
			ds.find().forEachRemaining(q -> {
				usedAll.add(q.getPredicate());
				if (q.getPredicate().isURI() && q.getPredicate().getURI().equals(RDF + "type")) {
					typedAll.add(q.getObject());
				}
			});
			System.out.println("dataset: " + usedAll.size() + " predicates, " + typedAll.size() + " typed classes");
		}
		List<Cap> caps = load(folder);
		System.out.println("closures: " + caps.size());
		Map<String, Long> costs = new HashMap<>();
		for (Cap cap : caps) {
			if (!only.isEmpty() && !only.contains(cap.name().replace("cap-", "").replace(".nt", ""))) {
				continue;
			}
			describe(cap, usedAll, typedAll);
			if (time) {
				variants(cap, usedAll, typedAll, variantsWanted, facts);
			}
		}
	}

	private static void describe(Cap cap, Set<Node> usedAll, Set<Node> typedAll) {
		Set<Node> terms = schemaTerms(cap.schema());
		long same = cap.identities().stream().filter(IdentityAnalysis::isSame).count();
		long diff = cap.identities().size() - same;
		Map<Object, List<Node>> comps = components(cap.identities(), false);
		Map<Object, List<Node>> sameComps = components(cap.identities(), true);
		int withSchemaTerm = 0;
		int withVocab = 0;
		int dataOnly = 0;
		for (List<Node> k : comps.values()) {
			boolean st = k.stream().anyMatch(terms::contains);
			boolean v = k.stream().anyMatch(IdentityAnalysis::vocab);
			withSchemaTerm += st ? 1 : 0;
			withVocab += v ? 1 : 0;
			dataOnly += !st && !v ? 1 : 0;
		}
		System.out.printf("%s schema=%d identities=%d (sameAs %d, differentFrom %d) components(all)=%d components(sameAs)=%d with-schema-term=%d with-vocab=%d data-only=%d%n", cap.name(), cap.schema().size(),
			cap.identities().size(), same, diff, comps.size(), sameComps.size(), withSchemaTerm, withVocab, dataOnly);
		if (Boolean.getBoolean("components")) {
			for (List<Node> k : comps.values()) {
				List<Node> st = k.stream().filter(terms::contains).toList();
				long blanks = k.stream().filter(Node::isBlank).count();
				long edges = cap.identities().stream().filter(t -> k.contains(t.getSubject())).count();
				System.out.println("    component size=" + k.size() + " edges=" + edges + " schemaTerms=" + st.size() + " blanks=" + blanks + " uris=" + (k.size() - blanks) + " terms=" + st.stream().map(n -> n + " " + role(n, cap.schema())).toList());
			}
		}
	}

	/** The closure of the schema with a set of identities, timed, with the environments of the rules. */
	record Outcome(String variant, int identities, long millis, Set<String> envs, Set<Triple> closure, Set<Triple> sameFacts) {
	}

	static Map<String, List<Triple>> variantsOf(Cap cap, Set<Node> usedAll, Set<Node> typedAll) {
		Map<String, List<Triple>> out = new LinkedHashMap<>();
		Set<Node> terms = schemaTerms(cap.schema());
		List<Triple> ids = cap.identities();
		out.put("all", ids);
		out.put("none", List.of());
		// a: only the sameAs triples (a differentFrom does not put two nodes together)
		List<Triple> same = new ArrayList<>();
		for (Triple t : ids) {
			if (isSame(t)) {
				same.add(t);
			}
		}
		out.put("sameOnly", same);
		// b: the sameAs triples whose component (by sameAs only) has a node that the schema mentions or that is of the vocabularies
		Map<Object, List<Node>> sameComps = components(same, true);
		Set<Object> keep = new HashSet<>();
		Map<Object, Object> parent = new HashMap<>();
		for (Triple t : same) {
			Object a = root(parent, key(t.getSubject()));
			Object b = root(parent, key(t.getObject()));
			if (!a.equals(b)) {
				parent.put(a, b);
			}
		}
		for (List<Node> k : sameComps.values()) {
			if (k.stream().anyMatch(n -> terms.contains(n) || vocab(n))) {
				keep.add(root(parent, k.get(0)));
			}
		}
		List<Triple> sameTerm = new ArrayList<>();
		for (Triple t : same) {
			if (keep.contains(root(parent, key(t.getSubject())))) {
				sameTerm.add(t);
			}
		}
		out.put("sameInSchemaComponents", sameTerm);
		// c: the sameAs triples that have an end that the schema mentions (itself), plus nothing else (a mutant: it drops chains)
		List<Triple> own = new ArrayList<>();
		for (Triple t : same) {
			if (terms.contains(t.getSubject()) || terms.contains(t.getObject())) {
				own.add(t);
			}
		}
		out.put("sameOwnEnd", own);
		return out;
	}

	private static void variants(Cap cap, Set<Node> usedAll, Set<Node> typedAll, Set<String> wanted, boolean withFacts) {
		Map<String, List<Triple>> variants = variantsOf(cap, usedAll, typedAll);
		Outcome base = null;
		for (Map.Entry<String, List<Triple>> v : variants.entrySet()) {
			if (!wanted.isEmpty() && !wanted.contains(v.getKey()) && !v.getKey().equals("all")) {
				continue;
			}
			Outcome o = run(cap, v.getKey(), v.getValue(), usedAll, withFacts);
			if (base == null) {
				base = o;
			}
			Set<String> plus = new TreeSet<>(o.envs());
			plus.removeAll(base.envs());
			Set<String> minus = new TreeSet<>(base.envs());
			minus.removeAll(o.envs());
			String facts = "";
			if (o.closure() != null && base.closure() != null) {
				Set<Triple> lost = new HashSet<>(base.closure());
				lost.removeAll(o.closure());
				Set<Triple> sameLost = new HashSet<>(base.sameFacts());
				sameLost.removeAll(o.sameFacts());
				Map<String, Integer> byPred = new TreeMap<>();
				for (Triple t : lost) {
					byPred.merge(t.getPredicate().isURI() ? t.getPredicate().getLocalName() : "?", 1, Integer::sum);
				}
				facts = " factsLost=" + lost.size() + " " + byPred + " sameFactsLost=" + sameLost.size();
			}
			System.out.printf("  %s %-24s identities=%-3d ms=%-7d envs=%d envsLost=%d envsNew=%d%s%n", cap.name(), v.getKey(), v.getValue().size(), o.millis(), o.envs().size(), minus.size(), plus.size(), facts);
			// the environments that the identities add: by rule, and whether the atoms (the body, before the heads) are the ones of an environment that the closure without them has
			Set<String> keptBodies = new HashSet<>();
			for (String env : o.envs()) {
				keptBodies.add(env.contains(">") ? env.substring(0, env.indexOf('>')) : env);
			}
			Map<String, Integer> byRule = new TreeMap<>();
			int sameBody = 0;
			for (String env : minus) {
				byRule.merge(env.substring(0, env.indexOf('|')), 1, Integer::sum);
				sameBody += keptBodies.contains(env.contains(">") ? env.substring(0, env.indexOf('>')) : env) ? 1 : 0;
			}
			// the shadow of each lost environment: the same text with the nodes of each component, but its term, put back to the term; it must be an environment that the closure without the identities has
			if (!minus.isEmpty()) {
				Map<String, String> back = new LinkedHashMap<>();
				Set<Node> schemaTerms = schemaTerms(cap.schema());
				for (List<Node> k : components(cap.identities(), true).values()) {
					List<Node> terms = k.stream().filter(schemaTerms::contains).toList();
					if (terms.size() == 1) {
						for (Node n : k) {
							if (!n.equals(terms.get(0))) {
								back.put(n.toString(), terms.get(0).toString());
							}
						}
					}
				}
				int shadowed = 0;
				for (String env : minus) {
					String text = env;
					for (Map.Entry<String, String> b : back.entrySet()) {
						text = text.replace(b.getKey(), b.getValue());
					}
					shadowed += o.envs().contains(text) ? 1 : 0;
				}
				System.out.println("      shadowed (the environment with the nodes put back to their term is kept): " + shadowed + " of " + minus.size());
			}
			if (!minus.isEmpty()) {
				System.out.println("      lost by rule " + byRule + "; with the atoms of a kept environment: " + sameBody + " of " + minus.size());
			}
			minus.stream().limit(Integer.getInteger("showLost", 3)).forEach(s -> System.out.println("      lost: " + s));
			plus.stream().limit(3).forEach(s -> System.out.println("      new: " + s));
		}
	}

	/** The environments of the rules with the identities given (the production filter off), and the time of the closure. */
	private static Outcome run(Cap cap, String variant, List<Triple> ids, Set<Node> usedAll, boolean withFacts) {
		OWLFBRuleReasoner backend = new OWLFBRuleReasoner(OWLFBRuleReasonerFactory.theInstance());
		List<Triple> data = new ArrayList<>(ids);
		Node s = NodeFactory.createURI("urn:x:s");
		for (Node p : usedAll) {
			data.add(Triple.create(s, p, s));
		}
		boolean before = SliceLinks.filterIdentities;
		SliceLinks.filterIdentities = false;
		long began = System.nanoTime();
		Set<String> envs;
		try {
			envs = SliceLinks.environmentsOf(data, cap.schema(), backend);
		} finally {
			SliceLinks.filterIdentities = before;
		}
		long ms = (System.nanoTime() - began) / 1_000_000;
		Set<Triple> closure = null;
		Set<Triple> sameFacts = null;
		if (withFacts) {
			Graph g = GraphFactory.createDefaultGraph();
			cap.schema().forEach(g::add);
			ids.forEach(g::add);
			closure = new HashSet<>(backend.bind(g).find().toList());
			sameFacts = new HashSet<>();
			for (Triple t : closure) {
				if (isSame(t)) {
					sameFacts.add(t);
				}
			}
		}
		return new Outcome(variant, ids.size(), ms, envs, closure, sameFacts);
	}
}
