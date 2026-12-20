package org.w3id.conjectures;

import java.io.StringReader;
import java.util.*;
import org.apache.jena.graph.*;
import org.apache.jena.rdf.model.*;
import org.apache.jena.reasoner.*;
import org.apache.jena.reasoner.rulesys.*;
import org.apache.jena.riot.*;
import org.apache.jena.sparql.graph.GraphFactory;

/** Test support, from the independent tester's kit (resources/controesempi-slicing/Kit.java.txt): compares the cut validation with Jena's on the whole union of two graphs given as Turtle, for Micro, Mini and Full, with parts raw and closed. */
public class SlicingKit {
	public static final String PRE = "@prefix ex: <urn:ex:> . @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> . @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> . @prefix owl: <http://www.w3.org/2002/07/owl#> . @prefix xsd: <http://www.w3.org/2001/XMLSchema#> . @prefix skos: <http://www.w3.org/2004/02/skos/core#> . ";
	static String[] PROFILES = { OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI };
	static String[] NAMES = { "Micro", "Mini", "Full" };

	static { org.apache.jena.sys.JenaSystem.init(); }

	public static Graph parse(String ttl) {
		Graph g = GraphFactory.createDefaultGraph();
		RDFParser.create().source(new StringReader(PRE + ttl)).lang(Lang.TURTLE).parse(g);
		return g;
	}

	static void reset() {
		for (String p : new String[] { "dec.opt.slicing", "dec.opt.slicing.min", "dec.opt.slicing.auto", "dec.opt.slicing.maxSlice" }) {
			System.clearProperty(p);
		}
		SlicedValidation.vocabulary = null;
	}

	static void init() {
		System.setProperty("dec.opt.slicing", "true");
		System.setProperty("dec.opt.slicing.min", "1");
		System.setProperty("dec.opt.slicing.auto", "false");
		System.setProperty("dec.opt.slicing.maxSlice", "1");
	}

	/** returns number of differences (verdict or blamed nodes) */
	public static int run(String name, String ttlA, String ttlB) {
		init();
		int diffs = 0;
		for (int mode = 0; mode < 2; mode++) {
			for (int i = 0; i < 3; i++) {
				String r = one(PROFILES[i], parse(ttlA), parse(ttlB), mode == 1);
				boolean bad = r.startsWith("DIFF");
				if (bad) diffs++;
				if (bad || System.getProperty("kit.all") != null) System.out.println((bad ? "** " : "   ") + name + " " + NAMES[i] + (mode == 1 ? " closed " : " raw    ") + r);
			}
		}
		return diffs;
	}

	static Graph closure(Reasoner b, Graph g) {
		Graph out = GraphFactory.createDefaultGraph();
		ModelFactory.createInfModel(b, ModelFactory.createModelForGraph(g)).getGraph().find().forEachRemaining(out::add);
		return out;
	}

	public static String one(String profile, Graph a, Graph b, boolean closed) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Graph axioms = GraphFactory.createDefaultGraph();
		ModelFactory.createInfModel(backend, ModelFactory.createDefaultModel()).getGraph().find().forEachRemaining(axioms::add);
		Graph pa = a, pb = b;
		if (closed) { pa = closure(backend, a); pb = closure(backend, b); }
		Graph full = GraphFactory.createDefaultGraph();
		pa.find().forEachRemaining(full::add);
		pb.find().forEachRemaining(full::add);
		Graph thin = GraphFactory.createDefaultGraph();
		for (Graph p : List.of(pa, pb)) p.find().filterDrop(axioms::contains).forEachRemaining(thin::add);
		ValidityReport expected;
		try { expected = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(full)).validate(); }
		catch (RuntimeException e) { return "jena-exception-on-whole (skipped): " + e.getMessage(); }
		if (System.getProperty("kit.reference", "thin").equals("thin")) expected = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(thin)).validate();
		ValidityReport expected2 = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(System.getProperty("kit.reference", "thin").equals("thin") ? thin : full)).validate();
		if (expected2.isValid() != expected.isValid() || !OwlControl.focuses(expected).equals(OwlControl.focuses(expected2))) return "FLAKY Jena itself: " + OwlControl.focuses(expected) + " vs " + OwlControl.focuses(expected2);
		final Graph fa = pa, fb = pb;
		List<String> why = new ArrayList<>();
		SlicedValidation.declined = why::add;
		SlicedValidation sv = new SlicedValidation();
		ValidityReport actual;
		try { actual = sv.validate(backend, thin, List.of(fa, fb), part -> {
			Graph withAx = GraphFactory.createDefaultGraph(); part.find().forEachRemaining(withAx::add);
			return ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(withAx)).validate().isValid();
		}); } catch (RuntimeException e) { SlicedValidation.declined = null; return "DIFF cut throws " + e + " while the whole does not"; }
		SlicedValidation.declined = null;
		String ev = expected.isValid() ? "valid" : "INVALID";
		if (actual == null) return "declined (" + why + ") whole=" + ev;
		String av = actual.isValid() ? "valid" : "INVALID";
		if (expected.isValid() != actual.isValid()) return "DIFF verdict: Jena=" + ev + " cut=" + av;
		if (!expected.isValid() && !OwlControl.focuses(expected).equals(OwlControl.focuses(actual))) { if (System.getProperty("kit.verbose") != null) { StringBuilder sb = new StringBuilder(); expected.getReports().forEachRemaining(x -> sb.append("   E: ").append(x).append('\n')); actual.getReports().forEachRemaining(x -> sb.append("   A: ").append(x).append('\n')); System.out.println(sb); } } 
		if (!expected.isValid() && !OwlControl.focuses(expected).equals(OwlControl.focuses(actual))) return "DIFF blamed: " + OwlControl.focuses(expected) + " vs " + OwlControl.focuses(actual);
		return "agree " + ev + " (cut)";
	}
}
