/*
 * SPDX-License-Identifier: MIT
 * DecLog.java - the leveled log of the reasoner, and the formatting of what it prints.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ResultSetRewindable;
import org.apache.jena.sparql.core.Quad;

/**
 * The one log of the reasoner: {@link #error}, {@link #warn}, {@link #info}, {@link #debug} and {@link #trace}, each
 * printed to the console when the level configured for the component is at least the threshold of the function.
 *
 * <p>The configured level of a component is a number, set with {@code dec:loggingLevels} (one number per position,
 * or a single one for all): 0 prints errors and warnings; 1 (the default) adds {@link #info}; 2 adds {@link #debug}
 * (what is written to the declared data and the pattern of every find); 3 adds {@link #trace} (deletions, aborts and
 * the membership checks). A component takes its level with {@link #of}, using its position: {@link #ASSEMBLER} or
 * {@link #DATASET}. Position 10 is read by the test base class; the others (2 to 9) are accepted and ignored, so
 * that a configuration with more positions stays valid. A missing or malformed position takes the default level.
 *
 * <p>The arguments are not rendered unless the line is printed, so a call costs nothing when its level is off.
 * Integers set the indentation and the column width, a Boolean chooses single-line output; nodes, quads, triples,
 * graphs, maps, sets and result sets are rendered with short prefixes (see {@link #print}).
 *
 * <p>State: the configured levels, static and therefore shared by every dataset of the JVM, replaced by
 * {@link #configure}; a logger only holds its position.
 */
final class DecLog {
	/** Position of {@link DecDatasetAssembler} among the configured levels. */
	static final int ASSEMBLER = 0;
	/** Position of {@link DecDataset} and of the evaluation it runs. */
	static final int DATASET = 1;

	private static final int DEFAULT_LEVEL = 1;
	private static final int POSITIONS = 11;
	private static final String NL = "\n";
	private static final String[] VARIABLES = { "g", "s", "p", "o" };

	/** The functions of the log, with the lowest configured level that prints them and the label that opens the line. */
	private enum Level {
		ERROR(0, "ERROR "),
		WARN(0, "WARNING "),
		INFO(1, ""),
		DEBUG(2, ""),
		TRACE(3, "");

		private final int threshold;
		private final String label;

		Level(int threshold, String label) {
			this.threshold = threshold;
			this.label = label;
		}
	}

	private static volatile int[] levels = defaultLevels();
	/** Statements counted as trivial while printing a result set. */
	private static int countTrivial = 0;

	private final int position;

	private DecLog(int position) {
		this.position = position;
	}

	/**
	 * The logger of a component.
	 *
	 * @param position the position of the component among the configured levels
	 * @return the logger, which follows the levels as they are configured at each call
	 */
	static DecLog of(int position) {
		return new DecLog(position);
	}

	/**
	 * Sets the configured levels of every component, replacing the previous ones for the whole JVM. Called by the
	 * assembler and by the {@link DecDataset} constructor.
	 *
	 * @param spec space-separated levels, or a single level that applies to every position
	 */
	static void configure(String spec) {
		String[] tokens = spec.split(" ");
		int[] parsed = new int[POSITIONS];
		for (int i = 0; i < POSITIONS; i++) {
			String token = tokens.length == 1 ? tokens[0] : i < tokens.length ? tokens[i] : "";
			try {
				parsed[i] = Integer.parseInt(token);
			} catch (NumberFormatException e) {
				parsed[i] = DEFAULT_LEVEL;
			}
		}
		levels = parsed;
	}

	/**
	 * The configured level of a position.
	 *
	 * @param position the position of the component, as in {@link #configure}
	 * @return its level, or the default when the position is out of range
	 */
	static int level(int position) {
		int[] current = levels;
		return position >= 0 && position < current.length ? current[position] : DEFAULT_LEVEL;
	}

	private static int[] defaultLevels() {
		int[] defaults = new int[POSITIONS];
		Arrays.fill(defaults, DEFAULT_LEVEL);
		return defaults;
	}

	/**
	 * Logs a failure: what was being done, with which input, and the error. Always printed.
	 *
	 * @param args what to print, as in {@link #print}
	 */
	void error(Object... args) {
		log(Level.ERROR, args);
	}

	/**
	 * Logs something wrong that does not stop the work (data that is not applied, a limit that was reached). Printed
	 * at every configured level.
	 *
	 * @param args what to print, as in {@link #print}
	 */
	void warn(Object... args) {
		log(Level.WARN, args);
	}

	/**
	 * Logs the ordinary course of the work at level 1 and above: the start of the dataset, an evaluation.
	 *
	 * @param args what to print, as in {@link #print}
	 */
	void info(Object... args) {
		log(Level.INFO, args);
	}

	/**
	 * Logs the details that follow a use of the dataset, at level 2 and above.
	 *
	 * @param args what to print, as in {@link #print}
	 */
	void debug(Object... args) {
		log(Level.DEBUG, args);
	}

	/**
	 * Logs the most frequent and finest events, at level 3.
	 *
	 * @param args what to print, as in {@link #print}
	 */
	void trace(Object... args) {
		log(Level.TRACE, args);
	}

	/**
	 * Writes a line of the diagnostics of an evaluation ({@link Diagnostics}), whatever the configured level: the diagnostics are on only
	 * because the configuration asked for them with {@code dec:diagnostics}, so the line is never filtered.
	 *
	 * @param line the line, without line separator
	 */
	static void diagnostics(String line) {
		System.out.println("DIAGNOSTICS " + line);
	}

