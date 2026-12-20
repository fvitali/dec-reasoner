package org.w3id.conjectures;

import java.util.*;
import org.apache.jena.graph.*;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.sparql.graph.GraphFactory;

/** Test support, from the independent tester's fuzzer (resources/controesempi-slicing/Fuzz.java.txt): random unions with a wide vocabulary of constructs. */
public class SlicingFuzz {
	static final String EX = "urn:ex:", RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#", RDFS = "http://www.w3.org/2000/01/rdf-schema#", OWL = "http://www.w3.org/2002/07/owl#", SKOS = "http://www.w3.org/2004/02/skos/core#";
	static Node u(String s) { return NodeFactory.createURI(s); }
	static Node ex(String s) { return u(EX + s); }
	static final Node TYPE = u(RDF + "type");
	static Triple t(Node s, Node p, Node o) { return Triple.create(s, p, o); }
	static <T> T pick(Random r, List<T> l) { return l.get(r.nextInt(l.size())); }

	static List<Node> classes, props, inds, vocabClasses, annots;
	static void vocab(int nInd) {
		classes = new ArrayList<>(); props = new ArrayList<>(); inds = new ArrayList<>();
		for (int i = 0; i < 5; i++) classes.add(ex("C" + i));
		classes.add(u(SKOS + "Concept")); classes.add(u(SKOS + "Collection"));
		for (int i = 0; i < 5; i++) props.add(ex("p" + i));
		props.add(u(SKOS + "broader"));
		for (int i = 0; i < nInd; i++) inds.add(ex("i" + i));
		vocabClasses = List.of(u(RDF + "Property"), u(RDFS + "Resource"), u(OWL + "Thing"), u(RDFS + "Class"), u(OWL + "Class"), u(OWL + "Nothing"), u(RDFS + "Literal"), u(OWL + "ObjectProperty"), u(OWL + "FunctionalProperty"), u(OWL + "Restriction"), u(RDFS + "Datatype"));
		annots = List.of(u(RDFS + "label"), u(RDFS + "comment"), u(RDFS + "seeAlso"), u(RDFS + "isDefinedBy"), u(OWL + "sameAs"), u(OWL + "differentFrom"), TYPE, u(RDFS + "subClassOf"), u(RDFS + "member"));
	}
	static Node anyNode(Random r) { int k = r.nextInt(10); return k < 6 ? pick(r, inds) : k < 7 ? pick(r, classes) : k < 8 ? pick(r, props) : k < 9 ? pick(r, vocabClasses) : pick(r, annots); }
	static Node lit(Random r) { return r.nextBoolean() ? NodeFactory.createLiteralByValue(r.nextInt(3), XSDDatatype.XSDinteger) : NodeFactory.createLiteralString("l" + r.nextInt(3)); }

