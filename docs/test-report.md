# DEC Reasoner 2.0: Test Report

Date: 20 December 2026

Author: The DEC authors

## Contents

1. Abstract
2. Introduction
3. The datasets
4. The test campaigns
5. Boundary conditions
6. Detailed results (6.1 to 6.5)
7. Analysis and discussion
8. Conclusions

Data and scripts (a note after Section 8)

## 1. Abstract

DEC (Doxastic, Epistemic, Conjectural) keeps beliefs, knowledge and hypotheses in one RDF dataset. This report tests DEC 2.0, a reasoner built on Apache Jena, on Renaissance paintings from Wikidata, with seeded cases whose answers were fixed before each run. Five campaigns were run, each asking a question left open by the earlier ones. In every completed run the 2.0 gave the expected answer, except two cases that OWL Full misses through a Jena limit, as DEC 1.0 does. For OWL Mini in mode C at 10,000 triples, the time fell from over 600 s in the naive DEC 1.0 run, to 69 s with hand slices, to 21.6 s in the 2.0 comparison grid, and to 9.75 s on the campaign build without the nested overlay (Table 7-1). With times as measured, the 2.0 is faster in all 36 shared cells in parallel and in 28 sequentially; crediting DEC 1.0 with one load in mode C leaves 26 sequential cells faster, and mode B is not computed this way. Automatic slicing gives the largest gains where pairs of worlds are checked. Nested worlds are judged correctly, and their cost grows with conjectures and width. Times vary with build and load, so only large differences are reliable, and nested OWL Full has no stable time. The main limit is the comparison: DEC 1.0 ran on hand slices and another Jena version, and was not compared in memory or on the new features.

## 2. Introduction

DEC (Doxastic, Epistemic, Conjectural) keeps in one RDF dataset statements that are not all asserted as true. Each set of statements held by a person, a source or a hypothesis is a *world*, declared by a cognitive predicate such as `:believes`. The predicate fixes the category. A *verbatim* world reports statements and neither receives nor gives. A *doxastic* world (a belief) receives shared content and gives nothing back. An *epistemic* world (knowledge, accepted evidence) reasons inside itself, and its consequences become part of *reality*. A *conjectural* world (a hypothesis) also receives reality, but its conclusions stay inside it. A *shared* world is common content, such as an ontology, that every non-verbatim world treats as if written in its own context. Reality is the default graph together with the contributions of the epistemic worlds.

A world cited inside another becomes a *counterpart*, an independent copy reached only through cognitive predicates. A citation chain may return to a world already in it (*circularity*), and the second occurrence is shown but not evaluated.

The reasoner implements DEC over Apache Jena and Fuseki. Inside each world it calls a Jena base reasoner: an RDFS rule engine, or one of three OWL profiles of increasing expressiveness, OWL Micro, Mini and Full. `dec:closedFor` declares that a predicate takes one value per subject, so that worlds giving different values disagree. `dec:checkInconsistencies` merges pairs of worlds and asks the base reasoner whether the merge is inconsistent. Mode A is inference only, mode B adds the closed predicates, mode C adds the OWL checks.

DEC 1.0 treated every named graph as a world, kept declarations global to the dataset, and had one level of reality. DEC 2.0 keeps the vocabulary and adds nested worlds, counterparts, circularity, and automatic slicing: cutting a dataset into pieces that no rule can link, closing each with Jena, and joining the results. DEC 1.0 required this cut by hand, before loading.

The natural field of DEC is digital humanities. A catalogue of artworks records attributions, dates, commissions and holders. Scholars disagree about some of these values and not others: the inventory number of a painting is seldom contested, its author or date often are. Disagreement concerns values, rarely what a predicate means or whether two identifiers denote the same object. Cultural-heritage data are therefore largely shared, with one ontology and one set of individuals for every source. The exceptions are declared where they occur: identity situations written with `owl:sameAs` and `owl:differentFrom`, and axioms inside some seeded worlds (Section 3). This is the condition DEC is built for, and the paintings dataset follows it.

The tests were run in five campaigns. Their numbers follow the order of this report, which is not the order in which they ran: Campaign 5 and the first part of Campaign 4 ran before Campaign 3.

**Campaign 1 (DEC 1.0).** The naive test ran DEC 1.0 as distributed, one whole dataset per trial, in modes A, B and C. With OWL Mini and Full, mode C at 2,500 triples took six to seven minutes, and at 10,000 it did not finish within ten. Memory and parallel trials shortened a campaign, not a trial. Cutting the data by hand and loading slices in eight processes brought mode C at 10,000 to 69 s with Mini and 78 s with Full, and the results were correct: 80 of 80 seeded cases with RDFS and Micro, 78 with Mini, 76 with Full. The gain came from preparing data outside the reasoner, so the next question was whether the reasoner can cut automatically and match a hand cut.

**Campaign 2 (2.0a).** DEC 2.0 was measured on the same paintings, with automatic slicing, OWL Full corrections and a copy of one Jena class whose visit order depended on object identity hashes. The comparison covered 36 cells (four engines, three modes, three sizes) against DEC 1.0 with hand slices, sequential in one JVM and parallel in eight processes. It was closed when the copy of one Jena class was in place. Sequentially DEC 2.0 was faster in 28 cells, equal in 5 and slower in 3, all Full in mode A; in parallel it was faster in all 36. The comparison did not test the new features, which DEC 1.0 cannot express.

**Campaign 5 (2.0d).** The question was whether RDFS with SHACL shapes and `owl:sameAs` could replace OWL on these data. In mode C it found all compatible seeded cases (13 of 13, 25 of 25, 51 of 51), but against the DEC 1.0 RDFS hand-sliced run it was WORSE, by the report's threshold, in six of nine sequential cells (Section 6.5.3), because the shapes cost more than the rules they replace.

**Campaign 4, first part (4a).** The question was whether the time follows worlds or triples. Inert triples added to reality cost little up to +5,000 triples and 154% more at +125,000. Ten identical copies of the worlds added about 14%. Similar worlds with the same number of added triples raised the time from 13.5 s to 28.9, 103 and 313 s; inert triples of the same number stayed at 13 to 14 s. The number of worlds drove the cost.

**Campaign 3 (2.0b).** DEC 1.0 had no test for nesting, negation or circularity. An overlay of 80 nested cases with known answers was written, with 46 supplementary cases for categories the first set covered poorly. The first run exposed errors in the new code, among them negation ignored at inner levels and an explosion of counterparts; these were fixed before the campaign run (521 trials), in which the nested cases were judged correct in every completed cell. OWL Full in mode C at 10,000 with the overlay did not finish within the cap, and was measured again with the same build (Section 5).

**Campaign 4 (4b).** The scale question was asked on synthetic data: how time and memory grow from 2,000 to about one million triples of a catalogue with controversies. Only RDFS with SHACL shapes was measured at the largest size. At about 1,000,000 triples the first query took 9.38 s in an earlier code state, and all expected disagreements were found. Nested worlds at that size remain open.

Each campaign answers a question left by the previous one: whether the 2.0 matches the hand-sliced 1.0, whether the new features are correct, what they cost, whether the cost follows data or worlds, and how the system scales.

## 3. The datasets

### 3.1 The base dataset

The base data are Renaissance paintings (inception 1400 to 1599) extracted from Wikidata. The selection takes items that are instances of painting, dated in that range and attributed to a list of Renaissance painters. Batched queries then collect every statement with its rank, qualifiers, sources, dates and collections; the saved answers are part of the reproducibility package. The base is not synthetic.

The rules that turn Wikidata into worlds were fixed before the tests. A property with a single value and no uncertainty qualifier is a fact of reality. A property with two or more values, or whose single value is deprecated or qualified by a sourcing circumstance or a nature-of-statement qualifier, is a disputed value: each value is placed in a doxastic world believed by the source that states it. The ontology and the undisputed facts form one shared world, `ex:S_Shared`, which contains the OWL schema.

The three sizes are nested: the 2,500-triple, 5,000-triple and 10,000-triple files are prefixes of the same ordered set of works, not random samples. A file named for 1,250 triples, which in fact has 1,636, exists for quick checks and is not used for conclusions. Table 3-1 gives the composition after the synthetic additions described below.

**Table 3-1. Composition of the paintings files, by size (base and synthetic additions).**

| Item | 2,500 | 5,000 | 10,000 |
|---|---:|---:|---:|
| Paintings from Wikidata | 63 | 159 | 388 |
| of which with a disputed value in Wikidata | 7 | 17 | 40 |
| Identity situations (synthetic) | 6 | 6 | 6 |
| Seeded cases (synthetic) | 20 | 40 | 80 |
| Paintings with a dispute: Wikidata disputed, plus seeded cases of types T2–T4 | 21 (33.3%) | 46 (28.9%) | 99 (25.5%) |
| Named graphs, shared world included | 52 | 97 | 184 |
| Triples in the file | 2,840 | 5,722 | 11,457 |


The disputed share in Wikidata is about 10 to 11% of the paintings. With the seeded cases of types T2 to T4 (Table 3-2) it rises to 25 to 33%, which is why dispute density is higher at the smaller sizes.

*Triple counts.* Every triple count in this report is one of two kinds, and the tables say which. The **file count** is the number of triples in the data file, as in Tables 3-1, 3-4 and 3-6. The **run count** is the file count plus the triples the run adds: four control declarations for the paintings runs of Campaign 4 (Section 6.4.1), and 26 for the catalogue runs of Section 6.4.2 (10,108 for 10,082, and 1,001,044 for 1,001,018).

### 3.2 Identity situations

Six disputed paintings per size receive a duplicate item, declared `owl:sameAs` the painting in reality and `owl:differentFrom` it in a new opinion world: 90 synthetic triples per size. Under every OWL engine the six opinion worlds are delusional by construction; under RDFS none is. They serve as a background control.

### 3.3 Seeded cases

The seeded cases are 80 synthetic cases with known answers, F01 to F80, nested like the files: F01 to F20 at every size, F21 to F40 from 5,000 triples, F41 to F80 at 10,000. Each sits on its own painting, with plausible persons, and carries no other world, so no case can change another. The expected outcome of each case for each engine was written from the level of its construct, before any run, and frozen in a file. An independent emulation with Jena agreed on 316 of 320 cells at 10,000; the expectation was left as written and the disagreements are reported as findings.

The four seeded types are T1 to T4, as in the DEC 1.0 evaluation. They are types of cases, not phases of the final campaign. Each case sits at the weakest engine that detects it; the engine tiers RDFS, Micro, Mini and Full are included in one another.

**Table 3-2. Seeded types, modes judged and placement by engine.**

| Type | What it tests | Modes judged | Per block of 20 (RDFS / Micro / Mini / Full) | At 10,000 (RDFS / Micro / Mini / Full) |
|---|---|---|---|---|
| T1 | inference isolated in a world or permeated into reality | A, B, C | 1 / 1 / 1 / 2 | 4 / 4 / 4 / 8 |
| T2 | disagreement from `dec:closedFor` | B, C | 1 / 1 / 1 / 2 | 4 / 4 / 4 / 8 |
| T3 | disagreement from OWL incoherence, found by merging two worlds | C | 0 / 2 / 2 / 1 | 0 / 8 / 8 / 4 |
| T4 | delusional world | C | 0 / 2 / 2 / 1 | 0 / 8 / 8 / 4 |


Two examples show the design. An epistemic world stating that Neri di Bicci painted *Saint Euphemia* must give reality the inverse attribution from OWL Micro upwards. Two worlds dating *The Ages and Death* to 1509 and 1511 under a functional property must disagree: Jena's Mini rules detect the clash, and its Full rules do not, since Full validates a functional property on literal values only when it is declared a datatype property.

Two known misses are recorded. OWL Full in mode C misses one T3 case (F14) and one T4 case (F19) in every finished run; DEC 1.0 misses the same two, and the cause is in Jena. DEC 1.0 also misses F08 and F68 in T2, because its `closedFor` check depends on the order of the worlds.

### 3.4 Nested overlay and fixtures

For the nesting campaign an overlay of cases is added to the paintings files, each case with its own painting, people and worlds. AN (nesting, 60 cases at 10,000 triples) has belief chains two, three and five levels deep, and disagreements between sibling worlds. NE (negation, 15 cases) has direct denial in eight and denial through nesting in seven. CI (circularity, 5 cases) has worlds that cite each other. The overlay holds 21 cases at 2,500 triples, 41 at 5,000 and 80 at 10,000, and adds 431, 894 and 1,750 triples. Expected answers were written before the runs and checked without the reasoner; a judge compares every observable.

A supplementary overlay of 46 cases (424 observables per engine and mode) covers categories the first set covered poorly: stance combinations never tried, permeation in a matrix of markers, counterparts and isolation, disagreements between conjectural siblings, and negation nested to depth four. It was run at every size in modes A and B, and in mode C at 2,500 and 5,000 triples, where OWL Full did not finish. It was not run in mode C at 10,000 triples, because a conjectural world receives the citations of reality and so repeats the base graphs, and the cost exceeds the cap.

For depth and width the campaign uses generated fixtures on the 5,000-triple base, with OWL Mini. Depth is a chain of worlds; width is a tree of depth three, with a number of references per world. Each world carries six triples of local content, one attribution and one restriction axiom, and the inference required is the same for every world. Two stances are used, doxastic and conjectural, and two variants: identical local content (`eq`) and a distinct marker per world (`dist`). Structural occurrences follow d(d+1)/2 for depth d and m + 2m² + 3m³ for m references per world. Two counts of occurrences appear in this report, and they are not the same: the **structural occurrences** are this design count of a fixture (Table 3-3), and the **generated occurrences** are the count the reasoner reports during a run (Section 6.3.4). They are not expected to match, because the generated count includes the citations of reality that a conjectural world receives.

**Table 3-3. Depth and width fixtures on the 5,000-triple base.**

| Series | Parameter values | Structural occurrences |
|---|---|---|
| Depth (chain of worlds) | 1, 2, 3, 5, 8 | 1, 3, 6, 15, 36 |
| Width (depth 3) | 1, 2, 4, 8 references per world | 6, 34, 228, 1,672 |


### 3.5 Variants with inert triples, added worlds and SHACL

The **inert** variant adds triples to reality that no world, axiom or blank node touches: fresh painting names and predicates already in the base, except those that carry axioms. A date is written with `rdfs:comment`, the one predicate not in the base; it yields three inferred triples in total. A new painting carries no `rdf:type ex:Painting`, because the schema makes Painting disjoint from Sculpture; with the type, each new painting would infer two triples. The **added-worlds** variants contain either identical copies of every world, two, five and ten times over, with a new name, or similar worlds: new worlds that keep the shape and predicates of an existing one but change individuals and values. A third set has inert triples equal in number to the similar worlds, which separates triples from worlds.

**Table 3-4. Inert and added-world variants on the 5,000-triple base (5,722 triples, 97 named graphs).**

| Variant | Triples added | Triples in total (computed) | Named graphs |
|---|---:|---:|---:|
| Inert, +5k / +25k / +125k | 5,000 / 25,000 / 125,000 | 10,722 / 30,722 / 130,722 | 97 |
| Inert, equal to similar worlds (x2 / x5 / x10) | 686 / 2,744 / 6,174 | 6,408 / 8,466 / 11,896 | 97 |
| Similar worlds (x2 / x5 / x10) | 686 / 2,744 / 6,174 | 6,408 / 8,466 / 11,896 | 186 / 453 / 898 |
| Identical copies (x2 / x5 / x10) | 769 / 3,076 / 6,921 | 6,491 / 8,798 / 12,643 | 193 / 481 / 961 |

The totals are the files: the base of 5,722 triples plus the added triples. The runs of Campaign 4 add four control declarations to the base, so their totals are four higher (Section 6.4). Identical copies keep the base's worlds and add copies with new names, so the named graphs are 97 plus the copies.


The **SHACL variant** replaces the OWL axioms of each paintings file by SHACL shapes and plain triples, for RDFS. Identities are assumed unique unless declared `owl:sameAs`; the schema's `owl:differentFrom` are removed, and those in the opinions kept; no identity is derived from functional properties; triples that RDFS would not derive, such as those from `owl:inverseOf`, are written by hand. The variant was not used for measurements.

**Table 3-5. SHACL variant, triples in and out.**

| Size | Triples in | Removed | Added by hand (of which sameAs) | Shapes (shapes / triples) | Triples out |
|---|---:|---:|---:|---:|---:|
| 1,250 | 1,636 | 34 | 20 (7) | 5 / 28 | 1,650 |
| 2,500 | 2,840 | 87 | 32 (9) | 16 / 79 | 2,864 |
| 5,000 | 5,722 | 201 | 63 (9) | 34 / 169 | 5,753 |
| 10,000 | 11,457 | 419 | 544 (13) | 70 / 345 | 11,927 |


### 3.6 The synthetic catalogue

The catalogue is the only fully synthetic dataset, generated by a deterministic script with about N/31 works, each with 30 statements in reality. Authors, museums, subjects, scholars and commissioners come from shared pools with a Zipf distribution. Ten per cent of the works are controversial. In each, one of five properties (`mainAuthor`, `creationYear`, `mainSubject`, `holder`, `commissionedBy`) has two to five candidate values, with probabilities 75, 15, 7 and 3% (mean 2.38 at one million triples). At that size the contested property is `mainAuthor` in 45% of the controversies, `creationYear` in 24%, and the other three in about 10% each. Each candidate is a world holding one triple, cited with `ex:believes` (`credenze` files) or, for half of the controversies, `ex:supposes` (`misto` files). The `-neg` files add nested negation, report, dependency and replica worlds. The shared schema has no `owl:differentFrom`, so disagreement comes from `closedFor` or SHACL, not from OWL. Only mode S (Section 6.4.2) was measured at one million triples.

**Table 3-6. Synthetic catalogue, by size.**

