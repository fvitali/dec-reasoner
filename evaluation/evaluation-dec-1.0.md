# Evaluation of the DEC 1.0 reasoner: correctness and usability

This document reports in full the evaluation of the DEC 1.0 reasoner, the reference implementation of DEC (doxastic-epistemic-conjectural) worlds on Apache Jena and Fuseki (`DEC/dec-graphs`, jar `dec-1.0.0.jar`, Jena 4.8.0). Every number below comes from the measurement files of the reproducibility package in this folder ([data/](data/), [scripts/](scripts/), [queries/](queries/), [README.md](README.md); Section 10); nothing was estimated.

## 1. Overview

The question of the evaluation is twofold. First, whether DEC 1.0 is *correct*: whether, given a dataset of cognitive worlds with a known expected outcome, it derives the inferences that must permeate (or must not permeate) into reality, flags the disagreements between worlds that a closed-world declaration (`dec:closedFor`) or an OWL incoherence imply, and recognises delusional worlds, without reporting anything that was not expected. Second, whether it is *usable*: whether a realistic cultural-heritage dataset of a few thousand to ten thousand triples can be loaded, reasoned upon and checked within a time a user is willing to wait.

The answer is yes on both counts, with one qualification. On a dataset extracted from Wikidata (Renaissance paintings with their disputed attributions and datings) and enriched with 80 hand-written cases whose expected outcome was fixed before any run, DEC 1.0 never reports a disagreement or a delusional world that was not expected, and every expected outcome it misses is explained by one of two known defects of its `closedFor` check or by a known incompleteness of the Jena OWL Full rule set. Usability, however, requires care: run naively on whole datasets, the pairwise consistency check makes the OWL Mini and OWL Full engines impractical already at 2,500 triples (six to seven minutes) and unable to finish at 5,000 and 10,000 triples. Better hardware usage alone does not change this. Cutting the dataset by hand into independent slices (connected components of works, each with a module of the shared schema) brings the complete check at 10,000 triples to 2.7 s with RDFS, 7.7 s with OWL Micro, 69.0 s with OWL Mini and 77.6 s with OWL Full, with the same answers as on the whole dataset except for the cases affected by the order-dependence of `closedFor`.

The measures were taken in three groups: the naive test (group 1), the same test with better use of the machine (group 2), and the test on the hand-sliced dataset (group 3).

## 2. Metrics

- **Correctness.** For each seeded case and each engine, an ASK query (or two) on the reasoner after loading, compared with the expected outcome written in `expected-e06-t005f.tsv` before any run. A case is *in agreement* when the observed outcome coincides with the expected outcome for that engine. We count, per problem type, the expected outcomes found, the expected outcomes *missed*, and the outcomes found *without reason* (not expected). Since the expected outcome assumes the complete set of controls, configurations A and B miss by construction the types that need the absent controls (Section 4).
- **Load time (s).** In DEC 1.0 permeation, inference and the controls all run when the data are loaded: the load time is therefore the cost of reasoning. For whole datasets it is the duration of the `POST` to Fuseki (summed over the loads of a configuration, Section 4); for slices it is the duration of reading the TriG file in a write transaction, whose commit triggers permeation and controls, summed over all slices.
- **Wall clock (s).** Duration of a whole trial, from the start of the first JVM to the end of the last one. For group 1 (sequential) it nearly coincides with the load time plus JVM start-up; for groups 2 and 3 it is the time a user actually waits.
- **Memory (MB).** Maximum resident set size of a Java process (`ru_maxrss` returned by `wait4`), which includes heap, metaspace and buffers. For slices, the maximum over the parallel processes.
- **First query (s).** Measured in the earlier rounds (fourth and fifth measure): the first SELECT after loading takes 0.012-0.035 s on whole datasets with every engine and configuration that completed, and is not a factor; it is not repeated in the final tables.
- **Caps.** A trial that exceeds its cap is interrupted and reported as `>cap` (120 s, 300 s or 600 s, see Section 4); a capped trial gives no correctness result.

## 3. The dataset

### 3.1 Random composition: Renaissance paintings from Wikidata

The base data were extracted from Wikidata with SPARQL queries whose answers are saved in `bench/v1/wikidata/raw/` (114 files: queries and JSON answers). The selection takes paintings (`P31 Q3305213`) with an inception between 1400 and 1599 by a list of Renaissance painters, then, in a second round, 21 batched queries collect all statements of every rank with their qualifiers (sourcing circumstance P1480, P3831, nature of statement P5102), references (stated in, P248), dates (P571) and collections (P195), plus three label queries. The construction script `build/build_wd10k.py` reads only these saved answers; the vocabulary (prefixes, `dec:` declarations, the shared world, functional properties, `owl:differentFrom`) is written in the script and contains no fact about a painting.

The rules turn Wikidata into DEC worlds as follows. A property with a single value and no uncertainty qualifier is a fact of reality (default graph): author (`ex:mainAuthor`), holder (`ex:holder`), creation year (`ex:creationYear`) and the other facts (dimensions, medium, genre, depicted subjects, commissioner, place of creation, inventory number). A property with two or more values, or with a single creator whose statement carries a sourcing circumstance or a nature qualifier or is deprecated, is a *disputed value*: each value goes into its own opinion world (a named graph) cited by `ex:believes` from its agent, the stated-in source of the statement or, failing that, `ex:WikidataStatements`. Claims are grouped into worlds by agent, property and sourcing circumstance, and a group with more than 40 claims is split by value, so that each world is one source asserting one value for one property. The ontology and the undisputed facts shared by all worlds sit in a single shared world `ex:S_Shared`. The works are ordered and cut into three nested sizes (2,500 ⊂ 5,000 ⊂ 10,000), each the largest prefix of the ordered works within the target number of triples.

Before any seeded case, the three sizes contain 63, 159 and 388 real paintings, of which 7, 17 and 40 have a disputed value in Wikidata. Every triple of every file is traced to its origin in a `.provenance.tsv` file (raw answer file, or `SINTETICO` for the synthetic additions below).

### 3.2 Further additions

Two kinds of synthetic content were added on top of the Wikidata data, without removing or changing anything that came from it.

**Identity situations (E06-T005e).** Six disputed paintings receive a duplicate item, declared `owl:sameAs` the painting in reality and `owl:differentFrom` it in a new opinion world (90 synthetic triples per size). With these, 7/63 (11.1%), 17/159 (10.7%) and 40/388 (10.3%) of the paintings are disputed. These six worlds are delusional by construction with every OWL engine, and serve as a background control.

**Seeded cases (E06-T005f).** 80 hand-written cases make the four problem types visible one engine at a time. The four types (decided with the user before construction) are:

| type | what is observed | worlds |
|---|---|---|
| T1 inference, isolated or permeated | a triple inferred by the engine inside one world; a doxastic world keeps it, an epistemic world also gives it to reality | one world (cited by `ex:believes`, or by `ex:establishes`, declared `dec:epistemicPredicate`) |
| T2 disagreement from `dec:closedFor` | the closed triple (`ex:commissionedBy` or `ex:conservationState`, closed by subject) exists in world A only through inference; world B states it explicitly with another value | two doxastic worlds |
| T3 disagreement from OWL incoherence | the union of two worlds is OWL-incoherent, each world alone is coherent | two doxastic worlds |
| T4 delusional world | a world is incoherent with reality, while each is coherent alone | one doxastic world against reality |

