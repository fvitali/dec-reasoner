/*
 * SPDX-License-Identifier: MIT
 * MeasureRunner.java - one measured evaluation: a fresh dataset, the load, the evaluation timed, the counters and the memory.
 */
package org.w3id.conjectures;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.lang.ref.Reference;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.sparql.core.Quad;

import com.sun.management.GarbageCollectionNotificationInfo;

/**
 * Runs one evaluation the way a server does it for the first request after a load: a new dataset with a new base reasoner (so nothing survives from an earlier run: neither
 * the closures kept by the dataset nor the axioms the reasoner remembered), the declared quads added in one transaction, and then the evaluation asked for in a read
 * transaction, which is what is timed. The worlds are all computed ({@code dec.eagerWorlds}), so that the time is that of the complete evaluation and does not depend on
 * what a first query happens to read; {@link #LAZY} is the default of the reasoner, where only the worlds the answers need at once are.
 *
 * <p>The time cap of the request is {@code capMillis}: a run that exceeds it ends with {@link Deadline.Expired} and is reported as over the cap. State: none between runs.
 */
final class MeasureRunner {
	/** The evaluation as the reasoner does it by default: the worlds that nothing needs yet are computed when something asks. */
	static final boolean LAZY = true;

	private static final String COUNT_COUNTERPARTS = "PREFIX dec: <http://w3id.org/conjectures/> SELECT (COUNT(DISTINCT ?c) AS ?n) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?w } }";
	private static final String EAGER = "dec.eagerWorlds";
	private static final com.sun.management.OperatingSystemMXBean os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

	/**
	 * What one run gave.
	 *
	 * @param error why there is no evaluation (over the cap, or the message of the error), or null
	 * @param wallMillis the time of the evaluation as seen from outside, in milliseconds
	 * @param cpuMillis the processor time the JVM used during the evaluation (the evaluating thread, the collector, the compiler): near the wall time when the machine is free,
	 *        much less when other work shares it
	 * @param load the load average of the machine (one minute) at the end of the evaluation
	 * @param stats the counters of the evaluation, null if there was an error
	 * @param named the named graphs of the answers
	 * @param answerTriples the statements of the answers (default graph and named graphs, a graph shared by two names counted once)
	 * @param counterparts the counterparts born
	 * @param retainedMb the memory the dataset holds after the evaluation, after a collection
	 * @param peakMb the most heap in use seen while the dataset was loaded and evaluated, garbage not yet collected included
	 * @param liveMb the most heap in use right after a collection, which is the live data when the collection ran
	 * @param answers the answers of the seeded cases ({@link MeasureObservations}) when they were asked, else null
	 */
	record Sample(String error, long wallMillis, long cpuMillis, double load, EvaluationStats stats, int named, long answerTriples, long counterparts, long retainedMb, long peakMb, long liveMb,
			Map<String, Boolean> answers) {
		/** @return whether the evaluation ended */
		boolean ok() {
			return error == null;
		}
	}

	private MeasureRunner() {
	}

	/**
	 * One run.
	 *
	 * @param payload what to load
	 * @param reasoner a new base reasoner
	 * @param capMillis the time cap of the request in milliseconds
	 * @param lazy whether the worlds that no answer needs at once wait for something to ask ({@link #LAZY}), or all are computed
	 * @return the sample
	 */
	static Sample run(MeasureScenario.Payload payload, Reasoner reasoner, int capMillis, boolean lazy) {
		return run(payload, reasoner, capMillis, lazy, null, null);
	}

	/**
	 * One run that also asks the seeded cases after the evaluation (not timed).
	 *
	 * @param payload what to load
	 * @param reasoner a new base reasoner
	 * @param capMillis the time cap of the request in milliseconds
	 * @param lazy whether the worlds that no answer needs at once wait for something to ask
	 * @param observe the seeded cases, or null to ask none
	 * @param size the size of the paintings, for the cases that exist in it
	 * @return the sample
	 */
	static Sample run(MeasureScenario.Payload payload, Reasoner reasoner, int capMillis, boolean lazy, MeasureObservations observe, String size) {
		return run(payload, reasoner, capMillis, lazy, observe, size, null);
	}