| Target triples | Works | Controversial works | Named graphs, shared included | Triples, `misto` | Triples, `misto-neg` |
|---|---:|---:|---:|---:|---:|
| 2,000 | 64 | 6 | 15 | 2,148 | 2,177 |
| 5,000 | 161 | 16 | 39 | 5,126 | 5,155 |
| 10,000 | 322 | 32 | 80 | 10,082 | 10,111 |
| 30,000 | 967 | 97 | 237 | 30,072 | 30,111 |
| 100,000 | 3,225 | 322 | 775 | 100,138 | 100,246 |
| 300,000 | 9,677 | 968 | 2,289 | 300,294 | 300,612 |
| 1,000,000 | 32,258 | 3,226 | 7,688 | 1,001,018 | 1,002,068 |


### 3.7 Summary

**Table 3-7. All datasets of the report.**

| Dataset | Origin | Triples | Worlds (named graphs) | Campaign | Purpose |
|---|---|---:|---:|---|---|
| Paintings, 2,500 | mixed | 2,840 | 52 | 1, 2, 3, 5 | comparison with DEC 1.0; correctness |
| Paintings, 5,000 | mixed | 5,722 | 97 | 1, 2, 3, 4a, 5 | base of depth, width, optimisations and variants |
| Paintings, 10,000 | mixed | 11,457 | 184 | 1, 2, 3, 5 | comparison; cost of nesting |
| Paintings, 1,250 | mixed | 1,636 | not counted here | none for conclusions | quick checks only |
| Nested overlay (AN, NE, CI) | synthetic | +431 / +894 / +1,750 | 21 / 41 / 80 cases | 3 | correctness and cost of nesting |
| Supplementary overlay | synthetic | not counted here | 46 cases | 3 | categories not covered by the first set |
| Depth and width fixtures | synthetic, on 5,000 | per fixture | 1 to 8 levels, 1 to 8 references | 3 | scaling with depth and width |
| Inert triples, +5k to +125k | synthetic addition | 10,722 to 130,722 | 97 | 4a | triples against worlds |
| Added worlds (identical, similar) | synthetic addition | 6,408 to 11,896 | 97 to 898 | 4a | triples against worlds |
| SHACL variant | derived from the paintings | 1,636 to 11,457 in; 11,927 out at 10,000 | as the base | 5 | RDFS with SHACL against OWL |
| Catalogue, 2,000 to 1,000,000 | synthetic | 2,148 to 1,001,018 | 15 to 7,688 | 4b | scale |
| Seeded cases F01 to F80 | synthetic, inside the paintings | included above | 80 cases | 1, 2, 3 (regression) | correctness |

The seeded types T1 to T4 always mean the types of Table 3-2. The phases of the campaign run are named by their content and carry no such label.

## 4. The test campaigns

The five campaigns each asked what the earlier ones left open. All runs used one machine: a MacBook Pro M4 Pro, 14 cores, 24 GiB, Java 24.

Some runs are named rather than dated, and each name refers to one build, run or series wherever it appears. For Campaign 1, the *fourth measure* (median of three, for the mode C cells marked ‡) and the *fifth measure* (whole datasets with cap 120 s, one repetition, and the sequential run of hand slices in one process) and the *final 1.0 run* (groups 2 and 3: more memory and twelve trials at once, and hand slices on eight processes; cap 300 s). For the 2.0: the *first 2.0 measure* (whole datasets, no slicing); the *ablation run* (switchable optimisations, one process per cell); the *first grid run* and the *second grid run* (the first two runs of the comparison grid); the *witness-refusal build*, the *certified-union build*, the *extended-confirmation build*, the *Generator copy build* (the builds that followed one another, each named by its change), and the *reduced-identities build* (the build that precedes the Generator copy build, so measured without its copy); the *comparison grid* (the 36 cells of Section 6.2, made of the grid runs and, for OWL Full, the Generator copy build); the *campaign build* (build 2.0.86, frozen before the campaign run), with its *campaign build repeat*; the *campaign run* (the 521 runs of Campaign 3); the *corrected build* (a later build that contains the three corrections of Section 6.3.7); the *inert-and-copy code* and the *similar-worlds code* (the code of the runs of Section 6.4.1); and the *follow-up measurement*, the re-runs made after the campaign run, whose individual parts carry the names *reduced-identities repeat*, *completeness repeat* and *check alone*.

### 4.1 Campaign 1 (DEC 1.0)

- **Question.** Is DEC 1.0 correct on this dataset, and what does correctness cost?
- **Changes.** None: the first campaign. The fourth measure added 80 seeded cases, with expected outcomes fixed before any run; the fifth measure added the sequential run of hand slices in one process, and the final 1.0 run added groups 2 and 3, with hand slices on eight processes.
- **Data.** Renaissance paintings from Wikidata: 63, 159 and 388 paintings, with 2,840, 5,722 and 11,457 triples at sizes 2,500, 5,000 and 10,000; 20, 40 and 80 seeded cases.
- **Configurations.** Four engines in modes A, B and C: *naive* (whole datasets, one process at a time, 6 GiB); *better infrastructure* (more memory, twelve trials at once); *optimised dataset* (hand slices with a shared-world module, eight processes of 2 GiB). The 1.0 keeps one `closedFor` declaration per subject, so modes B and C need extra loads.
- **Trials.** Naive: one run per cell (cap 120 s); unfinished mode C cells come from the fourth measure (median of three, cap 600 s). Other groups: one run per cell (cap 300 s; sequential slices 120 s).
- **What it led to.** The naive cost lay in the pairwise consistency check. Hand slicing exposed two defects of the closed-world control: one declaration per subject, and an order dependence. Its sequential run is Campaign 2's 1.0 reference.

### 4.2 Campaign 2 (2.0a)

- **Question.** How much faster is the 2.0 on the same data, with automatic slicing?
- **Changes.** Rewritten first; about sixty changes followed, up to the Generator copy build. Table 4.2-1 lists them in chronological order.
- **Data.** Campaign 1's paintings files and their 80 seeded cases.
- **Configurations.** 36 cells: four engines, modes A, B and C, three sizes, two strategies. *Sequential*: one thread, pieces of at most 150 statements, against the 1.0 hand slices in one process. *Parallel*: eight processors, default slicing, against the 1.0 in eight processes. Completeness: 48 comparisons.
- **Trials.** Medians for cells under five seconds. The first grid run has 165 timed cells; the second grid run and the runs up to the Generator copy build have 704 rows, 390 repeats.
- **What it led to.** The 36-cell comparison of Section 6.2. Non-Full cells predate the Generator copy build and were not repeated.

*Automatic and hand slicing.* The 2.0 derives the pieces from the reasoner's rules and the data's links. A rule that cannot be kept in one piece switches the cut off for that world; a cost gate decides whether cutting pays.

*Why cutting is correct.* A cut is exact when no rule takes facts from two pieces at once. Under OWL Full a schema can make the reasoner invent an individual; pieces meeting at one are merged after the run and repeated until none does.

**Table 4.2-1. Changes to the 2.0, in chronological order.**

| No. | Change | What it does | Problem it removes |
|---|---|---|---|
| 1 | Rewrite on the context model | Worlds become occurrences in the contexts citing them. | Lost triples; unnamed worlds merged across contexts. |
| 2 | Reuse of closures | Closures kept while their data do not change. | Rebuilding every closure after each write. |
| 3 | Exact fixed point for OWL | OWL inference repeats until nothing is added. | Answers off the fixed point (Mini A at 10,000: 19.2 s to over 60 s). |
| 4 | Minor changes (grouped) | Four switchable optimisations and smaller ones. | Smaller costs; pre-typing alone moved a 10,000-triple time by over 20%. |
| 5 | Pair cut (PairCut) | Worlds are compared only when a rule links their facts. | Quadratic pair checks (Micro B at 10,000: 44.9 s to 8.5 s). |
| 6 | Automatic slicing from the rules | Worlds are cut into groups that no rule joins. | Hand-written slices, redone when the data change. |
| 7 | Parallel unions | Union validation runs in parallel. | Checks run one after another. |
| 8 | One Jena pass per world | One Jena pass per world; the cut is proved under it. | Cuts valid only with repeated passes. |
| 9 | `closedFor` compares values | Mode B compares closed-predicate values only. | Mode B doing mode C's work (5 to 100 s). |
| 10 | Cost gate | Cutting is kept only when cheaper than validating whole worlds. | Cuts costing more than they save. |
| 11 | Local confirmation on the shared base | Only the differing part is checked. | Rebuilding unions for every pair. |
| 12 | Full: refusal of the cut | No cut when OWL Full may invent individuals. | Wrong answers found by counterexamples. |
| 13 | Certified union for Full | Pieces sharing an invented individual are merged after the run. | Refusal cost on the base dataset (no overlay): over 600 s at 10,000; 206 s after. |
| 14 | Memory of schema closures | Schema closure kept for each piece, by schema. | Same schema closed again for each piece (93 s to 15 s). |
| 15 | Reduced identities | Unread `owl:sameAs` links left out of the schema closure. | Extra work, same answers. |
| 16 | Shared pair verdicts and copies | Pair verdicts and identical shared copies computed once. | Repeated work (86,249 to 9,984 occurrences). |
| 17 | Copy of Jena's `Generator` | Choice points kept in insertion order. | Run-to-run variation (198 million visits); speed, not answers. |



### 4.3 Campaign 3 (2.0b)

- **Question.** Are the 2.0's added features correct, and what do they cost?
- **Changes.** Nesting, counterparts, citation cycles and negations, outside the Campaign 2 grid; build frozen before the campaign run.
- **Data.** Overlays on the paintings files: 21, 41 and 80 new cases at 2,500, 5,000 and 10,000 triples, each with its own worlds. Forty-six supplementary cases cover categories the first set covers poorly (run at every size in modes A and B, and at 2,500 and 5,000 triples in mode C; Section 3.4); the 80 seeded cases are a regression check.
- **Configurations.** Modes A, B and C, in parallel (eight processors, 16 GiB) and sequential (one thread, 6 GiB), a new process per trial. Phases: correctness, nesting cost, depth (1 to 8 worlds), width (1 to 8 references), optimisations, cache reuse, and one long run of OWL Full mode C at 10,000 triples.
- **Trials.** 521 runs: 104 correctness, 180 nesting cost, 120 depth, 72 width, 32 optimisations, 12 cache reuse, one long run. 513 have a time; eight have none (six over the cap, two not repeated). Timed phases: three runs.
- **What it led to.** The long run did not finish: the campaign stopped it at its 1,800 s cap; in the campaign build repeat it ran over 3,600 s. A diagnosis found three faults in the Full nested path; after correcting them, the cell finished in 777 s and 977 s, with all 80 cases correct.

### 4.4 Campaign 4 (2.0c)

- **Question.** As data grow, does time follow triples or worlds?
- **Changes.** Part (a) on the inert-and-copy code and the similar-worlds code, slicing on; part (b) on the later working copy.
- **Data.** (a) The 5,000-size paintings file (5,722 triples, 97 worlds), with inert triples added (5,000, 25,000 and 125,000), world copies (×2, ×5, ×10), and similar or inert data with equal added counts (686, 2,744 and 6,174 triples). (b) A synthetic catalogue of 10,000 to 1,000,000 triples, in series `misto`, `misto-neg` (nested worlds) and `credenze` (beliefs only).
- **Configurations.** (a) OWL Mini, mode C, one process per cell with 12 GiB, cap 30 minutes. (b) Modes A, C and S, one process per cell with 16 GiB; caps of 100 to 400 s by size. Mode C adds `closedFor` and inconsistency checks; mode S is RDFS with SHACL shapes and inconsistency checks, without the sameness rules of the Campaign 5 engine (Section 6.4.2).
- **Trials.** (a) One run per cell; three cells repeated twice to estimate noise. (b) One run per cell; three kept result files.
- **What it led to.** Part (a) showed that, at equal added triples, time follows the number of worlds rather than triples; this led to the copies of worlds, addressed in the shared pair verdicts and copies (Table 4.2-1) and in the later working copy. Part (b) set the target of under 5 s per update step at 1,000,000 triples, with all checks on.

### 4.5 Campaign 5 (2.0d)

- **Question.** Can RDFS with SHACL shapes and `owl:sameAs` replace OWL on this data, for which cases, at what cost?
- **Changes.** The 2.0 gained SHACL shapes and `owl:sameAs` rules; at the start of the campaign a SHACL variant of each dataset was prepared. In the first grid run this engine got its own row in the 1.0 comparison.
- **Data.** The paintings files and their SHACL variants. Of the seeded cases, 13 of 20, 25 of 40 and 51 of 80 are compatible with this engine at 2,500, 5,000 and 10,000 triples.
- **Configurations.** RDFS with SHACL and `owl:sameAs`, modes A, B and C, both strategies; slicing on, and off for some cells.
- **Trials.** Nine cells per strategy, in the Campaign 2 grid; cells under five seconds measured several times.
- **What it led to.** The row stays in Section 6.2: with one thread it costs 1.5 to 2.1 times the 2.0 with RDFS alone in modes A and B, and 5.0 times in mode C at 10,000 triples; parallelism gives no gain (Section 6.5.3). Afterwards, open-world SHACL shortfalls in pair checks were corrected.

### 4.6 Regression suite

At the last regression run the reasoner's automatic suite registered 6,829 tests, with no failures and no errors, and 124 skipped. The 124 skipped tests fall into five groups: 82 check observations that the public interface does not expose; 14 are blocked by design decisions that are still open or were closed after the tests were written; 22 check a base Jena reasoner without the DEC rules, an expected limit of that engine; 5 are disabled or run only in the nightly configuration; and 1 meets a Jena parser limit on RDF 1.2 syntax.

## 5. Boundary conditions

Each condition states what it was, how far it may have distorted the results, in which direction, and what is known. Table 5-1 summarises them.

### 5.1 Hardware and heap

One Apple-silicon machine (14 cores, 24 GiB, Temurin 24) served all campaigns. Heap settings differed. DEC 2.0 used 16 GiB with eight processors in parallel and 6 GiB in sequence. DEC 1.0 used 6 GiB in one process for the naive runs, 2 GiB per JVM in its eight-JVM parallel run, and 6 GiB in one JVM for the sequential slices. For the same slices (RDFS, mode A, 10,000 triples) the sum of load times was 6.2 s over the eight JVMs and 0.88 s in one JVM. The cause is not separated. The parallel reference is therefore probably pessimistic, which favours DEC 2.0 in the parallel comparison; the effect is measured as a ratio.

### 5.2 Machine load

The machine was never idle. The one-minute loads recorded in Section 6 range from 1.5 to 11.1: 1.53 to 3.0 in the final campaign (median 2.8, under a gate of 3.0), a median of 3.6 in the comparison grid, and 4.2 to 11.1 for the scale files. Development logs record higher peaks on some runs (up to 13 on 14 cores); no table uses them. One cell measured under two loads moved by 13%. The net direction is unknown, because DEC 1.0 loads were not recorded for every configuration.

### 5.3 Jena and Fuseki versions

DEC 1.0 ran on Jena 4.8.0, and its naive runs on Fuseki 4.8.0; DEC 2.0 ran on Jena 5.1.0. The versions are not aligned. The difference is declared, not measured: no DEC 1.0 run on Jena 5.1 is recorded. Direction and size are unknown.

### 5.4 Measurement harness, cold and warm

The naive DEC 1.0 runs posted whole datasets to Fuseki, an overhead that is not quantified. The DEC 1.0 wall-clock includes JVM start-up and final queries, which slightly favours DEC 2.0 in parallel; the sequential wall-clock exceeds the load by 1.4 s for RDFS in mode A. Every DEC 2.0 trial is a new JVM with its first evaluation counted. In the sequential DEC 1.0 run one JVM serves all slices, so later slices are warm, by an unknown amount.

### 5.5 DEC 1.0 loads in modes B and C

DEC 1.0 keeps one `closedFor` declaration per load, so mode B needs three loads and mode C four; DEC 2.0 needs one. This inflates DEC 1.0 in B and C. Measured for mode C in the check-alone measurement: crediting DEC 1.0 with one load changes seven of the 36 sequential cells, and the sequential losses rise from three to six. RDFS becomes WORSE at every size. The Micro changes are derived, not measured. No single-load credit is computed for mode B: its DEC 1.0 times are reported as measured, with their repeated loads, so the mode B comparison carries this effect in full.

### 5.6 DEC 1.0 times not re-measured, and mixed rounds

The DEC 1.0 figures come from the fourth measure, the fifth measure and the final 1.0 run. They were not repeated, except for 17 check-only cells, measured in the follow-up measurement. Group 1 mixes two rounds with different caps (the fifth measure, and the fourth measure for the mode C cells marked ‡); groups 2 and 3 are one round, the final 1.0 run, with its own cap. The naive group mixes rounds: some mode C cells use a dataset without a corrected declaration, with the three `closedFor` declarations loaded together, so their correctness counts (RDFS 74 of 80, Micro 68 of 80 at 10,000) are not final. Old whole mode C times and new check-only times are not the same work and cannot be compared directly.

### 5.7 Time caps

DEC 1.0 had caps of 120, 300 and 600 s; DEC 2.0 had caps from 120 to 3,600 s, depending on the run. A cell over its cap is a lower bound, so censoring affects both systems. DEC 1.0 Full mode C at 10,000 in sequence exceeded 120 s and was entered as a lower bound, counting as BETTER; in the follow-up measurement its check alone took 240 s, which is MUCH BETTER. DEC 2.0 Full mode C at 10,000 with the nested overlay did not finish in 3,600 s, against 26.3 s without it.

### 5.8 Jena's visit order and witness nondeterminism

