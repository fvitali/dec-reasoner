/*
 * SPDX-License-Identifier: MIT
 * FuzzSupervisor.java - runs a random test in child JVMs, with a time limit for each seed and a summary that is always written.
 */
package org.w3id.conjectures;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Jena does not stop when a thread is interrupted, and a seed can run for ever and for ever hold memory. So the seeds do not run in the JVM of the test, nor in a thread that is left behind: they run in a
 * child JVM ({@code Main} of the random test) that the supervisor kills when a seed lasts more than its limit; the seed is written as skipped for time, and a new child goes on with the next seed. The
 * memory of the skipped seed goes back to the system with the process.
 *
 * <p>The child speaks on its output, one line each: {@code BEGIN <n> [label]} before a seed, {@code END <n> <tried 0|1> <compared>} after it, {@code DIFF <n> <text>} for a difference. It reads
 * {@value #FROM}, {@value #TO} (the end, excluded) and {@value #DEADLINE} (the time of the end, in milliseconds since 1970) from its system properties, see {@link Child}.
 *
 * <p>The summary (tried, compared, skipped with their seeds, differences with their seeds) is written on the standard error and on a file, always: at the end, at the deadline, at the limit of the skipped
 * seeds and when the supervisor itself fails.
 */
final class FuzzSupervisor {
	static final String FROM = "dec.fuzz.from";
	static final String TO = "dec.fuzz.to";
	static final String DEADLINE = "dec.fuzz.deadline";

	/** What the supervisor needs. {@code seedMillis} is the limit of each seed, {@code deadline} the end of the whole run (milliseconds since 1970), {@code maxSkipped} the skipped seeds after which it stops. */
	record Config(String label, String mainClass, List<String> jvmArguments, List<String> arguments, long from, long to, long deadline, long seedMillis, int maxSkipped, String heap, Path summaryFile) {
	}

	/** The outcome: the numbers and the lines to read. */
	static final class Summary {
		final String label;
		int tried;
		int compared;
		int ended;
		final List<String> skipped = new ArrayList<>();
		final List<String> differences = new ArrayList<>();
		final List<String> notes = new ArrayList<>();
		String stoppedBecause = "all the seeds are done";

		Summary(String label) {
			this.label = label;
		}

		String text() {
			StringBuilder out = new StringBuilder();
			out.append("FUZZ ").append(label).append(": tried ").append(tried).append(", compared ").append(compared).append(", skipped ").append(skipped.size()).append(", differences ").append(differences.size())
				.append("; end: ").append(stoppedBecause).append('\n');
			skipped.forEach(s -> out.append("FUZZ ").append(label).append(" skipped ").append(s).append('\n'));
			differences.forEach(d -> out.append("FUZZ ").append(label).append(" difference ").append(d).append('\n'));
			notes.forEach(n -> out.append("FUZZ ").append(label).append(" note ").append(n).append('\n'));
			return out.toString();
		}
	}

	private FuzzSupervisor() {
	}

	/** The state of the child, written by the thread that reads it and read by the one that waits. */
	private static final class State {
		long open = -1;
		String openLabel = "";
		long openSince;
	}

	static Summary run(Config config) {
		Summary summary = new Summary(config.label());
		try {
			supervise(config, summary);
		} catch (Throwable e) {
			summary.stoppedBecause = "the supervisor failed: " + e;
		} finally {
			String text = summary.text();
			System.err.print(text);
			try {
				if (config.summaryFile() != null) {
					Files.createDirectories(config.summaryFile().toAbsolutePath().getParent());
					Files.writeString(config.summaryFile(), text);
				}
			} catch (IOException | RuntimeException e) {
				System.err.println("FUZZ " + config.label() + ": the summary file is not written: " + e);
			}
		}
		return summary;
	}

	private static void supervise(Config config, Summary summary) throws Exception {
		Path java = Path.of(System.getProperty("java.home"), "bin", "java");
		long next = config.from();
		while (next < config.to()) {
			if (System.currentTimeMillis() >= config.deadline()) {
				summary.stoppedBecause = "the time of the run is over, at seed " + next;
				return;
			}
			if (summary.skipped.size() >= config.maxSkipped()) {
				summary.stoppedBecause = summary.skipped.size() + " seeds skipped (the limit): stopped at seed " + next;
				return;
			}
			List<String> command = new ArrayList<>(List.of(java.toString(), "-Xmx" + config.heap()));
			System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith("dec.")).sorted().forEach(name -> command.add("-D" + name + "=" + System.getProperty(name)));
			command.addAll(config.jvmArguments());
			command.add("-D" + FROM + "=" + next);
			command.add("-D" + TO + "=" + config.to());
			command.add("-D" + DEADLINE + "=" + config.deadline());
			command.add("-cp");
			command.add(System.getProperty("java.class.path"));
			command.add(config.mainClass());
			command.addAll(config.arguments());
			Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
			State state = new State();
			long[] lastEnded = { next - 1 };
			Thread reader = new Thread(() -> read(process, state, summary, lastEnded), "fuzz-output");
			reader.setDaemon(true);
			reader.start();
			boolean killedForTime = false;
			try {
				while (!process.waitFor(200, TimeUnit.MILLISECONDS)) {
					long now = System.currentTimeMillis();
					synchronized (state) {
						if (state.open >= 0 && now - state.openSince > config.seedMillis()) {
							summary.skipped.add("seed " + state.open + state.openLabel + ": over " + config.seedMillis() / 1000 + " s, skipped for time");
							lastEnded[0] = state.open;
							state.open = -1;
							killedForTime = true;
						}
					}
					if (killedForTime) {
						break;
					}
					if (now > config.deadline() + 20_000L) {
						summary.stoppedBecause = "the time of the run is over (the child did not end: killed)";
						process.destroyForcibly().waitFor();
						reader.join(5_000);
						return;
					}
				}
			} finally {
				if (process.isAlive()) {
					process.destroyForcibly().waitFor();
				}
				reader.join(5_000);
			}
			if (killedForTime) {
				next = lastEnded[0] + 1;
				continue;
			}
			int exit = process.exitValue();
			synchronized (state) {
				if (state.open >= 0) {
					summary.skipped.add("seed " + state.open + state.openLabel + ": the child ended (exit " + exit + ") during it, skipped");
					lastEnded[0] = state.open;
					state.open = -1;
					next = lastEnded[0] + 1;
					continue;
				}
			}
			if (exit != 0 && exit != 1) {
				summary.stoppedBecause = "the child ended with exit " + exit + " between two seeds";
				return;
			}
			next = config.to();
			if (System.currentTimeMillis() >= config.deadline() && lastEnded[0] + 1 < config.to()) {
				summary.stoppedBecause = "the time of the run is over, after seed " + lastEnded[0];
			}
		}
	}

	private static void read(Process process, State state, Summary summary, long[] lastEnded) {
		try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
			String line;
			while ((line = in.readLine()) != null) {
				String[] words = line.split(" ", 3);
				synchronized (state) {
					if (words[0].equals("BEGIN") && words.length >= 2) {
						state.open = Long.parseLong(words[1]);
						state.openLabel = words.length > 2 ? " (" + words[2] + ")" : "";
						state.openSince = System.currentTimeMillis();
					} else if (words[0].equals("END") && words.length == 3) {
						String[] counts = words[2].split(" ");
						summary.tried += Integer.parseInt(counts[0]);
						summary.compared += Integer.parseInt(counts[1]);
						summary.ended++;
						lastEnded[0] = Long.parseLong(words[1]);
						state.open = -1;
					} else if (words[0].equals("DIFF") && words.length == 3) {
						summary.differences.add("seed " + words[1] + ": " + words[2]);
					} else if (!line.startsWith("Picked up ") && !line.startsWith("SLF4J")) {
						summary.notes.add(line.length() > 300 ? line.substring(0, 300) : line);
						if (summary.notes.size() > 40) {
							summary.notes.remove(0);
						}
					}
				}
			}
		} catch (IOException | RuntimeException e) {
			// the process ended
		}
	}

	/** The lines of the child's protocol. */
	static final class Child {
		private Child() {
		}

		static long from() {
			return Long.getLong(FROM);
		}

		static long to() {
			return Long.getLong(TO);
		}

		static boolean timeIsOver() {
			return System.currentTimeMillis() >= Long.getLong(DEADLINE, Long.MAX_VALUE);
		}

		static void begin(long n, String label) {
			System.out.println("BEGIN " + n + (label == null ? "" : " " + label));
			System.out.flush();
		}

		static void end(long n, boolean tried, int compared) {
			System.out.println("END " + n + " " + (tried ? 1 : 0) + " " + compared);
			System.out.flush();
		}

		static void difference(long n, String text) {
			System.out.println("DIFF " + n + " " + text.replace('\n', ' '));
			System.out.flush();
		}
	}
}
