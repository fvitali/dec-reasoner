#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Measurement of the DEC reasoner 1.0 on the seeded Wikidata datasets, in three groups; launched by ../run.sh. No LLM is involved.

Group "naive"     (g1): whole datasets, one trial at a time, JVM with 6 GiB, no parallelism.
Group "infra"     (g2): whole datasets, more memory per JVM, independent trials (size x engine x configuration) in parallel.
Group "optimized" (g3): infra + slices by connected components of artworks loaded by several Java processes in parallel,
                        S_Shared reduced per slice to the module of the slice terms, slices without worlds to compare loaded only in A.
Configurations: A inference only; B inference + closedFor (one load per closed predicate, each with its own declaration only, because the
1.0 remembers one `rdf:subject dec:closedFor` per pass); C = B + checkInconsistencies (one more load).
Engines: rdfs, micro, mini, full (the base reasoner of the 1.0). Correctness: the ASK observations of data/expected-e06-t005f.tsv.
Sub-commands (internal): job2 = one whole-dataset trial launched by the program; report = rebuild tables.md from the raw files.
"""
import argparse, collections, csv, datetime, importlib.util, json, os, re, shutil, signal, statistics, subprocess, sys, time, traceback

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import dec1  # noqa: E402
PKG = dec1.PKG


def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


p5l = _load("p5l", HERE + "/observe.py")
r5j = p5l.r5j
B = dec1.B
SIZES = ["2500", "5000", "10k"]
GROUPS = {"naive": 1, "infra": 2, "optimized": 3}
SZL = {"2500": "2,500", "5000": "5,000", "10k": "10,000"}
ENGINES = ["rdfs", "micro", "mini", "full"]
ENL = {"rdfs": "RDFS", "micro": "OWL Micro", "mini": "OWL Mini", "full": "OWL Full"}
VARS = ["A", "B", "C"]
VARL = {"A": "A solo inferenza", "B": "B inferenza + closedFor", "C": "C inferenza + closedFor + check"}
URI = {"rdfs": "http://jena.hpl.hp.com/2003/RDFSExptRuleReasoner", "micro": "http://jena.hpl.hp.com/2003/OWLMicroFBRuleReasoner",
       "mini": "http://jena.hpl.hp.com/2003/OWLMiniFBRuleReasoner", "full": "http://jena.hpl.hp.com/2003/OWLFBRuleReasoner"}
DATA = {"2500": "renaissance-wd-2500.trig", "5000": "renaissance-wd-5000.trig", "10k": "renaissance-wd-10k.trig"}
CLOSED = ["closed-mainAuthor", "closed-commissionedBy", "closed-conservationState"]
LOADS = {"A": [[]], "B": [[c] for c in CLOSED], "C": [[c] for c in CLOSED] + [["check"]]}
CTL = B + "/controls/"
CAP = 300
LANG_NS = ("http://www.w3.org/1999/02/22-rdf-syntax-ns#", "http://www.w3.org/2000/01/rdf-schema#", "http://www.w3.org/2002/07/owl#",
           "http://www.w3.org/2001/XMLSchema#", "http://w3id.org/conjectures/")
BASE_PORT = 3300
CLASSES_DIR = None


def now():
    return datetime.datetime.now().strftime("%Y-%m-%d %H:%M")


LOGF = None


def log(msg):
    line = "%s %s" % (datetime.datetime.now().strftime("%H:%M:%S"), msg)
    print(line, flush=True)
    if LOGF:
        LOGF.write(line + "\n")
        LOGF.flush()


def jdump(path, obj):
    tmp = path + ".tmp"
    with open(tmp, "w") as f:
        json.dump(obj, f, indent=1)
    os.replace(tmp, path)


def child_env(gc_threads=4):
    e = dict(os.environ)
    e["JAVA_TOOL_OPTIONS"] = (e.get("JAVA_TOOL_OPTIONS", "") + " -XX:ParallelGCThreads=%d -XX:ConcGCThreads=1" % gc_threads).strip()
    return e


# ---------------------------------------------------------------------------------------------------------------------
# Risorse
# ---------------------------------------------------------------------------------------------------------------------
def read_machine():
    """Total RAM and cores: Java OperatingSystemMXBean, fallback python sysconf."""
    try:
        r = subprocess.run([dec1.JAVA, HERE + "/SysInfo.java"], capture_output=True, text=True, timeout=60)
        ram, cores = r.stdout.strip().split("\n")[-1].split()
        return int(ram), int(cores), "java OperatingSystemMXBean"
    except Exception:
        return os.sysconf("SC_PHYS_PAGES") * os.sysconf("SC_PAGE_SIZE"), os.cpu_count(), "python sysconf"


def plan_resources(ram, cores):
    gib = ram / 2 ** 30
    usable = max(4.0, gib - 3)                       # margine per il sistema, python e la cache dei file
    heavy = max(2, int((usable - 3) // 2) - 1)       # due prove pesanti insieme piu' una leggera
    xmx = {"mini": heavy, "full": heavy, "micro": max(2, round(0.6 * heavy)), "rdfs": max(1, round(0.4 * heavy))}
    shard_xmx = 2
    return {"ram_gib": round(gib, 1), "budget_gib": round(usable, 1), "cores": cores, "max_proc": max(2, cores - 2),
            "xmx_gib": xmx, "reserve_gib": {k: v + 1 for k, v in xmx.items()},
            "shards": max(1, min(cores - 2, int(usable // (shard_xmx + 0.4)))), "shard_xmx_gib": shard_xmx}


# ---------------------------------------------------------------------------------------------------------------------
# Gruppo 2: una prova = taglia x motore x configurazione, dataset intero, una JVM Fuseki per caricamento
# ---------------------------------------------------------------------------------------------------------------------
class PSrv(r5j.Srv):
    """Fuseki of the 1.0; shutdown with escalation (TERM, then KILL) and peak RSS from wait4."""

    def stop(self):
        if self.proc.poll() is None:
            self.proc.terminate()
        t = time.time()
        pid = self.proc.pid
        self.rss_mb = None
        while True:
            try:
                p, st, ru = os.wait4(pid, os.WNOHANG)
            except ChildProcessError:
                break
            if p:
                self.rss_mb = ru.ru_maxrss / dec1.RSS_DIV
                break
            if time.time() - t > 15:
                try:
                    os.kill(pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
                t = time.time() + 1000
            time.sleep(0.1)
        self.proc.returncode = 0
        if self.proc in dec1._children:
            dec1._children.remove(self.proc)
        self.out.close()


def job2(a):
    size, engine, var, cap = a.size, a.engine, a.var, a.cap
    rows = r5j.cases(size)
    work = a.work
    os.makedirs(work, exist_ok=True)
    cfg = p5l.config_for(engine, work)
    data = open(B + "/" + DATA[size], "rb").read()
    q1 = open(dec1.QDIR + "/q01-paintings-per-museum.rq").read()
    rec = {"group": a.group, "size": size, "engine": engine, "variant": var, "cases": len(rows), "loads": [], "load_s": 0.0, "rss_mb": 0.0,
           "xmx_gib": a.xmx, "cap_s": cap, "loadavg_start": os.getloadavg(), "started": time.time()}
    t0 = time.time()
    merged, first, pairs = {}, None, set()
    for ld in LOADS[var]:
        payload = data + b"\n" + b"".join(open(CTL + c + ".trig", "rb").read() for c in ld)
        left = cap - (time.time() - t0)
        if left < 3:
            rec["over_cap"] = True
            break
        srv = PSrv(cfg, a.port, work, xmx="%dg" % a.xmx)
        try:
            try:
                dt = srv.post_data(payload, timeout=left)
            except Exception as e:
                if "timed out" in str(e):
                    rec["over_cap"] = True
                    rec["load_s"] = time.time() - t0
                    break
                raise
            rec["load_s"] += dt
            rec["loads"].append(round(dt, 2))
            if first is None:
                first = srv.query(q1, timeout=max(5, cap - (time.time() - t0)))[0]
                rec["first_s"] = first
            obs = p5l.observe(srv, rows, cap + 30, t0)
            for k, v in obs.items():
                m = merged.setdefault(k, {})
                for kk, vv in v.items():
                    m[kk] = m.get(kk, False) or vv
            pairs |= {tuple(x) for x in dec1.rows_of(srv.query(dec1.Q_DISAGREE_ALL, timeout=60)[1])}
            rec["worlds"] = dec1.num(srv.query(dec1.Q_GRAPHS, timeout=60)[1])
        except Exception as e:
            rec.setdefault("errors", []).append((type(e).__name__ + ": " + str(e))[:200])
        finally:
            time.sleep(0.2)
            srv.stop()
            rec["rss_mb"] = max(rec["rss_mb"], srv.rss_mb or 0)
            try:
                if "OutOfMemoryError" in open(os.path.join(work, "fuseki.log"), errors="replace").read():
                    rec["oom"] = True
            except OSError:
                pass
    rec["pairs"] = len({tuple(sorted(p)) for p in pairs})
    if not rec.get("over_cap") and not rec.get("errors"):
        rec["verdict"] = verdicts(rows, merged, engine)
    rec["wall_s"] = time.time() - t0
    rec["finished"] = time.time()
    jdump(a.out, rec)


def verdicts(rows, merged, engine):
    res = []
    for r in rows:
        if r["id"] not in merged:
            continue
        ef, got, good = p5l.verdict(r, merged[r["id"]], engine)
        res.append({"id": r["id"], "tipo": r["tipo"], "gradino": r["gradino"], "atteso": ef, "osservato": got, "ok": good})
    return res


def sched_order(jobs):
    ew = {"rdfs": 1, "micro": 3, "mini": 9, "full": 10}
    sw = {"2500": 1, "5000": 2, "10k": 4}
    vw = {"A": 1, "B": 2, "C": 3}
    return sorted(jobs, key=lambda j: -(ew[j["engine"]] * sw[j["size"]] * vw[j["var"]]))


def naive_resources():
    """Group naive: one trial at a time, 6 GiB for every engine."""
    return {"max_proc": 1, "budget_gib": 1000.0, "xmx_gib": {e: 6 for e in ENGINES}, "reserve_gib": {e: 7 for e in ENGINES}}


def run_group2(ctx, g=2):
    """Whole-dataset trials: g=1 naive (one at a time, 6 GiB), g=2 infra (more memory, parallel)."""
    res, out, work = (naive_resources() if g == 1 else ctx["res"]), ctx["out"], ctx["work"]
    jobs = [{"size": s, "engine": e, "var": v} for s in ctx["sizes"] for e in ctx["engines"] for v in ctx["vars"]]
    for j in jobs:
        j["xmx"] = res["xmx_gib"][j["engine"]]
        j["reserve"] = res["reserve_gib"][j["engine"]]
        j["name"] = "g%d-%s-%s-%s" % (g, j["size"], j["engine"], j["var"])
    pending = sched_order(jobs)
    running, free_slots = [], list(range(res["max_proc"]))
    t_start = time.time()
    log("group %s: %d trials, memory budget %.0f GiB, max processes %d" % ("naive" if g == 1 else "infra", len(jobs), res["budget_gib"], res["max_proc"]))
    while pending or running:
        used = sum(r["job"]["reserve"] for r in running)
        for j in list(pending):
            if len(running) < res["max_proc"] and used + j["reserve"] <= res["budget_gib"] and free_slots:
                slot = free_slots.pop(0)
                cmd = [sys.executable, "-I", HERE + "/measure.py", "job2", "--size", j["size"], "--engine", j["engine"], "--var", j["var"],
                       "--port", str(BASE_PORT + slot), "--work", "%s/%s" % (work, j["name"]), "--xmx", str(j["xmx"]), "--cap", str(ctx["cap"]), "--group", str(g),
                       "--out", "%s/%s.json" % (out, j["name"])]
                os.makedirs(out + "/logs", exist_ok=True)
                lf = open("%s/logs/%s.log" % (out, j["name"]), "w")
                p = subprocess.Popen(cmd, stdout=lf, stderr=subprocess.STDOUT, start_new_session=True, env=child_env() if g == 2 else dict(os.environ))
                running.append({"job": j, "p": p, "slot": slot, "t": time.time(), "lf": lf})
                used += j["reserve"]
                pending.remove(j)
                log("  start %s (Xmx %d g, slot %d, running %d)" % (j["name"], j["xmx"], slot, len(running)))
        for r in list(running):
            code = r["p"].poll()
            hard = time.time() - r["t"] > ctx["cap"] + 240
            if code is None and hard:
                os.killpg(r["p"].pid, signal.SIGKILL)
                r["p"].wait()
                code = -9
            if code is not None:
                running.remove(r)
                free_slots.append(r["slot"])
                r["lf"].close()
                jp = "%s/%s.json" % (out, r["job"]["name"])
                if not os.path.exists(jp):
                    jdump(jp, {"group": g, "size": r["job"]["size"], "engine": r["job"]["engine"], "variant": r["job"]["var"],
                               "errors": ["process ended without a result (code %s%s)" % (code, ", killed by the program" if hard else "")],
                               "load_s": 0.0, "wall_s": time.time() - r["t"], "rss_mb": 0.0})
                try:
                    shutil.rmtree("%s/%s" % (work, r["job"]["name"]), ignore_errors=True)
                except OSError:
                    pass
                log("  end %s after %.0f s" % (r["job"]["name"], time.time() - r["t"]))
        time.sleep(0.5)
    return time.time() - t_start


# ---------------------------------------------------------------------------------------------------------------------
# Gruppo 3: fette, modulo di S_Shared, fette senza mondi da confrontare solo in A, fette in parallelo su piu' processi
# ---------------------------------------------------------------------------------------------------------------------
IRI = re.compile(r"<([^<>\s]+)>")


def split_shared(text):
    """(prima, righe di S_Shared, dopo, iri di S_Shared)."""
    m = re.search(r"^<([^<>\s]+/S_Shared)> \{\n(.*?)^\}\n", text, re.M | re.S)
    if not m:
        raise SystemExit("S_Shared not found in the slice")
    return text[:m.start(2)], m.group(2).split("\n")[:-1], text[m.end(2):], m.group(1)


def is_lang(iri):
    return iri.startswith(LANG_NS)


def shared_module(lines, terms):
    """Modulo sintattico di S_Shared per i termini `terms`: gli assiomi (triple, unite se condividono un nodo blank) la cui
    firma tocca i termini della fetta, con chiusura transitiva (i termini degli assiomi tenuti entrano nei termini);
    gli assiomi senza termini di dominio (solo vocabolario rdf/rdfs/owl/dec) si tengono."""
    triples = []
    for ln in lines:
        s, p, o, g = shared_parse(ln)
        triples.append((ln, s, p, o))
    parent = list(range(len(triples)))

    def find(x):
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x
    bn = {}
    for i, (_, s, p, o) in enumerate(triples):
        for x in (s, o):
            if x.startswith("_:"):
                if x in bn:
                    parent[find(i)] = find(bn[x])
                else:
                    bn[x] = i
    units = collections.defaultdict(list)
    for i in range(len(triples)):
        units[find(i)].append(i)
    sig = {}
    for u, idx in units.items():
        sg = set()
        for i in idx:
            for x in triples[i][1:]:
                if x.startswith("<") and not is_lang(x[1:-1]):
                    sg.add(x[1:-1])
        sig[u] = sg
    T = set(terms)
    kept = set()
    changed = True
    while changed:
        changed = False
        for u, sg in sig.items():
            if u not in kept and (not sg or sg & T):
                kept.add(u)
                T |= sg
                changed = True
    keep_idx = sorted(i for u in kept for i in units[u])
    return [triples[i][0] for i in keep_idx]


def shared_parse(line):
    sp = _slice_mod.parse_line(line.strip())
    return sp


_slice_mod = None


def ensure_slices(size):
    """generated/slices/<size>/ (slices, controls, manifest.json); built from the whole dataset with Conv.java + slice_1_0.py the first time."""
    sd = "%s/generated/slices/%s" % (PKG, size)
    if os.path.exists(sd + "/manifest.json"):
        return sd
    os.makedirs(sd, exist_ok=True)
    nq = "%s/generated/%s.nq" % (PKG, size)
    log("slicing %s: converting %s to N-Quads and cutting the slices (first time only)" % (size, DATA[size]))
    c = subprocess.run([dec1.JAVA, "-cp", dec1.classpath(), HERE + "/Conv.java", B + "/" + DATA[size], nq], capture_output=True, text=True)
    if c.returncode:
        raise RuntimeError("Conv.java failed: " + c.stderr[-400:])
    c = subprocess.run([sys.executable, "-I", HERE + "/slice_1_0.py", nq, sd], capture_output=True, text=True)
    if not os.path.exists(sd + "/manifest.json"):
        raise RuntimeError("slice_1_0.py failed: " + (c.stdout + c.stderr)[-400:])
    os.remove(nq)
    return sd


def prepare_slices(ctx, size):
    """Legge le fette di una taglia, calcola il modulo di S_Shared, classifica (servono controlli?) e assegna i casi."""
    global _slice_mod
    if _slice_mod is None:
        _slice_mod = _load("slice10", HERE + "/slice_1_0.py")
    sd = ensure_slices(size)
    man = json.load(open(sd + "/manifest.json"))
    rows = r5j.cases(size)
    mdir = "%s/modules/%s" % (ctx["work"], size)
    os.makedirs(mdir, exist_ok=True)
    ctl_terms = set()
    for c in CLOSED + ["check"]:
        ctl_terms |= set(IRI.findall(open(sd + "/controls/%s.trig" % c).read()))
    ctl_terms |= {"http://example.org/renaissance/" + x for x in ("mainAuthor", "commissionedBy", "conservationState", "sitter")}
    sl_list, stats = [], {"size": size, "slices": 0, "shared_before": [], "shared_after": []}
    for sl in man["slices"]:
        text = open(sd + "/" + sl["file"], encoding="utf-8").read()
        cases = p5l.slice_cases(rows, text)
        pre, lines, post, _ = split_shared(text)
        terms = set(IRI.findall(pre)) | set(IRI.findall(post)) | ctl_terms
        terms = {t for t in terms if not is_lang(t)}
        kept = shared_module(lines, terms)
        mpath = "%s/%s.trig" % (mdir, sl["id"])
        with open(mpath, "w", encoding="utf-8") as f:
            f.write(pre + "".join(k + "\n" for k in kept) + post)
        needs = sl["worlds"] >= 2 or any(c["tipo"] in ("T2", "T3", "T4") for c in cases)
        closed = [x[0] for x in sl["loads"]["B"] if x[0] in CLOSED and x[0] not in sl.get("prunable_B", [])]
        sl_list.append({"id": sl["id"], "triples": sl["triples"], "worlds": sl["worlds"], "full": sd + "/" + sl["file"], "module": mpath,
                        "cases": cases, "needs": needs, "closed": closed, "shared_before": len(lines), "shared_after": len(kept)})
        stats["shared_before"].append(len(lines))
        stats["shared_after"].append(len(kept))
    stats["slices"] = len(sl_list)
    stats["needs_controls"] = sum(1 for s in sl_list if s["needs"])
    stats["without_cases"] = sum(1 for s in sl_list if not s["cases"])
    covered = collections.Counter(c["id"] for s in sl_list for c in s["cases"])
    stats["cases"] = len(rows)
    stats["cases_without_slice"] = [r["id"] for r in rows if r["id"] not in covered]
    stats["cases_in_several_slices"] = [k for k, v in covered.items() if v > 1]
    return sl_list, rows, stats


def loads_for(sl, var):
    if var == "A" or not sl["needs"]:
        return [("A", [])]
    L = [(c, [c]) for c in sl["closed"]]
    if var == "C":
        L.append(("check", ["check"]))
    return L or [("A", [])]


def run_unit3(ctx, size, engine, var, sl_list, rows, module, tag):
    """Una prova del gruppo 3: tutte le fette caricate da K processi Java in parallelo. Tetto: ctx['cap'] s a orologio."""
    sd = ensure_slices(size)
    work = "%s/g3-%s" % (ctx["work"], tag)
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work)
    asks, jobs = [], []
    for sl in sl_list:
        for r in sl["cases"]:
            for k, q in r["asks"].items():
                asks.append("%s\t%s\t%s\t%s" % (sl["id"], r["id"], k, " ".join(q.split())))
        ls = loads_for(sl, var)
        jobs.append((sl, ls, sum(1 for _ in ls) * max(1, sl["triples"])))
    open(work + "/asks.tsv", "w").write("\n".join(asks) + "\n")
    K = max(1, min(ctx["res"]["shards"], len(jobs)))
    shard = [[] for _ in range(K)]
    load = [0] * K
    for sl, ls, w in sorted(jobs, key=lambda x: -x[2]):
        k = load.index(min(load))
        load[k] += w
        for key, ctl in ls:
            shard[k].append("%s\t%s\t%s\t%s" % (sl["id"], key, sl["module"] if module else sl["full"],
                                                 ",".join("%s/controls/%s.trig" % (sd, c) for c in ctl) or "-"))
    cp = dec1.classpath() + ":" + CLASSES_DIR
    procs = []
    t0 = time.time()
    for k in range(K):
        if not shard[k]:
            continue
        open("%s/jobs-%d.tsv" % (work, k), "w").write("\n".join(shard[k]) + "\n")
        cmd = [dec1.JAVA, "-Xmx%dg" % ctx["res"]["shard_xmx_gib"], "-cp", cp, "SlicesP", URI[engine], "%s/jobs-%d.tsv" % (work, k),
               work + "/asks.tsv", str(ctx["cap"])]
        f = open("%s/out-%d.txt" % (work, k), "w")
        p = subprocess.Popen(cmd, stdout=f, stderr=subprocess.STDOUT, start_new_session=True, env=child_env(2))
        procs.append({"k": k, "p": p, "f": f, "ru": None, "status": None})
    killed = False
    while any(x["ru"] is None for x in procs):
        for x in procs:
            if x["ru"] is None:
                pid, st, ru = os.wait4(x["p"].pid, os.WNOHANG)
                if pid:
                    x["ru"], x["status"] = ru, st
                    x["p"].returncode = 0
        if not killed and time.time() - t0 > ctx["cap"] + 8:
            killed = True
            for x in procs:
                if x["ru"] is None:
                    try:
                        os.killpg(x["p"].pid, signal.SIGKILL)
                    except ProcessLookupError:
                        pass
        time.sleep(0.05)
    wall = time.time() - t0
    for x in procs:
        x["f"].close()
    rec = {"group": 3, "size": size, "engine": engine, "variant": var, "module": module, "slices": len(sl_list), "shards": len(procs),
           "xmx_gib": ctx["res"]["shard_xmx_gib"], "cap_s": ctx["cap"], "wall_s": wall, "loads": 0, "load_s": 0.0, "worlds": 0,
           "pairs_directed": 0, "rss_mb": max((x["ru"].ru_maxrss / dec1.RSS_DIV for x in procs), default=0.0),
           "rss_sum_mb": sum(x["ru"].ru_maxrss / dec1.RSS_DIV for x in procs), "cases": len(rows), "loadavg_start": os.getloadavg(),
           "started": t0, "finished": t0 + wall}
    expected_loads = sum(len(ls) for _, ls, _ in jobs)
    merged, worlds, pairs, errors, done = {}, {}, {}, [], 0
    over = killed
    for x in procs:
        for ln in open("%s/out-%d.txt" % (work, x["k"]), errors="replace"):
            t = ln.rstrip("\n").split("\t")
            if t[0] == "L":
                rec["loads"] += 1
                rec["load_s"] += float(t[3])
                worlds[t[1]] = max(worlds.get(t[1], 0), int(t[4]))
                pairs[t[1]] = max(pairs.get(t[1], 0), int(t[5]))
            elif t[0] == "R":
                m = merged.setdefault(t[3], {})
                m[t[4]] = m.get(t[4], False) or t[5] == "true"
            elif t[0] == "E":
                errors.append("%s %s: %s" % (t[1], t[2], t[3][:150]))
            elif t[0] == "OVER":
                over = True
            elif t[0] == "DONE":
                done += 1
        if not os.WIFEXITED(x["status"]) or os.WEXITSTATUS(x["status"]) not in (0,):
            errors.append("processo %d terminato con stato %s" % (x["k"], x["status"]))
    rec["worlds"] = sum(worlds.values())
    rec["pairs_directed"] = sum(pairs.values())
    rec["loads_expected"] = expected_loads
    if over or rec["loads"] < expected_loads and not errors:
        rec["over_cap"] = True
    if errors:
        rec["errors"] = errors[:10]
    if not rec.get("over_cap") and not errors and rec["loads"] == expected_loads:
        rec["verdict"] = verdicts(rows, merged, engine)
    rec["merged"] = merged
    shutil.rmtree(work, ignore_errors=True)
    return rec


def run_group3(ctx):
    out = ctx["out"]
    t_start = time.time()
    for size in ctx["sizes"]:
        t = time.time()
        sl_list, rows, stats = prepare_slices(ctx, size)
        if ctx["dry"]:
            pick = sorted([s for s in sl_list if s["cases"]], key=lambda s: (not (s["needs"] and s["closed"]), s["id"]))[:ctx.get("max_slices", 1)]
            sl_list = pick
            ids = {c["id"] for s in pick for c in s["cases"]}
            rows = [r for r in rows if r["id"] in ids]
            stats["dry_slices"] = [s["id"] for s in pick]
        stats["prepare_s"] = time.time() - t
        jdump("%s/g3-moduli-%s.json" % (out, size), stats)
        log("group optimized, size %s: %d slices, %d with controls, S_Shared %d -> %d triples (sum), preparation %.1f s" % (
            size, stats["slices"], stats["needs_controls"], sum(stats["shared_before"]), sum(stats["shared_after"]), stats["prepare_s"]))
        for engine in ctx["engines"]:
            ref = None
            for var in ctx["vars"]:
                rec = run_unit3(ctx, size, engine, var, sl_list, rows, True, "%s-%s-%s" % (size, engine, var))
                if var == "A":
                    ref = rec
                jdump("%s/g3-%s-%s-%s.json" % (out, size, engine, var), rec)
                log("  g3 %s %s %s: load %.1f s, wall %.1f s, peak RSS %.0f MB%s%s" % (
                    size, engine, var, rec["load_s"], rec["wall_s"], rec["rss_mb"], " OVER CAP" if rec.get("over_cap") else "",
                    " ERRORS" if rec.get("errors") else ""))
            if "A" in ctx["vars"] and ref is not None:
                full = run_unit3(ctx, size, engine, "A", sl_list, rows, False, "%s-%s-A-full" % (size, engine))
                diff = [c for c in sorted(set(full["merged"]) | set(ref["merged"])) if full["merged"].get(c) != ref["merged"].get(c)]
                comp = {"size": size, "engine": engine, "variant": "A", "complete": not (full.get("over_cap") or full.get("errors") or ref.get("over_cap")
                                                                                              or ref.get("errors")),
                        "cases_compared": len(ref["merged"]), "cases_different": diff, "load_full_s": full["load_s"], "load_module_s": ref["load_s"],
                        "wall_full_s": full["wall_s"], "wall_module_s": ref["wall_s"],
                        "verdict_full": full.get("verdict"), "errors": (full.get("errors") or []) + (ref.get("errors") or [])}
                jdump("%s/g3-confronto-modulo-%s-%s.json" % (out, size, engine), comp)
                log("  g3 %s %s: whole S_Shared against module (A): %d cases, %d different" % (size, engine, len(ref["merged"]), len(diff)))
    return time.time() - t_start


# ---------------------------------------------------------------------------------------------------------------------
# Report: tables.md
# ---------------------------------------------------------------------------------------------------------------------
def fnum(x, nd=1):
    if x is None:
        return "-"
    return ("%." + str(nd) + "f") % x if x < 100 or nd == 0 else "%.0f" % x


def load_group(out, g):
    d = {}
    for s in SIZES:
        for e in ENGINES:
            for v in VARS:
                p = "%s/g%d-%s-%s-%s.json" % (out, g, s, e, v)
                if os.path.exists(p):
                    d[(s, e, v)] = json.load(open(p))
    return d


def cell_time(r, cap_label):
    if r is None:
        return "not run"
    if r.get("over_cap"):
        return "over cap (%s)" % cap_label
    if r.get("errors"):
        return "ERROR"
    return fnum(r.get("load_s"))


def cell_wall(r, cap_label):
    if r is None:
        return "not run"
    if r.get("over_cap"):
        return "over cap (%s)" % cap_label
    if r.get("errors"):
        return "ERROR"
    return fnum(r.get("wall_s"))


def cell_rss(r, cap_label=""):
    if r is None:
        return "not run"
    v = r.get("rss_mb")
    return fnum(v, 0) if v else "-"


def tally(verdict):
    t = {k: [0, 0, 0, 0] for k in ("T1", "T2", "T3", "T4")}
    for c in verdict or []:
        x = t.setdefault(c["tipo"], [0, 0, 0, 0])
        if c["atteso"]:
            x[0] += 1
            x[1] += 1 if c["osservato"] else 0
            x[2] += 0 if c["osservato"] else 1
        elif c["osservato"]:
            x[3] += 1
    return t


def table_metric(D, fn, caption, cap_label):
    L = ["**%s**" % caption, "", "| engine | configuration | 2,500 | 5,000 | 10,000 |", "|---|---|---|---|---|"]
    for e in ENGINES:
        for v in VARS:
            if not any((s, e, v) in D for s in SIZES):
                continue
            L.append("| %s | %s | %s |" % (ENL[e], v, " | ".join(fn(D.get((s, e, v)), cap_label) for s in SIZES)))
    return "\n".join(L)


def correctness(D, title, cap_label):
    L = ["### %s" % title, "", "Per kind: expected cases found / expected (missed m, found without reason s). A case agrees when the observed outcome equals the expected one for the engine.", "",
         "| engine | conf. | size | T1 | T2 | T3 | T4 | cases in agreement |", "|---|---|---|---|---|---|---|---|"]
    for e in ENGINES:
        for v in VARS:
            for s in SIZES:
                r = D.get((s, e, v))
                if r is None:
                    continue
                if not r.get("verdict"):
                    why = "over cap" if r.get("over_cap") else "ERROR"
                    L.append("| %s | %s | %s | %s | | | | |" % (ENL[e], v, SZL[s], why))
                    continue
                t = tally(r["verdict"])
                ok = sum(1 for c in r["verdict"] if c["ok"])
                L.append("| %s | %s | %s | %s | %d / %d |" % (ENL[e], v, SZL[s], " | ".join(
                    "%d/%d (m %d, s %d)" % (t[k][1], t[k][0], t[k][2], t[k][3]) for k in ("T1", "T2", "T3", "T4")), ok, len(r["verdict"])))
    return "\n".join(L)


def build_report(out):
    meta = json.load(open(out + "/meta.json")) if os.path.exists(out + "/meta.json") else {}
    G = {g: load_group(out, g) for g in (1, 2, 3)}
    G = {g: d for g, d in G.items() if d}
    NAMES = {1: "naive", 2: "infra", 3: "optimized"}
    an = []
    L = ["# Measurements of the DEC reasoner 1.0", "", "Generated by `run.sh` on %s; no LLM was involved while it ran." % now(), ""]
    if meta.get("dry"):
        L += ["**DRY RUN: a few slices, one size, one engine, one configuration. Not a measurement.**", ""]
    L += ["## Conditions", "",
          "- Machine: RAM %s GiB, %s cores (read with %s). Memory budget for the measurement processes %s GiB, maximum parallel processes %s." % (
              meta.get("ram_gib"), meta.get("cores"), meta.get("ram_source"), meta.get("budget_gib"), meta.get("max_proc")),
          "- Group naive: whole datasets, one trial at a time, 6 GiB per JVM. Group infra: whole datasets, Xmx per trial %s GiB, independent trials in parallel. Group optimized: %s Java processes in parallel per trial, Xmx %s GiB each." % (
              ", ".join("%s %s" % (ENL[k], v) for k, v in (meta.get("xmx_gib") or {}).items()), meta.get("shards"), meta.get("shard_xmx_gib")),
          "- Cap %s s per trial, one repetition; load average at start %s (other processes running affect the times)." % (meta.get("cap"), meta.get("loadavg_start")),
          "- Configurations: A inference only; B inference + closedFor (one load per closed predicate, each with its own declaration only); C = B + checkInconsistencies (one more load).",
          "- Time = sum of the load times (POST for naive and infra, TriG reading for optimized; permeation, inference and controls are included). Wall = duration of the trial on the clock, from the start of the first JVM to the end of the last.",
          "- Group optimized: S_Shared reduced per slice to the module of the slice terms; slices without worlds to compare (fewer than 2 worlds and no T2, T3, T4 case) are loaded only in A even in B and C.",
          "- Wall-clock totals: %s." % ", ".join("%s %s s" % (n, fnum(meta.get(k), 0)) for n, k in (("naive", "g1_wall_s"), ("infra", "g2_wall_s"), ("optimized", "g3_wall_s")) if meta.get(k) is not None) +
          " Whole program %s s (%s to %s)." % (fnum(meta.get("total_wall_s"), 0) if meta.get("total_wall_s") is not None else "in progress", meta.get("started_text"), meta.get("finished_text") or "-"), ""]
    desc = {1: "whole datasets, one trial at a time", 2: "whole datasets, more memory, trials in parallel", 3: "slices, S_Shared module, controls where needed, slices in parallel"}
    for g, D in G.items():
        L += ["## Group %s (%s)" % (NAMES[g], desc[g]), ""]
        if g == 3:
            L += [table_metric(D, cell_time, "Sum of the slice load times (s): sequential-equivalent time", "cap"), "", table_metric(D, cell_wall, "Wall clock of the trial (s), slices in parallel", "cap"), "",
                  table_metric(D, cell_rss, "Peak RSS of one Java process (MB)", ""), ""]
        else:
            L += [table_metric(D, cell_time, "Load time (s)", "cap"), "", table_metric(D, cell_wall, "Wall clock of the trial (s)", "cap"), "", table_metric(D, cell_rss, "Peak RSS (MB)", ""), ""]
    ms = [json.load(open(p)) for p in sorted(os.path.join(out, f) for f in os.listdir(out) if f.startswith("g3-moduli-"))]
    if ms:
        L += ["### Group optimized: slices and reduction of S_Shared", "", "| size | slices | with controls | whole S_Shared (triples per slice, sum) | module (sum) | module per slice (min, max) |", "|---|---|---|---|---|---|"]
        for m in ms:
            L.append("| %s | %d | %d | %d | %d | %d, %d |" % (SZL[m["size"]], m["slices"], m["needs_controls"], sum(m["shared_before"]), sum(m["shared_after"]),
                                                              min(m["shared_after"] or [0]), max(m["shared_after"] or [0])))
            if m.get("cases_without_slice") and not meta.get("dry"):
                an.append("size %s: expected cases without a slice (not verifiable in group optimized): %s" % (SZL[m["size"]], ", ".join(m["cases_without_slice"])))
        L.append("")
    cm = [json.load(open(os.path.join(out, f))) for f in sorted(os.listdir(out)) if f.startswith("g3-confronto-modulo-")]
    if cm:
        L += ["### Group optimized: whole S_Shared against module (configuration A, same cases)", "", "| size | engine | cases compared | cases with a different outcome | load with whole S_Shared (s) | load with module (s) |", "|---|---|---|---|---|---|"]
        for c in cm:
            L.append("| %s | %s | %d | %s | %s | %s |" % (SZL[c["size"]], ENL[c["engine"]], c["cases_compared"], len(c["cases_different"]) if c["complete"] else "incomplete trial",
                                                          fnum(c["load_full_s"]), fnum(c["load_module_s"])))
            if c["cases_different"]:
                an.append("S_Shared module: %s %s, outcome differs from whole S_Shared in cases %s" % (SZL[c["size"]], ENL[c["engine"]], ", ".join(c["cases_different"])))
            if not c["complete"]:
                an.append("module/whole comparison incomplete: %s %s" % (SZL[c["size"]], ENL[c["engine"]]))
        L.append("")
    if len(G) > 1:
        L += ["## Summary: the groups side by side", "", "Time = sum of load times (s); wall = wall clock of the trial (s).", "",
              "| size | engine | conf. | " + " | ".join("%s time | %s wall" % (NAMES[g], NAMES[g]) for g in G) + " |", "|---|---|---|" + "---|---|" * len(G)]
        for s in SIZES:
            for e in ENGINES:
                for v in VARS:
                    k = (s, e, v)
                    if not any(k in D for D in G.values()):
                        continue
                    L.append("| %s | %s | %s | %s |" % (SZL[s], ENL[e], v, " | ".join("%s | %s" % (cell_time(D.get(k), "cap"), cell_wall(D.get(k), "cap")) for D in G.values())))
        L.append("")
    L += ["## Correctness", "",
          "Against `data/expected-e06-t005f.tsv` with the ASK queries. In configuration A (inference only) the cases T2, T3, T4 cannot be found by construction: their expected outcomes need closedFor or checkInconsistencies; the cells show how many are missing.", ""]
    for g, D in G.items():
        L += [correctness(D, "Group %s" % NAMES[g], "cap"), ""]
    if 2 in G and 3 in G:
        L += ["### Group optimized against group infra (same case, size, engine, configuration)", "", "| size | engine | conf. | cases compared | cases with a different outcome |", "|---|---|---|---|---|"]
        for s in SIZES:
            for e in ENGINES:
                for v in VARS:
                    a2, a3 = G[2].get((s, e, v)), G[3].get((s, e, v))
                    if not a2 or not a3 or not a2.get("verdict") or not a3.get("verdict"):
                        continue
                    o2 = {c["id"]: c["osservato"] for c in a2["verdict"]}
                    o3 = {c["id"]: c["osservato"] for c in a3["verdict"]}
                    common = [i for i in o3 if i in o2]
                    diff = [i for i in common if o2[i] != o3[i]]
                    L.append("| %s | %s | %s | %d | %s |" % (SZL[s], ENL[e], v, len(common), "%d (%s)" % (len(diff), ", ".join(diff)) if diff else "0"))
                    if diff:
                        an.append("optimized differs from infra: %s %s %s, cases %s" % (SZL[s], ENL[e], v, ", ".join(diff)))
        L.append("")
    for g, D in G.items():
        for k, r in sorted(D.items()):
            if r.get("over_cap"):
                an.append("group %s, %s %s %s: over the cap" % (NAMES[g], SZL[k[0]], ENL[k[1]], k[2]))
            if r.get("errors"):
                an.append("group %s, %s %s %s: errors: %s" % (NAMES[g], SZL[k[0]], ENL[k[1]], k[2], "; ".join(r["errors"])[:300]))
            if r.get("oom"):
                an.append("group %s, %s %s %s: OutOfMemoryError in the Fuseki log" % (NAMES[g], SZL[k[0]], ENL[k[1]], k[2]))
    for k, v in (meta.get("anomalies") or {}).items():
        an.append("%s: %s" % (k, v))
    L += ["## Anomalies", ""]
    L += ["- " + x for x in an] if an else ["None."]
    L.append("")
    return "\n".join(L)


# ---------------------------------------------------------------------------------------------------------------------
# Estimate and main program
# ---------------------------------------------------------------------------------------------------------------------
def estimate(ctx):
    """Duration estimate from reference-durations.json (wall clock of the reference measurement); returns seconds per group."""
    ref = json.load(open(HERE + "/reference-durations.json"))
    cap = ctx["cap"]

    def r2(j):
        d = ref["g2"].get("%s-%s-%s" % (j["size"], j["engine"], j["var"]))
        return min(cap + 20, d if d is not None else (cap if j["engine"] in ("mini", "full") else 120))
    jobs = [{"size": s, "engine": e, "var": v} for s in ctx["sizes"] for e in ctx["engines"] for v in ctx["vars"]]
    out = {}
    if "naive" in ctx["groups"]:
        out["naive"] = sum(r2(j) + 3 for j in jobs)
    if "infra" in ctx["groups"]:
        res = ctx["res"]
        t, running, pend = 0.0, [], sched_order(jobs)
        while pend or running:
            started = True
            while started:
                started = False
                used = sum(r for _, r in running)
                for j in pend:
                    rs = res["reserve_gib"][j["engine"]]
                    if len(running) < res["max_proc"] and used + rs <= res["budget_gib"]:
                        running.append((t + r2(j), rs))
                        pend.remove(j)
                        started = True
                        break
            if running:
                nxt = min(running)
                t = nxt[0]
                running.remove(nxt)
        out["infra"] = t
    if "optimized" in ctx["groups"]:
        g3 = 0.0
        for j in jobs:
            d = ref["g3"].get("%s-%s-%s" % (j["size"], j["engine"], j["var"]))
            g3 += min(cap + 10, d if d is not None else cap)
        out["optimized"] = g3 * 1.3  # plus the module/whole comparison in A
    return out


def main():
    global CLASSES_DIR, LOGF
    ap = argparse.ArgumentParser(description="Measure the DEC reasoner 1.0 with and without optimisations (see README.md).")
    sub = ap.add_subparsers(dest="cmd")
    j = sub.add_parser("job2")
    for n in ("size", "engine", "var", "work", "out"):
        j.add_argument("--" + n, required=True)
    j.add_argument("--port", type=int, required=True)
    j.add_argument("--xmx", type=int, required=True)
    j.add_argument("--cap", type=int, required=True)
    j.add_argument("--group", type=int, default=2)
    r = sub.add_parser("report")
    r.add_argument("--out", default=PKG + "/results")
    ap.add_argument("--group", default="all", help="naive | infra | optimized | all (comma-separated list allowed)")
    ap.add_argument("--out", default=PKG + "/results")
    ap.add_argument("--dry", action="store_true", help="minimal dry run: size 2500, RDFS, configuration A, a few slices for the group optimized")
    ap.add_argument("--sizes", default=None, help="comma list of 2500,5000,10k")
    ap.add_argument("--engines", default=None, help="comma list of rdfs,micro,mini,full")
    ap.add_argument("--configs", default=None, help="comma list of A,B,C")
    ap.add_argument("--cap", type=int, default=CAP, help="cap in seconds per trial (default %d)" % CAP)
    ap.add_argument("--max-slices", type=int, default=3, help="with --dry: number of slices for the group optimized")
    ap.add_argument("--estimate", action="store_true", help="print memory plan and estimated duration, then exit")
    a = ap.parse_args()
    if a.cmd == "job2":
        return job2(a)
    if a.cmd == "report":
        open(a.out + "/tables.md", "w").write(build_report(a.out))
        return
    groups = list(GROUPS) if a.group == "all" else a.group.split(",")
    bad = [x for x in groups if x not in GROUPS]
    if bad:
        raise SystemExit("unknown group %s (naive, infra, optimized, all)" % bad)
    groups = [x for x in GROUPS if x in groups]
    a.sizes = a.sizes or ("2500" if a.dry else ",".join(SIZES))
    a.engines = a.engines or ("rdfs" if a.dry else ",".join(ENGINES))
    a.configs = a.configs or ("A" if a.dry else ",".join(VARS))
    if a.dry:
        a.cap = min(a.cap, 60)
    out = os.path.abspath(a.out + ("-dry" if a.dry else ""))
    ram, cores, src = read_machine()
    res = plan_resources(ram, cores)
    ctx = {"res": res, "out": out, "sizes": a.sizes.split(","), "engines": a.engines.split(","), "vars": a.configs.split(","), "cap": a.cap, "dry": a.dry,
           "groups": groups, "max_slices": a.max_slices}
    for key, allowed in (("sizes", SIZES), ("engines", ENGINES), ("vars", VARS)):
        if any(x not in allowed for x in ctx[key]):
            raise SystemExit("bad value in --%s: allowed %s" % ({"vars": "configs"}.get(key, key), allowed))
    if a.estimate:
        est = estimate(ctx)
        print("RAM %.1f GiB, %d cores; Xmx (infra) %s; parallel processes %d; slice processes %d" % (res["ram_gib"], cores, res["xmx_gib"], res["max_proc"], res["shards"]))
        for n, v in est.items():
            print("  estimated %-9s %5.0f s (%.0f min)" % (n, v, v / 60))
        print("  estimated total     %5.0f s (%.0f min)  [reference: 24 GiB / 14 cores machine; cap %d s]" % (sum(est.values()), sum(est.values()) / 60, a.cap))
        return
    os.makedirs(out, exist_ok=True)
    work = os.path.join(os.environ.get("TMPDIR") or "/tmp", "dec-eval-work")
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work)
    ctx["work"] = work
    mine = tuple("g%d-" % GROUPS[g] for g in groups) + ("tables", "FINITO", "meta", "run")
    for f in os.listdir(out):
        if f.startswith(mine) or (f.startswith("g3-") and "optimized" in groups):
            os.remove(os.path.join(out, f))
    LOGF = open(out + "/run.log", "w")
    t_start = time.time()
    meta = {"dry": a.dry, "groups": groups, "ram_gib": res["ram_gib"], "ram_source": src, "cores": cores, "budget_gib": res["budget_gib"], "max_proc": res["max_proc"],
            "xmx_gib": res["xmx_gib"], "shards": res["shards"], "shard_xmx_gib": res["shard_xmx_gib"], "cap": a.cap, "loadavg_start": [round(x, 2) for x in os.getloadavg()],
            "started_text": now(), "anomalies": {}}
    if os.getloadavg()[0] > 4:
        meta["anomalies"]["initial load"] = "1-minute load average %.1f at start: other processes are running, the times may be affected" % os.getloadavg()[0]
    jdump(out + "/meta.json", meta)
    log("start%s: groups %s, sizes %s, engines %s, configurations %s, cap %d s, RAM %s GiB, results in %s" % (
        " (dry run)" if a.dry else "", ",".join(groups), a.sizes, a.engines, a.configs, a.cap, res["ram_gib"], out))
    status = "ok"
    try:
        if "optimized" in groups:
            CLASSES_DIR = work + "/classes"
            os.makedirs(CLASSES_DIR)
            c = subprocess.run([dec1.JAVAC, "-cp", dec1.classpath(), "-d", CLASSES_DIR, HERE + "/SlicesP.java"], capture_output=True, text=True)
            if c.returncode:
                raise RuntimeError("SlicesP.java compilation failed: " + c.stderr[-500:])
        # the groups run one after the other, never together
        if "naive" in groups:
            meta["g1_wall_s"] = run_group2(ctx, 1)
            jdump(out + "/meta.json", meta)
        if "infra" in groups:
            meta["g2_wall_s"] = run_group2(ctx, 2)
            jdump(out + "/meta.json", meta)
        if "optimized" in groups:
            meta["g3_wall_s"] = run_group3(ctx)
    except Exception:
        status = "error"
        meta["anomalies"]["program error"] = traceback.format_exc()[-800:].replace("\n", " | ")
        log("ERROR\n" + traceback.format_exc())
    finally:
        meta["total_wall_s"] = time.time() - t_start
        meta["finished_text"] = now()
        jdump(out + "/meta.json", meta)
        try:
            open(out + "/tables.md", "w").write(build_report(out))
        except Exception:
            meta["anomalies"]["report error"] = traceback.format_exc()[-800:].replace("\n", " | ")
            status = "error"
            jdump(out + "/meta.json", meta)
        shutil.rmtree(work, ignore_errors=True)
        with open(out + "/FINITO", "w") as f:
            f.write("%s %s %.0f s\n" % (status, now(), meta["total_wall_s"]))
        log("DONE %s in %.0f s; tables in %s/tables.md" % (status, meta["total_wall_s"], out))
    if status != "ok":
        sys.exit(1)


if __name__ == "__main__":
    main()