Jena's class `Generator` walks choice points in an order that depends on object identity hashes, which change between runs. On a world of about 12,700 statements this made 198 million visits in some runs, against 5.7 to 11 million with a fixed order. For DEC 2.0 at Full mode C and 10,000 triples, runs without the fix varied from 63 to 232 s, and with it from 43 to 87 s. Medians of three were 45.9 s with the copy and 67.6 s without, in parallel; 113 s and 204 s in sequence. The copy visits in insertion order and is used only by DEC 2.0 . The copy is stated to change speed and not answers; the records examined give no digest comparison with and without the copy across the grid. In OWL Full, witnesses also vary between runs, and one answer changed under a different data order in a sample of 93 Full worlds. For DEC 1.0 the defect is inferred from the code and not measured; it uses Jena 4.8 without the copy, so its times in affected worlds may be higher and more variable.

### 5.9 Variance of the JIT compiler in OWL Full

The diagnosis of the nested Full cell at 10,000 triples found two regimes: nine normal runs took 77 to 83 s, and nine runs with another main class or an extra instrument took 25 to 36 s. The slow regime allocates about 2.4 times more memory and takes about ten times longer for the same validation. It is sticky within a process and is not explained by load, collection or data order. The three base Full mode C runs of the campaign (26.2 to 27.0 s) were all in the fast regime, so a spread of four to ten times within one cell is possible and not shown. The direction is unknown.

### 5.10 DEC 2.0 builds

The comparison grid predates later corrections (the certified union for Full, the reduced identities, the class copy). The campaign used build 2.0.86 from a frozen build. The three corrections of Section 6.3.7 changed the nested Full cell: on the campaign build it did not finish in 3,600 s; on the later build it finished in 777 and 977 s in two runs. The scale runs of part (b) have no recorded build. Each change moved times substantially, so every table must state the build of each cell.

### 5.11 Identification time

DEC 2.0 decides its own slices; the DEC 1.0 hand cut was not timed. The sequential DEC 2.0 run includes identification, which is conservative for DEC 2.0; the parallel run subtracts an estimate, which favours it. For mode C at 10,000 identification took 26 s in one measure and 120 s in another. Leaving it out changes at most one cell's class.

### 5.12 Repetitions and noise

DEC 1.0 was run once per cell in the naive and hand-sliced runs, and as a median of three in some naive cells. DEC 2.0 comparisons used one run per cell. The campaign used three runs for its timed phases and one for the correctness phases and the FULL trial. The spread between repeated runs of one cell is up to 14.5% in the nested campaign (Section 6.3.3), and two to four times for the OWL Full cells of the comparison grid (Table 6.5-5; Section 5.8). A class is reliable only when its margin is larger than the spread of its cell. The classes are also sensitive at their thresholds: the parallel Full mode A cell at 10,000 is BETTER, because the 2.0 is faster by 10.04% of the 1.0 time, just above the 10% threshold (Table 6.2-3).

### 5.13 Known correctness limits

OWL Full in mode C misses one T3 and one T4 case in every finished run, and finds 18 of 20, 38 of 40 and 78 of 80. DEC 1.0 finds 17, 37 and 76 in the same mode, and also misses F08 and F68 because its `closedFor` check depends on the order of the worlds. The "80 of 80" of the diagnosis (Section 6.3.7) refers to the 80 nested cases of the overlay, not to the seeded cases; the seeded cases in the same diagnosis are 78 of 80, with the two Jena misses counted as misses here.

### 5.14 Coverage

The comparison and the campaign use one machine and one dataset family, the paintings, at 2,500 to 10,000 triples. At one million triples only mode S (RDFS with SHACL shapes) was measured. These limits restrict generalisation.

### 5.15 Scale catalogue run conditions

The scale runs have no recorded build and were made under the loads of 5.2. Queries were repeated five times and insertions three times within each run. The scale notes give 10,108 and 1,001,044 triples for the `misto` files, against 10,082 and 1,001,018 in the generated files, so the notes describe an earlier state of the code. The size of the effect of load is unknown.

**Table 5-1. Boundary conditions.**

| Condition | Campaigns affected | Likely direction | Size of the effect |
|---|---|---|---|
| Hardware, JVM heap, cold JVMs in the parallel DEC 1.0 reference (5.1) | 1 | parallel reference pessimistic; favours DEC 2.0 in parallel | measured: sum of loads 6.2 s against 0.88 s (factor about 7), cause not separated |
| Machine load (5.2) | 1 to 5 | inflates all times; net direction unknown | measured: 13% between two loads for one cell; loads in the tables from 1.5 to 11.1 |
| Jena 4.8 against Jena 5.1 (5.3) | 1, 2, 5 | unknown | not measured |
| Fuseki posts in the naive DEC 1.0 run (5.4) | 1 | inflates naive times | unknown |
| JVM start-up and final queries in the DEC 1.0 wall-clock (5.4) | 1, 2 | favours DEC 2.0, in parallel | measured: 1.4 s on RDFS mode A (wall-clock minus load, not split further) |
| Cold and warm evaluation (5.4) | 1, 2 | warm sequential DEC 1.0 favoured | unknown |
| DEC 1.0 loads in modes B and C (5.5) | 1, 2 | inflates DEC 1.0 in B and C; favours DEC 2.0 | measured: sequential losses 3 to 6 of 36; seven cells change class (mode C) |
| DEC 1.0 times not re-measured, mixed rounds (5.6) | 1, 2 | unknown | measured for 17 check-only cells; earlier correctness counts (RDFS 74/80, Micro 68/80) |
| Time caps (5.7) | 1, 2, 3 | censoring in both directions | measured: DEC 1.0 Full C sequential over 120 s, then 240 s; overlay Full C at least 3,600 s against 26.3 s |
| Jena `Generator` visit order and witness count (5.8) | 2, 3 | DEC 1.0 probably slower, not measured | measured in DEC 2.0: 45.9 s against 67.6 s; 113 s against 204 s; 63 to 232 s range without the copy |
| JIT variance in OWL Full (5.9) | 2, 3 | can flatter either system | measured: factor four to ten within one cell; campaign runs in the fast regime |
| DEC 2.0 builds (5.10) | 2, 3, 4b | per table; large | measured: overlay Full C at 10,000 over 3,600 s on the campaign build, 777 and 977 s on the later build; parallel Full C over 600 s before the certified union, 45.9 s with the copy |
| Identification time of slices (5.11) | 2 | conservative for DEC 2.0 if included; favours it if subtracted | measured: 26 s and 120 s in two measures; changes at most one class |
| Repetitions and noise (5.12) | 1 to 5 | unknown | measured: up to 14.5% between runs in the nested campaign; two to four times for OWL Full cells of the comparison grid; class margin of 0.04 percentage points |
| Jena limits in OWL Full, F14 and F19 (5.13); DEC 1.0 `closedFor` order, F08 and F68 | 1, 2, 3 | lowers mode C correctness, more for DEC 1.0 | measured: two misses per finished run; two more for DEC 1.0 |
| One machine, one dataset family, scale only RDFS with SHACL (5.14) | all | limits generalisation | not applicable |
| Run conditions of the scale catalogue (5.15) | 4b | inflates times at high load | measured loads of 4.2 to 11.1; effect unknown |

## 6. Detailed results

Conventions for all tables in Sections 6.1 to 6.5. Times are wall-clock seconds (for the 2.0, parse, load and evaluation). Decimals: two below 10 s, one from 10 to 100 s, none above 100 s. Ratios have two decimals. `>` is a run over its cap; `–` is not measured; `†` is a single value of the first grid run, not repeated. Each table caption gives its statistic.

### 6.1 Campaign 1 (DEC 1.0): three groups

**Question.** Is the 1.0 correct on the seeded cases, and what do its three groups cost in time, memory and number of slices?

**Conditions.** Campaign 1 of Section 4.1, one machine. Groups 1 and 2 run on whole datasets; group 3 on 61, 152 and 367 hand slices at the three sizes. Memory is the largest resident size of a Java process. The 1.0 runs on Jena 4.8.0.

**Correctness.** Table 6.1-1 gives the seeded cases in agreement, per group, engine, mode and size. Table 6.1-2 gives the outcomes by type for group 3 at 10,000 triples. The agreement column counts all 80 seeded cases, including those the engine does not find by construction.

**Table 6.1-1. Seeded cases in agreement, by group (cases in agreement / cases).** Campaign 1, fourth and fifth measures (group 1) and final 1.0 run (groups 2 and 3); DEC 1.0 on Jena 4.8.0; one run per cell. ‡ fourth measure (dataset before the `establishes` correction; median of three). `>` over the cap.

| Engine | Mode | G1 2,500 | G1 5,000 | G1 10,000 | G2 2,500 | G2 5,000 | G2 10,000 | G3 2,500 | G3 5,000 | G3 10,000 |
|---|---|---|---|---|---|---|---|---|---|---|
| RDFS | A | 19/20 | 38/40 | 76/80 | 19/20 | 38/40 | 76/80 | 19/20 | 38/40 | 76/80 |
| RDFS | B | 20/20 | 40/40 | 80/80 | 20/20 | 40/40 | 80/80 | 20/20 | 40/40 | 80/80 |
| RDFS | C | 20/20 | 40/40 | 74/80 ‡ | 20/20 | 40/40 | 80/80 | 20/20 | 40/40 | 80/80 |
| OWL Micro | A | 14/20 | 28/40 | 56/80 | 14/20 | 28/40 | 56/80 | 14/20 | 28/40 | 56/80 |
| OWL Micro | B | 16/20 | 32/40 | 64/80 | 16/20 | 32/40 | 64/80 | 16/20 | 32/40 | 64/80 |
| OWL Micro | C | 20/20 | 40/40 | 68/80 ‡ | 20/20 | 40/40 | >300 | 20/20 | 40/40 | 80/80 |
| OWL Mini | A | 9/20 | 18/40 | 36/80 | 9/20 | 18/40 | 36/80 | 9/20 | 18/40 | 36/80 |
| OWL Mini | B | 12/20 | 24/40 | >120 | 12/20 | 24/40 | 48/80 | 11/20 | 23/40 | 46/80 |
| OWL Mini | C | 16/20 ‡ | >600 | >600 | >300 | >300 | >300 | 19/20 | 39/40 | 78/80 |
| OWL Full | A | 5/20 | 10/40 | >120 | 5/20 | 10/40 | >300 | 5/20 | 10/40 | 20/80 |
| OWL Full | B | 10/20 | 20/40 | >120 | 10/20 | 20/40 | >300 | 9/20 | 19/40 | 38/80 |
| OWL Full | C | 11/20 ‡ | >600 | >600 | >300 | >300 | >300 | 17/20 | 37/40 | 76/80 |


**Table 6.1-2. Outcomes by type, group 3 (hand slices), 10,000 triples: found / expected for the engine and mode.** Campaign 1, final 1.0 run (group 3, optimised dataset); one run per cell. A type the mode cannot find by construction is counted as missed, so this table differs from Section 6.3, which counts such observables as not applicable.

| Engine | Mode | T1 inference | T2 `closedFor` disagreement | T3 OWL disagreement | T4 delusional world | Agreement (of 80) |
|---|---|---|---|---|---|---|
| RDFS | A | 4/4 | 0/4 | – | – | 76 |
| RDFS | B | 4/4 | 4/4 | – | – | 80 |
| RDFS | C | 4/4 | 4/4 | – | – | 80 |
| OWL Micro | A | 8/8 | 0/8 | 0/8 | 0/8 | 56 |
| OWL Micro | B | 8/8 | 8/8 | 0/8 | 0/8 | 64 |
| OWL Micro | C | 8/8 | 8/8 | 8/8 | 8/8 | 80 |
| OWL Mini | A | 12/12 | 0/12 | 0/16 | 0/16 | 36 |
| OWL Mini | B | 12/12 | 10/12 | 0/16 | 0/16 | 46 |
| OWL Mini | C | 12/12 | 10/12 | 16/16 | 16/16 | 78 |
| OWL Full | A | 20/20 | 0/20 | 0/20 | 0/20 | 20 |
| OWL Full | B | 20/20 | 18/20 | 0/20 | 0/20 | 38 |
| OWL Full | C | 20/20 | 18/20 | 19/20 | 19/20 | 76 |


**Times.** Tables 6.1-3, 6.1-4 and 6.1-5 have the same rows and columns, so that the three groups can be read against each other.

**Table 6.1-3. Wall-clock time (s), group 1, naive.** Campaign 1, fifth measure; ‡ fourth measure (median of three). DEC 1.0 on Jena 4.8.0; one run per cell; cap 120 s, or 600 s for the ‡ cells. `>` over the cap.

| Size | Mode | RDFS | OWL Micro | OWL Mini | OWL Full |
|---|---|---|---|---|---|
| 2,500 | A | 1.50 | 1.70 | 2.90 | 4.70 |
| 2,500 | B | 4.50 | 5.00 | 9.20 | 12.7 |
| 2,500 | C | 6.40 | 17.3 | 367 ‡ | 418 ‡ |
| 5,000 | A | 1.60 | 2.00 | 7.20 | 29.1 |
| 5,000 | B | 5.00 | 6.20 | 21.9 | 65.6 |
| 5,000 | C | 8.00 | 64.7 | >600 ‡ | >600 ‡ |
| 10,000 | A | 1.80 | 2.80 | 74.6 | >120 |
| 10,000 | B | 5.60 | 8.40 | >120 | >120 |
| 10,000 | C | 8.70 ‡ | 275 ‡ | >600 ‡ | >600 ‡ |


**Table 6.1-4. Wall-clock time (s), group 2, improved infrastructure.** Campaign 1, final 1.0 run (group 2); DEC 1.0 on Jena 4.8.0; whole datasets, up to twelve trials at once; one run per cell; cap 300 s. `>` over the cap.

| Size | Mode | RDFS | OWL Micro | OWL Mini | OWL Full |
|---|---|---|---|---|---|
| 2,500 | A | 2.30 | 1.90 | 2.90 | 5.20 |
| 2,500 | B | 4.90 | 5.80 | 9.30 | 12.1 |
| 2,500 | C | 7.30 | 19.2 | >300 | >300 |
| 5,000 | A | 1.80 | 2.30 | 7.20 | 31.7 |
| 5,000 | B | 5.60 | 6.60 | 21.8 | 68.9 |
| 5,000 | C | 9.00 | 74.3 | >300 | >300 |
| 10,000 | A | 2.00 | 3.00 | 106 | >300 |
| 10,000 | B | 6.60 | 9.00 | 167 | >300 |
| 10,000 | C | 15.9 | >300 | >300 | >300 |


**Table 6.1-5. Wall-clock time (s), group 3, optimised dataset.** Campaign 1, final 1.0 run (group 3); DEC 1.0 on Jena 4.8.0; hand slices, module of the shared world, controls only where needed, eight Java processes of 2 GiB in parallel; one run per cell; cap 300 s.

| Size | Mode | RDFS | OWL Micro | OWL Mini | OWL Full |
|---|---|---|---|---|---|
| 2,500 | A | 1.50 | 1.90 | 2.60 | 2.50 |
| 2,500 | B | 1.60 | 2.00 | 2.70 | 2.60 |
| 2,500 | C | 1.70 | 2.90 | 15.6 | 16.7 |
| 5,000 | A | 1.90 | 2.60 | 3.60 | 3.60 |
| 5,000 | B | 1.90 | 2.80 | 3.70 | 3.70 |
| 5,000 | C | 2.00 | 4.50 | 21.3 | 29.7 |
| 10,000 | A | 2.40 | 4.10 | 5.40 | 4.90 |
| 10,000 | B | 2.50 | 4.20 | 5.60 | 5.60 |
| 10,000 | C | 2.70 | 7.70 | 69.0 | 77.6 |


**Memory.** Table 6.1-6 gives the largest resident size of a Java process in mode C, for the three groups.

**Table 6.1-6. Largest resident size (MB), mode C.** Campaign 1; DEC 1.0 on Jena 4.8.0. † run interrupted at the cap: the value is the peak reached before the interruption. ‡ fourth measure.

| Group | Engine | 2,500 | 5,000 | 10,000 |
|---|---|---|---|---|
| 1 naive | RDFS | 421 | 796 | 1,374 ‡ |
| 1 naive | OWL Micro | 1,479 | 1,841 | 3,314 ‡ |
| 1 naive | OWL Mini | 5,508 ‡ | 6,291 †‡ | 6,345 †‡ |
| 1 naive | OWL Full | 5,671 ‡ | 5,999 †‡ | 5,765 †‡ |
| 2 infrastructure | RDFS | 359 | 856 | 1,476 |
| 2 infrastructure | OWL Micro | 1,317 | 2,033 | 3,492 † |
| 2 infrastructure | OWL Mini | 7,220 † | 4,498 † | 2,094 † |
| 2 infrastructure | OWL Full | 3,640 † | 2,882 † | 2,878 † |
| 3 optimised | RDFS | 229 | 284 | 293 |
| 3 optimised | OWL Micro | 369 | 588 | 1,030 |
| 3 optimised | OWL Mini | 869 | 1,047 | 1,986 |
| 3 optimised | OWL Full | 876 | 1,116 | 2,030 |


**Slices.** Table 6.1-7 gives the number of hand slices and the size of the shared-world module that each one carries.

**Table 6.1-7. Hand slices and shared-world module, group 3.** Campaign 1, slicing of the final 1.0 run (group 3). Triples; the module is the part of the shared world that the terms of each slice use.

| Size | Slices | Slices with controls | Shared world, whole (sum over slices) | Module (sum over slices) | Module per slice (min–max) |
|---|---|---|---|---|---|
| 2,500 | 61 | 19 | 793 | 494 | 8–10 |
| 5,000 | 152 | 39 | 5,320 | 1,574 | 10–15 |
| 10,000 | 367 | 77 | 25,323 | 7,967 | 21–35 |