Each case has a *tier*, the weakest Jena engine that detects it, and the tiers are inclusive: RDFS ⊂ OWL Micro ⊂ OWL Mini ⊂ OWL Full. T1 and T2 have cases at all four tiers; T3 and T4 start at Micro, since the RDFS engine reports none of these incoherences. Constructs per tier were chosen from the Jena 4.8.0 rule sets and probed with Jena before the expectation was written: RDFS uses `rdfs:range`, `rdfs:domain`, two-step `rdfs:subClassOf`, `rdfs:subPropertyOf`; Micro adds `owl:inverseOf`, symmetric, transitive and equivalent properties, `owl:hasValue`, and validation of `owl:sameAs`/`owl:differentFrom`, `owl:disjointWith` and `owl:maxCardinality 0`; Mini adds `owl:sameAs` propagation, functional and inverse-functional properties, `owl:allValuesFrom` and the corresponding validations; Full adds the existential rules, made observable through a `someValuesFrom` (or `minCardinality 1` with a range) over a one-member `owl:oneOf` enumeration, which Full turns into a named triple.

There are 5 cases per type at 2,500 (20 cases), 10 at 5,000 (40) and 20 at 10,000 (80); a block of 20 has, for T1 and T2, one RDFS, one Micro, one Mini and two Full cases, and for T3 and T4 two Micro, two Mini and one Full case. Cases are nested like the datasets (F01-F20 in all sizes, F21-F40 from 5,000, F41-F80 only at 10,000). Each case sits on its own real painting, with plausible persons (an attributed artist at least 20 years old and alive at the date of the painting, from the region of its author; real alias pairs; restorers and collectors later than the painting); the claims are synthetic and their agents are labelled `Synthetic ...`. Each case is about 15 triples. Light axioms go into `ex:S_Shared`; heavy ones (restrictions, one-member enumerations) are written only in the worlds of the case that uses them, because in the shared world, which every world receives, they had raised the validation of reality at 5,000 with OWL Full from 0.1 s to 8.2 s (E06-T005h).

| | 2,500 | 5,000 | 10,000 |
|---|---|---|---|
| T1 (RDFS / Micro / Mini / Full) | 5 (1/1/1/2) | 10 (2/2/2/4) | 20 (4/4/4/8) |
| T2 (RDFS / Micro / Mini / Full) | 5 (1/1/1/2) | 10 (2/2/2/4) | 20 (4/4/4/8) |
| T3 (Micro / Mini / Full) | 5 (2/2/1) | 10 (4/4/2) | 20 (8/8/4) |
| T4 (Micro / Mini / Full) | 5 (2/2/1) | 10 (4/4/2) | 20 (8/8/4) |
| cases / seeded triples | 20 / 339 | 40 / 724 | 80 / 1,480 |
| triples in the file | 2,840 | 5,722 | 11,457 |
| real paintings | 63 | 159 | 388 |
| paintings with a dispute (Wikidata + seeded T2-T4) | 21 (33.3%) | 46 (28.9%) | 99 (25.5%) |
| paintings with opinion worlds, T1 included | 26 (41.3%) | 56 (35.2%) | 119 (30.7%) |
| graphs with triples (whole dataset) | 52 | 97 | 184 |

The seeded cases need distinct paintings and therefore dominate the smaller sizes: the density of disputed paintings is much higher than the 10-11% of the plain Wikidata files. Seeded paintings carry no other world, so cases do not interact.

The expected outcome of every case for every engine (320 cells at 10,000) was written from the tier of its construct, not from any run. A standalone emulation of the DEC 1.0 worlds with Jena (world = its graph plus the shared world; reality = default graph plus shared world plus epistemic worlds; pairwise validation with `InfModel.validate()`) agreed on 316 of 320 cells; the expectation was left as written and the disagreements are reported as findings (Section 3.3, F14, F19 and F78).

### 3.3 Significant cases

