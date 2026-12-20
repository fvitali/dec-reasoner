/*
 * SPDX-License-Identifier: MIT
 * Fixtures.java - fixture files and TriG text as SPARQL data blocks, for the cases of the battery.
 */
package org.w3id.conjectures.batteria;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.out.NodeFmtLib;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.Quad;

/** Reads the fixture files of {@code batteria/fixture} and turns TriG text and datasets into SPARQL data blocks. */
public final class Fixtures {
	/** Static holder, not instantiable. */
	private Fixtures() {
	}

	/**
	 * Content of a fixture file of {@code batteria/fixture}, as text.
	 *
	 * @param name the name
	 * @return the resulting text
	 */
	public static String readFixture(String name) {
		try (InputStream in = Fixtures.class.getResourceAsStream("/batteria/fixture/" + name)) {
			if (in == null) {
				throw new IllegalArgumentException("missing fixture file: " + name);
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException("cannot read fixture " + name, e);
		}
	}

	/**
	 * The quads of a TriG text, one SPARQL data block each (used to insert triples one by one, in any order).
	 *
	 * @param trig TriG text; the default prefixes are available
	 * @return the resulting list
	 */
	public static List<String> quadBlocks(String trig) {
		DatasetGraph parsed = DatasetGraphFactory.create();
		RDFParser.create().source(new StringReader(Harness.PREFIXES.replace("PREFIX ", "@prefix ").replace(">\n", "> .\n") + trig))
			.lang(Lang.TRIG).parse(parsed);
		return blocksOf(parsed);
	}

	/**
	 * Every quad of a dataset as a SPARQL data block (blank nodes are not supported by the scenarios that use this).
	 *
	 * @param source the dataset whose quads are listed
	 * @return the resulting list
	 */
	public static List<String> blocksOf(DatasetGraph source) {
		List<String> blocks = new ArrayList<>();
		Iterator<Quad> quads = source.find();
		while (quads.hasNext()) {
			Quad q = quads.next();
			String triple = NodeFmtLib.strNT(q.getSubject()) + " " + NodeFmtLib.strNT(q.getPredicate()) + " "
				+ NodeFmtLib.strNT(q.getObject()) + " .\n";
			blocks.add(q.isDefaultGraph() ? triple : "GRAPH " + NodeFmtLib.strNT(q.getGraph()) + " { " + triple + "}\n");
		}
		return blocks;
	}
}
