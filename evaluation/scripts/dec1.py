#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Library for the measurements of the DEC reasoner 1.0: starts a Fuseki with the 1.0 jar, talks to it over SPARQL / Graph Store
directly, normalises results. Used by measure.py (through fuseki_run.py and observe.py); not a command.
Layout: PKG/data (datasets, controls, configurations), PKG/queries, PKG/lib (jar and classpath), PKG/scripts (this folder).
Environment: JAVA_HOME (optional; otherwise `java` on the PATH), DEC_JAR (default PKG/lib/dec-1.0.0.jar).
"""
import argparse, atexit, datetime, hashlib, json, os, re, signal, socket, statistics, subprocess, sys, time
import urllib.parse, urllib.request, urllib.error

HERE = os.path.dirname(os.path.abspath(__file__))
PKG = os.path.dirname(HERE)          # evaluation/
B = PKG + "/data"                     # datasets, controls, Fuseki configurations
JAVA_HOME = os.environ.get("JAVA_HOME", "")
JAVA = JAVA_HOME + "/bin/java" if JAVA_HOME else "java"
JAVAC = JAVA_HOME + "/bin/javac" if JAVA_HOME else "javac"
DEC_JAR = os.environ.get("DEC_JAR", PKG + "/lib/dec-1.0.0.jar")
CAP_S = 45 * 60
MAX_JVM_S = 4 * 3600  # rete di sicurezza: la JVM si spegne da sola
QDIR = os.environ.get("DEC_QDIR", PKG + "/queries/bench")
EX = "http://example.org/renaissance/"
DEC = "http://w3id.org/conjectures/"
DG = "urn:x-arq:DefaultGraph"

ENGINES = {"full": "OWLFBRuleReasoner", "mini": "OWLMiniFBRuleReasoner", "micro": "OWLMicroFBRuleReasoner"}  # E05-T014b
ENGINE = "full"
_children = []
RSS_DIV = 1048576.0 if sys.platform == "darwin" else 1024.0  # ru_maxrss: bytes on macOS, KiB on Linux


def _kill_all(*_):
    for p in _children:
        try:
            p.kill()
        except Exception:
            pass
    if _:
        sys.exit(1)


atexit.register(_kill_all)
signal.signal(signal.SIGTERM, _kill_all)


def classpath():
    """Jena 4.8.0 and the other dependencies (lib/classpath.txt, written by run.sh --setup) plus the 1.0 jar."""
    p = os.environ.get("DEC_CLASSPATH_FILE", PKG + "/lib/classpath.txt")
    if not os.path.exists(p):
        raise SystemExit("missing %s: run `./run.sh --setup` first" % p)
    return open(p).read().strip() + ":" + DEC_JAR


class Server:
    """Un Fuseki di prova con la 1.0, JVM propria, log GC e log del server in workdir."""

    def __init__(self, config, port, workdir, xmx="6g"):
        os.makedirs(workdir, exist_ok=True)
        self.port, self.workdir = port, workdir
        self.gclog = os.path.join(workdir, "gc.log")
        if os.path.exists(self.gclog):
            os.remove(self.gclog)
        self.out = open(os.path.join(workdir, "fuseki.log"), "w")
        cmd = [JAVA, "-Xmx" + xmx, "-Xlog:gc:file=%s:utctime" % self.gclog, "-cp", classpath(),
               "org.apache.jena.fuseki.main.cmds.FusekiMainCmd", "--port=%d" % port, "--config=" + (config if os.path.isabs(config) else "%s/%s" % (B, config))]
        self.t_spawn = time.time()
        self.proc = subprocess.Popen(cmd, stdout=self.out, stderr=subprocess.STDOUT)
        _children.append(self.proc)
        for _ in range(600):
            try:
                socket.create_connection(("localhost", port), 0.2).close()
                break
            except OSError:
                if self.proc.poll() is not None:
                    raise RuntimeError("Fuseki terminato all'avvio, vedi " + self.out.name)
                time.sleep(0.1)
        self.t_ready = time.time()
        self.url = "http://localhost:%d/dec" % port

    def stop(self):
        if self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(30)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        if self.proc in _children:
            _children.remove(self.proc)
        self.out.close()

    # --- accesso SPARQL / GSP diretto ---
    def query(self, text, timeout=CAP_S):
        t = time.time()
        req = urllib.request.Request(self.url + "/sparql?" + urllib.parse.urlencode({"query": text}),
                                     headers={"Accept": "application/sparql-results+json"})
        body = urllib.request.urlopen(req, timeout=timeout).read()
        dt = time.time() - t
        return dt, json.loads(body)

    def update(self, text, timeout=CAP_S):
        t = time.time()
        req = urllib.request.Request(self.url + "/update", data=text.encode(), method="POST",
                                     headers={"Content-Type": "application/sparql-update"})
        urllib.request.urlopen(req, timeout=timeout).read()
        return time.time() - t

    def post_data(self, data, timeout=CAP_S):
        t = time.time()
        req = urllib.request.Request(self.url + "/data", data=data, method="POST",
                                     headers={"Content-Type": "application/trig"})
        urllib.request.urlopen(req, timeout=timeout).read()
        return time.time() - t


# --- normalizzazione dei risultati ---
def rows_of(res):
    """Righe di un risultato JSON, normalizzate (nodi blank unificati, ordinate)."""
    if "boolean" in res:
        return [[str(res["boolean"])]]
    vars_ = res["head"]["vars"]
    out = []
    for b in res["results"]["bindings"]:
        row = []
        for v in vars_:
            x = b.get(v)
            row.append("" if x is None else ("_:b" if x["type"] == "bnode" else x["value"]))
        out.append(row)
    return sorted(out)


def digest(rows):
    return hashlib.sha1(json.dumps(rows).encode()).hexdigest()[:12]


# --- statistiche ---
def stats(xs):
    xs = sorted(xs)
    if not xs:
        return None
    q = statistics.quantiles(xs, n=4, method="inclusive") if len(xs) > 1 else [xs[0]] * 3
    return {"n": len(xs), "med": statistics.median(xs), "min": xs[0], "max": xs[-1], "q1": q[0], "q3": q[2],
            "sd": statistics.pstdev(xs) if len(xs) > 1 else 0.0}


# --- log GC ---
GC_RE = re.compile(r"^\[([^\]]+)\]\s+GC\(\d+\)\s+(Pause .*?)\s+(\d+)M->(\d+)M\((\d+)M\)\s+([\d.]+)ms")


def parse_gc(path):
    ev = []
    if not os.path.exists(path):
        return ev
    for line in open(path):
        m = GC_RE.match(line)
        if m:
            ts = datetime.datetime.strptime(m.group(1), "%Y-%m-%dT%H:%M:%S.%f%z").timestamp()
            ev.append({"t": ts, "kind": m.group(2), "before": int(m.group(3)), "after": int(m.group(4)),
                       "cap": int(m.group(5)), "ms": float(m.group(6))})
    return ev


def gc_between(ev, t0, t1):
    sel = [e for e in ev if t0 <= e["t"] <= t1 + 0.05 and "System.gc" not in e["kind"]]
    return {"pauses": len(sel), "pause_ms": round(sum(e["ms"] for e in sel), 1),
            "full": sum(1 for e in sel if "Full" in e["kind"]),
            "peak_before_mb": max([e["before"] for e in sel], default=None),
            "last_after_mb": sel[-1]["after"] if sel else None}


# --- istantanee dello stato ---
Q_DEFAULT = "SELECT (COUNT(*) AS ?n) WHERE { GRAPH <%s> { ?s ?p ?o } }" % DG
Q_VISIBLE = "SELECT (COUNT(*) AS ?n) WHERE { ?s ?p ?o }"
Q_GRAPHS = "SELECT (COUNT(DISTINCT ?g) AS ?n) WHERE { GRAPH ?g { ?s ?p ?o } }"
Q_ML = "ASK { <%sMonaLisa> <%smainAuthor> <%sLeonardo> }" % (EX, EX, EX)
PFX = "PREFIX dec: <%s> PREFIX ex: <%s> PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> " % (DEC, EX)
Q_DISAGREE = PFX + "SELECT DISTINCT ?a ?b WHERE { ?a dec:disagreesWith ?b FILTER(STR(?a) < STR(?b)) }"
Q_DISAGREE_ALL = PFX + "SELECT DISTINCT ?a ?b WHERE { ?a dec:disagreesWith ?b }"
Q_DELUSIONAL = PFX + "SELECT DISTINCT ?w WHERE { ?w a dec:delusionalWorld }"
Q_DECCLASSES = PFX + ("SELECT ?c (COUNT(DISTINCT ?s) AS ?n) WHERE { ?s a ?c FILTER(STRSTARTS(STR(?c), '%s')) } GROUP BY ?c" % DEC)
Q_DECPREDS = ("SELECT ?p (COUNT(*) AS ?n) WHERE { ?s ?p ?o FILTER(STRSTARTS(STR(?p), '%s')) } GROUP BY ?p" % DEC)


def num(res):
    return int(res["results"]["bindings"][0]["n"]["value"])


def snapshot(srv):
    return {"default": num(srv.query(Q_DEFAULT)[1]), "visible": num(srv.query(Q_VISIBLE)[1]),
            "graphs": num(srv.query(Q_GRAPHS)[1]), "monalisa": srv.query(Q_ML)[1]["boolean"]}


def epistemic(srv):
    """Disaccordi, mondi delusional e altro nel namespace dec: come li vede l'utente via SPARQL."""
    d = [[r[0], r[1]] for r in rows_of(srv.query(Q_DISAGREE)[1])]
    dall = len(rows_of(srv.query(Q_DISAGREE_ALL)[1]))
    dl = [r[0] for r in rows_of(srv.query(Q_DELUSIONAL)[1])]
    cls = rows_of(srv.query(Q_DECCLASSES)[1])
    preds = rows_of(srv.query(Q_DECPREDS)[1])
    return {"disagree": d, "disagree_directed": dall, "delusional": dl, "dec_classes": cls, "dec_predicates": preds}


def short(i):
    return i.replace(EX, "").replace(DEC, "dec:")


def derive_config(cfg, work):
    """E05-T014b: stessa configurazione con il motore OWL scelto (dec:baseReasoner e' l'unico modo di sceglierlo)."""
    os.makedirs(work, exist_ok=True)
    t = open(B + "/" + cfg).read().replace("2003/OWLFBRuleReasoner", "2003/" + ENGINES[ENGINE])
    path = os.path.join(work, "cfg-%s-%s" % (ENGINE, cfg))
    open(path, "w").write(t)
    return path
