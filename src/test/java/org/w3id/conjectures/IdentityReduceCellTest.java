/*
 * SPDX-License-Identifier: MIT
 * IdentityReduceCellTest.java - the answer of Full on the real data is the same with and without the reduction of the identities (T8; slow, tag prestazioni).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Full, configuration C, on the Renaissance paintings of 2500 and 5000 ({@link GridMeasure}, each cell in a JVM of its own, as the grid runs it) with {@code -Ddec.opt.slicing.identityReduce=false} and
 * with the default, the answers compared by {@code GridMeasure compare}: no statement missing, no statement more, no group of blank nodes lost; and the reduction took components away
 * ({@code reduce.dropped} of the cell). Needs {@code docs/paper/evaluation-dec-1.0/data}; the folders of the cells are removed at the end. Not in the default suite ({@code prestazioni}).
 */
@Tag("prestazioni")
class IdentityReduceCellTest {
	private static final long CELL_MINUTES = 12;

	private static Path run(String label, String size, boolean reduce, Path folder) throws IOException, InterruptedException {
		execute(label, folder, "-Ddec.opt.slicing.identityReduce=" + reduce, "cell", "full", size, "C", label, folder.resolve("cells").toString(), folder.resolve("dump").toString());
		return folder.resolve("cells").resolve(label + ".cell");
	}

	private static void execute(String label, Path folder, String property, String... arguments) throws IOException, InterruptedException {
		List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx8g", "-XX:+ExitOnOutOfMemoryError", "-Ddec.opt.slicing=true", property,
			"-Dgrid.cap=300", "-cp", System.getProperty("java.class.path"), GridMeasure.class.getName()));
		command.addAll(List.of(arguments));
		Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(folder.resolve(label + ".log").toFile()).start();
		try {
			if (!process.waitFor(CELL_MINUTES, TimeUnit.MINUTES)) {
				throw new AssertionError("the cell " + label + " did not end in " + CELL_MINUTES + " minutes");
			}
		} finally {
			if (process.isAlive()) {
				process.destroyForcibly().waitFor();
			}
		}
		assertEquals(0, process.exitValue(), "the cell " + label + " failed, see " + folder.resolve(label + ".log"));
	}

	private static String value(Path file, String key) throws IOException {
		return Files.readAllLines(file).stream().filter(l -> l.startsWith(key + "=")).map(l -> l.substring(key.length() + 1)).findFirst().orElse("");
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "2500", "5000" })
	void theAnswerOfFullOnTheRealDataIsTheSameWithAndWithoutTheReduction(String size) throws Exception {
		Path folder = Files.createTempDirectory("identity-reduce-cell");
		try {
			Path off = run("off", size, false, folder);
			Path on = run("on", size, true, folder);
			Path out = folder.resolve("compare.txt");
			execute("compare", folder, "-Ddec.opt.slicing.identityReduce=true", "compare", folder.resolve("dump").resolve("off.nq").toString(), folder.resolve("dump").resolve("on.nq").toString(), out.toString());
			assertEquals("0", value(out, "missingGround"), Files.readString(out));
			assertEquals("0", value(out, "extraGround"), Files.readString(out));
			assertEquals("0", value(out, "graphsWithLostBlankGroup"), Files.readString(out));
			assertEquals("0", value(off, "reduce.dropped"), "no reduction when off");
			assertTrue(Long.parseLong(value(on, "reduce.dropped")) > 0, "the reduction took components away: " + value(on, "reduce.dropped"));
		} finally {
			try (Stream<Path> walk = Files.walk(folder)) {
				walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
			}
		}
	}
}