**Observations.**
- In mode B, group 3 misses F08 at 2,500 and 5,000 triples (Mini and Full) and F08 and F68 at 10,000 triples (Mini), where group 2 finishes and finds them; the cause is the order effect of `closedFor` (Section 5). No group reports an outcome that was not expected.
- The misses in mode C that are not F08 or F68 are F14 and F19 in OWL Full, a limit of Jena that the 2.0 shares.
- On whole datasets, OWL Mini and Full in mode C take 367 and 418 s at 2,500 triples and do not finish from 5,000 triples; the larger memory of group 2 does not bring them within 300 s.
- Hand slicing brings mode C at 10,000 triples to 69.0 s (Mini) and 77.6 s (Full) of wall-clock time; the slices run eight at a time, and the sum of their load times (160 s and 188 s) is not a sequential run, because the processes overlap.
- Group 2 is sometimes slower than group 1 (OWL Micro C at 5,000 triples: 74.3 s against 64.7 s), because its trials ran together on a machine that was not idle.
- The naive mode C runs of OWL Mini and Full have a resident size between 5,508 and 6,345 MB at every size (Table 6.1-6), close to the 6 GiB heap limit (6,144 MB). Group 3 never exceeds 2,030 MB per process. Sharing the module of the shared world changes no outcome, and saves 0–22% of the load time in mode A.

### 6.2 Campaign 2 (2.0a): the 2.0 against the 1.0 with hand slices

**Question.** Over the 36 cells, how does the 2.0 with automatic slicing compare with the 1.0 with hand slices, in time and in correctness, sequentially and in parallel; and what did each change contribute?

**Conditions.** Final state of the comparison grid. Non-Full cells: the sequential and the parallel (eight processors) runs of the grid, with three repetitions for cells under five seconds. The value of a cell is the median of its measurements, rounded to two decimals; cells of five seconds and longer have one measurement. Full cells: the Generator copy build; one run, except parallel and sequential mode C at 10,000 triples, the median of three. The 1.0 values come from two rounds: sequential, the hand-sliced run in one process of the fifth measure; parallel, the hand-sliced run on eight processes of the final 1.0 run (wall-clock of the run, group 3). Ratio = 1.0 time ÷ 2.0 time: above 1, the 2.0 is faster. Classes, with the thresholds of the report: WORSE, 2.0 slower by more than 10% and by more than 0.1 s; EQUIVALENT, difference within 10% or within 0.1 s; BETTER, 2.0 faster by more than that and by less than two times; MUCH BETTER, at least two times faster. A 1.0 run over its cap gives a lower bound. The comparison grid is the last state of the comparison before the campaign run of Section 4.3, which has no comparison with the 1.0.

**Correctness.** Table 6.2-1 gives the seeded cases in mode C. In modes A and B the 2.0 finds every case the mode can find, at all sizes and engines (mode A: all T1; mode B: all T1 and T2); the 1.0 does the same except that its mode B misses some T2 cases that the 2.0 finds (F08 for Mini and Full, and F68 for Mini at 10,000 triples). Completeness: the sliced answer contains everything that the unsliced 2.0 gives, in 48 of 48 comparisons (four runs, twelve engine and size combinations), with no missing statement, in the completeness check and again in the completeness repeat.

**Table 6.2-1. Seeded cases in agreement, mode C (cases in agreement / cases).** 2.0: comparison grid, sequential and parallel give the same outcomes; Mini C at 2,500 and 5,000 triples from the first grid run. 1.0: hand slices, group 3 of Campaign 1 (final 1.0 run); one run per cell.

| Engine | 2.0, 2,500 | 2.0, 5,000 | 2.0, 10,000 | 1.0, 2,500 | 1.0, 5,000 | 1.0, 10,000 |
|---|---|---|---|---|---|---|
| RDFS | 20/20 | 40/40 | 80/80 | 20/20 | 40/40 | 80/80 |
| OWL Micro | 20/20 | 40/40 | 80/80 | 20/20 | 40/40 | 80/80 |
| OWL Mini | 20/20 | 40/40 | 80/80 | 19/20 | 39/40 | 78/80 |
| OWL Full | 18/20 | 38/40 | 78/80 | 17/20 | 37/40 | 76/80 |


Both systems miss F14 and F19 in OWL Full, a limit of Jena. The 1.0 also misses F08 (Mini and Full) and F68 (Mini at 10,000 triples), the order effect of `closedFor`.

**Times.** Table 6.2-2 shows the 2.0 over time for selected cells; Table 6.2-3 is the grid of 36 cells; Table 6.2-4 credits the 1.0 with a single load in mode C; Table 6.2-5 counts the classes.

**Table 6.2-2. The 2.0 over time, selected cells, 10,000 triples, base dataset without the nested overlay unless the row says so (s).** Builds and loads differ between rows; the Conditions column is part of the reading. n.m. not measured; n.r. not run; `>` over the cap.

| Series | Build and conditions | Micro C, parallel | Mini C, parallel | Full C, parallel | Full C, sequential |
|---|---|---|---|---|---|
| first 2.0 measure | First measure; whole dataset in one process, no slicing, fixed point not exact; load 3.46 | 45.5 | 532 | n.m. | n.m. |
| ablation run | Ablation end state, whole dataset with slicing; one process per cell in the ablation harness (14 processors, 8 GiB heap, not the eight-processor setting); cap 60 s; load 2.1–4.6 | 10.2 | >60 | >60 | n.m. |
| first grid run | First grid run, parallel; cap 300 s; load median 3.6 | 17.4 | 57.7 | n.r. | n.r. |
| second grid run | Second grid run; Full parallel cap 600 s | 2.93 | 21.6 | 460 | n.r. |
| witness-refusal build | Witness refusal | n.m. | n.m. | >600 | n.r. |
| certified-union build | Certified union | n.m. | n.m. | 206 | >300 |
| extended-confirmation build | Extended local confirmation, schema memory | n.m. | n.m. | 109 | 293 |
| Generator copy build | Copy of `Generator`; median of three | n.m. | n.m. | 45.9 | 113 |
| campaign build | Campaign build, base dataset without the nested overlay; eight processors; median of three runs (Mini: 10.0, 9.75, 9.55 s; Full: 26.3, 27.0, 26.2 s); load median 2.8 | n.m. | 9.75 | 26.3 | n.m. |
| campaign build, with overlay | Campaign build, dataset with the nested overlay (the same cells); Mini: runs 2 and 3 only; Full: over the 600 s cap | n.m. | 284; 300 | >600 | n.m. |
| reduced-identities repeat | Base dataset, no overlay; reduced identities on; median of three runs (40.4, 29.0, 27.6 s); load 2.5–3.0 | n.m. | n.m. | 29.0 | n.m. |


**Table 6.2-3. Grid of 36 cells: 2.0 and 1.0 with hand slices, sequential and parallel (s).** Sequential: 2.0 on one thread against the 1.0 hand slices in one process. Parallel: 2.0 on eight processors against the 1.0 hand slices in eight processes (wall-clock). Ratio = 1.0 ÷ 2.0. † first grid run, not repeated. Statistic of the 2.0 cells: see Section 6.2, Conditions.

| Engine | Mode | Size | 2.0 seq | 1.0 seq | Ratio | Class, seq | 2.0 par | 1.0 par | Ratio | Class, par |
|---|---|---|---|---|---|---|---|---|---|---|
| RDFS | A | 2,500 | 0.36 | 0.31 | 0.86 | EQUIVALENT | 0.33 | 1.55 | 4.70 | MUCH BETTER |
| RDFS | A | 5,000 | 0.49 | 0.46 | 0.94 | EQUIVALENT | 0.44 | 1.91 | 4.34 | MUCH BETTER |
| RDFS | A | 10,000 | 0.77 | 0.88 | 1.14 | BETTER | 0.63 | 2.37 | 3.76 | MUCH BETTER |
| RDFS | B | 2,500 | 0.35 | 0.49 | 1.40 | BETTER | 0.35 | 1.56 | 4.46 | MUCH BETTER |
| RDFS | B | 5,000 | 0.53 | 0.87 | 1.64 | BETTER | 0.47 | 1.88 | 4.00 | MUCH BETTER |
| RDFS | B | 10,000 | 0.86 | 2.06 | 2.40 | MUCH BETTER | 0.71 | 2.46 | 3.46 | MUCH BETTER |
| RDFS | C | 2,500 | 0.52 | 0.61 | 1.17 | EQUIVALENT | 0.46 | 1.75 | 3.80 | MUCH BETTER |
| RDFS | C | 5,000 | 0.80 | 1.22 | 1.52 | BETTER | 0.68 | 2.02 | 2.97 | MUCH BETTER |
| RDFS | C | 10,000 | 1.53 | 2.88 | 1.88 | BETTER | 0.98 | 2.74 | 2.80 | MUCH BETTER |
| OWL Micro | A | 2,500 | 0.59 | 0.58 | 0.98 | EQUIVALENT | 0.55 | 1.93 | 3.51 | MUCH BETTER |
| OWL Micro | A | 5,000 | 1.02 | 1.33 | 1.30 | BETTER | 0.86 | 2.61 | 3.03 | MUCH BETTER |
| OWL Micro | A | 10,000 | 1.79 | 3.54 | 1.98 | BETTER | 1.31 | 4.13 | 3.15 | MUCH BETTER |
| OWL Micro | B | 2,500 | 0.61 | 1.23 | 2.02 | MUCH BETTER | 0.56 | 2.01 | 3.59 | MUCH BETTER |
| OWL Micro | B | 5,000 | 1.08 | 3.51 | 3.25 | MUCH BETTER | 0.92 | 2.81 | 3.05 | MUCH BETTER |
| OWL Micro | B | 10,000 | 1.99 | 10.1 | 5.06 | MUCH BETTER | 1.59 | 4.19 | 2.64 | MUCH BETTER |
| OWL Micro | C | 2,500 | 1.17 | 2.67 | 2.28 | MUCH BETTER | 0.86 | 2.93 | 3.41 | MUCH BETTER |
| OWL Micro | C | 5,000 | 2.63 | 7.44 | 2.83 | MUCH BETTER | 1.70 | 4.53 | 2.66 | MUCH BETTER |
| OWL Micro | C | 10,000 | 8.69 | 20.9 | 2.41 | MUCH BETTER | 2.93 | 7.71 | 2.63 | MUCH BETTER |
| OWL Mini | A | 2,500 | 1.09 | 1.06 | 0.97 | EQUIVALENT | 0.96 | 2.58 | 2.69 | MUCH BETTER |
| OWL Mini | A | 5,000 | 1.80 | 2.61 | 1.45 | BETTER | 1.34 | 3.61 | 2.69 | MUCH BETTER |
| OWL Mini | A | 10,000 | 3.62 | 8.33 | 2.30 | MUCH BETTER | 2.36 | 5.36 | 2.27 | MUCH BETTER |
| OWL Mini | B | 2,500 | 1.13 | 2.64 | 2.34 | MUCH BETTER | 1.02 | 2.65 | 2.60 | MUCH BETTER |
| OWL Mini | B | 5,000 | 2.43 | 7.26 | 2.99 | MUCH BETTER | 1.30 | 3.69 | 2.84 | MUCH BETTER |
| OWL Mini | B | 10,000 | 4.53 | 24.9 | 5.50 | MUCH BETTER | 2.22 | 5.63 | 2.54 | MUCH BETTER |
| OWL Mini | C | 2,500 | 5.93† | 26.8 | 4.52 | MUCH BETTER | 5.43† | 15.6 | 2.88 | MUCH BETTER |
| OWL Mini | C | 5,000 | 14.0† | 75.9 | 5.43 | MUCH BETTER | 13.1† | 21.3 | 1.63 | BETTER |
| OWL Mini | C | 10,000 | 59.0 | >120 | >2.03 | MUCH BETTER (lower bound) | 21.6 | 69.0 | 3.20 | MUCH BETTER |
| OWL Full | A | 2,500 | 2.11 | 1.09 | 0.52 | WORSE | 1.63 | 2.53 | 1.55 | BETTER |
| OWL Full | A | 5,000 | 4.06 | 2.74 | 0.67 | WORSE | 1.73 | 3.63 | 2.10 | MUCH BETTER |
| OWL Full | A | 10,000 | 11.6 | 9.18 | 0.79 | WORSE | 4.39 | 4.88 | 1.11 | BETTER |
| OWL Full | B | 2,500 | 1.97 | 2.97 | 1.51 | BETTER | 1.64 | 2.63 | 1.60 | BETTER |
| OWL Full | B | 5,000 | 4.00 | 8.40 | 2.10 | MUCH BETTER | 2.65 | 3.65 | 1.38 | BETTER |
| OWL Full | B | 10,000 | 11.3 | 28.4 | 2.52 | MUCH BETTER | 4.46 | 5.55 | 1.24 | BETTER |
| OWL Full | C | 2,500 | 8.01 | 30.4 | 3.80 | MUCH BETTER | 4.84 | 16.7 | 3.44 | MUCH BETTER |
| OWL Full | C | 5,000 | 21.0 | 77.0 | 3.67 | MUCH BETTER | 10.9 | 29.7 | 2.74 | MUCH BETTER |
| OWL Full | C | 10,000 | 113 | >120 | >1.07 | BETTER (lower bound) | 45.9 | 77.6 | 1.69 | BETTER |


**Table 6.2-4. Single-load credit to the 1.0, mode C only (s).** In mode C the 1.0 needs a fourth load for the check (Section 4.1). Here its time is the time of that check load alone ("check alone", measured in the follow-up measurement) or, where that was not measured, the mode C time minus the mode B time of the same run ("C minus B", derived). Modes A and B are as in Table 6.2-3, which is the only reading used for them: no single-load value was computed for mode B. Classes use the same thresholds. The parallel Mini cell at 10,000 triples is not comparable: its check-alone value (73.5 s, follow-up measurement) is larger than the 1.0 total of the final 1.0 run (69.0 s), so the two were measured in different rounds and under different loads, and no class is given.

| Engine | Size | 2.0 seq | 1.0 seq (Table 6.2-3) | 1.0 seq, single load | Class, seq | 2.0 par | 1.0 par (Table 6.2-3) | 1.0 par, check alone | Class, par |
|---|---|---|---|---|---|---|---|---|---|
| RDFS | 2,500 | 0.52 | 0.61 | 0.38 (check alone) | WORSE | 0.46 | 1.75 | 1.59 | MUCH BETTER |
| RDFS | 5,000 | 0.80 | 1.22 | 0.61 (check alone) | WORSE | 0.68 | 2.02 | 1.85 | MUCH BETTER |
| RDFS | 10,000 | 1.53 | 2.88 | 1.21 (check alone) | WORSE | 0.98 | 2.74 | 2.44 | MUCH BETTER |
| OWL Micro | 2,500 | 1.17 | 2.67 | 1.44 (C minus B) | BETTER | 0.86 | 2.93 | 2.73 | MUCH BETTER |
| OWL Micro | 5,000 | 2.63 | 7.44 | 3.93 (C minus B) | BETTER | 1.70 | 4.53 | 3.63 | MUCH BETTER |
| OWL Micro | 10,000 | 8.69 | 20.9 | 10.9 (C minus B) | BETTER | 2.93 | 7.71 | 6.62 | MUCH BETTER |
| OWL Mini | 2,500 | 5.93† | 26.8 | 24.2 (C minus B) | MUCH BETTER | 5.43† | 15.6 | 11.6 (check alone) | MUCH BETTER |
| OWL Mini | 5,000 | 14.0† | 75.9 | 68.6 (C minus B) | MUCH BETTER | 13.1† | 21.3 | 20.5 (check alone) | BETTER |
| OWL Mini | 10,000 | 59.0 | >120 | 192 (check alone) | MUCH BETTER | 21.6 | 69.0 | 73.5 (check alone) | not comparable |
| OWL Full | 2,500 | 8.01 | 30.4 | 27.5 (C minus B) | MUCH BETTER | 4.84 | 16.7 | 14.8 (check alone) | MUCH BETTER |
| OWL Full | 5,000 | 21.0 | 77.0 | 68.6 (C minus B) | MUCH BETTER | 10.9 | 29.7 | 27.2 (check alone) | MUCH BETTER |
| OWL Full | 10,000 | 113 | >120 | 240 (check alone) | MUCH BETTER | 45.9 | 77.6 | 74.9 (check alone) | BETTER |


**Table 6.2-5. Classes in the grid, with and without the single-load credit (count of cells).** Lower bounds are counted in their class; the grid has two (Mini C 10,000 sequential, Full C 10,000 sequential). The parallel Mini C cell at 10,000 triples is counted in the single-load row as not comparable (Table 6.2-4).

| Comparison | WORSE | EQUIVALENT | BETTER | MUCH BETTER | Not comparable |
|---|---|---|---|---|---|
| Sequential, final grid (36 cells) | 3 | 5 | 10 | 18 | 0 |
| Sequential, single load for mode C | 6 | 4 | 10 | 16 | 0 |
| Parallel, final grid (36 cells) | 0 | 0 | 7 | 29 | 0 |
| Parallel, single load for mode C | 0 | 0 | 7 | 28 | 1 |


**Memory.** The 2.0 memory is not comparable with the 1.0 and is not reported. The peak field of the grid files is empty: they record only the configured heap limit (6 or 16 GiB), not a measured peak. Table 6.1-6 measures the resident size of a process, a different quantity. Campaign 3 records resident peaks, but for its own runs, outside the grid.

**Optimisations.** Table 6.2-6 is the ablation of the switchable optimisations on the whole dataset, in the ablation run, at 10,000 triples. Table 6.2-7 lists the effect of each later optimisation, with its build and whether it was measured on the same build.

**Table 6.2-6. Ablation of the switchable optimisations, 10,000 triples, modes B, C and A as named (s).** Whole dataset, one process per cell, cap 60 s, ablation run, load 2.1–4.6 (* load 4 or more). Each column adds one switchable optimisation to the previous one. Step 0 is the starting configuration, measured in the same run.