- **F02, permeation (T1, Micro).** `ex:authorOf owl:inverseOf ex:attributedTo` in the shared world; the epistemic world `WorldAuthorNeriDiBicciSaintEuphemia`, cited by `ex:establishes`, states that Neri di Bicci is the author of *Saint Euphemia*. Micro, Mini and Full must infer `ex:SaintEuphemia ex:attributedTo ex:NeriDiBicci` in the world *and* in reality, since an epistemic world gives its content to reality; RDFS must find nothing. A doxastic T1 case has the same shape but must not reach reality.
- **F16, delusional world (T4, Micro).** Reality says that *The Annunciation* is a painting; `Painting owl:disjointWith Sculpture` is in the shared world; the world `WorldCataloguedAsASculptureTheAnnunciation` catalogues it as a sculpture. Each is coherent alone, their union is not: the world must be flagged `dec:delusionalWorld` by Micro, Mini and Full.
- **F14 and F19, the Mini-versus-Full contradiction (T3 and T4, Mini).** `ex:creationYear` is functional but not declared `owl:DatatypeProperty`. In F14 two worlds date *The Ages and Death* (no year in reality) to 1509 and 1511; in F19 a world dates *A Blonde Woman* 1528 against 1520 in reality. Jena's Mini rules validate a functional property on literal values, Full's only if the property is also a datatype property: Mini reports both clashes and Full does not. This violates the inclusion Full ⊇ Mini that the tiers assume, and it is a property of Jena, not of DEC. The same mechanism makes Mini see more disagreements than Full among the Wikidata disputes on creation years.
- **F08 and F68, the order effect of `closedFor` (T2, Mini).** In F08 a duplicate record of *Portrait of the Artist's Sisters Playing Chess*, declared `owl:sameAs` the painting in world A, is commissioned by Cosimo I de' Medici; world B says the painting was commissioned by Cardinal Alessandro Farnese. With `ex:commissionedBy` closed, Mini propagates the closed triple through `owl:sameAs` and the two worlds must disagree. F68 (*Ginevra de' Benci*) reaches the same situation through an inverse-functional property. Whether DEC 1.0 finds them depends on the order in which it scans the worlds (Section 5.2).
- **F78, functional through the inverse (T4, Mini).** `ex:holder` is functional, reality says the *Concert of Angels and Nativity* is held by the Unterlinden Museum, and a world says the Galleria Estense `ex:holds` it, with `ex:holds owl:inverseOf ex:holder` and the two museums different. The standalone Jena emulation missed this clash with Mini and Full; DEC 1.0 on the slices found it (T4 16/16 with Mini and 19/20 with Full at 10,000, the Full miss being F19). We did not investigate why the two differ.

## 4. The naive test

The naive test (group 1) runs DEC 1.0 exactly as distributed: a Fuseki server from the 1.0 jar with the Jena 4.8.0 libraries, the dataset in memory, one whole dataset per server, one JVM at a time, `-Xmx6g` as in the start script. The engine is chosen with `dec:baseReasoner` in the Fuseki configuration (`RDFSExptRuleReasoner`, `OWLMicroFBRuleReasoner`, `OWLMiniFBRuleReasoner`, `OWLFBRuleReasoner`).

In DEC 1.0 the controls are not configuration options but statements in the data (`[] dec:checkInconsistencies true`, `rdf:subject dec:closedFor ex:p`), and they must be sent in the same `POST` as the dataset: a second permeation of DEC 1.0 loses part of the default graph (with the earliest test dataset, from 22,608 triples to about 3,000), so each trial loads everything at once into a fresh server. Three configurations are measured:

- **A**, inference only: no control statements.
- **B**, inference plus `closedFor`: one load per closed predicate (`ex:mainAuthor`, `ex:commissionedBy`, `ex:conservationState`), each with only its own declaration, results merged. One load per predicate is needed because DEC 1.0 keeps the `closedFor` declarations in a map keyed by the subject of the declaration: with the three declarations together only one survives, and the T2 cases on the other predicates are not found (observed on 2,500 with Micro: F06 and F07 found with the `commissionedBy` declaration alone, not with the three together).
- **C**, B plus one more load with `dec:checkInconsistencies true`, which validates every pair of worlds and flags disagreements and delusional worlds.

Group 1 adds no new runs: it consolidates the fifth measure (`results-t005m/whole.jsonl`: configurations A, B, C, one repetition, cap 120 s) and, where configuration C was not repeated there or exceeded the cap, the fourth measure (`results-t005j`: complete controls in a single load, three repetitions, median, cap 600 s). The fourth measure used the dataset before one correction: the declaration `ex:establishes a dec:epistemicPredicate` was missing, so epistemic T1 worlds were not epistemic and their inferences did not reach reality. It also loaded the three `closedFor` declarations together. Both facts show up in the correctness of group 1, configuration C (Section 7.4).

## 5. Analysis of the naive results and proposed improvements

### 5.1 Where the time goes

With RDFS and OWL Micro, configurations A and B load in under 2 s at every size; the cost is concentrated in C, and with Mini and Full it appears already in A. Three causes, established by reading the 1.0 code (`DecStatementHandler`, read only), explain the shape of the numbers:

1. **Pairwise validation.** `checkInconsistencies` validates every pair of worlds, n(n-1)/2 pairs, building a fresh `InfModel` for each pair, so the inference is recomputed for every pair. With 52, 97 and 184 graphs the number of pairs grows from about 1,300 to about 4,700 and 16,800 (computed from the graph counts). On the whole dataset, C with Micro goes from 11.4 s to 58.2 s to 273 s as the triples double, an exponent of about 2.3-2.5; Mini and Full take 365 s and 416 s at 2,500 and do not finish in 10 minutes at 5,000 and 10,000, with the resident memory at the 6 GiB heap limit (5.5-6.3 GB).
2. **The seeded constructs are expensive in Mini and Full.** On the same Wikidata data without the seeded cases (third measure), C at 2,500 cost 1.1 s (Micro), 12.9 s (Mini) and 14.6 s (Full): the seeded cases, and the restrictions and enumerations of the epistemic Full cases that flow into reality, multiply the cost by about 9 for Micro and about 28 for Mini and Full. Even without controls, Mini needs 70.1 s and Full more than 120 s at 10,000.
3. **No schema binding.** Each world, and each pair, re-derives the consequences of the whole shared schema from scratch: the schema is never pre-compiled once and reused.

### 5.2 Defects of `closedFor` that affect correctness

- **One declaration per subject.** `closedFor` declarations are stored in a map keyed by the subject of the declaration statement, so only one `rdf:subject dec:closedFor` predicate survives per load. The workaround, used in all configurations B and C of groups 1 (fifth measure), 2 and 3, is one load per closed predicate.
- **Order dependence.** In the comparison by subject, a `break` (around line 577 of `DecStatementHandler`) stops the scan of a world at the first subject that the other world lacks. Whether a pair is flagged therefore depends on the order of the worlds, which is the key order of a `HashMap`, and on the order of the triples. This was verified on F08: in the slice the world with the `sameAs` precedes the other and the scan stops on the duplicate individual, which has no triples in the other world; in the whole dataset the order is reversed and the pair is found; swapping the names of the two worlds in the slice turns the ASK from false to true (E06-T005o).
- A third irregularity is visible in the code but was not observed in the data: in the comparison by subject the flagging condition `matched.size() <= objects.size()` is always true, so a pair with the same values for the same subject would also be flagged. No such pair occurred in the measures.

### 5.3 Proposed improvements

Two lines of improvement were considered, deliberately without changing the 1.0 code.

**None of these optimisations is part of the public implementation.** DEC 1.0 as published in the `fvitali/dec-reasoner` repository, and as it runs in the public deployment, includes none of them, because its current architecture does not allow them: it evaluates all the worlds of a dataset in a single pass, checks all pairs of worlds at load time, and keeps the control declarations per dataset. The improvements measured here were obtained *outside* the reasoner, by preparing the data (slicing, modules of the shared schema, one load per closed predicate) and by configuring the infrastructure (memory, parallel processes).

**Hardware only (group 2).** Same whole datasets, but more memory per JVM (Xmx 3 GiB for RDFS, 5 for Micro, 8 for Mini and Full) and the independent trials (size × engine × configuration) run in parallel, scheduled under a memory budget of 21 GiB with at most 12 processes, each reserving its Xmx plus 1 GiB. This tests whether DEC 1.0 is limited by the machine rather than by the algorithm.

**Dataset optimisation (group 3).** The infrastructure of group 2 plus four changes to the input, all done by hand outside the reasoner (`build/slice_1_0.py`, `measure/t005p.py`):

1. **Slicing by connected components of works.** Works are the subjects of `rdf:type ex:Painting` in reality; two works belong to the same component if they appear in the same world, are linked by `owl:sameAs`/`owl:differentFrom` (outside the shared world), share the object of a predicate closed by object, or are linked by any work-to-work triple. A slice contains the component's worlds, the facts of reality about its works and, transitively, about the individuals they mention (city, then country), the citing `ex:believes`/`ex:establishes` statements, and all DEC declarations. Pairs of worlds about unrelated works cannot disagree, so the pairwise check is paid per slice. Slices cover 100% of the triples: 61, 152 and 367 slices at 2,500, 5,000 and 10,000.
2. **Module of the shared world.** In each slice `ex:S_Shared` is reduced to the module of the terms of the slice: from 793, 5,320 and 25,323 triples (summed over the slices) to 494, 1,574 and 7,967 (8-10, 10-15 and 21-35 triples per slice).
3. **Controls only where needed.** Slices with fewer than two worlds and no T2, T3 or T4 case are loaded in configuration A only, also when configuration B or C is measured (their load time is counted in B and C): 19 of 61, 39 of 152 and 77 of 367 slices receive the controls.
4. **Parallel loading.** The slices of one trial are distributed over 8 Java processes with Xmx 2 GiB each.

## 6. Literature on the optimisation methods

The hand slicing combines four well-known ideas. All references below were checked on 2026-11-30 against DBLP, Crossref or the publishers' pages; none remains unverified. The links between each reference and our method are ours; the one with Weiser is an analogy, not a theory that applies directly.

- **Blocking.** Record linkage avoids the quadratic comparison of all record pairs by grouping records under a blocking key and comparing only within a block (Christen 2012, a survey with experimental comparison; Papadakis et al. 2020, an updated survey that separates blocking from filtering with guarantees, including schema-agnostic methods for RDF). A connected component of works is an exact blocking key: pairs across components cannot disagree, so cutting them loses no result.
- **Splitting sets.** Lifschitz and Turner (1994) show that when a "bottom" part of a logic program does not depend on the predicates of a "top" part, the stable models can be computed on the bottom first and then on the partially evaluated top, with the same result as the whole program. Schema, shared world and the relevant facts of reality are the common bottom replicated in each slice; the opinions about different works are independent top parts.
- **Ontology modules.** Cuenca Grau, Horrocks, Kazakov and Sattler (2008) define conservative extensions and locality-based modules that preserve all consequences over a signature. The part of `ex:S_Shared` copied into a slice is a module for the signature of the slice; our measure confirms that, on these data, the module gives the same outcomes as the whole shared world (Section 8). Stuckenschmidt and Klein (2004) partition large concept hierarchies by graph structure; we partition by exact connected components rather than heuristic clusters, which is what allows identical results.
- **Partitioned reasoning with replicated schema.** WebPIE (Urbani, Kotoulas, Maassen, van Harmelen, Bal 2012; conference version ESWC 2010 with a different title) materialises RDFS and OWL-Horst closure with MapReduce by partitioning instance data and replicating the small schema on every node; Weaver and Hendler (2009) show that with the ontology replicated, the RDFS closure of arbitrary partitions is computed without communication and the union equals the global closure; Soma and Prasanna (2008) compare rule and data partitioning for OWL rule reasoning, the latter with the schema on every node. Our slices are data partitions with a replicated schema module, with the additional requirement that a slice be closed under the comparisons between worlds.
- **Contexts and slicing.** DEC worlds are contexts in the sense of Ghidini and Giunchiglia (2001), locality plus compatibility; the shared world replicated in each slice plays the role of the general context inherited along coverage in Serafini and Homola (2012). Weiser (1984; first version ICSE 1981) gives the name and the correctness criterion of a slice: the same behaviour as the whole on the chosen criterion.

The full bibliographic entries are in the References section at the end of this document.

## 7. Results

### 7.1 Conditions

- **Machine.** MacBook Pro M4 Pro, 24 GiB RAM, 14 cores (read with Java `OperatingSystemMXBean`), Java Temurin 24, Jena 4.8.0, `dec-1.0.0.jar` used read-only. The machine was not idle: load average at the start of groups 2 and 3 was 2.62, 2.81, 4.12; groups 2 and 3 run with other measurement processes in parallel by design.
- **Group 1.** Existing data: fifth measure (one repetition, cap 120 s, Xmx 6 GiB, one Java process at a time) and fourth measure for C where needed (three repetitions, median; cap 600 s; Xmx 6 GiB).
- **Group 2.** One repetition, cap 300 s per trial, Xmx 3/5/8/8 GiB for RDFS/Micro/Mini/Full, up to 12 trials in parallel within a 21 GiB budget.
- **Group 3.** One repetition, cap 300 s per trial, 8 Java processes with Xmx 2 GiB per trial.
- **Total duration** of the final automatic run (groups 2 and 3): 1,952 s (group 2 1,583 s, group 3 369 s), executed by a single script with no intervention.
- **Notation.** `>120`, `>300`, `>600`: interrupted at the cap (seconds). †: maximum RSS of a run interrupted at the cap. ‡: value from the fourth measure (complete controls in one load, dataset before the `ex:establishes` correction). Sizes are the nominal 2,500, 5,000, 10,000 (files of 2,840, 5,722, 11,457 triples).

### 7.2 Performance, three groups

**Group 1: naive (whole datasets, one process at a time).** Load = sum of load times (s); wall = trial duration (s); RSS = maximum resident memory (MB).

| engine | conf. | load 2.5k | load 5k | load 10k | wall 2.5k | wall 5k | wall 10k | RSS 2.5k | RSS 5k | RSS 10k |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| RDFS | A | 0.1 | 0.1 | 0.2 | 1.5 | 1.6 | 1.8 | 251 | 256 | 309 |
| RDFS | B | 0.4 | 0.5 | 0.9 | 4.5 | 5.0 | 5.6 | 246 | 262 | 441 |
| RDFS | C | 0.9 | 2.3 | 7.0 ‡ | 6.4 | 8.0 | 8.7 ‡ | 421 | 796 | 1374 ‡ |
| OWL Micro | A | 0.2 | 0.2 | 0.4 | 1.7 | 2.0 | 2.8 | 324 | 373 | 549 |
| OWL Micro | B | 0.6 | 1.0 | 1.9 | 5.0 | 6.2 | 8.4 | 308 | 399 | 600 |
| OWL Micro | C | 11.4 | 58.2 | 273 ‡ | 17.3 | 64.7 | 275 ‡ | 1479 | 1841 | 3314 ‡ |
| OWL Mini | A | 1.2 | 4.8 | 70.1 | 2.9 | 7.2 | 74.6 | 408 | 701 | 1602 |
| OWL Mini | B | 4.3 | 15.3 | >120 | 9.2 | 21.9 | >120 | 456 | 765 | 1654 † |
| OWL Mini | C | 365 ‡ | >600 ‡ | >600 ‡ | 367 ‡ | >600 ‡ | >600 ‡ | 5508 ‡ | 6291 †‡ | 6345 †‡ |
| OWL Full | A | 2.9 | 26.6 | >120 | 4.7 | 29.1 | >120 | 688 | 1684 | 5003 † |
| OWL Full | B | 7.6 | 58.9 | >120 | 12.7 | 65.6 | >120 | 950 | 1973 | 2647 † |
| OWL Full | C | 416 ‡ | >600 ‡ | >600 ‡ | 418 ‡ | >600 ‡ | >600 ‡ | 5671 ‡ | 5999 †‡ | 5765 †‡ |

The fourth measure gives, for the ‡ cells, medians of three runs with standard deviation: RDFS 0.63 ± 0.08, 1.68 ± 0.08, 7.00 ± 0.02 s; Micro 10.10 ± 0.13, 56.74 ± 0.70, 272.77 ± 4.58 s; Mini 365.41 ± 34.25 s and Full 415.82 ± 33.21 s at 2,500. The fifth measure's own C at 2,500 and 5,000 (RDFS 0.93 and 2.25 s; Micro 11.40 and 58.15 s) agrees with these within the run-to-run variation.

**Group 2: improved infrastructure (whole datasets, more memory, trials in parallel).**

| engine | conf. | load 2.5k | load 5k | load 10k | wall 2.5k | wall 5k | wall 10k | RSS 2.5k | RSS 5k | RSS 10k |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| RDFS | A | 0.1 | 0.2 | 0.3 | 2.3 | 1.8 | 2.0 | 189 | 243 | 393 |
| RDFS | B | 0.4 | 0.6 | 1.1 | 4.9 | 5.6 | 6.6 | 200 | 275 | 371 |
| RDFS | C | 1.2 | 2.6 | 8.8 | 7.3 | 9.0 | 15.9 | 359 | 856 | 1476 |
| OWL Micro | A | 0.2 | 0.3 | 0.4 | 1.9 | 2.3 | 3.0 | 266 | 334 | 508 |
| OWL Micro | B | 0.6 | 1.1 | 1.9 | 5.8 | 6.6 | 9.0 | 302 | 399 | 690 |
| OWL Micro | C | 12.3 | 67.0 | >300 | 19.2 | 74.3 | >300 | 1317 | 2033 | 3492 † |
| OWL Mini | A | 1.2 | 4.7 | 101 | 2.9 | 7.2 | 106 | 454 | 792 | 2152 |
| OWL Mini | B | 4.1 | 14.8 | 154 | 9.3 | 21.8 | 167 | 504 | 798 | 2203 |
| OWL Mini | C | >300 | >300 | >300 | >300 | >300 | >300 | 7220 † | 4498 † | 2094 † |
| OWL Full | A | 3.3 | 29.1 | >300 | 5.2 | 31.7 | >300 | 960 | 2415 | 4406 † |
| OWL Full | B | 6.7 | 61.4 | >300 | 12.1 | 68.9 | >300 | 825 | 1842 | 2462 † |
| OWL Full | C | >300 | >300 | >300 | >300 | >300 | >300 | 3640 † | 2882 † | 2878 † |

**Group 3: optimised dataset (slices, module of the shared world, controls only where needed, 8 processes in parallel).** Load = sum of the load times of all slices, i.e. the equivalent sequential time; wall = trial duration with the slices loaded in parallel; RSS = maximum over the Java processes.

| engine | conf. | load 2.5k | load 5k | load 10k | wall 2.5k | wall 5k | wall 10k | RSS 2.5k | RSS 5k | RSS 10k |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| RDFS | A | 2.9 | 4.3 | 6.2 | 1.5 | 1.9 | 2.4 | 184 | 217 | 299 |
| RDFS | B | 3.0 | 4.7 | 6.9 | 1.6 | 1.9 | 2.5 | 183 | 236 | 295 |
| RDFS | C | 4.4 | 5.5 | 8.9 | 1.7 | 2.0 | 2.7 | 229 | 284 | 293 |
| OWL Micro | A | 4.6 | 7.5 | 15.7 | 1.9 | 2.6 | 4.1 | 262 | 300 | 342 |
| OWL Micro | B | 5.0 | 9.2 | 16.4 | 2.0 | 2.8 | 4.2 | 270 | 303 | 369 |
| OWL Micro | C | 10.7 | 18.0 | 31.6 | 2.9 | 4.5 | 7.7 | 369 | 588 | 1030 |
| OWL Mini | A | 7.2 | 13.0 | 20.8 | 2.6 | 3.6 | 5.4 | 307 | 343 | 446 |
| OWL Mini | B | 8.0 | 13.6 | 23.8 | 2.7 | 3.7 | 5.6 | 322 | 335 | 477 |
| OWL Mini | C | 42.7 | 68.9 | 160 | 15.6 | 21.3 | 69.0 | 869 | 1047 | 1986 |
| OWL Full | A | 7.7 | 13.2 | 18.6 | 2.5 | 3.6 | 4.9 | 326 | 335 | 408 |
| OWL Full | B | 8.7 | 13.1 | 22.2 | 2.6 | 3.7 | 5.6 | 319 | 367 | 502 |
| OWL Full | C | 46.0 | 83.0 | 188 | 16.7 | 29.7 | 77.6 | 876 | 1116 | 2030 |

**Slices and shared-world module.**

| size | slices | slices with controls | `ex:S_Shared` whole (sum over slices) | module (sum) | module per slice (min, max) |
|---|---:|---:|---:|---:|---|
| 2,500 | 61 | 19 | 793 | 494 | 8, 10 |
| 5,000 | 152 | 39 | 5,320 | 1,574 | 10, 15 |
| 10,000 | 367 | 77 | 25,323 | 7,967 | 21, 35 |

**Whole shared world against module (configuration A, same slices, same cases).**

| size | engine | cases compared | cases with different outcome | load with whole `ex:S_Shared` (s) | load with module (s) |
|---|---|---:|---:|---:|---:|
| 2,500 | RDFS | 20 | 0 | 3.5 | 2.9 |
| 2,500 | OWL Micro | 20 | 0 | 4.6 | 4.6 |
| 2,500 | OWL Mini | 20 | 0 | 7.8 | 7.2 |
| 2,500 | OWL Full | 20 | 0 | 7.9 | 7.7 |
| 5,000 | RDFS | 40 | 0 | 4.4 | 4.3 |
| 5,000 | OWL Micro | 40 | 0 | 9.1 | 7.5 |
| 5,000 | OWL Mini | 40 | 0 | 13.7 | 13.0 |
| 5,000 | OWL Full | 40 | 0 | 14.5 | 13.2 |
| 10,000 | RDFS | 80 | 0 | 7.5 | 6.2 |
| 10,000 | OWL Micro | 80 | 0 | 17.7 | 15.7 |
| 10,000 | OWL Mini | 80 | 0 | 24.9 | 20.8 |
| 10,000 | OWL Full | 80 | 0 | 24.0 | 18.6 |

### 7.3 Summary: configuration C, wall clock (s)

| size | engine | group 1 (naive) | group 2 (infrastructure) | group 3 (sliced) |
|---|---|---:|---:|---:|
| 2,500 | RDFS | 6.4 | 7.3 | 1.7 |
| 2,500 | OWL Micro | 17.3 | 19.2 | 2.9 |
| 2,500 | OWL Mini | 367 | >300 | 15.6 |
| 2,500 | OWL Full | 418 | >300 | 16.7 |
| 5,000 | RDFS | 8.0 | 9.0 | 2.0 |
| 5,000 | OWL Micro | 64.7 | 74.3 | 4.5 |
| 5,000 | OWL Mini | >600 | >300 | 21.3 |
| 5,000 | OWL Full | >600 | >300 | 29.7 |
| 10,000 | RDFS | 8.7 | 15.9 | 2.7 |
| 10,000 | OWL Micro | 275 | >300 | 7.7 |
| 10,000 | OWL Mini | >600 | >300 | 69.0 |
| 10,000 | OWL Full | >600 | >300 | 77.6 |

### 7.4 Correctness

Against `expected-e06-t005f.tsv`, with the ASK queries of each case: T1 `ASK { GRAPH <world> { pattern } }` and the same pattern in the default graph (yes for an epistemic world, no for a doxastic one); T2 and T3 `ASK { A dec:disagreesWith B }` in either direction; T4 `ASK { W a dec:delusionalWorld }`. Cells give expected outcomes found / expected for each type; "–" means that the engine has no expected outcome of that type. **No outcome was ever found without reason**, in any group, engine, configuration or size: every missed count is therefore expected minus found. In configuration A the T2, T3 and T4 outcomes cannot be found by construction, and in B the T3 and T4 outcomes cannot; they are counted as missed and lower the agreement accordingly.

**Group 1.**

| engine | conf. | size | T1 | T2 | T3 | T4 | cases in agreement |
|---|---|---|---|---|---|---|---|
| RDFS | A | 2,500 | 1/1 | 0/1 | – | – | 19 / 20 |
| RDFS | A | 5,000 | 2/2 | 0/2 | – | – | 38 / 40 |
| RDFS | A | 10,000 | 4/4 | 0/4 | – | – | 76 / 80 |
| RDFS | B | 2,500 | 1/1 | 1/1 | – | – | 20 / 20 |
| RDFS | B | 5,000 | 2/2 | 2/2 | – | – | 40 / 40 |
| RDFS | B | 10,000 | 4/4 | 4/4 | – | – | 80 / 80 |
| RDFS | C | 2,500 | 1/1 | 1/1 | – | – | 20 / 20 |
| RDFS | C | 5,000 | 2/2 | 2/2 | – | – | 40 / 40 |
| RDFS | C ‡ | 10,000 | 2/4 | 0/4 | – | – | 74 / 80 |
| OWL Micro | A | 2,500 | 2/2 | 0/2 | 0/2 | 0/2 | 14 / 20 |
| OWL Micro | A | 5,000 | 4/4 | 0/4 | 0/4 | 0/4 | 28 / 40 |
| OWL Micro | A | 10,000 | 8/8 | 0/8 | 0/8 | 0/8 | 56 / 80 |
| OWL Micro | B | 2,500 | 2/2 | 2/2 | 0/2 | 0/2 | 16 / 20 |
| OWL Micro | B | 5,000 | 4/4 | 4/4 | 0/4 | 0/4 | 32 / 40 |
| OWL Micro | B | 10,000 | 8/8 | 8/8 | 0/8 | 0/8 | 64 / 80 |
| OWL Micro | C | 2,500 | 2/2 | 2/2 | 2/2 | 2/2 | 20 / 20 |
| OWL Micro | C | 5,000 | 4/4 | 4/4 | 4/4 | 4/4 | 40 / 40 |
| OWL Micro | C ‡ | 10,000 | 4/8 | 0/8 | 8/8 | 8/8 | 68 / 80 |
| OWL Mini | A | 2,500 | 3/3 | 0/3 | 0/4 | 0/4 | 9 / 20 |
| OWL Mini | A | 5,000 | 6/6 | 0/6 | 0/8 | 0/8 | 18 / 40 |
| OWL Mini | A | 10,000 | 12/12 | 0/12 | 0/16 | 0/16 | 36 / 80 |
| OWL Mini | B | 2,500 | 3/3 | 3/3 | 0/4 | 0/4 | 12 / 20 |
| OWL Mini | B | 5,000 | 6/6 | 6/6 | 0/8 | 0/8 | 24 / 40 |
| OWL Mini | B | 10,000 | >120 | | | | |
| OWL Mini | C ‡ | 2,500 | 2/3 | 0/3 | 4/4 | 4/4 | 16 / 20 |
| OWL Mini | C ‡ | 5,000 | >600 | | | | |
| OWL Mini | C ‡ | 10,000 | >600 | | | | |
| OWL Full | A | 2,500 | 5/5 | 0/5 | 0/5 | 0/5 | 5 / 20 |
| OWL Full | A | 5,000 | 10/10 | 0/10 | 0/10 | 0/10 | 10 / 40 |
| OWL Full | A | 10,000 | >120 | | | | |
| OWL Full | B | 2,500 | 5/5 | 5/5 | 0/5 | 0/5 | 10 / 20 |
| OWL Full | B | 5,000 | 10/10 | 10/10 | 0/10 | 0/10 | 20 / 40 |
| OWL Full | B | 10,000 | >120 | | | | |
| OWL Full | C ‡ | 2,500 | 3/5 | 0/5 | 4/5 | 4/5 | 11 / 20 |
| OWL Full | C ‡ | 5,000 | >600 | | | | |
| OWL Full | C ‡ | 10,000 | >600 | | | | |

**Group 2.**

| engine | conf. | size | T1 | T2 | T3 | T4 | cases in agreement |
|---|---|---|---|---|---|---|---|
| RDFS | A | 2,500 | 1/1 | 0/1 | – | – | 19 / 20 |
| RDFS | A | 5,000 | 2/2 | 0/2 | – | – | 38 / 40 |
| RDFS | A | 10,000 | 4/4 | 0/4 | – | – | 76 / 80 |
| RDFS | B | 2,500 | 1/1 | 1/1 | – | – | 20 / 20 |
| RDFS | B | 5,000 | 2/2 | 2/2 | – | – | 40 / 40 |
| RDFS | B | 10,000 | 4/4 | 4/4 | – | – | 80 / 80 |
| RDFS | C | 2,500 | 1/1 | 1/1 | – | – | 20 / 20 |
| RDFS | C | 5,000 | 2/2 | 2/2 | – | – | 40 / 40 |
| RDFS | C | 10,000 | 4/4 | 4/4 | – | – | 80 / 80 |
| OWL Micro | A | 2,500 | 2/2 | 0/2 | 0/2 | 0/2 | 14 / 20 |
| OWL Micro | A | 5,000 | 4/4 | 0/4 | 0/4 | 0/4 | 28 / 40 |
| OWL Micro | A | 10,000 | 8/8 | 0/8 | 0/8 | 0/8 | 56 / 80 |
| OWL Micro | B | 2,500 | 2/2 | 2/2 | 0/2 | 0/2 | 16 / 20 |
| OWL Micro | B | 5,000 | 4/4 | 4/4 | 0/4 | 0/4 | 32 / 40 |
| OWL Micro | B | 10,000 | 8/8 | 8/8 | 0/8 | 0/8 | 64 / 80 |
| OWL Micro | C | 2,500 | 2/2 | 2/2 | 2/2 | 2/2 | 20 / 20 |
| OWL Micro | C | 5,000 | 4/4 | 4/4 | 4/4 | 4/4 | 40 / 40 |
| OWL Micro | C | 10,000 | >300 | | | | |
| OWL Mini | A | 2,500 | 3/3 | 0/3 | 0/4 | 0/4 | 9 / 20 |
| OWL Mini | A | 5,000 | 6/6 | 0/6 | 0/8 | 0/8 | 18 / 40 |
| OWL Mini | A | 10,000 | 12/12 | 0/12 | 0/16 | 0/16 | 36 / 80 |
| OWL Mini | B | 2,500 | 3/3 | 3/3 | 0/4 | 0/4 | 12 / 20 |
| OWL Mini | B | 5,000 | 6/6 | 6/6 | 0/8 | 0/8 | 24 / 40 |
| OWL Mini | B | 10,000 | 12/12 | 12/12 | 0/16 | 0/16 | 48 / 80 |
| OWL Mini | C | 2,500 | >300 | | | | |
| OWL Mini | C | 5,000 | >300 | | | | |
| OWL Mini | C | 10,000 | >300 | | | | |
| OWL Full | A | 2,500 | 5/5 | 0/5 | 0/5 | 0/5 | 5 / 20 |
| OWL Full | A | 5,000 | 10/10 | 0/10 | 0/10 | 0/10 | 10 / 40 |
| OWL Full | A | 10,000 | >300 | | | | |
| OWL Full | B | 2,500 | 5/5 | 5/5 | 0/5 | 0/5 | 10 / 20 |
| OWL Full | B | 5,000 | 10/10 | 10/10 | 0/10 | 0/10 | 20 / 40 |
| OWL Full | B | 10,000 | >300 | | | | |
| OWL Full | C | 2,500 | >300 | | | | |
| OWL Full | C | 5,000 | >300 | | | | |
| OWL Full | C | 10,000 | >300 | | | | |

**Group 3.**

| engine | conf. | size | T1 | T2 | T3 | T4 | cases in agreement |
|---|---|---|---|---|---|---|---|
| RDFS | A | 2,500 | 1/1 | 0/1 | – | – | 19 / 20 |
| RDFS | A | 5,000 | 2/2 | 0/2 | – | – | 38 / 40 |
| RDFS | A | 10,000 | 4/4 | 0/4 | – | – | 76 / 80 |
| RDFS | B | 2,500 | 1/1 | 1/1 | – | – | 20 / 20 |
| RDFS | B | 5,000 | 2/2 | 2/2 | – | – | 40 / 40 |
| RDFS | B | 10,000 | 4/4 | 4/4 | – | – | 80 / 80 |
| RDFS | C | 2,500 | 1/1 | 1/1 | – | – | 20 / 20 |
| RDFS | C | 5,000 | 2/2 | 2/2 | – | – | 40 / 40 |
| RDFS | C | 10,000 | 4/4 | 4/4 | – | – | 80 / 80 |
| OWL Micro | A | 2,500 | 2/2 | 0/2 | 0/2 | 0/2 | 14 / 20 |
| OWL Micro | A | 5,000 | 4/4 | 0/4 | 0/4 | 0/4 | 28 / 40 |
| OWL Micro | A | 10,000 | 8/8 | 0/8 | 0/8 | 0/8 | 56 / 80 |
| OWL Micro | B | 2,500 | 2/2 | 2/2 | 0/2 | 0/2 | 16 / 20 |
| OWL Micro | B | 5,000 | 4/4 | 4/4 | 0/4 | 0/4 | 32 / 40 |
| OWL Micro | B | 10,000 | 8/8 | 8/8 | 0/8 | 0/8 | 64 / 80 |
| OWL Micro | C | 2,500 | 2/2 | 2/2 | 2/2 | 2/2 | 20 / 20 |
| OWL Micro | C | 5,000 | 4/4 | 4/4 | 4/4 | 4/4 | 40 / 40 |
| OWL Micro | C | 10,000 | 8/8 | 8/8 | 8/8 | 8/8 | 80 / 80 |
| OWL Mini | A | 2,500 | 3/3 | 0/3 | 0/4 | 0/4 | 9 / 20 |
| OWL Mini | A | 5,000 | 6/6 | 0/6 | 0/8 | 0/8 | 18 / 40 |
| OWL Mini | A | 10,000 | 12/12 | 0/12 | 0/16 | 0/16 | 36 / 80 |
| OWL Mini | B | 2,500 | 3/3 | 2/3 | 0/4 | 0/4 | 11 / 20 |
| OWL Mini | B | 5,000 | 6/6 | 5/6 | 0/8 | 0/8 | 23 / 40 |
| OWL Mini | B | 10,000 | 12/12 | 10/12 | 0/16 | 0/16 | 46 / 80 |
| OWL Mini | C | 2,500 | 3/3 | 2/3 | 4/4 | 4/4 | 19 / 20 |
| OWL Mini | C | 5,000 | 6/6 | 5/6 | 8/8 | 8/8 | 39 / 40 |
| OWL Mini | C | 10,000 | 12/12 | 10/12 | 16/16 | 16/16 | 78 / 80 |
| OWL Full | A | 2,500 | 5/5 | 0/5 | 0/5 | 0/5 | 5 / 20 |
| OWL Full | A | 5,000 | 10/10 | 0/10 | 0/10 | 0/10 | 10 / 40 |
| OWL Full | A | 10,000 | 20/20 | 0/20 | 0/20 | 0/20 | 20 / 80 |
| OWL Full | B | 2,500 | 5/5 | 4/5 | 0/5 | 0/5 | 9 / 20 |
| OWL Full | B | 5,000 | 10/10 | 9/10 | 0/10 | 0/10 | 19 / 40 |
| OWL Full | B | 10,000 | 20/20 | 18/20 | 0/20 | 0/20 | 38 / 80 |
| OWL Full | C | 2,500 | 5/5 | 4/5 | 4/5 | 4/5 | 17 / 20 |
| OWL Full | C | 5,000 | 10/10 | 9/10 | 9/10 | 9/10 | 37 / 40 |
| OWL Full | C | 10,000 | 20/20 | 18/20 | 19/20 | 19/20 | 76 / 80 |

**Group 3 against group 2** (same case, size, engine and configuration, where both completed): 1,160 case comparisons in 27 cells; the only differences are F08 in configuration B with Mini and Full at 2,500 and 5,000, and F08 and F68 in B with Mini at 10,000. All other cells, including every configuration A and every RDFS and Micro cell, are identical.

### 7.5 Anomalies, with explanation

1. **Missed T2 cases F08 and F68 on slices (Mini and Full, B and C).** Caused by the order-dependence of `closedFor` in DEC 1.0 (Section 5.2), verified on F08 by swapping world names. F68 reaches the same situation through an inverse-functional property and differs in the same configurations; it was not investigated case by case. Not a defect of the slicing: the slice of F08 contains both worlds, both works and the `sameAs` (coverage 100%).
2. **Missed F14 (T3) and F19 (T4) with OWL Full.** The Jena Full rules do not validate a functional property with two literal values unless the property is declared `owl:DatatypeProperty`; Mini does. Reproduced on slices (Mini true, Full false). This is a property of Jena, not of DEC, and the expectation was deliberately left as written by tier.
3. **Group 1, configuration C at 10,000 (RDFS 74/80, Micro 68/80) and at 2,500 (Mini 16/20, Full 11/20).** These cells come from the fourth measure, which used the dataset without the `ex:establishes` declaration and loaded the three `closedFor` declarations together. The missing epistemic T1 outcomes (RDFS F21, F61; Micro F02, F21, F61, F62; Mini F02; Full F02, F05) are explained by the first: the epistemic world was not epistemic, and a probe showed it contained only its own triple. The missing T2 outcomes (0 found with every engine) are explained by the second: only one `closedFor` declaration per subject survives. The remaining two Full misses at 2,500 are F14 and F19. With the corrected dataset and one load per predicate (groups 2 and 3) these misses disappear.
4. **Group 2 is not faster than group 1, and is sometimes slower.** For example, Micro C at 5,000 takes 74.3 s against 64.7 s, Mini A at 10,000 106 s against 74.6 s, and RDFS C at 10,000 15.9 s against 8.7 s. Group 2 trials run concurrently with up to 11 others on a machine that was not idle, whereas group 1 ran one process at a time. The extra memory helped where the limit was memory: Mini B at 10,000 completes in 167 s, where it exceeded 120 s in group 1.
5. **Group 2 cells over the 300 s cap that completed in group 1** (Mini C and Full C at 2,500: 367 s and 418 s; Micro C at 10,000: 275 s). The group 2 cap is lower than these durations: the cells are not regressions.
6. **Memory of capped runs.** The RSS of a run interrupted at the cap (†) is the peak reached before the interruption and depends on when it occurred: this is why group 2 Mini C shows 7,220, 4,498 and 2,094 MB, decreasing with size.
7. **Disagreements outside the seeded cases** (fourth measure, whole datasets). Besides the seeded pairs, DEC 1.0 reports: the six identity situations of Section 3.2 (six pairs with reality and six delusional worlds with Micro, Mini and Full, none with RDFS, as expected); `closedFor` disagreements on `ex:mainAuthor` among the Wikidata opinion worlds (1, 8 and 15 pairs at 2,500, 5,000 and 10,000 with RDFS and Micro, all with different values); more Wikidata pairs with Mini (8 at 2,500) than with Full (2), for the same reason as F14 and F19; one pair with reality and one delusional world for case F23 at 5,000 and 10,000 with RDFS and Micro, because that T1 case uses an alias under the closed predicate `ex:mainAuthor`. None of these is a seeded outcome found without reason; all have a known source.
8. **Stability.** In the fourth measure, three repetitions gave identical outcomes for every case, engine and size and identical sets of disagreeing pairs: the order-dependence of `closedFor` did not show up between repetitions of the same whole dataset, which does not mean it does not exist (it does show up between slice and whole dataset).
9. **F78.** The standalone Jena emulation missed this T4 clash; DEC 1.0 finds it on the slices with Mini and Full. The reason was not investigated.

## 8. Analysis of the results and of the improvements obtained

**Correctness.** Across all groups, engines, configurations and sizes, DEC 1.0 never reports an expected-negative outcome: no disagreement, delusional world or inference that the expected truth did not predict. Where all the needed controls are present (configuration C), with the corrected dataset and one load per closed predicate, RDFS and OWL Micro agree on 80 of 80 cases at 10,000; OWL Mini agrees on 78 of 80 and OWL Full on 76 of 80, and every miss is one of two known causes: the order-dependence of `closedFor` (F08, F68) and the Jena Full treatment of functional properties on literals (F14, F19). T1 permeation behaves as the DEC permeation rules require: inferences of epistemic worlds reach reality, those of doxastic worlds do not. Configurations A and B find exactly what their controls allow: A all T1 cases, B in addition all T2 cases except those affected by the order effect. The tiers are respected (RDFS ⊂ Micro ⊂ Mini ⊂ Full), with the single exception of F14 and F19, which is Jena's.

**Hardware.** Group 2 shows that the limit of DEC 1.0 is not the machine. Giving the JVMs more memory and running independent trials in parallel shortens the *total* duration of a campaign, but not the duration of a single trial: no configuration C with Mini or Full finishes within 300 s on any whole dataset, and Micro C at 10,000 does not either. The cost of the pairwise check grows with the square of the number of worlds and is paid inside one process.

**Dataset.** Group 3 removes that cost without touching the reasoner. With configuration C, the wall clock at 10,000 triples falls from 8.7 s to 2.7 s with RDFS, from 275 s to 7.7 s with Micro (about 36 times), and from more than ten minutes to 69.0 s with Mini and 77.6 s with Full; at 2,500 Mini and Full fall from 367 s and 418 s to 15.6 s and 16.7 s. The sum of the load times of all slices (the equivalent sequential time) is itself well below the whole-dataset time for Micro, Mini and Full in C (31.6 s, 160 s and 188 s at 10,000), which shows that most of the gain comes from cutting the pairs, not from parallelism; the 8 processes then divide the waiting time by about 2 to 4. For RDFS and Micro in A and B, where the whole dataset already loads in well under a second, slicing costs more summed time (for instance 15.7 s against 0.4 s for Micro A at 10,000) because each of the 367 slices pays its own setup; the wall clock stays between 1.5 s and 5.6 s. Memory per process stays at or below 2,030 MB, against 5.5-6.3 GB at the heap limit in group 1. Reducing the shared world to the module of each slice changes no outcome (0 differences over 140 cases per engine) and saves 0-22% of the load time in configuration A.

**What slicing costs.** Slicing is exact for the comparisons that DEC 1.0 performs correctly: slices and whole datasets agree on every case except those that depend on the order of the worlds in `closedFor`, which a different set of worlds in a slice can reverse. The slicing is done by hand, with rules (`build/slice_1_0.py`) that are specific to this dataset (works as the unit of the components) and that must be redone whenever the data change.

## 9. Conclusions and future work

DEC 1.0 is correct on this benchmark and, with hand slicing, usable on datasets of 10,000 triples with every Jena engine, including the complete pairwise consistency check. We recall that the public implementation (DEC 1.0 in `fvitali/dec-reasoner` and its public deployment) contains none of the optimisations measured here: its architecture, which evaluates all worlds in one pass and checks all pairs at load time with declarations kept per dataset, does not allow them, and the gains were obtained by preparing the data and configuring the infrastructure outside the reasoner. Future work:

- **The 20,000-triple size.** The expected-truth file already has an empty `in_20000` column, and the plan is 40 cases per type (160 cases). It was not built nor measured. The first query on whole datasets stays at 0.02-0.04 s, so the limit at 20,000 is the load, and the measurements above suggest that only the sliced configuration can be expected to complete with Mini and Full.
- **The two `closedFor` defects.** Storing the `closedFor` declarations so that several closed predicates per subject coexist would remove the need for one load per predicate; removing the `break` (and making the comparison independent of the order of the worlds) would make the T2 outcomes of F08 and F68 identical on slices and whole datasets. The always-true condition of the comparison by subject should be corrected at the same time.
- **Automatic slicing.** The connected components of works, the module of the shared world and the choice of the slices that need controls are computed outside the reasoner by a script tuned to this dataset. Doing this inside the reasoner, from the dependencies between worlds rather than from a domain-specific notion of work, would make the gain available without manual preparation. Pre-compiling the shared schema once (schema binding) instead of re-deriving it for every world and every pair is the natural complement.
- A later version of the reasoner, DEC 2.0, is under development; it is outside the scope of this evaluation.

## 10. Reproducibility

This document and its reproducibility package are published together in the `evaluation/` folder of the `fvitali/dec-reasoner` repository: [README.md](README.md) (how to run), [data/](data/) (datasets, provenance files, expected truth, saved Wikidata answers, Fuseki configurations, raw results), [queries/](queries/) (SELECT and ASK queries) and [scripts/](scripts/) (construction, slicing and measurement scripts). The script and file names below are those of the package; paths such as `build/…` and `measure/…` refer to their place in the development tree (`reasoner/src/test/resources/bench/v1/`), from which the package is taken, and the package README gives their location in [scripts/](scripts/) and [data/](data/). The DEC 1.0 jar is built from `DEC/dec-graphs` (source dated September 2025, jar of 6 October 2025) and used read-only; `start-1.0.sh` and `classpath-1.0.txt` start it with the Jena 4.8.0 jars of the local Maven repository.

**Dataset.**

- `wikidata/raw/`: saved Wikidata queries and answers; `build/wdq.sh` re-runs a query, `build/wd_select.py` chooses the works and writes the detail queries.
- `build/build_wd10k.py <output folder> 2500` (then `5000`, `10000`): reads only the saved answers and writes `renaissance-wd-<size>.trig` and `.provenance.tsv`; it imports the catalogue of seeded cases `build/seed_e06t005f.py`; the 10000 run also writes `expected-e06-t005f.tsv`. The `build/` folder is ignored by git by default (`seed_e06t005f.py` must be added explicitly).
- `config-check-owl.ttl`, `config-check-rdfs.ttl`, `config-closedfor.ttl`, `config-nocheck.ttl`: Fuseki configurations; the engine is `dec:baseReasoner`.

**Slices.**

- `measure/Conv.java` converts a `.trig` into N-Quads; `python3 -I build/slice_1_0.py <dataset.nq> <output folder> [--closed-subject p1,p2] [--closed-object q1]` writes one `f<NNNN>.trig` per slice, the control declarations, `manifest.json` and `report.txt` (rules in the script header). Output in `generated/slices/<size>/` (not versioned).

**Measure.**

- `sh measure/run-t005p.sh`: the complete final measurement (sizes 2,500, 5,000, 10,000; four engines; configurations A, B, C; cap 300 s), as one autonomous program with no human or model intervention; it consolidates group 1 from `measure/results-t005j/` and `measure/results-t005m/`, runs group 2 and then group 3 (never together), handles caps and failures, and writes the raw results and `measure/results-t005p/tabelle.md`. Options: `--dry` (one slice, 2,500, RDFS, A), `--estimate` (prints RAM, Xmx, processes and estimated duration). `python3 -I measure/t005p.py report` regenerates the tables from the raw files. Supporting code: `measure/SlicesP.java` (slices loaded in-process, one `DecDataset` per slice and per load), `measure/SysInfo.java` (RAM and cores), `measure/dec1.py` (server handling).
- Earlier rounds used in group 1: `measure/run-t005j.py`/`run-t005j.sh`/`report-t005j.py` (fourth measure) and `measure/run-t005m.py`/`run-t005m-slices.py`/`Slices.java`/`report-t005m.py` (fifth measure). The step-by-step log of all rounds (in Italian) is kept in the development repository.
- Java: `JAVA_HOME` defaults to Temurin 24 in `run-t005p.sh`; Java 11 or later is required by DEC 1.0.

**Limits.** One repetition for groups 2 and 3 and for the fifth measure (three for the fourth); a machine with other processes running; group 1 mixes two rounds with different caps; the sliced results depend on hand-written slicing rules.

## References

All the works below are cited in the text (Section 6).

### Cited

- Peter Christen. A Survey of Indexing Techniques for Scalable Record Linkage and Deduplication. *IEEE TKDE* 24(9):1537–1555, 2012. [doi:10.1109/TKDE.2011.127](https://doi.org/10.1109/TKDE.2011.127)
- George Papadakis, Dimitrios Skoutas, Emmanouil Thanos, Themis Palpanas. Blocking and Filtering Techniques for Entity Resolution: A Survey. *ACM Computing Surveys* 53(2), Article 31, 2020. [doi:10.1145/3377455](https://doi.org/10.1145/3377455)
- Vladimir Lifschitz, Hudson Turner. Splitting a Logic Program. *ICLP 1994*, MIT Press, pp. 23–37.
- Bernardo Cuenca Grau, Ian Horrocks, Yevgeny Kazakov, Ulrike Sattler. Modular Reuse of Ontologies: Theory and Practice. *JAIR* 31:273–318, 2008. [doi:10.1613/jair.2375](https://doi.org/10.1613/jair.2375)
- Jesse Weaver, James A. Hendler. Parallel Materialization of the Finite RDFS Closure for Hundreds of Millions of Triples. *ISWC 2009*, LNCS 5823, pp. 682–697. [doi:10.1007/978-3-642-04930-9_43](https://doi.org/10.1007/978-3-642-04930-9_43)
- Jacopo Urbani, Spyros Kotoulas, Jason Maassen, Frank van Harmelen, Henri Bal. WebPIE: A Web-scale Parallel Inference Engine using MapReduce. *Journal of Web Semantics* 10:59–75, 2012. [doi:10.1016/j.websem.2011.05.004](https://doi.org/10.1016/j.websem.2011.05.004)
- Heiner Stuckenschmidt, Michel Klein. Structure-Based Partitioning of Large Concept Hierarchies. *ISWC 2004*, LNCS 3298, pp. 289–303. [doi:10.1007/978-3-540-30475-3_21](https://doi.org/10.1007/978-3-540-30475-3_21)
- Ramakrishna Soma, Viktor K. Prasanna. Parallel Inferencing for OWL Knowledge Bases. *ICPP 2008*, IEEE, pp. 75–82. [doi:10.1109/ICPP.2008.64](https://doi.org/10.1109/ICPP.2008.64)
- Chiara Ghidini, Fausto Giunchiglia. Local Models Semantics, or Contextual Reasoning = Locality + Compatibility. *Artificial Intelligence* 127(2):221–259, 2001. [doi:10.1016/S0004-3702(01)00064-9](https://doi.org/10.1016/S0004-3702(01)00064-9)
- Luciano Serafini, Martin Homola. Contextualized Knowledge Repositories for the Semantic Web. *Journal of Web Semantics* 12–13:64–87, 2012. [doi:10.1016/j.websem.2011.12.003](https://doi.org/10.1016/j.websem.2011.12.003)
- Mark Weiser. Program Slicing. *IEEE TSE* SE-10(4):352–357, 1984. [doi:10.1109/TSE.1984.5010248](https://doi.org/10.1109/TSE.1984.5010248) (Earlier version: *ICSE 1981*, pp. 439–449.)
