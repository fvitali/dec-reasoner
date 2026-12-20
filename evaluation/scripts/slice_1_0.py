#!/usr/bin/env python3
"""Slicing a mano per la 1.0 (E06-T005l): una fetta per componente connessa di opere.

Uso: python3 -I slice_1_0.py <dataset.nq> <cartella di uscita> [--closed-subject p1,p2,..] [--closed-object q1,..]
  <dataset.nq>: il .trig convertito con measure/Conv.java (una quad per riga).
  Uscita (cartella generata, non versionata): f<NNNN>.trig (una fetta), controls/*.trig (dichiarazioni di controllo), manifest.json, report.txt.

Regole (analisi di E06-T005k):
  opere      = soggetti di rdf:type ex:Painting nel grafo di default.
  mondo      = ogni grafo nominato che non sia lo S_Shared.
  mondi->opere: aboutWork del mondo o del suo Claim (Claim inWorld mondo), piu' le opere citate nelle triple del grafo.
  componente = unione delle opere che (1) compaiono nello stesso mondo, (2) sono legate da una tripla sameAs/differentFrom
               (in qualunque grafo, fuori dallo S_Shared), (3) hanno lo stesso soggetto di un predicato chiuso per oggetto
               (rdf:object dec:closedFor ex:sitter: stesso oggetto di ex:sitter), (4) sono legate da una tripla opera-opera qualunque.
  fetta      = l'intero S_Shared; le dichiarazioni dec (triple con predicato o oggetto in dec:, quelle dei predicati
               doxastici/epistemici e del mondo condiviso); i fatti della realta' delle opere della componente (e i loro nodi
               Claim, Gruppo, mondo); i grafi dei suoi mondi; le righe believes/establishes che citano i suoi mondi;
               gli individui menzionati (chiusura: tutte le loro triple di default e, a catena, quelle degli individui
               a cui puntano: citta' -> paese). Le triple su opere di altre componenti non si portano.
  caricamenti per fetta (la 1.0 ricorda un solo `rdf:subject dec:closedFor` per passata, vedi README del bench):
     A  nessuna dichiarazione di controllo
     B  un caricamento per predicato chiuso per soggetto (ciascuno con la SOLA sua dichiarazione), piu' uno per ogni
        predicato chiuso per oggetto che compaia nella fetta
     C  i caricamenti di B piu' uno con `[] dec:checkInconsistencies true`
  Il manifest elenca anche i caricamenti B "inutili per costruzione" (nessun termine collegato al predicato nella fetta
  fuori dallo S_Shared): non sono tolti, la misura puo' decidere (--prune del lettore).
"""
import collections, json, os, re, sys

EX = "http://example.org/renaissance/"
DECNS = "http://w3id.org/conjectures/"
RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
RDFS = "http://www.w3.org/2000/01/rdf-schema#"
OWL = "http://www.w3.org/2002/07/owl#"
HEAD = ("@prefix dec: <%s> .\n@prefix ex: <%s> .\n@prefix rdf: <%s> .\n" % (DECNS, EX, RDF))


def u(x):
    return "<%s>" % x


def parse_line(line):
    """Una riga N-Quads -> (s, p, o, g) con i nodi nella forma testuale N-Quads (g None = grafo di default)."""
    m = re.match(r"(\S+) (\S+) ", line)
    s, p, rest = m.group(1), m.group(2), line[m.end():]
    if rest.startswith('"'):
        i = 1
        while rest[i] != '"' or rest[i - 1] == "\\":
            i += 1
        j = i + 1
        m2 = re.match(r"(@[A-Za-z0-9-]+|\^\^<[^>]*>)?", rest[j:])
        j += m2.end()
        o, tail = rest[:j], rest[j:].strip()
    else:
        o, _, tail = rest.partition(" ")
        tail = tail.strip()
    g = None if tail == "." else tail[:-1].strip()
    return s, p, o, g


class UF:
    def __init__(self):
        self.p = {}

    def find(self, x):
        self.p.setdefault(x, x)
        while self.p[x] != x:
            self.p[x] = self.p[self.p[x]]
            x = self.p[x]
        return x

    def union(self, a, b):
        self.p[self.find(a)] = self.find(b)


def is_iri(x):
    return x.startswith("<")