| Cell | 0 start | 1 pair cut | 2 exact fixed point | 3 pre-typing | 4 shared layer | 5 OWL control | 6 schema binding | 7 fewer rounds |
|---|---|---|---|---|---|---|---|---|
| RDFS B | 2.90 | 1.67 | 1.62 | 1.31 | 1.34 | 1.37 | 1.34 | 1.33 |
| OWL Micro B | 44.9 | 8.50 | 15.7 | 12.9 | 12.8 | 10.3 | 10.5 | 10.2 |
| OWL Micro C | 45.4* | 8.39 | 16.0 | 12.8 | 12.8 | 10.2 | 10.2 | 10.2 |
| OWL Mini A | 18.9* | 19.2 | >60 | 25.6* | 25.5 | 25.4 | 24.6 | 24.8 |


**Table 6.2-7. Effect of each optimisation, as measured in the report (ratio = without ÷ with).** One row per measurement. "Same build, switch" says whether the two values come from one build with a switch; "Checked against raw data" says whether the values were found in the raw files of Section 6.2.

| Feature | Measured as | Build | Same build, switch | With (s) | Without (s) | Ratio | Class | Checked against raw data |
|---|---|---|---|---|---|---|---|---|
| Shared copies, trees, pair memory | Micro C, 10,000, parallel | not recorded | not recorded | 73 | 357 | 4.9 | MUCH BETTER | no |
| Slice memory | Mini A, 10,000, load 2 to 4 | not recorded | not recorded | 11 | 24 | 2.2 | MUCH BETTER | no |
| Certified union for Full | Full C, 10,000, parallel, before and after | certified-union build, two runs | no | 206 | over 600 | at least 2.9 | MUCH BETTER | no |
| Discovery step removed | Full A, 10,000 (data line also changed) | not recorded | no | 15 | over 600 | at least 40 | MUCH BETTER | no |
| Cost gate fix | Mini C, 5,000, controls (one run) | not recorded | not recorded | 8.8 | 10.3 | 1.2 | BETTER | no |
| Copy of `Generator` | Full C, 10,000, sequential | Generator copy build | yes, `generatorOrder` switch | 113 | 204 | 1.8 | BETTER | yes |
| Copy of `Generator` | Full C, 10,000, parallel | Generator copy build | yes, `generatorOrder` switch | 45.9 | 67.6 | 1.5 | BETTER | yes |
| Reduced identities | Full C, 5,000, sequential | reduced-identities build | yes, `identityReduce` switch | 27.6 | 35.0 | 1.3 | BETTER | yes |
| Reduced identities | Full C, 5,000, parallel | reduced-identities build | yes, `identityReduce` switch | 10.9 | 11.4 | 1.0 | EQUIVALENT | yes |
| Reduced identities | Full C, 10,000, parallel, one run under high load | reduced-identities build | yes, `identityReduce` switch | 237 | 130 | 0.55 | WORSE | yes; the "with" run started under a load peak, so the class is not reliable |
| Reduced identities | Full C, 10,000, parallel, three runs each | reduced-identities repeat | yes, `identityReduce` switch | 29.0 | 37.9 | 1.3 | BETTER | no |


**Observations.**
- In the sequential grid the 2.0 is faster in 28 cells, equivalent in five and slower in three. The three slower cells are all OWL Full mode A, at 2,500, 5,000 and 10,000 triples, by factors of 1.9, 1.5 and 1.3: the only cells of the grid where the 2.0 loses. The cause is not diagnosed.
- In the parallel grid no cell is slower. The closest is OWL Full mode A at 10,000 triples, 4.39 s against 4.88 s: the 2.0 is faster by 10.04% of the 1.0 time. That is above the 10% threshold, so the class is BETTER, not EQUIVALENT.
- Mode C is where most of the difference lies. Credited with a single load, the 1.0 makes three sequential RDFS cells WORSE, so that the sequential WORSE count rises from three to six, with parallel classes unchanged except for the Mini cell at 10,000 triples, which is not comparable. The single-load value is an estimate (mode C minus mode B) for the sequential Micro cells and for Mini and Full at 2,500 and 5,000 triples, not a measurement. No single-load credit is computed for mode B.
- At 10,000 triples in mode C the sequential 1.0 is over its cap for OWL Mini and OWL Full. Those two classes are therefore lower bounds: the 2.0 takes 59.0 s and 113 s, against more than 120 s for the 1.0.
- In the ablation of Table 6.2-6 the pair cut and pre-typing are the steps that moved times by more than 20% at 10,000 triples, and the exact fixed point is the step that made most cells slower. The later changes of Table 6.2-7 have their largest effects on the Full cells, where the 2.0 went from over 600 s to a few tens of seconds.

**Notes on the grid.** The non-Full cells come from before the Generator copy build, which the Full cells include; the effect of the copy on those cells was not measured. The Mini mode C cells at 2,500 and 5,000 triples come from the first grid run, marked †. The 1.0 times in modes B and C are sums of three or four loads, each repeating the inference, so the grid overstates the cost of the 1.0 in those modes as seen by a user; Table 6.2-4 is the reading that credits one load. The Mini mode C value at 10,000 triples differs by source and by build: 532 s (first 2.0 measure), 59.0 s and 21.6 s (comparison grid, sequential and parallel), 9.75 s (campaign build, base dataset without the nested overlay; the same cell with the overlay took 284 to 300 s) and, in an undated indicative run under load, about 497 s. The undated run has no file and is not used. The records do not establish which of these reflects the final build; the grid uses the values measured in the comparison itself.

Sections 6.3 to 6.5 report the nesting campaign (Campaign 3), the scale campaign (Campaign 4) and the SHACL campaign (Campaign 5). Terms are defined in Sections 2 and 3. Times are wall-clock seconds, with the conventions stated at the start of Section 6: two decimals below 10 s, one from 10 to 100 s, none above 100 s; values below 1 s in the scale tables have three decimals. Each observable table reports one value per cell. *Found / expected* counts the observables whose outcome matches the expectation, over the observables the engine and mode are expected to derive; observables whose expected outcome is absence are left out of both figures. Wrong observables are zero in every completed cell, as the text states.

### 6.3 Campaign 3: nesting, negation, cycles and the seeded cases

#### 6.3.1 Question and conditions

*Question.* Are nested worlds, negations and cycles judged correctly by each engine, mode and size, and what do they cost? The families are nesting (AN, 60 cases at 10,000 triples), negation (NE, 15), circularity (CI, 5) and the supplementary set (46 cases, Section 3.4). The seeded cases are the 80 of the 1.0 comparison.

*Conditions.* Build 2.0.86, frozen before the runs, on the machine of the other campaigns (14 cores, 24 GB), Java 24, Jena 5.1.0. One JVM per trial. Timed phases run in parallel (eight processors, 16 GB heap) unless the table says sequential (one thread, 6 GB). Caps: 600 s per trial, 1,800 s for the full run. The one-minute load before each trial had a median of 2.8 (range 1.53–3.0 over 519 trials); the gate was 3.0 and no trial started above it.

#### 6.3.2 Correctness

**Table 6.3-1. Nested cases (21, 41 and 80 cases), found / expected, by size, mode and engine. Campaign 3, build 2.0.86, one run per cell, parallel.** Every completed cell has zero wrong observables. OWL Full in mode C at 10,000 triples did not finish within the cap (Section 6.3.6).

| Size | Mode | RDFS | OWL Micro | OWL Mini | OWL Full |
|---|---|---|---|---|---|
| 2,500 | A | 103/103 | 106/106 | 107/107 | 107/107 |
| 2,500 | B | 107/107 | 113/113 | 114/114 | 114/114 |
| 2,500 | C | 107/107 | 115/115 | 116/116 | 116/116 |
| 5,000 | A | 208/208 | 212/212 | 213/213 | 214/214 |
| 5,000 | B | 215/215 | 225/225 | 226/226 | 227/227 |
| 5,000 | C | 215/215 | 228/228 | 231/231 | 232/232 |
| 10,000 | A | 406/406 | 414/414 | 417/417 | 420/420 |
| 10,000 | B | 420/420 | 440/440 | 443/443 | 446/446 |
| 10,000 | C | 420/420 | 445/445 | 453/453 | not finished |


**Table 6.3-2. Nested cases at 10,000 triples by family, found / expected. Campaign 3, build 2.0.86, one run, parallel.**

| Engine | Mode | Nesting (AN) | Negation (NE) | Circularity (CI) |
|---|---|---|---|---|
| RDFS | A | 326/326 | 37/37 | 43/43 |
| RDFS | B | 340/340 | 37/37 | 43/43 |
| RDFS | C | 340/340 | 37/37 | 43/43 |
| OWL Micro | A | 333/333 | 38/38 | 43/43 |
| OWL Micro | B | 359/359 | 38/38 | 43/43 |
| OWL Micro | C | 364/364 | 38/38 | 43/43 |
| OWL Mini | A | 336/336 | 38/38 | 43/43 |
| OWL Mini | B | 362/362 | 38/38 | 43/43 |
| OWL Mini | C | 372/372 | 38/38 | 43/43 |
| OWL Full | A | 339/339 | 38/38 | 43/43 |
| OWL Full | B | 365/365 | 38/38 | 43/43 |
| OWL Full | C | not finished | not finished | not finished |


**Table 6.3-3. Supplementary cases (46 cases), found / expected, by mode and size. Campaign 3, build 2.0.86.** Summed over the four engines in modes A and B. In mode C the OWL Full cells did not finish within the cap, so the figures are over the three engines that finished; the observables not finished are given in the note below the table. The set was not run in mode C at 10,000 triples.

| Size | Mode | Counterparts (CX) | Disagreements (DX) | Nested negation (NX) | Permeation matrix (PM) | Stance combinations (ST) |
|---|---|---|---|---|---|---|
| 2,500 | A | 144/144 | 8/8 | 12/12 | 700/700 | 804/804 |
| 2,500 | B | 144/144 | 28/28 | 12/12 | 700/700 | 804/804 |
| 2,500 | C | 108/108 | 25/25 | 9/9 | 525/525 | 603/603 |
| 5,000 | A | 144/144 | 8/8 | 12/12 | 700/700 | 804/804 |
| 5,000 | B | 144/144 | 28/28 | 12/12 | 700/700 | 804/804 |
| 5,000 | C | 108/108 | 25/25 | 9/9 | 525/525 | 603/603 |
| 10,000 | A | 144/144 | 8/8 | 12/12 | 700/700 | 804/804 |
| 10,000 | B | 144/144 | 28/28 | 12/12 | 700/700 | 804/804 |
| 10,000 | C | not run | not run | not run | not run | not run |

Not finished in mode C (OWL Full, cap reached): 36 counterparts, 9 disagreements, 3 nested negations, 175 permeation observables and 201 stance observables at each of 2,500 and 5,000 triples.


**Table 6.3-4. Seeded cases of the 1.0 comparison, found / judged. Campaign 3, build 2.0.86, one run per cell, parallel.** In mode A only the inference type is judged; in mode B the inference and closedFor-disagreement types; in mode C all four types. A missed case counts as wrong.

| Size | Mode | Judged | RDFS | OWL Micro | OWL Mini | OWL Full |
|---|---|---|---|---|---|---|
| 2,500 | A | 5 | 5/5 | 5/5 | 5/5 | 5/5 |
| 2,500 | B | 10 | 10/10 | 10/10 | 10/10 | 10/10 |
| 2,500 | C | 20 | 20/20 | 20/20 | 20/20 | 18/20 |
| 5,000 | A | 10 | 10/10 | 10/10 | 10/10 | 10/10 |
| 5,000 | B | 20 | 20/20 | 20/20 | 20/20 | 20/20 |
| 5,000 | C | 40 | 40/40 | 40/40 | 40/40 | 38/40 |
| 10,000 | A | 20 | 20/20 | 20/20 | 20/20 | 20/20 |
| 10,000 | B | 40 | 40/40 | 40/40 | 40/40 | 40/40 |
| 10,000 | C | 80 | 80/80 | 80/80 | 80/80 | 78/80 |


The OWL Full mode C value at 10,000 triples (78/80) comes from the seeded-only run, without the nested overlay, which was repeated three times with the same result; the nested run did not finish (Table 6.3-1).

Over all trials that carry seeded outcomes, the judged outcomes are 2,300 of 2,300 in mode A, 2,240 of 2,240 in mode B, and 8,386 of 8,420 in mode C. The 34 misses in mode C are all in OWL Full, one of each of two types in each of the 17 finished runs (7 at 2,500 triples, 7 at 5,000, 3 at 10,000): 17 of the OWL-disagreement type and 17 of the delusional-world type. The campaign produced no answer outside the expected ones.

*Observations.* Every completed cell has no error, no missing observable and no wrong observable. The not-applicable counts, which are left out of the tables, fall as the engine and the mode grow, and nesting carries most of them. At 10,000 triples in mode C they are 36 for RDFS, 11 for OWL Micro and 3 for OWL Mini. The supplementary set was judged correct wherever it finished. The two missed seeded cases are the same in every finished OWL Full mode C run: a limit of the Jena engine, shared with the 1.0, not of the slicing.

#### 6.3.3 Cost of nesting

*Question and conditions.* The base dataset is timed without and with the nested overlay (431, 894 and 1,750 added triples at 2,500, 5,000 and 10,000). Parallel, medians of three runs.

**Table 6.3-5. Cost of nesting: median seconds without and with the nested overlay, and the ratio. Campaign 3, build 2.0.86, parallel (8 workers), all three modes.**

| Size | Mode | Engine | Without (s) | With (s) | Ratio |
|---|---|---|---|---|---|
| 2,500 | A | RDFS | 0.36 | 0.47 | 1.3 |
| 2,500 | A | OWL Micro | 0.55 | 0.81 | 1.5 |
| 2,500 | A | OWL Mini | 0.93 | 1.30 | 1.4 |
| 2,500 | A | OWL Full | 1.08 | 1.65 | 1.5 |
| 2,500 | B | RDFS | 0.37 | 0.53 | 1.4 |
| 2,500 | B | OWL Micro | 0.59 | 0.86 | 1.5 |
| 2,500 | B | OWL Mini | 0.95 | 1.31 | 1.4 |
| 2,500 | B | OWL Full | 1.14 | 1.59 | 1.4 |
| 2,500 | C | RDFS | 0.59 | 0.88 | 1.5 |
| 2,500 | C | OWL Micro | 1.14 | 1.90 | 1.7 |
| 2,500 | C | OWL Mini | 2.02 | 2.99 | 1.5 |
| 2,500 | C | OWL Full | 3.02 | 7.73 | 2.6 |
| 5,000 | A | RDFS | 0.47 | 0.96 | 2.0 |
| 5,000 | A | OWL Micro | 0.91 | 1.78 | 2.0 |
| 5,000 | A | OWL Mini | 1.30 | 2.40 | 1.8 |
| 5,000 | A | OWL Full | 1.85 | 3.11 | 1.7 |
| 5,000 | B | RDFS | 0.53 | 1.16 | 2.2 |
| 5,000 | B | OWL Micro | 0.97 | 1.92 | 2.0 |
| 5,000 | B | OWL Mini | 1.36 | 2.59 | 1.9 |
| 5,000 | B | OWL Full | 1.85 | 3.37 | 1.8 |
| 5,000 | C | RDFS | 0.90 | 1.76 | 2.0 |
| 5,000 | C | OWL Micro | 2.00 | 3.82 | 1.9 |
| 5,000 | C | OWL Mini | 3.45 | 8.09 | 2.3 |
| 5,000 | C | OWL Full | 6.61 | 41.1 | 6.2 |
| 10,000 | A | RDFS | 0.71 | 5.17 | 7.3 |
| 10,000 | A | OWL Micro | 1.38 | 8.21 | 5.9 |
| 10,000 | A | OWL Mini | 2.24 | 9.36 | 4.2 |
| 10,000 | A | OWL Full | 4.13 | 14.7 | 3.6 |
| 10,000 | B | RDFS | 0.78 | 8.28 | 10.6 |
| 10,000 | B | OWL Micro | 1.59 | 11.4 | 7.1 |
| 10,000 | B | OWL Mini | 2.27 | 12.6 | 5.5 |
| 10,000 | B | OWL Full | 4.25 | 19.4 | 4.6 |
| 10,000 | C | RDFS | 1.78 | 16.1 | 9.1 |
| 10,000 | C | OWL Micro | 4.19 | 56.8 | 13.6 |
| 10,000 | C | OWL Mini | 9.75 | 300 | 30.7 |
| 10,000 | C | OWL Full | 26.3 | >600 | not measured |


**Table 6.3-6. Heap peak at 10,000 triples, median MB, without and with the nested overlay.**

| Mode | Engine | Without (MB) | With (MB) |
|---|---|---|---|
| A | RDFS | 93 | 725 |
| A | OWL Micro | 200 | 1,189 |
| A | OWL Mini | 1,134 | 1,769 |
| A | OWL Full | 2,840 | 3,528 |
| B | RDFS | 103 | 1,188 |
| B | OWL Micro | 281 | 1,451 |
| B | OWL Mini | 1,174 | 1,880 |
| B | OWL Full | 3,048 | 3,604 |
| C | RDFS | 1,472 | 4,295 |
| C | OWL Micro | 4,186 | 7,160 |
| C | OWL Mini | 5,819 | 14,460 |
| C | OWL Full | 7,699 | not finished |


With the overlay the occurrences at 10,000 triples go from 185 to 9,984, the closures from 184 to 489 and the counterparts from 0 to 2,805; the same counts hold for all four engines. At 5,000 triples the occurrences go from 98 to 696 and the closures from 97 to 222; at 2,500 they go from 53 to 234 and from 52 to 109.