	/**
	 * One run that also hands the evaluation to a reader after it was timed and its memory measured (the outcomes of the worlds). The reader is not timed and does not
	 * count in the memory of the sample.
	 *
	 * @param payload what to load
	 * @param reasoner a new base reasoner
	 * @param capMillis the time cap of the request in milliseconds
	 * @param lazy whether the worlds that no answer needs at once wait for something to ask
	 * @param observe the seeded cases, or null to ask none
	 * @param size the size of the paintings, for the cases that exist in it
	 * @param reader what to do with the evaluation, or null
	 * @return the sample
	 */
	static Sample run(MeasureScenario.Payload payload, Reasoner reasoner, int capMillis, boolean lazy, MeasureObservations observe, String size, java.util.function.Consumer<Evaluation> reader) {
		// the dataset keeps itself in a static field: an empty one takes the place of the last run's, so that what it held is not in the memory this run starts from
		new DecDataset(null, false, false, 0, reasoner, "0").close();
		System.gc();
		long base = used();
		Meter meter = new Meter();
		meter.start();
		String before = System.getProperty(EAGER);
		if (lazy) {
			System.clearProperty(EAGER);
		} else {
			System.setProperty(EAGER, "true");
		}
		DecDataset dataset = null;
		try {
			dataset = new DecDataset(null, false, false, capMillis, reasoner, "0");
			dataset.begin(ReadWrite.WRITE);
			for (Quad quad : payload.quads()) {
				dataset.add(quad);
			}
			dataset.commit();
			dataset.end();
			Evaluation evaluation;
			long cpuStart = os.getProcessCpuTime();
			long start = System.nanoTime();
			dataset.begin(ReadWrite.READ);
			try {
				evaluation = dataset.evaluation();
			} finally {
				dataset.end();
			}
			long wall = (System.nanoTime() - start) / 1_000_000;
			long cpu = (os.getProcessCpuTime() - cpuStart) / 1_000_000;
			double load = os.getSystemLoadAverage();
			meter.stop();
			long answers = evaluation.defaultView().size();
			for (var name : evaluation.graphNames()) {
				answers += evaluation.namedView(name).size();
			}
			long counterparts = count(dataset);
			Map<String, Boolean> answered = observe == null ? null : observe.ask(dataset, size);
			System.gc();
			long retained = Math.max(0, used() - base) >> 20;
			Sample sample = new Sample(null, wall, cpu, load, evaluation.stats(), evaluation.graphNames().size(), answers, counterparts, retained, Math.max(0, meter.peak() - base) >> 20,
				meter.live() >> 20, answered);
			if (reader != null) {
				reader.accept(evaluation);
			}
			Reference.reachabilityFence(evaluation);
			return sample;
		} catch (Deadline.Expired expired) {
			return failed("over the cap of " + capMillis / 1000 + " s", meter);
		} catch (RuntimeException | OutOfMemoryError error) {
			return failed(error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()).replace('\n', ' ').replace('\t', ' '), meter);
		} finally {
			meter.stop();
			if (before == null) {
				System.clearProperty(EAGER);
			} else {
				System.setProperty(EAGER, before);
			}
			if (dataset != null) {
				dataset.close();
			}
		}
	}

	private static Sample failed(String error, Meter meter) {
		meter.stop();
		return new Sample(error, 0, 0, 0, null, 0, 0, 0, 0, 0, 0, null);
	}

	/** The counterparts of the answers, by asking for them: the evaluation is cached, so this is the price of a query. */
	static long count(DecDataset dataset) {
		dataset.begin(ReadWrite.READ);
		try (QueryExecution execution = QueryExecutionFactory.create(COUNT_COUNTERPARTS, DatasetFactory.wrap(dataset))) {
			return execution.execSelect().next().getLiteral("n").getLong();
		} finally {
			dataset.end();
		}
	}

	private static long used() {
		Runtime runtime = Runtime.getRuntime();
		return runtime.totalMemory() - runtime.freeMemory();
	}

	/** Watches the heap: the most in use at any sample, and the most in use right after a collection. */
	static final class Meter {
		private final AtomicLong peak = new AtomicLong();
		private final AtomicLong live = new AtomicLong();
		private volatile boolean running;
		private Thread thread;
		private final NotificationListener listener = (notification, handback) -> {
			if (GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(notification.getType())) {
				GarbageCollectionNotificationInfo info = GarbageCollectionNotificationInfo.from((CompositeData) notification.getUserData());
				long heap = 0;
				for (Map.Entry<String, MemoryUsage> pool : info.getGcInfo().getMemoryUsageAfterGc().entrySet()) {
					if (heapPools().contains(pool.getKey())) {
						heap += pool.getValue().getUsed();
					}
				}
				live.accumulateAndGet(heap, Math::max);
			}
		};

		private static java.util.Set<String> heapPools() {
			java.util.Set<String> names = new java.util.HashSet<>();
			for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
				if (pool.getType() == MemoryType.HEAP) {
					names.add(pool.getName());
				}
			}
			return names;
		}

		void start() {
			running = true;
			peak.set(used());
			for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
				if (collector instanceof NotificationEmitter emitter) {
					emitter.addNotificationListener(listener, null, null);
				}
			}
			thread = new Thread(() -> {
				while (running) {
					peak.accumulateAndGet(used(), Math::max);
					try {
						Thread.sleep(20);
					} catch (InterruptedException e) {
						return;
					}
				}
			}, "measure-memory");
			thread.setDaemon(true);
			thread.start();
		}

		void stop() {
			if (!running) {
				return;
			}
			running = false;
			for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
				if (collector instanceof NotificationEmitter emitter) {
					try {
						emitter.removeNotificationListener(listener);
					} catch (javax.management.ListenerNotFoundException e) {
						// never added: nothing to remove
					}
				}
			}
		}

		long peak() {
			return peak.get();
		}

		long live() {
			return live.get();
		}
	}
}