def make(nq, out, closed_subject, closed_object):
    quads = [parse_line(l.rstrip("\n")) for l in open(nq, encoding="utf-8") if l.strip()]
    quads = list(dict.fromkeys(quads))
    TYPE, PAINTING = u(RDF + "type"), u(EX + "Painting")
    SAME, DIFF = u(OWL + "sameAs"), u(OWL + "differentFrom")
    ABOUT, INWORLD = u(EX + "aboutWork"), u(EX + "inWorld")
    D = [(s, p, o) for s, p, o, g in quads if g is None]
    shared = [x for s, p, o, g in quads if g is None and p == TYPE and o == u(DECNS + "sharedWorld") for x in [s]]
    assert len(shared) == 1, shared
    SS = shared[0]
    graphs = collections.OrderedDict()
    for s, p, o, g in quads:
        if g is not None:
            graphs.setdefault(g, []).append((s, p, o))
    worlds = [g for g in graphs if g != SS]
    works = sorted({s for s, p, o in D if p == TYPE and o == PAINTING})
    workset = set(works)
    # predicati dichiarati (believes, establishes, ...): soggetto con rdf:type dec:...Predicate
    epi_preds = {s for s, p, o in D if p == TYPE and o.startswith("<" + DECNS) and o.endswith("Predicate>")}
    # --- mondo -> opere
    claim_world, claim_work, world_work = {}, collections.defaultdict(set), collections.defaultdict(set)
    for s, p, o in D:
        if p == INWORLD:
            claim_world[s] = o
        if p == ABOUT:
            claim_work[s].add(o)
    wset = set(worlds)
    for c, ws in claim_work.items():
        if c in wset:
            world_work[c] |= ws
        if c in claim_world:
            world_work[claim_world[c]] |= ws
    for g in worlds:
        for s, p, o in graphs[g]:
            for x in (s, o):
                if x in workset:
                    world_work[g].add(x)
    # --- componenti
    uf = UF()
    for w in works:
        uf.find(w)
    link_why = collections.Counter()
    for g, ws in world_work.items():
        ws = sorted(ws)
        for a in ws[1:]:
            uf.union(ws[0], a)
        if len(ws) > 1:
            link_why["stesso mondo"] += 1
    for s, p, o, g in quads:
        if g == SS:
            continue
        if p in (SAME, DIFF) and s in workset and o in workset:
            uf.union(s, o)
            link_why["sameAs/differentFrom"] += 1
        elif s in workset and o in workset:
            uf.union(s, o)
            link_why["tripla opera-opera"] += 1
    for q in closed_object:
        by = collections.defaultdict(set)
        for s, p, o, g in quads:
            if p == u(EX + q) and g != SS and s in workset:
                by[o].add(s)
        for o, ss in by.items():
            ss = sorted(ss)
            for a in ss[1:]:
                uf.union(ss[0], a)
            if len(ss) > 1:
                link_why["soggetto chiuso per oggetto (%s)" % q] += 1
    comp_of_work = {w: uf.find(w) for w in works}
    comps = collections.defaultdict(list)
    for w, c in comp_of_work.items():
        comps[c].append(w)
    comp_ids = sorted(comps, key=lambda c: (-len(comps[c]), c))
    cname = {c: "f%04d" % (i + 1) for i, c in enumerate(comp_ids)}
    # mondo -> componenti (un mondo senza opere non esiste nei dati: se capita, va in tutte e lo si segnala)
    world_comp = {}
    orphan_worlds = []
    for g in worlds:
        cs = {comp_of_work[w] for w in world_work.get(g, ())}
        if len(cs) == 1:
            world_comp[g] = next(iter(cs))
        elif not cs:
            orphan_worlds.append(g)
        else:
            raise SystemExit("mondo su piu' componenti (errore di unione): " + g)
    # --- assegnazione delle triple di default
    dec_decl = [t for t in D if t[1].startswith("<" + DECNS) or t[2].startswith("<" + DECNS) or t[0] in epi_preds or t[0] == SS]
    dec_set = set(dec_decl)
    special = set(worlds) | set(claim_world) | set(claim_work) | {SS}
    groups = collections.defaultdict(set)    # Gruppo -> componenti dei mondi che cita
    for s, p, o in D:
        if p in epi_preds and o in world_comp:
            groups[s].add(world_comp[o])
    node_comps = collections.defaultdict(set)  # nodo (opera, mondo, claim, gruppo) -> componenti
    for w in works:
        node_comps[w].add(comp_of_work[w])
    for g, c in world_comp.items():
        node_comps[g].add(c)
    for c_, ws in claim_work.items():
        for w in ws:
            node_comps[c_].add(comp_of_work[w])
        if c_ in claim_world and claim_world[c_] in world_comp:
            node_comps[c_].add(world_comp[claim_world[c_]])
    for gr, cs in groups.items():
        node_comps[gr] |= cs
    slices = {c: {"D": set(), "G": collections.defaultdict(set)} for c in comps}
    unassigned = []
    for t in D:
        s, p, o = t
        if t in dec_set:
            continue
        if p in epi_preds and o in world_comp:
            slices[world_comp[o]]["D"].add(t)
        elif s in node_comps:
            for c in node_comps[s]:
                slices[c]["D"].add(t)
        else:
            unassigned.append(t)   # individui: sotto
    for g in worlds:
        cs = [world_comp[g]] if g in world_comp else list(comps)
        for c in cs:
            slices[c]["G"][g] |= set(graphs[g])
    # --- individui menzionati (un livello, piu' i tipi dei loro oggetti)
    by_subj = collections.defaultdict(list)
    for t in unassigned:
        by_subj[t[0]].append(t)
    for c in comps:
        sl = slices[c]
        mention = set()
        for s, p, o in sl["D"]:
            for x in (s, o):
                mention.add(x)
        for g, ts in sl["G"].items():
            for s, p, o in ts:
                mention.add(s)
                mention.add(o)
        for s, p, o in graphs[SS]:
            pass
        todo = sorted(x for x in mention if x in by_subj and x not in workset)
        seen = set(todo)
        while todo:                       # chiusura sugli individui condivisi (citta' -> paese, ...)
            x = todo.pop()
            for t in by_subj[x]:
                if t[2] in workset and comp_of_work[t[2]] != c:
                    continue
                sl["D"].add(t)
                o = t[2]
                if is_iri(o) and o in by_subj and o not in workset and o not in seen:
                    seen.add(o)
                    todo.append(o)
    # --- controllo di copertura
    covered = set(dec_decl)
    for c in comps:
        covered |= slices[c]["D"]
    ds_default = set(D)
    miss_default = [t for t in D if t not in covered]
    miss_graph = []
    for g, ts in graphs.items():
        if g == SS:
            continue
        got = set()
        for c in comps:
            got |= slices[c]["G"].get(g, set())
        miss_graph += [(t, g) for t in ts if t not in got]
    # --- scrittura
    os.makedirs(out + "/controls", exist_ok=True)
    for q in closed_subject:
        open("%s/controls/closed-%s.trig" % (out, q), "w").write(HEAD + "rdf:subject dec:closedFor ex:%s .\n" % q)
    for q in closed_object:
        open("%s/controls/closedobj-%s.trig" % (out, q), "w").write(HEAD + "rdf:object dec:closedFor ex:%s .\n" % q)
    open(out + "/controls/check.trig", "w").write(HEAD + "[] dec:checkInconsistencies true .\n")
    related = related_terms(graphs[SS], closed_subject)
    manifest = {"source": os.path.basename(nq), "slices": []}
    total_triples = 0
    for c in comp_ids:
        sl = slices[c]
        d = sorted(set(dec_decl) | sl["D"])
        lines = ["{"] + ["  %s %s %s ." % t for t in d] + ["}"]
        lines += ["%s {" % SS] + ["  %s %s %s ." % t for t in graphs[SS]] + ["}"]
        n = len(d) + len(graphs[SS])
        for g in sorted(sl["G"]):
            lines += ["%s {" % g] + ["  %s %s %s ." % t for t in sorted(sl["G"][g])] + ["}"]
            n += len(sl["G"][g])
        open("%s/%s.trig" % (out, cname[c]), "w", encoding="utf-8").write("\n".join(lines) + "\n")
        total_triples += n
        text = "\n".join("%s %s %s" % t for t in sl["D"]) + "\n" + "\n".join("%s %s %s" % t for g in sl["G"] for t in sl["G"][g])
        loads_b = []
        prunable = []
        for q in closed_subject:
            loads_b.append(["closed-" + q])
            if not any(term in text for term in related[q]):
                prunable.append("closed-" + q)
        for q in closed_object:
            if u(EX + q) in text:
                loads_b.append(["closedobj-" + q])
        manifest["slices"].append({
            "id": cname[c], "file": cname[c] + ".trig", "works": [w[len("<" + EX):-1] for w in sorted(comps[c])],
            "worlds": sum(1 for g in worlds if world_comp.get(g) == c), "triples": n,
            "loads": {"A": [[]], "B": loads_b, "C": loads_b + [["check"]]}, "prunable_B": prunable})
    json.dump(manifest, open(out + "/manifest.json", "w"), indent=1)
    sizes = sorted((len(comps[c]) for c in comp_ids), reverse=True)
    tr = sorted((s["triples"] for s in manifest["slices"]), reverse=True)
    rep = ["dataset %s: %d quad (default %d, S_Shared %d, mondi %d)" % (os.path.basename(nq), len(quads), len(D), len(graphs[SS]), len(worlds)),
           "opere %d, componenti (fette) %d; opere per componente: max %d, mediana %d, singole %d" % (
               len(works), len(comps), sizes[0], sizes[len(sizes) // 2], sum(1 for x in sizes if x == 1)),
           "unioni (conteggio dei motivi): %s" % dict(link_why),
           "triple per fetta: min %d, mediana %d, max %d; somma %d (dataset %d: replicazione x%.1f)" % (
               tr[-1], tr[len(tr) // 2], tr[0], total_triples, len(quads), total_triples / len(quads)),
           "dichiarazioni dec replicate in ogni fetta: %d; S_Shared: %d" % (len(dec_decl), len(graphs[SS])),
           "mondi senza opere: %d" % len(orphan_worlds),
           "COPERTURA: triple di default non in alcuna fetta: %d; triple di grafi nominati non in alcuna fetta: %d" % (len(miss_default), len(miss_graph)),
           "caricamenti: A %d, B %d, C %d (dopo l'eventuale prune di B: %d)" % (
               len(comps), sum(len(s["loads"]["B"]) for s in manifest["slices"]), sum(len(s["loads"]["C"]) for s in manifest["slices"]),
               sum(len(s["loads"]["B"]) - len(s["prunable_B"]) for s in manifest["slices"]))]
    for t in miss_default[:20]:
        rep.append("  manca (default): %s %s %s" % t)
    for t, g in miss_graph[:20]:
        rep.append("  manca (%s): %s %s %s" % (g, *t))
    open(out + "/report.txt", "w").write("\n".join(rep) + "\n")
    print("\n".join(rep))
    return len(miss_default) + len(miss_graph)


def related_terms(ss_triples, closed_subject):
    """Per ogni predicato chiuso p: i termini che, se compaiono nei dati di una fetta, possono far nascere p per inferenza
    (p stesso e le proprieta' legate a p dagli assiomi dello S_Shared: subPropertyOf, equivalentProperty, inverseOf, a catena)."""
    links = collections.defaultdict(set)
    for s, p, o in ss_triples:
        if p in (u(RDFS + "subPropertyOf"), u(OWL + "equivalentProperty"), u(OWL + "inverseOf")):
            links[s].add(o)
            links[o].add(s)
    out = {}
    for q in closed_subject:
        seen, todo = set(), [u(EX + q)]
        while todo:
            x = todo.pop()
            if x not in seen:
                seen.add(x)
                todo += list(links[x])
        out[q] = seen | {"owl:onProperty %s" % x for x in seen} | {"<%sonProperty> %s" % (OWL, x) for x in seen}
    return out


if __name__ == "__main__":
    a = sys.argv[1:]
    nq, out = a[0], a[1]
    cs, co = ["mainAuthor", "commissionedBy", "conservationState"], ["sitter"]
    for i, x in enumerate(a):
        if x == "--closed-subject":
            cs = a[i + 1].split(",")
        if x == "--closed-object":
            co = a[i + 1].split(",")
    sys.exit(1 if make(nq, out, cs, co) else 0)