	private void log(Level level, Object[] args) {
		if (level(position) < level.threshold) {
			return;
		}
		if (level.label.isEmpty()) {
			print(args);
		} else {
			Object[] labelled = new Object[args.length + 1];
			labelled[0] = level.label;
			System.arraycopy(args, 0, labelled, 1, args.length);
			print(labelled);
		}
	}

	/**
	 * Prints the arguments to the console, whatever the level, formatted by {@link #collect}. Integers set the
	 * indentation and column width, a Boolean chooses single-line output; nodes, quads, triples, graphs, maps, sets
	 * and result sets are rendered with short prefixes. The tests print with it through {@link DecUtils#out}.
	 *
	 * @param args what to print
	 */
	static void print(Object... args) {
		System.out.print(String.join("", collect(true, args)));
	}

	/**
	 * Turns heterogeneous arguments into the strings {@link #print} prints. It recurses on containers
	 * (with {@code first} false) and, at the top level, applies indentation, column padding and prefix shortening.
	 *
	 * @param first whether this is the outermost call, which also formats the result
	 * @param args the values to render
	 * @return the rendered strings, including the line separators
	 */
	private static List<String> collect(boolean first, Object... args) {
		List<String> list = new ArrayList<>();
		String prefix = "";
		int maxLength = 16;
		boolean singleLine = true;

		for (Object arg : args) {
			if (arg == null) {
				list.add("null");
				list.add(NL);
			} else if (arg instanceof String) {
				list.add((String) arg);
				list.add(NL);
			} else if (arg instanceof Integer) {
				if (prefix.isEmpty()) {
					prefix = " ".repeat((Integer) arg);
				} else {
					maxLength = (Integer) arg;
				}
			} else if (arg instanceof Boolean) {
				singleLine = (Boolean) arg;
			} else if (arg instanceof Node) {
				list.add(arg.toString());
				list.add(NL);
			} else if (arg instanceof Quad) {
				Quad q = (Quad) arg;
				if (!DecUtils.isTrivial(q)) {
					addQuad(list, q);
				}
			} else if (arg instanceof Triple) {
				Triple t = (Triple) arg;
				if (!DecUtils.isTrivial(t)) {
					list.add(t.getSubject().toString());
					list.add(t.getPredicate().toString());
					list.add(t.getObject().toString());
					list.add(NL);
				}
			} else if (arg instanceof ArrayList) {
				for (Object s : (ArrayList<?>) arg) {
					list.add(String.valueOf(s));
					list.add(NL);
				}
			} else if (arg instanceof Map) {
				for (Map.Entry<?, ?> entry : ((Map<?, ?>) arg).entrySet()) {
					list.add(entry.getKey().toString());
					list.addAll(collect(false, entry.getValue()));
					list.add(NL);
				}
			} else if (arg instanceof HashSet) {
				for (Object entry : (HashSet<?>) arg) {
					list.addAll(collect(false, entry));
				}
			} else if (arg instanceof Graph) {
				((Graph) arg).find().forEachRemaining(triple -> {
					if (!DecUtils.isTrivial(triple)) {
						list.addAll(collect(false, triple));
					}
				});
				list.add(NL);
			} else if (arg instanceof ResultSetRewindable) {
				ResultSetRewindable rewindable = (ResultSetRewindable) arg;
				rewindable.reset();
				countTrivial = 0;
				while (rewindable.hasNext()) {
					list.addAll(collect(false, rewindable.next()));
				}
				if (countTrivial > 0) {
					list.add("plus " + countTrivial + " trivial triples");
					list.add(NL);
				}
			} else if (arg instanceof QuerySolution) {
				addSolution(list, (QuerySolution) arg);
			} else {
				list.add(arg.getClass().getName());
				list.add(NL);
				list.add(arg.toString());
			}
		}

		if (first) {
			for (int i = 0; i < list.size(); i++) {
				String s = list.get(i);
				if (i == 0) {
					s = prefix + s;
				}
				if (s.equals(NL)) {
					s = singleLine ? "" : s + prefix;
				} else {
					String shortened = DecUtils.replacePrefixes(s);
					int blocks = (shortened.length() / maxLength) + 1;
					s = (shortened + " ".repeat(maxLength)).substring(0, maxLength * blocks);
				}
				list.set(i, s);
			}
			if (!singleLine) {
				list.add(0, NL);
			}
			list.add(NL);
		}
		return list;
	}

	private static void addQuad(List<String> list, Quad q) {
		list.add(q.getGraph() == null ? "" : q.getGraph().toString());
		list.add(q.getSubject().toString());
		list.add(q.getPredicate().toString());
		list.add(q.getObject().toString());
		list.add(NL);
	}

	/** Renders a solution of a query: the quad of the variables g, s, p, o, then the values of the other variables. */
	private static void addSolution(List<String> list, QuerySolution solution) {
		Node[] nodes = new Node[VARIABLES.length];
		for (int i = 0; i < VARIABLES.length; i++) {
			if (solution.contains(VARIABLES[i])) {
				nodes[i] = solution.get(VARIABLES[i]).asNode();
			}
		}
		Quad quad = new Quad(nodes[0], nodes[1], nodes[2], nodes[3]);
		if (DecUtils.isTrivial(quad)) {
			countTrivial++;
		} else {
			addQuad(list, quad);
		}

		List<Object> values = new ArrayList<>();
		for (Iterator<String> it = solution.varNames(); it.hasNext();) {
			String var = it.next();
			if (!Arrays.asList(VARIABLES).contains(var)) {
				Node n = solution.get(var).asNode();
				if (n != null) {
					values.add(var + ": " + n);
				}
			}
		}
		List<String> valuesList = collect(false, values.toArray());
		if (!valuesList.isEmpty()) {
			list.add(valuesList.get(0));
			list.add(NL);
		}
	}
}
