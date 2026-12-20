/*
 * SPDX-License-Identifier: MIT
 * Memo.java - a memory of results by key that is safe for threads and computes each result once.
 */
package org.w3id.conjectures;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * What the controls remember of the validations they made, by key, when several threads ask: the first thread that asks for a key computes the result, the others that ask for the same key
 * meanwhile wait for it (a validation of the backend is long, and doing it twice would cost what the threads are there to save). The result of a key is a function of the key alone, so which
 * thread computes it changes nothing but the time.
 *
 * <p>The computation of a key must not ask this memory for a key that waits for it, directly or through another memory (the validations of the controls do not: a union asks for the
 * validity of its worlds, a world for nothing). If a computation fails, the key is forgotten and the error goes to the thread that computed it and to those that waited.
 *
 * <p>State: the results, in an instance; safe for threads.
 *
 * @param <K> the key
 * @param <V> the result
 */
final class Memo<K, V> {
	private final ConcurrentHashMap<K, CompletableFuture<V>> known = new ConcurrentHashMap<>();

	/**
	 * The result of a key, computed once.
	 *
	 * @param key the key
	 * @param compute how to compute the result, called by one thread only for a key unless it fails
	 * @return the result
	 */
	V get(K key, Supplier<V> compute) {
		CompletableFuture<V> mine = new CompletableFuture<>();
		CompletableFuture<V> other = known.putIfAbsent(key, mine);
		if (other != null) {
			try {
				return other.join();
			} catch (CompletionException failed) {
				if (failed.getCause() instanceof RuntimeException error) {
					throw error;
				}
				if (failed.getCause() instanceof Error error) {
					throw error;
				}
				throw failed;
			}
		}
		try {
			V result = compute.get();
			mine.complete(result);
			return result;
		} catch (RuntimeException | Error failed) {
			known.remove(key, mine);
			mine.completeExceptionally(failed);
			throw failed;
		}
	}
}