*Observations.* The extra work is the same for all four engines, but its time cost grows with the engine: at 10,000 triples in mode C the ratio is 9.1 for RDFS, 13.6 for OWL Micro and 30.7 for OWL Mini. This is not diagnosed. The largest spread between the three runs of a cell is 14.5% of the median (OWL Mini, mode C, 10,000 triples, with the overlay, 284 to 328 s). The OWL Mini mode C run with the overlay has a median heap peak of 14.5 GB, close to the 16 GB ceiling. OWL Full in mode C with the overlay did not finish within the cap (Sections 6.3.6 and 6.3.7).

#### 6.3.4 Depth and width

*Question and conditions.* Depth is a chain of nested worlds (1, 2, 3, 5, 8 levels); width is the number of references per world (1, 2, 4, 8). Base 5,000 triples, OWL Mini, modes A and C, three runs. Stances: doxastic (`b`) and conjectural (`s`). Variants: `eq` (identical content in every world) and `dist` (a distinct marker per world). The two counts of the tables are defined in Section 3.4: the *structural occurrences* are the design count of the fixture, and the *generated occurrences* are the count the reasoner reports in its run.

**Table 6.3-7. Depth: median seconds, heap peak in mode C, and counts, by series and depth. Base 5,000 triples, OWL Mini, three runs each.**

| Series | Depth | Mode A (s) | Mode C (s) | Heap peak C (MB) | Generated occurrences | Extra closures |
|---|---|---|---|---|---|---|
| doxastic, different | 1 | 1.38 | 3.44 | 2,298 | 1 | 1 |
| doxastic, different | 2 | 1.35 | 3.38 | 2,294 | 3 | 2 |
| doxastic, different | 3 | 1.41 | 3.50 | 2,208 | 5 | 3 |
| doxastic, different | 5 | 1.32 | 3.58 | 3,113 | 9 | 5 |
| doxastic, different | 8 | 1.38 | 3.54 | 2,577 | 15 | 8 |
| doxastic, equal | 1 | 1.33 | 3.44 | 2,214 | 1 | 1 |
| doxastic, equal | 2 | 1.37 | 3.51 | 2,178 | 3 | 2 |
| doxastic, equal | 3 | 1.32 | 3.56 | 2,188 | 5 | 3 |
| doxastic, equal | 5 | 1.38 | 3.46 | 2,583 | 9 | 5 |
| doxastic, equal | 8 | 1.36 | 3.46 | 2,740 | 15 | 8 |
| conjectural, different | 1 | 1.52 | 4.51 | 3,574 | 99 | 1 |
| conjectural, different | 2 | 1.56 | 5.59 | 4,031 | 106 | 3 |
| conjectural, different | 3 | 1.68 | 6.56 | 3,672 | 117 | 6 |
| conjectural, different | 5 | 1.75 | 7.55 | 4,257 | 155 | 15 |
| conjectural, different | 8 | 1.92 | 9.68 | 4,231 | 267 | 36 |
| conjectural, equal | 1 | 1.50 | 4.31 | 3,474 | 99 | 1 |
| conjectural, equal | 2 | 1.54 | 4.39 | 3,473 | 106 | 2 |
| conjectural, equal | 3 | 1.61 | 4.57 | 3,353 | 117 | 4 |
| conjectural, equal | 5 | 1.72 | 4.64 | 3,100 | 155 | 11 |
| conjectural, equal | 8 | 1.90 | 4.95 | 3,339 | 267 | 29 |


**Table 6.3-8. Width: median seconds by series and references per world. Depth 3, base 5,000 triples, OWL Mini, three runs each.**

| Series | References | Mode A (s) | Mode C (s) | Heap peak C (MB) | Generated occurrences | Extra closures |
|---|---|---|---|---|---|---|
| doxastic, different | 2 | 1.43 | 3.76 | 2,908 | 26 | 14 |
| doxastic, different | 4 | 1.73 | 5.45 | 2,937 | 164 | 84 |
| doxastic, different | 8 | 4.30 | 15.3 | 3,181 | 1,160 | 584 |
| doxastic, equal | 1 | 1.42 | 3.71 | 2,341 | 5 | 3 |
| doxastic, equal | 2 | 1.46 | 3.61 | 2,096 | 26 | 7 |
| doxastic, equal | 4 | 1.52 | 3.80 | 2,257 | 164 | 21 |
| doxastic, equal | 8 | 1.99 | 4.67 | 2,488 | 1,160 | 73 |
| conjectural, different | 2 | 2.37 | 20.3 | 4,737 | 402 | 47 |
| conjectural, different | 4 | 11.6 | 255 | 7,748 | 6,468 | 474 |
| conjectural, equal | 1 | 1.61 | 4.45 | 3,370 | 117 | 4 |
| conjectural, equal | 2 | 2.01 | 5.28 | 3,223 | 402 | 16 |
| conjectural, equal | 4 | 6.75 | 14.3 | 4,504 | 6,468 | 91 |


*Observations.* With a doxastic stance, time is flat with depth (1.32–1.41 s in mode A, 3.38–3.58 s in mode C), while the structural occurrences grow from 1 to 36 (Table 3-3). The generated occurrences of the doxastic series grow more slowly, from 1 to 15, and the time does not follow them. With a conjectural stance, the generated occurrences grow with depth because a conjectural world receives the citations of reality, and the time grows with them (1.52 to 1.92 s in mode A, 4.51 to 9.68 s in mode C). Width matters more: at eight references the doxastic mode C time is 15.3 s against 3.8 s at two. The conjectural series with four references takes 255 s in mode C with different content, against 14.3 s with equal content, although both generate 6,468 occurrences. The cost per closure has not been measured.

#### 6.3.5 Optimisations and reuse of the cache

*Question and conditions.* Optimisations on the 5,000-triple nested dataset, OWL Mini, modes A and C, parallel (eight processors, 16 GB heap, as the other timed phases of the campaign), three timed runs per configuration: O1 reuses computations, O2 slices automatically, O3 does both, and Baseline does neither (no reuse and no slicing). The default of Table 6.3-5 has slicing on, so Baseline is slower than it. The cache test runs in one JVM (first evaluation, read, leaf change, reality change), medians of three.

**Table 6.3-9. Optimisations, OWL Mini, 5,000 triples, parallel: median seconds, range and speed-up on Baseline.**

| Mode | Configuration | Median (s) | Min (s) | Max (s) | Speed-up | Heap peak (MB) | Occurrences | Closures | Reused |
|---|---|---|---|---|---|---|---|---|---|
| A | Baseline | 4.12 | 4.08 | 4.14 | 1.00 | 1,036 | 4,140 | 222 | 3,897 |
| A | O1 | 4.03 | 4.03 | 4.10 | 1.02 | 1,066 | 696 | 222 | 440 |
| A | O2 | 2.45 | 2.38 | 2.46 | 1.68 | 747 | 4,140 | 222 | 3,897 |
| A | O3 | 2.41 | 2.26 | 2.42 | 1.71 | 479 | 696 | 222 | 440 |
| C | Baseline | 28.5 | 28.41 | 28.52 | 1.00 | 6,231 | 4,140 | 222 | 3,897 |
| C | O1 | 26.8 | 26.77 | 27.16 | 1.06 | 5,998 | 696 | 222 | 440 |
| C | O2 | 9.97 | 9.71 | 10.26 | 2.86 | 3,812 | 4,140 | 222 | 3,897 |
| C | O3 | 8.01 | 7.91 | 8.11 | 3.56 | 3,604 | 696 | 222 | 440 |


**Table 6.3-10. Reuse of the cache inside one JVM, OWL Mini, 5,000 triples, median of three, seconds.** The first column is the cold evaluation; the other columns are the cost of each later step.

| Mode | Configuration | First evaluation, cold (s) | Read, no change (s) | Change in a leaf world (s) | Leaf: closures / reused | Change in reality (s) | Reality: closures / reused |
|---|---|---|---|---|---|---|---|
| A | Baseline | 3.92 | 0.000 | 0.140 | 1 / 4,138 | 2.30 | 7 / 4,127 |
| A | O3 | 2.13 | 0.000 | 0.077 | 1 / 694 | 0.333 | 7 / 683 |
| C | Baseline | 28.6 | 0.000 | 24.0 | 1 / 4,138 | 25.9 | 7 / 4,127 |
| C | O3 | 7.98 | 0.000 | 4.55 | 1 / 694 | 5.39 | 7 / 683 |


*Observations.* Slicing is the largest gain (2.9 in mode C, 1.7 in mode A). Reuse alone gives 6% in mode C, and both together take 20% less time than slicing alone (8.01 s against 9.97 s). Slicing leaves the occurrence count unchanged; reuse cuts it about six times. After a change the cache keeps an unchanged read at no measurable cost, after a change in a leaf world, the first evaluation of the same configuration (O3) took 7.98 s and the change 4.55 s; without slicing and reuse, the change alone took 24.0 s in mode C. A change in reality costs more in both, because every world depends on it.

#### 6.3.6 Runs over the cap and runs not repeated

**Table 6.3-11. Trials without a time. Campaign 3, build 2.0.86.**

| Trial | Engine, mode, size | Sequence | Outcome |
|---|---|---|---|
| Nested cases (first run of the cost of nesting, too) | OWL Full, C, 10,000 | parallel | over the 600 s cap |
| Supplementary cases | OWL Full, C, 2,500 | parallel | over the 600 s cap |
| Supplementary cases | OWL Full, C, 5,000 | parallel | over the 600 s cap |
| Nested cases | OWL Mini, C, 10,000 | sequential | over the 600 s cap |
| Nested cases | OWL Full, C, 10,000 | sequential | over the 600 s cap |
| Full run | OWL Full, C, 10,000 | parallel | over the 1,800 s cap |
| Cost of nesting, repetition 2 | OWL Full, C, 10,000 with overlay | parallel | not repeated: first run over the cap |
| Cost of nesting, repetition 3 | OWL Full, C, 10,000 with overlay | parallel | not repeated: first run over the cap |


The supplementary set was not run in mode C at 10,000 triples, because its cost was expected to exceed the cap. OWL Full, mode C, with the nested overlay at 10,000 triples has no time in the campaign (Section 6.3.7).

*Observations.* All eight trials without a time are OWL Full in mode C, or OWL Mini in mode C in one sequential case. The cell that matters most for nesting has no timed result in the campaign; its lower bound is the cap. The rest completed without error.

#### 6.3.7 OWL Full, mode C, 10,000 triples with the nested overlay: before and after three corrections

*The problem, in plain words.* OWL Full is Jena's most expressive engine. A supposed world (`ex:supposes`) receives all of reality, which is copied into it and checked against many others. Full also gives each anonymous node it invents a fresh name, so two worlds identical except for those names were treated as different and the same check was repeated. It also re-read and re-closed the pieces of a check even when they contained no invented nodes.

*The corrections.* Correction 1 skips the extra re-reading of clean pieces (no invented nodes). Correction 2 compares worlds without the names of their invented nodes. Correction 3 checks a world that receives reality from reality already checked, adding only its own content. Each has a switch; all three are on by default.

**Table 6.3-12. OWL Full, mode C, 10,000 triples with the nested overlay (80 cases): time before and after the corrections, and correctness. One run per row.**

| Build | Load at start | Result (s) | Cap (s) | Correctness |
|---|---|---|---|---|
| 2.0.86 (campaign build) | median 2.8 | over 600 | 600 | not finished |
| 2.0.86 (campaign build repeat) | 2.87, nothing else running | over 3,600; sampled heap peak 16,204 of 16,384 MB; resident memory 10,278 MB | 3,600 | not finished |
| Build with the three corrections (corrected build) | not stated | 777 (campaign driver) and 977 (diagnostic driver) | 3,600 | 80 of 80 nested cases in agreement; seeded cases 20/20, 20/20, 19/20 and 19/20 by type, the same two misses as in every OWL Full mode C run |


**Table 6.3-13. Effect of each correction on the 15 negation cases (NE) and on the minimal case (NE04, one conjectural world). OWL Full, mode C, 10,000 triples, one run per cell.** Before the work the minimal case varied between 75 and 113 s.

| Configuration | Negation family (s) | Unions validated | Certificate closures | Minimal case (s) |
|---|---|---|---|---|
| Before the work | 201 | 3,881 | 25,502 | 75.1 (another run: 112.8) |
| All switches off | 217 | 3,881 | 25,222 | 87.2 |
| Correction 1 only | 183 | 3,881 | 9,986 | 85.7 |
| Correction 2 only | 69 | 1,545 | 6,726 | 52.0 |
| Correction 3 only | 177 | 3,881 | 25,382 | 73.1 |
| All three | 58 | 1,545 | 2,456 | 45.5 |


*Observations.* On the campaign build repeat the cell did not finish within its cap either. With the three corrections it took 13 to 16 minutes (777 and 977 s), against more than an hour without them. The gain comes mainly from correction 2 (unions validated, 1,545, as in OWL Mini) and correction 1 (certificate work). The answers are the same in every row of Table 6.3-13. Full still shares almost nothing between identical worlds. The corrected build is not part of the campaign.

### 6.4 Campaign 4: scale with inert data, copies, and a synthetic catalogue

#### 6.4.1 Question and conditions, part (a): inert triples, copies and similar worlds

*Question.* Does time depend on the number of worlds or on the number of triples? Inert triples touch no world; copies repeat a world's content under a new name; similar worlds have different content and the same shape. OWL Mini, mode C, slicing on, one JVM per cell. The base file has 5,722 triples (97 named graphs); each run adds four control declarations, so the base run has 5,726 triples. Every triple count in this part is the count of the run; the file counts of Section 3 are four lower.

*Build and conditions.* Measured with the inert-and-copy code (inert triples and copies) and with the similar-worlds code, both earlier than build 2.0.86; the two sets are not comparable (base 15.6 s and 13.5 s). One run per cell and repeats for noise; heap 12 GB; a 30-minute cap that no cell reached; one-minute load 2.9–5.2 for the first set and 1.9–3.5 for the second.

**Table 6.4-1. Inert triples in the reality and copies of worlds, OWL Mini, mode C, slicing on, seconds.** Run 1 is the official run; the other runs are in the repeats column.

| Variant | Triples in the run | Wall-clock, run 1 (s) | Repeats (s) | Ratio to base | Heap peak (MB) | Live heap (MB) |
|---|---|---|---|---|---|---|
| Base | 5,726 | 15.6 | 14.5, 14.9 | 1.00 | 1,337 | 447 |
| Inert +5,000 | 10,726 | 15.6 | – | 1.00 | 1,223 | 431 |
| Inert +25,000 | 30,726 | 17.9 | – | 1.15 | 1,276 | 674 |
| Inert +125,000 | 130,726 | 39.7 | 37.2, 35.6 | 2.54 | 2,806 | 1,216 |
| Copies ×2 | 6,495 | 14.4 | – | 0.92 | 1,246 | 392 |
| Copies ×5 | 8,802 | 15.3 | – | 0.98 | 1,354 | 468 |
| Copies ×10 | 12,647 | 17.7 | 17.3, 17.3 | 1.14 | 1,074 | 565 |


The added cost per inert triple is about 0 at +5,000, 0.09 ms at +25,000 and 0.19 ms at +125,000. A copy costs about 2.4 ms, against about 160 ms for an original world, because its content is already cached. Jena alone is used only as a reference.

**Table 6.4-2. Similar worlds against inert triples with the same number of added triples, OWL Mini, mode C, slicing on, seconds.**

| Variant | Triples added | Worlds (new) | Run 1 (s) | Run 2 (s) | Ratio to base | Unions run by Jena |
|---|---|---|---|---|---|---|
| Base | 0 | 97 (0) | 13.5 | 13.4 | 1.00 | 307 |
| Similar worlds ×2 | 686 | 186 (89) | 28.9 | 29.1 | 2.14 | 875 |
| Inert triples | 686 | 97 (0) | 13.1 | 13.5 | 0.97 | 307 |
| Similar worlds ×5 | 2,744 | 453 (356) | 103 | 105 | 7.65 | 4,383 |
| Inert triples | 2,744 | 97 (0) | 13.3 | 14.0 | 0.99 | 307 |
| Similar worlds ×10 | 6,174 | 898 (801) | 313 | 308 | 23.1 | 16,157 |
| Inert triples | 6,174 | 97 (0) | 14.1 | 13.9 | 1.04 | 307 |


*Observations.* Inert triples cost nothing at this size. Copies are almost free, because identical content is computed once: ten times as many copies leave 97 closures and 307 unions. Similar worlds are expensive: each costs 0.17 to 0.37 s, tracking the unions Jena must run (19 to 27 ms each), and 94–98% of their time goes to the checks between pairs of worlds. For this dataset and shape of worlds, time follows the number of worlds, not of triples, up to 6,174 added triples.

#### 6.4.2 Question and conditions, part (b): synthetic catalogue, 10,000 to 1,000,000 triples

*Question.* How do loading, the first evaluation, queries and insertions grow with a synthetic catalogue of controversial works (about N/31 works, 10% controversial, half of the controversies conjectures)?

*Engine and mode.* Mode S of the catalogue is RDFS with SHACL shapes (a shape file with `sh:maxCount 1` on the shared world) and inconsistency checks, with no `owl:sameAs` rules. It is not the grid engine of Section 6.5, which adds the sameness rules. Only mode S is in the raw files. An earlier note records OWL Mini mode C at 10,000 triples as over 300 s at the first query, with no raw file, so it is not counted here.

*Conditions and build.* One JVM per cell, 8 processors, 16 GB heap, slicing on; caps of 100 s (10,000 triples), 240 s (100,000) and 400 s (1,000,000); five repetitions of each query and three of each insertion, of which the median is given; one-minute load 11.1, 4.6 and 4.2. The triple counts are those of the run files, which are 26 more than the generated files of Section 3.6 (10,108 for 10,082, 1,001,044 for 1,001,018). The raw files predate the later code that cut the cost of an insertion (Table 6.4-5).

**Table 6.4-3. The insertion steps and queries of the synthetic catalogue, as measured.**

