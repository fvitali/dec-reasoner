/*
 * SPDX-License-Identifier: MIT
 * GeneratorOrderTest.java - the project copy of Jena's Generator is the one loaded, uses insertion order by default and the original HashSet with dec.jena.generatorOrder=hash, and the validation gives the same verdict and culprits as the unmodified jar class.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class GeneratorOrderTest {

	/** The test JVM has the project classes first: the loaded Generator is the copy, not the one in jena-core. */
	@Test
	void theLoadedGeneratorIsTheProjectCopyWithInsertionOrder() throws Exception {
		String origin = GeneratorOrderProbe.origin();
		assertFalse(origin.endsWith(".jar"), "Generator comes from a jar, not from the project classes: " + origin);
		assertTrue(origin.contains("classes"), origin);
		assertEquals("java.util.LinkedHashSet", GeneratorOrderProbe.setType("generatingCPs"));
		assertEquals("java.util.LinkedHashSet", GeneratorOrderProbe.setType("consumingCPs"));
	}

	/** Two runs in one JVM do exactly the same work on the data graph (find calls) and give the same answer. */
	@Test
	void twoRunsDoTheSameWork() {
		GeneratorOrderProbe.Outcome a = GeneratorOrderProbe.validate();
		GeneratorOrderProbe.Outcome b = GeneratorOrderProbe.validate();
		assertFalse(a.valid());
		assertEquals(a.culprits(), b.culprits());
		assertEquals(a.finds(), b.finds());
	}

	/** Project class with the default, project class with order=hash, and the unmodified class of the jena-core jar: same verdict, same culprits. */
	@Test
	void verdictAndCulpritsAreTheSameAsWithTheOriginalOrder() throws Exception {
		List<String> insertion = child(false, null);
		List<String> hash = child(false, "hash");
		List<String> original = child(true, null);
		assertEquals("PROBE generatingCPs=java.util.LinkedHashSet", line(insertion, "generatingCPs"));
		assertEquals("PROBE generatingCPs=java.util.HashSet", line(hash, "generatingCPs"));
		assertEquals("PROBE consumingCPs=java.util.HashSet", line(hash, "consumingCPs"));
		assertTrue(line(original, "origin").contains("jena-core"), line(original, "origin"));
		assertTrue(line(original, "origin").endsWith(".jar"), line(original, "origin"));
		assertTrue(line(hash, "origin").contains("classes"), line(hash, "origin"));
		assertEquals("PROBE valid=false", line(insertion, "valid"));
		assertEquals(verdict(insertion), verdict(hash));
		assertEquals(verdict(insertion), verdict(original));
		assertTrue(verdict(insertion).size() >= 2, "expected at least one culprit: " + verdict(insertion));
	}

	private static String line(List<String> lines, String key) {
		return lines.stream().filter(l -> l.startsWith("PROBE " + key + "=")).findFirst().orElseThrow(() -> new AssertionError(key + " missing in " + lines));
	}

	private static List<String> verdict(List<String> lines) {
		List<String> v = new ArrayList<>();
		for (String l : lines) {
			if (l.startsWith("PROBE valid=") || l.startsWith("PROBE culprit=")) {
				v.add(l);
			}
		}
		return v;
	}

	/** Runs the probe in a child JVM; jenaFirst puts the jena-core jar before the project classes, so that the unmodified Generator wins. */
	private static List<String> child(boolean jenaFirst, String order) throws Exception {
		String cp = System.getProperty("java.class.path");
		if (jenaFirst) {
			cp = jenaCoreJar() + File.pathSeparator + cp;
		}
		List<String> cmd = new ArrayList<>();
		cmd.add(new File(System.getProperty("java.home"), "bin/java").getPath());
		cmd.add("-Xmx1g");
		cmd.add("-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"));
		if (order != null) {
			cmd.add("-Ddec.jena.generatorOrder=" + order);
		}
		cmd.add("-cp");
		cmd.add(cp);
		cmd.add(GeneratorOrderProbe.class.getName());
		Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
		byte[] out = p.getInputStream().readAllBytes();
		if (!p.waitFor(120, TimeUnit.SECONDS)) {
			p.destroyForcibly();
			throw new AssertionError("child JVM timed out");
		}
		String text = new String(out, StandardCharsets.UTF_8);
		assertEquals(0, p.exitValue(), text);
		List<String> lines = new ArrayList<>();
		for (String l : text.split("\n")) {
			if (l.startsWith("PROBE ")) {
				lines.add(l.trim());
			}
		}
		return lines;
	}

	private static String jenaCoreJar() throws URISyntaxException {
		return new File(org.apache.jena.reasoner.rulesys.RuleContext.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
	}
}