	static List<Triple> schema(Random r, int n) {
		List<Triple> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			Node c = pick(r, classes), c2 = pick(r, classes), p = pick(r, props), p2 = pick(r, props);
			int k = r.nextInt(34);
			switch (k) {
				case 0 -> out.add(t(c, u(RDFS + "subClassOf"), c2));
				case 1 -> out.add(t(p, u(RDFS + "subPropertyOf"), p2));
				case 2, 3 -> out.add(t(p, u(RDFS + "domain"), c));
				case 4, 5 -> out.add(t(p, u(RDFS + "range"), c));
				case 6 -> out.add(t(p, u(OWL + "inverseOf"), p2));
				case 7, 8 -> out.add(t(p, TYPE, u(OWL + "FunctionalProperty")));
				case 9 -> out.add(t(p, TYPE, u(OWL + "InverseFunctionalProperty")));
				case 10 -> out.add(t(p, TYPE, u(OWL + "SymmetricProperty")));
				case 11 -> out.add(t(p, TYPE, u(OWL + "TransitiveProperty")));
				case 12, 13, 14 -> out.add(t(c, u(OWL + "disjointWith"), c2));
				case 15 -> out.add(t(c, u(OWL + "equivalentClass"), c2));
				case 16 -> out.add(t(p, u(OWL + "equivalentProperty"), p2));
				case 17 -> { out.add(t(p, TYPE, u(OWL + "ObjectProperty"))); }
				case 18 -> { // vocabulary class as super / filler / domain / range
					Node v = pick(r, vocabClasses);
					switch (r.nextInt(4)) { case 0 -> out.add(t(c, u(RDFS + "subClassOf"), v)); case 1 -> out.add(t(p, u(RDFS + "domain"), v)); case 2 -> out.add(t(p, u(RDFS + "range"), v)); default -> out.add(t(c, u(OWL + "equivalentClass"), v)); } }
				case 19 -> { // vocabulary class as constrained
					Node v = pick(r, vocabClasses);
					switch (r.nextInt(3)) { case 0 -> out.add(t(v, u(RDFS + "subClassOf"), c)); case 1 -> out.add(t(v, u(OWL + "disjointWith"), c)); default -> out.add(t(c, u(OWL + "equivalentClass"), v)); } }
				case 20, 21 -> { // schema on vocabulary predicates (annotation, type, sameAs)
					Node a = pick(r, annots);
					switch (r.nextInt(5)) { case 0 -> out.add(t(a, u(RDFS + "domain"), c)); case 1, 2 -> out.add(t(a, u(RDFS + "range"), c)); case 3 -> out.add(t(a, TYPE, u(OWL + "FunctionalProperty"))); default -> out.add(t(a, TYPE, u(OWL + "InverseFunctionalProperty"))); } }
				case 22 -> out.add(t(p, u(RDFS + "subPropertyOf"), pick(r, annots)));
				case 23 -> out.add(t(pick(r, annots), u(RDFS + "subPropertyOf"), p));
				case 24 -> { // enumeration
					Node e = ex("E" + r.nextInt(3)); Node tail = u(RDF + "nil");
					for (int j = 0; j < 1 + r.nextInt(3); j++) { Node cell = NodeFactory.createBlankNode(); out.add(t(cell, u(RDF + "first"), pick(r, inds))); out.add(t(cell, u(RDF + "rest"), tail)); tail = cell; }
					out.add(t(e, TYPE, u(OWL + "Class"))); out.add(t(e, u(OWL + "oneOf"), tail));
					if (r.nextBoolean()) out.add(t(p, u(RDFS + "range"), e)); else out.add(t(e, u(OWL + "disjointWith"), c)); }
				case 25 -> out.add(t(pick(r, inds), TYPE, c)); // individual typed in schema position? (data)
				default -> { // restriction
					Node res = NodeFactory.createBlankNode();
					if (r.nextInt(8) == 0) p = TYPE; // a restriction on a constant of the rules
					out.add(t(res, TYPE, u(OWL + "Restriction"))); out.add(t(res, u(OWL + "onProperty"), p));
					if (r.nextInt(4) == 0) out.add(t(res, u(OWL + "onProperty"), p2)); // 2 properties: should be refused or weird
					out.add(t(c, u(RDFS + "subClassOf"), res));
					switch (r.nextInt(7)) {
						case 0 -> out.add(t(res, u(OWL + "maxCardinality"), NodeFactory.createLiteralByValue(r.nextInt(2), XSDDatatype.XSDnonNegativeInteger)));
						case 1 -> out.add(t(res, u(OWL + "allValuesFrom"), r.nextInt(5) == 0 ? pick(r, vocabClasses) : c2));
						case 2 -> out.add(t(res, u(OWL + "someValuesFrom"), r.nextInt(5) == 0 ? pick(r, vocabClasses) : c2));
						case 3 -> out.add(t(res, u(OWL + "minCardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)));
						case 4 -> out.add(t(res, u(OWL + "cardinality"), NodeFactory.createLiteralByValue(r.nextInt(3), XSDDatatype.XSDnonNegativeInteger)));
						case 5 -> out.add(t(res, u(OWL + "maxCardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)));
						default -> out.add(t(res, u(OWL + "hasValue"), pick(r, inds)));
					} }
			}
		}
		return out;
	}

	static List<Triple> data(Random r, int n, int clusters) {
		List<Triple> out = new ArrayList<>();
		int size = Math.max(1, inds.size() / clusters);
		for (int i = 0; i < n; i++) {
			int cl = r.nextInt(clusters);
			Node s = r.nextInt(8) == 0 ? anyNode(r) : inds.get(Math.min(inds.size() - 1, cl * size + r.nextInt(size)));
			Node o = r.nextInt(4) == 0 ? anyNode(r) : r.nextInt(3) == 0 ? pick(r, inds) : inds.get(Math.min(inds.size() - 1, cl * size + r.nextInt(size)));
			if (r.nextInt(25) == 0) s = NodeFactory.createBlankNode("b" + r.nextInt(3));
			int k = r.nextInt(18);
			if (k >= 14 && r.nextInt(8) != 0) {
				k = r.nextInt(14); // the identities and values on terms used as classes and predicates are rarer, and the graph that has one is not cut
			}
			switch (k) {
				// identities and functional values on terms used as classes and as predicates
				case 14 -> out.add(t(pick(r, classes), u(OWL + "sameAs"), pick(r, classes)));
				case 15 -> out.add(t(pick(r, props), u(OWL + "sameAs"), pick(r, props)));
				case 16 -> out.add(t(s, pick(r, props), pick(r, classes)));
				case 17 -> out.add(t(pick(r, classes), u(OWL + (r.nextBoolean() ? "differentFrom" : "sameAs")), pick(r, props)));
				case 0, 1, 2 -> out.add(t(s, TYPE, pick(r, classes)));
				case 3, 4, 5, 6 -> out.add(t(s, pick(r, props), o));
				case 7 -> out.add(t(s, u(OWL + (r.nextBoolean() ? "sameAs" : "differentFrom")), o));
				case 8 -> out.add(t(s, pick(r, props), lit(r)));
				case 9 -> out.add(t(s, u(RDFS + pick(r, List.of("label", "comment"))), lit(r)));
				case 10 -> out.add(t(s, pick(r, annots.subList(2, 4)), o));
				case 11 -> out.add(t(s, TYPE, r.nextInt(3) == 0 ? pick(r, vocabClasses) : pick(r, classes)));
				case 12 -> out.add(t(s, pick(r, props), pick(r, vocabClasses)));
				default -> out.add(t(s, pick(r, annots), o));
			}
		}
		return out;
	}

	static Graph graph(List<Triple> l) { Graph g = GraphFactory.createDefaultGraph(); l.forEach(g::add); return g; }

	/** The two graphs of a seed: {schema, data} of the reality and of the world. */
	static List<List<Triple>> union(long seed) {
		Random r = new Random(seed);
		vocab(6 + r.nextInt(8));
		List<Triple> sch = schema(r, 3 + r.nextInt(9));
		List<Triple> a = new ArrayList<>(sch), b = new ArrayList<>();
		if (r.nextBoolean()) b.addAll(sch); else for (Triple x : sch) if (r.nextBoolean()) b.add(x);
		if (r.nextInt(3) == 0) b.addAll(schema(r, 1 + r.nextInt(3)));
		a.addAll(data(r, 8 + r.nextInt(25), 1 + r.nextInt(5)));
		b.addAll(data(r, 1 + r.nextInt(6), 1));
		return List.of(a, b);
	}
}