| Step | What it does | Times per cell |
|---|---|---|
| load | reads and parses the TriG file and loads it | once |
| first query | the first SPARQL query, which evaluates the whole dataset | once |
| plain query | all statements of one plain work (no controversy) | 5 |
| controversy query | the card of one controversial work, and who holds which value of its contested property, in which world | 5 |
| list query | up to 100 pairs of worlds in disagreement, with their holders | 5 |
| count query | number of works per main author | 5 |
| d1 | a new plain work of 30 statements, then the first query on it | 3 |
| d2, d2s | a new controversial work with two worlds, believed (d2) or supposed (d2s) | 3 each |
| d3, d3s | a new controversy on an existing plain work: one world states a different value, believed or supposed | 3 each |
| d4 | a new negation: a world denies the first candidate of an existing controversy | 1 (failed) in the raw files |
| d5 | a report: a new world states what one scholar believes | in the development notes only, not in the raw files |
| d6 | a dependency: a new conjecture accepts another candidate of an existing controversy and states a date | in the development notes only, not in the raw files |
| d7 | a reply: a new world rejects an existing negation | in the development notes only, not in the raw files |


**Table 6.4-4. Raw measurements, earlier code state, mode S, 8 processors, misto dataset. Median of the repetitions, seconds. Ranges are in the raw files.**

| Triples in the run file | Load (s) | First query (s) | Controversy query (s) | List query (s) | Count query (s) | Insertion d1 (s) | d2 / d2s (s) | d3 / d3s (s) | d4 | Judged pairs found / expected | Heap peak, load / first query (MB) |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 10,108 | 0.039 | 0.354 | 0.003 | 0.001 | 0.001 | 0.068 | 0.054 / 0.048 | 0.048 / 0.046 | over the 100 s cap | 66/66 | 47 / 82 |
| 100,164 | 0.171 | 1.22 | 0.006 | – | – | – | – | – | – (the file has no insertion steps) | 646/646 | 122 / 262 |
| 1,001,044 | 1.61 | 9.38 | 0.028 | 0.004 | 0.014 | 7.63 | 7.42 / 7.44 | 7.56 / 7.63 | out of memory (16 GB heap) after 209 s | 6,215/6,215 | 1,172 / 2,159 |


The mixed file has 6,215 expected disagreements at 1,000,000 triples, with none missing and none extra. The 1,000,000-triple run has a peak heap of 2,159 MB in the first query and 4,956 MB in the largest insertion; the live heap stays at about 712–823 MB.

**Table 6.4-5. Later code, from the development notes; the raw files of these runs were not kept, so the values cannot be checked against files. Seconds, misto dataset, mode S. Each cell gives the value before the change and after it.**

| Case | Session 1 (before → after) | Session 2 (before → after) |
|---|---|---|
| 1,000,000 triples, first query | 10.0 → 5.90 | 9.40 → 6.10 |
| 1,000,000 triples, insertions d1–d3 (session 1) and d1–d5 (session 2) | 7.40–7.70 → 3.50–3.90 | 7.40–8.70 → 3.70–4.80 |
| 1,000,000 triples, insertions d4 and d5 | 7.40–8.90 → 4.50–4.60 | included in the row above |
| 1,000,000 triples, insertion d6 | 19.6–36.0 → 13.6–21.3 | → 14.6 |
| 1,000,000 triples, negation with a conjecture (`deniedIn`, supposes) | not measured | out of memory → 4.70 |
| 100,000 triples, negation with a conjecture (`deniedIn`, supposes) | not measured | over 100 → 0.30 |
| 100,000 triples, nested worlds, negation (`deniedIn`) | not measured | over 300 → 0.70–1.00 |
| 1,000,000 triples, nested worlds, first query | 360 → 331 | 365 → 133 |


Not solved: the insertion d6 at 1,000,000 triples stays above the 5 s target (14.6 s in session 2), and the nested-worlds case at 1,000,000 triples takes 133 s for the first query and runs out of memory at 20 GB in the second verification.

#### 6.4.3 What left memory or the cap

In the raw run, negation insertion d4 was over the 100 s cap at 10,000 triples and ran out of memory after 209 s at 1,000,000 (16 GB heap); the 100,000-triple file has no insertion steps and no closing line, its cause not recorded. In the later code the nested-worlds case at 1,000,000 triples ran out of memory at 20 GB in the second verification, and the negation with a conjecture, out of memory before the later code, ran in 4.70 s after it.

*Memory.* Heap peaks: 47 MB at 10,000 triples and 262 MB at 100,000 triples, both at load or first query; 1,172 MB at load and 2,159 MB at the first query at 1,000,000 triples; up to 4,956 MB in an insertion, against a 16 GB limit.

*Observations.* In the raw run the first query grows more slowly than the data: 100 times the triples (10,108 to 1,001,044) take 26 times the time (0.35 s to 9.38 s). Each insertion at 1,000,000 triples costs 7.4–7.8 s, nearly the whole first query. Negation insertions caused both failures of the raw run. The later code (Table 6.4-5, from development notes that cannot be checked against files) cut the first query to 6.1 s and the insertions to 3.7–4.8 s; the insertion d6 stays above the 5 s target.

### 6.5 Campaign 5: RDFS with SHACL and sameAs, against RDFS and the OWL engines

#### 6.5.1 Question and what was measured

*Question.* What can SHACL say about the OWL axioms of the dataset, and at what cost, against RDFS and the OWL engines on the same cases?

*Three things.* The **variant** is a `-shacl` data file, with each OWL axiom translated by hand and read by plain RDFS; it was **not run through the benchmark** (Section 6.5.5). The **grid engine**, RDFS + SHACL + sameAs, is the one measured: the original dataset, a file of shapes loaded after it, and RDFS plus the equality rules of `owl:sameAs`. Its raw cells are labelled `rdfsx` in the source, and this report calls them RDFS + SHACL + sameAs. Mode S of Section 6.4 is a different engine (no sameness rules).

*Conditions and statistic.* The same cases and dataset as the other engines. Mode A (inference only), B (plus closedFor) and C (plus inconsistency checks); sequential (one thread, slices of 150 statements, 6 GB) and parallel (8 workers, 16 GB, slicing on). Time is parse, load and first evaluation. A cell under five seconds has the median of its four measurements (the first grid run plus three repetitions); a longer cell has one measurement. Rounding to two decimals. Build of the first grid run (sequential and parallel runs, with three repetitions for cells under five seconds), Jena 5.1.0; one-minute load with a median of 2.9–3.7 by run and a maximum of 5.1. The OWL Full columns are from the Generator copy build, the same cells as Table 6.2-3.

**Table 6.5-1. What SHACL can and cannot say about the OWL axioms of the dataset.**

| OWL axiom in the dataset | Translation in the variant | Verdict |
|---|---|---|
| Functional property (main author, holder, creation year) | SPARQL shape: two different values, not linked by `owl:sameAs` | detects the conflict; does not deduce the identity that OWL would deduce |
| Inverse functional property (catalogue number) | SPARQL shape: two subjects with the same value, not linked by `owl:sameAs` | as above |
| Disjoint classes | target the first class, `sh:not` the second | detects an individual in both classes |
| Differentness in the shared schema | removed; undeclared entities are taken as different | a decision, not a translation |
| Differentness in a world, together with sameness | SPARQL shape on the pair | detects the conflict |
| Maximum cardinality 0 or cardinality 0 | `sh:maxCount 0` | detects the conflict |
| Maximum cardinality 1 | SPARQL shape: at most one distinct value not linked by sameness | detects the conflict |
| Minimum cardinality n | `sh:minCount n` | incompleteness under the open-world assumption only, never incoherence |
| Inverse, symmetric, transitive and equivalent properties | consequences written by hand: in both directions, copies, closures | not deduced; written by hand |
| Some-values-from over a one-member enumeration, has-value, all-values-from, one-member enumeration | the individuals get the property or the type, written by hand (has-value at 10,000 triples; all-values-from from 2,500, partial, see the note on premises in the variant) | written by hand |
| Identity deduced from functional or inverse functional properties | not translated | not compatible: the identity is not deduced |
| Restrictions and lists | removed after the consequences are written | not needed |


**Table 6.5-2. Seeded cases by type, compatible with the grid engine and not compatible (10,000 triples).**

| Type of seeded case | Cases | Compatible | Not compatible | Compatible, same cause as OWL / different cause |
|---|---|---|---|---|
| Inference (RDFS and sameness) | 20 | 5 | 15 | – |
| closedFor disagreement | 20 | 6 | 14 | – |
| OWL disagreement between two worlds | 20 | 20 | 0 | 10 / 10 |
| Delusional world | 20 | 20 | 0 | 10 / 10 |
| Total | 80 | 51 | 29 | 20 / 20 among the 40 contradiction cases |


Of the 40 inference and closedFor cases, 11 are compatible (four RDFS cases of each type and three sameness copies); the 29 others need constructs the grid engine lacks, such as inverse or symmetric properties, `hasValue`, `allValuesFrom` or identities deduced from functional properties. All 40 contradiction cases are compatible: 20 through the same cause as OWL, 20 through another (for example a count of values where OWL deduces an identity first).

#### 6.5.2 Correctness

**Table 6.5-3. Seeded cases judged in each mode: found / judged. Campaign 5, build of the first grid run; Full columns as in Section 6.2.** The sequential and the parallel runs of the same cell agree.

| Size | Mode | Judged | RDFS | RDFS + SHACL + sameAs | OWL Micro | OWL Mini | OWL Full |
|---|---|---|---|---|---|---|---|
| 2,500 | A | 5 | 5/5 | 5/5 | 5/5 | 5/5 | 5/5 |
| 2,500 | B | 10 | 10/10 | 10/10 | 10/10 | 10/10 | 10/10 |
| 2,500 | C | 20 | 20/20 | 20/20 | 20/20 | 20/20 | 18/20 |
| 5,000 | A | 10 | 10/10 | 10/10 | 10/10 | 10/10 | 10/10 |
| 5,000 | B | 20 | 20/20 | 20/20 | 20/20 | 20/20 | 20/20 |
| 5,000 | C | 40 | 40/40 | 40/40 | 40/40 | 40/40 | 38/40 |
| 10,000 | A | 20 | 20/20 | 20/20 | 20/20 | 20/20 | 20/20 |
| 10,000 | B | 40 | 40/40 | 40/40 | 40/40 | 40/40 | 40/40 |
| 10,000 | C | 80 | 80/80 | 80/80 | 80/80 | 80/80 | 78/80 |


*Cases found.* Of the 20, 40 and 80 seeded cases, in mode C RDFS finds 2, 4 and 8 and the grid engine 13, 25 and 51, all of them compatible. In mode A the grid engine finds 6, 12 and 25 (RDFS 1, 2 and 4); in mode B, 8, 15 and 31 (RDFS 2, 4 and 8). The raw cells record agreement, not cases found; these counts come from the comparison notes and are not checked here.

*Observations.* On the judged cases every engine agrees with the expected outcome in every mode, except OWL Full in mode C at each size, which misses the same two seeded cases as in Campaign 3. The judged agreement tells little on its own, because the expected outcome of an incompatible case is the RDFS one; the difference lies in what is found.

#### 6.5.3 Times, sequential and parallel

**Table 6.5-4. Wall-clock seconds (parse, load and first evaluation), sequential (seq, one thread, slices of 150 statements) and parallel (def8, 8 workers), for RDFS, RDFS + SHACL + sameAs and the OWL engines, in the same cells.** Statistic: median of the four measurements of the cell (the first grid run and three repetitions) for cells under five seconds, one measurement for longer cells, rounded to two decimals. OWL Full: the Generator copy build, as Table 6.2-3. † not in the raw files of the first grid run (Mini C at 2,500 and 5,000) or in the comparison notes.

| Size | Mode | seq RDFS | seq RDFS + SHACL + sameAs | seq OWL Micro | seq OWL Mini | seq OWL Full | def8 RDFS | def8 RDFS + SHACL + sameAs | def8 OWL Micro | def8 OWL Mini | def8 OWL Full |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 2,500 | A | 0.36 | 0.53 | 0.59 | 1.09 | 2.11 | 0.33 | 0.54 | 0.55 | 0.96 | 1.63 |
| 2,500 | B | 0.35 | 0.54 | 0.61 | 1.13 | 1.97 | 0.35 | 0.53 | 0.56 | 1.02 | 1.64 |
| 2,500 | C | 0.52 | 1.00 | 1.17 | 5.93 † | 8.01 | 0.46 | 0.99 | 0.86 | 5.43 † | 4.84 |
| 5,000 | A | 0.49 | 0.83 | 1.02 | 1.80 | 4.06 | 0.44 | 0.79 | 0.86 | 1.34 | 1.73 |
| 5,000 | B | 0.53 | 0.83 | 1.08 | 2.43 | 4.00 | 0.47 | 0.79 | 0.92 | 1.30 | 2.65 |
| 5,000 | C | 0.80 | 2.41 | 2.63 | 14.0 † | 21.0 | 0.68 | 2.34 | 1.70 | 13.1 † | 10.9 |
| 10,000 | A | 0.77 | 1.58 | 1.79 | 3.62 | 11.6 | 0.63 | 1.54 | 1.31 | 2.36 | 4.39 |
| 10,000 | B | 0.86 | 1.57 | 1.99 | 4.53 | 11.3 | 0.71 | 1.66 | 1.59 | 2.22 | 4.46 |
| 10,000 | C | 1.53 | 7.60 | 8.69 | 59.0 | 113 | 0.98 | 8.16 | 2.93 | 21.6 | 45.9 |


**Table 6.5-5. OWL Full, mode C, 10,000 triples, parallel (def8) and sequential, by series of runs of the comparison grid, with the code of each series (seconds).**

| Series of runs | Code | def8 | seq | Note |
|---|---|---|---|---|
| first | earlier code | 460 | not run | superseded by the later series |
| second | certified-union code | 206 | over 300 | |
| third | extended-confirmation code | 109 | 293 | |
| fourth, with the copy of the class `Generator` | Generator copy build, median of three | 45.9 | 113 | def8 runs: 86.9, 45.9, 43.2; seq runs: 107.6, 112.5, 119.6 |
| fourth, without the copy | Generator copy build, copy off, median of three | 67.6 | 204 | def8 runs: 231.8, 67.6, 63.2; seq runs: 173.3, 227.1, 203.8 |


The spread between series is wide for the same engine, cell and build line, so the single values of this table are not a stable estimate of the cost; the median of three in the fourth series is the most reliable of them.

**Table 6.5-6. Cost of the forms: time of RDFS + SHACL + sameAs divided by the time of RDFS, same size and mode, same run (Table 6.5-4).**

| Size | Mode | seq | def8 |
|---|---|---|---|
| 2,500 | A | 1.5 | 1.6 |
| 2,500 | B | 1.5 | 1.5 |
| 2,500 | C | 1.9 | 2.2 |
| 5,000 | A | 1.7 | 1.8 |
| 5,000 | B | 1.6 | 1.7 |
| 5,000 | C | 3.0 | 3.4 |
| 10,000 | A | 2.1 | 2.4 |
| 10,000 | B | 1.8 | 2.3 |
| 10,000 | C | 5.0 | 8.3 |


*Observations.* Sequentially the grid engine costs 1.5 to 2.1 times RDFS in modes A and B, and 5.0 times at 10,000 triples in mode C. In parallel the cost is higher, 8.3 times in mode C at 10,000 triples, because RDFS gains from eight workers and the grid engine does not (its times for one and eight workers are the same within noise). Its time in mode C grows from 1.00 s to 7.60 s between 2,500 and 10,000 triples. In parallel, mode C at 10,000 triples, OWL Micro takes 2.93 s, less than the grid engine's 8.16 s, and OWL Mini takes 21.6 s. OWL Full takes 206 s in the second series of the comparison grid and 45.9 s in the latest series (Table 6.5-5). No memory peak was recorded for these runs.

Against the DEC 1.0 RDFS hand-sliced run (Table 6.2-3, sequential), the grid engine is WORSE by the report's threshold (more than 10% and more than 0.1 s slower) in six of nine sequential cells: at 2,500, 5,000 and 10,000 triples in modes A and C (for example, 1.00 s against 0.61 s at 2,500 in mode C). The mode B cell at 2,500 triples is 0.05 s slower, which is EQUIVALENT, and the other two mode B cells are faster. No parallel comparison with the 1.0 is made for this engine, which is not in Table 6.2-3.

#### 6.5.4 Slicing with these rules

The grid engine's sameness rules include substitution in the predicate position. The slicer refuses every world with "rule same5: data atoms that share no node" (52 worlds at 2,500 triples; the logs record the same message at 5,000 and 10,000). With slicing refused, the answer and the time are the same with slicing on and off: 7.60 s with slicing and 7.59 s without it at 10,000 triples in mode C. Slicing neither helps nor harms this engine, and parallelism does not help either.

*Observations.* The cause is the substitution rule, not the slicing. The rule was kept because it is part of `owl:sameAs`, not tuned to the measurement; this is a limit, since the engine cannot use the automatic slicing of the others. Without the rule, 2,500 and 5,000 triples were sliced in an earlier check, not measured again.

#### 6.5.5 Which of the two things was measured

*What was measured.* The SHACL variant was not run through the benchmark. An external validator checked it at 10,000 triples: 13 of 20 OWL inferences where they belong, 4 left to RDFS, 3 identity cases out; 18 of 20 contradictions as a new violation, 2 not seen as a pair; 20 of 20 delusional worlds. Its cost is unknown. The grid engine is the one measured (Tables 6.5-3, 6.5-4 and 6.5-6).

An earlier measurement (2.1 s and 7.8 s at 5,000 and 10,000 triples in mode C), made before the sameness-substitution rule was added, is not used. Table 6.5-4 gives the figures with the rule (2.41 s at 5,000 and 7.60 s at 10,000). The raw cell at 10,000 triples records 8.3 s on the outer clock, which includes the JVM start.

