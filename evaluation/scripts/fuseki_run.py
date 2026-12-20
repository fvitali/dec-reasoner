#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Library: the seeded cases (data/expected-e06-t005f.tsv with their ASK queries), the Fuseki process of the 1.0 (RSS peak by wait4)
and the ASK helper. Not a command; used by observe.py and measure.py."""
import csv, json, os, re, socket, subprocess, sys, time, urllib.error
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import dec1  # noqa: E402

B = dec1.B
ASK_RE = re.compile(r"(ASK \{.*?\})\s*\((mondo|realta)")
PFX = ("PREFIX dec: <%s> PREFIX ex: <%s> PREFIX owl: <http://www.w3.org/2002/07/owl#> PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> "
       "PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#> PREFIX xsd: <http://www.w3.org/2001/XMLSchema#> " % (dec1.DEC, dec1.EX))


class Srv(dec1.Server):
    """Fuseki of the 1.0, JVM launched directly (peak RSS via wait4)."""

    def __init__(self, config, port, workdir, xmx="6g"):
        os.makedirs(workdir, exist_ok=True)
        self.port, self.workdir = port, workdir
        self.gclog = os.path.join(workdir, "gc.log")
        if os.path.exists(self.gclog):
            os.remove(self.gclog)
        self.out = open(os.path.join(workdir, "fuseki.log"), "w")
        cmd = [dec1.JAVA, "-Xmx" + xmx, "-Xlog:gc:file=%s:utctime" % self.gclog, "-cp", dec1.classpath(),
               "org.apache.jena.fuseki.main.cmds.FusekiMainCmd", "--port=%d" % port, "--config=" + config]
        self.t_spawn = time.time()
        self.proc = subprocess.Popen(cmd, stdout=self.out, stderr=subprocess.STDOUT)
        dec1._children.append(self.proc)
        for _ in range(600):
            try:
                socket.create_connection(("localhost", port), 0.2).close()
                break
            except OSError:
                if self.proc.poll() is not None:
                    raise RuntimeError("Fuseki terminato all'avvio")
                time.sleep(0.1)
        self.t_ready = time.time()
        self.url = "http://localhost:%d/dec" % port
        self.rss_mb = None

    def stop(self):
        if self.proc.poll() is None:
            self.proc.terminate()
        try:
            _, _, ru = os.wait4(self.proc.pid, 0)
            self.rss_mb = ru.ru_maxrss / dec1.RSS_DIV
            self.proc.returncode = 0
        except Exception:
            self.proc.kill()
        if self.proc in dec1._children:
            dec1._children.remove(self.proc)
        self.out.close()


def cases(size):
    flag = {"2500": "in_2500", "5000": "in_5000", "10k": "in_10k"}[size]
    rows = [r for r in csv.DictReader(open(B + "/expected-e06-t005f.tsv"), delimiter="\t") if r[flag] == "si"]
    for r in rows:
        r["asks"] = {"x": PFX + r["osservabile"]}
        if r["tipo"] == "T1":  # ASK(mondo) e ASK(realta)
            r["asks"] = {}
            for m in re.finditer(r"(ASK \{.*?\})\s*\((mondo|realta)", r["osservabile"]):
                r["asks"][m.group(2)] = PFX + m.group(1)
    return rows


def ask(srv, q, timeout):
    dt, res = srv.query(q, timeout=timeout)
    return dt, bool(res["boolean"])
