/*
 * SchemaMemo.java - what is computed from a schema alone, kept by the content of the schema.
 *
 * SPDX-License-Identifier: MIT
 */
package org.w3id.conjectures;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;

/**
 * A memory of the results that are a function of the statements of a schema and of the backend, nothing else (the schema alone is closed by the backend, and what is read from the closure does not depend on
 * the data): one computation for each kind of result, backend and schema, shared as a future by the threads that ask for it at the same time, as {@link SliceLinks} does for the closure of a schema with identities.
 * The key is the set of statements as it is, with its nodes: two schemas have the same key only if they are the same statements, so the same function gives the same result, and nothing is to be
 * renamed. (Blank nodes that have another name in another parse of the same schema make another key: a miss, never a wrong hit. The measure of E08-T128a on the paintings says that the keys do not collapse
 * with a renaming, see {@code docs/paper/progetto-legami-incrementali.md}.)
 *
 * <p>The lock is held for the lookup of a key and never for a computation. A computation that throws is not kept. A caller says, with the result, whether it is to be kept (a result that stands for a failure of the
 * moment, such as a stack that was too deep, must be computed again).
 */
final class SchemaMemo {
	/** The schemas kept for each kind and backend. */
	static final int MEMORY = 64;
	static final AtomicLong HITS = new AtomicLong();
	static final AtomicLong MISSES = new AtomicLong();
	static volatile boolean enabled = true;

	private static final Map<Reasoner, Map<String, Map<Set<Triple>, FutureTask<Object>>>> KEPT = new WeakHashMap<>();

	private SchemaMemo() {
	}

	/** A result and whether it may be kept. */
	record Kept<V>(V value, boolean keep) {
	}

	/**
	 * The result of {@code compute} for a schema, from the memory if it is there.
	 *
	 * @param kind what is computed (the name of the function)
	 * @param backend the backend
	 * @param schema the statements of the schema
	 * @param compute the computation, a pure function of the backend and of the schema
	 * @param <V> the type of the result
	 * @return the result
	 */
	@SuppressWarnings("unchecked")
	static <V> V of(String kind, Reasoner backend, java.util.Collection<Triple> schema, Callable<Kept<V>> compute) {
		if (!enabled) {
			return call(compute).value();
		}
		Set<Triple> key = new java.util.HashSet<>(schema);
		Map<Set<Triple>, FutureTask<Object>> known;
		FutureTask<Object> task;
		FutureTask<Object> mine = null;
		synchronized (KEPT) {
			known = KEPT.computeIfAbsent(backend, b -> new java.util.HashMap<>()).computeIfAbsent(kind, k -> new LinkedHashMap<>(16, 0.75f, true) {
				private static final long serialVersionUID = 1L;

				@Override
				protected boolean removeEldestEntry(Map.Entry<Set<Triple>, FutureTask<Object>> eldest) {
					return size() > MEMORY;
				}
			});
			task = known.get(key);
			if (task == null) {
				mine = new FutureTask<>(() -> call(compute));
				known.put(key, mine);
				task = mine;
				MISSES.incrementAndGet();
			} else {
				HITS.incrementAndGet();
			}
		}
		if (mine != null) {
			mine.run();
		}
		boolean interrupted = false;
		try {
			while (true) {
				try {
					Kept<V> got = (Kept<V>) task.get();
					if (mine != null && !got.keep()) {
						synchronized (KEPT) {
							known.remove(key, mine);
						}
					}
					return got.value();
				} catch (InterruptedException e) {
					interrupted = true;
				} catch (ExecutionException e) {
					if (mine != null) {
						synchronized (KEPT) {
							known.remove(key, mine);
						}
					}
					if (e.getCause() instanceof RuntimeException r) {
						throw r;
					}
					if (e.getCause() instanceof Error r) {
						throw r;
					}
					throw new IllegalStateException(e.getCause());
				}
			}
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static <V> Kept<V> call(Callable<Kept<V>> compute) {
		try {
			return compute.call();
		} catch (RuntimeException | Error e) {
			throw e;
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Forgets what is remembered for a backend (a dataset that is closing; see {@link SliceLinks#forget}).
	 *
	 * @param backend the backend of the dataset
	 */
	static void forget(Reasoner backend) {
		synchronized (KEPT) {
			KEPT.remove(backend);
		}
	}

	/** Forgets everything (the tests). */
	static void clear() {
		synchronized (KEPT) {
			KEPT.clear();
		}
	}
}