## 7. Analysis and discussion

Each issue below states what the data show, with the table that holds the figures, then how we read them, then how sure we are. Statements are *measured* when they are read from a table, *deduced* when they are computed from measured values or from the design of the reasoner, and *hypothesis* when they were not tested. Results that cut against a reading are discussed in the issue to which they belong.

### 7.1 Correctness across campaigns

Measured: in modes A and B all judged outcomes agree, 2,300 of 2,300 and 2,240 of 2,240, over the nested, supplementary and seeded sets (Section 6.3.2). In mode C the agreement is 8,386 of 8,420. All 34 misses are in OWL Full, two in each finished run, and they are the same two seeded cases, F14 and F19, which Jena does not detect (Table 6.2-1). The nested, negation and circularity families agree wherever they finish (Tables 6.3-1 to 6.3-3); sliced answers contain every statement of the unsliced ones in 48 of 48 comparisons (Section 6.2). The 1.0 also missed F08 and F68, whose closed-predicate check depends on the order of the worlds (Table 6.1-2); the 2.0 found both.

On the seeded cases the two systems do not differ in correctness, apart from the 1.0's order effect. The more informative evidence concerns the new features. The first run of Campaign 3 exposed errors, fixed before the campaign run (Section 2).

We are highly confident that the reasoner returns the expected answers on these cases. Generality is more limited. The expectations were written by the team before each run, and an independent emulation disagreed in 4 of 320 cells at 10,000 triples (Section 3.3).


### 7.2 The progression of performance, from naive to 2.0

Table 7-1 puts the progression on one page, in mode C. Measured: the naive 1.0 did not finish OWL Mini or Full within 600 s at any size from 5,000 triples, and more memory and parallel trials did not change this (Tables 6.1-3 and 6.1-4). Hand slicing brought Mini at 10,000 triples to 69.0 s (Table 6.1-5); the 2.0 grid to 21.6 s; the campaign build, without the nested overlay, to 9.75 s (Tables 6.2-3 and 6.3-5).

**Table 7-1. Progression in mode C, from the naive 1.0 to the 2.0 campaign build (seconds).** Conditions differ and are not controlled; the columns show a trend, not a like-for-like series. ‡ fourth measure (median of three, cap 600 s). `>` over the cap. † first grid run, not repeated.

| Engine, size | Naive 1.0 (whole dataset) | 1.0 hand-sliced, parallel | 2.0 comparison grid, parallel | 2.0 campaign build, parallel, base data without overlay |
|---|---|---|---|---|
| OWL Micro, 10,000 | 275 ‡ | 7.71 | 2.93 | 4.19 |
| OWL Mini, 2,500 | 367 ‡ | 15.6 | 5.43 † | 2.02 |
| OWL Mini, 5,000 | >600 ‡ | 21.3 | 13.1 † | 3.45 |
| OWL Mini, 10,000 | >600 ‡ | 69.0 | 21.6 | 9.75 |
| OWL Full, 2,500 | 418 ‡ | 16.7 | 4.84 | 3.02 |
| OWL Full, 5,000 | >600 ‡ | 29.7 | 10.9 | 6.61 |
| OWL Full, 10,000 | >600 ‡ | 77.6 | 45.9 | 26.3 |


We read the gain as algorithmic, not infrastructural (deduced). The naive costs sat in the pairwise consistency checks, which grow with the square of the number of worlds; cutting removed most of them (Section 4.1). The 2.0 kept the cut inside the reasoner and reduced the remaining costs in steps (Table 4.2-1). Not every step helped: the exact fixed point for OWL made Mini in mode A at 10,000 triples slower, from 19.2 s to over 60 s (Table 6.2-6). In Table 7-1 every Mini and Full cell falls at each step; Micro at 10,000 triples does not, rising from 2.93 s in the grid to 4.19 s on the campaign build. For the size of each step we are less sure, because builds, loads and caps change between the rows of Table 6.2-2 (Section 5.10).

### 7.3 Comparison with DEC 1.0, including the weight of repeated loads

Measured, on the 36 cells both systems share, with the 1.0 hand-sliced. Sequentially the 2.0 is faster in 28 cells, equal in 5 and slower in 3; the three slower cells are all OWL Full in mode A, by factors of 1.9, 1.5 and 1.3. In parallel it is faster in all 36, 29 of them MUCH BETTER (Tables 6.2-3 and 6.2-5). The 1.0 needs three loads in mode B and four in mode C, because it keeps one `closedFor` declaration per subject (Section 5.5). Crediting it with one load in mode C changes seven sequential cells and raises its sequential WORSE count from three to six. The parallel classes do not change, except that the Mini cell at 10,000 triples is not comparable (Table 6.2-4).

Part of the mode B and C difference is the 1.0's architecture, a real cost for its users. Whether to credit one load is a choice, so both readings are reported: with the credit, 26 cells are faster, 4 equal and 6 worse. The comparison does not test the features the 1.0 cannot express (Section 4.2), does not compare memory, and does not use one Jena version (Section 5.3).

We are highly confident in the parallel direction, with one caveat: the 1.0 parallel reference may be pessimistic, which favours the 2.0 (Section 5.1). The sequential count is moderately reliable. The size of the ratios in modes B and C is low confidence, because it carries the load effect and the Jena difference.

### 7.4 What automatic slicing contributes, and why

Measured. At 10,000 triples the pair cut, which checks only pairs of worlds that some rule can link, was the largest single step in the ablation: OWL Micro in mode B fell from 44.9 s to 8.50 s, and in mode C from 45.4 s to 8.39 s (Table 6.2-6). On the nested dataset with OWL Mini at 5,000 triples, slicing alone gives 2.9 in mode C and 1.7 in mode A (Table 6.3-9). For the RDFS-with-SHACL engine slicing gives nothing: the sameness rule refuses every world, and the time is 7.60 s with slicing and 7.59 s without it (Section 6.5.4).

Deduced from the design: a cut is exact when no rule takes facts from two pieces, and its gain depends on how often rules link worlds. Where pair checks dominate, as in OWL modes B and C, the gain is large; where rules link everything, the cut is refused and the gain is zero. The cost gate answers the opposite risk, slicing that costs more than it saves: in the first grid run it made RDFS modes B and C slower (Table 4.2-1).

We are highly confident that slicing is correct on these data and helps the OWL cells in modes B and C. The size of each step is moderately reliable, since it comes from one ablation run and single runs. We cannot claim that the automatic cut matches a hand cut in quality.

### 7.5 Cost and scaling of nested worlds

Measured, at 10,000 triples in mode C, the nested overlay multiplies the time by 9.1 for RDFS, 13.6 for OWL Micro and 30.7 for OWL Mini (Table 6.3-5). For doxastic worlds depth is nearly free: from one to eight levels the time stays between 3.38 and 3.58 s (Table 6.3-7). Width costs more: eight doxastic references take 15.3 s, against 3.76 s for two (Table 6.3-8). The sharpest contrast is four conjectural references: 255 s when the worlds differ in content and 14.3 s when they are identical, although both produce 6,468 generated occurrences. OWL Full in mode C with the overlay did not finish within the cap on the campaign build, nor within 3,600 s in the campaign build repeat; after the three corrections it took 777 s and 977 s, with 80 of 80 nested cases agreeing (Table 6.3-12).

Measured: the ordering. Conjectures cost more than beliefs, width more than depth, and identical content much less than distinct content at the same count. Deduced from the design: a conjectural world receives reality, so reality is computed again inside it, and occurrences grow with depth (Section 6.3.4). The contrast suggests that cost follows distinct computed results, not occurrences alone. That identical closures are shared is a hypothesis, since the cost per closure was not measured. For OWL Full the diagnosis names three repeated costs: invented node names that make identical worlds look different, re-reading of clean pieces, and re-checking reality for every world (Section 6.3.7).

We are highly confident of the ordering, which comes from one build and one load class. For OWL Full with nested worlds, only the order of magnitude is reliable: more than an hour before the corrections, 13 to 16 minutes after them.

### 7.6 Worlds or triples: what drives the time

Measured, in three steps. On the 5,000-triple base, inert triples that touch no world give ratios of 1.00 at +5,000, 1.15 at +25,000 and 2.54 at +125,000 (Table 6.4-1). At an equal number of added triples, similar worlds cost far more than inert triples: ratios of 2.14, 7.65 and 23.1 against 0.97, 0.99 and 1.04 (Table 6.4-2). Identical copies are nearly free, from 0.92 to 1.14 (Table 6.4-1). On the synthetic catalogue, the first query grows 26-fold, from 0.35 s to 9.38 s, for a 100-fold growth from 10,108 to about one million triples (Table 6.4-4). The insertion of a dependency at one million triples is the one step still above the 5 s target: d6, a conjecture that accepts another candidate of an existing controversy and states a date, takes 14.6 s (Tables 6.4-3 and 6.4-5).

For this dataset and shape of worlds, interacting worlds drive the time more than triples do. Inert triples cost little, but not nothing: at +125,000 they cost a clear factor. The catalogue cannot separate the two drivers. Hypothesis, not tested on the catalogue: its cost follows its disputed works rather than its plain triples.

We are highly confident of the controlled part, with repeated runs on one base and one build. The copies result is moderately reliable, since it rests on one base. The catalogue attribution is low confidence. Part (b) comes from an earlier code state; its later values (Table 6.4-5) come from development notes without files.

### 7.7 Expressiveness against cost: which engine for which use

Measured, at 10,000 triples in sequential mode C: 1.53 s for RDFS, 8.69 s for OWL Micro, 59.0 s for OWL Mini and 113 s for OWL Full. In parallel the figures are 0.98, 2.93, 21.6 and 45.9 s (Table 6.2-3). Deduced from Table 3-2 by summing its rows: the weakest engine that detects each seeded case is RDFS for 8 of the 80, Micro for 24, Mini for 24 and Full for 24. The RDFS-with-SHACL engine costs 5.0 times RDFS sequentially and 8.3 times in parallel (Table 6.5-6). It is 7.8 times faster than OWL Mini sequentially and 2.6 times faster in parallel, but slower than OWL Micro in parallel (Table 6.5-4). It is compatible with 51 of the 80 seeded cases and finds all of them (Tables 6.5-2 and 6.5-3).

The SHACL variant does not deduce identities, inverse or symmetric properties, or closures; they must be written into the data (Table 6.5-1). As a rule, use the cheapest engine that expresses the axioms the data need. RDFS suffices for `closedFor` disagreements. OWL Micro and Mini are needed for disagreements found through OWL. OWL Full, at about twice Mini's cost (113 s against 59.0 s sequentially), is needed only where its constructs are needed.

We are highly confident of the costs, measured on one machine. Coverage is moderately reliable: the seeded cases were built around OWL constructs, so 51 of 80 reflects the test design more than the approach.

Against the DEC 1.0 RDFS hand-sliced run, the RDFS-with-SHACL engine is WORSE by the report's threshold in six of nine sequential cells (Section 6.5.3). The seventh, mode B at 2,500 triples, is 0.05 s slower and EQUIVALENT.

### 7.8 Stability of the measurements

The same cells gave different times across builds and loads. Mini in mode C at 10,000 triples on the base took 21.6 s in parallel in the comparison grid and 9.75 s on the campaign build (Table 6.2-2). Parallel Full at 10,000 went through 460, 206, 109, 45.9 and 26.3 s across builds, and 29.0 s in the reduced-identities repeat (Tables 6.2-2 and 6.5-5). Three runs of one cell gave 86.9, 45.9 and 43.2 s (Table 6.5-5). Nested Full in mode C took over 600 s, then over 3,600 s on the same build with nothing else running, and 777 s and 977 s after the corrections (Table 6.3-12).

The stable results are the large ones. Differences of an order of magnitude hold across builds: nested against base Full, or the naive 1.0 against the 2.0 on Mini (over 600 s against 9.75 to 21.6 s). Differences near a threshold do not. The parallel Full mode A cell at 10,000 triples is BETTER, by 10.04% of the 1.0 time, just above the 10% threshold (Section 5.12). The spread between repeated runs is up to 14.5% in the nested campaign (Section 6.3.3), and two to four times for the OWL Full cells of the comparison grid (Table 6.5-5). Hypothesis, not yet explained: the two JIT regimes of Section 5.9 (nine runs at 77 to 83 s and nine at 25 to 36 s for one validation) are the main source of the Full spread.

We are highly confident that the ordering of large effects holds. Single values of OWL Full, and differences below about a factor of two, are low confidence.

The reduced-identities change gives mixed results. In one run under high load it is worse, at 237 s against 130 s, though its "with" run started under a load peak; in three runs it is better, at 29.0 s against 37.9 s (Table 6.2-7). It is not established as a gain.

### 7.9 Threats to validity

The conditions that may have distorted the results, with their size and direction, are in Section 5 and Table 5-1, and are not repeated here. Each bears on one conclusion. The sequential ratios against the 1.0 depend on the Jena versions and on the single-load question (Section 7.3). The parallel ratios depend on a 1.0 reference that may be pessimistic (Section 7.3). Nested OWL Full times depend on build and load (Section 7.8). Capped cells are lower bounds, which censor both systems. The scale conclusions cover one dataset family and mode S at one million triples (Section 5.14).

## 8. Conclusions

The reasoner is correct where it was tested. All judged outcomes agree in modes A and B, 2,300 of 2,300 and 2,240 of 2,240, and 8,386 of 8,420 in mode C. The only misses are two Jena cases in OWL Full, which DEC 1.0 shares (Section 6.3.2; Table 6.2-1; Section 7.1).

On the shared cells it is faster than DEC 1.0. In parallel it is faster in all 36 cells. Sequentially it is faster in 28, and its three slower cells are all OWL Full in mode A, by factors of 1.3 to 1.9. Part of the OWL advantage in mode C comes from the repeated loads of DEC 1.0; crediting one load in mode C (mode B is not computed this way) leaves 26 of 36 sequential cells faster (Tables 6.2-3 to 6.2-5; Section 7.3).

For OWL Mini in mode C at 10,000 triples, the time fell from over 600 s in the naive DEC 1.0 run to 69.0 s with hand slices, to 21.6 s in the 2.0 comparison grid, and to 9.75 s on the campaign build without the nested overlay (Table 7-1; Section 7.2).

Automatic slicing carries the gain in the OWL modes. The pair cut brought OWL Micro in mode B at 10,000 triples from 44.9 s to 8.50 s. It gives nothing where the rules link every world (Tables 6.2-6 and 6.3-9; Section 6.5.4; Section 7.4).

Nested worlds are judged correctly and cost measurably. At 10,000 triples in mode C, the nested overlay multiplies the time by 9.1 for RDFS, 13.6 for OWL Micro and 30.7 for OWL Mini. Conjectures, width and distinct results cost most, and identical content is cheap (Tables 6.3-5, 6.3-7 and 6.3-8; Section 7.5). OWL Full with nested worlds has no stable time: it did not finish within an hour before the corrections, and took 777 s and 977 s after them (Table 6.3-12; Section 7.8).

For these data shapes, worlds weigh more than triples. Inert triples cost little up to +25,000 and a factor of 2.54 at +125,000. Similar worlds cost 23.1 times the base at ten times the count, while identical copies cost almost nothing (Tables 6.4-1 and 6.4-2; Section 7.6). The one step of the scale runs still above its target is the dependency d6 at one million triples, at 14.6 s against 5 s (Tables 6.4-3 and 6.4-5).

The choice of engine trades expressiveness against cost. At 10,000 triples in sequential mode C, the times are 1.53 s for RDFS, 8.69 s for OWL Micro, 59.0 s for OWL Mini and 113 s for OWL Full (Table 6.2-3). RDFS with SHACL costs 5.0 times RDFS and is 7.8 times faster than OWL Mini sequentially. It covers 51 of the 80 seeded cases, but it does not deduce identities (Tables 6.5-2 to 6.5-6; Section 7.7).

Times must be read with their build. The same cell gave different times across builds and loads, and the OWL Full figures are ranges, not points. Large differences in ordering hold across builds (Section 7.8; Tables 6.2-2 and 6.5-5).

Nesting, negation and circularity are handled and tested; DEC 1.0 had no test for them (Section 2; Tables 6.3-1 to 6.3-3). Slicing is derived from the rules rather than written by hand; it is exact when no rule joins facts across pieces, and the sliced answers were complete in 48 of 48 comparisons (Section 4.2; Section 6.2). Reuse of computations cuts the cost of later changes: after a change in a leaf world, the first evaluation of the same configuration took 7.98 s and the change 4.55 s, where the change alone took 24.0 s without slicing and reuse (Table 6.3-10). At about one million triples of a synthetic catalogue, the RDFS-with-SHACL engine (mode S) answered the first query in 9.38 s in an earlier code state and found all 6,215 expected disagreements (Table 6.4-4).

The open work is, first, to repeat the measurements that moved most on the current build, after writing the reference down first; second, to explain the fast and slow regimes of OWL Full, which cause a spread of four to ten times, and to stop comparing OWL Full worlds that differ only in the names of invented nodes (Sections 5.9 and 6.3.7); third, to stop conjectural worlds from repeating reality in full, which is the main cost of conjectural nesting (Section 6.3.4); fourth, to bring the insertion of a dependency at one million triples under the 5 s target, now at 14.6 s, and to measure nested worlds at that size (Section 6.4.2; Table 6.4-5); last, to allow a long evaluation to be interrupted cleanly, which was not measured in this report.


## Data and scripts

The code of the reasoner and its automatic tests are in `src/` of this repository: `src/main` holds the reasoner, `src/test` the unit tests and the acceptance battery, with their fixtures and small datasets. The paintings dataset of DEC 1.0 (2,500, 5,000 and 10,000 triples, with the seeded cases and their expected answers) is in `evaluation/data`; the measurements in `evaluation/` are those of the 1.0 only.
